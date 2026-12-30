package io.parker.videoshrink;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.core.content.FileProvider;
import androidx.media3.common.util.UnstableApi;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** The whole app: pick or receive a video, choose trim and output, convert, share. */
@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends Activity {
    private static final int PICK = 1;
    private static final int[] RESOLUTIONS = {240, 360, 480, 720, 1080};
    private static final int[] FPS = {12, 15, 24, 30, Settings.KEEP_FPS};
    private static final int[] AUDIO_KBPS = {Settings.NO_AUDIO, 32, 64, 96, 128};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private Settings settings;
    private Source source;
    private Converter converter;
    private File result;

    private EditText trimStart;
    private EditText trimEnd;
    private TextView status;
    private ProgressBar progress;
    private Button convert;
    private View share;
    private View view;
    private View save;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_main);
        settings = Settings.load(this);
        int[] unsaved = saved == null ? null : saved.getIntArray("settings");
        if (unsaved != null) {
            settings.shortSide = unsaved[0];
            settings.fps = unsaved[1];
            settings.videoKbps = unsaved[2];
            settings.audioKbps = unsaved[3];
        }
        trimStart = findViewById(R.id.trim_start);
        trimEnd = findViewById(R.id.trim_end);
        status = findViewById(R.id.status);
        progress = findViewById(R.id.progress);
        convert = findViewById(R.id.convert);
        share = findViewById(R.id.share);
        view = findViewById(R.id.view);
        save = findViewById(R.id.save);

        setUpTrim(trimStart, R.id.trim_start_less, R.id.trim_start_more);
        setUpTrim(trimEnd, R.id.trim_end_less, R.id.trim_end_more);
        setUpChoice(R.id.resolution, RESOLUTIONS, settings.shortSide, v -> v + "p",
                v -> {
                    settings.shortSide = v;
                    suggestBitrate();
                });
        setUpChoice(R.id.fps, FPS, settings.fps, v -> v == Settings.KEEP_FPS ? "Same as source" : v + " fps",
                v -> {
                    settings.fps = v;
                    suggestBitrate();
                });
        setUpChoice(R.id.video_bitrate, Settings.VIDEO_KBPS, settings.videoKbps, v -> v + " kbps",
                v -> settings.videoKbps = v);
        setUpChoice(R.id.audio_bitrate, AUDIO_KBPS, settings.audioKbps,
                v -> v == Settings.NO_AUDIO ? "No sound" : v + " kbps", v -> settings.audioKbps = v);

        findViewById(R.id.pick).setOnClickListener(v -> pick());
        findViewById(R.id.save_defaults).setOnClickListener(v -> {
            settings.save(this);
            toast(getString(R.string.defaults_saved));
        });
        convert.setOnClickListener(v -> {
            if (converter == null) convert();
            else cancel();
        });
        share.setOnClickListener(v -> share());
        view.setOnClickListener(v -> view());
        save.setOnClickListener(v -> saveToGallery());

        refresh();
        Intent intent = getIntent();
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) load(uri);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putIntArray("settings", new int[]{
                settings.shortSide, settings.fps, settings.videoKbps, settings.audioKbps});
    }

    @Override
    protected void onDestroy() {
        if (converter != null) converter.cancel();
        handler.removeCallbacksAndMessages(null);
        io.shutdown();
        super.onDestroy();
    }

    // Picking

    private void pick() {
        Intent intent = Build.VERSION.SDK_INT >= 33
                ? new Intent(MediaStore.ACTION_PICK_IMAGES)
                : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent.setType("video/*"), PICK);
    }

    @Override
    protected void onActivityResult(int request, int code, Intent data) {
        if (request == PICK && code == RESULT_OK && data != null && data.getData() != null) {
            load(data.getData());
        }
    }

    private void load(Uri uri) {
        // Another app could otherwise share a path to this app's own private files.
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            showSource(null);
            return;
        }
        io.execute(() -> {
            Source loaded = null;
            try {
                loaded = Source.open(this, uri);
            } catch (IOException | RuntimeException e) {
                // Shown as "couldn't open" below.
            }
            Source s = loaded;
            handler.post(() -> showSource(s));
        });
    }

    private void showSource(Source loaded) {
        source = loaded;
        result = null;
        trimStart.setText("0");
        trimEnd.setText("0");
        ImageView thumbnail = findViewById(R.id.thumbnail);
        TextView info = findViewById(R.id.source_info);
        thumbnail.setImageBitmap(source == null ? null : source.thumbnail);
        thumbnail.setVisibility(source == null || source.thumbnail == null ? View.GONE : View.VISIBLE);
        info.setText(source == null
                ? getString(R.string.cant_open)
                : getString(R.string.source_info, time(source.durationMs),
                        source.width + "×" + source.height, size(source.bytes)));
        ((Button) findViewById(R.id.pick)).setText(source == null ? R.string.pick : R.string.pick_other);
        refresh();
    }

    // Options

    private void setUpTrim(EditText field, int less, int more) {
        findViewById(less).setOnClickListener(v -> step(field, -1));
        findViewById(more).setOnClickListener(v -> step(field, 1));
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void afterTextChanged(Editable s) { changed(); }
        });
    }

    private void step(EditText field, int seconds) {
        long ms = Math.max(0, millis(field) + seconds * 1000L);
        field.setText(BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString());
        field.setSelection(field.length());
    }

    private static long millis(EditText field) {
        try {
            return new BigDecimal(field.getText().toString()).movePointRight(3).longValue();
        } catch (NumberFormatException e) {
            return 0; // Empty, or a lone decimal point.
        }
    }

    private void setUpChoice(int id, int[] values, int current, IntFunction<String> label, IntConsumer set) {
        Spinner spinner = findViewById(id);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.choice);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        int selected = 0;
        for (int i = 0; i < values.length; i++) {
            adapter.add(label.apply(values[i]));
            if (values[i] == current) selected = i;
        }
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private int last = spinner.getSelectedItemPosition();

            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long row) {
                if (position == last) return; // Also fires once for the initial selection.
                last = position;
                set.accept(values[position]);
                changed();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    /** Keeps the bitrate in step with the resolution and frame rate. It can still be changed after. */
    private void suggestBitrate() {
        settings.videoKbps = settings.suggestedVideoKbps();
        for (int i = 0; i < Settings.VIDEO_KBPS.length; i++) {
            if (Settings.VIDEO_KBPS[i] == settings.videoKbps) {
                ((Spinner) findViewById(R.id.video_bitrate)).setSelection(i);
            }
        }
    }

    /** An option changed, so a finished conversion no longer matches the screen. */
    private void changed() {
        if (converter != null) return;
        result = null;
        refresh();
    }

    private long keptMs() {
        return source.durationMs - millis(trimStart) - millis(trimEnd);
    }

    private void refresh() {
        boolean busy = converter != null;
        boolean ready = source != null && keptMs() > 0;
        convert.setText(busy ? R.string.cancel : R.string.convert);
        convert.setEnabled(busy || ready);
        convert.setVisibility(result == null ? View.VISIBLE : View.GONE);
        share.setVisibility(result == null ? View.GONE : View.VISIBLE);
        findViewById(R.id.view_or_save).setVisibility(result == null ? View.GONE : View.VISIBLE);
        save.setEnabled(true);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        for (int id : new int[]{R.id.pick, R.id.trim_start, R.id.trim_start_less, R.id.trim_start_more,
                R.id.trim_end, R.id.trim_end_less, R.id.trim_end_more, R.id.resolution, R.id.fps,
                R.id.video_bitrate, R.id.audio_bitrate}) {
            findViewById(id).setEnabled(!busy);
        }
        if (busy) return;
        if (result != null) {
            status.setText(getString(R.string.done, size(source.bytes), size(result.length())));
        } else if (ready) {
            status.setText(getString(R.string.estimate, time(keptMs()),
                    size(settings.estimateBytes(keptMs(), source.hasAudio))));
        } else {
            status.setText(source == null ? "" : getString(R.string.nothing_left));
        }
    }

    // Converting

    private void convert() {
        File dir = new File(getCacheDir(), "converted");
        dir.mkdirs();
        deleteOld(dir);
        String base = source.name.replaceFirst("\\.[^.]*$", "").replaceAll("[^\\w .()-]", "_");
        File output = new File(dir, base + "-" + settings.shortSide + "p.mp4");
        for (int i = 2; output.exists(); i++) {
            output = new File(dir, base + "-" + settings.shortSide + "p-" + i + ".mp4");
        }

        converter = new Converter(this, source, settings, millis(trimStart),
                source.durationMs - millis(trimEnd), output, new Converter.Callback() {
            @Override
            public void onDone(File file) {
                finished();
                result = file;
                refresh();
            }

            @Override
            public void onFailed(String reason) {
                finished();
                refresh();
                status.setText(getString(R.string.failed, reason));
            }
        });
        // Android pauses background apps, so keep the screen on until it's done.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
        converter.start();
        showProgress();
    }

    private void showProgress() {
        if (converter == null) return;
        int percent = converter.progress();
        progress.setProgress(percent);
        status.setText(getString(R.string.converting, percent));
        handler.postDelayed(this::showProgress, 200);
    }

    private void cancel() {
        converter.cancel();
        finished();
        refresh();
    }

    private void finished() {
        converter = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Keeps recent files, because an app they were shared to may still be reading them. */
    private static void deleteOld(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (System.currentTimeMillis() - file.lastModified() > DateUtils.DAY_IN_MILLIS) file.delete();
        }
    }

    // Results

    private Uri resultUri() {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", result);
    }

    /** Plays the result in the phone's own video player. */
    private void view() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(resultUri(), "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_player));
        }
    }

    private void share() {
        Uri uri = resultUri();
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(null, uri));
        startActivity(Intent.createChooser(send, null)
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new android.content.ComponentName[]{getComponentName()}));
    }

    private void saveToGallery() {
        File file = result;
        save.setEnabled(false);
        io.execute(() -> {
            String message;
            boolean ok = false;
            try {
                copyToGallery(file);
                message = getString(R.string.saved);
                ok = true;
            } catch (IOException | RuntimeException e) {
                message = getString(R.string.save_failed, e.getMessage());
            }
            String text = message;
            boolean retry = !ok;
            handler.post(() -> {
                toast(text);
                if (retry) save.setEnabled(true);
            });
        });
    }

    private void copyToGallery(File file) throws IOException {
        ContentResolver resolver = getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, file.getName());
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Video Shrink");
        values.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (uri == null) throw new IOException("no storage");
        try {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("no storage");
                Files.copy(file.toPath(), out);
            }
            values.clear();
            values.put(MediaStore.Video.Media.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null);
            throw e;
        }
    }

    // Formatting

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private String size(long bytes) {
        return Formatter.formatShortFileSize(this, bytes);
    }

    private static String time(long ms) {
        return DateUtils.formatElapsedTime(Math.max(1, Math.round(ms / 1000.0)));
    }
}
