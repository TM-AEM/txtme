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
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.SyncFailedException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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

    @Test
    public void concurrentEditOrderingWithLatchesPreservesLatestDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicReference<Future<?>> firstFuture = new AtomicReference<>();
        AtomicReference<Future<?>> secondFuture = new AtomicReference<>();
        try {
            Executor gatedExecutor = command -> {
                if (firstFuture.get() == null) {
                    firstFuture.set(workers.submit(() -> {
                        firstEntered.countDown();
                        try {
                            assertTrue(releaseFirst.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted waiting for barrier");
                        }
                        command.run();
                    }));
                } else {
                    secondFuture.set(workers.submit(command));
                }
            };
            EditorActivity.DraftCoordinator coordinator =
                    new EditorActivity.DraftCoordinator(store, gatedExecutor);
            String uri = "content://example/doc/latch_order.txt";

            coordinator.saveAsync(new FileStore.Draft(
                    uri, "latch_order.txt", FileStore.sha256Hex("base"), 1L, 4L, 100L, "edit A"));
            assertTrue(firstEntered.await(5, TimeUnit.SECONDS));

            // Edit B occurs before Thread 1 executes writeIfCurrent for Edit A.
            coordinator.saveAsync(new FileStore.Draft(
                    uri, "latch_order.txt", FileStore.sha256Hex("base"), 1L, 4L, 200L, "edit B latest"));
            releaseFirst.countDown();

            firstFuture.get().get(5, TimeUnit.SECONDS);
            secondFuture.get().get(5, TimeUnit.SECONDS);

            FileStore.Draft loaded = store.loadDraft(uri);
            assertNotNull(loaded);
            assertEquals("edit B latest", loaded.text);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    public void concurrentSyncSaveSuccessBlocksDelayedAsyncResurrectionWithLatches() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Future<?>> asyncTask = new AtomicReference<>();
        try {
            EditorActivity.DraftCoordinator coordinator = new EditorActivity.DraftCoordinator(
                    store,
                    command -> asyncTask.set(worker.submit(() -> {
                        entered.countDown();
                        try {
                            assertTrue(release.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted waiting for barrier");
                        }
                        command.run();
                    })));
            String uri = "content://example/doc/latch_sync.txt";

            coordinator.saveAsync(new FileStore.Draft(
                    uri, "latch_sync.txt", FileStore.sha256Hex("0"), 1L, 1L, 100L, "saved text"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            coordinator.onSyncSaveSuccess(uri, "saved text");
            release.countDown();
            asyncTask.get().get(5, TimeUnit.SECONDS);

            assertNull(store.loadDraft(uri));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void concurrentSyncSaveFailurePreservesNewestDraftOverDelayedOlderWrite() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Future<?>> asyncTask = new AtomicReference<>();
        try {
            EditorActivity.DraftCoordinator coordinator = new EditorActivity.DraftCoordinator(
                    store,
                    command -> asyncTask.set(worker.submit(() -> {
                        entered.countDown();
                        try {
                            assertTrue(release.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted waiting for barrier");
                        }
                        command.run();
                    })));
            String uri = "content://example/doc/latch_fail.txt";

            coordinator.saveAsync(new FileStore.Draft(
                    uri, "latch_fail.txt", FileStore.sha256Hex("0"), 1L, 1L, 100L, "stale draft"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            coordinator.onSyncSaveFailure(new FileStore.Draft(
                    uri, "latch_fail.txt", FileStore.sha256Hex("0"), 1L, 1L, 200L, "newest failure draft"));
            assertEquals("newest failure draft", store.loadDraft(uri).text);

            release.countDown();
            asyncTask.get().get(5, TimeUnit.SECONDS);

            assertEquals("newest failure draft", store.loadDraft(uri).text);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void staleCleanupScheduledBeforeSyncSaveFailureDoesNotDeleteRecoveryDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch cleanupEntered = new CountDownLatch(1);
        CountDownLatch releaseCleanup = new CountDownLatch(1);
        AtomicReference<Future<?>> cleanupTask = new AtomicReference<>();
        try {
            EditorActivity.DraftCoordinator coordinator = new EditorActivity.DraftCoordinator(
                    store,
                    command -> cleanupTask.set(worker.submit(() -> {
                        cleanupEntered.countDown();
                        try {
                            assertTrue(releaseCleanup.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted waiting for barrier");
                        }
                        command.run();
                    })));
            String uri = "content://example/doc/cleanup_vs_fail.txt";

            // Earlier autosave of "v1" finishes and schedules matching cleanup before pause fails.
            coordinator.deleteIfMatchesAsync(uri, "v1");
            assertTrue(cleanupEntered.await(5, TimeUnit.SECONDS));

            // Subsequent SAF write on pause fails and persists recovery draft with matching text "v1".
            coordinator.onSyncSaveFailure(new FileStore.Draft(
                    uri, "cleanup_vs_fail.txt", FileStore.sha256Hex("0"), 1L, 1L, 200L, "v1"));
            releaseCleanup.countDown();
            cleanupTask.get().get(5, TimeUnit.SECONDS);

            FileStore.Draft surviving = store.loadDraft(uri);
            assertNotNull(surviving);
            assertEquals("v1", surviving.text);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void concurrentCleanupAndNewerEditWithLatchesPreservesNewerDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch cleanupEntered = new CountDownLatch(1);
        CountDownLatch releaseCleanup = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();
        try {
            String uri = "content://example/doc/cleanup_vs_edit.txt";
            store.saveDraft(new FileStore.Draft(
                    uri, "cleanup_vs_edit.txt", FileStore.sha256Hex("0"), 1L, 1L, 100L, "v1"));

            Executor coordinatorExec = command -> {
                if (tasks.isEmpty()) {
                    tasks.add(workers.submit(() -> {
                        cleanupEntered.countDown();
                        try {
                            assertTrue(releaseCleanup.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted waiting for barrier");
                        }
                        command.run();
                    }));
                } else {
                    tasks.add(workers.submit(command));
                }
            };
            EditorActivity.DraftCoordinator coordinator =
                    new EditorActivity.DraftCoordinator(store, coordinatorExec);

            coordinator.deleteIfMatchesAsync(uri, "v1");
            assertTrue(cleanupEntered.await(5, TimeUnit.SECONDS));

            coordinator.saveAsync(new FileStore.Draft(
                    uri, "cleanup_vs_edit.txt", FileStore.sha256Hex("0"), 1L, 1L, 200L, "v2 newer"));
            releaseCleanup.countDown();
            for (Future<?> f : tasks) {
                f.get(5, TimeUnit.SECONDS);
            }

            FileStore.Draft remaining = store.loadDraft(uri);
            assertNotNull(remaining);
            assertEquals("v2 newer", remaining.text);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    public void paginatedForwardBackwardEditsAndDraftPersistenceKeepAllContentIntact() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        List<Runnable> queue = new ArrayList<>();
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, queue::add);
        String uri = "content://example/doc/paged_nav.txt";

        // Place a 4-byte emoji surrogate pair across page 1 -> page 2 boundary.
        String p1 = "1".repeat(EditorActivity.LARGE_PAGE_CHARS - 1) + "\uD83D\uDE00";
        String p2 = "2".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String p3 = "3".repeat(4096);
        String original = p1 + p2 + p3;

        EditorActivity.PageBuffer buffer = new EditorActivity.PageBuffer();
        buffer.open(original);
        assertEquals(p1, buffer.currentSlice());

        // Edit Page 1 -> move to Page 2 -> edit Page 2 -> move back to Page 1 -> edit Page 1 again.
        assertTrue(buffer.move(p1 + "[p1a]", 1));
        assertEquals(p2, buffer.currentSlice());
        assertTrue(buffer.move(p2 + "[p2]", -1));
        // Backward navigation re-slices from pageStart=0 without losing "[p1a]" in fullText.
        assertEquals(p1, buffer.currentSlice());
        buffer.flush("[p1b]" + p1);

        // Queue a draft snapshot mid-navigation, then traverse forward to the last page and edit it.
        coordinator.saveAsync(new FileStore.Draft(
                uri, "paged_nav.txt", FileStore.sha256Hex(original), 1L, original.length(), 100L,
                buffer.fullText));
        while (buffer.move(buffer.currentSlice(), 1)) {
            // Step forward through re-sliced pages until reaching the final page.
        }
        String lastSlice = buffer.currentSlice();
        buffer.flush(lastSlice + "[end]");

        coordinator.saveAsync(new FileStore.Draft(
                uri, "paged_nav.txt", FileStore.sha256Hex(original), 1L, original.length(), 200L,
                buffer.fullText));
        // Execute queued draft snapshots in reverse order to verify latest full snapshot wins.
        for (int i = queue.size() - 1; i >= 0; i--) {
            queue.get(i).run();
        }

        String expected = "[p1b]" + p1 + "[p1a]" + p2 + "[p2]" + p3 + "[end]";
        assertEquals(expected, buffer.fullText);
        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertEquals(expected, loaded.text);
        assertEquals(0x1F600, loaded.text.codePointAt("[p1b]".length() + EditorActivity.LARGE_PAGE_CHARS - 1));
    }

    @Test
    public void recoveryStateMachineCoversTransitionsAndMalformedMetadata() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/states.txt";

        // NONE -> RESTORE_CLEAN -> CONFLICT -> SOURCE_UNAVAILABLE -> RESTORE_CLEAN -> ALREADY_SYNCED -> NONE.
        assertEquals(
                FileStore.RecoveryAction.NONE,
                FileStore.DraftStore.evaluateRecovery(null, "base", 10L, true).action);

        FileStore.Draft draft = new FileStore.Draft(
                uri, "states.txt", FileStore.sha256Hex("base"), 100L, 4L, 200L, "draft v1");
        store.saveDraft(draft);

        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "base", 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "other", 300L, true).action);
        assertEquals(
                FileStore.RecoveryAction.SOURCE_UNAVAILABLE,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), null, -1L, false).action);
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "base", 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "draft v1", 350L, true).action);
        assertTrue(store.deleteDraftIfTextMatches(uri, "draft v1"));
        assertNull(store.loadDraft(uri));

        // Corrupt numeric fields fall back safely without dropping draft body; invalid hex name is rejected.
        File corruptMeta = store.draftFile(uri);
        StringBuilder encodedUri = new StringBuilder();
        for (byte b : uri.getBytes(StandardCharsets.UTF_8)) {
            encodedUri.append(String.format("%02x", b & 0xFF));
        }
        try (FileOutputStream out = new FileOutputStream(corruptMeta)) {
            String raw = "TXTMEDRAFT1\n"
                    + "uri=" + encodedUri + "\n"
                    + "name=7374617465732e747874\n"
                    + "baseModified=not-a-number\n"
                    + "baseSize=bad\n"
                    + "savedAt=bad\n"
                    + "---\n"
                    + "recovered body";
            out.write(raw.getBytes(StandardCharsets.UTF_8));
        }
        FileStore.Draft parsed = store.loadDraft(uri);
        assertNotNull(parsed);
        assertEquals("states.txt", parsed.displayName);
        assertEquals(-1L, parsed.baseModified);
        assertEquals(-1L, parsed.baseSize);
        assertEquals(0L, parsed.savedAt);
        assertEquals("recovered body", parsed.text);
        // Empty baseSha256 forces explicit conflict confirmation instead of silent clean restore.
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(parsed, "other", 10L, true).action);

        try (FileOutputStream out = new FileOutputStream(corruptMeta)) {
            String badNameHex = "TXTMEDRAFT1\nuri=" + encodedUri + "\nname=zz\n---\nbody";
            out.write(badNameHex.getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(uri));
    }

    @Test
    public void multipleDraftsCleanupAndSessionRecreationStayIsolated() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore session1 = new FileStore.DraftStore(dir);
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(session1, Runnable::run);

        String uri1 = "content://example/doc/d1.txt";
        String uri2 = "content://example/doc/d2.txt";
        String uri3 = "content://example/doc/d3.txt";

        coordinator.saveAsync(new FileStore.Draft(uri1, "d1.txt", "s1", 1L, 1L, 100L, "draft 1"));
        coordinator.saveAsync(new FileStore.Draft(uri2, "d2.txt", "s2", 2L, 1L, 200L, "draft 2"));
        coordinator.saveAsync(new FileStore.Draft(uri3, "d3.txt", "s3", 3L, 1L, 300L, "draft 3"));

        // d1 syncs cleanly; d2 is explicitly discarded; d3 remains deferred across session restart.
        assertTrue(session1.deleteDraftIfTextMatches(uri1, "draft 1"));
        coordinator.deleteSync(uri2);

        FileStore.DraftStore session2 = new FileStore.DraftStore(dir);
        List<FileStore.Draft> remaining = session2.listDrafts();
        assertEquals(1, remaining.size());
        assertEquals(uri3, remaining.get(0).uri);
        assertEquals("draft 3", remaining.get(0).text);
        assertNull(session2.loadDraft(uri1));
        assertNull(session2.loadDraft(uri2));
    }

    private static FileStore.DraftStore.Ops delegatingOps(
            final FileStore.DraftStore.Ops custom) {
        return new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return custom != null ? custom.openTemp(tmp) : new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) throws IOException {
                if (custom != null) {
                    custom.sync(out);
                } else if (out instanceof FileOutputStream) {
                    ((FileOutputStream) out).getFD().sync();
                }
            }

            @Override
            public boolean rename(File from, File to) {
                return custom != null ? custom.rename(from, to) : from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return custom != null ? custom.delete(file) : file.delete();
            }
        };
    }

    @Test
    public void faultInjectionTempCreationAndHeaderWriteFailurePreservePreviousDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        String uri = "content://example/doc/header_fail.txt";
        FileStore.DraftStore baseline = new FileStore.DraftStore(dir);
        baseline.saveDraft(new FileStore.Draft(
                uri, "header_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "previous عربي"));

        AtomicInteger mode = new AtomicInteger(0); // 0=openTemp fail, 1=header write fail
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                if (mode.get() == 0) {
                    throw new IOException("injected openTemp failure");
                }
                return new FilterOutputStream(new FileOutputStream(tmp)) {
                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        throw new IOException("injected header write failure");
                    }
                };
            }

            @Override
            public void sync(OutputStream out) {
            }

            @Override
            public boolean rename(File from, File to) {
                return from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return file.delete();
            }
        }));

        // 1. openTemp failure preserves previous valid draft and leaves no temp file.
        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "header_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L, "new 1"));
            fail("Expected openTemp IOException");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertEquals("previous عربي", faulty.loadDraft(uri).text);

        // 2. metadata header write failure preserves previous valid draft and cleans .tmp.
        mode.set(1);
        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "header_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 300L, "new 2"));
            fail("Expected header write IOException");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        FileStore.Draft loaded = faulty.loadDraft(uri);
        assertNotNull(loaded);
        assertEquals("previous عربي", loaded.text);
        assertEquals(100L, loaded.savedAt);
        assertEquals(1, faulty.listDrafts().size());
    }

    @Test
    public void faultInjectionBodyWriteAndFlushFailurePreservePreviousDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        String uri = "content://example/doc/body_flush_fail.txt";
        FileStore.DraftStore baseline = new FileStore.DraftStore(dir);
        baseline.saveDraft(new FileStore.Draft(
                uri, "body_flush_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "good v1"));

        AtomicBoolean failOnBodyWrite = new AtomicBoolean(true);
        AtomicBoolean failOnFlush = new AtomicBoolean(false);
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                final FileOutputStream fos = new FileOutputStream(tmp);
                final AtomicInteger writeCalls = new AtomicInteger();
                return new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        fos.write(b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        if (failOnBodyWrite.get() && writeCalls.incrementAndGet() == 2) {
                            // Write partial bytes before throwing ENOSPC-style error.
                            fos.write(b, off, Math.min(2, len));
                            throw new IOException("injected body write failure");
                        }
                        fos.write(b, off, len);
                    }

                    @Override
                    public void flush() throws IOException {
                        if (failOnFlush.get()) {
                            throw new IOException("injected flush failure");
                        }
                        fos.flush();
                    }

                    @Override
                    public void close() throws IOException {
                        fos.close();
                    }
                };
            }

            @Override
            public void sync(OutputStream out) {
            }

            @Override
            public boolean rename(File from, File to) {
                return from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return file.delete();
            }
        });

        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "body_flush_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L, "partial body"));
            fail("Expected body write IOException");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertEquals("good v1", faulty.loadDraft(uri).text);

        failOnBodyWrite.set(false);
        failOnFlush.set(true);
        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "body_flush_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 300L, "unflushed draft"));
            fail("Expected flush IOException");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertEquals("good v1", faulty.loadDraft(uri).text);
    }

    @Test
    public void faultInjectionSyncBehaviorAndRenameFailurePreserveValidDraft() throws Exception {
        File dir = temp.newFolder("drafts");
        String uri = "content://example/doc/sync_rename.txt";
        FileStore.DraftStore baseline = new FileStore.DraftStore(dir);
        baseline.saveDraft(new FileStore.Draft(
                uri, "sync_rename.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "stable draft"));

        AtomicInteger syncMode = new AtomicInteger(0); // 0=SyncFailedException, 1=IOException
        AtomicBoolean failRename = new AtomicBoolean(false);
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) throws IOException {
                if (syncMode.get() == 0) {
                    throw new SyncFailedException("fsync unsupported");
                } else if (syncMode.get() == 1) {
                    throw new IOException("hardware sync failure");
                }
            }

            @Override
            public boolean rename(File from, File to) {
                if (failRename.get()) {
                    return false;
                }
                return from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return file.delete();
            }
        });

        // 1. SyncFailedException is tolerated and completes replacement.
        faulty.saveDraft(new FileStore.Draft(
                uri, "sync_rename.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L, "sync fallback ok"));
        assertEquals("sync fallback ok", faulty.loadDraft(uri).text);

        // 2. Non-SyncFailedException sync failure aborts replacement and keeps "sync fallback ok".
        syncMode.set(1);
        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "sync_rename.txt", FileStore.sha256Hex("base"), 10L, 4L, 300L, "broken sync"));
            fail("Expected sync IOException");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertEquals("sync fallback ok", faulty.loadDraft(uri).text);

        // 3. Rename returning false preserves "sync fallback ok" across repeated recovery queries.
        syncMode.set(0);
        failRename.set(true);
        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "sync_rename.txt", FileStore.sha256Hex("base"), 10L, 4L, 400L, "failed rename"));
            fail("Expected rename IOException");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertEquals("sync fallback ok", faulty.loadDraft(uri).text);
        assertEquals(1, faulty.listDrafts().size());
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(faulty.loadDraft(uri), "base", 10L, true).action);

        // Subsequent non-faulty write succeeds cleanly.
        failRename.set(false);
        faulty.saveDraft(new FileStore.Draft(
                uri, "sync_rename.txt", FileStore.sha256Hex("base"), 10L, 4L, 500L, "final recovered"));
        assertEquals("final recovered", baseline.loadDraft(uri).text);
    }

    @Test
    public void incompleteTempFilesAndCleanupFailuresNeverLoseOrFabricateDrafts() throws Exception {
        File dir = temp.newFolder("drafts");
        String uri = "content://example/doc/cleanup_fail.txt";
        FileStore.DraftStore baseline = new FileStore.DraftStore(dir);
        baseline.saveDraft(new FileStore.Draft(
                uri, "cleanup_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "valid recoverable"));

        AtomicBoolean blockDelete = new AtomicBoolean(true);
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) {
            }

            @Override
            public boolean rename(File from, File to) {
                return false;
            }

            @Override
            public boolean delete(File file) {
                return !blockDelete.get() && file.delete();
            }
        });

        // Failed replacement where tmp deletion also fails leaves an incomplete .tmp alongside valid .draft.
        try {
            faulty.saveDraft(new FileStore.Draft(
                    uri, "cleanup_fail.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L, "orphaned tmp"));
            fail("Expected rename failure");
        } catch (IOException expected) {
            // Expected fault injection.
        }
        File tmpFile = new File(dir, faulty.keyForUri(uri) + ".tmp");
        assertTrue(tmpFile.isFile());

        // Repeated discovery while .tmp deletion fails must still find only the valid .draft.
        List<FileStore.Draft> firstDiscovery = faulty.listDrafts();
        assertEquals(1, firstDiscovery.size());
        assertEquals("valid recoverable", firstDiscovery.get(0).text);
        assertTrue(tmpFile.isFile());

        // Matching cleanup failure returns false and leaves draft recoverable on disk.
        assertFalse(faulty.deleteDraftIfTextMatches(uri, "valid recoverable"));
        assertNotNull(faulty.loadDraft(uri));

        // Once cleanup succeeds, listDrafts prunes .tmp and deleteDraftIfTextMatches removes .draft.
        blockDelete.set(false);
        assertEquals(1, faulty.listDrafts().size());
        assertFalse(tmpFile.exists());
        assertTrue(faulty.deleteDraftIfTextMatches(uri, "valid recoverable"));
        assertNull(faulty.loadDraft(uri));
    }

    @Test
    public void forgedFilenameInvalidArtifactsAndEmptyDraftAreHandledSafely() throws Exception {
        File dir = temp.newFolder("drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String realUri = "content://example/doc/real.txt";
        String wrongUri = "content://example/doc/wrong.txt";

        // Empty draft body ("") is valid and triggers clean restore against non-empty file.
        store.saveDraft(new FileStore.Draft(
                realUri, "real.txt", FileStore.sha256Hex("non-empty"), 10L, 9L, 500L, ""));
        FileStore.Draft emptyDraft = store.loadDraft(realUri);
        assertNotNull(emptyDraft);
        assertEquals("", emptyDraft.text);
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(emptyDraft, "non-empty", 10L, true).action);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(emptyDraft, "", 10L, true).action);

        // Copy valid draft bytes under a forged/mismatched .draft filename.
        byte[] validBytes = java.nio.file.Files.readAllBytes(store.draftFile(realUri).toPath());
        try (FileOutputStream out = new FileOutputStream(store.draftFile(wrongUri))) {
            out.write(validBytes);
        }
        // Invalid empty, corrupt, and unrelated artifacts alongside valid draft.
        try (FileOutputStream out = new FileOutputStream(new File(dir, "zero.draft"))) {
            out.write(new byte[0]);
        }
        try (FileOutputStream out = new FileOutputStream(new File(dir, "bad_uri.draft"))) {
            out.write("TXTMEDRAFT1\nuri=zz\n---\nbody".getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream out = new FileOutputStream(new File(dir, "notes.bak"))) {
            out.write("TXTMEDRAFT1\nuri=61\n---\nignored".getBytes(StandardCharsets.UTF_8));
        }

        // listDrafts must accept only realUri whose filename hash matches internal uri.
        List<FileStore.Draft> discovered = store.listDrafts();
        assertEquals(1, discovered.size());
        assertEquals(realUri, discovered.get(0).uri);
        assertNull(store.loadDraft(wrongUri));
    }
}
