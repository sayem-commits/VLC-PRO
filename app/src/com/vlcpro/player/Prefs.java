package com.vlcpro.player;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.HashMap;
import java.util.Map;

/** Central application settings (SharedPreferences). */
public final class Prefs {

    public static final String FILE = "vlcpro_prefs";
    public static final String POS_FILE = "vlcpro_positions";

    // accent palette
    public static final int[] ACCENTS = {
            0xFF3D7BFF, // blue
            0xFF00B8D4, // cyan
            0xFF7C4DFF, // purple
            0xFFFF4081, // pink
            0xFF00C853, // green
            0xFFFF6D00, // orange
            0xFFFF5252  // red
    };
    public static final String[] ACCENT_NAMES = {
            "Blue", "Cyan", "Purple", "Pink", "Green", "Orange", "Red"
    };

    private Prefs() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static SharedPreferences pos(Context c) {
        return c.getApplicationContext().getSharedPreferences(POS_FILE, Context.MODE_PRIVATE);
    }

    // ---- appearance ----
    /** 0 dark, 1 amoled black, 2 light */
    public static int themeIndex(Context c) { return p(c).getInt("theme", 0); }
    public static int themeStyle(Context c) {
        switch (themeIndex(c)) {
            case 1: return R.style.Theme_VlcPro_Amoled;
            case 2: return R.style.Theme_VlcPro_Light;
            default: return R.style.Theme_VlcPro;
        }
    }
    public static void setThemeIndex(Context c, int i) { p(c).edit().putInt("theme", i).apply(); }

    public static int accentIndex(Context c) { return p(c).getInt("accent", 0); }
    public static int accent(Context c) {
        return ACCENTS[Math.max(0, Math.min(ACCENTS.length - 1, accentIndex(c)))];
    }
    public static void setAccentIndex(Context c, int i) { p(c).edit().putInt("accent", i).apply(); }

    /** 0 list, 1 grid */
    public static int layoutMode(Context c) { return p(c).getInt("layout", 0); }
    public static void setLayoutMode(Context c, int i) { p(c).edit().putInt("layout", i).apply(); }

    // ---- playback ----
    /** 0 auto-resume, 1 ask, 2 off */
    public static int resumeMode(Context c) { return p(c).getInt("resumeMode", 0); }
    public static void setResumeMode(Context c, int i) { p(c).edit().putInt("resumeMode", i).apply(); }

    public static boolean backgroundPlay(Context c) { return p(c).getBoolean("bgPlay", true); }
    public static void setBackgroundPlay(Context c, boolean v) { p(c).edit().putBoolean("bgPlay", v).apply(); }

    public static boolean autoNext(Context c) { return p(c).getBoolean("autoNext", true); }
    public static void setAutoNext(Context c, boolean v) { p(c).edit().putBoolean("autoNext", v).apply(); }

    public static int seekStepMs(Context c) { return p(c).getInt("seekStep", 10000); }
    public static void setSeekStepMs(Context c, int v) { p(c).edit().putInt("seekStep", v).apply(); }

    public static float gestureSensitivity(Context c) {
        try {
            return p(c).getFloat("gestureSens", 1.0f);
        } catch (ClassCastException e) {
            // stored as int percent by the settings slider
            return p(c).getInt("gestureSens", 100) / 100f;
        }
    }
    public static void setGestureSensitivity(Context c, float v) { p(c).edit().putFloat("gestureSens", v).apply(); }

    /** percent of max volume allowed in gestures, 50..100 */
    public static int maxVolumePct(Context c) { return p(c).getInt("maxVol", 100); }
    public static void setMaxVolumePct(Context c, int v) { p(c).edit().putInt("maxVol", v).apply(); }

    public static boolean keepScreenOn(Context c) { return p(c).getBoolean("keepScreenOn", true); }
    public static void setKeepScreenOn(Context c, boolean v) { p(c).edit().putBoolean("keepScreenOn", v).apply(); }

    /** 0 auto (sensor), 1 landscape, 2 portrait */
    public static int orientationMode(Context c) { return p(c).getInt("orientation", 0); }
    public static void setOrientationMode(Context c, int v) { p(c).edit().putInt("orientation", v).apply(); }

