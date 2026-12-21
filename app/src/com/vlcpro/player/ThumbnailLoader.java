package com.vlcpro.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Loads video thumbnails asynchronously with a small memory cache. */
public final class ThumbnailLoader {

    private static final int MAX_W = 400;
    // one eighth of the app heap, at least 8 MB — sized by byte count
    private static final int CACHE_BYTES = Math.max(8 * 1024 * 1024,
            (int) (Runtime.getRuntime().maxMemory() / 8));
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(CACHE_BYTES) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ThumbnailLoader() {}

    public static void clearCache() { CACHE.evictAll(); }

    public static void load(final ImageView target, final VideoItem item) {
        final String key = item.key();
        target.setTag(key);
        Bitmap cached = CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageDrawable(null);
        final Context app = target.getContext().getApplicationContext();
        IO.execute(new Runnable() {
            @Override public void run() {
                Bitmap bm = decode(app, item);
                if (bm == null) return;
                CACHE.put(key, bm);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        Object tag = target.getTag();
                        if (key.equals(tag)) {
                            Bitmap b = CACHE.get(key);
                            if (b != null && !b.isRecycled()) target.setImageBitmap(b);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap decode(Context ctx, VideoItem item) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            if (item.path != null && item.path.startsWith("/")) {
                r.setDataSource(item.path);
            } else {
                r.setDataSource(ctx, Uri.parse(item.uri));
            }
            Bitmap frame = r.getFrameAtTime(3000000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) {
                frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            }
            if (frame == null) return null;
            int w = frame.getWidth();
            int h = frame.getHeight();
            if (w <= 0 || h <= 0) return frame;
            if (w > MAX_W) {
                int nh = Math.max(1, h * MAX_W / w);
                Bitmap scaled = Bitmap.createScaledBitmap(frame, MAX_W, nh, true);
                if (scaled != frame) frame.recycle();
                return scaled;
            }
            return frame;
        } catch (Throwable t) {
            return null;
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
    }
}
