package io.parker.videoshrink;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import androidx.media3.common.util.UnstableApi;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Converts real clips with the device's codecs and inspects the files that come out. */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class ConverterTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void defaultsGive480pAt24fps() throws Exception {
        Output out = convert("landscape_720p60.mp4", new Settings(), 0, 0);
        assertEquals(480, Math.min(out.width, out.height));
        assertEquals(854, Math.max(out.width, out.height), 16);
        assertTrue(out.width > out.height);
        assertEquals(24, out.fps(), 0.6);
        assertEquals(4000, out.durationMs, 150);
        assertTrue("has sound", out.hasAudio);
        // 4 s at 564 kbps is 282 KB. Rate control is loose on a clip this short.
        assertTrue("size " + out.file.length(), out.file.length() < 450_000);
    }

    @Test
    public void trimsBothEnds() throws Exception {
        Output out = convert("landscape_720p60.mp4", new Settings(), 1000, 1500);
        assertEquals(1500, out.durationMs, 150);
        assertEquals(24, out.fps(), 1.5);
    }

    @Test
    public void thirtyFpsBecomes24AndPortraitStaysPortrait() throws Exception {
        Output out = convert("portrait_rotated_30fps.mp4", new Settings(), 0, 0);
        assertEquals(480, out.width);
        assertTrue(out.height > 800);
        assertEquals(24, out.fps(), 0.8);
        assertFalse(out.hasAudio);
    }

    @Test
    public void neverEnlargesAndCanDropSound() throws Exception {
        Settings settings = new Settings();
        settings.shortSide = 1080;
        settings.fps = Settings.KEEP_FPS;
        settings.audioKbps = Settings.NO_AUDIO;
        Output out = convert("landscape_720p60.mp4", settings, 0, 2000);
        assertEquals(720, Math.min(out.width, out.height));
        assertEquals(60, out.fps(), 2);
        assertFalse(out.hasAudio);
    }

    @Test
    public void diagnose() throws Exception {
        StringBuilder b = new StringBuilder();
        for (android.media.MediaCodecInfo i : new android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).getCodecInfos()) {
            if (!i.isEncoder()) continue;
            for (String t : i.getSupportedTypes()) if (t.equals("video/avc")) {
                android.media.MediaCodecInfo.EncoderCapabilities c = i.getCapabilitiesForType(t).getEncoderCapabilities();
                b.append(i.getName()).append(" cq/vbr/cbr/cbrfd ");
                for (int m = 0; m < 4; m++) b.append(c.isBitrateModeSupported(m));
                b.append(i.getCapabilitiesForType(t).getVideoCapabilities().getBitrateRange()).append("; ");
            }
        }
        Settings settings = new Settings();
        settings.audioKbps = 0;
        for (int side : new int[]{240, 480}) for (int k : new int[]{150, 500, 1500, 5000}) {
            settings.shortSide = side;
            settings.videoKbps = k;
            b.append(side + "p@" + k + "=" + convert("landscape_720p60.mp4", settings, 0, 0).file.length() * 8 / 4000 + " ");
        }
        throw new AssertionError(b.toString());
    }

    @Test
    public void bitrateSettingControlsSize() throws Exception {
        Settings settings = new Settings();
        settings.audioKbps = Settings.NO_AUDIO;
        long[] sizes = new long[2];
        int[] kbps = {500, 1500};
        for (int i = 0; i < 2; i++) {
            settings.videoKbps = kbps[i];
            sizes[i] = convert("landscape_720p60.mp4", settings, 0, 0).file.length();
        }
        String result = "500 kbps: " + sizes[0] + ", 1500 kbps: " + sizes[1];
        assertTrue(result, sizes[0] < 400_000);
        assertTrue(result, sizes[1] > 2 * sizes[0]);
    }

    private Output convert(String asset, Settings settings, long cutStart, long cutEnd) throws Exception {
        File input = new File(context.getCacheDir(), asset);
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(asset)) {
            Files.copy(in, input.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Source source = Source.open(context, Uri.fromFile(input));
        File output = new File(context.getCacheDir(), "out.mp4");
        output.delete();
        CountDownLatch latch = new CountDownLatch(1);
        String[] error = new String[1];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                new Converter(context, source, settings, cutStart, source.durationMs - cutEnd, output,
                        new Converter.Callback() {
                            @Override public void onDone(File file) { latch.countDown(); }
                            @Override public void onFailed(String reason) {
                                error[0] = reason;
                                latch.countDown();
                            }
                        }).start());
        assertTrue("timed out", latch.await(3, TimeUnit.MINUTES));
        assertNull(error[0]);
        return new Output(output);
    }

    private final class Output {
        final File file;
        final int width;
        final int height;
        final long durationMs;
        boolean hasAudio;
        int frames;
        long firstUs = Long.MAX_VALUE;
        long lastUs = Long.MIN_VALUE;

        Output(File file) throws Exception {
            this.file = file;
            Source s = Source.open(context, Uri.fromFile(file));
            width = s.width;
            height = s.height;
            durationMs = s.durationMs;
            MediaExtractor extractor = new MediaExtractor();
            extractor.setDataSource(file.getPath());
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime.startsWith("video/")) {
                    assertEquals("video/avc", mime);
                    extractor.selectTrack(i);
                } else {
                    assertEquals("audio/mp4a-latm", mime);
                    hasAudio = true;
                }
            }
            for (; extractor.getSampleTime() >= 0; extractor.advance()) {
                frames++;
                firstUs = Math.min(firstUs, extractor.getSampleTime());
                lastUs = Math.max(lastUs, extractor.getSampleTime());
            }
            extractor.release();
        }

        double fps() {
            return (frames - 1) * 1e6 / (lastUs - firstUs);
        }
    }
}
