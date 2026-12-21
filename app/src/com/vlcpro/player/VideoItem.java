package com.vlcpro.player;

/** A video file model. */
public class VideoItem {

    public String id;
    public String uri;        // content:// or absolute file path
    public String path;       // absolute file path when known (may be null)
    public String title;      // display name (extension stripped for title use)
    public String displayName; // raw file name
    public String bucket;     // folder name
    public String mime;
    public long durationMs;
    public long sizeBytes;
    public long dateAddedSec;

    // resume state (continue watching)
    public long resumePos;
    public long resumeDur;

    public String key() {
        return uri;
    }

    public String displayTitle() {
        String n = displayName != null ? displayName : title;
        if (n == null) return "Unknown";
        int dot = n.lastIndexOf('.');
        if (dot > 0) {
            String ext = n.substring(dot + 1).toLowerCase();
            if (ext.length() <= 5 && ext.matches("[a-z0-9]+")) {
                return n.substring(0, dot);
            }
        }
        return n;
    }

    public String folderName() {
        if (bucket != null && bucket.length() > 0) return bucket;
        if (path != null) {
            int i = path.lastIndexOf('/');
            if (i > 0) {
                String parent = path.substring(path.lastIndexOf('/', i - 1) + 1, i);
                if (parent.length() > 0) return parent;
            }
        }
        return "Storage";
    }
}
