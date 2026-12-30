package io.parker.videoshrink;

import android.content.Context;

import androidx.media3.common.GlObjectsProvider;
import androidx.media3.common.GlTextureInfo;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.GlEffect;
import androidx.media3.effect.GlShaderProgram;
import androidx.media3.effect.PassthroughShaderProgram;

/**
 * Drops frames so the average rate is at most {@code fps}.
 *
 * <p>Media3's own FrameDropEffect picks the closest whole fraction of the source rate, so 30 fps
 * can't become 24. This keeps the first frame in each 1/fps slot instead, which averages out right
 * for any source rate.
 */
@UnstableApi
final class FrameRateLimiter implements GlEffect {
    private final int fps;

    FrameRateLimiter(int fps) {
        this.fps = fps;
    }

    @Override
    public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr) {
        return new Program(fps);
    }

    /** Decides which frames to keep. Timestamps must be increasing. */
    static final class Slots {
        private final int fps;
        private long firstUs;
        private long lastSlot = -1;

        Slots(int fps) {
            this.fps = fps;
        }

        boolean keep(long timeUs) {
            if (lastSlot < 0) firstUs = timeUs;
            // Half a millisecond of slack, because source timestamps are rounded.
            long slot = (timeUs - firstUs + 500) * fps / 1_000_000;
            if (slot <= lastSlot) return false;
            lastSlot = slot;
            return true;
        }

        void reset() {
            lastSlot = -1;
        }
    }

    private static final class Program extends PassthroughShaderProgram {
        private final Slots slots;

        Program(int fps) {
            slots = new Slots(fps);
        }

        @Override
        public void queueInputFrame(GlObjectsProvider gl, GlTextureInfo texture, long timeUs) {
            if (slots.keep(timeUs)) {
                super.queueInputFrame(gl, texture, timeUs);
            } else {
                getInputListener().onInputFrameProcessed(texture);
                getInputListener().onReadyToAcceptInputFrame();
            }
        }

        @Override
        public void signalEndOfCurrentInputStream() {
            super.signalEndOfCurrentInputStream();
            slots.reset();
        }

        @Override
        public void flush() {
            super.flush();
            slots.reset();
        }
    }
}
