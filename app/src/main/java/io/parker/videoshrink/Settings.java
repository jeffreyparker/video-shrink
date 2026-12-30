package io.parker.videoshrink;

import android.content.Context;
import android.content.SharedPreferences;

/** What to convert to. The saved copy is the default for the next video. */
final class Settings {
    static final int NO_AUDIO = 0;
    static final int KEEP_FPS = 0;
    /** The video bitrates on offer. */
    static final int[] VIDEO_KBPS = {150, 250, 350, 500, 750, 1000, 1500, 2500, 5000};

    /** Length of the shorter side in pixels, so 480 means 480p in either orientation. */
    int shortSide = 480;
    /** Upper limit on frames per second, or {@link #KEEP_FPS}. */
    int fps = 24;
    int videoKbps = 500;
    /** Or {@link #NO_AUDIO}. */
    int audioKbps = 64;

    static Settings load(Context context) {
        SharedPreferences prefs = prefs(context);
        Settings s = new Settings();
        s.shortSide = prefs.getInt("shortSide", s.shortSide);
        s.fps = prefs.getInt("fps", s.fps);
        s.videoKbps = prefs.getInt("videoKbps", s.videoKbps);
        s.audioKbps = prefs.getInt("audioKbps", s.audioKbps);
        return s;
    }

    void save(Context context) {
        prefs(context).edit()
                .putInt("shortSide", shortSide)
                .putInt("fps", fps)
                .putInt("videoKbps", videoKbps)
                .putInt("audioKbps", audioKbps)
                .apply();
    }

    long estimateBytes(long durationMs, boolean hasAudio) {
        return (videoKbps + (hasAudio ? audioKbps : 0)) * durationMs / 8;
    }

    /** A video bitrate that suits the resolution and frame rate, from {@link #VIDEO_KBPS}. */
    int suggestedVideoKbps() {
        // Positions in VIDEO_KBPS, for 24 fps.
        int i = shortSide <= 240 ? 1 : shortSide <= 360 ? 2 : shortSide <= 480 ? 3 : shortSide <= 720 ? 5 : 6;
        if (fps == KEEP_FPS || fps > 24) i++;
        else if (fps <= 12) i -= 2;
        else if (fps < 24) i--;
        return VIDEO_KBPS[Math.max(0, i)];
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("defaults", Context.MODE_PRIVATE);
    }
}
