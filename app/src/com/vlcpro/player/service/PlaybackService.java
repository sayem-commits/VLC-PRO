package com.vlcpro.player.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.vlcpro.player.Prefs;
import com.vlcpro.player.PlayerActivity;
import com.vlcpro.player.R;
import com.vlcpro.player.Ui;
import com.vlcpro.player.audiofx.AudioEffects;

/**
 * Owns the MediaPlayer so playback survives screen rotation and (optionally)
 * keeps playing in the background with a media notification.
 */
public class PlaybackService extends Service {

    public interface ServiceListener {
        void onPrepared(int durationMs);
        void onStateChanged();
        void onError(String message);
        void onCompleted();
        void onVideoSize(int width, int height);
        void onBuffering(boolean buffering);
    }

    public static final String ACTION_PLAY_PAUSE = "com.vlcpro.player.action.PLAY_PAUSE";
    public static final String ACTION_NEXT = "com.vlcpro.player.action.NEXT";
    public static final String ACTION_PREV = "com.vlcpro.player.action.PREV";
    public static final String ACTION_CLOSE = "com.vlcpro.player.action.CLOSE";

    private static final String CHANNEL = "playback";
    private static final int NOTIF_ID = 42;

    private final IBinder binder = new LocalBinder();

    private MediaPlayer mp;
    private android.view.SurfaceHolder holder;
    private String[] uris = new String[0];
    private String[] titles = new String[0];
    private int index;
    private long pendingStartMs;
    private float speed = 1f;
    private boolean prepared;
    private boolean released;
    private int state = 0; // 0 idle, 1 preparing, 2 playing, 3 paused, 4 error
    private String sourceOverride;   // alternate source used for error recovery
    private boolean triedAlternate;  // only one automatic fallback per item
    private boolean preparing;
    private final Runnable prepareTimeout = new Runnable() {
        @Override public void run() {
            if (preparing && !prepared && mp != null) {
                if (tryAlternateSource()) return; // recover before giving up
                preparing = false;
                state = 4;
                notifyError("Timed out while opening this file.\n"
                        + "It may be damaged or use a codec your device doesn't support.");
            }
        }
    };

