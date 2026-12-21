package com.vlcpro.player;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Grid adapter for folders. */
public class FolderAdapter extends BaseAdapter {

    public interface Listener {
        void onFolderClicked(VideoRepository.Folder folder);
        void onFolderMenu(VideoRepository.Folder folder, View anchor);
    }

    private final LayoutInflater inf;
    private final List<VideoRepository.Folder> items = new ArrayList<>();
    private final Listener listener;

    public FolderAdapter(Context ctx, Listener listener) {
        this.inf = LayoutInflater.from(ctx);
        this.listener = listener;
    }

    public void setItems(List<VideoRepository.Folder> list) {
        items.clear();
        if (list != null) items.addAll(list);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return items.size(); }
    @Override public Object getItem(int position) { return items.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        Holder h;
        if (convertView == null) {
            convertView = inf.inflate(R.layout.row_folder, parent, false);
            h = new Holder();
            h.name = (TextView) convertView.findViewById(R.id.folder_name);
            h.meta = (TextView) convertView.findViewById(R.id.folder_meta);
            convertView.setTag(h);
        } else {
            h = (Holder) convertView.getTag();
        }

        final VideoRepository.Folder f = items.get(position);
        h.name.setText(f.name);
        h.meta.setText(f.count + (f.count == 1 ? " video · " : " videos · ")
                + Ui.size(f.size)
                + (f.latestSec > 0 ? " · " + Ui.dateShort(f.latestSec) : ""));

        final int pos = position;
        convertView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View w) {
                if (listener != null) listener.onFolderClicked(f);
            }
        });
        convertView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View w) {
                if (listener != null) { listener.onFolderMenu(f, w); return true; }
                return false;
            }
        });
        return convertView;
    }

    private static class Holder {
        TextView name, meta;
    }
}
