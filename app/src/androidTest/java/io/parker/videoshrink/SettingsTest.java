package io.parker.videoshrink;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class SettingsTest {
    @Test
    public void suggestsTheDefaultBitrateForTheDefaults() {
        Settings settings = new Settings();
        assertEquals(settings.videoKbps, settings.suggestedVideoKbps());
    }

    @Test
    public void suggestsMoreForHigherResolutionAndFrameRate() {
        int last = 0;
        for (int shortSide : new int[]{240, 360, 480, 720, 1080}) {
            int at24 = suggested(shortSide, 24);
            assertTrue(at24 > last);
            last = at24;
            assertTrue(suggested(shortSide, 12) <= suggested(shortSide, 15));
            assertTrue(suggested(shortSide, 15) < at24);
            assertTrue(suggested(shortSide, 30) > at24);
            assertEquals(suggested(shortSide, 30), suggested(shortSide, Settings.KEEP_FPS));
        }
    }

    @Test
    public void estimateCountsAudioOnlyIfThereIsSome() {
        Settings settings = new Settings();
        assertEquals((500 + 64) * 10_000 / 8, settings.estimateBytes(10_000, true));
        assertEquals(500 * 10_000 / 8, settings.estimateBytes(10_000, false));
    }

    private static int suggested(int shortSide, int fps) {
        Settings settings = new Settings();
        settings.shortSide = shortSide;
        settings.fps = fps;
        return settings.suggestedVideoKbps();
    }
}
