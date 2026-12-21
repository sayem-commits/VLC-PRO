package com.vlcpro.player.player;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import com.vlcpro.player.Prefs;
import com.vlcpro.player.R;
import com.vlcpro.player.Ui;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Sidecar subtitle support: discovers .srt/.vtt/.ass/.ssa files next to a
 * video, parses them, and renders the active cue on a TextView overlay.
 */
public class SubtitleEngine {

    public static class Cue {
        public long start, end;
        public String text;
    }

    public interface PositionSource {
        int currentPositionMs();
        boolean isPlaying();
    }

    private static final String[] EXTS = {".srt", ".vtt", ".ass", ".ssa"};

    private final Context ctx;
    private final TextView view;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private List<Cue> cues = new ArrayList<>();
    private List<File> files = new ArrayList<>();
    private int fileIndex = -1;
    private String currentText;
    private long delayMs;
    private boolean running;
    private PositionSource positionSource;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            update();
            if (running) handler.postDelayed(this, 200);
        }
    };

    public SubtitleEngine(Context ctx, TextView view) {
        this.ctx = ctx.getApplicationContext();
        this.view = view;
        applyStyle();
    }

    public void setPositionSource(PositionSource src) { this.positionSource = src; }

    /** Find sidecar files for the given video path. */
    public void findFor(String videoPath) {
        files.clear();
        fileIndex = -1;
        cues = new ArrayList<>();
        currentText = null;
        view.setVisibility(View.GONE);
        if (videoPath == null) return;
        try {
            final String vfName = new File(videoPath).getName();
            File dir = new File(videoPath).getParentFile();
            if (dir == null || !dir.isDirectory()) return;
            int dot = vfName.lastIndexOf('.');
            final String stem = (dot > 0 ? vfName.substring(0, dot) : vfName).toLowerCase(Locale.US);
            File[] list = dir.listFiles();
            if (list == null) return;
            for (File f : list) {
                String n = f.getName().toLowerCase(Locale.US);
                if (!n.startsWith(stem)) continue;
                for (String ext : EXTS) {
                    if (n.endsWith(ext)) { files.add(f); break; }
                }
            }
            Collections.sort(files, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    boolean aExact = a.getName().toLowerCase(Locale.US).startsWith(stem + ".");
                    boolean bExact = b.getName().toLowerCase(Locale.US).startsWith(stem + ".");
                    if (aExact != bExact) return aExact ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            if (!files.isEmpty()) loadFile(0);
        } catch (Throwable ignored) {}
    }

    public boolean hasFiles() { return !files.isEmpty(); }
    public int fileCount() { return files.size(); }

    public String currentFileName() {
        if (fileIndex >= 0 && fileIndex < files.size()) return files.get(fileIndex).getName();
        return null;
    }

    public void pickFile(int index) {
        if (index >= 0 && index < files.size()) loadFile(index);
    }

    public List<String> fileNames() {
        List<String> out = new ArrayList<>();
        for (File f : files) out.add(f.getName());
        return out;
    }

    private void loadFile(int index) {
        fileIndex = index;
        cues = parse(files.get(index));
        applyStyle();
        currentText = null;
    }

    // ------------------------------------------------------------- style

    public void applyStyle() {
        if (view == null) return;
        view.setTextSize(Prefs.subSize(ctx));
        int colorIdx = Prefs.subColorIndex(ctx);
        int[] palette = {Color.WHITE, Color.YELLOW, Color.CYAN, Color.GREEN, Color.MAGENTA, 0xFFFF8A65};
        view.setTextColor(palette[Math.min(colorIdx, palette.length - 1)]);
        if (Prefs.subBg(ctx)) {
            view.setBackgroundResource(R.drawable.bg_subtitle);
            view.setShadowLayer(0f, 0, 0, 0);
        } else {
            view.setBackground(null);
            view.setShadowLayer(4f, 1f, 1f, Color.BLACK);
        }
        android.widget.FrameLayout.LayoutParams lp =
                (android.widget.FrameLayout.LayoutParams) view.getLayoutParams();
        boolean top = Prefs.subPosition(ctx) == 1;
        lp.gravity = top ? (Gravity.TOP | Gravity.CENTER_HORIZONTAL)
                : (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int inset = Ui.dp(ctx, 16);
        lp.topMargin = top ? Ui.dp(ctx, 88) : inset;
        lp.bottomMargin = top ? inset : Ui.dp(ctx, 88);
        view.setLayoutParams(lp);
    }

    // ------------------------------------------------------------- runtime

    public void start() {
        if (running) return;
        running = true;
        handler.postDelayed(tick, 200);
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(tick);
    }

    public void release() {
        stop();
        cues = new ArrayList<>();
    }

    public void setDelay(long ms) { delayMs = ms; }
    public long getDelay() { return delayMs; }

    private void update() {
        if (view == null) return;
        if (!Prefs.subsOn(ctx) || cues.isEmpty() || positionSource == null) {
            if (view.getVisibility() == View.VISIBLE) view.setVisibility(View.GONE);
            currentText = null;
            return;
        }
        long pos = positionSource.currentPositionMs() + delayMs;
        Cue cue = findCue(pos);
        String text = cue != null ? cue.text : null;
        if (TextUtils.equals(text, currentText)) return;
        currentText = text;
        if (text == null) {
            view.setVisibility(View.GONE);
        } else {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
    }

    private Cue findCue(long pos) {
        int lo = 0, hi = cues.size() - 1, best = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Cue c = cues.get(mid);
            if (c.start <= pos) { best = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        if (best < 0) return null;
        Cue c = cues.get(best);
        return pos <= c.end ? c : null;
    }

    // ------------------------------------------------------------- parsing

    private List<Cue> parse(File f) {
        List<Cue> out = new ArrayList<>();
        try {
            byte[] raw = readAll(f);
            String name = f.getName().toLowerCase(Locale.US);
            Charset cs = charsetFor(raw);
            String content = new String(raw, cs);
            if (name.endsWith(".ass") || name.endsWith(".ssa")) {
                parseAss(content, out);
            } else if (name.endsWith(".vtt")) {
                parseVtt(content, out);
            } else {
                parseSrt(content, out);
            }
            Collections.sort(out, new Comparator<Cue>() {
                @Override public int compare(Cue a, Cue b) { return Long.compare(a.start, b.start); }
            });
        } catch (Throwable t) {
            out.clear();
        }
        return out;
    }

    private byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private Charset charsetFor(byte[] data) {
        String pref = Prefs.subEncoding(ctx);
        if (!"auto".equals(pref)) {
            try { return Charset.forName(pref); } catch (Exception ignored) {}
        }
        if (data.length > 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            return Charset.forName("UTF-16");
        }
        if (data.length > 2 && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
            return Charset.forName("UTF-16");
        }
        if (data.length > 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB
                && (data[2] & 0xFF) == 0xBF) {
            return Charset.forName("UTF-8");
        }
        try {
            Charset utf8 = Charset.forName("UTF-8");
            utf8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data));
            return utf8;
        } catch (Exception notUtf8) {
            String[] tries = {"GBK", "windows-1251"};
            for (String t : tries) {
                try {
                    Charset cs = Charset.forName(t);
                    cs.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(data));
                    return cs;
                } catch (Exception ignored) {}
            }
            return Charset.forName("ISO-8859-1");
        }
    }

    private void parseSrt(String content, List<Cue> out) {
        String[] blocks = content.replace("\r\n", "\n").replace('\r', '\n').split("\n\\s*\n");
        for (String block : blocks) {
            String[] lines = block.split("\n");
            if (lines.length < 2) continue;
            int timeLine = -1;
            for (int i = 0; i < lines.length && i < 3; i++) {
                if (lines[i].contains("-->")) { timeLine = i; break; }
            }
            if (timeLine < 0) continue;
            long[] range = parseRange(lines[timeLine]);
            if (range == null) continue;
            StringBuilder sb = new StringBuilder();
            for (int i = timeLine + 1; i < lines.length; i++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(stripTags(lines[i]));
            }
            String text = sb.toString().trim();
            if (text.isEmpty()) continue;
            Cue c = new Cue();
            c.start = range[0]; c.end = range[1]; c.text = text;
            out.add(c);
        }
    }

    private void parseVtt(String content, List<Cue> out) {
        String[] blocks = content.replace("\r\n", "\n").replace('\r', '\n').split("\n\\s*\n");
        for (String block : blocks) {
            if (block.startsWith("WEBVTT")) continue;
            String[] lines = block.split("\n");
            int timeLine = -1;
            for (int i = 0; i < lines.length && i < 3; i++) {
                if (lines[i].contains("-->")) { timeLine = i; break; }
            }
            if (timeLine < 0) continue;
            String tl = lines[timeLine];
            int dash = tl.indexOf("-->");
            String endPart = dash >= 0 ? tl.substring(dash + 3).trim() : "";
            String endToken = endPart.split("\\s+")[0];
            long[] startOnly = parseRange(tl.substring(0, dash >= 0 ? dash : 0) + "-->" + endToken);
            if (startOnly == null) continue;
            StringBuilder sb = new StringBuilder();
            for (int i = timeLine + 1; i < lines.length; i++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(stripTags(lines[i]));
            }
            String text = sb.toString().trim();
            if (text.isEmpty()) continue;
            Cue c = new Cue();
            c.start = startOnly[0]; c.end = startOnly[1]; c.text = text;
            out.add(c);
        }
    }

    private void parseAss(String content, List<Cue> out) {
        boolean inEvents = false;
        String[] lines = content.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        int startIdx = 1, endIdx = 2, textIdx = 9;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[")) {
                inEvents = line.equalsIgnoreCase("[Events]");
                continue;
            }
            if (!inEvents) continue;
            if (line.startsWith("Format:")) {
                String[] parts = line.substring(7).split(",");
                for (int i = 0; i < parts.length; i++) {
                    String p = parts[i].trim();
                    if (p.equalsIgnoreCase("Start")) startIdx = i;
                    else if (p.equalsIgnoreCase("End")) endIdx = i;
                    else if (p.equalsIgnoreCase("Text")) textIdx = i;
                }
                continue;
            }
            if (!line.startsWith("Dialogue:")) continue;
            String[] parts = line.substring(9).split(",", textIdx + 1);
            if (parts.length <= textIdx) continue;
            try {
                long s = parseAssTime(parts[startIdx].trim());
                long e = parseAssTime(parts[endIdx].trim());
                String text = parts[textIdx];
                text = text.replaceAll("\\{[^}]*\\}", "");
                text = text.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ");
                text = text.trim();
                if (text.isEmpty() || e <= s) continue;
                Cue c = new Cue();
                c.start = s; c.end = e; c.text = text;
                out.add(c);
            } catch (Exception ignored) {}
        }
    }

    private static long parseAssTime(String t) {
        String[] a = t.split(":");
        if (a.length != 3) return -1;
        long h = Long.parseLong(a[0]);
        long m = Long.parseLong(a[1]);
        String[] sc = a[2].split("\\.");
        long s = Long.parseLong(sc[0]);
        long cs = 0;
        if (sc.length > 1 && sc[1].length() > 0) {
            String frac = sc[1];
            if (frac.length() == 1) cs = Long.parseLong(frac) * 10;
            else cs = Long.parseLong(frac.substring(0, Math.min(2, frac.length())));
        }
        return ((h * 3600 + m * 60 + s) * 1000) + cs * 10;
    }

    private static long[] parseRange(String line) {
        try {
            String[] parts = line.split("-->");
            if (parts.length != 2) return null;
            long s = parseTime(parts[0].trim());
            String endPart = parts[1].trim().split("\\s+")[0];
            long e = parseTime(endPart);
            if (s < 0 || e < 0) return null;
            return new long[]{s, e};
        } catch (Exception e) {
            return null;
        }
    }

    private static long parseTime(String t) {
        t = t.replace(',', '.');
        String[] a = t.split(":");
        if (a.length == 3) {
            long h = Long.parseLong(a[0]);
            long m = Long.parseLong(a[1]);
            String[] sc = a[2].split("\\.");
            long s = Long.parseLong(sc[0]);
            long ms = 0;
            if (sc.length > 1) {
                String frac = sc[1];
                if (frac.length() == 1) ms = Long.parseLong(frac) * 100;
                else if (frac.length() == 2) ms = Long.parseLong(frac) * 10;
                else ms = Long.parseLong(frac.substring(0, 3));
            }
            return ((h * 3600 + m * 60 + s) * 1000) + ms;
        } else if (a.length == 2) {
            long m = Long.parseLong(a[0]);
            String[] sc = a[1].split("\\.");
            long s = Long.parseLong(sc[0]);
            long ms = 0;
            if (sc.length > 1) {
                String frac = sc[1];
                if (frac.length() == 1) ms = Long.parseLong(frac) * 100;
                else if (frac.length() == 2) ms = Long.parseLong(frac) * 10;
                else ms = Long.parseLong(frac.substring(0, 3));
            }
            return ((m * 60 + s) * 1000) + ms;
        }
        return -1;
    }

    private static String stripTags(String s) {
        return s.replaceAll("</?[a-zA-Z][^>]*>", "").trim();
    }
}
