package com.vlcpro.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Video library: list/grid of videos, folders and continue-watching. */
public class MainActivity extends Activity implements
        VideoAdapter.Listener, FolderAdapter.Listener {

    private static final int REQ_PERMS = 100;
    private static final int REQ_TRASH = 101;

    private static final int TAB_VIDEOS = 0;
    private static final int TAB_FOLDERS = 1;
    private static final int TAB_CONTINUE = 2;

    private ListView listVideos;
    private GridView gridVideos;
    private GridView gridFolders;
    private View emptyState;
    private TextView emptyTitle, emptySub, emptyAction;
    private View emptyIcon;
    private ProgressBar loading;
    private TextView tabVideos, tabFolders, tabContinue;
    private EditText searchField;
    private ImageButton btnSearch, btnViewMode;

    private VideoAdapter listAdapter;
    private VideoGridAdapter gridAdapter;
    private VideoAdapter continueAdapter;
    private FolderAdapter folderAdapter;

    private List<VideoItem> allVideos = new ArrayList<>();
    private List<VideoItem> currentList = new ArrayList<>();
    private List<VideoRepository.Folder> folders = new ArrayList<>();
    private String searchQuery = "";
    private String folderFilter = null;
    private int tab = TAB_VIDEOS;
    private boolean firstLoad = true;
    private boolean loaded;
    private int appliedTheme;
    private long lastLoadAt;

    @Override protected void onCreate(Bundle b) {
        appliedTheme = Prefs.themeIndex(this);
        setTheme(Prefs.themeStyle(this));
        super.onCreate(b);
        setContentView(R.layout.activity_main);

        listVideos = (ListView) findViewById(R.id.list_videos);
        gridVideos = (GridView) findViewById(R.id.grid_videos);
        gridFolders = (GridView) findViewById(R.id.grid_folders);
        emptyState = findViewById(R.id.empty_state);
        emptyTitle = (TextView) findViewById(R.id.empty_title);
        emptySub = (TextView) findViewById(R.id.empty_sub);
        emptyAction = (TextView) findViewById(R.id.empty_action);
        emptyIcon = findViewById(R.id.empty_icon);
        loading = (ProgressBar) findViewById(R.id.loading);
        tabVideos = (TextView) findViewById(R.id.tab_videos);
        tabFolders = (TextView) findViewById(R.id.tab_folders);
        tabContinue = (TextView) findViewById(R.id.tab_continue);
        searchField = (EditText) findViewById(R.id.search_field);
        btnSearch = (ImageButton) findViewById(R.id.btn_search);
        btnViewMode = (ImageButton) findViewById(R.id.btn_viewmode);

        listAdapter = new VideoAdapter(this, this, false);
        gridAdapter = new VideoGridAdapter(this, this, false);
        continueAdapter = new VideoAdapter(this, this, true);
        folderAdapter = new FolderAdapter(this, this);
        listVideos.setAdapter(listAdapter);
        gridVideos.setAdapter(gridAdapter);
        gridFolders.setAdapter(folderAdapter);

        tabVideos.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(TAB_VIDEOS); }
        });
        tabFolders.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(TAB_FOLDERS); }
        });
        tabContinue.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(TAB_CONTINUE); }
        });

        ((ImageButton) findViewById(R.id.btn_settings)).setOnClickListener(
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    }
                });
        ((ImageButton) findViewById(R.id.btn_sort)).setOnClickListener(
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showSortMenu(v); }
                });
        btnSearch.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSearch(); }
        });
        btnViewMode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleLayoutMode(); }
        });

        searchField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                searchQuery = s == null ? "" : s.toString().trim();
                applyCurrentTab();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        emptyAction.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestMediaPermissions(); }
        });

        updateTabUi();
        updateViewModeIcon();

        if (hasMediaPermission()) {
            loadLibrary();
        } else {
            showPermissionState();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (Prefs.themeIndex(this) != appliedTheme) {
            recreate(); // theme changed in settings
            return;
        }
        applyAccent();
        if (hasMediaPermission() && loaded) {
            loadLibrary(); // refresh after settings / deletions / external changes
        } else if (hasMediaPermission() && !loaded) {
            loadLibrary();
        }
    }

    private void applyAccent() {
        int accent = Prefs.accent(this);
        Ui.tintAccents(getWindow().getDecorView(), accent);
        updateTabUi();
    }

    // ---------------------------------------------------------------- permissions

    private String[] permissionSet() {
        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add("android.permission.READ_MEDIA_VIDEO");
            perms.add("android.permission.POST_NOTIFICATIONS");
        } else {
            perms.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT <= 28) {
                perms.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        return perms.toArray(new String[0]);
    }

    private boolean hasMediaPermission() {
        if (Build.VERSION.SDK_INT < 23) return true; // install-time permissions
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission("android.permission.READ_MEDIA_VIDEO")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermissions() {
        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(permissionSet(), REQ_PERMS);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_PERMS) return;
        if (hasMediaPermission()) {
            loadLibrary(true);
        } else {
            showPermissionState();
            Ui.toast(this, "Permission is required to list your videos");
        }
    }

    private void showPermissionState() {
        loading.setVisibility(View.GONE);
        emptyState.setVisibility(View.VISIBLE);
        emptyIcon.setVisibility(View.GONE);
        emptyTitle.setText(R.string.no_permission);
        emptySub.setText(R.string.no_permission_sub);
        emptyAction.setVisibility(View.VISIBLE);
        listVideos.setVisibility(View.GONE);
        gridVideos.setVisibility(View.GONE);
        gridFolders.setVisibility(View.GONE);
    }

    // ---------------------------------------------------------------- loading

    private void loadLibrary() { loadLibrary(false); }

    private void loadLibrary(boolean force) {
        // avoid a full MediaStore re-query (and list reset) on every resume
        if (!force && loaded && System.currentTimeMillis() - lastLoadAt < 4000) return;
        lastLoadAt = System.currentTimeMillis();
        if (firstLoad) loading.setVisibility(View.VISIBLE);
        VideoRepository.loadVideos(this, new VideoRepository.Callback<List<VideoItem>>() {
            @Override public void onResult(List<VideoItem> data) {
                allVideos = data;
                loaded = true;
                firstLoad = false;
                loading.setVisibility(View.GONE);
                folders = VideoRepository.foldersOf(allVideos);
                folderAdapter.setItems(folders);
                applyCurrentTab();
            }
        });
    }

    private List<VideoItem> filtered() {
        List<VideoItem> out = new ArrayList<>();
        String q = searchQuery.toLowerCase();
        for (VideoItem v : allVideos) {
            if (folderFilter != null && !folderFilter.equals(v.folderName())) continue;
            if (q.isEmpty()
                    || v.displayTitle().toLowerCase().contains(q)
                    || v.folderName().toLowerCase().contains(q)) {
                out.add(v);
            }
        }
        return out;
    }

    private void applyCurrentTab() {
        if (!loaded) return;
        if (tab == TAB_FOLDERS) {
            showOnly(gridFolders);
            if (!searchQuery.isEmpty()) {
                List<VideoRepository.Folder> out = new ArrayList<>();
                for (VideoRepository.Folder f : folders) {
                    if (f.name.toLowerCase().contains(searchQuery.toLowerCase())) out.add(f);
                }
                folderAdapter.setItems(out);
            } else {
                folderAdapter.setItems(folders);
            }
            updateEmpty(folderAdapter.getCount() == 0, "No folders found");
        } else if (tab == TAB_CONTINUE) {
            showOnly(listVideos);
            List<VideoItem> cont = VideoRepository.continueList(this, allVideos);
            if (!searchQuery.isEmpty()) {
                List<VideoItem> out = new ArrayList<>();
                for (VideoItem v : cont) {
                    if (v.displayTitle().toLowerCase().contains(searchQuery.toLowerCase())) out.add(v);
                }
                cont = out;
            }
            currentList = cont;
            continueAdapter.setItems(cont);
            updateEmpty(cont.isEmpty(), "Nothing in progress");
        } else {
            View visible = Prefs.layoutMode(this) == 1 ? gridVideos : listVideos;
            showOnly(visible);
            currentList = filtered();
            VideoRepository.sort(this, currentList);
            if (visible == gridVideos) gridAdapter.setItems(currentList);
            else listAdapter.setItems(currentList);
            updateEmpty(currentList.isEmpty(),
                    searchQuery.isEmpty() ? null : "No matches for \u201c" + searchQuery + "\u201d");
        }
    }

    private void showOnly(View v) {
        listVideos.setVisibility(v == listVideos ? View.VISIBLE : View.GONE);
        gridVideos.setVisibility(v == gridVideos ? View.VISIBLE : View.GONE);
        gridFolders.setVisibility(v == gridFolders ? View.VISIBLE : View.GONE);
        btnViewMode.setVisibility(tab == TAB_VIDEOS ? View.VISIBLE : View.GONE);
    }

    private void updateEmpty(boolean empty, String searchMsg) {
        if (!empty) {
            emptyState.setVisibility(View.GONE);
            return;
        }
        emptyState.setVisibility(View.VISIBLE);
        emptyAction.setVisibility(View.GONE);
        if (searchMsg != null) {
            emptyIcon.setVisibility(View.GONE);
            emptyTitle.setText(searchMsg);
            emptySub.setText("Try a different keyword");
        } else if (tab == TAB_CONTINUE) {
            emptyIcon.setVisibility(View.VISIBLE);
            emptyTitle.setText("No unfinished videos");
            emptySub.setText("Videos you pause halfway will appear here");
        } else {
            emptyIcon.setVisibility(View.VISIBLE);
            emptyTitle.setText(R.string.no_videos);
            emptySub.setText(R.string.no_videos_sub);
        }
    }

    private void switchTab(int t) {
        tab = t;
        folderFilter = null;
        ((TextView) findViewById(R.id.toolbar_title)).setText(R.string.app_name);
        updateTabUi();
        applyCurrentTab();
    }

    private void updateTabUi() {
        int accent = Prefs.accent(this);
        styleTab(tabVideos, tab == TAB_VIDEOS, accent);
        styleTab(tabFolders, tab == TAB_FOLDERS, accent);
        styleTab(tabContinue, tab == TAB_CONTINUE, accent);
    }

    private void styleTab(TextView tv, boolean selected, int accent) {
        if (selected) {
            GradientDrawable bg = Ui.rounded(this, Ui.withAlpha(accent, 0.18f), 12);
            tv.setBackground(bg);
            tv.setTextColor(accent);
        } else {
            tv.setBackgroundResource(R.drawable.bg_card);
            tv.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    // ---------------------------------------------------------------- toolbar

    private void toggleSearch() {
        boolean open = searchField.getVisibility() == View.VISIBLE;
        if (open) {
            searchField.setVisibility(View.GONE);
            findViewById(R.id.toolbar_title).setVisibility(View.VISIBLE);
            searchField.setText("");
        } else {
            findViewById(R.id.toolbar_title).setVisibility(View.GONE);
            searchField.setVisibility(View.VISIBLE);
            searchField.requestFocus();
        }
    }

    private void toggleLayoutMode() {
        int mode = Prefs.layoutMode(this) == 1 ? 0 : 1;
        Prefs.setLayoutMode(this, mode);
        updateViewModeIcon();
        applyCurrentTab();
    }

    private void updateViewModeIcon() {
        btnViewMode.setImageResource(Prefs.layoutMode(this) == 1
                ? R.drawable.ic_list : R.drawable.ic_grid);
    }

    private void showSortMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Newest first");
        pm.getMenu().add(0, 2, 0, "Name (A→Z)");
        pm.getMenu().add(0, 3, 0, "Size");
        pm.getMenu().add(0, 4, 0, "Duration");
        pm.getMenu().add(0, 5, 0, "Ascending order")
                .setCheckable(true);
        pm.getMenu().findItem(5).setChecked(Prefs.sortAsc(this));
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem item) {
                switch (item.getItemId()) {
                    case 1: Prefs.setSortField(MainActivity.this, 0); break;
                    case 2: Prefs.setSortField(MainActivity.this, 1); break;
                    case 3: Prefs.setSortField(MainActivity.this, 2); break;
                    case 4: Prefs.setSortField(MainActivity.this, 3); break;
                    case 5:
                        Prefs.setSortAsc(MainActivity.this, !Prefs.sortAsc(MainActivity.this));
                        break;
                }
                applyCurrentTab();
                return true;
            }
        });
        pm.show();
    }

    // ---------------------------------------------------------------- item actions

    private List<VideoItem> visibleList() {
        if (tab == TAB_CONTINUE) return currentList;
        return currentList;
    }

    @Override public void onItemClicked(VideoItem item, int position) {
        List<VideoItem> queue = visibleList();
        long start = 0;
        if (item.resumePos > 0) start = item.resumePos;
        else if (Prefs.resumeMode(this) != 2) {
            long pos = Prefs.getPos(this, item.key());
            if (pos > 5000) start = pos;
        }
        Intent i = PlayerActivity.intentFor(this, item, queue, position, start);
        startActivity(i);
    }

    @Override public void onItemMenu(VideoItem item, View anchor, int position) {
        showItemMenu(item, anchor);
    }

    @Override public void onFolderClicked(VideoRepository.Folder folder) {
        folderFilter = folder.name;
        tab = TAB_VIDEOS;
        updateTabUi();
        TextView title = (TextView) findViewById(R.id.toolbar_title);
        title.setText(folder.name);
        applyCurrentTab();
        List<VideoItem> vids = VideoRepository.inFolder(allVideos, folder.name);
        Ui.toast(this, folder.name + " · " + vids.size() + " videos");
    }

    @Override public void onFolderMenu(VideoRepository.Folder folder, View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Open folder");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem item) {
                onFolderClicked(folder);
                return true;
            }
        });
        pm.show();
    }

    private void showItemMenu(final VideoItem item, View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, R.string.play);
        pm.getMenu().add(0, 2, 0, R.string.details);
        pm.getMenu().add(0, 3, 0, R.string.share);
        pm.getMenu().add(0, 4, 0, R.string.open_with);
        pm.getMenu().add(0, 5, 0, R.string.delete);
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem m) {
                switch (m.getItemId()) {
                    case 1: {
                        int idx = indexOf(item);
                        onItemClicked(item, Math.max(0, idx));
                        return true;
                    }
                    case 2: showDetails(item); return true;
                    case 3: share(item); return true;
                    case 4: openWith(item); return true;
                    case 5: confirmDelete(item); return true;
                }
                return false;
            }
        });
        pm.show();
    }

    private int indexOf(VideoItem item) {
        for (int i = 0; i < currentList.size(); i++) {
            if (currentList.get(i).key().equals(item.key())) return i;
        }
        return -1;
    }

    private void share(VideoItem item) {
        try {
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType(item.mime != null ? item.mime : "video/*");
            s.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uri));
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Share video"));
        } catch (Exception e) {
            Ui.toast(this, "Couldn't share this file");
        }
    }

    private void openWith(VideoItem item) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(item.uri), item.mime != null ? item.mime : "video/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Open with"));
        } catch (Exception e) {
            Ui.toast(this, "No app can open this file");
        }
    }

    private void showDetails(final VideoItem item) {
        StringBuilder sb = new StringBuilder();
        sb.append("Name: ").append(item.displayName).append("\n");
        sb.append("Folder: ").append(item.folderName()).append("\n");
        sb.append("Size: ").append(Ui.size(item.sizeBytes)).append("\n");
        sb.append("Duration: ").append(Ui.time(item.durationMs)).append("\n");
        sb.append("Added: ").append(Ui.date(item.dateAddedSec)).append("\n");
        if (item.mime != null) sb.append("Type: ").append(item.mime).append("\n");
        if (item.path != null) sb.append("\nPath:\n").append(item.path);
        // extra technical info via retriever (async)
        new Thread(new Runnable() {
            @Override public void run() {
                final StringBuilder extra = new StringBuilder();
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    if (item.path != null && item.path.startsWith("/")) r.setDataSource(item.path);
                    else r.setDataSource(MainActivity.this, Uri.parse(item.uri));
                    String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                    String h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
                    String mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
                    if (w != null && h != null) extra.append("\nResolution: ").append(w).append(" × ").append(h);
                    if (br != null) {
                        try {
                            long b = Long.parseLong(br);
                            extra.append("\nBitrate: ").append(Ui.size(b / 8)).append("/s");
                        } catch (NumberFormatException ignored) {}
                    }
                    if (mime != null) extra.append("\nCodec: ").append(mime);
                } catch (Throwable ignored) {
                } finally {
                    try { r.release(); } catch (Throwable ignored) {}
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("Video details")
                                .setMessage(sb.toString() + extra.toString())
                                .setPositiveButton(R.string.ok, null)
                                .show();
                    }
                });
            }
        }).start();
    }

    private void confirmDelete(final VideoItem item) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete)
                .setMessage("Delete \u201c" + item.displayTitle() + "\u201d?\n\nThis removes the file from this device.")
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { doDelete(item); }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void doDelete(final VideoItem item) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Uri u = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(item.id));
                android.app.PendingIntent t = MediaStore.createTrashRequest(getContentResolver(),
                        java.util.Collections.singletonList(u), true);
                startIntentSenderForResult(t.getIntentSender(), REQ_TRASH, null, 0, 0, 0);
                return;
            } catch (Throwable ignored) {
                // fall through to direct delete
            }
        }
        VideoRepository.deleteAsync(this, item, new VideoRepository.Callback<Boolean>() {
            @Override public void onResult(Boolean ok) {
                Ui.toast(MainActivity.this, ok ? "Deleted" : "Couldn't delete this file");
                if (Boolean.TRUE.equals(ok)) loadLibrary(true);
            }
        });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_TRASH) {
            Ui.toast(this, result == RESULT_OK ? "Moved to trash" : "Delete cancelled");
            loadLibrary(true);
        }
        super.onActivityResult(code, result, data);
    }
}
