package com.vlcpro.player;

import android.app.Activity;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Lists the media codecs available on this device. */
public class DecodersActivity extends Activity {

    private static class Codec {
        String name;
        String types;
        String hw;
    }

    @Override protected void onCreate(Bundle b) {
        setTheme(Prefs.themeStyle(this));
        super.onCreate(b);
        setContentView(R.layout.activity_decoders);

        ((ImageButton) findViewById(R.id.btn_back)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        final List<Codec> codecs = collect();
        TextView header = (TextView) findViewById(R.id.decoder_header);
        int video = 0, audio = 0;
        for (Codec c : codecs) {
            if (c.types.contains("video")) video++;
            else if (c.types.contains("audio")) audio++;
        }
        header.setText(codecs.size() + " decoders · " + video + " video · " + audio
                + " audio\nUsed by the hardware-accelerated player");

        ListView list = (ListView) findViewById(R.id.codec_list);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return codecs.size(); }
            @Override public Object getItem(int position) { return codecs.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView;
                if (v == null) {
                    v = getLayoutInflater().inflate(R.layout.row_decoder, parent, false);
                }
                Codec c = codecs.get(position);
                ((TextView) v.findViewById(R.id.codec_name)).setText(c.name);
                ((TextView) v.findViewById(R.id.codec_types)).setText(c.types);
                return v;
            }
        });
    }

    private List<Codec> collect() {
        List<Codec> out = new ArrayList<>();
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            MediaCodecInfo[] infos = list.getCodecInfos();
            for (MediaCodecInfo info : infos) {
                if (info.isEncoder()) continue;
                Codec c = new Codec();
                c.name = info.getName();
                StringBuilder types = new StringBuilder();
                for (String t : info.getSupportedTypes()) {
                    if (types.length() > 0) types.append(" · ");
                    types.append(t.replace("video/", "").replace("audio/", ""));
                }
                String tag = "";
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        tag = info.isHardwareAccelerated() ? "  [HW]" : "  [SW]";
                    }
                } catch (Throwable ignored) {}
                c.name = c.name + tag;
                c.types = types.toString();
                out.add(c);
            }
        } catch (Throwable t) {
            // fall back below
        }
        if (out.isEmpty()) {
            try {
                MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos();
                for (MediaCodecInfo info : infos) {
                    if (info.isEncoder()) continue;
                    Codec c = new Codec();
                    c.name = info.getName();
                    StringBuilder types = new StringBuilder();
                    for (String t : info.getSupportedTypes()) {
                        if (types.length() > 0) types.append(" · ");
                        types.append(t.replace("video/", "").replace("audio/", ""));
                    }
                    c.types = types.toString();
                    out.add(c);
                }
            } catch (Throwable ignored) {}
        }
        Collections.sort(out, new Comparator<Codec>() {
            @Override public int compare(Codec a, Codec b) {
                boolean av = a.types.contains("video"), bv = b.types.contains("video");
                if (av != bv) return av ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }
}
