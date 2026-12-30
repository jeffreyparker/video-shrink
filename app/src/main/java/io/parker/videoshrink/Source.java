package io.parker.videoshrink;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.IOException;

/** A picked video and the facts about it that the app needs. */
final class Source {
    final Uri uri;
    String name = "video";
    long bytes;
    long durationMs;
    /** As displayed, after rotation. */
    int width;
    int height;
    boolean hasAudio;
    Bitmap thumbnail;

    private Source(Uri uri) {
        this.uri = uri;
    }

    /** Reads from storage, so call it off the main thread. */
    static Source open(Context context, Uri uri) throws IOException {
        Source s = new Source(uri);
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                if (!c.isNull(0)) s.name = c.getString(0);
                if (!c.isNull(1)) s.bytes = c.getLong(1);
            }
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(context, uri);
            s.durationMs = number(r, MediaMetadataRetriever.METADATA_KEY_DURATION);
            int w = (int) number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            int h = (int) number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            boolean sideways = number(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0;
            s.width = sideways ? h : w;
            s.height = sideways ? w : h;
            s.hasAudio = "yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
            if (s.durationMs <= 0 || w <= 0 || h <= 0) throw new IOException("not a video");
            s.thumbnail = r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720);
        } finally {
            r.release();
        }
        return s;
    }

    private static long number(MediaMetadataRetriever r, int key) {
        String value = r.extractMetadata(key);
        return value == null ? 0 : Long.parseLong(value);
    }
}
