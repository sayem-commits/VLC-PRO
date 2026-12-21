package com.vlcpro.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vlcpro.player.player.SubtitleEngine;
import com.vlcpro.player.service.PlaybackService;

import java.util.ArrayList;
import java.util.List;

/** Full-screen video player with gestures, subtitles, PiP and sleep timer. */
public class PlayerActivity extends Activity
        implements SurfaceHolder.Callback, PlaybackService.ServiceListener {

    public static final String EXTRA_URIS = "uris";
    public static final String EXTRA_TITLES = "titles";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_START = "start";

    /** Build an intent that plays one item (or a window of a queue). */
    public static Intent intentFor(Context c, VideoItem item, List<VideoItem> queue, int index, long startMs) {
        int n = queue != null ? queue.size() : 0;
        String[] uris = new String[Math.max(1, n)];
        String[] titles = new String[Math.max(1, n)];
        int idx = 0;
        if (n == 0) {
            uris[0] = item.uri;
            titles[0] = item.displayTitle();
        } else {
            // cap the queue window around the selected item to stay well under binder limits
            int cap = 300;
            int from = Math.max(0, index - cap / 2);
            int to = Math.min(n, from + cap);
            from = Math.max(0, to - cap);
            uris = new String[to - from];
            titles = new String[to - from];
            for (int i = from; i < to; i++) {
                uris[i - from] = queue.get(i).uri;
                titles[i - from] = queue.get(i).displayTitle();
            }
            idx = index - from;
        }
        Intent i = new Intent(c, PlayerActivity.class);
        i.putExtra(EXTRA_URIS, uris);
        i.putExtra(EXTRA_TITLES, titles);
        i.putExtra(EXTRA_INDEX, idx);
        i.putExtra(EXTRA_START, startMs);
        return i;
    }

    private PlaybackService service;
    private boolean bound;
    private boolean pendingPlay;
    private String[] uris;
    private String[] titles;
    private int startIndex;
    private long startMs;
    private long storedResumeMs; // for "ask" resume mode

    private SurfaceView surface;
    private View controls;
    private ImageButton btnPlay, btnLock, btnLocked, btnPip, btnFs;
    private TextView timeCurrent, timeTotal, titleLabel, speedLabel;
    private SeekBar seekbar;
    private View loadingPanel, errorPanel, gestureFeedback;
    private TextView seekPreview;
    private TextView gestureLabel, errorMsg, loadingLabel;
    private ImageView gestureIcon;
    private TextView subtitleText;

    private final Handler ui = new Handler();
    private boolean prepared;
    private boolean controlsVisible = true;
    private boolean locked;
    private boolean dragging;
    private int videoW, videoH;

    private SubtitleEngine subs;
    private int seekStepMs;

    private GestureDetector gestures;
    private int gestureMode = 0; // 0 none, 1 seek, 2 brightness, 3 volume
    private float gestureStartX, gestureStartY, gestureTotalDx, gestureTotalDy;
    private float startBrightness = -1f;
    private int startVolume = -1;
    private long seekTargetMs;
    private int maxVolumeLimit;

    private boolean sleepEnabled;
    private long sleepAtMs;
    private final Handler sleepHandler = new Handler();

    private boolean pipActive;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateProgress();
            ui.postDelayed(this, 500);
        }
    };

    private final Runnable hideControls = new Runnable() {
        @Override public void run() {
            if (prepared && service != null && service.isPlaying() && !locked && !dragging) {
                setControlsVisible(false);
            }
        }
    };

    // ---------------------------------------------------------------- lifecycle

    @Override protected void onCreate(Bundle b) {
        setTheme(R.style.Theme_VlcPro_Player);
        super.onCreate(b);
        setContentView(R.layout.activity_player);
        readIntent(getIntent());

        surface = (SurfaceView) findViewById(R.id.surface);
        controls = findViewById(R.id.controls);
        btnPlay = (ImageButton) findViewById(R.id.btn_play);
        btnLock = (ImageButton) findViewById(R.id.btn_lock);
        btnLocked = (ImageButton) findViewById(R.id.btn_locked);
        btnPip = (ImageButton) findViewById(R.id.btn_pip);
        btnFs = (ImageButton) findViewById(R.id.btn_fullscreen);
        timeCurrent = (TextView) findViewById(R.id.time_current);
        timeTotal = (TextView) findViewById(R.id.time_total);
        titleLabel = (TextView) findViewById(R.id.title);
        speedLabel = (TextView) findViewById(R.id.speed_label);
        seekbar = (SeekBar) findViewById(R.id.seekbar);
        loadingPanel = findViewById(R.id.loading_panel);
        errorPanel = findViewById(R.id.error_panel);
        gestureFeedback = findViewById(R.id.gesture_feedback);
        seekPreview = (TextView) findViewById(R.id.seek_preview);
        gestureLabel = (TextView) findViewById(R.id.gesture_label);
        gestureIcon = (ImageView) findViewById(R.id.gesture_icon);
        errorMsg = (TextView) findViewById(R.id.error_msg);
        loadingLabel = (TextView) findViewById(R.id.loading_label);
        subtitleText = (TextView) findViewById(R.id.subtitle_text);

        seekStepMs = Prefs.seekStepMs(this);
        maxVolumeLimit = Math.max(1, Math.round(
                ((AudioManager) getSystemService(AUDIO_SERVICE)).getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        * Prefs.maxVolumePct(this) / 100f));

        if (titles != null && startIndex < titles.length && titles[startIndex] != null) {
            titleLabel.setText(titles[startIndex]);
        }
        if (Build.VERSION.SDK_INT >= 24) {
            btnPip.setVisibility(View.VISIBLE);
        } else {
            btnPip.setVisibility(View.GONE);
        }

        Ui.tintAccents(findViewById(R.id.player_root), Prefs.accent(this));
        if (Prefs.keepScreenOn(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        applyOrientation();
        Prefs.applyImmersive(this);

        surface.getHolder().addCallback(this);
        setupControls();
        setupGestures();

        subs = new SubtitleEngine(this, subtitleText);
        subs.applyStyle();
        subs.setPositionSource(new SubtitleEngine.PositionSource() {
            @Override public int currentPositionMs() {
                return service != null ? service.getCurrentPosition() : 0;
            }
            @Override public boolean isPlaying() {
                return service != null && service.isPlaying();
            }
        });

        Intent svc = new Intent(this, PlaybackService.class);
        startService(svc);
        bindService(svc, connection, BIND_AUTO_CREATE);
    }

    private void readIntent(Intent i) {
        if (i == null) return;
        uris = i.getStringArrayExtra(EXTRA_URIS);
        titles = i.getStringArrayExtra(EXTRA_TITLES);
        startIndex = i.getIntExtra(EXTRA_INDEX, 0);
        startMs = i.getLongExtra(EXTRA_START, 0);

        // Opened from a file manager / another app (ACTION_VIEW or ACTION_SEND):
        // there are no queue extras, only a data URI — build a one-item queue.
        if (uris == null || uris.length == 0) {
            Uri data = i.getData();
            if (data == null && Intent.ACTION_SEND.equals(i.getAction())) {
                try {
                    Object stream = i.getParcelableExtra(Intent.EXTRA_STREAM);
                    if (stream instanceof Uri) data = (Uri) stream;
                } catch (Throwable ignored) {}
            }
            if (data != null) {
                String u;
                if ("file".equals(data.getScheme()) && data.getPath() != null) {
                    u = data.getPath(); // raw path — service plays it directly
                } else {
                    u = data.toString();
                }
                uris = new String[]{u};
                titles = new String[]{resolveDisplayName(data)};
                startIndex = 0;
            }
        }
        if (uris != null && uris.length > 0) {
            pendingPlay = true;
            String uri = uris[startIndex];
            int mode = Prefs.resumeMode(this);
            storedResumeMs = 0;
            if (startMs <= 0 && mode != 2) {
                long pos = Prefs.getPos(this, uri);
                if (pos > 5000) {
                    if (mode == 0) startMs = pos;
                    else storedResumeMs = pos;
                }
            }
        }
    }

    private String resolveDisplayName(Uri data) {
        String name = null;
        try {
            android.database.Cursor c = getContentResolver().query(data,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (idx >= 0) name = c.getString(idx);
                    }
                } finally { c.close(); }
            }
        } catch (Throwable ignored) {}
        if (name == null) name = data.getLastPathSegment();
        if (name == null) name = "Video";
        return name;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readIntent(intent);
        if (pendingPlay && service != null) startPendingPlay();
        if (titles != null && startIndex < titles.length) titleLabel.setText(titles[startIndex]);
    }

    @Override protected void onResume() {
        super.onResume();
        Prefs.applyImmersive(this);
        if (prepared) ui.postDelayed(tick, 300);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(tick);
        ui.removeCallbacks(hideControls);
        persistPosition();
        super.onPause();
    }

    @Override protected void onStop() {
        if (!pipActive && !Prefs.backgroundPlay(this) && service != null) {
            service.pauseInternal();
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        persistPosition();
        if (subs != null) subs.release();
        sleepHandler.removeCallbacksAndMessages(null);
        if (bound) {
            if (service != null) service.setListener(null);
            unbindService(connection);
            bound = false;
        }
        super.onDestroy();
    }

    private void persistPosition() {
        if (service != null && prepared && uris != null && startIndex < uris.length) {
            Prefs.savePos(this, uris[startIndex], service.getCurrentPosition(), service.getDuration());
        }
    }

    // ---------------------------------------------------------------- service

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((PlaybackService.LocalBinder) binder).getService();
            bound = true;
            service.setListener(PlayerActivity.this);
            if (surface.getHolder() != null) service.attach(surface.getHolder());
            startPendingPlay();
            syncFullUi();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            bound = false;
        }
    };

    private void startPendingPlay() {
        if (!pendingPlay || service == null || uris == null || uris.length == 0) return;
        pendingPlay = false;
        prepared = false;
        loadingPanel.setVisibility(View.VISIBLE);
        errorPanel.setVisibility(View.GONE);
        service.play(uris, titles, startIndex, startMs);
        resolveSubtitles();
    }

    private void resolveSubtitles() {
        if (uris == null || startIndex >= uris.length) return;
        final String uri = uris[startIndex];
        VideoRepository.resolvePathAsync(this, uri, new VideoRepository.Callback<String>() {
            @Override public void onResult(String path) {
                if (subs != null && service != null && uri.equals(service.getCurrentUri())) {
                    subs.findFor(path);
                    subs.start();
                }
            }
        });
    }

    // ------------------------------------------------------------- callbacks

    @Override public void onPrepared(int durationMs) {
        prepared = true;
        loadingPanel.setVisibility(View.GONE);
        errorPanel.setVisibility(View.GONE);
        timeTotal.setText(Ui.time(durationMs));
        seekbar.setProgress(0);
        setControlsVisible(true);
        if (storedResumeMs > 0 && service != null) {
            final long resumeAt = storedResumeMs;
            storedResumeMs = 0;
            new AlertDialog.Builder(this)
                    .setTitle("Resume playback?")
                    .setMessage("Continue from " + Ui.time(resumeAt) + "?")
                    .setPositiveButton("Resume", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            if (service != null) service.seekTo((int) resumeAt);
                        }
                    })
                    .setNegativeButton("Start over", null)
                    .show();
        }
        if (subs != null) subs.start();
        ui.postDelayed(tick, 300);
    }

    @Override public void onStateChanged() {
        updatePlayButton();
        updateSpeedLabel();
    }

    @Override public void onError(String message) {
        prepared = false;
        loadingPanel.setVisibility(View.GONE);
        errorMsg.setText(message);
        errorPanel.setVisibility(View.VISIBLE);
        setControlsVisible(false);
        if (subs != null) subs.stop();
    }

    @Override public void onCompleted() {
        prepared = true;
        setControlsVisible(true);
        updatePlayButton();
    }

    @Override public void onVideoSize(int w, int h) {
        videoW = w;
        videoH = h;
    }

    @Override public void onBuffering(boolean buffering) {
        if (errorPanel.getVisibility() == View.VISIBLE) return;
        loadingLabel.setText(buffering ? "Buffering…" : "Loading…");
        loadingPanel.setVisibility(buffering && !prepared ? View.VISIBLE
                : buffering ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------- surface

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (service != null) service.attach(holder);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) {}

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (service != null) service.detach(holder);
    }

    // ---------------------------------------------------------------- controls UI

    private void setupControls() {
        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (service != null) service.toggle();
                restartHide();
            }
        });
        findViewById(R.id.btn_rew).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (service != null) service.seekBy(-seekStepMs);
                flashGesture(R.drawable.ic_rew, "-" + (seekStepMs / 1000) + "s");
                restartHide();
            }
        });
        findViewById(R.id.btn_fwd).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (service != null) service.seekBy(seekStepMs);
                flashGesture(R.drawable.ic_fwd, "+" + (seekStepMs / 1000) + "s");
                restartHide();
            }
        });
        btnLock.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                locked = true;
                setControlsVisible(false);
                btnLocked.setVisibility(View.VISIBLE);
            }
        });
        btnLocked.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                locked = false;
                btnLocked.setVisibility(View.GONE);
                setControlsVisible(true);
            }
        });
        btnPip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { enterPip(); }
        });
        btnFs.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean landscape = isLandscape();
                setRequestedOrientation(landscape
                        ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                btnFs.setImageResource(landscape ? R.drawable.ic_fullscreen : R.drawable.ic_fullscreen_exit);
            }
        });
        findViewById(R.id.btn_more).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMoreMenu(v); }
        });
        findViewById(R.id.btn_error_retry).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                errorPanel.setVisibility(View.GONE);
                loadingPanel.setVisibility(View.VISIBLE);
                if (service != null) service.reopen();
                resolveSubtitles();
            }
        });
        findViewById(R.id.btn_error_close).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        seekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && service != null && service.getDuration() > 0) {
                    long target = (long) progress * service.getDuration() / 1000;
                    timeCurrent.setText(Ui.time(target));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                if (service != null && service.getDuration() > 0) {
                    service.seekTo((int) ((long) sb.getProgress() * service.getDuration() / 1000));
                }
                restartHide();
            }
        });
        Ui.tintProgress(seekbar, Prefs.accent(this));
        updatePlayButton();
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void applyOrientation() {
        int mode = Prefs.orientationMode(this);
        if (mode == 1) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else if (mode == 2) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        }
    }

    private void setControlsVisible(boolean visible) {
        if (visible) {
            if (controls.getVisibility() != View.VISIBLE) {
                controls.setAlpha(0f);
                controls.setVisibility(View.VISIBLE);
                controls.animate().alpha(1f).setDuration(150).start();
            }
            controlsVisible = true;
            restartHide();
        } else {
            controlsVisible = false;
            controls.animate().alpha(0f).setDuration(150)
                    .withEndAction(new Runnable() {
                        @Override public void run() { controls.setVisibility(View.GONE); controls.setAlpha(1f); }
                    }).start();
        }
    }

    private void restartHide() {
        ui.removeCallbacks(hideControls);
        if (prepared && service != null && service.isPlaying() && !locked) {
            ui.postDelayed(hideControls, 4000);
        }
    }

    private void updatePlayButton() {
        boolean playing = service != null && service.isPlaying();
        btnPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        if (controlsVisible) restartHide();
    }

    private void updateSpeedLabel() {
        if (service == null) return;
        float s = service.getSpeed();
        if (Math.abs(s - 1f) < 0.01f) {
            speedLabel.setVisibility(View.GONE);
        } else {
            speedLabel.setVisibility(View.VISIBLE);
            speedLabel.setText(String.format(java.util.Locale.US, "%.2fx speed", s));
        }
    }

    private void updateProgress() {
        if (service == null || !prepared) return;
        int dur = service.getDuration();
        int pos = service.getCurrentPosition();
        timeTotal.setText(Ui.time(dur));
        timeCurrent.setText(Ui.time(pos));
        if (!dragging && dur > 0) {
            seekbar.setProgress((int) ((long) pos * 1000 / dur));
        }
        if (sleepEnabled && System.currentTimeMillis() >= sleepAtMs) {
            sleepEnabled = false;
            service.pauseInternal();
            Ui.toast(this, "Sleep timer ended playback");
        }
        if (controlsVisible && service.isPlaying()) restartHide();
    }

    // ---------------------------------------------------------------- gestures

    private void setupGestures() {
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }

            private final Runnable singleTapToggle = new Runnable() {
                @Override public void run() {
                    if (locked) return;
                    if (controlsVisible) setControlsVisible(false);
                    else setControlsVisible(true);
                }
            };

            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (locked) return false;
                // delay so a double-tap does not also toggle the controls
                ui.removeCallbacks(singleTapToggle);
                ui.postDelayed(singleTapToggle, 230);
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                if (locked || service == null) return false;
                ui.removeCallbacks(singleTapToggle);
                float w = findViewById(R.id.player_root).getWidth();
                if (e.getX() < w / 2f) {
                    service.seekBy(-seekStepMs);
                    flashGesture(R.drawable.ic_rew, "-" + (seekStepMs / 1000) + "s");
                } else {
                    service.seekBy(seekStepMs);
                    flashGesture(R.drawable.ic_fwd, "+" + (seekStepMs / 1000) + "s");
                }
                return true;
            }

            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (locked || service == null || e1 == null) return false;
                View root = findViewById(R.id.player_root);
                float rw = Math.max(1, root.getWidth());
                float rh = Math.max(1, root.getHeight());
                float sens = Prefs.gestureSensitivity(PlayerActivity.this);

                if (gestureMode == 0) {
                    gestureTotalDx += -dx;
                    gestureTotalDy += -dy;
                    if (Math.abs(gestureTotalDx) > 24 || Math.abs(gestureTotalDy) > 24) {
                        if (Math.abs(gestureTotalDx) > Math.abs(gestureTotalDy)) {
                            gestureMode = 1; // seek
                            seekTargetMs = service.getCurrentPosition();
                            seekPreview.setVisibility(View.VISIBLE);
                            gestureFeedback.setVisibility(View.GONE);
                        } else {
                            gestureMode = e1.getX() < rw / 2f ? 2 : 3; // brightness / volume
                            startBrightness = currentBrightness();
                            startVolume = ((AudioManager) getSystemService(AUDIO_SERVICE))
                                    .getStreamVolume(AudioManager.STREAM_MUSIC);
                            gestureFeedback.setVisibility(View.VISIBLE);
                            seekPreview.setVisibility(View.GONE);
                        }
                    } else {
                        return true;
                    }
                }

                if (gestureMode == 1) {
                    gestureTotalDx += -dx;
                    int dur = service.getDuration();
                    long delta = (long) (gestureTotalDx / rw * dur * sens);
                    seekTargetMs = Math.max(0, Math.min(dur, seekTargetMs + (long) (-dx / rw * dur * sens)));
                    seekPreview.setText(Ui.time(seekTargetMs));
                    // move preview horizontally with the finger
                    android.widget.FrameLayout.LayoutParams lp =
                            (android.widget.FrameLayout.LayoutParams) seekPreview.getLayoutParams();
                    lp.gravity = android.view.Gravity.CENTER_VERTICAL
                            | (e2.getX() > rw / 2f ? android.view.Gravity.END : android.view.Gravity.START);
                    lp.leftMargin = 0; lp.rightMargin = Ui.dp(PlayerActivity.this, 32);
                    seekPreview.setLayoutParams(lp);
                } else if (gestureMode == 2) {
                    gestureTotalDy += -dy;
                    float start = startBrightness < 0f ? 0.5f : startBrightness;
                    float b = start + (gestureTotalDy / rh) * 1.2f * sens;
                    b = Math.max(0.01f, Math.min(1f, b));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = b;
                    getWindow().setAttributes(lp);
                    gestureIcon.setImageResource(R.drawable.ic_brightness);
                    gestureLabel.setText(Math.round(b * 100) + "%");
                } else if (gestureMode == 3) {
                    gestureTotalDy += -dy;
                    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                    int steps = Math.round((gestureTotalDy / rh) * maxVolumeLimit * 1.4f * sens);
                    int vol = Math.max(0, Math.min(maxVolumeLimit, startVolume + steps));
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0);
                    gestureIcon.setImageResource(R.drawable.ic_volume);
                    gestureLabel.setText(Math.round(vol * 100f / maxVolumeLimit) + "%");
                }
                return true;
            }

            @Override public void onShowPress(MotionEvent e) {}
        });

        View root = findViewById(R.id.player_root);
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP
                        || event.getAction() == MotionEvent.ACTION_CANCEL) {
                    finishGesture();
                }
                return gestures.onTouchEvent(event);
            }
        });
    }

    private void finishGesture() {
        if (gestureMode == 1 && service != null) {
            service.seekTo((int) seekTargetMs);
            seekPreview.setVisibility(View.GONE);
        } else if (gestureMode == 2 || gestureMode == 3) {
            gestureFeedback.setVisibility(View.GONE);
        }
        gestureMode = 0;
        gestureTotalDx = 0;
        gestureTotalDy = 0;
        startBrightness = -1f;
        startVolume = -1;
    }

    private float currentBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (lp.screenBrightness >= 0f) return lp.screenBrightness;
        try {
            int b = android.provider.Settings.System.getInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS);
            return Math.max(0.01f, b / 255f);
        } catch (Exception e) {
            return 0.5f;
        }
    }

    private final Handler flashHandler = new Handler();
    private void flashGesture(final int iconRes, final String label) {
        gestureIcon.setImageResource(iconRes);
        gestureLabel.setText(label);
        gestureFeedback.setVisibility(View.VISIBLE);
        seekPreview.setVisibility(View.GONE);
        flashHandler.removeCallbacksAndMessages(null);
        flashHandler.postDelayed(new Runnable() {
            @Override public void run() { gestureFeedback.setVisibility(View.GONE); }
        }, 700);
    }

    // ---------------------------------------------------------------- menus

    private void showMoreMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Playback speed");
        pm.getMenu().add(0, 2, 0, "Aspect ratio");
        pm.getMenu().add(0, 3, 0, "Audio track");
        pm.getMenu().add(0, 4, 0, "Subtitles");
        pm.getMenu().add(0, 5, 0, "Audio effects");
        pm.getMenu().add(0, 6, 0, "Sleep timer" + (sleepEnabled ? " (" + remainingSleep() + ")" : ""));
        pm.getMenu().add(0, 7, 0, "Screen orientation");
        pm.getMenu().add(0, 8, 0, Prefs.keepScreenOn(this) ? "Screen: always on" : "Screen: system timeout");
        pm.getMenu().add(0, 9, 0, "Video details");
        pm.getMenu().add(0, 10, 0, "Restart from beginning");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case 1: showSpeedDialog(); return true;
                    case 2: showAspectDialog(); return true;
                    case 3: showAudioTrackDialog(); return true;
                    case 4: showSubtitleMenu(); return true;
                    case 5: showAudioEffectsDialog(); return true;
                    case 6: showSleepDialog(); return true;
                    case 7: showOrientationDialog(); return true;
                    case 8:
                        boolean on = !Prefs.keepScreenOn(PlayerActivity.this);
                        Prefs.setKeepScreenOn(PlayerActivity.this, on);
                        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        Ui.toast(PlayerActivity.this, on ? "Screen will stay on" : "Screen will time out");
                        return true;
                    case 9: showDetailsDialog(); return true;
                    case 10:
                        if (service != null) service.seekTo(0);
                        return true;
                }
                return false;
            }
        });
        pm.show();
    }

    private void showSpeedDialog() {
        final String[] labels = {"0.25x", "0.5x", "0.75x", "1.0x (normal)", "1.25x", "1.5x", "1.75x", "2.0x", "2.5x", "3.0x", "4.0x"};
        final float[] values = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f};
        if (service == null || Build.VERSION.SDK_INT < 23) {
            Ui.toast(this, "Speed control needs Android 6.0+");
            return;
        }
        int cur = 3;
        for (int i = 0; i < values.length; i++) {
            if (Math.abs(values[i] - service.getSpeed()) < 0.01f) cur = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Playback speed")
                .setSingleChoiceItems(labels, cur, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (service != null) service.setSpeed(values[which]);
                        updateSpeedLabel();
                        d.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAspectDialog() {
        final String[] labels = {"Fit screen (letterbox)", "Crop to fill"};
        final int[] modes = {
                android.media.MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT,
                android.media.MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
        };
        int cur = currentAspect == modes[1] ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("Aspect ratio")
                .setSingleChoiceItems(labels, cur, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        applyAspect(modes[which]);
                        d.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private int currentAspect = android.media.MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT;

    private void applyAspect(int mode) {
        if (service == null) return;
        currentAspect = mode;
        service.setScalingMode(mode);
    }

    private void showAudioTrackDialog() {
        if (service == null) return;
        String[] tracks = service.getAudioTracks();
        if (tracks == null || tracks.length == 0) {
            Ui.toast(this, "No selectable audio tracks");
            return;
        }
        final int selected = service.getSelectedAudioTrack();
        new AlertDialog.Builder(this)
                .setTitle("Audio track")
                .setSingleChoiceItems(tracks, selected, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (service != null) service.selectAudioTrack(which);
                        d.dismiss();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showSubtitleMenu() {
        if (subs == null) return;
        List<String> names = subs.fileNames();
        String[] items;
        if (names.isEmpty()) {
            items = new String[]{
                    "Subtitles: " + (Prefs.subsOn(this) ? "on" : "off"),
                    "Subtitle sync: -500 ms",
                    "Subtitle sync: +500 ms",
                    "Subtitle sync: reset",
                    "Text size: smaller",
                    "Text size: larger",
                    "Move to top / bottom",
                    "No subtitle files found (.srt/.vtt/.ass)"
            };
        } else {
            items = new String[names.size() + 7];
            for (int i = 0; i < names.size(); i++) items[i] = "📄 " + names.get(i);
            int b = names.size();
            items[b] = "Subtitles: " + (Prefs.subsOn(this) ? "on" : "off");
            items[b + 1] = "Subtitle sync: -500 ms";
            items[b + 2] = "Subtitle sync: +500 ms";
            items[b + 3] = "Subtitle sync: reset";
            items[b + 4] = "Text size: smaller";
            items[b + 5] = "Text size: larger";
            items[b + 6] = "Move to top / bottom";
        }
        final int fileCount = names.size();
        new AlertDialog.Builder(this)
                .setTitle("Subtitles")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which < fileCount) {
                            subs.pickFile(which);
                            Prefs.setSubsOn(PlayerActivity.this, true);
                            return;
                        }
                        int act = which - fileCount;
                        switch (act) {
                            case 0: {
                                boolean on = !Prefs.subsOn(PlayerActivity.this);
                                Prefs.setSubsOn(PlayerActivity.this, on);
                                subs.applyStyle();
                                break;
                            }
                            case 1: subs.setDelay(subs.getDelay() - 500);
                                Ui.toast(PlayerActivity.this, "Subtitle sync " + subs.getDelay() + " ms"); break;
                            case 2: subs.setDelay(subs.getDelay() + 500);
                                Ui.toast(PlayerActivity.this, "Subtitle sync " + subs.getDelay() + " ms"); break;
                            case 3: subs.setDelay(0);
                                Ui.toast(PlayerActivity.this, "Subtitle sync reset"); break;
                            case 4: {
                                int s = Math.max(12, Prefs.subSize(PlayerActivity.this) - 2);
                                Prefs.setSubSize(PlayerActivity.this, s);
                                subs.applyStyle();
                                break;
                            }
                            case 5: {
                                int s = Math.min(34, Prefs.subSize(PlayerActivity.this) + 2);
                                Prefs.setSubSize(PlayerActivity.this, s);
                                subs.applyStyle();
                                break;
                            }
                            case 6: {
                                int p = Prefs.subPosition(PlayerActivity.this) == 0 ? 1 : 0;
                                Prefs.setSubPosition(PlayerActivity.this, p);
                                subs.applyStyle();
                                break;
                            }
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAudioEffectsDialog() {
        if (service == null) return;
        final Context c = this;
        View panel = getLayoutInflater().inflate(android.R.layout.simple_list_item_1, null);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(this, 24), Ui.dp(this, 8), Ui.dp(this, 24), Ui.dp(this, 8));

        final String[] boostLabels = {"Off", "+3 dB", "+6 dB", "+9 dB", "+12 dB", "+15 dB"};
        TextView boostTitle = new TextView(this);
        boostTitle.setText("Volume boost");
        boostTitle.setTextColor(getResources().getColor(R.color.text_primary));
        wrap.addView(boostTitle);
        final android.widget.SeekBar boostBar = new android.widget.SeekBar(this);
        boostBar.setMax(boostLabels.length - 1);
        boostBar.setProgress(Prefs.boostDb(c) / 3);
        Ui.tintProgress(boostBar, Prefs.accent(c));
        wrap.addView(boostBar);
        final TextView boostVal = new TextView(this);
        boostVal.setTextColor(getResources().getColor(R.color.text_secondary));
        boostVal.setText(boostLabels[Math.min(boostBar.getProgress(), boostLabels.length - 1)]);
        wrap.addView(boostVal);
        boostBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                int db = p * 3;
                service.setBoostDb(db);
                boostVal.setText(boostLabels[Math.min(p, boostLabels.length - 1)]);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        TextView eqTitle = new TextView(this);
        eqTitle.setText("\nEqualizer preset");
        eqTitle.setTextColor(getResources().getColor(R.color.text_primary));
        wrap.addView(eqTitle);

        final String[] presets = service.getEqPresetNames();
        if (presets.length == 0) {
            TextView none = new TextView(this);
            none.setText("Not supported on this device");
            none.setTextColor(getResources().getColor(R.color.text_secondary));
            wrap.addView(none);
        } else {
            final String[] withOff = new String[presets.length + 1];
            withOff[0] = "Off";
            System.arraycopy(presets, 0, withOff, 1, presets.length);
            final int curEq = Prefs.eqPreset(c) + 1;
            TextView eqVal = new TextView(this);
            eqVal.setText(withOff[Math.min(curEq, withOff.length - 1)]);
            eqVal.setTextColor(getResources().getColor(R.color.accent));
            wrap.addView(eqVal);
            eqVal.setOnClickListener(new View.OnClickListener() {
                int sel = curEq;
                @Override public void onClick(View v) {
                    new AlertDialog.Builder(PlayerActivity.this)
                            .setTitle("Equalizer")
                            .setSingleChoiceItems(withOff, sel, new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    sel = w;
                                    eqVal.setText(withOff[w]);
                                    service.setEqPreset(w - 1);
                                    d.dismiss();
                                }
                            })
                            .show();
                }
            });
        }

        final android.widget.Switch bass = new android.widget.Switch(this);
        bass.setText("Bass boost");
        bass.setChecked(Prefs.bassBoost(c));
        bass.setTextColor(getResources().getColor(R.color.text_primary));
        bass.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                service.setBassBoost(on);
            }
        });
        wrap.addView(bass);

        final android.widget.Switch virt = new android.widget.Switch(this);
        virt.setText("Virtualizer (surround)");
        virt.setChecked(Prefs.virtualizer(c));
        virt.setTextColor(getResources().getColor(R.color.text_primary));
        virt.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                service.setVirtualizer(on);
            }
        });
        wrap.addView(virt);

        new AlertDialog.Builder(this)
                .setTitle("Audio effects")
                .setView(wrap)
                .setPositiveButton(R.string.done, null)
                .show();
    }

    private void showSleepDialog() {
        final String[] labels = {"Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "90 minutes", "End of video"};
        new AlertDialog.Builder(this)
                .setTitle("Sleep timer")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            sleepEnabled = false;
                            Ui.toast(PlayerActivity.this, "Sleep timer off");
                        } else if (which == labels.length - 1) {
                            sleepEnabled = true;
                            sleepAtMs = Long.MAX_VALUE;
                            Ui.toast(PlayerActivity.this, "Will stop at end of video");
                        } else {
                            long[] mins = {0, 15, 30, 45, 60, 90};
                            sleepEnabled = true;
                            sleepAtMs = System.currentTimeMillis() + mins[which] * 60000L;
                            Ui.toast(PlayerActivity.this, "Sleep in " + mins[which] + " min");
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private String remainingSleep() {
        if (sleepAtMs == Long.MAX_VALUE) return "end";
        long left = Math.max(0, sleepAtMs - System.currentTimeMillis());
        return (left / 60000) + "m";
    }

    private void showOrientationDialog() {
        final String[] labels = {"Sensor (auto)", "Landscape", "Portrait"};
        new AlertDialog.Builder(this)
                .setTitle("Screen orientation")
                .setSingleChoiceItems(labels, Prefs.orientationMode(this),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                Prefs.setOrientationMode(PlayerActivity.this, which);
                                applyOrientation();
                                d.dismiss();
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showDetailsDialog() {
        if (service == null) return;
        String uri = service.getCurrentUri();
        if (uri == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(service.getTitle()).append("\n\n");
        sb.append("Duration: ").append(Ui.time(service.getDuration())).append("\n");
        sb.append("Position: ").append(Ui.time(service.getCurrentPosition())).append("\n");
        sb.append("Speed: ").append(service.getSpeed()).append("x\n");
        if (videoW > 0) sb.append("Video size: ").append(videoW).append(" × ").append(videoH).append("\n");
        if (subs != null && subs.currentFileName() != null) {
            sb.append("Subtitle: ").append(subs.currentFileName()).append("\n");
        }
        sb.append("\nSource:\n").append(uri);
        new AlertDialog.Builder(this)
                .setTitle("Details")
                .setMessage(sb.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // ---------------------------------------------------------------- PiP / config

    private void enterPip() {
        if (Build.VERSION.SDK_INT < 24 || service == null) return;
        try {
            int w = videoW > 0 ? videoW : 16;
            int h = videoH > 0 ? videoH : 9;
            Rational r = new Rational(w, h);
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.PictureInPictureParams params =
                        new android.app.PictureInPictureParams.Builder().setAspectRatio(r).build();
                enterPictureInPictureMode(params);
            } else {
                enterPictureInPictureMode();
            }
            pipActive = true;
            setControlsVisible(false);
        } catch (Exception e) {
            Ui.toast(this, "Picture-in-picture not available");
        }
    }

    @Override public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
                                                        Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        pipActive = isInPictureInPictureMode;
        if (isInPictureInPictureMode) setControlsVisible(false);
    }

    @SuppressWarnings("deprecation")
    @Override public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
        pipActive = isInPictureInPictureMode;
        if (isInPictureInPictureMode) setControlsVisible(false);
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Prefs.applyImmersive(this);
        boolean landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE;
        btnFs.setImageResource(landscape ? R.drawable.ic_fullscreen : R.drawable.ic_fullscreen_exit);
        if (controls.getVisibility() == View.VISIBLE) setControlsVisible(true);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Prefs.applyImmersive(this);
    }

    // ---------------------------------------------------------------- keys

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (service == null) return super.onKeyDown(keyCode, event);
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                service.toggle(); return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                service.resume(); return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                service.pauseInternal(); return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                service.next(); return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                service.prev(); return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                service.seekBy(seekStepMs); return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                service.seekBy(-seekStepMs); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                service.seekBy(-seekStepMs); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                service.seekBy(seekStepMs); return true;
            case KeyEvent.KEYCODE_BACK:
                finish(); return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void syncFullUi() {
        if (service == null) return;
        prepared = service.isPrepared();
        if (titles != null && startIndex < titles.length) titleLabel.setText(titles[startIndex]);
        updatePlayButton();
        updateSpeedLabel();
        if (prepared) {
            loadingPanel.setVisibility(View.GONE);
            errorPanel.setVisibility(View.GONE);
            timeTotal.setText(Ui.time(service.getDuration()));
            timeCurrent.setText(Ui.time(service.getCurrentPosition()));
            // restart the progress loop and subtitles after a rebind
            // (otherwise the UI stays frozen when returning from the
            //  notification or recents)
            ui.removeCallbacks(tick);
            ui.postDelayed(tick, 300);
            if (subs != null) subs.start();
            restartHide();
        } else if (!pendingPlay) {
            // rebind while idle: nothing to play
            loadingPanel.setVisibility(View.GONE);
        }
    }
}