    // ---- audio ----
    /** LoudnessEnhancer gain in dB, 0..15 */
    public static int boostDb(Context c) { return p(c).getInt("boostDb", 0); }
    public static void setBoostDb(Context c, int v) { p(c).edit().putInt("boostDb", v).apply(); }

    /** Equalizer preset index, -1 = off */
    public static int eqPreset(Context c) { return p(c).getInt("eqPreset", -1); }
    public static void setEqPreset(Context c, int v) { p(c).edit().putInt("eqPreset", v).apply(); }

    public static boolean bassBoost(Context c) { return p(c).getBoolean("bassBoost", false); }
    public static void setBassBoost(Context c, boolean v) { p(c).edit().putBoolean("bassBoost", v).apply(); }

    public static boolean virtualizer(Context c) { return p(c).getBoolean("virtualizer", false); }
    public static void setVirtualizer(Context c, boolean v) { p(c).edit().putBoolean("virtualizer", v).apply(); }

    // ---- subtitles ----
    public static boolean subsOn(Context c) { return p(c).getBoolean("subsOn", true); }
    public static void setSubsOn(Context c, boolean v) { p(c).edit().putBoolean("subsOn", v).apply(); }

    public static int subSize(Context c) { return p(c).getInt("subSize", 18); }
    public static void setSubSize(Context c, int v) { p(c).edit().putInt("subSize", v).apply(); }

    public static int subColorIndex(Context c) { return p(c).getInt("subColor", 0); }
    public static void setSubColorIndex(Context c, int v) { p(c).edit().putInt("subColor", v).apply(); }

    public static boolean subBg(Context c) { return p(c).getBoolean("subBg", true); }
    public static void setSubBg(Context c, boolean v) { p(c).edit().putBoolean("subBg", v).apply(); }

    public static String subEncoding(Context c) { return p(c).getString("subEnc", "auto"); }
    public static void setSubEncoding(Context c, String v) { p(c).edit().putString("subEnc", v).apply(); }

    /** 0 bottom, 1 top */
    public static int subPosition(Context c) { return p(c).getInt("subPos", 0); }
    public static void setSubPosition(Context c, int v) { p(c).edit().putInt("subPos", v).apply(); }

    // ---- library ----
    /** 0 date, 1 name, 2 size, 3 duration */
    public static int sortField(Context c) { return p(c).getInt("sortField", 0); }
    public static void setSortField(Context c, int v) { p(c).edit().putInt("sortField", v).apply(); }

    public static boolean sortAsc(Context c) { return p(c).getBoolean("sortAsc", false); }
    public static void setSortAsc(Context c, boolean v) { p(c).edit().putBoolean("sortAsc", v).apply(); }

    // ---- resume positions ----
    public static void savePos(Context c, String key, long posMs, long durMs) {
        if (durMs > 0 && posMs >= durMs * 0.95f) { clearPos(c, key); return; }
        if (posMs < 5000) { clearPos(c, key); return; }
        pos(c).edit().putString(key, posMs + "|" + durMs + "|" + System.currentTimeMillis()).apply();
    }

    public static long getPos(Context c, String key) {
        String v = pos(c).getString(key, null);
        if (v == null) return 0;
        int i = v.indexOf('|');
        if (i < 0) return 0;
        try { return Long.parseLong(v.substring(0, i)); } catch (NumberFormatException e) { return 0; }
    }

    public static long getPosDur(Context c, String key) {
        String v = pos(c).getString(key, null);
        if (v == null) return 0;
        int i = v.indexOf('|');
        int j = v.indexOf('|', i + 1);
        if (i < 0 || j < 0) return 0;
        try { return Long.parseLong(v.substring(i + 1, j)); } catch (NumberFormatException e) { return 0; }
    }

    public static long getPosTs(Context c, String key) {
        String v = pos(c).getString(key, null);
        if (v == null) return 0;
        int j = v.lastIndexOf('|');
        if (j < 0) return 0;
        try { return Long.parseLong(v.substring(j + 1)); } catch (NumberFormatException e) { return 0; }
    }

    public static void clearPos(Context c, String key) {
        pos(c).edit().remove(key).apply();
    }

    public static Map<String, ?> allPositions(Context c) {
        return new HashMap<>(pos(c).getAll());
    }

    public static void applyImmersive(Activity a) {
        if (Build.VERSION.SDK_INT >= 21) {
            a.getWindow().getDecorView().setSystemUiVisibility(
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }
}
