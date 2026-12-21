package com.vlcpro.player;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small UI helpers. */
public final class Ui {

    private Ui() {}

    public static int dp(Context c, float v) {
        return (int) (c.getResources().getDisplayMetrics().density * v + 0.5f);
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
    }

    public static String time(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.US, "%d:%02d", m, sec);
    }

    public static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, mb < 10 ? "%.1f MB" : "%.0f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String date(long epochSeconds) {
        return new SimpleDateFormat("MMM d, yyyy", Locale.US).format(new Date(epochSeconds * 1000L));
    }

    public static String dateShort(long epochSeconds) {
        return new SimpleDateFormat("MMM d", Locale.US).format(new Date(epochSeconds * 1000L));
    }

    public static int withAlpha(int color, float alpha) {
        return (Math.round(alpha * 255) << 24) | (color & 0xFFFFFF);
    }

    /** Rounded solid background drawable. */
    public static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static void tintProgress(SeekBar bar, int color) {
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(color));
    }

    /** Recursively apply a solid tint to every ProgressBar/SeekBar child (used for dynamic accents). */
    public static void tintAccents(View root, int accent) {
        if (root == null) return;
        if (root instanceof SeekBar) tintProgress((SeekBar) root, accent);
        else if (root instanceof android.widget.ProgressBar) {
            ((android.widget.ProgressBar) root).setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            ((android.widget.ProgressBar) root).setIndeterminateTintList(android.content.res.ColorStateList.valueOf(accent));
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) tintAccents(vg.getChildAt(i), accent);
        }
    }

    public static void fadeIn(View v) {
        v.setAlpha(0f);
        v.setVisibility(View.VISIBLE);
        v.animate().alpha(1f).setDuration(140).start();
    }

    public static void fadeOut(View v) {
        v.animate().alpha(0f).setDuration(140)
                .withEndAction(new Runnable() {
                    @Override public void run() { v.setVisibility(View.GONE); v.setAlpha(1f); }
                }).start();
    }

    public static boolean hasPermission(Activity a, String perm) {
        return android.os.Build.VERSION.SDK_INT < 23
                || a.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    public static int contrastText(int bg) {
        double lum = (0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)) / 255.0;
        return lum > 0.6 ? 0xFF111111 : 0xFFFFFFFF;
    }
}