    private ServiceListener listener;
    private AudioEffects effects;
    private AudioManager am;
    private int focusChange;
    private boolean transientPause;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int tickCount;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (mp != null && prepared && isPlaying()) {
                tickCount++;
                if (tickCount % 10 == 0) persistPosition();
                handler.postDelayed(this, 500);
            }
        }
    };

    public class LocalBinder extends Binder {
        public PlaybackService getService() { return PlaybackService.this; }
    }

    private final android.content.BroadcastReceiver noisyReceiver =
            new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context c, Intent intent) {
                    if (android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(
                            intent.getAction()) && isPlaying()) {
                        pauseInternal(); // headphones unplugged
                    }
                }
            };

    @Override public void onCreate() {
        super.onCreate();
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        createChannel();
        try {
            registerReceiver(noisyReceiver,
                    new android.content.IntentFilter(
                            android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        } catch (Throwable ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public boolean onUnbind(Intent intent) {
        listener = null;
        // stop when nothing is playing or background playback is disabled
        if (!prepared) {
            stopSelf();
        } else if (!Prefs.backgroundPlay(this) && isPlaying()) {
            pauseInternal();
            stopSelf();
        } else if (!isPlaying()) {
            persistPosition();
            stopForeground(true);
            stopSelf();
        }
        return true; // allow rebind
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String a = intent.getAction();
            if (ACTION_PLAY_PAUSE.equals(a)) toggle();
            else if (ACTION_NEXT.equals(a)) next();
            else if (ACTION_PREV.equals(a)) prev();
            else if (ACTION_CLOSE.equals(a)) {
                if (mp != null && prepared) pauseInternal();
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        return prepared ? START_STICKY : START_NOT_STICKY;
    }

    // ---------------------------------------------------------------- binder API

    public void setListener(ServiceListener l) { listener = l; }

    public void attach(android.view.SurfaceHolder h) {
        holder = h;
        if (mp != null) {
            try { mp.setDisplay(h); } catch (Exception ignored) {}
        }
    }

    public void detach(android.view.SurfaceHolder h) {
        if (holder == h) {
            holder = null;
            if (mp != null) {
                try { mp.setDisplay(null); } catch (Exception ignored) {}
            }
        }
    }

    public boolean isCurrent(String uri) {
        return prepared && index < uris.length && uris[index].equals(uri);
    }

    public synchronized void play(String[] u, String[] t, int idx, long startMs) {
        if (u == null || u.length == 0) return;
        uris = u;
        titles = t != null && t.length == u.length ? t : u;
        index = Math.max(0, Math.min(idx, u.length - 1));
        pendingStartMs = startMs;
        sourceOverride = null;
        triedAlternate = false;
        releasePlayer();
        prepared = false;
        released = false;
        startPlayer();
    }

    private void startPlayer() {
        if (index >= uris.length) return;
        String uri = (sourceOverride != null) ? sourceOverride : uris[index];
        preparing = true;
        handler.removeCallbacks(prepareTimeout);
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            if (uri.startsWith("/")) {
                mp.setDataSource(uri);
            } else {
                mp.setDataSource(this, Uri.parse(uri));
            }
            if (holder != null) mp.setDisplay(holder);
            mp.setScreenOnWhilePlaying(true);
            mp.setOnPreparedListener(onPrepared);
            mp.setOnErrorListener(onError);
            mp.setOnCompletionListener(onCompletion);
            mp.setOnVideoSizeChangedListener(onVideoSize);
            mp.setOnInfoListener(onInfo);
            state = 1;
            showNotification(true);
            requestFocus();
            mp.prepareAsync();
            handler.postDelayed(prepareTimeout, 12000);
        } catch (Exception e) {
            preparing = false;
            if (tryAlternateSource()) return;
            state = 4;
            notifyError("Cannot open file: " + e.getMessage());
        }
    }

    /**
     * Recovery: when the content:// source fails on this device, retry with the
     * raw file path (and vice versa). One automatic attempt per item.
     */
    private boolean tryAlternateSource() {
        if (triedAlternate || index >= uris.length) return false;
        String original = uris[index];
        String alt = null;
        if (original.startsWith("/")) {
            // path failed — nothing more direct to try
            return false;
        }
        try {
            alt = com.vlcpro.player.VideoRepository.pathForUri(this, original);
        } catch (Throwable ignored) {}
        if (alt == null || alt.length() == 0 || alt.equals(original)) return false;
        triedAlternate = true;
        sourceOverride = alt;
        preparing = false;
        handler.removeCallbacks(prepareTimeout);
        // restart asynchronously — never release the player from inside its
        // own onError callback
        handler.post(new Runnable() {
            @Override public void run() {
                releasePlayer();
                prepared = false;
                startPlayer();
            }
        });
        return true;
    }

    private final MediaPlayer.OnPreparedListener onPrepared = new MediaPlayer.OnPreparedListener() {
        @Override public void onPrepared(MediaPlayer m) {
            if (mp != m) return;
            prepared = true;
            preparing = false;
            handler.removeCallbacks(prepareTimeout);
            // defensive: make sure the current surface is attached
            if (holder != null) {
                try { m.setDisplay(holder); } catch (Exception ignored) {}
            }
            applySpeed(false);
            if (pendingStartMs > 0) {
                try { m.seekTo((int) pendingStartMs); } catch (Exception ignored) {}
                pendingStartMs = 0;
            }
            effects = new AudioEffects(getApplicationContext(), m.getAudioSessionId());
            m.start();
            state = 2;
            tickCount = 0;
            handler.removeCallbacks(ticker);
            handler.postDelayed(ticker, 500);
            updateNotification();
            if (listener != null) listener.onPrepared(m.getDuration());
        }
    };

    private final MediaPlayer.OnErrorListener onError = new MediaPlayer.OnErrorListener() {
        @Override public boolean onError(MediaPlayer m, int what, int extra) {
            if (mp != m) return true;
            preparing = false;
            handler.removeCallbacks(prepareTimeout);
            if (tryAlternateSource()) return true; // automatic recovery
            String msg;
            if (what == MediaPlayer.MEDIA_ERROR_UNKNOWN && extra == MediaPlayer.MEDIA_ERROR_IO) {
                msg = "I/O error while reading the file.";
            } else if (extra == MediaPlayer.MEDIA_ERROR_TIMED_OUT) {
                msg = "Playback timed out. The codec may be unsupported on this device.";
            } else if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) {
                msg = "Media server died. Tap Retry.";
            } else {
                msg = "This file couldn't be played.\n\nThe container or codec may not be supported by your device's media framework.";
            }
            state = 4;
            notifyError(msg);
            return true;
        }
    };

    private final MediaPlayer.OnCompletionListener onCompletion = new MediaPlayer.OnCompletionListener() {
        @Override public void onCompletion(MediaPlayer m) {
            if (mp != m || !prepared) return;
            persistPosition();
            Prefs.clearPos(getApplicationContext(), uris[index]);
            if (Prefs.autoNext(getApplicationContext()) && index < uris.length - 1) {
                index++;
                pendingStartMs = 0;
                releasePlayer();
                prepared = false;
                startPlayer();
            } else {
                state = 3;
                handler.removeCallbacks(ticker);
                updateNotification();
                if (listener != null) listener.onCompleted();
            }
        }
    };

    private final MediaPlayer.OnVideoSizeChangedListener onVideoSize =
            new MediaPlayer.OnVideoSizeChangedListener() {
                @Override public void onVideoSizeChanged(MediaPlayer m, int w, int h) {
                    if (listener != null && w > 0 && h > 0) listener.onVideoSize(w, h);
                }
            };

    private final MediaPlayer.OnInfoListener onInfo = new MediaPlayer.OnInfoListener() {
        @Override public boolean onInfo(MediaPlayer m, int what, int extra) {
            if (listener != null) {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) listener.onBuffering(true);
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) listener.onBuffering(false);
            }
            return true;
        }
    };

    // ------------------------------------------------------------- controls

    public boolean isPlaying() {
        try { return mp != null && prepared && mp.isPlaying(); } catch (Exception e) { return false; }
    }

    public boolean isPrepared() { return prepared; }

    public void toggle() {
        if (!prepared) return;
        if (isPlaying()) pauseInternal(); else resume();
    }

    public void resume() {
        if (!prepared || mp == null) return;
        try {
            mp.start();
            state = 2;
            requestFocus();
            handler.removeCallbacks(ticker);
            handler.postDelayed(ticker, 500);
            updateNotification();
            if (listener != null) listener.onStateChanged();
        } catch (Exception ignored) {}
    }

    public void pauseInternal() {
        if (!prepared || mp == null) return;
        try {
            if (mp.isPlaying()) mp.pause();
            state = 3;
            handler.removeCallbacks(ticker);
            persistPosition();
            abandonFocus();
            updateNotification();
            if (listener != null) listener.onStateChanged();
        } catch (Exception ignored) {}
    }

    public void seekTo(int ms) {
        if (!prepared || mp == null) return;
        try { mp.seekTo(ms); } catch (Exception ignored) {}
    }

    public void seekBy(int deltaMs) {
        if (!prepared || mp == null) return;
        try {
            int target = mp.getCurrentPosition() + deltaMs;
            if (target < 0) target = 0;
            int dur = mp.getDuration();
            if (dur > 0 && target > dur) target = dur;
            mp.seekTo(target);
        } catch (Exception ignored) {}
    }

    public int getCurrentPosition() {
        try { return mp != null && prepared ? mp.getCurrentPosition() : 0; } catch (Exception e) { return 0; }
    }

    public int getDuration() {
        try { return mp != null && prepared ? mp.getDuration() : 0; } catch (Exception e) { return 0; }
    }

    public void next() {
        if (index < uris.length - 1) {
            index++;
            pendingStartMs = 0;
            releasePlayer();
            prepared = false;
            startPlayer();
        }
    }

    public void prev() {
        if (getCurrentPosition() > 3000 || index == 0) {
            seekTo(0);
        } else {
            index--;
            pendingStartMs = 0;
            releasePlayer();
            prepared = false;
            startPlayer();
        }
    }

    public void reopen() {
        if (uris.length == 0) return;
        pendingStartMs = 0;
        releasePlayer();
        prepared = false;
        startPlayer();
    }

    public String getTitle() {
        if (titles != null && index < titles.length && titles[index] != null) {
            String t = titles[index];
            int slash = t.lastIndexOf('/');
            return slash >= 0 ? t.substring(slash + 1) : t;
        }
        return "";
    }

    public String getCurrentUri() {
        return (uris != null && index < uris.length) ? uris[index] : null;
    }

    public int getIndex() { return index; }
    public int getQueueSize() { return uris.length; }

    public float getSpeed() { return speed; }

    public void setSpeed(float s) {
        speed = s;
        applySpeed(true);
        if (listener != null) listener.onStateChanged();
    }

    private void applySpeed(boolean keepPaused) {
        if (mp == null || !prepared) return;
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            boolean wasPlaying = mp.isPlaying();
            android.media.PlaybackParams p = mp.getPlaybackParams();
            p.setSpeed(speed);
            mp.setPlaybackParams(p);
            if (keepPaused && !wasPlaying && mp.isPlaying()) mp.pause();
        } catch (Exception ignored) {}
    }

    public int getAudioSessionId() {
        try { return mp != null ? mp.getAudioSessionId() : 0; } catch (Exception e) { return 0; }
    }

    // audio effect passthrough
    public void setBoostDb(int db) { if (effects != null) effects.setBoost(db); Prefs.setBoostDb(this, db); }
    public void setEqPreset(int idx) { if (effects != null) effects.setEqPreset(idx); Prefs.setEqPreset(this, idx); }
    public void setBassBoost(boolean on) { if (effects != null) effects.setBass(on); Prefs.setBassBoost(this, on); }
    public void setVirtualizer(boolean on) { if (effects != null) effects.setVirtualizer(on); Prefs.setVirtualizer(this, on); }
    public void refreshEffects() {
        if (effects != null) effects.applyPrefs();
    }


    // ------------------------------------------------------------- video scaling & tracks

    public void setScalingMode(int mode) {
        if (mp != null && prepared) {
            try { mp.setVideoScalingMode(mode); } catch (Exception ignored) {}
        }
    }

    private int[] audioTrackMap;

    public String[] getAudioTracks() {
        audioTrackMap = null;
        if (mp == null || !prepared) return null;
        try {
            MediaPlayer.TrackInfo[] infos = mp.getTrackInfo();
            java.util.ArrayList<String> labels = new java.util.ArrayList<>();
            java.util.ArrayList<Integer> map = new java.util.ArrayList<>();
            for (int i = 0; i < infos.length; i++) {
                if (infos[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
                    String lang = infos[i].getLanguage();
                    String suffix = (lang != null && !lang.isEmpty() && !"und".equals(lang))
                            ? " (" + lang + ")" : "";
                    labels.add("Audio " + (labels.size() + 1) + suffix);
                    map.add(i);
                }
            }
            if (labels.isEmpty()) return null;
            int[] m = new int[map.size()];
            for (int i = 0; i < map.size(); i++) m[i] = map.get(i);
            audioTrackMap = m;
            return labels.toArray(new String[0]);
        } catch (Exception e) {
            return null;
        }
    }

    public int getSelectedAudioTrack() {
        if (mp == null || audioTrackMap == null) return -1;
        try {
            int sel = mp.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
            for (int i = 0; i < audioTrackMap.length; i++) {
                if (audioTrackMap[i] == sel) return i;
            }
        } catch (Exception ignored) {}
        return -1;
    }

    public void selectAudioTrack(int listIndex) {
        if (mp == null || audioTrackMap == null || listIndex < 0 || listIndex >= audioTrackMap.length) return;
        try { mp.selectTrack(audioTrackMap[listIndex]); } catch (Exception ignored) {}
    }

    public String[] getEqPresetNames() {
        return effects != null ? effects.presetNames() : new String[0];
    }

    // ------------------------------------------------------------- audio focus

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override public void onAudioFocusChange(int change) {
                    focusChange = change;
                    if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (isPlaying()) { transientPause = true; pauseInternal(); }
                    } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
                        transientPause = false;
                        pauseInternal();
                    } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                        if (transientPause) { transientPause = false; resume(); }
                    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        try { if (mp != null) mp.setVolume(0.3f, 0.3f); } catch (Exception ignored) {}
                        handler.postDelayed(new Runnable() {
                            @Override public void run() {
                                try { if (mp != null) mp.setVolume(1f, 1f); } catch (Exception ignored) {}
                            }
                        }, 2500);
                    }
                }
            };

    @SuppressWarnings("deprecation")
    private void requestFocus() {
        if (am == null) return;
        am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }

    @SuppressWarnings("deprecation")
    private void abandonFocus() {
        if (am == null) return;
        am.abandonAudioFocus(focusListener);
    }

    // ------------------------------------------------------------- position persistence

    private void persistPosition() {
        if (mp == null || !prepared) return;
        try {
            Prefs.savePos(this, uris[index], mp.getCurrentPosition(), mp.getDuration());
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------- notification

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Playback",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification() {
        boolean playing = isPlaying();
        Intent open = new Intent(this, PlayerActivity.class);
        open.setData(Uri.parse("vlcpro://current"));
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent content = PendingIntent.getActivity(this, 1, open, piFlags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
            b.setPriority(Notification.PRIORITY_LOW);
        }
        b.setSmallIcon(R.drawable.ic_play)
                .setContentTitle(getTitle())
                .setContentText(playing ? "Playing" : "Paused")
                .setContentIntent(content)
                .setOngoing(playing)
                .setShowWhen(false);

        b.addAction(notificationAction(R.drawable.ic_prev, "Previous", ACTION_PREV, 2));
        b.addAction(notificationAction(
                playing ? R.drawable.ic_pause : R.drawable.ic_play,
                playing ? "Pause" : "Play", ACTION_PLAY_PAUSE, 3));
        b.addAction(notificationAction(R.drawable.ic_next, "Next", ACTION_NEXT, 4));
        b.addAction(notificationAction(R.drawable.ic_close, "Close", ACTION_CLOSE, 5));

        if (Build.VERSION.SDK_INT < 26 && !playing) {
            // legacy: make it dismissible when paused
            b.setOngoing(false);
        }
        return b.build();
    }

    private Notification.Action notificationAction(int icon, String title, String action, int reqCode) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, reqCode, i, flags);
        return new Notification.Action.Builder(icon, title, pi).build();
    }

    private void showNotification(boolean startForeground) {
        Notification n = buildNotification();
        if (startForeground) {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } else {
                    startForeground(NOTIF_ID, n);
                }
            } catch (Exception e) {
                try { startForeground(NOTIF_ID, n); } catch (Exception ignored) {}
            }
        } else {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, n);
        }
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && prepared) nm.notify(NOTIF_ID, buildNotification());
    }

    // ------------------------------------------------------------- lifecycle

    private void releasePlayer() {
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(prepareTimeout);
        preparing = false;
        if (effects != null) { effects.release(); effects = null; }
        if (mp != null) {
            try { mp.reset(); } catch (Exception ignored) {}
            try { mp.release(); } catch (Exception ignored) {}
            mp = null;
        }
        prepared = false;
    }

    private void notifyError(String msg) {
        handler.removeCallbacks(ticker);
        abandonFocus();
        updateNotification();
        if (listener != null) listener.onError(msg);
    }

    @Override public void onDestroy() {
        persistPosition();
        releasePlayer();
        released = true;
        abandonFocus();
        handler.removeCallbacksAndMessages(null);
        try { unregisterReceiver(noisyReceiver); } catch (Throwable ignored) {}
        stopForeground(true);
        super.onDestroy();
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        // app swiped away: keep playing only if background playback is enabled
        if (!Prefs.backgroundPlay(this)) {
            if (mp != null && prepared && isPlaying()) pauseInternal();
            stopSelf();
        }
        super.onTaskRemoved(rootIntent);
    }
}
