package com.txtme.app;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EditorActivity extends Activity {

    static final String EXTRA_READ_ONLY = "read_only";

    static final String SHARE_MIME_TYPE = "text/plain";
    static final int MAX_SHARE_TEXT_CHARS = 100_000;
    static final long AUTOSAVE_DELAY_MS = 2000L;
    static final long DRAFT_DELAY_MS = 400L;
    static final int LARGE_PAGE_CHARS = 16 * 1024;
    static final int LARGE_PAGE_THRESHOLD_CHARS = 256 * 1024;
    static final int LONG_LINE_THRESHOLD_CHARS = 16 * 1024;
    private static final long SAVED_HIDE_DELAY_MS = 1500L;
    private static final int REQ_SAVE_COPY = 3;

    private FileStore store;
    private FileStore.DraftStore draftStore;
    private Prefs prefs;
    private EditText editor;
    private TextView title;
    private TextView status;
    private ImageButton btnMonospace;
    private View pageBar;
    private TextView pageLabel;
    private TextView btnPagePrev;
    private TextView btnPageNext;

    private Uri uri;
    private boolean readOnly;
    private boolean sourceUnavailable;
    private boolean dirty;
    private boolean loading;
    private boolean darkTheme;
    private boolean savedInBackground;
    private boolean saveFailedInBackground;
    private boolean syncSaveFailureNotified;
    private boolean paged;
    private final PageBuffer pageBuffer = new PageBuffer();
    private int editRevision;
    private String lastSavedText = "";
    private String baseTextSha256 = "";
    private long baseModified = -1L;
    private long baseSize = -1L;
    private String currentDisplayName = "";
    private String pendingCopyText;
    private FileStore.Draft activeUnavailableDraft;
    private Handler handler;
    private Runnable hideStatusRunnable;
    private Debouncer debouncer;
    private Debouncer draftDebouncer;

    private final Object writeLock = new Object();
    private volatile int writeGeneration;
    private ExecutorService writeExecutor;
    private ExecutorService draftExecutor;
    private DraftCoordinator draftCoordinator;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new Prefs(this);
        applyTheme();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_editor);

        store = new FileStore(this);
        draftStore = store.draftStore();
        editor = findViewById(R.id.editor);
        title = findViewById(R.id.title);
        status = findViewById(R.id.status);
        btnMonospace = findViewById(R.id.btnMonospace);
        pageBar = findViewById(R.id.pageBar);
        pageLabel = findViewById(R.id.pageLabel);
        btnPagePrev = findViewById(R.id.btnPagePrev);
        btnPageNext = findViewById(R.id.btnPageNext);

        uri = getIntent().getData();
        readOnly = getIntent().getBooleanExtra(EXTRA_READ_ONLY, false) || uri == null;
        if (uri == null) {
            toast(R.string.open_failed);
            finish();
            return;
        }
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof String) {
            pendingCopyText = (String) retained;
        }

        handler = new Handler(Looper.getMainLooper());
        hideStatusRunnable = () -> {
            if (status != null) {
                status.setVisibility(View.GONE);
            }
        };
        Debouncer.Scheduler mainScheduler = new Debouncer.Scheduler() {
            @Override
            public void postDelayed(Runnable action, long delayMillis) {
                handler.postDelayed(action, delayMillis);
            }

            @Override
            public void removeCallbacks(Runnable action) {
                handler.removeCallbacks(action);
            }
        };
        debouncer = new Debouncer(mainScheduler, AUTOSAVE_DELAY_MS, this::saveLatest);
        draftDebouncer = new Debouncer(mainScheduler, DRAFT_DELAY_MS, this::persistDraftAsync);
        writeExecutor = Executors.newSingleThreadExecutor();
        draftExecutor = Executors.newSingleThreadExecutor();
        draftCoordinator = new DraftCoordinator(draftStore, command -> {
            if (draftExecutor != null && !draftExecutor.isShutdown()) {
                draftExecutor.execute(command);
            }
        });

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnShare).setOnClickListener(v -> share());
        findViewById(R.id.btnFontUp).setOnClickListener(v -> changeFont(1));
        findViewById(R.id.btnFontDown).setOnClickListener(v -> changeFont(-1));
        btnMonospace.setOnClickListener(v -> toggleMonospace());
        btnMonospace.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCheckable(true);
                info.setChecked(prefs != null && prefs.monospace());
            }
        });
        btnPagePrev.setOnClickListener(v -> movePage(-1));
        btnPageNext.setOnClickListener(v -> movePage(1));

        currentDisplayName = displayName(uri);
        title.setText(currentDisplayName);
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
                editRevision++;
                draftDebouncer.schedule();
                debouncer.schedule();
            }
        });
    }

    private void load() {
        final Uri source = uri;
        editor.setEnabled(false);
        showMessage(R.string.loading);
        new Thread(() -> {
            FileStore.Draft existingDraft = draftStore.loadDraft(source.toString());
            long size = store.sizeOf(source);
            long modified = store.lastModifiedOf(source);
            FileStore.Content content = null;
            boolean ok = true;
            try {
                content = store.readLimited(source, FileStore.MAX_EDITABLE_BYTES);
            } catch (Exception e) {
                ok = false;
            }
            final boolean success = ok;
            final FileStore.Content loaded = content;
            final FileStore.RecoveryEvaluation evaluation = FileStore.DraftStore.evaluateRecovery(
                    existingDraft,
                    success && loaded != null ? loaded.text : null,
                    modified,
                    success,
                    success && loaded != null && loaded.truncated);
            if (evaluation.action == FileStore.RecoveryAction.ALREADY_SYNCED
                    && loaded != null && !loaded.truncated) {
                draftStore.deleteDraftIfTextMatches(source.toString(), loaded.text);
            }
            final boolean oversized = success && exceedsEditableLimit(size, loaded.truncated);
            final boolean needsPaging = success
                    && usesPagedEditor(loaded.text.length(), longestLineLength(loaded.text));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!success) {
                    if (evaluation.action == FileStore.RecoveryAction.SOURCE_UNAVAILABLE
                            && evaluation.draft != null) {
                        activeUnavailableDraft = evaluation.draft;
                        loading = false;
                        hideStatus();
                        if (pendingCopyText == null) {
                            showUnavailableSourceDialog(evaluation.draft);
                        }
                        return;
                    }
                    toast(R.string.open_failed);
                    finish();
                    return;
                }
                baseSize = size;
                baseModified = modified;
                baseTextSha256 = FileStore.sha256Hex(loaded.text);
                applyLoadedDocument(loaded.text, needsPaging, oversized, loaded.truncated);
                if (evaluation.action == FileStore.RecoveryAction.RESTORE_CLEAN
                        && evaluation.draft != null && pendingCopyText == null) {
                    showCleanRestoreDialog(evaluation.draft, loaded.text, oversized);
                } else if (evaluation.action == FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED
                        && evaluation.draft != null && pendingCopyText == null) {
                    showConflictDialog(evaluation.draft, loaded.text, oversized);
                }
            });
        }).start();
    }

    private void applyLoadedDocument(
            String text, boolean needsPaging, boolean oversized, boolean truncated) {
        loading = true;
        paged = needsPaging;
        if (paged) {
            pageBuffer.open(text);
            lastSavedText = "";
            editor.setText(pageBuffer.currentSlice());
        } else {
            lastSavedText = text;
            editor.setText(text);
        }
        editor.setSelection(editor.getText().length());
        loading = false;
        editor.setEnabled(true);
        hideStatus();
        updatePageBar();
        if (oversized) {
            readOnly = true;
            makeReadOnly();
            showMessage(truncated
                    ? R.string.large_file_preview
                    : R.string.large_file_read_only);
        } else if (readOnly) {
            makeReadOnly();
        }
    }

    private void showCleanRestoreDialog(
            FileStore.Draft draft, String baseFileText, boolean oversized) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.draft_recover_title)
                .setMessage(getString(R.string.draft_recover_message, currentDisplayName))
                .setNegativeButton(R.string.draft_discard, (d, w) -> deleteDraftAsync(uri));
        if (!oversized && !readOnly) {
            builder.setPositiveButton(R.string.draft_restore,
                    (d, w) -> restoreDraftIntoEditor(draft.text, baseFileText));
        } else {
            builder.setPositiveButton(R.string.draft_save_copy,
                    (d, w) -> startSaveCopy(draft.text, draft.displayName));
        }
        builder.show();
    }

    private void showConflictDialog(
            FileStore.Draft draft, String baseFileText, boolean oversized) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.draft_recover_title)
                .setMessage(getString(R.string.draft_conflict_message, currentDisplayName))
                .setNeutralButton(R.string.draft_save_copy,
                        (d, w) -> startSaveCopy(draft.text, draft.displayName))
                .setNegativeButton(R.string.draft_discard, (d, w) -> deleteDraftAsync(uri));
        if (!oversized && !readOnly) {
            builder.setPositiveButton(R.string.draft_use,
                    (d, w) -> restoreDraftIntoEditor(draft.text, baseFileText));
        }
        builder.show();
    }

    private void showUnavailableSourceDialog(FileStore.Draft draft) {
        String label = draft.displayName.isEmpty() ? currentDisplayName : draft.displayName;
        new AlertDialog.Builder(this)
                .setTitle(R.string.draft_recover_title)
                .setMessage(getString(R.string.draft_unavailable_message, label))
                .setPositiveButton(R.string.draft_save_copy,
                        (d, w) -> startSaveCopy(draft.text, label))
                .setNeutralButton(R.string.draft_view, (d, w) -> openRecoveredReadOnly(draft))
                .setNegativeButton(R.string.draft_discard, (d, w) -> {
                    deleteDraftAsync(uri);
                    finish();
                })
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void restoreDraftIntoEditor(String draftText, String baseFileText) {
        loading = true;
        paged = usesPagedEditor(draftText.length(), longestLineLength(draftText));
        if (paged) {
            pageBuffer.open(draftText);
            lastSavedText = "";
            editor.setText(pageBuffer.currentSlice());
        } else {
            lastSavedText = baseFileText == null ? "" : baseFileText;
            editor.setText(draftText);
        }
        editor.setSelection(editor.getText().length());
        loading = false;
        editor.setEnabled(true);
        updatePageBar();
        dirty = true;
        editRevision++;
        showMessage(R.string.draft_restored);
        debouncer.schedule();
    }

    private void openRecoveredReadOnly(FileStore.Draft draft) {
        sourceUnavailable = true;
        readOnly = true;
        loading = true;
        paged = usesPagedEditor(draft.text.length(), longestLineLength(draft.text));
        if (paged) {
            pageBuffer.open(draft.text);
            editor.setText(pageBuffer.currentSlice());
        } else {
            editor.setText(draft.text);
        }
        editor.setSelection(0);
        loading = false;
        editor.setEnabled(true);
        updatePageBar();
        makeReadOnly();
        showMessage(R.string.draft_source_unavailable);
    }

    private void startSaveCopy(String text, String suggestedName) {
        pendingCopyText = text;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(SHARE_MIME_TYPE);
        intent.putExtra(Intent.EXTRA_TITLE,
                suggestedName == null || suggestedName.trim().isEmpty() ? "note.txt" : suggestedName);
        try {
            startActivityForResult(intent, REQ_SAVE_COPY);
        } catch (ActivityNotFoundException | SecurityException e) {
            pendingCopyText = null;
            toast(R.string.create_failed);
            if (activeUnavailableDraft != null && !sourceUnavailable) {
                openRecoveredReadOnly(activeUnavailableDraft);
            }
        }
    }

    static boolean exceedsEditableLimit(long size, boolean truncated) {
        return truncated || size > FileStore.MAX_EDITABLE_BYTES;
    }

    static boolean usesPagedEditor(int textLength, int longestLineLength) {
        return textLength > LARGE_PAGE_THRESHOLD_CHARS
                || longestLineLength > LONG_LINE_THRESHOLD_CHARS;
    }

    static int longestLineLength(String text) {
        if (text == null) {
            return 0;
        }
        int longest = 0;
        int lineStart = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                longest = Math.max(longest, i - lineStart);
                lineStart = i + 1;
            }
        }
        return Math.max(longest, text.length() - lineStart);
    }

    static int pageEndFor(String text, int start) {
        if (text == null || start >= text.length()) {
            return text == null ? 0 : text.length();
        }
        int end = Math.min(text.length(), start + LARGE_PAGE_CHARS);
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
            end++;
        }
        return end;
    }

    static int pageCount(String text) {
        if (text == null || text.isEmpty()) {
            return 1;
        }
        int count = 0;
        int start = 0;
        do {
            int end = pageEndFor(text, start);
            count++;
            if (end <= start) {
                break;
            }
            start = end;
        } while (start < text.length());
        return Math.max(1, count);
    }

    private void movePage(int direction) {
        if (!paged || loading) {
            return;
        }
        boolean moved = pageBuffer.move(editor.getText().toString(), direction);
        if (!moved) {
            updatePageBar();
            return;
        }
        loading = true;
        editor.setText(pageBuffer.currentSlice());
        editor.setSelection(0);
        loading = false;
        updatePageBar();
        if (dirty && !readOnly && draftDebouncer != null) {
            draftDebouncer.schedule();
        }
    }

    private void flushPage() {
        if (!paged || loading) {
            return;
        }
        pageBuffer.flush(editor.getText().toString());
    }

    private void updatePageBar() {
        if (pageBar == null) {
            return;
        }
        if (!paged) {
            pageBar.setVisibility(View.GONE);
            return;
        }
        int total = pageCount(pageBuffer.fullText);
        int current = Math.min(total, pageBuffer.history.size() + 1);
        pageLabel.setText(getString(R.string.page_status, current, total));
        btnPagePrev.setEnabled(pageBuffer.pageStart > 0);
        btnPageNext.setEnabled(pageBuffer.pageEnd < pageBuffer.fullText.length());
        pageBar.setVisibility(View.VISIBLE);
    }

    private void makeReadOnly() {
        editor.setKeyListener(null);
        editor.setFocusable(false);
        editor.setCursorVisible(false);
        String label = sourceUnavailable && activeUnavailableDraft != null
                && !activeUnavailableDraft.displayName.isEmpty()
                ? activeUnavailableDraft.displayName
                : (sourceUnavailable && !currentDisplayName.isEmpty()
                ? currentDisplayName
                : displayName(uri));
        title.setText(label + " \u00B7 " + getString(R.string.read_only));
    }

    private void saveLatest() {
        if (readOnly || uri == null || writeExecutor == null || writeExecutor.isShutdown()) {
            return;
        }
        final String text;
        if (paged) {
            flushPage();
            if (!dirty) {
                deleteDraftIfMatchesAsync(uri, pageBuffer.fullText);
                showSaved();
                return;
            }
            text = pageBuffer.fullText;
        } else {
            text = editor.getText().toString();
            if (text.equals(lastSavedText)) {
                if (dirty) {
                    dirty = false;
                    deleteDraftAsync(uri);
                }
                showSaved();
                return;
            }
        }
        final int revision = editRevision;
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
                        syncSaveFailureNotified = false;
                        baseTextSha256 = FileStore.sha256Hex(text);
                        deleteDraftIfMatchesAsync(uri, text);
                        if (paged) {
                            if (revision == editRevision) {
                                dirty = false;
                                showSaved();
                            } else {
                                debouncer.schedule();
                            }
                        } else {
                            lastSavedText = text;
                            if (text.equals(editor.getText().toString())) {
                                dirty = false;
                                showSaved();
                            } else {
                                debouncer.schedule();
                            }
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
        if (draftDebouncer != null) {
            draftDebouncer.cancel();
        }
        if (readOnly || sourceUnavailable || uri == null) {
            return;
        }
        if (paged) {
            flushPage();
        }
        if (!dirty) {
            return;
        }
        final String text = paged ? pageBuffer.fullText : editor.getText().toString();
        if (!paged && text.equals(lastSavedText)) {
            dirty = false;
            if (draftCoordinator != null) {
                draftCoordinator.deleteSync(uri.toString());
            }
            return;
        }
        persistDraftAsync();
        ++writeGeneration;
        synchronized (writeLock) {
            try {
                store.write(uri, text);
                if (!paged) {
                    lastSavedText = text;
                }
                baseTextSha256 = FileStore.sha256Hex(text);
                dirty = false;
                savedInBackground = true;
                saveFailedInBackground = false;
                syncSaveFailureNotified = false;
                if (draftCoordinator != null) {
                    draftCoordinator.onSyncSaveSuccess(uri.toString(), text);
                }
            } catch (Exception e) {
                dirty = true;
                savedInBackground = false;
                saveFailedInBackground = true;
                if (draftCoordinator != null) {
                    draftCoordinator.onSyncSaveFailure(buildDraft(uri, text));
                }
                if (!syncSaveFailureNotified) {
                    syncSaveFailureNotified = true;
                    toast(R.string.save_failed);
                }
            }
        }
    }

    private FileStore.Draft buildDraft(Uri target, String text) {
        return new FileStore.Draft(
                target.toString(),
                currentDisplayName,
                baseTextSha256,
                baseModified,
                baseSize,
                System.currentTimeMillis(),
                text);
    }

    private void persistDraftAsync() {
        if (loading || readOnly || sourceUnavailable || uri == null || draftCoordinator == null) {
            return;
        }
        if (draftDebouncer != null) {
            draftDebouncer.cancel();
        }
        if (paged) {
            flushPage();
        }
        final String text = paged ? pageBuffer.fullText : editor.getText().toString();
        if (!dirty) {
            return;
        }
        if (!paged && text.equals(lastSavedText)) {
            deleteDraftAsync(uri);
            return;
        }
        draftCoordinator.saveAsync(buildDraft(uri, text));
    }

    private void deleteDraftAsync(final Uri target) {
        if (target == null || draftCoordinator == null) {
            return;
        }
        draftCoordinator.deleteAsync(target.toString());
    }

    private void deleteDraftIfMatchesAsync(final Uri target, final String savedText) {
        if (target == null || draftCoordinator == null) {
            return;
        }
        draftCoordinator.deleteIfMatchesAsync(target.toString(), savedText);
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
        if (paged) {
            flushPage();
        }
        String text = paged ? pageBuffer.fullText : editor.getText().toString();
        // Binder transactions are ~1 MB; large files are shared by URI only.
        if (canShareTextInline(text.length())) {
            intent.putExtra(Intent.EXTRA_TEXT, text);
        }
        if (uri != null && !sourceUnavailable) {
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
        boolean monospace = prefs.monospace();
        editor.setTextSize(prefs.fontSize());
        editor.setTypeface(monospace ? Typeface.MONOSPACE : Typeface.DEFAULT);
        btnMonospace.setSelected(monospace);
        btnMonospace.setAlpha(monospace ? 1f : 0.5f);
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
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAVE_COPY) {
            final String copyText = pendingCopyText;
            pendingCopyText = null;
            if (resultCode != RESULT_OK || data == null || data.getData() == null || copyText == null) {
                if (activeUnavailableDraft != null && !sourceUnavailable) {
                    openRecoveredReadOnly(activeUnavailableDraft);
                }
                return;
            }
            final Uri targetUri = data.getData();
            final Uri oldUri = uri;
            writeExecutor.execute(() -> {
                boolean ok = false;
                try {
                    store.write(targetUri, copyText);
                    ok = true;
                } catch (Exception ignored) {
                    // Reported below; retain original draft.
                }
                final boolean success = ok;
                if (success && oldUri != null) {
                    if (draftCoordinator != null) {
                        draftCoordinator.deleteSync(oldUri.toString());
                    } else if (draftStore != null) {
                        draftStore.deleteDraft(oldUri.toString());
                    }
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (!success) {
                        toast(R.string.save_failed);
                        if (activeUnavailableDraft != null && !sourceUnavailable) {
                            openRecoveredReadOnly(activeUnavailableDraft);
                        }
                        return;
                    }
                    dirty = false;
                    Intent openNew = new Intent(this, EditorActivity.class);
                    openNew.setData(targetUri);
                    startActivity(openNew);
                    finish();
                });
            });
        }
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return pendingCopyText;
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
        if (draftDebouncer != null) {
            draftDebouncer.cancel();
        }
        saveSyncOnPause();
        if (handler != null) {
            handler.removeCallbacks(hideStatusRunnable);
        }
        if (writeExecutor != null) {
            writeExecutor.shutdown();
        }
        if (draftExecutor != null) {
            draftExecutor.shutdown();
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

    static final class PageBuffer {
        String fullText = "";
        int pageStart;
        int pageEnd;
        final ArrayDeque<Integer> history = new ArrayDeque<>();

        void open(String text) {
            fullText = text == null ? "" : text;
            pageStart = 0;
            pageEnd = pageEndFor(fullText, 0);
            history.clear();
        }

        String currentSlice() {
            int start = Math.min(pageStart, fullText.length());
            int end = Math.min(pageEnd, fullText.length());
            return fullText.substring(start, end);
        }

        void flush(String current) {
            int start = Math.min(pageStart, fullText.length());
            int end = Math.min(pageEnd, fullText.length());
            String page = current == null ? "" : current;
            if (page.equals(fullText.substring(start, end))) {
                return;
            }
            fullText = fullText.substring(0, start) + page + fullText.substring(end);
            pageStart = start;
            pageEnd = start + page.length();
        }

        boolean move(String current, int direction) {
            flush(current);
            if (direction > 0 && pageEnd == pageStart && pageStart < fullText.length()) {
                pageEnd = pageEndFor(fullText, pageStart);
                return true;
            }
            int nextStart;
            if (direction < 0) {
                nextStart = history.isEmpty() ? 0 : history.pop();
            } else {
                nextStart = pageEnd;
                if (nextStart < fullText.length()) {
                    history.push(pageStart);
                }
            }
            if (nextStart == pageStart || nextStart < 0 || nextStart >= fullText.length()) {
                return false;
            }
            pageStart = nextStart;
            pageEnd = pageEndFor(fullText, pageStart);
            return true;
        }
    }

    static final class DraftCoordinator {
        private final FileStore.DraftStore store;
        private final Executor executor;
        private final Object guard = new Object();
        private int generation;

        DraftCoordinator(FileStore.DraftStore store, Executor executor) {
            this.store = store;
            this.executor = executor;
        }

        int nextGeneration() {
            synchronized (guard) {
                return ++generation;
            }
        }

        void saveAsync(final FileStore.Draft draft) {
            if (draft == null || draft.uri == null || draft.uri.isEmpty()) {
                return;
            }
            final int gen = nextGeneration();
            try {
                executor.execute(() -> writeIfCurrent(gen, draft));
            } catch (RuntimeException ignored) {
                // Executor already shut down.
            }
        }

        void writeIfCurrent(int gen, FileStore.Draft draft) {
            if (draft == null || draft.uri == null || draft.uri.isEmpty()) {
                return;
            }
            synchronized (guard) {
                if (gen != generation) {
                    return;
                }
                try {
                    store.saveDraft(draft);
                } catch (Exception ignored) {
                    // Preserve any existing valid draft if atomic replacement fails.
                }
            }
        }

        void deleteAsync(final String uri) {
            if (uri == null || uri.isEmpty()) {
                return;
            }
            final int gen = nextGeneration();
            try {
                executor.execute(() -> deleteIfCurrent(gen, uri));
            } catch (RuntimeException ignored) {
                // Executor already shut down.
            }
        }

        void deleteIfCurrent(int gen, String uri) {
            if (uri == null || uri.isEmpty()) {
                return;
            }
            synchronized (guard) {
                if (gen != generation) {
                    return;
                }
                store.deleteDraft(uri);
            }
        }

        void deleteIfMatchesAsync(final String uri, final String savedText) {
            if (uri == null || uri.isEmpty()) {
                return;
            }
            final int expectedGen;
            synchronized (guard) {
                expectedGen = generation;
            }
            try {
                executor.execute(() -> {
                    synchronized (guard) {
                        if (expectedGen != generation) {
                            return;
                        }
                        store.deleteDraftIfTextMatches(uri, savedText);
                    }
                });
            } catch (RuntimeException ignored) {
                // Executor already shut down.
            }
        }

        void deleteSync(String uri) {
            if (uri == null || uri.isEmpty()) {
                return;
            }
            synchronized (guard) {
                ++generation;
                store.deleteDraft(uri);
            }
        }

        void onSyncSaveSuccess(String uri, String savedText) {
            if (uri == null || uri.isEmpty()) {
                return;
            }
            synchronized (guard) {
                ++generation;
                store.deleteDraftIfTextMatches(uri, savedText);
            }
        }

        void onSyncSaveFailure(FileStore.Draft draft) {
            if (draft == null || draft.uri == null || draft.uri.isEmpty()) {
                return;
            }
            synchronized (guard) {
                ++generation;
                try {
                    store.saveDraft(draft);
                } catch (Exception ignored) {
                    // Preserve any existing valid draft if atomic replacement fails.
                }
            }
        }
    }
}
