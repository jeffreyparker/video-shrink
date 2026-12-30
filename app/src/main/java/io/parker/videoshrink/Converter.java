package io.parker.videoshrink;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.metrics.LogSessionId;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.Effect;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.ExperimentalApi;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.Presentation;
import androidx.media3.transformer.AudioEncoderSettings;
import androidx.media3.transformer.Codec;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.EncoderUtil;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.InAppMp4Muxer;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Runs one conversion to H.264/AAC MP4 with the phone's own codecs. Use from the main thread. */
@UnstableApi
final class Converter {
    interface Callback {
        void onDone(File output);

        void onFailed(String reason);
    }

    private final Context context;
    private final Source source;
    private final Settings settings;
    private final long startMs;
    private final long endMs;
    private final File output;
    private final Callback callback;
    private Transformer transformer;

    Converter(Context context, Source source, Settings settings, long startMs, long endMs,
              File output, Callback callback) {
        this.context = context.getApplicationContext();
        this.source = source;
        this.settings = settings;
        this.startMs = startMs;
        this.endMs = endMs;
        this.output = output;
        this.callback = callback;
    }

    void start() {
        // OpenGL tone mapping of HDR works on the most phones. If it doesn't here, try the decoder's.
        run(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL);
    }

    /** Percent done, or 0 while that isn't known yet. */
    int progress() {
        ProgressHolder holder = new ProgressHolder();
        return transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE
                ? holder.progress : 0;
    }

    void cancel() {
        transformer.cancel();
        output.delete();
    }

    private void run(int hdrMode) {
        MediaItem.ClippingConfiguration.Builder clip = new MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs);
        if (endMs < source.durationMs) clip.setEndPositionMs(endMs);
        MediaItem item = new MediaItem.Builder()
                .setUri(source.uri)
                .setClippingConfiguration(clip.build())
                .build();

        List<Effect> effects = new ArrayList<>();
        if (settings.fps != Settings.KEEP_FPS) effects.add(new FrameRateLimiter(settings.fps));
        // Never enlarge. Going through Presentation either way forces a re-encode at our bitrate.
        int shortSide = Math.min(settings.shortSide, Math.min(source.width, source.height));
        effects.add(Presentation.createForShortSide(shortSide));

        boolean sound = source.hasAudio && settings.audioKbps != Settings.NO_AUDIO;
        List<EditedMediaItem> edited = List.of(new EditedMediaItem.Builder(item)
                .setRemoveAudio(!sound)
                .setEffects(new Effects(List.of(), effects))
                .build());
        Composition composition = new Composition.Builder(sound
                ? EditedMediaItemSequence.withAudioAndVideoFrom(edited)
                : EditedMediaItemSequence.withVideoFrom(edited))
                .setHdrMode(hdrMode)
                .build();

        transformer = new Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(new Encoders(context, settings))
                // By default the file gets about 400 KB of padding so it can be streamed, which is a
                // lot when the whole thing should be 1 MB.
                .setMuxerFactory(new InAppMp4Muxer.Factory().setAttemptStreamableOutputEnabled(false))
                .addListener(new Transformer.Listener() {
                    @Override
                    public void onCompleted(@NonNull Composition c, @NonNull ExportResult result) {
                        callback.onDone(output);
                    }

                    @Override
                    public void onError(@NonNull Composition c, @NonNull ExportResult result,
                                        @NonNull ExportException e) {
                        output.delete();
                        if (hdrMode == Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
                                && Build.VERSION.SDK_INT >= 31
                                && e.errorCode == ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED) {
                            run(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC);
                        } else {
                            callback.onFailed(e.getErrorCodeName());
                        }
                    }
                })
                .build();
        transformer.start(composition, output.getPath());
    }

    /**
     * Constant if the phone can do it. In variable mode, Android 12+ enforces a minimum quality,
     * which at 480p means about 2 Mbps no matter how little was asked for.
     */
    static int bitrateMode() {
        int cbr = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR;
        for (MediaCodecInfo encoder : EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H264)) {
            if (EncoderUtil.isBitrateModeSupported(encoder, MimeTypes.VIDEO_H264, cbr)) return cbr;
        }
        return MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR;
    }

    /** The default encoders with our bitrates, and told the real output frame rate. */
    private static final class Encoders implements Codec.EncoderFactory {
        private final DefaultEncoderFactory delegate;
        private final int fps;

        Encoders(Context context, Settings settings) {
            fps = settings.fps;
            delegate = new DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(new VideoEncoderSettings.Builder()
                            .setBitrate(settings.videoKbps * 1000)
                            .setBitrateMode(bitrateMode())
                            // Fewer keyframes than the default of one a second: better at low bitrates.
                            .setiFrameIntervalSeconds(3)
                            .build())
                    .setRequestedAudioEncoderSettings(settings.audioKbps == Settings.NO_AUDIO
                            ? AudioEncoderSettings.DEFAULT
                            : new AudioEncoderSettings.Builder()
                                    .setBitrate(settings.audioKbps * 1000)
                                    .build())
                    .build();
        }

        @Override
        public Codec createForAudioEncoding(Format format, @Nullable LogSessionId session)
                throws ExportException {
            return delegate.createForAudioEncoding(format, session);
        }

        @Override
        public Codec createForVideoEncoding(Format format, @Nullable LogSessionId session)
                throws ExportException {
            // Media3 passes on the source's rate. An encoder expecting 60 fps and getting 24 would
            // spend less than half of the bitrate asked for.
            if (fps != Settings.KEEP_FPS
                    && (format.frameRate == Format.NO_VALUE || format.frameRate > fps)) {
                format = format.buildUpon().setFrameRate(fps).build();
            }
            return delegate.createForVideoEncoding(format, session);
        }

        @Override
        @OptIn(markerClass = ExperimentalApi.class)
        public boolean isVideoFormatSupported(Format format) {
            return delegate.isVideoFormatSupported(format);
        }

        @Override
        public boolean audioNeedsEncoding() {
            return delegate.audioNeedsEncoding();
        }

        @Override
        public boolean videoNeedsEncoding() {
            return true;
        }
    }
}
