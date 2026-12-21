package com.vlcpro.player;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Grid adapter for videos. */
public class VideoGridAdapter extends BaseAdapter {

    private final Context ctx;
    private final LayoutInflater inf;
    private final List<VideoItem> items = new ArrayList<>();
    private final VideoAdapter.Listener listener;
    private final boolean showResume;

    public VideoGridAdapter(Context ctx, VideoAdapter.Listener listener, boolean showResume) {
        this.ctx = ctx;
        this.inf = LayoutInflater.from(ctx);
        this.listener = listener;
        this.showResume = showResume;
    }

    public void setItems(List<VideoItem> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    public List<VideoItem> getItems() { return items; }

    @Override public int getCount() { return items.size(); }
    @Override public Object getItem(int position) { return items.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        Holder h;
        if (convertView == null) {
            convertView = inf.inflate(R.layout.row_video_grid, parent, false);
            h = new Holder();
            h.thumb = (ImageView) convertView.findViewById(R.id.thumb);
            h.badge = (TextView) convertView.findViewById(R.id.duration_badge);
            h.title = (TextView) convertView.findViewById(R.id.title);
            h.meta = (TextView) convertView.findViewById(R.id.meta);
            h.resume = (ProgressBar) convertView.findViewById(R.id.resume_bar);
            convertView.setTag(h);
        } else {
            h = (Holder) convertView.getTag();
        }

        final VideoItem v = items.get(position);
        h.title.setText(v.displayTitle());
        h.badge.setText(Ui.time(v.durationMs));
        h.meta.setText(Ui.size(v.sizeBytes) + " · " + Ui.dateShort(v.dateAddedSec));

        if (showResume && v.resumePos > 0 && v.resumeDur > 0) {
            h.resume.setVisibility(View.VISIBLE);
            h.resume.setProgress((int) (v.resumePos * 1000L / v.resumeDur));
        } else {
            h.resume.setVisibility(View.GONE);
        }

        h.thumb.setImageDrawable(null);
        ThumbnailLoader.load(h.thumb, v);

        final int pos = position;
        convertView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View w) {
                if (listener != null) listener.onItemClicked(v, pos);
            }
        });
        convertView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View w) {
                if (listener != null) { listener.onItemMenu(v, w, pos); return true; }
                return false;
            }
        });
        return convertView;
    }

    private static class Holder {
        ImageView thumb;
        TextView badge, title, meta;
        ProgressBar resume;
    }
}
