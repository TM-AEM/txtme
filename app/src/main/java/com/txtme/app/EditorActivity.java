package com.txtme.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EditorActivity extends Activity {

    static final String EXTRA_READ_ONLY = "read_only";

    static final String SHARE_MIME_TYPE = "text/plain";
    static final int MAX_SHARE_TEXT_CHARS = 100_000;
    static final long AUTOSAVE_DELAY_MS = 2000L;
    private static final long SAVED_HIDE_DELAY_MS = 1500L;

    private FileStore store;
    private Prefs prefs;
    private EditText editor;
    private TextView title;
    private TextView status;
    private ImageButton btnMonospace;

    private Uri uri;
    private boolean readOnly;
    private boolean dirty;
    private boolean loading;
    private boolean darkTheme;
    private boolean savedInBackground;
    private boolean saveFailedInBackground;
    private boolean syncSaveFailureNotified;
    private String lastSavedText = "";
    private Handler handler;
    private Runnable hideStatusRunnable;
    private Debouncer debouncer;

    private final Object writeLock = new Object();
    private volatile int writeGeneration;
    private ExecutorService writeExecutor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new Prefs(this);
        applyTheme();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        store = new FileStore(this);
        editor = findViewById(R.id.editor);
        title = findViewById(R.id.title);
        status = findViewById(R.id.status);
        btnMonospace = findViewById(R.id.btnMonospace);

        uri = getIntent().getData();
        readOnly = getIntent().getBooleanExtra(EXTRA_READ_ONLY, false) || uri == null;
        if (uri == null) {
            toast(R.string.open_failed);
            finish();
            return;
        }

        handler = new Handler(Looper.getMainLooper());
        hideStatusRunnable = () -> {
            if (status != null) {
                status.setVisibility(View.GONE);
            }
        };
        debouncer = new Debouncer(new Debouncer.Scheduler() {
            @Override
            public void postDelayed(Runnable action, long delayMillis) {
                handler.postDelayed(action, delayMillis);
            }

            @Override
            public void removeCallbacks(Runnable action) {
                handler.removeCallbacks(action);
            }
        }, AUTOSAVE_DELAY_MS, this::saveLatest);
        writeExecutor = Executors.newSingleThreadExecutor();

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnShare).setOnClickListener(v -> share());
        findViewById(R.id.btnFontUp).setOnClickListener(v -> changeFont(1));
        findViewById(R.id.btnFontDown).setOnClickListener(v -> changeFont(-1));
        btnMonospace.setOnClickListener(v -> toggleMonospace());

        title.setText(displayName(uri));
        applyEditorStyle();
        setupAutosave();
        load();
    }

    private void applyTheme() {
        darkTheme = isDarkThemeSelected();
        setTheme(darkTheme ? R.style.Theme_Txtme_Dark : R.style.Theme_Txtme_Light);
    }

    private boolean isDarkThemeSelected() {
        int mode = prefs.theme();
        if (mode == Prefs.THEME_DARK) {
            return true;
        }
        if (mode == Prefs.THEME_LIGHT) {
            return false;
        }
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private void setupAutosave() {
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (loading || readOnly) {
                    return;
                }
                dirty = true;
                debouncer.schedule();
            }
        });
    }

    private void load() {
        final Uri source = uri;
        editor.setEnabled(false);
        showMessage(R.string.loading);
        new Thread(() -> {
            long size = store.sizeOf(source);
            FileStore.Content content = null;
            boolean ok = true;
            try {
                content = store.readLimited(source, FileStore.MAX_EDITABLE_BYTES);
            } catch (Exception e) {
                ok = false;
            }
            final boolean success = ok;
            final FileStore.Content loaded = content;
            final boolean oversized = success && exceedsEditableLimit(size, loaded.truncated);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!success) {
                    toast(R.string.open_failed);
                    finish();
                    return;
                }
                loading = true;
                lastSavedText = loaded.text;
                editor.setText(loaded.text);
                editor.setSelection(editor.getText().length());
                loading = false;
                editor.setEnabled(true);
                hideStatus();
                if (oversized) {
                    readOnly = true;
                    makeReadOnly();
                    showMessage(loaded.truncated
                            ? R.string.large_file_preview
                            : R.string.large_file_read_only);
                } else if (readOnly) {
                    makeReadOnly();
                }
            });
        }).start();
    }

    static boolean exceedsEditableLimit(long size, boolean truncated) {
        return truncated || size > FileStore.MAX_EDITABLE_BYTES;
    }

    private void makeReadOnly() {
        editor.setKeyListener(null);
        editor.setFocusable(false);
        editor.setCursorVisible(false);
        title.setText(displayName(uri) + " \u00B7 " + getString(R.string.read_only));
    }

    private void saveLatest() {
        if (readOnly || uri == null || writeExecutor == null || writeExecutor.isShutdown()) {
            return;
        }
        final String text = editor.getText().toString();
        if (text.equals(lastSavedText)) {
            dirty = false;
            showSaved();
            return;
        }
        final int generation = ++writeGeneration;
        showSaving();
        try {
            writeExecutor.execute(() -> {
                boolean success;
                synchronized (writeLock) {
                    if (generation != writeGeneration) {
                        return;
                    }
                    try {
                        store.write(uri, text);
                        success = true;
                    } catch (Exception e) {
                        success = false;
                    }
                }
                final boolean saved = success;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (generation != writeGeneration) {
                        return;
                    }
                    if (saved) {
                        lastSavedText = text;
                        syncSaveFailureNotified = false;
                        if (text.equals(editor.getText().toString())) {
                            dirty = false;
                            showSaved();
                        } else {
                            debouncer.schedule();
                        }
                    } else {
                        dirty = true;
                        showError();
                    }
                });
            });
        } catch (RuntimeException e) {
            dirty = true;
            showError();
        }
    }

    private void saveSyncOnPause() {
        if (debouncer != null) {
            debouncer.cancel();
        }
        if (readOnly || uri == null || !dirty) {
            return;
        }
        final String text = editor.getText().toString();
        if (text.equals(lastSavedText)) {
            dirty = false;
            return;
        }
        ++writeGeneration;
        synchronized (writeLock) {
            try {
                store.write(uri, text);
                lastSavedText = text;
                dirty = false;
                savedInBackground = true;
                saveFailedInBackground = false;
                syncSaveFailureNotified = false;
            } catch (Exception e) {
                dirty = true;
                savedInBackground = false;
                saveFailedInBackground = true;
                if (!syncSaveFailureNotified) {
                    syncSaveFailureNotified = true;
                    toast(R.string.save_failed);
                }
            }
        }
    }

    private void showSaving() {
        setStatus(R.string.saving, false);
    }

    private void showSaved() {
        setStatus(R.string.saved, false);
        handler.postDelayed(hideStatusRunnable, SAVED_HIDE_DELAY_MS);
    }

    private void showError() {
        setStatus(R.string.save_failed, true);
    }

    private void showMessage(int resId) {
        setStatus(resId, false);
    }

    private void hideStatus() {
        if (handler != null) {
            handler.removeCallbacks(hideStatusRunnable);
        }
        if (status != null) {
            status.setVisibility(View.GONE);
        }
    }

    private void setStatus(int resId, boolean error) {
        if (status == null) {
            return;
        }
        if (handler != null) {
            handler.removeCallbacks(hideStatusRunnable);
        }
        status.setText(resId);
        int colorRes = error
                ? (darkTheme ? R.color.error_dark : R.color.error_light)
                : (darkTheme ? R.color.hint_dark : R.color.hint_light);
        status.setTextColor(getResources().getColor(colorRes));
        status.setVisibility(View.VISIBLE);
    }

    private void share() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(SHARE_MIME_TYPE);
        String text = editor.getText().toString();
        // Binder transactions are ~1 MB; large files are shared by URI only.
        if (canShareTextInline(text.length())) {
            intent.putExtra(Intent.EXTRA_TEXT, text);
        }
        if (uri != null) {
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share)));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast(R.string.share_failed);
        }
    }

    static boolean canShareTextInline(int length) {
        return length <= MAX_SHARE_TEXT_CHARS;
    }

    private void changeFont(int delta) {
        int value = Math.max(Prefs.MIN_FONT_SIZE,
                Math.min(Prefs.MAX_FONT_SIZE, prefs.fontSize() + delta));
        prefs.setFontSize(value);
        editor.setTextSize(value);
    }

    private void toggleMonospace() {
        prefs.setMonospace(!prefs.monospace());
        applyEditorStyle();
    }

    private void applyEditorStyle() {
        editor.setTextSize(prefs.fontSize());
        editor.setTypeface(prefs.monospace() ? Typeface.MONOSPACE : Typeface.DEFAULT);
        btnMonospace.setAlpha(prefs.monospace() ? 1f : 0.5f);
    }

    private String displayName(Uri target) {
        try (Cursor cursor = getContentResolver().query(target,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null) {
                    return name;
                }
            }
        } catch (Exception ignored) {
            // Fall back to the URI path segment.
        }
        String segment = target.getLastPathSegment();
        return segment == null ? getString(R.string.untitled) : segment;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (editor != null && isDarkThemeSelected() != darkTheme) {
            recreate();
            return;
        }
        if (editor != null && btnMonospace != null) {
            applyEditorStyle();
        }
        if (savedInBackground) {
            savedInBackground = false;
            showSaved();
        } else if (saveFailedInBackground) {
            saveFailedInBackground = false;
            showError();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveSyncOnPause();
    }

    @Override
    protected void onDestroy() {
        if (debouncer != null) {
            debouncer.cancel();
        }
        saveSyncOnPause();
        if (handler != null) {
            handler.removeCallbacks(hideStatusRunnable);
        }
        if (writeExecutor != null) {
            writeExecutor.shutdown();
        }
        super.onDestroy();
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }

    /**
     * Debounces a single action: every {@link #schedule()} cancels the previous
     * pending run and posts a new one after the fixed delay.
     */
    static final class Debouncer {

        interface Scheduler {
            void postDelayed(Runnable action, long delayMillis);

            void removeCallbacks(Runnable action);
        }

        private final Scheduler scheduler;
        private final long delayMillis;
        private final Runnable action;

        Debouncer(Scheduler scheduler, long delayMillis, Runnable action) {
            this.scheduler = scheduler;
            this.delayMillis = delayMillis;
            this.action = action;
        }

        void schedule() {
            scheduler.removeCallbacks(action);
            scheduler.postDelayed(action, delayMillis);
        }

        void cancel() {
            scheduler.removeCallbacks(action);
        }

        long delayMillis() {
            return delayMillis;
        }
    }
}
