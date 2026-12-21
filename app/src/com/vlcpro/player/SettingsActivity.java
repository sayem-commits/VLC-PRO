package com.vlcpro.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Programmatic settings screen (no support library required). */
public class SettingsActivity extends Activity {

    private LinearLayout container;

    @Override protected void onCreate(Bundle b) {
        setTheme(Prefs.themeStyle(this));
        super.onCreate(b);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getResources().getColor(R.color.bg));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 8);
        bar.setPadding(pad, pad, pad, pad);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26);
        back.setTextColor(getResources().getColor(R.color.text_primary));
        back.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 20), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText(R.string.settings);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getResources().getColor(R.color.text_primary));
        bar.addView(title);
        root.addView(bar);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, 0, 0, Ui.dp(this, 32));
        scroll.addView(container);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        Ui.tintAccents(getWindow().getDecorView(), Prefs.accent(this));
    }

    // ------------------------------------------------------------ builders

    private void section(String name) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(getResources().getColor(R.color.accent));
        t.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), 0, Ui.dp(this, 8));
        container.addView(t);
    }

    private LinearLayout rowShell(String title, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 12));
        row.setBackground(getResources().getDrawable(android.R.drawable.list_selector_background));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(getResources().getColor(R.color.text_primary));
        row.addView(t);
        if (desc != null) {
            TextView d = new TextView(this);
            d.setText(desc);
            d.setTextSize(12.5f);
            d.setTextColor(getResources().getColor(R.color.text_secondary));
            d.setPadding(0, 2, 0, 0);
            row.addView(d);
        }
        container.addView(row);
        return row;
    }

    private TextView addValue(LinearLayout row, String value) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(13.5f);
        v.setTextColor(getResources().getColor(R.color.accent));
        row.addView(v);
        return v;
    }

    private void switchRow(String title, String desc, final String key, final boolean def,
                           final Runnable onChange) {
        final LinearLayout row = rowShell(title, null);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.addView(row.getChildAt(0));
        Switch sw = new Switch(this);
        sw.setChecked(getPrefs().getBoolean(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                getPrefs().edit().putBoolean(key, isChecked).apply();
                if (onChange != null) onChange.run();
            }
        });
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(getResources().getColor(R.color.text_primary));
        texts.addView(t);
        if (desc != null) {
            TextView d = new TextView(this);
            d.setText(desc);
            d.setTextSize(12.5f);
            d.setTextColor(getResources().getColor(R.color.text_secondary));
            texts.addView(d);
        }
        line.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(sw);
        // replace the plain row content
        row.removeAllViews();
        row.addView(line);
    }

    private void listRow(final String title, String desc, final String key, final int def,
                         final String[] labels, final Runnable onChange) {
        final LinearLayout row = rowShell(title, desc);
        final TextView value = addValue(row, labels[Math.max(0, Math.min(def, labels.length - 1))]);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final int cur = getPrefs().getInt(key, def);
                new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle(title)
                        .setSingleChoiceItems(labels, cur, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                getPrefs().edit().putInt(key, which).apply();
                                value.setText(labels[which]);
                                if (onChange != null) onChange.run();
                                d.dismiss();
                            }
                        })
                        .setNegativeButton(R.string.cancel, null)
                        .show();
            }
        });
    }

    private void sliderRow(final String title, final String key, final int def,
                           final int min, final int max, final int step,
                           final String suffix, final Runnable onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 8));
        row.setBackground(getResources().getDrawable(android.R.drawable.list_selector_background));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(getResources().getColor(R.color.text_primary));
        top.addView(t, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final TextView val = new TextView(this);
        val.setTextSize(13.5f);
        val.setTextColor(getResources().getColor(R.color.accent));
        top.addView(val);
        row.addView(top);
        final SeekBar bar = new SeekBar(this);
        bar.setMax((max - min) / step);
        final int cur = getPrefs().getInt(key, def);
        bar.setProgress(Math.max(0, Math.min((cur - min) / step, bar.getMax())));
        Ui.tintProgress(bar, Prefs.accent(this));
        final Runnable label = new Runnable() {
            @Override public void run() {
                int v = min + bar.getProgress() * step;
                val.setText(v + suffix);
            }
        };
        label.run();
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                label.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int v = min + sb.getProgress() * step;
                getPrefs().edit().putInt(key, v).apply();
                if (onChange != null) onChange.run();
            }
        });
        row.addView(bar);
        container.addView(row);
    }

    private void navRow(String title, String desc, final Intent intent) {
        final LinearLayout row = rowShell(title, desc);
        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextSize(20);
        chev.setTextColor(getResources().getColor(R.color.text_secondary));
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        // rebuild row as horizontal line
        row.removeAllViews();
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(getResources().getColor(R.color.text_primary));
        texts.addView(t);
        if (desc != null) {
            TextView d = new TextView(this);
            d.setText(desc);
            d.setTextSize(12.5f);
            d.setTextColor(getResources().getColor(R.color.text_secondary));
            texts.addView(d);
        }
        line.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(chev);
        row.addView(line);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(intent); }
        });
    }

    private void infoRow(String title, String value) {
        LinearLayout row = rowShell(title, null);
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(13);
        v.setTextColor(getResources().getColor(R.color.text_secondary));
        row.addView(v);
    }

    private android.content.SharedPreferences getPrefs() {
        return getSharedPreferences(Prefs.FILE, MODE_PRIVATE);
    }

    // ------------------------------------------------------------ content

    private void build() {
        final int accent = Prefs.accent(this);

        section("Playback");
        listRow("Resume playback", "Remember position of unfinished videos",
                "resumeMode", Prefs.resumeMode(this),
                new String[]{"Auto resume", "Ask each time", "Off"}, null);
        switchRow("Background playback", "Keep playing when the app is minimized",
                "bgPlay", true, null);
        switchRow("Auto-play next video", null, "autoNext", true, null);
        int seekCur = Prefs.seekStepMs(this) == 15000 ? 1 : Prefs.seekStepMs(this) == 30000 ? 2 : 0;
        listRow("Double-tap seek interval", null,
                "seekStepIdx", seekCur,
                new String[]{"10 seconds", "15 seconds", "30 seconds"},
                new Runnable() {
                    @Override public void run() {
                        int idx = getPrefs().getInt("seekStepIdx", 0);
                        int[] ms = {10000, 15000, 30000};
                        getPrefs().edit().putInt("seekStep", ms[Math.min(idx, ms.length - 1)]).apply();
                    }
                });
        sliderRow("Gesture sensitivity", "gestureSens", 100, 50, 200, 5, "%", null);
        sliderRow("Max volume limit", "maxVol", 100, 50, 100, 5, "%", null);
        switchRow("Keep screen on while watching", null, "keepScreenOn", true, null);
        listRow("Screen orientation", null, "orientation", 0,
                new String[]{"Sensor (auto)", "Landscape", "Portrait"}, null);

        section("Audio");
        sliderRow("Volume boost", "boostDb", 0, 0, 15, 3, " dB", null);
        final int eqCur = Prefs.eqPreset(this) + 1;
        listRow("Equalizer preset", "Applied during playback", "eqPresetIdx", eqCur,
                new String[]{"Off", "Normal", "Classical", "Dance", "Flat", "Folk",
                        "Heavy metal", "Hip hop", "Jazz", "Pop", "Rock", "Custom"},
                new Runnable() {
                    @Override public void run() {
                        int i = getPrefs().getInt("eqPresetIdx", 0);
                        getPrefs().edit().putInt("eqPreset", i - 1).apply();
                    }
                });
        switchRow("Bass boost", null, "bassBoost", false, null);
        switchRow("Virtualizer (surround)", null, "virtualizer", false, null);

        section("Subtitles");
        switchRow("Show subtitles", "Sidecar .srt / .vtt / .ass / .ssa files", "subsOn", true, null);
        sliderRow("Text size", "subSize", 18, 12, 34, 1, " sp", null);
        listRow("Text color", null, "subColor", 0,
                new String[]{"White", "Yellow", "Cyan", "Green", "Magenta", "Orange"}, null);
        switchRow("Subtitle background", null, "subBg", true, null);
        listRow("Text encoding", null, "subEncIdx", 0,
                new String[]{"Auto detect", "UTF-8", "UTF-16", "GBK (Chinese)",
                        "Windows-1251 (Russian)", "ISO-8859-1"}, new Runnable() {
                    @Override public void run() {
                        int i = getPrefs().getInt("subEncIdx", 0);
                        String[] enc = {"auto", "UTF-8", "UTF-16", "GBK", "windows-1251", "ISO-8859-1"};
                        getPrefs().edit().putString("subEnc", enc[Math.min(i, enc.length - 1)]).apply();
                    }
                });
        listRow("Position", null, "subPos", 0,
                new String[]{"Bottom", "Top"}, null);

        section("Appearance");
        listRow("Theme", null, "theme", Prefs.themeIndex(this),
                new String[]{"Dark", "AMOLED black", "Light"},
                new Runnable() {
                    @Override public void run() { recreate(); }
                });
        listRow("Accent color", null, "accent", Prefs.accentIndex(this),
                Prefs.ACCENT_NAMES,
                new Runnable() {
                    @Override public void run() { recreate(); }
                });
        listRow("Library layout", null, "layout", Prefs.layoutMode(this),
                new String[]{"List", "Grid"}, null);

        section("Performance");
        navRow("Decoder info", "Hardware & software codecs on this device",
                new Intent(this, DecodersActivity.class));
        infoRow("Video engine", "Hardware-accelerated MediaPlayer (low CPU & battery)");

        section("About");
        infoRow("Version", "1.0.0");
        infoRow("Video formats", "MP4, MKV, WebM, AVI, MOV, TS, 3GP, FLV & more\n"
                + "(whatever codecs your device supports)");
        infoRow("Audio formats", "AAC, MP3, FLAC, Opus, Vorbis, AC-3, PCM & more");
        infoRow("Privacy", "100% offline. No ads, no tracking, no internet access.");
        infoRow("Libraries", "None — built entirely on Android framework APIs.");
    }
}
