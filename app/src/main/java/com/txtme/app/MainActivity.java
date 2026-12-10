package com.txtme.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_TREE = 1;
    private static final int REQ_CREATE = 2;
    private static final long SEARCH_DEBOUNCE_MS = 250L;
    private static final String STATE_INTENT_HANDLED = "intent_handled";
    private static final String STATE_DRAFT_PROMPT_SHOWN = "draft_prompt_shown";

    private FileStore store;
    private FileStore.DraftStore draftStore;
    private Prefs prefs;
    private Uri treeUri;
    private String currentQuery;
    private boolean darkTheme;

    private final List<FileStore.Doc> items = new ArrayList<>();
    private Adapter adapter;
    private ListView list;
    private View empty;
    private TextView emptyText;
    private Button btnPickFolder;
    private View searchBar;
    private EditText searchInput;
    private Handler searchHandler;
    private Runnable searchRunnable;
    private ExecutorService loadExecutor;
    private volatile int loadGeneration;
    private Object backCallback;
    private String pendingSharedText;
    private boolean intentHandled;
    private boolean draftPromptShown;
    private boolean resumed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new Prefs(this);
        applyTheme();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new FileStore(this);
        draftStore = store.draftStore();
        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        emptyText = findViewById(R.id.emptyText);
        btnPickFolder = findViewById(R.id.btnPickFolder);
        searchBar = findViewById(R.id.searchBar);
        searchInput = findViewById(R.id.searchInput);
        searchHandler = new Handler(Looper.getMainLooper());
        searchRunnable = this::refresh;
        loadExecutor = Executors.newSingleThreadExecutor();

        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> openUri(items.get(position).uri));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            showItemMenu(items.get(position));
            return true;
        });

        btnPickFolder.setOnClickListener(v -> pickFolder());
        findViewById(R.id.btnAdd).setOnClickListener(v -> createFile());
        findViewById(R.id.btnSearch).setOnClickListener(v -> toggleSearch());
        findViewById(R.id.btnClearSearch).setOnClickListener(v -> closeSearch());
        findViewById(R.id.btnMore).setOnClickListener(v -> showSettings());
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String query = s.toString().trim();
                currentQuery = query.isEmpty() ? null : query;
                loadGeneration++;
                scheduleSearch();
            }
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            OnBackInvokedCallback callback = () -> {
                if (searchBar.getVisibility() == View.VISIBLE) {
                    closeSearch();
                } else {
                    finish();
                }
            };
            backCallback = callback;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        }

        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof String) {
            pendingSharedText = (String) retained;
        }
        if (savedInstanceState != null) {
            intentHandled = savedInstanceState.getBoolean(STATE_INTENT_HANDLED, false);
            draftPromptShown = savedInstanceState.getBoolean(STATE_DRAFT_PROMPT_SHOWN, false);
        }

        boolean handledNow = false;
        if (!intentHandled) {
            handledNow = handleIntent(getIntent());
            intentHandled = handledNow;
        }
        if (handledNow || pendingSharedText != null) {
            draftPromptShown = true;
        }
        refresh();
        if (!handledNow && pendingSharedText != null && treeUri != null) {
            saveSharedText(pendingSharedText);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (handleIntent(intent)) {
            intentHandled = true;
            draftPromptShown = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isDarkThemeSelected() != darkTheme) {
            recreate();
            return;
        }
        resumed = true;
        refresh();
        checkPendingDraftsAsync();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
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

    private void refresh() {
        final int generation = ++loadGeneration;
        String saved = prefs.treeUri();
        treeUri = saved == null ? null : Uri.parse(saved);
        if (treeUri == null) {
            items.clear();
            adapter.notifyDataSetChanged();
            showEmpty(getString(R.string.no_folder), true);
            return;
        }
        final Uri tree = treeUri;
        final String query = currentQuery;
        if (loadExecutor == null || loadExecutor.isShutdown()) {
            return;
        }
        try {
            loadExecutor.execute(() -> {
                if (generation != loadGeneration) {
                    return;
                }
                boolean accessible = store.isTreeAccessible(tree);
                List<FileStore.Doc> result = new ArrayList<>();
                if (accessible) {
                    try {
                        result = query == null
                                ? store.list(tree)
                                : store.search(tree, query, () -> generation != loadGeneration);
                    } catch (Exception e) {
                        accessible = false;
                    }
                }
                final boolean ok = accessible;
                final List<FileStore.Doc> found = result;
                runOnUiThread(() -> {
                    if (generation != loadGeneration || !tree.equals(treeUri)
                            || !Objects.equals(query, currentQuery)) {
                        return;
                    }
                    if (!ok) {
                        prefs.setTreeUri(null);
                        treeUri = null;
                        items.clear();
                        adapter.notifyDataSetChanged();
                        showEmpty(getString(R.string.folder_unavailable), true);
                        return;
                    }
                    items.clear();
                    items.addAll(found);
                    adapter.notifyDataSetChanged();
                    if (found.isEmpty()) {
                        showEmpty(query == null
                                ? getString(R.string.no_files)
                                : getString(R.string.no_results), false);
                    } else {
                        showEmpty(null, false);
                    }
                });
            });
        } catch (RuntimeException ignored) {
            // Executor already shut down; nothing to load.
        }
    }

    private void checkPendingDraftsAsync() {
        if (draftPromptShown || draftStore == null
                || loadExecutor == null || loadExecutor.isShutdown()) {
            return;
        }
        try {
            loadExecutor.execute(() -> {
                List<FileStore.Draft> drafts = draftStore.listDrafts();
                FileStore.Draft candidate = null;
                for (FileStore.Draft draft : drafts) {
                    Uri docUri = Uri.parse(draft.uri);
                    try {
                        FileStore.Content current = store.readLimited(
                                docUri, FileStore.MAX_EDITABLE_BYTES);
                        if (current != null && !current.truncated
                                && current.text.equals(draft.text)) {
                            draftStore.deleteDraftIfTextMatches(draft.uri, current.text);
                            continue;
                        }
                    } catch (Exception ignored) {
                        // Source may be unavailable; still offer recovery via EditorActivity.
                    }
                    candidate = draft;
                    break;
                }
                if (candidate == null) {
                    return;
                }
                final FileStore.Draft pending = candidate;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !resumed || draftPromptShown) {
                        return;
                    }
                    draftPromptShown = true;
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.draft_recover_title)
                            .setMessage(getString(R.string.draft_main_message, draftLabel(pending)))
                            .setPositiveButton(R.string.open,
                                    (d, w) -> openUri(Uri.parse(pending.uri)))
                            .setNegativeButton(R.string.later, null)
                            .show();
                });
            });
        } catch (RuntimeException ignored) {
            // Executor already shut down.
        }
    }

    private String draftLabel(FileStore.Draft draft) {
        if (draft.displayName != null && !draft.displayName.trim().isEmpty()) {
            return draft.displayName;
        }
        String segment = Uri.parse(draft.uri).getLastPathSegment();
        return segment == null || segment.trim().isEmpty()
                ? getString(R.string.untitled)
                : segment;
    }

    private void showEmpty(String text, boolean showPick) {
        if (text == null) {
            empty.setVisibility(View.GONE);
            return;
        }
        emptyText.setText(text);
        btnPickFolder.setVisibility(showPick ? View.VISIBLE : View.GONE);
        empty.setVisibility(View.VISIBLE);
    }

    private void pickFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_TREE);
        } catch (ActivityNotFoundException e) {
            toast(R.string.no_folder);
        }
    }

    private void createFile() {
        if (treeUri == null) {
            pickCreateDocument(null);
            return;
        }
        final EditText input = new EditText(this);
        input.setHint(R.string.file_name_hint);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle(R.string.new_file)
                .setView(input)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.create, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast(R.string.name_required);
                        return;
                    }
                    try {
                        Uri created = store.create(treeUri, name);
                        resetSearch();
                        refresh();
                        openUri(created);
                    } catch (Exception e) {
                        toast(R.string.create_failed);
                    }
                })
                .show();
    }

    private void pickCreateDocument(String text) {
        pendingSharedText = text;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "note.txt");
        try {
            startActivityForResult(intent, REQ_CREATE);
        } catch (ActivityNotFoundException | SecurityException e) {
            pendingSharedText = null;
            toast(R.string.create_failed);
        }
    }

    private void showItemMenu(FileStore.Doc doc) {
        CharSequence[] actions = {getString(R.string.rename), getString(R.string.delete)};
        new AlertDialog.Builder(this)
                .setTitle(doc.name)
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) {
                        renameFile(doc);
                    } else {
                        confirmDelete(doc);
                    }
                })
                .show();
    }

    private void renameFile(FileStore.Doc doc) {
        final EditText input = new EditText(this);
        input.setHint(R.string.file_name_hint);
        input.setSingleLine(true);
        input.setText(doc.name);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.rename)
                .setView(input)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.rename, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast(R.string.name_required);
                        return;
                    }
                    try {
                        store.rename(doc.uri, name);
                        refresh();
                    } catch (Exception e) {
                        toast(R.string.rename_failed);
                    }
                })
                .show();
    }

    private void confirmDelete(FileStore.Doc doc) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_confirm, doc.name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    try {
                        store.delete(doc.uri);
                        refresh();
                    } catch (Exception e) {
                        toast(R.string.delete_failed);
                    }
                })
                .show();
    }

    private void toggleSearch() {
        if (searchBar.getVisibility() == View.VISIBLE) {
            closeSearch();
        } else {
            searchBar.setVisibility(View.VISIBLE);
            searchInput.requestFocus();
            searchInput.post(this::showKeyboard);
        }
    }

    private void closeSearch() {
        searchInput.setText("");
        if (searchHandler != null) {
            searchHandler.removeCallbacks(searchRunnable);
        }
        currentQuery = null;
        searchBar.setVisibility(View.GONE);
        hideKeyboard();
        refresh();
    }

    private void resetSearch() {
        if (searchInput != null) {
            searchInput.setText("");
        }
        if (searchHandler != null) {
            searchHandler.removeCallbacks(searchRunnable);
        }
        currentQuery = null;
        if (searchBar != null) {
            searchBar.setVisibility(View.GONE);
        }
        hideKeyboard();
    }

    private void scheduleSearch() {
        if (searchHandler == null) {
            return;
        }
        searchHandler.removeCallbacks(searchRunnable);
        searchHandler.postDelayed(searchRunnable, SEARCH_DEBOUNCE_MS);
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && searchInput != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView themeLabel = new TextView(this);
        themeLabel.setText(R.string.theme);
        box.addView(themeLabel);

        int minTouch = Math.round(48f * getResources().getDisplayMetrics().density);

        final RadioGroup group = new RadioGroup(this);
        String[] labels = {getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark)};
        int[] values = {Prefs.THEME_SYSTEM, Prefs.THEME_LIGHT, Prefs.THEME_DARK};
        for (int i = 0; i < labels.length; i++) {
            RadioButton radio = new RadioButton(this);
            radio.setId(View.generateViewId());
            radio.setText(labels[i]);
            radio.setTag(values[i]);
            radio.setMinHeight(minTouch);
            radio.setMinimumHeight(minTouch);
            if (prefs.theme() == values[i]) {
                radio.setChecked(true);
            }
            group.addView(radio);
        }
        box.addView(group);

        final CheckBox mono = new CheckBox(this);
        mono.setText(R.string.monospace);
        mono.setChecked(prefs.monospace());
        mono.setMinHeight(minTouch);
        mono.setMinimumHeight(minTouch);
        box.addView(mono);

        TextView sizeLabel = new TextView(this);
        sizeLabel.setText(R.string.font_size);
        sizeLabel.setPadding(0, pad / 2, 0, 0);
        box.addView(sizeLabel);

        final int[] size = {prefs.fontSize()};
        final TextView sizeValue = new TextView(this);
        sizeValue.setText(getString(R.string.font_size_value, size[0]));
        sizeValue.setGravity(Gravity.CENTER);
        sizeValue.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        Button minus = new Button(this);
        minus.setText("\u2212");
        minus.setContentDescription(getString(R.string.font_size_decrease));
        minus.setMinimumWidth(minTouch);
        minus.setMinimumHeight(minTouch);
        minus.setMinWidth(minTouch);
        minus.setMinHeight(minTouch);
        Button plus = new Button(this);
        plus.setText("+");
        plus.setContentDescription(getString(R.string.font_size_increase));
        plus.setMinimumWidth(minTouch);
        plus.setMinimumHeight(minTouch);
        plus.setMinWidth(minTouch);
        plus.setMinHeight(minTouch);
        minus.setOnClickListener(v -> {
            if (size[0] > Prefs.MIN_FONT_SIZE) {
                size[0]--;
                sizeValue.setText(getString(R.string.font_size_value, size[0]));
            }
        });
        plus.setOnClickListener(v -> {
            if (size[0] < Prefs.MAX_FONT_SIZE) {
                size[0]++;
                sizeValue.setText(getString(R.string.font_size_value, size[0]));
            }
        });

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(minus);
        row.addView(sizeValue, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(plus);
        box.addView(row);

        new AlertDialog.Builder(this)
                .setTitle(R.string.settings)
                .setView(box)
                .setNeutralButton(R.string.folder, (dialog, which) -> pickFolder())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.done, (dialog, which) -> {
                    int theme = Prefs.THEME_SYSTEM;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        RadioButton radio = (RadioButton) group.getChildAt(i);
                        if (radio.isChecked()) {
                            theme = (Integer) radio.getTag();
                            break;
                        }
                    }
                    prefs.setTheme(theme);
                    prefs.setMonospace(mono.isChecked());
                    prefs.setFontSize(size[0]);
                    recreate();
                })
                .show();
    }

    private boolean handleIntent(Intent intent) {
        if (intent == null) {
            return false;
        }
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action) || Intent.ACTION_EDIT.equals(action)) {
            Uri data = intent.getData();
            if (data == null) {
                clearIntent(intent);
                toast(R.string.open_failed);
                return true;
            }
            boolean text = isTextMime(intent.getType());
            clearIntent(intent);
            if (!text) {
                toast(R.string.open_failed);
                return true;
            }
            openUri(data);
            return true;
        }
        if (Intent.ACTION_SEND.equals(action)) {
            Uri stream = sharedStream(intent);
            String text = firstNonEmpty(extraText(intent), clipTexts(intent.getClipData()));
            clearIntent(intent);
            if (text != null && !text.isEmpty()) {
                saveSharedText(text);
            } else if (stream != null) {
                openUri(stream);
            } else {
                toast(R.string.nothing_to_save);
            }
            return true;
        }
        return false;
    }

    private static CharSequence extraText(Intent intent) {
        Object extra = intent.getExtras() == null ? null : intent.getExtras().get(Intent.EXTRA_TEXT);
        return extra instanceof CharSequence ? (CharSequence) extra : null;
    }

    static boolean isTextMime(String mime) {
        return mime == null || mime.toLowerCase(Locale.ROOT).startsWith("text/");
    }

    static String firstNonEmpty(CharSequence extra, CharSequence... clips) {
        if (extra != null && extra.length() > 0) {
            return extra.toString();
        }
        if (clips != null) {
            for (CharSequence clip : clips) {
                if (clip != null && clip.length() > 0) {
                    return clip.toString();
                }
            }
        }
        return null;
    }

    private static CharSequence[] clipTexts(ClipData clip) {
        if (clip == null) {
            return new CharSequence[0];
        }
        CharSequence[] texts = new CharSequence[clip.getItemCount()];
        for (int i = 0; i < clip.getItemCount(); i++) {
            ClipData.Item item = clip.getItemAt(i);
            CharSequence text = item.getText();
            texts[i] = text != null ? text : item.getHtmlText();
        }
        return texts;
    }

    private static Uri sharedStream(Intent intent) {
        Object extra = intent.getExtras() == null ? null : intent.getExtras().get(Intent.EXTRA_STREAM);
        if (extra instanceof Uri) {
            return (Uri) extra;
        }
        ClipData clip = intent.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) {
                    return uri;
                }
            }
        }
        return null;
    }

    private static void clearIntent(Intent intent) {
        intent.setAction(null);
        intent.setData(null);
        intent.setType(null);
        intent.setClipData(null);
        intent.removeExtra(Intent.EXTRA_TEXT);
        intent.removeExtra(Intent.EXTRA_STREAM);
    }

    private void saveSharedText(final String text) {
        pendingSharedText = text;
        if (treeUri == null) {
            pickCreateDocument(text);
            return;
        }
        final Uri tree = treeUri;
        final EditText input = new EditText(this);
        input.setHint(R.string.file_name_hint);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle(R.string.new_file)
                .setView(input)
                .setOnCancelListener(dialog -> {
                    if (!isChangingConfigurations()) {
                        pendingSharedText = null;
                    }
                })
                .setNegativeButton(R.string.cancel, (dialog, which) -> pendingSharedText = null)
                .setPositiveButton(R.string.create, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast(R.string.name_required);
                        return;
                    }
                    createAndWriteSharedText(tree, name, text);
                })
                .show();
    }

    private void createAndWriteSharedText(final Uri tree, final String name, final String text) {
        new Thread(() -> {
            Uri created = null;
            boolean ok = false;
            try {
                created = store.create(tree, name);
                store.write(created, text);
                ok = true;
            } catch (Exception e) {
                if (created != null) {
                    try {
                        store.delete(created);
                    } catch (Exception ignored) {
                        // Leave the empty document; the failure is reported below.
                    }
                }
            }
            final boolean success = ok;
            final Uri uri = created;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!success || uri == null) {
                    toast(R.string.create_failed);
                    return;
                }
                pendingSharedText = null;
                resetSearch();
                refresh();
                openUri(uri);
            });
        }).start();
    }

    private void writeSharedTextAsync(final Uri uri, final String text) {
        new Thread(() -> {
            boolean ok = false;
            try {
                store.write(uri, text);
                ok = true;
            } catch (Exception ignored) {
                // Reported on the UI thread; do not open an empty document.
            }
            final boolean success = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (success) {
                    pendingSharedText = null;
                    openUri(uri);
                } else {
                    toast(R.string.save_failed);
                }
            });
        }).start();
    }

    private void openUri(Uri uri) {
        Intent intent = new Intent(this, EditorActivity.class);
        intent.setData(uri);
        intent.putExtra(EditorActivity.EXTRA_READ_ONLY, !store.canWrite(uri));
        startActivity(intent);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CREATE) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                pendingSharedText = null;
                return;
            }
            Uri uri = data.getData();
            String text = pendingSharedText;
            if (text != null) {
                writeSharedTextAsync(uri, text);
            } else {
                openUri(uri);
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        if (requestCode == REQ_TREE) {
            Uri uri = data.getData();
            store.takePersistable(uri, data.getFlags());
            prefs.setTreeUri(uri.toString());
            resetSearch();
            refresh();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_INTENT_HANDLED, intentHandled);
        outState.putBoolean(STATE_DRAFT_PROMPT_SHOWN, draftPromptShown);
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return pendingSharedText;
    }

    private void toast(int resId) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show();
    }

    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) {
            closeSearch();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
        loadGeneration++;
        if (searchHandler != null) {
            searchHandler.removeCallbacksAndMessages(null);
        }
        if (loadExecutor != null) {
            loadExecutor.shutdown();
        }
        super.onDestroy();
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public FileStore.Doc getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null
                    ? convertView
                    : getLayoutInflater().inflate(R.layout.item_file, parent, false);
            FileStore.Doc doc = items.get(position);
            TextView name = view.findViewById(R.id.name);
            TextView meta = view.findViewById(R.id.meta);
            TextView snippet = view.findViewById(R.id.snippet);
            name.setText(doc.name);
            String date = DateFormat.getMediumDateFormat(MainActivity.this)
                    .format(new Date(doc.lastModified));
            meta.setText(FileStore.formatSize(doc.size) + " \u00B7 " + date);
            if (doc.snippet != null && !doc.snippet.isEmpty()) {
                snippet.setText(doc.snippet);
                snippet.setVisibility(View.VISIBLE);
            } else {
                snippet.setText(null);
                snippet.setVisibility(View.GONE);
            }
            return view;
        }
    }
}
