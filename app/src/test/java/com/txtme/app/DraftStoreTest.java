package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

public class DraftStoreTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void saveAndLoadDraftPreservesUtf8AndMetadata() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://com.android.externalstorage.documents/tree/primary%3ANotes/document/note1.txt";
        String baseText = "Initial line\n";
        String draftText = "مرحبا بالعالم 🚀\nSecond line\n";

        FileStore.Draft saved = new FileStore.Draft(
                uri,
                "ملاحظة.txt",
                FileStore.sha256Hex(baseText),
                1700000001000L,
                13L,
                1700000005000L,
                draftText);
        store.saveDraft(saved);

        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertEquals(uri, loaded.uri);
        assertEquals("ملاحظة.txt", loaded.displayName);
        assertEquals(FileStore.sha256Hex(baseText), loaded.baseSha256);
        assertEquals(1700000001000L, loaded.baseModified);
        assertEquals(13L, loaded.baseSize);
        assertEquals(1700000005000L, loaded.savedAt);
        assertEquals(draftText, loaded.text);
    }

    @Test
    public void recoveryAcrossRecreatedDraftStoreAndListOrdering() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore firstSession = new FileStore.DraftStore(dir);
        String uriA = "content://example/doc/a.txt";
        String uriB = "content://example/doc/b.txt";

        firstSession.saveDraft(new FileStore.Draft(
                uriA, "a.txt", FileStore.sha256Hex("a"), 10L, 1L, 1000L, "draft a"));
        firstSession.saveDraft(new FileStore.Draft(
                uriB, "b.txt", FileStore.sha256Hex("b"), 20L, 1L, 2000L, "draft b"));

        FileStore.DraftStore restartedSession = new FileStore.DraftStore(dir);
        List<FileStore.Draft> drafts = restartedSession.listDrafts();
        assertEquals(2, drafts.size());
        assertEquals(uriB, drafts.get(0).uri);
        assertEquals(uriA, drafts.get(1).uri);
        assertEquals("draft a", restartedSession.loadDraft(uriA).text);
        assertEquals("draft b", restartedSession.loadDraft(uriB).text);
    }

    @Test
    public void paginatedLargeDocumentDraftRecoveryPreservesAllPages() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/large.txt";

        String page1 = "a".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String page2 = "b".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String page3 = "c".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String original = page1 + page2 + page3;

        EditorActivity.PageBuffer editorSession = new EditorActivity.PageBuffer();
        editorSession.open(original);
        assertTrue(editorSession.move(page1 + "[p1]", 1));
        editorSession.flush(page2 + "[p2]");

        store.saveDraft(new FileStore.Draft(
                uri,
                "large.txt",
                FileStore.sha256Hex(original),
                500L,
                original.length(),
                1000L,
                editorSession.fullText));

        FileStore.DraftStore afterProcessDeath = new FileStore.DraftStore(dir);
        FileStore.Draft recovered = afterProcessDeath.loadDraft(uri);
        assertNotNull(recovered);

        FileStore.RecoveryEvaluation eval = FileStore.DraftStore.evaluateRecovery(
                recovered, original, 500L, true);
        assertEquals(FileStore.RecoveryAction.RESTORE_CLEAN, eval.action);

        EditorActivity.PageBuffer restoredBuffer = new EditorActivity.PageBuffer();
        restoredBuffer.open(recovered.text);
        assertEquals(page1 + "[p1]" + page2 + "[p2]" + page3, restoredBuffer.fullText);
        assertTrue(EditorActivity.usesPagedEditor(
                restoredBuffer.fullText.length(),
                EditorActivity.longestLineLength(restoredBuffer.fullText)));
    }

    @Test
    public void recoveryWhenOriginalSourceUnavailable() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/missing.txt";
        FileStore.Draft draft = new FileStore.Draft(
                uri, "missing.txt", FileStore.sha256Hex("old"), 100L, 3L, 2000L, "recovered notes");
        store.saveDraft(draft);

        FileStore.Draft loaded = store.loadDraft(uri);
        FileStore.RecoveryEvaluation eval = FileStore.DraftStore.evaluateRecovery(
                loaded, null, -1L, false);
        assertEquals(FileStore.RecoveryAction.SOURCE_UNAVAILABLE, eval.action);
        assertNotNull(eval.draft);
        assertEquals("recovered notes", eval.draft.text);
    }

    @Test
    public void failedAtomicWritePreservesPreviousValidDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/atomic.txt";

        store.saveDraft(new FileStore.Draft(
                uri, "atomic.txt", FileStore.sha256Hex("base"), 10L, 4L, 1000L, "valid previous draft"));

        String key = store.keyForUri(uri);
        File tmpAsDirectory = new File(dir, key + ".tmp");
        assertTrue(tmpAsDirectory.mkdir());

        try {
            store.saveDraft(new FileStore.Draft(
                    uri, "atomic.txt", FileStore.sha256Hex("base"), 10L, 4L, 2000L, "interrupted new draft"));
            fail("Expected IOException when temp file path is blocked");
        } catch (IOException expected) {
            // Expected failure during atomic write.
        } finally {
            assertTrue(tmpAsDirectory.delete());
        }

        FileStore.Draft stillValid = store.loadDraft(uri);
        assertNotNull(stillValid);
        assertEquals("valid previous draft", stillValid.text);
        assertEquals(1000L, stillValid.savedAt);
    }

    @Test
    public void cleanupDeletesOnlyMatchingSavedTextAndRetainsNewerEdits() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/note.txt";

        store.saveDraft(new FileStore.Draft(
                uri, "note.txt", FileStore.sha256Hex("base"), 10L, 4L, 1000L, "v2 newer text"));

        // Stale SAF write of v1 must NOT delete newer draft v2.
        assertFalse(store.deleteDraftIfTextMatches(uri, "v1 stale text"));
        assertNotNull(store.loadDraft(uri));

        // Failed SAF save leaves draft untouched; matching SAF save deletes it.
        assertTrue(store.deleteDraftIfTextMatches(uri, "v2 newer text"));
        assertNull(store.loadDraft(uri));
    }

    @Test
    public void evaluateRecoveryDetectsSyncedCleanAndExternalConflict() {
        String base = "original";
        FileStore.Draft draft = new FileStore.Draft(
                "content://example/doc/c.txt",
                "c.txt",
                FileStore.sha256Hex(base),
                1000L,
                base.length(),
                2000L,
                "draft edit");

        FileStore.RecoveryEvaluation synced = FileStore.DraftStore.evaluateRecovery(
                draft, "draft edit", 2000L, true);
        assertEquals(FileStore.RecoveryAction.ALREADY_SYNCED, synced.action);

        FileStore.RecoveryEvaluation clean = FileStore.DraftStore.evaluateRecovery(
                draft, base, 1000L, true);
        assertEquals(FileStore.RecoveryAction.RESTORE_CLEAN, clean.action);

        FileStore.RecoveryEvaluation conflictNewer = FileStore.DraftStore.evaluateRecovery(
                draft, "edited elsewhere", 3000L, true);
        assertEquals(FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, conflictNewer.action);
        assertTrue(conflictNewer.externalNewer);

        FileStore.RecoveryEvaluation conflictOlder = FileStore.DraftStore.evaluateRecovery(
                draft, "edited elsewhere", 1500L, true);
        assertEquals(FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, conflictOlder.action);
        assertFalse(conflictOlder.externalNewer);
    }

    @Test
    public void draftsAreIsolatedPerUriAndIgnoreCorruptOrForgedFiles() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uriA = "content://example/doc/one.txt";
        String uriB = "content://example/doc/two.txt";

        store.saveDraft(new FileStore.Draft(
                uriA, "one.txt", FileStore.sha256Hex("1"), 1L, 1L, 10L, "only for one"));
        assertNull(store.loadDraft(uriB));

        // Corrupt file in drafts dir must not crash listDrafts or loadDraft.
        File targetB = store.draftFile(uriB);
        try (FileOutputStream out = new FileOutputStream(targetB)) {
            out.write("CORRUPT_HEADER\nuri=bad\n---\ntext".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(uriB));
        assertEquals(1, store.listDrafts().size());
    }

    @Test
    public void abandonedTempFilesAreCleanedByListDrafts() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/kept.txt";

        store.saveDraft(new FileStore.Draft(
                uri, "kept.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "valid draft"));
        File abandonedTmp = new File(dir, "abandoned_crash.tmp");
        try (FileOutputStream out = new FileOutputStream(abandonedTmp)) {
            out.write("partial crash bytes".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(abandonedTmp.isFile());

        List<FileStore.Draft> drafts = store.listDrafts();
        assertEquals(1, drafts.size());
        assertEquals("valid draft", drafts.get(0).text);
        assertFalse(abandonedTmp.exists());
    }

    @Test
    public void truncatedHeaderAndForgedInternalUriAreRejected() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uriA = "content://example/doc/a.txt";
        String uriB = "content://example/doc/b.txt";
        String uriC = "content://example/doc/c.txt";

        store.saveDraft(new FileStore.Draft(
                uriA, "a.txt", FileStore.sha256Hex("a"), 1L, 1L, 100L, "draft for A"));

        // Write valid header for A into B's filename (forged URI inside file).
        File draftA = store.draftFile(uriA);
        File draftB = store.draftFile(uriB);
        try (FileOutputStream out = new FileOutputStream(draftB)) {
            out.write(java.nio.file.Files.readAllBytes(draftA.toPath()));
        }
        assertNull(store.loadDraft(uriB));

        // Truncated header without "---" delimiter.
        File draftC = store.draftFile(uriC);
        try (FileOutputStream out = new FileOutputStream(draftC)) {
            out.write("TXTMEDRAFT1\nuri=63\n".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(uriC));
    }

    @Test
    public void truncatedOversizedPreviewNeverAutoDeletesOrClaimsCleanRestore() {
        FileStore.Draft draft = new FileStore.Draft(
                "content://example/doc/huge.txt",
                "huge.txt",
                FileStore.sha256Hex("preview"),
                1000L,
                7L,
                2000L,
                "preview");

        FileStore.RecoveryEvaluation eval = FileStore.DraftStore.evaluateRecovery(
                draft, "preview", 3000L, true, true);
        assertEquals(FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, eval.action);
        assertTrue(eval.externalNewer);
    }

    @Test
    public void rapidSuccessiveEditsKeepNewestAndSkipStaleGenerations() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        List<Runnable> queue = new ArrayList<>();
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, queue::add);
        String uri = "content://example/doc/rapid.txt";

        coordinator.saveAsync(new FileStore.Draft(
                uri, "rapid.txt", FileStore.sha256Hex("base"), 1L, 4L, 100L, "edit 1"));
        coordinator.saveAsync(new FileStore.Draft(
                uri, "rapid.txt", FileStore.sha256Hex("base"), 1L, 4L, 200L, "edit 2"));
        coordinator.saveAsync(new FileStore.Draft(
                uri, "rapid.txt", FileStore.sha256Hex("base"), 1L, 4L, 300L, "edit 3 newest"));

        // Execute in reverse order to prove stale tasks are skipped cleanly.
        for (int i = queue.size() - 1; i >= 0; i--) {
            queue.get(i).run();
        }

        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertEquals("edit 3 newest", loaded.text);
    }

    @Test
    public void staleAsyncDraftCannotResurrectAfterSyncSaveSuccess() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        List<Runnable> queue = new ArrayList<>();
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, queue::add);
        String uri = "content://example/doc/race.txt";

        coordinator.saveAsync(new FileStore.Draft(
                uri, "race.txt", FileStore.sha256Hex("base"), 1L, 4L, 100L, "unsaved text"));
        assertEquals(1, queue.size());

        // Synchronous SAF save completes before the queued async draft runnable executes.
        coordinator.onSyncSaveSuccess(uri, "unsaved text");
        queue.get(0).run();

        assertNull(store.loadDraft(uri));
    }

    @Test
    public void syncSaveFailurePersistsDraftEvenBeforeAsyncQueueRuns() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        List<Runnable> queue = new ArrayList<>();
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, queue::add);
        String uri = "content://example/doc/fail.txt";

        coordinator.saveAsync(new FileStore.Draft(
                uri, "fail.txt", FileStore.sha256Hex("base"), 1L, 4L, 100L, "older text"));
        coordinator.onSyncSaveFailure(new FileStore.Draft(
                uri, "fail.txt", FileStore.sha256Hex("base"), 1L, 4L, 200L, "latest failure text"));

        FileStore.Draft saved = store.loadDraft(uri);
        assertNotNull(saved);
        assertEquals("latest failure text", saved.text);

        // Delayed older task cannot overwrite the failure-saved draft.
        for (Runnable r : queue) {
            r.run();
        }
        assertEquals("latest failure text", store.loadDraft(uri).text);
    }

    @Test
    public void completedSaveCleanupDoesNotDeleteNewerDraftFromConcurrentEdit() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        List<Runnable> queue = new ArrayList<>();
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, queue::add);
        String uri = "content://example/doc/concurrent.txt";

        coordinator.saveAsync(new FileStore.Draft(
                uri, "concurrent.txt", FileStore.sha256Hex("0"), 1L, 1L, 100L, "v1"));
        coordinator.saveAsync(new FileStore.Draft(
                uri, "concurrent.txt", FileStore.sha256Hex("0"), 1L, 1L, 200L, "v2 newer"));
        // Earlier save of "v1" finishes and schedules matching cleanup.
        coordinator.deleteIfMatchesAsync(uri, "v1");

        for (Runnable r : queue) {
            r.run();
        }

        FileStore.Draft remaining = store.loadDraft(uri);
        assertNotNull(remaining);
        assertEquals("v2 newer", remaining.text);

        // Reverting back to saved text removes the draft synchronously.
        coordinator.deleteSync(uri);
        assertNull(store.loadDraft(uri));
    }

    @Test
    public void multiplePendingDraftsRemainIndependentlyRecoverable() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri1 = "content://example/doc/one.txt";
        String uri2 = "content://example/doc/two.txt";
        String uri3 = "content://example/doc/three.txt";

        store.saveDraft(new FileStore.Draft(uri1, "one.txt", "s1", 1L, 1L, 100L, "text 1"));
        store.saveDraft(new FileStore.Draft(uri2, "two.txt", "s2", 2L, 1L, 200L, "text 2"));
        store.saveDraft(new FileStore.Draft(uri3, "three.txt", "s3", 3L, 1L, 300L, "text 3"));

        assertTrue(store.deleteDraftIfTextMatches(uri2, "text 2"));
        assertNull(store.loadDraft(uri2));
        assertEquals("text 1", store.loadDraft(uri1).text);
        assertEquals("text 3", store.loadDraft(uri3).text);
        assertEquals(2, store.listDrafts().size());
    }
}
