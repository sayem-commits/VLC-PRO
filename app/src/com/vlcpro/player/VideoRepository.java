package com.vlcpro.player;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Async MediaStore queries and file operations. */
public final class VideoRepository {

    public interface Callback<T> {
        void onResult(T data);
    }

    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private VideoRepository() {}

    private static <T> void post(Callback<T> cb, T data) {
        MAIN.post(new Runnable() {
            @Override public void run() { cb.onResult(data); }
        });
    }

    public static void loadVideos(final Context ctx, final Callback<List<VideoItem>> cb) {
        IO.execute(new Runnable() {
            @Override public void run() { post(cb, queryVideos(ctx)); }
        });
    }

    public static List<VideoItem> queryVideos(Context ctx) {
        List<VideoItem> out = new ArrayList<>();
        String[] proj = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        };
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                    MediaStore.Video.Media.DATE_ADDED + " DESC");
            if (c != null) {
                int idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                int dnIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
                int tIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE);
                int dIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION);
                int sIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE);
                int daIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED);
                int pIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA);
                int mIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE);
                int bIdx = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);
                while (c.moveToNext()) {
                    long dur = c.getLong(dIdx);
                    long size = c.getLong(sIdx);
                    if (dur <= 0 || size <= 0) continue;
                    VideoItem v = new VideoItem();
                    v.id = c.getString(idIdx);
                    v.uri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(v.id)).toString();
                    v.displayName = c.getString(dnIdx);
                    v.title = c.getString(tIdx);
                    v.durationMs = dur;
                    v.sizeBytes = size;
                    v.dateAddedSec = c.getLong(daIdx);
                    v.path = c.getString(pIdx);
                    v.mime = c.getString(mIdx);
                    if (bIdx >= 0) v.bucket = c.getString(bIdx);
                    if (v.displayName == null && v.title != null) v.displayName = v.title;
                    out.add(v);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    /** Folder (bucket) summary. */
    public static class Folder {
        public String name;
        public int count;
        public long size;
        public long latestSec;
        public VideoItem cover;
    }

    public static List<Folder> foldersOf(List<VideoItem> videos) {
        Map<String, Folder> map = new LinkedHashMap<>();
        for (VideoItem v : videos) {
            String name = v.folderName();
            Folder f = map.get(name);
            if (f == null) {
                f = new Folder();
                f.name = name;
                map.put(name, f);
            }
            f.count++;
            f.size += v.sizeBytes;
            if (v.dateAddedSec >= f.latestSec) {
                f.latestSec = v.dateAddedSec;
                f.cover = v;
            }
        }
        List<Folder> out = new ArrayList<>(map.values());
        Collections.sort(out, new Comparator<Folder>() {
            @Override public int compare(Folder a, Folder b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    public static List<VideoItem> inFolder(List<VideoItem> videos, String folder) {
        List<VideoItem> out = new ArrayList<>();
        for (VideoItem v : videos) {
            if (v.folderName().equals(folder)) out.add(v);
        }
        return out;
    }

    /** Continue-watching entries, newest first. */
    public static List<VideoItem> continueList(Context ctx, List<VideoItem> all) {
        Map<String, ?> positions = Prefs.allPositions(ctx);
        Map<String, VideoItem> byKey = new LinkedHashMap<>();
        for (VideoItem v : all) byKey.put(v.key(), v);
        List<VideoItem> out = new ArrayList<>();
        for (String key : positions.keySet()) {
            VideoItem v = byKey.get(key);
            if (v == null) continue;
            long pos = Prefs.getPos(ctx, key);
            long dur = Prefs.getPosDur(ctx, key);
            if (pos < 5000 || dur <= 0 || pos >= dur * 0.95f) continue;
            v.resumePos = pos;
            v.resumeDur = dur;
            out.add(v);
        }
        Collections.sort(out, new Comparator<VideoItem>() {
            @Override public int compare(VideoItem a, VideoItem b) {
                return Long.compare(Prefs.getPosTs(ctx, b.key()), Prefs.getPosTs(ctx, a.key()));
            }
        });
        if (out.size() > 20) out = new ArrayList<>(out.subList(0, 20));
        return out;
    }

    /** Resolve a real file path for a content:// or file uri (null when unavailable). */
    public static String pathForUri(final Context ctx, final String uri) {
        if (uri == null) return null;
        if (uri.startsWith("/")) return uri;
        try {
            Cursor c = ctx.getContentResolver().query(Uri.parse(uri),
                    new String[]{MediaStore.Video.Media.DATA}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int i = c.getColumnIndex(MediaStore.Video.Media.DATA);
                        if (i >= 0) return c.getString(i);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static void resolvePathAsync(final Context ctx, final String uri, final Callback<String> cb) {
        IO.execute(new Runnable() {
            @Override public void run() { post(cb, pathForUri(ctx, uri)); }
        });
    }

    /** Delete a video. Returns true on success. Runs on the calling thread (use IO). */
    public static boolean deleteSync(Context ctx, VideoItem v) {
        try {
            if (Build.VERSION.SDK_INT >= 29 && v.path != null) {
                // try media store delete first (works for files we own / legacy)
                try {
                    int rows = ctx.getContentResolver().delete(Uri.parse(v.uri), null, null);
                    if (rows > 0) return true;
                } catch (Exception ignored) {}
                File f = new File(v.path);
                if (f.exists()) return f.delete();
            } else if (v.path != null) {
                File f = new File(v.path);
                if (f.exists() && f.delete()) return true;
                try {
                    return ctx.getContentResolver().delete(Uri.parse(v.uri), null, null) > 0;
                } catch (Exception e) {
                    return false;
                }
            } else {
                return ctx.getContentResolver().delete(Uri.parse(v.uri), null, null) > 0;
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    public static void deleteAsync(final Context ctx, final VideoItem v, final Callback<Boolean> cb) {
        IO.execute(new Runnable() {
            @Override public void run() { post(cb, deleteSync(ctx, v)); }
        });
    }

    /** Sort a video list in place according to Prefs. */
    public static void sort(Context ctx, List<VideoItem> list) {
        final int field = Prefs.sortField(ctx);
        final boolean asc = Prefs.sortAsc(ctx);
        Collections.sort(list, new Comparator<VideoItem>() {
            @Override public int compare(VideoItem a, VideoItem b) {
                int r;
                switch (field) {
                    case 1: r = a.displayTitle().compareToIgnoreCase(b.displayTitle()); break;
                    case 2: r = Long.compare(a.sizeBytes, b.sizeBytes); break;
                    case 3: r = Long.compare(a.durationMs, b.durationMs); break;
                    default: r = Long.compare(a.dateAddedSec, b.dateAddedSec); break;
                }
                return asc ? r : -r;
            }
        });
    }
}
