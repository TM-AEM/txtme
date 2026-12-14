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
import java.io.RandomAccessFile;
import java.io.SyncFailedException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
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

    private static void awaitBlocked(Thread thread) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (thread.getState() != Thread.State.BLOCKED) {
            if (System.nanoTime() >= deadline) {
                fail("Timed out waiting for thread to block on lock; state=" + thread.getState());
            }
            Thread.yield();
        }
    }

    @Test
    public void crossInstanceConcurrentDifferentUrisPreserveIsolationAndDirCreation()
            throws Exception {
        File dir = new File(temp.getRoot(), "nested_cross/drafts");
        assertFalse(dir.exists());

        CountDownLatch store1InWrite = new CountDownLatch(1);
        CountDownLatch releaseStore1 = new CountDownLatch(1);
        FileStore.DraftStore store1 = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                store1InWrite.countDown();
                try {
                    assertTrue(releaseStore1.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) throws IOException {
                if (out instanceof FileOutputStream) {
                    ((FileOutputStream) out).getFD().sync();
                }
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
        // Non-canonical path alias targeting the same directory.
        FileStore.DraftStore store2 = new FileStore.DraftStore(new File(dir, "."));

        String uriA = "content://example/doc/cross_a.txt";
        String uriB = "content://example/doc/cross_b.txt";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> writeA = pool.submit(() -> {
                try {
                    store1.saveDraft(new FileStore.Draft(
                            uriA, "cross_a.txt", FileStore.sha256Hex("baseA"),
                            10L, 5L, 100L, "draft A عربي"));
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            assertTrue(store1InWrite.await(5, TimeUnit.SECONDS));

            // Different URI on another DraftStore completes while uriA is paused mid-write.
            Future<?> writeB = pool.submit(() -> {
                try {
                    store2.saveDraft(new FileStore.Draft(
                            uriB, "cross_b.txt", FileStore.sha256Hex("baseB"),
                            20L, 5L, 200L, "draft B"));
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            writeB.get(5, TimeUnit.SECONDS);

            releaseStore1.countDown();
            writeA.get(5, TimeUnit.SECONDS);

            FileStore.DraftStore reader = new FileStore.DraftStore(dir);
            FileStore.Draft a = reader.loadDraft(uriA);
            FileStore.Draft b = reader.loadDraft(uriB);
            assertNotNull(a);
            assertNotNull(b);
            assertEquals("draft A عربي", a.text);
            assertEquals("cross_a.txt", a.displayName);
            assertEquals(100L, a.savedAt);
            assertEquals("draft B", b.text);
            assertEquals("cross_b.txt", b.displayName);
            assertEquals(200L, b.savedAt);
            assertEquals(2, reader.listDrafts().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void crossInstanceSameUriConcurrentWritesDoNotCorruptTempOrDraft() throws Exception {
        File dir = temp.newFolder("cross_same_uri");
        String uri = "content://example/doc/shared.txt";

        CountDownLatch store1InTemp = new CountDownLatch(1);
        CountDownLatch releaseStore1 = new CountDownLatch(1);
        AtomicBoolean store1Finished = new AtomicBoolean(false);
        AtomicBoolean store2Finished = new AtomicBoolean(false);
        AtomicReference<Throwable> error1 = new AtomicReference<>();
        AtomicReference<Throwable> error2 = new AtomicReference<>();

        FileStore.DraftStore store1 = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                FileOutputStream fos = new FileOutputStream(tmp);
                return new FilterOutputStream(fos) {
                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        fos.write(b, off, len);
                    }

                    @Override
                    public void close() throws IOException {
                        fos.close();
                        store1InTemp.countDown();
                        try {
                            assertTrue(releaseStore1.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Interrupted", e);
                        }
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

        FileStore.DraftStore store2 = new FileStore.DraftStore(new File(dir, "."), delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                assertTrue("store2 opened .tmp concurrently before store1 finished", store1Finished.get());
                return new FileOutputStream(tmp);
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

        Thread t1 = new Thread(() -> {
            try {
                store1.saveDraft(new FileStore.Draft(
                        uri, "shared.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "first write"));
                store1Finished.set(true);
            } catch (Throwable t) {
                error1.set(t);
            }
        });
        Thread t2 = new Thread(() -> {
            try {
                store2.saveDraft(new FileStore.Draft(
                        uri, "shared.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L, "second write"));
                store2Finished.set(true);
            } catch (Throwable t) {
                error2.set(t);
            }
        });

        t1.start();
        assertTrue(store1InTemp.await(5, TimeUnit.SECONDS));
        t2.start();
        awaitBlocked(t2);
        assertFalse(store2Finished.get());

        releaseStore1.countDown();
        t1.join(5000);
        t2.join(5000);

        assertNull(error1.get());
        assertNull(error2.get());
        assertTrue(store1Finished.get());
        assertTrue(store2Finished.get());
        assertFalse(new File(dir, store1.keyForUri(uri) + ".tmp").exists());

        FileStore.Draft loaded = new FileStore.DraftStore(dir).loadDraft(uri);
        assertNotNull(loaded);
        assertEquals("second write", loaded.text);
        assertEquals(200L, loaded.savedAt);
    }

    @Test
    public void crossInstanceListDraftsDoesNotDeleteActiveTempOrExposePartialWrites()
            throws Exception {
        File dir = temp.newFolder("cross_list_vs_write");
        String uriA = "content://example/doc/active_a.txt";
        String uriB = "content://example/doc/idle_b.txt";

        FileStore.DraftStore seed = new FileStore.DraftStore(dir);
        seed.saveDraft(new FileStore.Draft(
                uriA, "active_a.txt", FileStore.sha256Hex("a0"), 10L, 2L, 100L, "existing v1"));
        seed.saveDraft(new FileStore.Draft(
                uriB, "idle_b.txt", FileStore.sha256Hex("b0"), 20L, 2L, 200L, "existing b"));

        File abandonedTmp = new File(dir, "abandoned_old.tmp");
        try (FileOutputStream out = new FileOutputStream(abandonedTmp)) {
            out.write("stale bytes".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(abandonedTmp.isFile());

        CountDownLatch midWrite = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        AtomicReference<Throwable> writeError = new AtomicReference<>();

        FileStore.DraftStore writer = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                final FileOutputStream fos = new FileOutputStream(tmp);
                final AtomicInteger writes = new AtomicInteger();
                return new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        fos.write(b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        fos.write(b, off, len);
                        if (writes.incrementAndGet() == 1) {
                            midWrite.countDown();
                            try {
                                assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IOException("Interrupted", e);
                            }
                        }
                    }

                    @Override
                    public void flush() throws IOException {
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
        FileStore.DraftStore lister = new FileStore.DraftStore(dir);

        Thread writeThread = new Thread(() -> {
            try {
                writer.saveDraft(new FileStore.Draft(
                        uriA, "active_a.txt", FileStore.sha256Hex("a0"),
                        10L, 2L, 300L, "active write v2"));
            } catch (Throwable t) {
                writeError.set(t);
            }
        });
        writeThread.start();
        assertTrue(midWrite.await(5, TimeUnit.SECONDS));

        // Listing from another DraftStore instance runs while writeThread holds active .tmp open.
        List<FileStore.Draft> discovered = lister.listDrafts();
        assertFalse(abandonedTmp.exists());
        File activeTmp = new File(dir, writer.keyForUri(uriA) + ".tmp");
        assertTrue("Active .tmp must not be deleted by concurrent listDrafts", activeTmp.isFile());
        assertEquals(2, discovered.size());
        assertEquals(uriB, discovered.get(0).uri);
        assertEquals(uriA, discovered.get(1).uri);
        assertEquals("existing v1", discovered.get(1).text);

        releaseWrite.countDown();
        writeThread.join(5000);
        assertNull(writeError.get());
        assertFalse(activeTmp.exists());

        FileStore.DraftStore verifier = new FileStore.DraftStore(dir);
        FileStore.Draft updated = verifier.loadDraft(uriA);
        assertNotNull(updated);
        assertEquals("active write v2", updated.text);
        assertEquals(300L, updated.savedAt);
    }

    @Test
    public void crossInstanceDeleteIfTextMatchesCannotClobberConcurrentNewerWrite()
            throws Exception {
        File dir = temp.newFolder("cross_delete_race");
        String uri = "content://example/doc/delete_vs_write.txt";

        FileStore.DraftStore init = new FileStore.DraftStore(dir);
        init.saveDraft(new FileStore.Draft(
                uri, "delete_vs_write.txt", FileStore.sha256Hex("0"), 10L, 1L, 100L, "v1"));

        CountDownLatch enteredWrite = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        AtomicReference<Throwable> writeError = new AtomicReference<>();
        AtomicBoolean deleteReturned = new AtomicBoolean(false);
        AtomicBoolean deleteResult = new AtomicBoolean(true);

        FileStore.DraftStore writer = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                enteredWrite.countDown();
                try {
                    assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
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
        FileStore.DraftStore deleter = new FileStore.DraftStore(dir);

        Thread tWrite = new Thread(() -> {
            try {
                writer.saveDraft(new FileStore.Draft(
                        uri, "delete_vs_write.txt", FileStore.sha256Hex("0"),
                        10L, 1L, 200L, "v2 newer"));
            } catch (Throwable t) {
                writeError.set(t);
            }
        });
        Thread tDelete = new Thread(() -> {
            deleteResult.set(deleter.deleteDraftIfTextMatches(uri, "v1"));
            deleteReturned.set(true);
        });

        tWrite.start();
        assertTrue(enteredWrite.await(5, TimeUnit.SECONDS));
        tDelete.start();
        awaitBlocked(tDelete);
        assertFalse(deleteReturned.get());

        releaseWrite.countDown();
        tWrite.join(5000);
        tDelete.join(5000);

        assertNull(writeError.get());
        assertTrue(deleteReturned.get());
        assertFalse(deleteResult.get());
        FileStore.Draft surviving = init.loadDraft(uri);
        assertNotNull(surviving);
        assertEquals("v2 newer", surviving.text);

        // Concurrent matching-text deletions across two instances serialize cleanly: one true, one false.
        String uri2 = "content://example/doc/two_deleters.txt";
        init.saveDraft(new FileStore.Draft(
                uri2, "two_deleters.txt", FileStore.sha256Hex("0"), 10L, 1L, 300L, "same text"));

        CountDownLatch deleteStarted = new CountDownLatch(1);
        CountDownLatch releaseDelete = new CountDownLatch(1);
        FileStore.DraftStore deleterA = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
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
                deleteStarted.countDown();
                try {
                    assertTrue(releaseDelete.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return file.delete();
            }
        }));
        FileStore.DraftStore deleterB = new FileStore.DraftStore(dir);
        AtomicBoolean resultA = new AtomicBoolean(false);
        AtomicBoolean resultB = new AtomicBoolean(true);

        Thread tA = new Thread(() -> resultA.set(deleterA.deleteDraftIfTextMatches(uri2, "same text")));
        Thread tB = new Thread(() -> resultB.set(deleterB.deleteDraftIfTextMatches(uri2, "same text")));

        tA.start();
        assertTrue(deleteStarted.await(5, TimeUnit.SECONDS));
        tB.start();
        awaitBlocked(tB);

        releaseDelete.countDown();
        tA.join(5000);
        tB.join(5000);

        assertTrue(resultA.get());
        assertFalse(resultB.get());
        assertNull(init.loadDraft(uri2));
    }

    @Test
    public void crossInstanceReadDuringReplaceAndCorruptArtifactsRemainSafe() throws Exception {
        File dir = temp.newFolder("cross_read_replace");
        String uriA = "content://example/doc/replace_a.txt";
        String uriB = "content://example/doc/other_b.txt";
        String wrongUri = "content://example/doc/forged_c.txt";

        FileStore.DraftStore seed = new FileStore.DraftStore(dir);
        seed.saveDraft(new FileStore.Draft(
                uriA, "replace_a.txt", FileStore.sha256Hex("a"), 10L, 1L, 100L, "old a"));
        seed.saveDraft(new FileStore.Draft(
                uriB, "other_b.txt", FileStore.sha256Hex("b"), 20L, 1L, 200L, "valid b"));

        // Seed zero-byte, truncated, and forged-filename artifacts in the same directory.
        try (FileOutputStream out = new FileOutputStream(new File(dir, "empty.draft"))) {
            out.write(new byte[0]);
        }
        try (FileOutputStream out = new FileOutputStream(new File(dir, "truncated.draft"))) {
            out.write("TXTMEDRAFT1\nuri=61\n".getBytes(StandardCharsets.UTF_8));
        }
        byte[] bBytes = java.nio.file.Files.readAllBytes(seed.draftFile(uriB).toPath());
        try (FileOutputStream out = new FileOutputStream(seed.draftFile(wrongUri))) {
            out.write(bBytes);
        }

        CountDownLatch enteredWrite = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        AtomicReference<Throwable> writeError = new AtomicReference<>();

        FileStore.DraftStore writer = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                enteredWrite.countDown();
                try {
                    assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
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
        FileStore.DraftStore readerB = new FileStore.DraftStore(dir);
        FileStore.DraftStore readerA = new FileStore.DraftStore(dir);

        Thread tWrite = new Thread(() -> {
            try {
                writer.saveDraft(new FileStore.Draft(
                        uriA, "replace_a.txt", FileStore.sha256Hex("a"), 10L, 1L, 300L, "new a"));
            } catch (Throwable t) {
                writeError.set(t);
            }
        });
        tWrite.start();
        assertTrue(enteredWrite.await(5, TimeUnit.SECONDS));

        // Reading unrelated uriB and listing drafts complete without blocking on uriA.
        FileStore.Draft bDuringWrite = readerB.loadDraft(uriB);
        assertNotNull(bDuringWrite);
        assertEquals("valid b", bDuringWrite.text);

        List<FileStore.Draft> duringWrite = readerB.listDrafts();
        assertEquals(2, duringWrite.size());
        assertEquals(uriB, duringWrite.get(0).uri);
        assertEquals("old a", duringWrite.get(1).text);
        assertNull(readerB.loadDraft(wrongUri));

        AtomicReference<FileStore.Draft> loadedA = new AtomicReference<>();
        Thread tReadA = new Thread(() -> loadedA.set(readerA.loadDraft(uriA)));
        tReadA.start();
        awaitBlocked(tReadA);

        releaseWrite.countDown();
        tWrite.join(5000);
        tReadA.join(5000);

        assertNull(writeError.get());
        assertNotNull(loadedA.get());
        assertEquals("new a", loadedA.get().text);
        assertEquals(300L, loadedA.get().savedAt);
    }

    @Test
    public void concurrentFirstTimeDirStateCreationSharesSingleDirState() throws Exception {
        File dir = new File(temp.getRoot(), "fresh_race/drafts");
        assertFalse(dir.exists());

        int threadCount = 8;
        CyclicBarrier barrier = new CyclicBarrier(threadCount);
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        List<FileStore.DraftStore> stores = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch holderEntered = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);
        AtomicReference<FileStore.DraftStore> gatedStore = new AtomicReference<>();

        try {
            List<Future<?>> created = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                created.add(pool.submit(() -> {
                    try {
                        assertTrue(barrier.await(5, TimeUnit.SECONDS) >= 0);
                        File targetDir = (idx % 2 == 0) ? dir : new File(dir, ".");
                        if (idx == 0) {
                            FileStore.DraftStore ds = new FileStore.DraftStore(targetDir, delegatingOps(new FileStore.DraftStore.Ops() {
                                @Override
                                public OutputStream openTemp(File tmp) throws IOException {
                                    holderEntered.countDown();
                                    try {
                                        assertTrue(releaseHolder.await(5, TimeUnit.SECONDS));
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                        throw new IOException("Interrupted", e);
                                    }
                                    return new FileOutputStream(tmp);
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
                            gatedStore.set(ds);
                            stores.add(ds);
                        } else {
                            stores.add(new FileStore.DraftStore(targetDir));
                        }
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }));
            }
            for (Future<?> f : created) {
                f.get(10, TimeUnit.SECONDS);
            }
            assertEquals(threadCount, stores.size());

            String uri = "content://example/doc/dirstate_race.txt";
            AtomicReference<Throwable> writeErr = new AtomicReference<>();
            Thread holder = new Thread(() -> {
                try {
                    gatedStore.get().saveDraft(new FileStore.Draft(
                            uri, "dirstate_race.txt", "b0", 1L, 1L, 100L, "holder"));
                } catch (Throwable t) {
                    writeErr.set(t);
                }
            });
            holder.start();
            assertTrue(holderEntered.await(5, TimeUnit.SECONDS));

            // Pick a peer instance constructed at the same barrier and prove it shares uriLock.
            FileStore.DraftStore peer = stores.get(1);
            if (peer == gatedStore.get()) {
                peer = stores.get(0);
            }
            final FileStore.DraftStore peerStore = peer;
            AtomicReference<Throwable> peerErr = new AtomicReference<>();
            Thread contender = new Thread(() -> {
                try {
                    peerStore.saveDraft(new FileStore.Draft(
                            uri, "dirstate_race.txt", "b0", 1L, 1L, 200L, "peer"));
                } catch (Throwable t) {
                    peerErr.set(t);
                }
            });
            contender.start();
            awaitBlocked(contender);

            releaseHolder.countDown();
            holder.join(5000);
            contender.join(5000);
            assertNull(writeErr.get());
            assertNull(peerErr.get());

            FileStore.Draft finalDraft = stores.get(2).loadDraft(uri);
            assertNotNull(finalDraft);
            assertEquals("peer", finalDraft.text);
            assertEquals(200L, finalDraft.savedAt);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void concurrentAccessThroughCanonicalAndRelativePathAliasesSharesLocks() throws Exception {
        File dir = temp.newFolder("alias_dir");
        File sub = new File(dir, "nested");
        assertTrue(sub.mkdirs());
        File canonicalAlias = dir.getCanonicalFile();
        File dotAlias = new File(dir, ".");
        File parentAlias = new File(sub, "..");

        String uri = "content://example/doc/alias_note.txt";
        CountDownLatch inWrite = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        AtomicReference<Throwable> err1 = new AtomicReference<>();
        AtomicReference<Throwable> err2 = new AtomicReference<>();
        AtomicReference<Throwable> err3 = new AtomicReference<>();

        FileStore.DraftStore storeCanonical = new FileStore.DraftStore(canonicalAlias, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                inWrite.countDown();
                try {
                    assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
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
        FileStore.DraftStore storeDot = new FileStore.DraftStore(dotAlias);
        FileStore.DraftStore storeParent = new FileStore.DraftStore(parentAlias);

        Thread t1 = new Thread(() -> {
            try {
                storeCanonical.saveDraft(new FileStore.Draft(
                        uri, "alias_note.txt", "sha", 10L, 2L, 100L, "from canonical"));
            } catch (Throwable t) {
                err1.set(t);
            }
        });
        t1.start();
        assertTrue(inWrite.await(5, TimeUnit.SECONDS));

        AtomicReference<FileStore.Draft> readViaDot = new AtomicReference<>();
        Thread t2 = new Thread(() -> {
            try {
                readViaDot.set(storeDot.loadDraft(uri));
            } catch (Throwable t) {
                err2.set(t);
            }
        });
        Thread t3 = new Thread(() -> {
            try {
                storeParent.saveDraft(new FileStore.Draft(
                        uri, "alias_note.txt", "sha", 10L, 2L, 300L, "from parent alias"));
            } catch (Throwable t) {
                err3.set(t);
            }
        });
        t2.start();
        t3.start();
        awaitBlocked(t2);
        awaitBlocked(t3);

        releaseWrite.countDown();
        t1.join(5000);
        t2.join(5000);
        t3.join(5000);

        assertNull(err1.get());
        assertNull(err2.get());
        assertNull(err3.get());
        assertNotNull(readViaDot.get());
        FileStore.Draft latest = storeDot.loadDraft(uri);
        assertNotNull(latest);
        assertEquals("from parent alias", latest.text);
        assertEquals(300L, latest.savedAt);
        assertEquals(1, storeParent.listDrafts().size());
    }

    @Test
    public void recreatedDraftStoreInstancesSerializeSameUriOperations() throws Exception {
        File dir = temp.newFolder("recreated_same_uri");
        String uri = "content://example/doc/recreated.txt";

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Throwable> writeErr = new AtomicReference<>();

        FileStore.DraftStore original = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                entered.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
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

        Thread t1 = new Thread(() -> {
            try {
                original.saveDraft(new FileStore.Draft(
                        uri, "recreated.txt", "b", 1L, 1L, 100L, "v1"));
            } catch (Throwable t) {
                writeErr.set(t);
            }
        });
        t1.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));

        // Construct brand new DraftStore instances while t1 is mid-save; all must block on uriLock.
        AtomicReference<FileStore.Draft> loadedByRecreated = new AtomicReference<>();
        Thread tReader = new Thread(() -> loadedByRecreated.set(new FileStore.DraftStore(dir).loadDraft(uri)));
        AtomicReference<Throwable> secondWriteErr = new AtomicReference<>();
        Thread tWriter = new Thread(() -> {
            try {
                new FileStore.DraftStore(new File(dir, ".")).saveDraft(new FileStore.Draft(
                        uri, "recreated.txt", "b", 1L, 1L, 200L, "v2"));
            } catch (Throwable t) {
                secondWriteErr.set(t);
            }
        });
        tReader.start();
        tWriter.start();
        awaitBlocked(tReader);
        awaitBlocked(tWriter);

        release.countDown();
        t1.join(5000);
        tReader.join(5000);
        tWriter.join(5000);

        assertNull(writeErr.get());
        assertNull(secondWriteErr.get());
        assertNotNull(loadedByRecreated.get());
        assertEquals("v2", new FileStore.DraftStore(dir).loadDraft(uri).text);
    }

    @Test
    public void reentrantAndQueuedWritesSameTmpRefCountProtectsAndClearsActiveTemp()
            throws Exception {
        File dir = temp.newFolder("reentrant_tmp_refcount");
        String uri = "content://example/doc/refcount.txt";
        FileStore.DraftStore lister = new FileStore.DraftStore(dir);
        FileStore.DraftStore nestedWriter = new FileStore.DraftStore(dir);

        CountDownLatch outerPausedAfterNested = new CountDownLatch(1);
        CountDownLatch releaseOuter = new CountDownLatch(1);
        AtomicInteger openTempCalls = new AtomicInteger();
        AtomicReference<Throwable> outerErr = new AtomicReference<>();

        FileStore.DraftStore outerWriter = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                int call = openTempCalls.incrementAndGet();
                if (call == 1) {
                    // Reentrant save on the same thread bumps activeTmps count 1 -> 2 -> 1.
                    nestedWriter.saveDraft(new FileStore.Draft(
                            uri, "refcount.txt", "b", 1L, 1L, 150L, "nested draft"));
                    // Create outer tmp after nested rename completes so lister observes it on disk.
                    try (FileOutputStream partial = new FileOutputStream(tmp)) {
                        partial.write("outer partial".getBytes(StandardCharsets.UTF_8));
                    }
                    outerPausedAfterNested.countDown();
                    try {
                        assertTrue(releaseOuter.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted", e);
                    }
                }
                return new FileOutputStream(tmp);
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

        Thread outerThread = new Thread(() -> {
            try {
                outerWriter.saveDraft(new FileStore.Draft(
                        uri, "refcount.txt", "b", 1L, 1L, 200L, "outer draft"));
            } catch (Throwable t) {
                outerErr.set(t);
            }
        });
        outerThread.start();
        assertTrue(outerPausedAfterNested.await(5, TimeUnit.SECONDS));

        // Even though the nested save already finished and decremented once (2 -> 1),
        // the outer save still holds activeTmps count == 1 so listDrafts MUST preserve .tmp.
        File expectedTmp = new File(dir, outerWriter.keyForUri(uri) + ".tmp");
        assertTrue(expectedTmp.isFile());
        List<FileStore.Draft> midList = lister.listDrafts();
        assertEquals(1, midList.size());
        assertEquals("nested draft", midList.get(0).text);
        assertTrue("Active .tmp must remain protected while ref-count == 1", expectedTmp.isFile());

        releaseOuter.countDown();
        outerThread.join(5000);
        assertNull(outerErr.get());
        assertFalse(expectedTmp.exists());
        assertEquals("outer draft", lister.loadDraft(uri).text);

        // Once outer save completes, activeTmps count must drop to 0 so an orphaned .tmp with
        // the exact same filename is deleted by listDrafts().
        try (FileOutputStream orphan = new FileOutputStream(expectedTmp)) {
            orphan.write("orphan".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(expectedTmp.isFile());
        List<FileStore.Draft> afterList = lister.listDrafts();
        assertEquals(1, afterList.size());
        assertEquals("outer draft", afterList.get(0).text);
        assertFalse("Final unmark must clear activeTmps so orphan .tmp is pruned", expectedTmp.exists());
    }

    @Test
    public void exceptionsDuringTempCreationAndWriteUnregisterActiveTempAndPreserveDraft()
            throws Exception {
        File dir = temp.newFolder("ex_temp_write");
        String uri = "content://example/doc/ex_write.txt";
        FileStore.DraftStore baseline = new FileStore.DraftStore(dir);
        String baseSha = FileStore.sha256Hex("base");
        baseline.saveDraft(new FileStore.Draft(
                uri, "ex_write.txt", baseSha, 11L, 4L, 100L, "stable draft"));

        AtomicInteger faultMode = new AtomicInteger(0);
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                int mode = faultMode.get();
                if (mode == 0) {
                    throw new IOException("openTemp io");
                }
                if (mode == 1) {
                    throw new IllegalStateException("openTemp runtime");
                }
                final FileOutputStream fos = new FileOutputStream(tmp);
                return new FilterOutputStream(fos) {
                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        if (mode == 2) {
                            throw new IOException("write io");
                        }
                        if (mode == 3) {
                            throw new IllegalStateException("write runtime");
                        }
                        fos.write(b, off, len);
                    }

                    @Override
                    public void flush() throws IOException {
                        if (mode == 4) {
                            throw new RuntimeException("flush runtime");
                        }
                        fos.flush();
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
                if (faultMode.get() == 5) {
                    throw new RuntimeException("delete runtime");
                }
                return file.delete();
            }
        });

        File tmpFile = new File(dir, faulty.keyForUri(uri) + ".tmp");
        for (int mode = 0; mode <= 4; mode++) {
            faultMode.set(mode);
            try {
                faulty.saveDraft(new FileStore.Draft(
                        uri, "ex_write.txt", baseSha, 11L, 4L, 200L + mode, "bad " + mode));
                fail("Expected IOException for mode " + mode);
            } catch (IOException expected) {
                // Expected failure.
            }
            assertFalse("Temp should be deleted on failure mode " + mode, tmpFile.exists());
            // Verify activeTmps was deregistered by creating an orphan and letting listDrafts prune it.
            try (FileOutputStream out = new FileOutputStream(tmpFile)) {
                out.write("stale".getBytes(StandardCharsets.UTF_8));
            }
            assertEquals(1, baseline.listDrafts().size());
            assertFalse("activeTmps leaked for mode " + mode, tmpFile.exists());
        }

        // Even if catch-block ops.delete(tmp) throws RuntimeException, finally still unregisters activeTmps.
        FileStore.DraftStore failWriteAndDelete = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                FileOutputStream fos = new FileOutputStream(tmp);
                return new FilterOutputStream(fos) {
                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        throw new IOException("write io before delete runtime");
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
                throw new RuntimeException("delete cleanup boom");
            }
        });
        try {
            failWriteAndDelete.saveDraft(new FileStore.Draft(
                    uri, "ex_write.txt", baseSha, 11L, 4L, 999L, "fail cleanup"));
            fail("Expected RuntimeException from injected delete");
        } catch (RuntimeException expected) {
            assertEquals("delete cleanup boom", expected.getMessage());
        }
        assertTrue("Leftover tmp exists when delete failed", tmpFile.isFile());
        List<FileStore.Draft> cleaned = baseline.listDrafts();
        assertEquals(1, cleaned.size());
        assertEquals("stable draft", cleaned.get(0).text);
        assertFalse("finally must unmark activeTmps so listDrafts removes leftover tmp", tmpFile.exists());

        FileStore.Draft preserved = baseline.loadDraft(uri);
        assertNotNull(preserved);
        assertEquals("stable draft", preserved.text);
        assertEquals(baseSha, preserved.baseSha256);
        assertEquals(100L, preserved.savedAt);
    }

    @Test
    public void exceptionsDuringSyncAndRenameUnregisterActiveTempAndPreserveDraft()
            throws Exception {
        File dir = temp.newFolder("ex_sync_rename");
        String uri = "content://example/doc/ex_sync.txt";
        FileStore.DraftStore baseline = new FileStore.DraftStore(dir);
        baseline.saveDraft(new FileStore.Draft(
                uri, "ex_sync.txt", "base", 5L, 4L, 100L, "original valid"));

        AtomicInteger faultMode = new AtomicInteger(0);
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) throws IOException {
                if (faultMode.get() == 0) {
                    throw new IOException("sync io");
                }
                if (faultMode.get() == 1) {
                    throw new IllegalStateException("sync runtime");
                }
            }

            @Override
            public boolean rename(File from, File to) {
                if (faultMode.get() == 2) {
                    return false;
                }
                if (faultMode.get() == 3) {
                    throw new IllegalStateException("rename runtime");
                }
                return from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return file.delete();
            }
        });

        File tmpFile = new File(dir, faulty.keyForUri(uri) + ".tmp");
        for (int mode = 0; mode <= 3; mode++) {
            faultMode.set(mode);
            try {
                faulty.saveDraft(new FileStore.Draft(
                        uri, "ex_sync.txt", "base", 5L, 4L, 200L + mode, "failed " + mode));
                fail("Expected IOException for sync/rename mode " + mode);
            } catch (IOException expected) {
                // Expected failure.
            }
            assertFalse(tmpFile.exists());
            try (FileOutputStream out = new FileOutputStream(tmpFile)) {
                out.write("orphan".getBytes(StandardCharsets.UTF_8));
            }
            assertEquals(1, baseline.listDrafts().size());
            assertFalse("activeTmps must be unregistered after sync/rename mode " + mode, tmpFile.exists());
        }

        // Subsequent normal save succeeds cleanly.
        baseline.saveDraft(new FileStore.Draft(
                uri, "ex_sync.txt", "base", 5L, 4L, 500L, "recovered save"));
        assertEquals("recovered save", baseline.loadDraft(uri).text);
    }

    @Test
    public void concurrentMatchingDeletionAndNewerCreationSerializeInBothOrders() throws Exception {
        File dir = temp.newFolder("match_delete_vs_create");
        String uri = "content://example/doc/match_order.txt";
        FileStore.DraftStore seed = new FileStore.DraftStore(dir);
        seed.saveDraft(new FileStore.Draft(
                uri, "match_order.txt", "b", 1L, 1L, 100L, "v1"));

        // Order A: deleter enters ops.delete(target) first while writer blocks on uriLock.
        CountDownLatch deleteInFlight = new CountDownLatch(1);
        CountDownLatch releaseDelete = new CountDownLatch(1);
        FileStore.DraftStore deleter = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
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
                deleteInFlight.countDown();
                try {
                    assertTrue(releaseDelete.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return file.delete();
            }
        }));
        FileStore.DraftStore writer = new FileStore.DraftStore(dir);

        AtomicBoolean deleted = new AtomicBoolean(false);
        AtomicReference<Throwable> writeErr = new AtomicReference<>();
        Thread tDel = new Thread(() -> deleted.set(deleter.deleteDraftIfTextMatches(uri, "v1")));
        Thread tWrite = new Thread(() -> {
            try {
                writer.saveDraft(new FileStore.Draft(
                        uri, "match_order.txt", "b", 1L, 1L, 200L, "v2 recreated"));
            } catch (Throwable t) {
                writeErr.set(t);
            }
        });

        tDel.start();
        assertTrue(deleteInFlight.await(5, TimeUnit.SECONDS));
        tWrite.start();
        awaitBlocked(tWrite);

        releaseDelete.countDown();
        tDel.join(5000);
        tWrite.join(5000);

        assertTrue(deleted.get());
        assertNull(writeErr.get());
        FileStore.Draft afterOrderA = seed.loadDraft(uri);
        assertNotNull(afterOrderA);
        assertEquals("v2 recreated", afterOrderA.text);
        assertEquals(200L, afterOrderA.savedAt);
    }

    @Test
    public void concurrentDeleteDraftAndRecreateSameUriPreserveIntegrity() throws Exception {
        File dir = temp.newFolder("delete_vs_recreate");
        String uri = "content://example/doc/del_recreate.txt";
        FileStore.DraftStore seed = new FileStore.DraftStore(dir);
        seed.saveDraft(new FileStore.Draft(uri, "del_recreate.txt", "b", 1L, 1L, 100L, "initial"));

        // Order 1: deleteDraft paused inside delete(target) while saveDraft blocks on uriLock -> recreate wins.
        CountDownLatch inDelete = new CountDownLatch(1);
        CountDownLatch releaseDelete = new CountDownLatch(1);
        FileStore.DraftStore deleter = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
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
                inDelete.countDown();
                try {
                    assertTrue(releaseDelete.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return file.delete();
            }
        }));
        FileStore.DraftStore writer = new FileStore.DraftStore(dir);

        AtomicReference<Throwable> recreateErr = new AtomicReference<>();
        Thread tDel = new Thread(() -> deleter.deleteDraft(uri));
        Thread tWrite = new Thread(() -> {
            try {
                writer.saveDraft(new FileStore.Draft(uri, "del_recreate.txt", "b", 1L, 1L, 200L, "recreated"));
            } catch (Throwable t) {
                recreateErr.set(t);
            }
        });

        tDel.start();
        assertTrue(inDelete.await(5, TimeUnit.SECONDS));
        tWrite.start();
        awaitBlocked(tWrite);
        releaseDelete.countDown();
        tDel.join(5000);
        tWrite.join(5000);

        assertNull(recreateErr.get());
        assertEquals("recreated", seed.loadDraft(uri).text);
        assertFalse(new File(dir, seed.keyForUri(uri) + ".tmp").exists());

        // Order 2: saveDraft paused in openTemp while deleteDraft blocks on uriLock -> delete wins cleanly.
        CountDownLatch inSave = new CountDownLatch(1);
        CountDownLatch releaseSave = new CountDownLatch(1);
        FileStore.DraftStore gatedWriter = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                inSave.countDown();
                try {
                    assertTrue(releaseSave.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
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
        FileStore.DraftStore plainDeleter = new FileStore.DraftStore(dir);

        AtomicReference<Throwable> saveErr = new AtomicReference<>();
        Thread tSave2 = new Thread(() -> {
            try {
                gatedWriter.saveDraft(new FileStore.Draft(
                        uri, "del_recreate.txt", "b", 1L, 1L, 300L, "before delete"));
            } catch (Throwable t) {
                saveErr.set(t);
            }
        });
        Thread tDel2 = new Thread(() -> plainDeleter.deleteDraft(uri));

        tSave2.start();
        assertTrue(inSave.await(5, TimeUnit.SECONDS));
        tDel2.start();
        awaitBlocked(tDel2);
        releaseSave.countDown();
        tSave2.join(5000);
        tDel2.join(5000);

        assertNull(saveErr.get());
        assertNull(seed.loadDraft(uri));
        assertEquals(0, seed.listDrafts().size());
        assertFalse(new File(dir, seed.keyForUri(uri) + ".tmp").exists());
    }

    @Test
    public void weakReferenceGcWhileOperationsActivePreservesLockSynchronization() throws Exception {
        File dir = temp.newFolder("weak_ref_active");
        String uri = "content://example/doc/weak_lock.txt";

        CountDownLatch holderEntered = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);
        AtomicReference<Throwable> err1 = new AtomicReference<>();
        AtomicReference<Throwable> err2 = new AtomicReference<>();
        AtomicReference<Throwable> err3 = new AtomicReference<>();

        Thread t1 = new Thread(() -> {
            try {
                // Intentionally drop local DraftStore reference once saveDraft is executing.
                new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
                    @Override
                    public OutputStream openTemp(File tmp) throws IOException {
                        holderEntered.countDown();
                        try {
                            assertTrue(releaseHolder.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Interrupted", e);
                        }
                        return new FileOutputStream(tmp);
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
                })).saveDraft(new FileStore.Draft(uri, "weak_lock.txt", "b", 1L, 1L, 100L, "t1"));
            } catch (Throwable t) {
                err1.set(t);
            }
        });
        t1.start();
        assertTrue(holderEntered.await(5, TimeUnit.SECONDS));

        Thread t2 = new Thread(() -> {
            try {
                new FileStore.DraftStore(dir).saveDraft(
                        new FileStore.Draft(uri, "weak_lock.txt", "b", 1L, 1L, 200L, "t2"));
            } catch (Throwable t) {
                err2.set(t);
            }
        });
        t2.start();
        awaitBlocked(t2);

        // Request GC while active operations hold DirState and uriLock on their stacks/monitors.
        for (int i = 0; i < 3; i++) {
            System.gc();
            System.runFinalization();
        }

        // A third newly created DraftStore must still resolve to the same active DirState/uriLock.
        Thread t3 = new Thread(() -> {
            try {
                new FileStore.DraftStore(new File(dir, ".")).saveDraft(
                        new FileStore.Draft(uri, "weak_lock.txt", "b", 1L, 1L, 300L, "t3"));
            } catch (Throwable t) {
                err3.set(t);
            }
        });
        t3.start();
        awaitBlocked(t3);

        releaseHolder.countDown();
        t1.join(5000);
        t2.join(5000);
        t3.join(5000);

        assertNull(err1.get());
        assertNull(err2.get());
        assertNull(err3.get());
        FileStore.Draft finalDraft = new FileStore.DraftStore(dir).loadDraft(uri);
        assertNotNull(finalDraft);
        assertTrue("t2".equals(finalDraft.text) || "t3".equals(finalDraft.text));
        assertFalse(new File(dir, new FileStore.DraftStore(dir).keyForUri(uri) + ".tmp").exists());
    }

    @Test
    public void independentUrisAndDirectoriesDoNotSerializeOnReadsWritesDeletes()
            throws Exception {
        File dir1 = temp.newFolder("indep_dir1");
        File dir2 = temp.newFolder("indep_dir2");
        String uriA = "content://example/doc/slow_a.txt";
        String uriB = "content://example/doc/fast_b.txt";
        String uriC = "content://example/doc/fast_c.txt";
        String uriD = "content://example/doc/dir2_d.txt";

        FileStore.DraftStore peerDir1 = new FileStore.DraftStore(dir1);
        peerDir1.saveDraft(new FileStore.Draft(uriC, "fast_c.txt", "b", 1L, 1L, 50L, "to delete"));
        FileStore.DraftStore peerDir2 = new FileStore.DraftStore(dir2);

        CountDownLatch slowEntered = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        AtomicReference<Throwable> slowErr = new AtomicReference<>();
        FileStore.DraftStore slowStore = new FileStore.DraftStore(dir1, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                slowEntered.countDown();
                try {
                    assertTrue(releaseSlow.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return new FileOutputStream(tmp);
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

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> slowFuture = pool.submit(() -> {
                try {
                    slowStore.saveDraft(new FileStore.Draft(
                            uriA, "slow_a.txt", "b", 1L, 1L, 100L, "slow A"));
                } catch (Throwable t) {
                    slowErr.set(t);
                }
            });
            assertTrue(slowEntered.await(5, TimeUnit.SECONDS));

            // While uriA is blocked in saveDraft on dir1, all operations on uriB, uriC, and dir2 complete immediately.
            Future<?> fastFuture = pool.submit(() -> {
                try {
                    peerDir1.saveDraft(new FileStore.Draft(
                            uriB, "fast_b.txt", "b", 1L, 1L, 200L, "fast B"));
                    assertEquals("fast B", peerDir1.loadDraft(uriB).text);
                    assertTrue(peerDir1.deleteDraftIfTextMatches(uriC, "to delete"));
                    peerDir2.saveDraft(new FileStore.Draft(
                            uriD, "dir2_d.txt", "b", 1L, 1L, 300L, "dir2 D"));
                    assertEquals("dir2 D", peerDir2.loadDraft(uriD).text);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            fastFuture.get(5, TimeUnit.SECONDS);

            releaseSlow.countDown();
            slowFuture.get(5, TimeUnit.SECONDS);
            assertNull(slowErr.get());
            assertEquals("slow A", peerDir1.loadDraft(uriA).text);
            assertEquals("fast B", peerDir1.loadDraft(uriB).text);
            assertNull(peerDir1.loadDraft(uriC));
            assertEquals("dir2 D", peerDir2.loadDraft(uriD).text);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void concurrentMixedStressDoesNotDeadlockOrCorruptAcrossInstances() throws Exception {
        File dir = temp.newFolder("mixed_stress");
        File sub = new File(dir, "sub");
        assertTrue(sub.mkdirs());
        File[] aliases = {dir, new File(dir, "."), new File(sub, "..")};
        String[] uris = {
                "content://example/doc/stress_0.txt",
                "content://example/doc/stress_1.txt",
                "content://example/doc/stress_2.txt"
        };

        int workers = 8;
        int roundsPerWorker = 40;
        CyclicBarrier barrier = new CyclicBarrier(workers);
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        AtomicInteger successfulWrites = new AtomicInteger();

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int w = 0; w < workers; w++) {
                final int workerId = w;
                futures.add(pool.submit(() -> {
                    try {
                        assertTrue(barrier.await(5, TimeUnit.SECONDS) >= 0);
                        for (int r = 0; r < roundsPerWorker; r++) {
                            File alias = aliases[(workerId + r) % aliases.length];
                            String uri = uris[(workerId + r) % uris.length];
                            int op = (workerId * 7 + r) % 6;
                            if (op == 0 || op == 1) {
                                String body = "w" + workerId + "_r" + r + "_عربي";
                                FileStore.DraftStore s = new FileStore.DraftStore(alias);
                                s.saveDraft(new FileStore.Draft(
                                        uri, "stress.txt", FileStore.sha256Hex("base"),
                                        10L, 4L, 1000L + r, body));
                                successfulWrites.incrementAndGet();
                            } else if (op == 2) {
                                FileStore.Draft loaded = new FileStore.DraftStore(alias).loadDraft(uri);
                                if (loaded != null) {
                                    assertEquals(uri, loaded.uri);
                                    assertTrue(loaded.text.startsWith("w"));
                                }
                            } else if (op == 3) {
                                List<FileStore.Draft> all = new FileStore.DraftStore(alias).listDrafts();
                                for (FileStore.Draft d : all) {
                                    assertNotNull(d.uri);
                                    assertTrue(d.text.startsWith("w"));
                                }
                            } else if (op == 4) {
                                FileStore.DraftStore s = new FileStore.DraftStore(alias);
                                FileStore.Draft current = s.loadDraft(uri);
                                if (current != null) {
                                    s.deleteDraftIfTextMatches(uri, current.text);
                                }
                            } else {
                                new FileStore.DraftStore(alias).deleteDraft(uri);
                            }
                        }
                    } catch (Exception e) {
                        throw new RuntimeException("Worker " + workerId + " failed", e);
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
            assertTrue(successfulWrites.get() > 0);

            FileStore.DraftStore verifier = new FileStore.DraftStore(dir);
            List<FileStore.Draft> finalList = verifier.listDrafts();
            for (FileStore.Draft d : finalList) {
                FileStore.Draft reloaded = verifier.loadDraft(d.uri);
                assertNotNull(reloaded);
                assertEquals(d.text, reloaded.text);
                assertEquals(d.savedAt, reloaded.savedAt);
            }
            File[] files = dir.listFiles();
            assertNotNull(files);
            for (File f : files) {
                assertFalse("No .tmp files should remain after stress completion",
                        f.getName().endsWith(".tmp"));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void emptySourceAndIdenticalContentWithChangedMetadataAreClassifiedSafely() {
        String emptySha = FileStore.sha256Hex("");
        FileStore.Draft nonEmptyDraftFromEmpty = new FileStore.Draft(
                "content://example/doc/empty.txt", "empty.txt", emptySha, 100L, 0L, 200L, "new note");
        FileStore.Draft nonEmptyDraftFromOther = new FileStore.Draft(
                "content://example/doc/empty.txt", "empty.txt", FileStore.sha256Hex("prev"), 100L, 4L, 200L, "new note");
        FileStore.Draft emptyDraftFromEmpty = new FileStore.Draft(
                "content://example/doc/empty.txt", "empty.txt", emptySha, 100L, 0L, 200L, "");

        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(nonEmptyDraftFromEmpty, "", 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(nonEmptyDraftFromOther, "", 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(emptyDraftFromEmpty, "", 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.SOURCE_UNAVAILABLE,
                FileStore.DraftStore.evaluateRecovery(nonEmptyDraftFromEmpty, "", -1L, false).action);

        // Identical text with modified timestamp and mismatched baseSha256 is ALREADY_SYNCED unless truncated.
        FileStore.Draft syncedDiffMeta = new FileStore.Draft(
                "content://example/doc/same.txt", "same.txt", FileStore.sha256Hex("older"), 10L, 5L, 200L, "same");
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(syncedDiffMeta, "same", 999L, true, false).action);
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(syncedDiffMeta, "same", 999L, true, true).action);

        // externalNewer exact boundary conditions.
        assertFalse(FileStore.DraftStore.evaluateRecovery(syncedDiffMeta, "other", 200L, true).externalNewer);
        assertFalse(FileStore.DraftStore.evaluateRecovery(syncedDiffMeta, "other", 0L, true).externalNewer);
        assertFalse(FileStore.DraftStore.evaluateRecovery(syncedDiffMeta, "other", -1L, true).externalNewer);
        assertTrue(FileStore.DraftStore.evaluateRecovery(syncedDiffMeta, "other", 201L, true).externalNewer);
        FileStore.Draft zeroSavedAt = new FileStore.Draft(
                "content://example/doc/same.txt", "same.txt", "", 10L, 5L, 0L, "same");
        assertFalse(FileStore.DraftStore.evaluateRecovery(zeroSavedAt, "other", 500L, true).externalNewer);
    }

    @Test
    public void postClassificationExternalChangeDeletionAndRestorationTransitions()
            throws Exception {
        File dir = temp.newFolder("post_classification_transitions");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/lifecycle_eval.txt";

        store.saveDraft(new FileStore.Draft(
                uri, "lifecycle_eval.txt", FileStore.sha256Hex("v0"), 100L, 2L, 200L, "draft v1"));
        FileStore.Draft draft = store.loadDraft(uri);
        assertNotNull(draft);

        // 1. Clean baseline before restore.
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(draft, "v0", 100L, true).action);

        // 2. External modification happens after initial classification before restore.
        FileStore.RecoveryEvaluation afterExternalEdit = FileStore.DraftStore.evaluateRecovery(
                store.loadDraft(uri), "external edit", 300L, true);
        assertEquals(FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, afterExternalEdit.action);
        assertTrue(afterExternalEdit.externalNewer);
        assertEquals("draft v1", afterExternalEdit.draft.text);

        // 3. Source deleted/unreadable after classification -> SOURCE_UNAVAILABLE, draft preserved.
        FileStore.RecoveryEvaluation afterDelete = FileStore.DraftStore.evaluateRecovery(
                store.loadDraft(uri), null, -1L, false);
        assertEquals(FileStore.RecoveryAction.SOURCE_UNAVAILABLE, afterDelete.action);
        assertEquals("draft v1", afterDelete.draft.text);

        // 4. Source becomes available again -> clean, conflict, or synced depending on restored file content.
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "v0", 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "other", 150L, true).action);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(uri), "draft v1", 350L, true).action);
    }

    @Test
    public void invalidUriOversizedHeaderAndBadUriHexAreHandledSafely() throws Exception {
        File dir = temp.newFolder("invalid_uri_header");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        try {
            store.saveDraft(new FileStore.Draft(null, "a.txt", "s", 1L, 1L, 10L, "x"));
            fail("Expected IOException for null URI");
        } catch (IOException expected) {
            // Expected.
        }
        try {
            store.saveDraft(new FileStore.Draft("", "a.txt", "s", 1L, 1L, 10L, "x"));
            fail("Expected IOException for empty URI");
        } catch (IOException expected) {
            // Expected.
        }
        assertNull(store.loadDraft(null));
        assertNull(store.loadDraft(""));
        store.deleteDraft(null);
        store.deleteDraft("");
        assertFalse(store.deleteDraftIfTextMatches(null, "x"));
        assertFalse(store.deleteDraftIfTextMatches("", "x"));

        // URI containing newline and Arabic round-trips cleanly via hex encoding.
        String trickyUri = "content://example/doc/line1\nملاحظة.txt";
        store.saveDraft(new FileStore.Draft(
                trickyUri, "name\nline2.txt", FileStore.sha256Hex("b"), 1L, 1L, 50L, "body"));
        FileStore.Draft loadedTricky = store.loadDraft(trickyUri);
        assertNotNull(loadedTricky);
        assertEquals(trickyUri, loadedTricky.uri);
        assertEquals("name\nline2.txt", loadedTricky.displayName);

        // Oversized header (> 16 KB) and empty uri= field are rejected safely.
        String longUri = "content://example/doc/" + "u".repeat(9000);
        store.saveDraft(new FileStore.Draft(longUri, "long.txt", "s", 1L, 1L, 60L, "ignored"));
        assertNull(store.loadDraft(longUri));

        String emptyUriTarget = "content://example/doc/empty_header_uri.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(emptyUriTarget))) {
            out.write("TXTMEDRAFT1\nuri=\n---\nbody".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(emptyUriTarget));

        String badHexTarget = "content://example/doc/bad_hex_uri.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(badHexTarget))) {
            out.write("TXTMEDRAFT1\nuri=zz\n---\nbody".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badHexTarget));

        List<FileStore.Draft> discovered = store.listDrafts();
        assertEquals(1, discovered.size());
        assertEquals(trickyUri, discovered.get(0).uri);
    }

    @Test
    public void safSaveSuccessWithCleanupFailureRetainsDraftForIdempotentRetry() throws Exception {
        File dir = temp.newFolder("cleanup_retry");
        String uri = "content://example/doc/retry_cleanup.txt";
        AtomicBoolean failDelete = new AtomicBoolean(true);

        FileStore.DraftStore store = new FileStore.DraftStore(dir, delegatingOps(new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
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
                return !failDelete.get() && file.delete();
            }
        }));

        store.saveDraft(new FileStore.Draft(
                uri, "retry_cleanup.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "synced text"));

        // SAF write succeeded, but first cleanup attempt failed to unlink .draft.
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, Runnable::run);
        coordinator.onSyncSaveSuccess(uri, "synced text");
        assertNotNull(store.loadDraft(uri));
        assertFalse(store.deleteDraftIfTextMatches(uri, "synced text"));

        // Re-evaluation after restart against synced source classifies ALREADY_SYNCED and retries cleanly.
        failDelete.set(false);
        FileStore.Draft recovered = store.loadDraft(uri);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(recovered, "synced text", 200L, true).action);
        assertTrue(store.deleteDraftIfTextMatches(uri, "synced text"));
        assertNull(store.loadDraft(uri));

        // Repeated cleanup retries are idempotent no-ops.
        assertFalse(store.deleteDraftIfTextMatches(uri, "synced text"));
        coordinator.deleteSync(uri);
        store.deleteDraft(uri);
    }

    @Test
    public void saveCopySuccessDeletesDraftAndBlocksStaleAsyncWhileFailureRetainsDraft()
            throws Exception {
        File dir = temp.newFolder("save_copy_flow");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String oldUri = "content://example/doc/unavailable.txt";
        String otherUri = "content://example/doc/other_pending.txt";

        FileStore.Draft original = new FileStore.Draft(
                oldUri, "unavailable.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "unsaved copy text");
        FileStore.Draft other = new FileStore.Draft(
                otherUri, "other_pending.txt", FileStore.sha256Hex("other"), 20L, 5L, 200L, "keep me");
        store.saveDraft(original);
        store.saveDraft(other);

        // 1. Failed Save Copy leaves original draft untouched and still SOURCE_UNAVAILABLE.
        assertEquals(
                FileStore.RecoveryAction.SOURCE_UNAVAILABLE,
                FileStore.DraftStore.evaluateRecovery(store.loadDraft(oldUri), null, -1L, false).action);
        assertEquals("unsaved copy text", store.loadDraft(oldUri).text);

        // 2. Successful Save Copy deletes via coordinator.deleteSync and blocks any stale async write.
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch asyncEntered = new CountDownLatch(1);
        CountDownLatch releaseAsync = new CountDownLatch(1);
        AtomicReference<Future<?>> asyncFuture = new AtomicReference<>();
        try {
            EditorActivity.DraftCoordinator coordinator = new EditorActivity.DraftCoordinator(
                    store,
                    command -> asyncFuture.set(worker.submit(() -> {
                        asyncEntered.countDown();
                        try {
                            assertTrue(releaseAsync.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted waiting for barrier");
                        }
                        command.run();
                    })));
            coordinator.saveAsync(original);
            assertTrue(asyncEntered.await(5, TimeUnit.SECONDS));

            coordinator.deleteSync(oldUri);
            assertNull(store.loadDraft(oldUri));

            releaseAsync.countDown();
            asyncFuture.get().get(5, TimeUnit.SECONDS);

            assertNull(store.loadDraft(oldUri));
            assertEquals("keep me", store.loadDraft(otherUri).text);
            assertEquals(1, store.listDrafts().size());
        } finally {
            worker.shutdownNow();
        }
    }

    private static String toHexUtf8(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    @Test
    public void malformedAndTruncatedUtf8BytesInDraftAreRejectedNeverRestoredAsClean()
            throws Exception {
        File dir = temp.newFolder("strict_utf8_drafts");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String validUri = "content://example/doc/valid_preserved.txt";
        String badBodyUri = "content://example/doc/bad_body_utf8.txt";
        String truncatedUtf8Uri = "content://example/doc/truncated_utf8.txt";
        String badNameHexUtf8Uri = "content://example/doc/bad_name_utf8.txt";
        String badHeaderByteUri = "content://example/doc/bad_header_raw.txt";
        String badUriUtf8 = "content://example/doc/\uFFFD_bad_uri.txt";

        // Valid draft containing a legitimate U+FFFD character (e.g. from an imported non-UTF-8 file)
        // encodes as valid UTF-8 (EF BF BD) and remains readable alongside corrupted drafts.
        String baseText = "clean original \uFFFD";
        store.saveDraft(new FileStore.Draft(
                validUri, "valid.txt", FileStore.sha256Hex(baseText), 10L, 17L, 100L,
                "edited \uFFFD text"));

        String cleanSource = "hello world";
        byte[] headerWithCleanSha = ("TXTMEDRAFT1\n"
                + "uri=" + toHexUtf8(badBodyUri) + "\n"
                + "name=" + toHexUtf8("bad.txt") + "\n"
                + "baseSha256=" + FileStore.sha256Hex(cleanSource) + "\n"
                + "baseModified=10\n"
                + "baseSize=11\n"
                + "savedAt=200\n"
                + "---\n").getBytes(StandardCharsets.UTF_8);

        // 1. Malformed UTF-8 bytes in body (0xFF 0xFE 0x80) must NOT become '\uFFFD' RESTORE_CLEAN.
        try (FileOutputStream out = new FileOutputStream(store.draftFile(badBodyUri))) {
            out.write(headerWithCleanSha);
            out.write(new byte[]{'h', 'e', 'l', 'l', 'o', (byte) 0xFF, (byte) 0xFE, (byte) 0x80});
        }
        FileStore.Draft badBody = store.loadDraft(badBodyUri);
        assertNull(badBody);
        assertEquals(
                FileStore.RecoveryAction.NONE,
                FileStore.DraftStore.evaluateRecovery(badBody, cleanSource, 10L, true).action);

        // 2. Truncated 4-byte emoji UTF-8 sequence [F0 9F 98] at EOF must be rejected cleanly.
        try (FileOutputStream out = new FileOutputStream(store.draftFile(truncatedUtf8Uri))) {
            out.write(("TXTMEDRAFT1\nuri=" + toHexUtf8(truncatedUtf8Uri)
                    + "\nbaseSha256=" + FileStore.sha256Hex(cleanSource)
                    + "\n---\n").getBytes(StandardCharsets.UTF_8));
            out.write(new byte[]{'o', 'k', ' ', (byte) 0xF0, (byte) 0x9F, (byte) 0x98});
        }
        assertNull(store.loadDraft(truncatedUtf8Uri));

        // 3. Invalid UTF-8 bytes inside hex-encoded name=, raw header bytes, and hex-encoded uri=.
        try (FileOutputStream out = new FileOutputStream(store.draftFile(badNameHexUtf8Uri))) {
            out.write(("TXTMEDRAFT1\nuri=" + toHexUtf8(badNameHexUtf8Uri)
                    + "\nname=c328\n---\nbody").getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badNameHexUtf8Uri));

        try (FileOutputStream out = new FileOutputStream(store.draftFile(badHeaderByteUri))) {
            out.write(("TXTMEDRAFT1\nuri=" + toHexUtf8(badHeaderByteUri)
                    + "\nextra=").getBytes(StandardCharsets.UTF_8));
            out.write(new byte[]{(byte) 0xFF, '\n'});
            out.write("---\nbody".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badHeaderByteUri));

        try (FileOutputStream out = new FileOutputStream(
                new File(dir, FileStore.sha256Hex("ff") + ".draft"))) {
            out.write("TXTMEDRAFT1\nuri=ff\n---\nbody".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badUriUtf8));

        // Unrelated valid draft with encoded U+FFFD remains recoverable and untouched.
        List<FileStore.Draft> discovered = store.listDrafts();
        assertEquals(1, discovered.size());
        assertEquals(validUri, discovered.get(0).uri);
        assertEquals("edited \uFFFD text", discovered.get(0).text);
        assertNotNull(store.loadDraft(validUri));
    }

    @Test
    public void headerBoundaryAtAndBeyondMaxHeaderBytesAndLineOrderingAreEnforced()
            throws Exception {
        File dir = temp.newFolder("header_bounds");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String exactUri = "content://example/doc/exact_header.txt";
        String overUri = "content://example/doc/over_header.txt";
        String badMagicUri = "content://example/doc/bad_magic.txt";
        String crlfUri = "content://example/doc/crlf_header.txt";
        String noUriKeyTarget = "content://example/doc/no_uri_key.txt";

        // Build header ending at exactly MAX_HEADER_BYTES (16,384 bytes) including "---\n".
        String exactPrefix = "TXTMEDRAFT1\nuri=" + toHexUtf8(exactUri) + "\npad=";
        String exactSuffix = "\n---\n";
        int padLenExact = FileStore.DraftStore.MAX_HEADER_BYTES
                - exactPrefix.length() - exactSuffix.length();
        assertTrue(padLenExact > 0);
        String exactHeader = exactPrefix + "a".repeat(padLenExact) + exactSuffix;
        assertEquals(FileStore.DraftStore.MAX_HEADER_BYTES,
                exactHeader.getBytes(StandardCharsets.UTF_8).length);
        try (FileOutputStream out = new FileOutputStream(store.draftFile(exactUri))) {
            out.write(exactHeader.getBytes(StandardCharsets.UTF_8));
            out.write("exact boundary body".getBytes(StandardCharsets.UTF_8));
        }
        FileStore.Draft loadedExact = store.loadDraft(exactUri);
        assertNotNull(loadedExact);
        assertEquals("exact boundary body", loadedExact.text);

        // One byte over MAX_HEADER_BYTES (16,385 bytes) must be rejected cleanly.
        String overPrefix = "TXTMEDRAFT1\nuri=" + toHexUtf8(overUri) + "\npad=";
        int padLenOver = (FileStore.DraftStore.MAX_HEADER_BYTES + 1)
                - overPrefix.length() - exactSuffix.length();
        String overHeader = overPrefix + "b".repeat(padLenOver) + exactSuffix;
        assertEquals(FileStore.DraftStore.MAX_HEADER_BYTES + 1,
                overHeader.getBytes(StandardCharsets.UTF_8).length);
        try (FileOutputStream out = new FileOutputStream(store.draftFile(overUri))) {
            out.write(overHeader.getBytes(StandardCharsets.UTF_8));
            out.write("should not parse".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(overUri));

        // Truncated magic, incomplete TXTMEDRAFT2 (missing bodyBytes/bodySha256), CRLF header, and missing uri= key.
        try (FileOutputStream out = new FileOutputStream(store.draftFile(badMagicUri))) {
            out.write(("TXTMEDRAFT2\nuri=" + toHexUtf8(badMagicUri) + "\n---\nbody")
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badMagicUri));

        try (FileOutputStream out = new FileOutputStream(store.draftFile(badMagicUri))) {
            out.write("TXTMEDRAF".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badMagicUri));

        try (FileOutputStream out = new FileOutputStream(store.draftFile(crlfUri))) {
            out.write(("TXTMEDRAFT1\r\nuri=" + toHexUtf8(crlfUri) + "\r\n---\r\nbody")
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(crlfUri));

        try (FileOutputStream out = new FileOutputStream(store.draftFile(noUriKeyTarget))) {
            out.write("TXTMEDRAFT1\nname=61\n---\nbody".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(noUriKeyTarget));

        List<FileStore.Draft> validOnly = store.listDrafts();
        assertEquals(1, validOnly.size());
        assertEquals(exactUri, validOnly.get(0).uri);
    }

    @Test
    public void duplicateConflictingMetadataExtremeNumbersAndLegacyCompatibility()
            throws Exception {
        File dir = temp.newFolder("dup_meta_extreme");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        // 1. Valid TXTMEDRAFT1 draft with unknown future key, reordered keys, huge baseSize, and Long.MAX_VALUE savedAt.
        String legacyUri = "content://example/doc/legacy_reordered.txt";
        String legacyBody = "small body";
        String baseText = "original";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(legacyUri))) {
            String raw = "TXTMEDRAFT1\n"
                    + "savedAt=" + Long.MAX_VALUE + "\n"
                    + "futureOptionalField=some_value\n"
                    + "baseSize=" + Long.MAX_VALUE + "\n"
                    + "baseModified=-500\n"
                    + "baseSha256=" + FileStore.sha256Hex(baseText) + "\n"
                    + "name=" + toHexUtf8("legacy.txt") + "\n"
                    + "uri=" + toHexUtf8(legacyUri) + "\n"
                    + "---\n"
                    + legacyBody;
            out.write(raw.getBytes(StandardCharsets.UTF_8));
        }
        FileStore.Draft legacy = store.loadDraft(legacyUri);
        assertNotNull(legacy);
        assertEquals(legacyUri, legacy.uri);
        assertEquals("legacy.txt", legacy.displayName);
        assertEquals(Long.MAX_VALUE, legacy.baseSize);
        assertEquals(-500L, legacy.baseModified);
        assertEquals(Long.MAX_VALUE, legacy.savedAt);
        assertEquals(legacyBody, legacy.text);
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(legacy, baseText, -500L, true).action);
        // Comparing external modified against Long.MAX_VALUE savedAt must not overflow or misreport newer.
        FileStore.RecoveryEvaluation conflictEval = FileStore.DraftStore.evaluateRecovery(
                legacy, "changed elsewhere", 9999999L, true);
        assertEquals(FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, conflictEval.action);
        assertFalse(conflictEval.externalNewer);

        // 2. Integer overflow in long fields falls back safely without throwing or allocating memory.
        String overflowUri = "content://example/doc/overflow_nums.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(overflowUri))) {
            String raw = "TXTMEDRAFT1\n"
                    + "uri=" + toHexUtf8(overflowUri) + "\n"
                    + "baseSize=99999999999999999999999999999\n"
                    + "baseModified=-99999999999999999999999999999\n"
                    + "savedAt=99999999999999999999999999999\n"
                    + "---\n"
                    + "ok";
            out.write(raw.getBytes(StandardCharsets.UTF_8));
        }
        FileStore.Draft overflow = store.loadDraft(overflowUri);
        assertNotNull(overflow);
        assertEquals(-1L, overflow.baseSize);
        assertEquals(-1L, overflow.baseModified);
        assertEquals(0L, overflow.savedAt);
        assertEquals("ok", overflow.text);

        // 3. Invalid uri= followed by valid uri=, duplicate baseSha256=, and corrupted baseSha256.
        String badThenGoodUri = "content://example/doc/bad_then_good_uri.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(badThenGoodUri))) {
            out.write(("TXTMEDRAFT1\nuri=zz\nuri=" + toHexUtf8(badThenGoodUri) + "\n---\nbody")
                    .getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(badThenGoodUri));

        String dupShaUri = "content://example/doc/dup_sha.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(dupShaUri))) {
            out.write(("TXTMEDRAFT1\nuri=" + toHexUtf8(dupShaUri)
                    + "\nbaseSha256=tampered\nbaseSha256=" + FileStore.sha256Hex(baseText)
                    + "\n---\nbody").getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(dupShaUri));

        String corruptShaUri = "content://example/doc/corrupt_sha.txt";
        store.saveDraft(new FileStore.Draft(
                corruptShaUri, "corrupt_sha.txt", "not_a_real_sha256", 10L, 2L, 50L, "edited"));
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(
                        store.loadDraft(corruptShaUri), baseText, 10L, true).action);
    }

    @Test
    public void oversizedDraftAndMassiveInvalidHeaderFilesAreRejectedBoundedlyWithoutAffectingValidDrafts()
            throws Exception {
        File dir = temp.newFolder("oversized_bounds");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        // 1. Valid draft slightly above MAX_EDITABLE_BYTES (e.g. 5 MiB + edits) must remain recoverable.
        String editablePlusUri = "content://example/doc/five_mb_plus_edit.txt";
        byte[] fiveMbPlusBytes = new byte[(int) FileStore.MAX_EDITABLE_BYTES + 128];
        java.util.Arrays.fill(fiveMbPlusBytes, (byte) 'a');
        String fiveMbPlusText = new String(fiveMbPlusBytes, StandardCharsets.UTF_8);
        store.saveDraft(new FileStore.Draft(
                editablePlusUri, "large_ok.txt", "sha_ok", 100L, FileStore.MAX_EDITABLE_BYTES,
                300L, fiveMbPlusText));
        FileStore.Draft recoveredLarge = store.loadDraft(editablePlusUri);
        assertNotNull(recoveredLarge);
        assertEquals(fiveMbPlusText.length(), recoveredLarge.text.length());

        // 2. Draft exceeding MAX_DRAFT_BYTES (16 MiB + 1 byte) must be rejected without crashing or losing valid drafts.
        String tooHugeUri = "content://example/doc/too_huge_draft.txt";
        File tooHugeFile = store.draftFile(tooHugeUri);
        try (RandomAccessFile raf = new RandomAccessFile(tooHugeFile, "rw")) {
            raf.write(("TXTMEDRAFT1\nuri=" + toHexUtf8(tooHugeUri) + "\n---\n")
                    .getBytes(StandardCharsets.UTF_8));
            raf.setLength(FileStore.DraftStore.MAX_DRAFT_BYTES + 1L);
        }
        assertNull(store.loadDraft(tooHugeUri));

        // 3. Huge invalid-magic file (> 16 MiB) and 64 KB invalid-header file are rejected cleanly.
        String hugeBadMagicUri = "content://example/doc/huge_bad_magic.txt";
        try (RandomAccessFile raf = new RandomAccessFile(store.draftFile(hugeBadMagicUri), "rw")) {
            raf.write("BAD_MAGIC_HEADER\n".getBytes(StandardCharsets.UTF_8));
            raf.setLength(64L * 1024L * 1024L);
        }
        assertNull(store.loadDraft(hugeBadMagicUri));

        String longUnterminatedUri = "content://example/doc/long_unterminated.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(longUnterminatedUri))) {
            out.write(("TXTMEDRAFT1\nuri=" + toHexUtf8(longUnterminatedUri) + "\nno_end=")
                    .getBytes(StandardCharsets.UTF_8));
            out.write("x".repeat(32 * 1024).getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(longUnterminatedUri));

        // 4. Directory spoofing a .draft filename fails gracefully without crashing listDrafts().
        String dirDraftUri = "content://example/doc/dir_as_draft.txt";
        assertTrue(store.draftFile(dirDraftUri).mkdir());
        assertNull(store.loadDraft(dirDraftUri));

        List<FileStore.Draft> valid = store.listDrafts();
        assertEquals(1, valid.size());
        assertEquals(editablePlusUri, valid.get(0).uri);
        assertEquals(fiveMbPlusText.length(), valid.get(0).text.length());
    }

    private static byte[] buildRawV2Bytes(
            String uri, String name, String baseSha256, long baseModified,
            long baseSize, long savedAt, byte[] bodyBytes) {
        return buildRawV2BytesWithOverrides(
                uri, name, baseSha256, baseModified, baseSize, savedAt,
                String.valueOf(bodyBytes.length), sha256HexBytes(bodyBytes), bodyBytes);
    }

    private static byte[] buildRawV2BytesWithOverrides(
            String uri, String name, String baseSha256, long baseModified,
            long baseSize, long savedAt, String bodyBytesField,
            String bodyShaField, byte[] bodyBytes) {
        StringBuilder sb = new StringBuilder();
        sb.append("TXTMEDRAFT2\n")
                .append("uri=").append(toHexUtf8(uri)).append('\n')
                .append("name=").append(toHexUtf8(name)).append('\n')
                .append("baseSha256=").append(baseSha256).append('\n')
                .append("baseModified=").append(baseModified).append('\n')
                .append("baseSize=").append(baseSize).append('\n')
                .append("savedAt=").append(savedAt).append('\n');
        if (bodyBytesField != null) {
            sb.append("bodyBytes=").append(bodyBytesField).append('\n');
        }
        if (bodyShaField != null) {
            sb.append("bodySha256=").append(bodyShaField).append('\n');
        }
        sb.append("---\n");
        byte[] head = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] all = new byte[head.length + bodyBytes.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(bodyBytes, 0, all, head.length, bodyBytes.length);
        return all;
    }

    private static byte[] buildRawV1Bytes(
            String uri, String name, String baseSha256, long baseModified,
            long baseSize, long savedAt, String text) {
        String raw = "TXTMEDRAFT1\n"
                + "uri=" + toHexUtf8(uri) + "\n"
                + "name=" + toHexUtf8(name) + "\n"
                + "baseSha256=" + baseSha256 + "\n"
                + "baseModified=" + baseModified + "\n"
                + "baseSize=" + baseSize + "\n"
                + "savedAt=" + savedAt + "\n"
                + "---\n"
                + text;
        return raw.getBytes(StandardCharsets.UTF_8);
    }

    private static String sha256HexBytes(byte[] bytes) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(bytes);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void v2SaveWritesTXTMEDRAFT2MagicExactBodyBytesAndLowercaseSha256() throws Exception {
        File dir = temp.newFolder("v2_format_wire");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_wire.txt";
        String body = "Hello مرحبا 🚀\nLine 2";
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);

        store.saveDraft(new FileStore.Draft(
                uri, "v2_wire.txt", FileStore.sha256Hex("base"), 10L, 4L, 500L, body));

        File f = store.draftFile(uri);
        byte[] raw = java.nio.file.Files.readAllBytes(f.toPath());
        String wire = new String(raw, StandardCharsets.UTF_8);
        assertTrue(wire.startsWith("TXTMEDRAFT2\n"));
        assertTrue(wire.contains("\nbodyBytes=" + bodyBytes.length + "\n"));
        assertTrue(wire.contains("\nbodySha256=" + FileStore.sha256Hex(body) + "\n"));
        assertTrue(wire.endsWith("\n---\n" + body));

        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertTrue(loaded.integrityVerified);
        assertEquals(body, loaded.text);
    }

    @Test
    public void v2RoundTripEmptyAsciiArabicEmojiBomAndEmbeddedDelimiter() throws Exception {
        File dir = temp.newFolder("v2_utf8_cases");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String[] texts = {
                "",
                "plain ascii 123",
                "\uFEFFمرحبا بالعالم\nسطر ثاني \uD83D\uDE80 \uFFFD",
                "before\n---\nafter\n---\nbodyBytes=999\nbodySha256=deadbeef"
        };
        for (int i = 0; i < texts.length; i++) {
            String uri = "content://example/doc/v2_case_" + i + ".txt";
            store.saveDraft(new FileStore.Draft(
                    uri, "case_" + i + ".txt", FileStore.sha256Hex("orig"), 1L, 4L, 100L + i, texts[i]));
            FileStore.Draft loaded = store.loadDraft(uri);
            assertNotNull(loaded);
            assertTrue(loaded.integrityVerified);
            assertEquals(texts[i], loaded.text);
        }
    }

    @Test
    public void v2RoundTripExactHeaderWindowBoundaryPaginatedAndFiveMbPlusDrafts() throws Exception {
        File dir = temp.newFolder("v2_boundaries_large");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        // 1. Exact 16,384-byte total TXTMEDRAFT2 file (headerRead == MAX_HEADER_BYTES and stream hits EOF at 0 extra bytes).
        String exactTotalUri = "content://example/doc/v2_exact_16k_total.txt";
        String dummyBody = "z";
        byte[] sampleHead = buildRawV2Bytes(
                exactTotalUri, "exact.txt", FileStore.sha256Hex("b"), 1L, 1L, 10L,
                dummyBody.getBytes(StandardCharsets.UTF_8));
        int headerOnlyLen = sampleHead.length - dummyBody.length();
        // Rebuild header with final bodyLen == MAX_HEADER_BYTES - headerLen (adjusting digit count if needed).
        int exactBodyLen = FileStore.DraftStore.MAX_HEADER_BYTES - headerOnlyLen;
        String exactBody = "x".repeat(exactBodyLen);
        byte[] exactRaw = buildRawV2Bytes(
                exactTotalUri, "exact.txt", FileStore.sha256Hex("b"), 1L, 1L, 10L,
                exactBody.getBytes(StandardCharsets.UTF_8));
        while (exactRaw.length != FileStore.DraftStore.MAX_HEADER_BYTES) {
            int delta = FileStore.DraftStore.MAX_HEADER_BYTES - exactRaw.length;
            exactBody = "x".repeat(exactBody.length() + delta);
            exactRaw = buildRawV2Bytes(
                    exactTotalUri, "exact.txt", FileStore.sha256Hex("b"), 1L, 1L, 10L,
                    exactBody.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(FileStore.DraftStore.MAX_HEADER_BYTES, exactRaw.length);
        try (FileOutputStream out = new FileOutputStream(store.draftFile(exactTotalUri))) {
            out.write(exactRaw);
        }
        FileStore.Draft loadedExact = store.loadDraft(exactTotalUri);
        assertNotNull(loadedExact);
        assertTrue(loadedExact.integrityVerified);
        assertEquals(exactBody, loadedExact.text);

        // 2. Paginated >256 KB draft + >5 MiB editable draft round-trip as verified TXTMEDRAFT2.
        String pagedUri = "content://example/doc/v2_paged.txt";
        String pagedBody = ("line_with_arabic_عربي_" + "k".repeat(EditorActivity.LARGE_PAGE_CHARS))
                .repeat(2);
        store.saveDraft(new FileStore.Draft(
                pagedUri, "paged.txt", FileStore.sha256Hex("base"), 2L, 4L, 20L, pagedBody));
        FileStore.Draft loadedPaged = store.loadDraft(pagedUri);
        assertNotNull(loadedPaged);
        assertTrue(loadedPaged.integrityVerified);
        assertEquals(pagedBody, loadedPaged.text);

        String fiveMbUri = "content://example/doc/v2_5mb_plus.txt";
        String fiveMbBody = "m".repeat((int) FileStore.MAX_EDITABLE_BYTES + 256);
        store.saveDraft(new FileStore.Draft(
                fiveMbUri, "five_mb.txt", FileStore.sha256Hex("orig"), 3L,
                FileStore.MAX_EDITABLE_BYTES, 30L, fiveMbBody));
        FileStore.Draft loadedFiveMb = store.loadDraft(fiveMbUri);
        assertNotNull(loadedFiveMb);
        assertTrue(loadedFiveMb.integrityVerified);
        assertEquals(fiveMbBody.length(), loadedFiveMb.text.length());
    }

    @Test
    public void v2HeaderKeyOrderToleranceAndUnknownOptionalHeaderKeys() throws Exception {
        File dir = temp.newFolder("v2_reordered_unknown");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_reordered.txt";
        String body = "reordered body محتوى";
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String raw = "TXTMEDRAFT2\n"
                + "futureMeta=ignored_value\n"
                + "bodySha256=" + sha256HexBytes(bodyBytes) + "\n"
                + "bodyBytes=" + bodyBytes.length + "\n"
                + "savedAt=777\n"
                + "uri=" + toHexUtf8(uri) + "\n"
                + "name=" + toHexUtf8("reordered.txt") + "\n"
                + "baseSha256=" + FileStore.sha256Hex("base") + "\n"
                + "baseModified=55\n"
                + "baseSize=4\n"
                + "---\n"
                + body;
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
            out.write(raw.getBytes(StandardCharsets.UTF_8));
        }
        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertTrue(loaded.integrityVerified);
        assertEquals("reordered.txt", loaded.displayName);
        assertEquals(777L, loaded.savedAt);
        assertEquals(body, loaded.text);
    }

    @Test
    public void v2ZeroByteBodyExplicitRoundTripAndRecovery() throws Exception {
        File dir = temp.newFolder("v2_empty_body");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_empty.txt";
        store.saveDraft(new FileStore.Draft(
                uri, "empty.txt", FileStore.sha256Hex("nonempty"), 10L, 8L, 100L, ""));

        byte[] wire = java.nio.file.Files.readAllBytes(store.draftFile(uri).toPath());
        String s = new String(wire, StandardCharsets.UTF_8);
        assertTrue(s.contains("\nbodyBytes=0\n"));
        assertTrue(s.contains("\nbodySha256=" + FileStore.sha256Hex("") + "\n"));

        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertTrue(loaded.integrityVerified);
        assertEquals("", loaded.text);
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(loaded, "nonempty", 10L, true).action);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(loaded, "", 20L, true).action);
    }

    @Test
    public void v2DraftNearSixteenMiBLimitStreamsAndVerifiesBoundedly() throws Exception {
        File dir = temp.newFolder("v2_near_16mb");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_near_16mb.txt";
        int bodyLen = 15 * 1024 * 1024 + 512 * 1024;
        byte[] fill = new byte[bodyLen];
        java.util.Arrays.fill(fill, (byte) 'q');
        String hugeBody = new String(fill, StandardCharsets.UTF_8);

        store.saveDraft(new FileStore.Draft(
                uri, "near16.txt", FileStore.sha256Hex("base"), 1L, 4L, 900L, hugeBody));
        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertTrue(loaded.integrityVerified);
        assertEquals(bodyLen, loaded.text.length());
    }

    @Test
    public void v2SingleByteAsciiValidUtf8MutationIsRejectedNeverRestoredClean() throws Exception {
        File dir = temp.newFolder("v2_single_byte_flip");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_flip.txt";
        String baseText = "original saf text";
        store.saveDraft(new FileStore.Draft(
                uri, "flip.txt", FileStore.sha256Hex(baseText), 10L, baseText.length(), 100L,
                "user edited text A"));

        File draftFile = store.draftFile(uri);
        byte[] raw = java.nio.file.Files.readAllBytes(draftFile.toPath());
        assertEquals((byte) 'A', raw[raw.length - 1]);
        raw[raw.length - 1] = (byte) 'B'; // Valid UTF-8 single-byte mutation, same byte length.
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(raw);
        }

        FileStore.Draft loaded = store.loadDraft(uri);
        assertNull(loaded);
        assertEquals(
                FileStore.RecoveryAction.NONE,
                FileStore.DraftStore.evaluateRecovery(loaded, baseText, 10L, true).action);
        assertTrue(store.listDrafts().isEmpty());
        assertTrue(draftFile.isFile()); // Corrupted .draft preserved untouched on disk.
    }

    @Test
    public void v2MultiByteArabicCodepointSubstitutionSameLengthIsRejected() throws Exception {
        File dir = temp.newFolder("v2_arabic_swap");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_arabic_swap.txt";
        String text = "مرحبا بكم في النص";
        store.saveDraft(new FileStore.Draft(
                uri, "ar.txt", FileStore.sha256Hex("orig"), 1L, 4L, 100L, text));

        File f = store.draftFile(uri);
        String wire = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        String mutated = wire.replace("مرحبا", "مرخبا"); // Same UTF-8 byte count (2-byte Arabic swap).
        assertEquals(wire.getBytes(StandardCharsets.UTF_8).length,
                mutated.getBytes(StandardCharsets.UTF_8).length);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(mutated.getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(uri));
        assertTrue(f.isFile());
    }

    @Test
    public void v2ValidUtf8TruncationAtCharAndNewlineBoundaryIsRejected() throws Exception {
        File dir = temp.newFolder("v2_valid_trunc");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_trunc.txt";
        store.saveDraft(new FileStore.Draft(
                uri, "trunc.txt", FileStore.sha256Hex("base"), 1L, 4L, 100L, "line1\nline2\nline3"));

        File f = store.draftFile(uri);
        byte[] raw = java.nio.file.Files.readAllBytes(f.toPath());
        byte[] truncated = java.util.Arrays.copyOf(raw, raw.length - "\nline3".length());
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(truncated);
        }
        assertNull(store.loadDraft(uri));
        assertTrue(f.isFile());
    }

    @Test
    public void v2ValidUtf8TrailingAppendAndNulByteAppendAreRejected() throws Exception {
        File dir = temp.newFolder("v2_append");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        String uriTextAppend = "content://example/doc/v2_append_text.txt";
        store.saveDraft(new FileStore.Draft(
                uriTextAppend, "a.txt", FileStore.sha256Hex("b"), 1L, 1L, 10L, "hello"));
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uriTextAppend), true)) {
            out.write(" appended".getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(uriTextAppend));

        String uriNulAppend = "content://example/doc/v2_append_nul.txt";
        store.saveDraft(new FileStore.Draft(
                uriNulAppend, "n.txt", FileStore.sha256Hex("b"), 1L, 1L, 10L, "hello"));
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uriNulAppend), true)) {
            out.write(0x00);
        }
        assertNull(store.loadDraft(uriNulAppend));
        assertFalse(store.deleteDraftIfTextMatches(uriNulAppend, "hello\u0000"));
        assertTrue(store.draftFile(uriNulAppend).isFile());
    }

    @Test
    public void v2EmptyBodySubstitutionAndEmptyHashTamperAreRejected() throws Exception {
        File dir = temp.newFolder("v2_empty_sub");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        String uriTruncToEmpty = "content://example/doc/v2_trunc_empty.txt";
        byte[] truncEmpty = buildRawV2BytesWithOverrides(
                uriTruncToEmpty, "t.txt", FileStore.sha256Hex("orig"), 1L, 4L, 10L,
                "5", FileStore.sha256Hex("hello"), new byte[0]);
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uriTruncToEmpty))) {
            out.write(truncEmpty);
        }
        assertNull(store.loadDraft(uriTruncToEmpty));
        assertFalse(store.deleteDraftIfTextMatches(uriTruncToEmpty, ""));
        assertTrue(store.draftFile(uriTruncToEmpty).isFile());

        String uriEmptyHash = "content://example/doc/v2_empty_hash.txt";
        byte[] emptyHash = buildRawV2BytesWithOverrides(
                uriEmptyHash, "e.txt", FileStore.sha256Hex("orig"), 1L, 4L, 10L,
                "5", FileStore.sha256Hex(""), "hello".getBytes(StandardCharsets.UTF_8));
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uriEmptyHash))) {
            out.write(emptyHash);
        }
        assertNull(store.loadDraft(uriEmptyHash));
    }

    @Test
    public void v2BodyLengthMismatchLargerOrSmallerThanActualBytesIsRejected() throws Exception {
        File dir = temp.newFolder("v2_len_mismatch");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        byte[] actual = "hello".getBytes(StandardCharsets.UTF_8);
        String actualSha = sha256HexBytes(actual);

        String smallerUri = "content://example/doc/v2_len_small.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(smallerUri))) {
            out.write(buildRawV2BytesWithOverrides(
                    smallerUri, "s.txt", "b", 1L, 1L, 10L, "4", actualSha, actual));
        }
        assertNull(store.loadDraft(smallerUri));

        String largerUri = "content://example/doc/v2_len_large.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(largerUri))) {
            out.write(buildRawV2BytesWithOverrides(
                    largerUri, "l.txt", "b", 1L, 1L, 10L, "6", actualSha, actual));
        }
        assertNull(store.loadDraft(largerUri));

        // Streaming path (>16 KB) with bodyBytes smaller/larger than actual stream length.
        byte[] bigActual = "x".repeat(20 * 1024).getBytes(StandardCharsets.UTF_8);
        String bigSha = sha256HexBytes(bigActual);
        String bigMismatchUri = "content://example/doc/v2_big_len_mismatch.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(bigMismatchUri))) {
            out.write(buildRawV2BytesWithOverrides(
                    bigMismatchUri, "big.txt", "b", 1L, 1L, 10L,
                    String.valueOf(bigActual.length - 1), bigSha, bigActual));
        }
        assertNull(store.loadDraft(bigMismatchUri));
    }

    @Test
    public void v2MissingMalformedUppercaseOrDuplicateBodySha256IsRejected() throws Exception {
        File dir = temp.newFolder("v2_bad_sha");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
        String goodSha = sha256HexBytes(body);
        String[] badShas = {
                null,
                "",
                goodSha.substring(0, 63),
                goodSha + "0",
                goodSha.substring(0, 63) + "g",
                goodSha.toUpperCase(java.util.Locale.ROOT)
        };
        for (int i = 0; i < badShas.length; i++) {
            String uri = "content://example/doc/v2_bad_sha_" + i + ".txt";
            try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
                out.write(buildRawV2BytesWithOverrides(
                        uri, "sha.txt", "b", 1L, 1L, 10L, "5", badShas[i], body));
            }
            assertNull("Expected rejection for badSha index " + i, store.loadDraft(uri));
        }

        // Duplicate bodySha256 key must be rejected even if both match.
        String dupUri = "content://example/doc/v2_dup_body_sha.txt";
        String dupRaw = "TXTMEDRAFT2\nuri=" + toHexUtf8(dupUri)
                + "\nbodyBytes=5\nbodySha256=" + goodSha
                + "\nbodySha256=" + goodSha + "\n---\nhello";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(dupUri))) {
            out.write(dupRaw.getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(dupUri));
    }

    @Test
    public void v2MissingNegativeNonNumericLeadingZeroOverflowOrDuplicateBodyBytesIsRejected()
            throws Exception {
        File dir = temp.newFolder("v2_bad_body_bytes");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
        String goodSha = sha256HexBytes(body);
        String[] badLengths = {
                null,
                "",
                "-1",
                "+5",
                "05",
                "00",
                "five",
                "999999999999999999999999",
                String.valueOf(FileStore.DraftStore.MAX_DRAFT_BYTES + 1L)
        };
        for (int i = 0; i < badLengths.length; i++) {
            String uri = "content://example/doc/v2_bad_len_" + i + ".txt";
            try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
                out.write(buildRawV2BytesWithOverrides(
                        uri, "len.txt", "b", 1L, 1L, 10L, badLengths[i], goodSha, body));
            }
            assertNull("Expected rejection for badLength index " + i, store.loadDraft(uri));
        }

        // Duplicate bodyBytes key must be rejected even if identical.
        String dupUri = "content://example/doc/v2_dup_body_bytes.txt";
        String dupRaw = "TXTMEDRAFT2\nuri=" + toHexUtf8(dupUri)
                + "\nbodyBytes=5\nbodyBytes=5\nbodySha256=" + goodSha + "\n---\nhello";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(dupUri))) {
            out.write(dupRaw.getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(dupUri));
    }

    @Test
    public void v2HeaderBodyDelimiterManipulationAndStrippedIntegrityDowngradeRejected()
            throws Exception {
        File dir = temp.newFolder("v2_boundary_downgrade");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        // 1. Corrupted "---x" header terminator followed by "---\n" inside the body itself.
        String shiftedUri = "content://example/doc/v2_shifted_delim.txt";
        String bodyWithDelim = "first line\n---\nsecond line";
        byte[] wire = buildRawV2Bytes(
                shiftedUri, "shift.txt", "b", 1L, 1L, 10L,
                bodyWithDelim.getBytes(StandardCharsets.UTF_8));
        String shifted = new String(wire, StandardCharsets.UTF_8).replace("\n---\nfirst", "\n---x\nfirst");
        try (FileOutputStream out = new FileOutputStream(store.draftFile(shiftedUri))) {
            out.write(shifted.getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(shiftedUri));

        // 2. Corrupt integrity key name ("bodySha255=") in TXTMEDRAFT2 cannot waive verification.
        String renamedKeyUri = "content://example/doc/v2_renamed_key.txt";
        String renamedWire = new String(buildRawV2Bytes(
                renamedKeyUri, "r.txt", "b", 1L, 1L, 10L,
                "payload".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)
                .replace("bodySha256=", "bodySha255=");
        try (FileOutputStream out = new FileOutputStream(store.draftFile(renamedKeyUri))) {
            out.write(renamedWire.getBytes(StandardCharsets.UTF_8));
        }
        assertNull(store.loadDraft(renamedKeyUri));
    }

    @Test
    public void v2MalformedRawUtf8BytesEvenWithMatchingSha256AreRejected() throws Exception {
        File dir = temp.newFolder("v2_bad_utf8_matched_sha");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/v2_bad_utf8.txt";
        byte[] invalidUtf8 = new byte[]{'a', 'b', (byte) 0xFF, (byte) 0xFE, (byte) 0x80};
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
            out.write(buildRawV2Bytes(uri, "badutf8.txt", FileStore.sha256Hex("base"),
                    1L, 4L, 10L, invalidUtf8));
        }
        assertNull(store.loadDraft(uri));
    }

    @Test
    public void v2FilenameHashMismatchAndOversizedFileWithValidHeaderAreRejected() throws Exception {
        File dir = temp.newFolder("v2_hash_and_oversized");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String realUri = "content://example/doc/v2_real.txt";
        String forgedUri = "content://example/doc/v2_forged.txt";

        store.saveDraft(new FileStore.Draft(
                realUri, "real.txt", FileStore.sha256Hex("b"), 1L, 1L, 10L, "real text"));
        byte[] realBytes = java.nio.file.Files.readAllBytes(store.draftFile(realUri).toPath());
        try (FileOutputStream out = new FileOutputStream(store.draftFile(forgedUri))) {
            out.write(realBytes);
        }
        assertNull(store.loadDraft(forgedUri));

        String hugeV2Uri = "content://example/doc/v2_huge_file.txt";
        File hugeFile = store.draftFile(hugeV2Uri);
        try (RandomAccessFile raf = new RandomAccessFile(hugeFile, "rw")) {
            raf.write(buildRawV2BytesWithOverrides(
                    hugeV2Uri, "huge.txt", "b", 1L, 1L, 10L,
                    String.valueOf(FileStore.DraftStore.MAX_DRAFT_BYTES),
                    FileStore.sha256Hex("a"), new byte[]{'a'}));
            raf.setLength(FileStore.DraftStore.MAX_DRAFT_BYTES + 1L);
        }
        assertNull(store.loadDraft(hugeV2Uri));

        List<FileStore.Draft> drafts = store.listDrafts();
        assertEquals(1, drafts.size());
        assertEquals(realUri, drafts.get(0).uri);
    }

    @Test
    public void legacyV1DraftLoadsWithIntegrityVerifiedFalseAndEvaluatesAllRecoveryStates()
            throws Exception {
        File dir = temp.newFolder("legacy_v1_states");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/legacy_states.txt";
        String base = "initial text";
        String draftText = "legacy edit عربي 🚀";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
            out.write(buildRawV1Bytes(
                    uri, "legacy_states.txt", FileStore.sha256Hex(base), 100L, base.length(),
                    200L, draftText));
        }
        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertFalse(loaded.integrityVerified);
        assertEquals(draftText, loaded.text);

        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(loaded, base, 100L, true).action);
        assertEquals(
                FileStore.RecoveryAction.CONFLICT_EXTERNAL_MODIFIED,
                FileStore.DraftStore.evaluateRecovery(loaded, "external", 300L, true).action);
        assertEquals(
                FileStore.RecoveryAction.ALREADY_SYNCED,
                FileStore.DraftStore.evaluateRecovery(loaded, draftText, 400L, true).action);
        assertEquals(
                FileStore.RecoveryAction.SOURCE_UNAVAILABLE,
                FileStore.DraftStore.evaluateRecovery(loaded, null, -1L, false).action);
    }

    @Test
    public void discoveryAndLoadNeverRewriteLegacyV1DraftOnDisk() throws Exception {
        File dir = temp.newFolder("legacy_v1_readonly_discovery");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/legacy_untouched.txt";
        byte[] originalWire = buildRawV1Bytes(
                uri, "untouched.txt", FileStore.sha256Hex("base"), 10L, 4L, 500L, "legacy body");
        File draftFile = store.draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(originalWire);
        }
        long fixedMtime = 1700000000000L;
        assertTrue(draftFile.setLastModified(fixedMtime));

        List<FileStore.Draft> listed = store.listDrafts();
        assertEquals(1, listed.size());
        assertFalse(listed.get(0).integrityVerified);
        FileStore.Draft loaded = store.loadDraft(uri);
        assertNotNull(loaded);
        assertFalse(loaded.integrityVerified);

        byte[] afterWire = java.nio.file.Files.readAllBytes(draftFile.toPath());
        assertTrue(java.util.Arrays.equals(originalWire, afterWire));
        assertEquals(fixedMtime, draftFile.lastModified());
    }

    @Test
    public void copyOnEditMigrationUpgradesV1ToV2OnlyOnSaveAndPreservesMetadata() throws Exception {
        File dir = temp.newFolder("legacy_v1_migrate");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/migrate_me.txt";
        String baseSha = FileStore.sha256Hex("original");
        File draftFile = store.draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(buildRawV1Bytes(uri, "migrate_me.txt", baseSha, 111L, 8L, 222L, "v1 edit"));
        }

        FileStore.Draft beforeSave = store.loadDraft(uri);
        assertNotNull(beforeSave);
        assertFalse(beforeSave.integrityVerified);

        // Saving edited content upgrades the file to TXTMEDRAFT2 while preserving base metadata.
        String newBody = "v2 migrated edit عربي";
        store.saveDraft(new FileStore.Draft(
                beforeSave.uri, beforeSave.displayName, beforeSave.baseSha256,
                beforeSave.baseModified, beforeSave.baseSize, 333L, newBody));

        String wire = new String(
                java.nio.file.Files.readAllBytes(draftFile.toPath()), StandardCharsets.UTF_8);
        assertTrue(wire.startsWith("TXTMEDRAFT2\n"));
        assertTrue(wire.contains("\nbodyBytes=" + newBody.getBytes(StandardCharsets.UTF_8).length + "\n"));
        assertTrue(wire.contains("\nbodySha256=" + FileStore.sha256Hex(newBody) + "\n"));

        FileStore.Draft afterSave = store.loadDraft(uri);
        assertNotNull(afterSave);
        assertTrue(afterSave.integrityVerified);
        assertEquals(uri, afterSave.uri);
        assertEquals("migrate_me.txt", afterSave.displayName);
        assertEquals(baseSha, afterSave.baseSha256);
        assertEquals(111L, afterSave.baseModified);
        assertEquals(8L, afterSave.baseSize);
        assertEquals(333L, afterSave.savedAt);
        assertEquals(newBody, afterSave.text);
    }

    @Test
    public void mixedLegacyV1ValidV2CorruptV2AndUnknownV3CoexistSafelyInListDrafts()
            throws Exception {
        File dir = temp.newFolder("mixed_versions");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        String v1Uri = "content://example/doc/mix_v1.txt";
        String v2Uri = "content://example/doc/mix_v2.txt";
        String badV2Uri = "content://example/doc/mix_bad_v2.txt";
        String v3Uri = "content://example/doc/mix_v3.txt";

        byte[] v1Raw = buildRawV1Bytes(v1Uri, "v1.txt", "s1", 1L, 1L, 100L, "legacy draft");
        try (FileOutputStream out = new FileOutputStream(store.draftFile(v1Uri))) {
            out.write(v1Raw);
        }
        store.saveDraft(new FileStore.Draft(v2Uri, "v2.txt", "s2", 2L, 1L, 200L, "v2 draft"));

        store.saveDraft(new FileStore.Draft(badV2Uri, "bad.txt", "s3", 3L, 1L, 300L, "good text"));
        File badV2File = store.draftFile(badV2Uri);
        byte[] badV2Raw = java.nio.file.Files.readAllBytes(badV2File.toPath());
        badV2Raw[badV2Raw.length - 1] = (byte) 'X';
        try (FileOutputStream out = new FileOutputStream(badV2File)) {
            out.write(badV2Raw);
        }

        File v3File = store.draftFile(v3Uri);
        byte[] v3Raw = ("TXTMEDRAFT3\nuri=" + toHexUtf8(v3Uri) + "\nsavedAt=400\n---\nfuture body")
                .getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(v3File)) {
            out.write(v3Raw);
        }

        List<FileStore.Draft> discovered = store.listDrafts();
        assertEquals(2, discovered.size());
        assertEquals(v2Uri, discovered.get(0).uri);
        assertTrue(discovered.get(0).integrityVerified);
        assertEquals(v1Uri, discovered.get(1).uri);
        assertFalse(discovered.get(1).integrityVerified);

        // Corrupt v2 and unknown v3 remain untouched on disk and return null on loadDraft.
        assertNull(store.loadDraft(badV2Uri));
        assertNull(store.loadDraft(v3Uri));
        assertTrue(java.util.Arrays.equals(
                badV2Raw, java.nio.file.Files.readAllBytes(badV2File.toPath())));
        assertTrue(java.util.Arrays.equals(
                v3Raw, java.nio.file.Files.readAllBytes(v3File.toPath())));
    }

    @Test
    public void v1CleanupMatchingSavedTextDeletesLegacyDraftWhileCorruptV2RemainsUntouched()
            throws Exception {
        File dir = temp.newFolder("cleanup_v1_and_corrupt_v2");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String v1Uri = "content://example/doc/clean_v1.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(v1Uri))) {
            out.write(buildRawV1Bytes(v1Uri, "v1.txt", "s", 1L, 1L, 100L, "v1 text"));
        }
        assertFalse(store.deleteDraftIfTextMatches(v1Uri, "different text"));
        assertNotNull(store.loadDraft(v1Uri));
        assertTrue(store.deleteDraftIfTextMatches(v1Uri, "v1 text"));
        assertNull(store.loadDraft(v1Uri));
        assertFalse(store.draftFile(v1Uri).exists());

        String corruptUri = "content://example/doc/corrupt_no_delete.txt";
        store.saveDraft(new FileStore.Draft(corruptUri, "c.txt", "s", 1L, 1L, 100L, "abc"));
        File corruptFile = store.draftFile(corruptUri);
        byte[] raw = java.nio.file.Files.readAllBytes(corruptFile.toPath());
        raw[raw.length - 1] = (byte) 'z';
        try (FileOutputStream out = new FileOutputStream(corruptFile)) {
            out.write(raw);
        }
        assertFalse(store.deleteDraftIfTextMatches(corruptUri, "abz"));
        assertFalse(store.deleteDraftIfTextMatches(corruptUri, "abc"));
        assertTrue(corruptFile.isFile());
    }

    @Test
    public void repeatedSavesAndMigrationFollowedByReeditKeepV2Valid() throws Exception {
        File dir = temp.newFolder("repeated_v1_to_v2");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/reedit.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
            out.write(buildRawV1Bytes(uri, "reedit.txt", "base", 10L, 4L, 10L, "legacy initial"));
        }

        String[] sequence = {"migrated first", "longer Arabic النص العربي 🎉", "", "final short"};
        for (int i = 0; i < sequence.length; i++) {
            store.saveDraft(new FileStore.Draft(
                    uri, "reedit.txt", "base", 10L, 4L, 20L + i, sequence[i]));
            FileStore.Draft d = store.loadDraft(uri);
            assertNotNull(d);
            assertTrue(d.integrityVerified);
            assertEquals(sequence[i], d.text);
        }
    }

    @Test
    public void legacyV1DraftRemainsUntouchedAcrossCanceledRecoveryCheck() throws Exception {
        File dir = temp.newFolder("canceled_recovery_v1");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/cancel_v1.txt";
        String base = "base content";
        byte[] wire = buildRawV1Bytes(
                uri, "cancel_v1.txt", FileStore.sha256Hex(base), 50L, base.length(), 100L,
                "drafted text");
        File file = store.draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(wire);
        }

        FileStore.Draft loaded = store.loadDraft(uri);
        FileStore.RecoveryEvaluation eval = FileStore.DraftStore.evaluateRecovery(
                loaded, base, 50L, true);
        assertEquals(FileStore.RecoveryAction.RESTORE_CLEAN, eval.action);
        // Simulate user opening editor and pressing Back / dismissing recovery prompt without saving.
        assertTrue(java.util.Arrays.equals(
                wire, java.nio.file.Files.readAllBytes(file.toPath())));
        assertFalse(store.loadDraft(uri).integrityVerified);
    }

    @Test
    public void faultInjectionMigrationOpenHeaderBodyAndFlushFailurePreserveLegacyV1()
            throws Exception {
        File dir = temp.newFolder("fault_mig_write_stages");
        String uri = "content://example/doc/fault_mig.txt";
        byte[] v1Wire = buildRawV1Bytes(
                uri, "fault_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L,
                "precious v1 text");
        File draftFile = new FileStore.DraftStore(dir).draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(v1Wire);
        }

        AtomicInteger stage = new AtomicInteger(0); // 0=openTemp, 1=header, 2=body, 3=flush
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                if (stage.get() == 0) {
                    throw new IOException("openTemp failure");
                }
                final FileOutputStream fos = new FileOutputStream(tmp);
                final AtomicInteger writes = new AtomicInteger();
                return new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        fos.write(b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        int call = writes.incrementAndGet();
                        if (stage.get() == 1 && call == 1) {
                            throw new IOException("header write failure");
                        }
                        if (stage.get() == 2 && call == 2) {
                            fos.write(b, off, Math.min(2, len));
                            throw new IOException("body write failure");
                        }
                        fos.write(b, off, len);
                    }

                    @Override
                    public void flush() throws IOException {
                        if (stage.get() == 3) {
                            throw new IOException("flush failure");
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

        for (int s = 0; s <= 3; s++) {
            stage.set(s);
            try {
                faulty.saveDraft(new FileStore.Draft(
                        uri, "fault_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L + s,
                        "failed v2 write"));
                fail("Expected IOException at stage " + s);
            } catch (IOException expected) {
                // Expected fault injection.
            }
            assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
            assertTrue(java.util.Arrays.equals(
                    v1Wire, java.nio.file.Files.readAllBytes(draftFile.toPath())));
            FileStore.Draft intact = faulty.loadDraft(uri);
            assertNotNull(intact);
            assertEquals("precious v1 text", intact.text);
        }
    }

    @Test
    public void faultInjectionMigrationSyncFailureAndRenameFailurePreserveLegacyV1()
            throws Exception {
        File dir = temp.newFolder("fault_mig_sync_rename");
        String uri = "content://example/doc/fault_sync_rename.txt";
        byte[] v1Wire = buildRawV1Bytes(
                uri, "sr.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "v1 intact");
        File draftFile = new FileStore.DraftStore(dir).draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(v1Wire);
        }

        AtomicInteger syncMode = new AtomicInteger(1); // 0=SyncFailed, 1=IOException
        AtomicInteger renameMode = new AtomicInteger(0); // 0=ok, 1=false, 2=RuntimeException
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) throws IOException {
                if (syncMode.get() == 0) {
                    throw new SyncFailedException("fsync unsupported");
                }
                if (syncMode.get() == 1) {
                    throw new IOException("hard sync error");
                }
            }

            @Override
            public boolean rename(File from, File to) {
                if (renameMode.get() == 1) {
                    return false;
                }
                if (renameMode.get() == 2) {
                    throw new SecurityException("injected rename exception");
                }
                return from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return file.delete();
            }
        });

        // 1. Hard IOException during sync preserves TXTMEDRAFT1.
        try {
            faulty.saveDraft(new FileStore.Draft(uri, "sr.txt", "b", 10L, 4L, 200L, "broken"));
            fail("Expected sync IOException");
        } catch (IOException expected) {
            // Expected.
        }
        assertTrue(java.util.Arrays.equals(
                v1Wire, java.nio.file.Files.readAllBytes(draftFile.toPath())));

        // 2. Rename returning false or throwing RuntimeException preserves TXTMEDRAFT1 and removes .tmp.
        syncMode.set(0);
        renameMode.set(1);
        try {
            faulty.saveDraft(new FileStore.Draft(uri, "sr.txt", "b", 10L, 4L, 300L, "broken2"));
            fail("Expected rename false IOException");
        } catch (IOException expected) {
            // Expected.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertTrue(java.util.Arrays.equals(
                v1Wire, java.nio.file.Files.readAllBytes(draftFile.toPath())));

        renameMode.set(2);
        try {
            faulty.saveDraft(new FileStore.Draft(uri, "sr.txt", "b", 10L, 4L, 400L, "broken3"));
            fail("Expected rename RuntimeException wrapped as IOException");
        } catch (IOException expected) {
            // Expected.
        }
        assertFalse(new File(dir, faulty.keyForUri(uri) + ".tmp").exists());
        assertTrue(java.util.Arrays.equals(
                v1Wire, java.nio.file.Files.readAllBytes(draftFile.toPath())));

        // 3. SyncFailedException with working rename completes TXTMEDRAFT1 -> TXTMEDRAFT2 upgrade.
        renameMode.set(0);
        faulty.saveDraft(new FileStore.Draft(
                uri, "sr.txt", FileStore.sha256Hex("base"), 10L, 4L, 500L, "v2 upgraded"));
        FileStore.Draft upgraded = faulty.loadDraft(uri);
        assertNotNull(upgraded);
        assertTrue(upgraded.integrityVerified);
        assertEquals("v2 upgraded", upgraded.text);
    }

    @Test
    public void faultInjectionDeleteTmpFailureDoesNotDestroyExistingV1AndPrunesLater()
            throws Exception {
        File dir = temp.newFolder("fault_mig_delete_tmp");
        String uri = "content://example/doc/delete_tmp_fail.txt";
        byte[] v1Wire = buildRawV1Bytes(uri, "dtf.txt", "b", 1L, 1L, 100L, "keep v1");
        File draftFile = new FileStore.DraftStore(dir).draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(v1Wire);
        }

        AtomicBoolean allowDelete = new AtomicBoolean(false);
        FileStore.DraftStore store = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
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
                return allowDelete.get() && file.delete();
            }
        });

        try {
            store.saveDraft(new FileStore.Draft(uri, "dtf.txt", "b", 1L, 1L, 200L, "failed v2"));
            fail("Expected rename failure");
        } catch (IOException expected) {
            // Expected.
        }
        File tmpFile = new File(dir, store.keyForUri(uri) + ".tmp");
        assertTrue(tmpFile.isFile());
        assertEquals("keep v1", store.loadDraft(uri).text);

        // Once delete recovers, listDrafts prunes inactive .tmp while preserving TXTMEDRAFT1.
        allowDelete.set(true);
        List<FileStore.Draft> drafts = store.listDrafts();
        assertEquals(1, drafts.size());
        assertEquals("keep v1", drafts.get(0).text);
        assertFalse(tmpFile.exists());
    }

    @Test
    public void concurrentMigrationAndReadersAcrossDraftStoreInstancesPreserveAtomicityAndActiveTmp()
            throws Exception {
        File dir = temp.newFolder("concurrent_mig_readers");
        String uri = "content://example/doc/concurrent_mig.txt";
        FileStore.DraftStore seed = new FileStore.DraftStore(dir);
        try (FileOutputStream out = new FileOutputStream(seed.draftFile(uri))) {
            out.write(buildRawV1Bytes(
                    uri, "cm.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L, "legacy v1"));
        }

        CountDownLatch tmpOpen = new CountDownLatch(1);
        CountDownLatch releaseWrite = new CountDownLatch(1);
        FileStore.DraftStore writerStore = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                final FileOutputStream fos = new FileOutputStream(tmp);
                tmpOpen.countDown();
                try {
                    assertTrue(releaseWrite.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
                return fos;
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
        FileStore.DraftStore readerStore = new FileStore.DraftStore(dir);

        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> writeFuture = workers.submit(() -> {
                try {
                    writerStore.saveDraft(new FileStore.Draft(
                            uri, "cm.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L,
                            "upgraded v2"));
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            assertTrue(tmpOpen.await(5, TimeUnit.SECONDS));

            // Concurrent listDrafts on a separate DraftStore instance must not prune active .tmp.
            List<FileStore.Draft> midList = readerStore.listDrafts();
            assertEquals(1, midList.size());
            assertEquals("legacy v1", midList.get(0).text);
            assertTrue(new File(dir, readerStore.keyForUri(uri) + ".tmp").isFile());

            releaseWrite.countDown();
            writeFuture.get(5, TimeUnit.SECONDS);

            FileStore.Draft after = readerStore.loadDraft(uri);
            assertNotNull(after);
            assertTrue(after.integrityVerified);
            assertEquals("upgraded v2", after.text);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    public void coordinatorStaleV1RestoreSaveCannotOverwriteNewerV2DraftOrSyncCleanup()
            throws Exception {
        File dir = temp.newFolder("coord_v1_v2_race");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/coord_mig.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
            out.write(buildRawV1Bytes(
                    uri, "coord_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 100L,
                    "restored v1"));
        }

        List<Runnable> queue = new ArrayList<>();
        EditorActivity.DraftCoordinator coordinator =
                new EditorActivity.DraftCoordinator(store, queue::add);

        // Stale async edit after restoring TXTMEDRAFT1, superseded by newer edit, then sync-saved.
        coordinator.saveAsync(new FileStore.Draft(
                uri, "coord_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 200L, "stale v2 edit"));
        coordinator.saveAsync(new FileStore.Draft(
                uri, "coord_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 300L, "newest v2 edit"));
        for (int i = queue.size() - 1; i >= 0; i--) {
            queue.get(i).run();
        }
        FileStore.Draft afterQueue = store.loadDraft(uri);
        assertNotNull(afterQueue);
        assertTrue(afterQueue.integrityVerified);
        assertEquals("newest v2 edit", afterQueue.text);

        // Queue another async write, then complete sync save first: stale write must NOT resurrect.
        queue.clear();
        coordinator.saveAsync(new FileStore.Draft(
                uri, "coord_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 400L, "resurrecting"));
        coordinator.onSyncSaveSuccess(uri, "newest v2 edit");
        for (Runnable r : queue) {
            r.run();
        }
        assertNull(store.loadDraft(uri));

        // Failure save persists TXTMEDRAFT2 cleanly even when a prior stale async task runs later.
        queue.clear();
        coordinator.saveAsync(new FileStore.Draft(
                uri, "coord_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 500L, "stale older"));
        coordinator.onSyncSaveFailure(new FileStore.Draft(
                uri, "coord_mig.txt", FileStore.sha256Hex("base"), 10L, 4L, 600L, "failure v2"));
        for (Runnable r : queue) {
            r.run();
        }
        FileStore.Draft failedSaved = store.loadDraft(uri);
        assertNotNull(failedSaved);
        assertTrue(failedSaved.integrityVerified);
        assertEquals("failure v2", failedSaved.text);
    }

    @Test
    public void concurrentMultiThreadMixedV1MigrationAndV2UpdatesNeverCorruptDrafts()
            throws Exception {
        File dir = temp.newFolder("stress_v1_v2_mixed");
        FileStore.DraftStore seed = new FileStore.DraftStore(dir);
        int workerCount = 6;
        String[] uris = new String[workerCount];
        for (int i = 0; i < workerCount; i++) {
            uris[i] = "content://example/doc/stress_" + i + ".txt";
            if (i % 2 == 0) {
                try (FileOutputStream out = new FileOutputStream(seed.draftFile(uris[i]))) {
                    out.write(buildRawV1Bytes(
                            uris[i], "s" + i + ".txt", "b", 1L, 1L, 10L, "v1-" + i));
                }
            }
        }

        ExecutorService pool = Executors.newFixedThreadPool(workerCount);
        CyclicBarrier barrier = new CyclicBarrier(workerCount);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < workerCount; t++) {
                final int idx = t;
                futures.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    FileStore.DraftStore localStore = new FileStore.DraftStore(dir);
                    for (int step = 0; step < 12; step++) {
                        String text = "worker-" + idx + "-step-" + step + "-عربي";
                        localStore.saveDraft(new FileStore.Draft(
                                uris[idx], "s" + idx + ".txt", "b", 1L, 1L, 100L + step, text));
                        FileStore.Draft loaded = localStore.loadDraft(uris[idx]);
                        assertNotNull(loaded);
                        assertTrue(loaded.integrityVerified);
                        assertEquals(text, loaded.text);
                        if (step % 3 == 0) {
                            List<FileStore.Draft> listed = localStore.listDrafts();
                            assertFalse(listed.isEmpty());
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
            List<FileStore.Draft> finalDrafts = seed.listDrafts();
            assertEquals(workerCount, finalDrafts.size());
            for (FileStore.Draft d : finalDrafts) {
                assertTrue(d.integrityVerified);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void v2MagicDowngradedToV1WithIntactOrCorruptedBodyIsRejectedAndPreserved()
            throws Exception {
        File dir = temp.newFolder("v2_magic_downgrade_bypass");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String baseText = "clean original saf text";
        String baseSha = FileStore.sha256Hex(baseText);

        String intactUri = "content://example/doc/downgrade_intact.txt";
        String flippedUri = "content://example/doc/downgrade_flip.txt";
        String truncUri = "content://example/doc/downgrade_trunc.txt";
        String appendUri = "content://example/doc/downgrade_append.txt";
        String shiftedUri = "content://example/doc/downgrade_shift.txt";

        byte[] intactV2 = buildRawV2Bytes(
                intactUri, "intact.txt", baseSha, 10L, baseText.length(), 100L,
                "user edited text A".getBytes(StandardCharsets.UTF_8));
        byte[] intactDowngraded = new String(intactV2, StandardCharsets.UTF_8)
                .replaceFirst("^TXTMEDRAFT2\n", "TXTMEDRAFT1\n")
                .getBytes(StandardCharsets.UTF_8);

        byte[] flippedDowngraded = new String(intactV2, StandardCharsets.UTF_8)
                .replace(toHexUtf8(intactUri), toHexUtf8(flippedUri))
                .replaceFirst("^TXTMEDRAFT2\n", "TXTMEDRAFT1\n")
                .replace("user edited text A", "user edited text B")
                .getBytes(StandardCharsets.UTF_8);

        byte[] truncBase = buildRawV2Bytes(
                truncUri, "trunc.txt", baseSha, 10L, baseText.length(), 200L,
                "line1\nline2".getBytes(StandardCharsets.UTF_8));
        String truncWireStr = new String(truncBase, StandardCharsets.UTF_8)
                .replaceFirst("^TXTMEDRAFT2\n", "TXTMEDRAFT1\n");
        byte[] truncDowngraded = truncWireStr
                .substring(0, truncWireStr.length() - "\nline2".length())
                .getBytes(StandardCharsets.UTF_8);

        byte[] appendDowngraded = (new String(buildRawV2Bytes(
                appendUri, "append.txt", baseSha, 10L, baseText.length(), 300L,
                "hello".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)
                .replaceFirst("^TXTMEDRAFT2\n", "TXTMEDRAFT1\n") + " extra")
                .getBytes(StandardCharsets.UTF_8);

        byte[] shiftedDowngraded = new String(buildRawV2Bytes(
                shiftedUri, "shift.txt", baseSha, 10L, baseText.length(), 400L,
                "first\n---\nsecond".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)
                .replaceFirst("^TXTMEDRAFT2\n", "TXTMEDRAFT1\n")
                .replace("\n---\nfirst", "\n---x\nfirst")
                .getBytes(StandardCharsets.UTF_8);

        String[] uris = {intactUri, flippedUri, truncUri, appendUri, shiftedUri};
        byte[][] payloads = {
                intactDowngraded, flippedDowngraded, truncDowngraded,
                appendDowngraded, shiftedDowngraded
        };
        for (int i = 0; i < uris.length; i++) {
            File f = store.draftFile(uris[i]);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(payloads[i]);
            }
            FileStore.Draft loaded = store.loadDraft(uris[i]);
            assertNull("Downgraded TXTMEDRAFT2->V1 must fail closed at index " + i, loaded);
            assertEquals(
                    FileStore.RecoveryAction.NONE,
                    FileStore.DraftStore.evaluateRecovery(loaded, baseText, 10L, true).action);
            assertFalse(store.deleteDraftIfTextMatches(uris[i], "user edited text B"));
            assertFalse(store.deleteDraftIfTextMatches(uris[i], "user edited text A"));
            assertFalse(store.deleteDraftIfTextMatches(uris[i], ""));
            assertTrue(java.util.Arrays.equals(
                    payloads[i], java.nio.file.Files.readAllBytes(f.toPath())));
        }
        assertTrue(store.listDrafts().isEmpty());
    }

    @Test
    public void v1HeaderWithAnyV2IntegrityKeysIsRejectedWhileGenuineLegacyV1AndUnknownKeysRemainReadable()
            throws Exception {
        File dir = temp.newFolder("v1_reserved_v2_keys");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String body = "legacy body";
        String bodySha = FileStore.sha256Hex(body);
        String baseSha = FileStore.sha256Hex("base");

        // Reject bodyBytes alone, bodySha256 alone, both, reordered before uri, or malformed values under V1.
        String[] badV1Headers = {
                "TXTMEDRAFT1\nuri=" + toHexUtf8("content://example/doc/v1_bb_only.txt")
                        + "\nbodyBytes=" + body.length() + "\n---\n" + body,
                "TXTMEDRAFT1\nuri=" + toHexUtf8("content://example/doc/v1_sha_only.txt")
                        + "\nbodySha256=" + bodySha + "\n---\n" + body,
                "TXTMEDRAFT1\nbodySha256=" + bodySha + "\nuri="
                        + toHexUtf8("content://example/doc/v1_sha_before_uri.txt")
                        + "\n---\n" + body,
                "TXTMEDRAFT1\nuri=" + toHexUtf8("content://example/doc/v1_bad_bb.txt")
                        + "\nbodyBytes=not_a_number\n---\n" + body,
                "TXTMEDRAFT1\nuri=" + toHexUtf8("content://example/doc/v1_both.txt")
                        + "\nbodyBytes=" + body.length() + "\nbodySha256=" + bodySha
                        + "\n---\n" + body
        };
        String[] badUris = {
                "content://example/doc/v1_bb_only.txt",
                "content://example/doc/v1_sha_only.txt",
                "content://example/doc/v1_sha_before_uri.txt",
                "content://example/doc/v1_bad_bb.txt",
                "content://example/doc/v1_both.txt"
        };
        for (int i = 0; i < badUris.length; i++) {
            File f = store.draftFile(badUris[i]);
            byte[] wire = badV1Headers[i].getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(wire);
            }
            assertNull("Expected rejection for reserved V2 key in V1 at " + i,
                    store.loadDraft(badUris[i]));
            assertTrue(java.util.Arrays.equals(
                    wire, java.nio.file.Files.readAllBytes(f.toPath())));
        }

        // Genuine legacy TXTMEDRAFT1 with unknown future optional key and reordered headers still loads.
        String legacyUri = "content://example/doc/v1_genuine_optional.txt";
        String legacyWire = "TXTMEDRAFT1\n"
                + "futureOptionalField=some_value\n"
                + "savedAt=500\n"
                + "baseSha256=" + baseSha + "\n"
                + "uri=" + toHexUtf8(legacyUri) + "\n"
                + "name=" + toHexUtf8("legacy.txt") + "\n"
                + "---\n"
                + body;
        try (FileOutputStream out = new FileOutputStream(store.draftFile(legacyUri))) {
            out.write(legacyWire.getBytes(StandardCharsets.UTF_8));
        }
        FileStore.Draft loaded = store.loadDraft(legacyUri);
        assertNotNull(loaded);
        assertFalse(loaded.integrityVerified);
        assertEquals(body, loaded.text);
        assertEquals(
                FileStore.RecoveryAction.RESTORE_CLEAN,
                FileStore.DraftStore.evaluateRecovery(loaded, "base", 10L, true).action);
        assertEquals(1, store.listDrafts().size());
    }

    @Test
    public void unknownAndPartiallyCorruptedMagicVersionsFailClosedAndStayUntouched()
            throws Exception {
        File dir = temp.newFolder("unknown_partial_magic");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
        String goodSha = sha256HexBytes(body);
        String[] badMagics = {
                "TXTMEDRAFT3",
                "TXTMEDRAFT_ENV1",
                "TXTMEDRAFT",
                "TXTMEDRAFT2x",
                "TXTMEDRAF",
                "txtmedraft2",
                "TXTMEDRAFT2\r"
        };
        for (int i = 0; i < badMagics.length; i++) {
            String uri = "content://example/doc/bad_magic_" + i + ".txt";
            byte[] raw = (badMagics[i] + "\n"
                    + "uri=" + toHexUtf8(uri) + "\n"
                    + "bodyBytes=" + body.length + "\n"
                    + "bodySha256=" + goodSha + "\n"
                    + "---\n"
                    + "hello").getBytes(StandardCharsets.UTF_8);
            File f = store.draftFile(uri);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(raw);
            }
            FileStore.Draft loaded = store.loadDraft(uri);
            assertNull("Expected magic rejection for " + badMagics[i], loaded);
            assertEquals(
                    FileStore.RecoveryAction.NONE,
                    FileStore.DraftStore.evaluateRecovery(loaded, "other", 10L, true).action);
            assertFalse(store.deleteDraftIfTextMatches(uri, "hello"));
            assertTrue(java.util.Arrays.equals(
                    raw, java.nio.file.Files.readAllBytes(f.toPath())));
        }
        assertTrue(store.listDrafts().isEmpty());
    }

    @Test
    public void integrityVerifiedFlagAndDeletionGatesStayConsistentAcrossLifecycle()
            throws Exception {
        File dir = temp.newFolder("integrity_flag_lifecycle");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String v1Uri = "content://example/doc/flag_v1.txt";
        String base = "base";
        String baseSha = FileStore.sha256Hex(base);

        try (FileOutputStream out = new FileOutputStream(store.draftFile(v1Uri))) {
            out.write(buildRawV1Bytes(v1Uri, "v1.txt", baseSha, 10L, 4L, 100L, "v1 body"));
        }
        FileStore.Draft loadedV1 = store.loadDraft(v1Uri);
        assertNotNull(loadedV1);
        assertFalse(loadedV1.integrityVerified);
        assertFalse(store.listDrafts().get(0).integrityVerified);
        assertFalse(FileStore.DraftStore.evaluateRecovery(loadedV1, base, 10L, true)
                .draft.integrityVerified);

        // Re-save upgrades to TXTMEDRAFT2 with integrityVerified == true across all entrypoints.
        store.saveDraft(new FileStore.Draft(
                v1Uri, loadedV1.displayName, loadedV1.baseSha256,
                loadedV1.baseModified, loadedV1.baseSize, 200L, "v2 upgraded"));
        FileStore.Draft loadedV2 = store.loadDraft(v1Uri);
        assertNotNull(loadedV2);
        assertTrue(loadedV2.integrityVerified);
        assertTrue(store.listDrafts().get(0).integrityVerified);
        assertTrue(FileStore.DraftStore.evaluateRecovery(loadedV2, base, 10L, true)
                .draft.integrityVerified);

        // Matching deletion removes V2 cleanly; mismatched keeps it.
        assertFalse(store.deleteDraftIfTextMatches(v1Uri, "v1 body"));
        assertNotNull(store.loadDraft(v1Uri));
        assertTrue(store.deleteDraftIfTextMatches(v1Uri, "v2 upgraded"));
        assertNull(store.loadDraft(v1Uri));

        // Legacy TXTMEDRAFT1 also deletes cleanly only when text matches exactly.
        String v1CleanUri = "content://example/doc/flag_v1_clean.txt";
        try (FileOutputStream out = new FileOutputStream(store.draftFile(v1CleanUri))) {
            out.write(buildRawV1Bytes(v1CleanUri, "v1c.txt", baseSha, 10L, 4L, 100L, "exact v1"));
        }
        assertFalse(store.deleteDraftIfTextMatches(v1CleanUri, "wrong"));
        assertTrue(store.deleteDraftIfTextMatches(v1CleanUri, "exact v1"));
        assertNull(store.loadDraft(v1CleanUri));
    }

    @Test
    public void latchGatedCoordinatorCannotOverwriteOrDowngradeNewerV2WithStaleWrite()
            throws Exception {
        File dir = temp.newFolder("coord_latch_no_downgrade");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);
        String uri = "content://example/doc/coord_latch_v2.txt";
        String baseSha = FileStore.sha256Hex("base");
        try (FileOutputStream out = new FileOutputStream(store.draftFile(uri))) {
            out.write(buildRawV1Bytes(uri, "c.txt", baseSha, 10L, 4L, 100L, "v1 initial"));
        }

        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch staleEntered = new CountDownLatch(1);
        CountDownLatch releaseStale = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            Executor gatedExec = command -> {
                if (futures.isEmpty()) {
                    futures.add(workers.submit(() -> {
                        staleEntered.countDown();
                        try {
                            assertTrue(releaseStale.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            fail("Interrupted");
                        }
                        command.run();
                    }));
                } else {
                    futures.add(workers.submit(command));
                }
            };
            EditorActivity.DraftCoordinator coordinator =
                    new EditorActivity.DraftCoordinator(store, gatedExec);

            // Stale write queued from restored V1 text; Thread 2 immediately supersedes with newer V2.
            coordinator.saveAsync(new FileStore.Draft(
                    uri, "c.txt", baseSha, 10L, 4L, 200L, "stale edit from v1"));
            assertTrue(staleEntered.await(5, TimeUnit.SECONDS));

            coordinator.saveAsync(new FileStore.Draft(
                    uri, "c.txt", baseSha, 10L, 4L, 300L, "newer v2 text"));
            releaseStale.countDown();
            for (Future<?> f : futures) {
                f.get(5, TimeUnit.SECONDS);
            }

            FileStore.Draft latest = store.loadDraft(uri);
            assertNotNull(latest);
            assertTrue(latest.integrityVerified);
            assertEquals("newer v2 text", latest.text);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    public void faultInjectedMigrationAndTempCleanupFailuresPreservePreviousDraft()
            throws Exception {
        File dir = temp.newFolder("fault_mig_and_tmp_delete");
        String uri = "content://example/doc/fault_mig_p35.txt";
        String baseSha = FileStore.sha256Hex("base");
        byte[] v1Wire = buildRawV1Bytes(
                uri, "p35.txt", baseSha, 10L, 4L, 100L, "precious legacy v1");
        File draftFile = new FileStore.DraftStore(dir).draftFile(uri);
        try (FileOutputStream out = new FileOutputStream(draftFile)) {
            out.write(v1Wire);
        }

        AtomicInteger faultMode = new AtomicInteger(0);
        // 0=openTemp, 1=write, 2=flush, 3=sync IOException, 4=rename false + tmp delete false, 5=rename false + tmp delete throws
        FileStore.DraftStore faulty = new FileStore.DraftStore(dir, new FileStore.DraftStore.Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                if (faultMode.get() == 0) {
                    throw new IOException("openTemp fail");
                }
                final FileOutputStream fos = new FileOutputStream(tmp);
                return new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        fos.write(b);
                    }

                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        if (faultMode.get() == 1) {
                            throw new IOException("write fail");
                        }
                        fos.write(b, off, len);
                    }

                    @Override
                    public void flush() throws IOException {
                        if (faultMode.get() == 2) {
                            throw new IOException("flush fail");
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
            public void sync(OutputStream out) throws IOException {
                if (faultMode.get() == 3) {
                    throw new IOException("sync fail");
                }
            }

            @Override
            public boolean rename(File from, File to) {
                return faultMode.get() < 4 && from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                if (faultMode.get() == 4) {
                    return false;
                }
                if (faultMode.get() == 5) {
                    throw new IllegalStateException("delete threw");
                }
                return file.delete();
            }
        });

        for (int mode = 0; mode <= 5; mode++) {
            faultMode.set(mode);
            try {
                faulty.saveDraft(new FileStore.Draft(
                        uri, "p35.txt", baseSha, 10L, 4L, 200L + mode, "attempted v2 " + mode));
                fail("Expected failure in mode " + mode);
            } catch (IOException | IllegalStateException expected) {
                // Modes 0..4 wrap as IOException; ops.delete throwing RuntimeException in mode 5 escapes after activeTmps cleanup.
            }
            assertTrue(java.util.Arrays.equals(
                    v1Wire, java.nio.file.Files.readAllBytes(draftFile.toPath())));
            FileStore.Draft stillV1 = faulty.loadDraft(uri);
            assertNotNull(stillV1);
            assertFalse(stillV1.integrityVerified);
            assertEquals("precious legacy v1", stillV1.text);
        }

        // After delete failure, inactive .tmp stays temporarily, then healthy store cleans .tmp and migrates to V2.
        File tmpFile = new File(dir, faulty.keyForUri(uri) + ".tmp");
        assertTrue(tmpFile.isFile());
        FileStore.DraftStore healthy = new FileStore.DraftStore(dir);
        List<FileStore.Draft> listed = healthy.listDrafts();
        assertEquals(1, listed.size());
        assertEquals("precious legacy v1", listed.get(0).text);
        assertFalse(tmpFile.exists());

        healthy.saveDraft(new FileStore.Draft(
                uri, "p35.txt", baseSha, 10L, 4L, 500L, "upgraded cleanly"));
        FileStore.Draft migrated = healthy.loadDraft(uri);
        assertNotNull(migrated);
        assertTrue(migrated.integrityVerified);
        assertEquals("upgraded cleanly", migrated.text);
    }

    @Test
    public void mixedV1V2DowngradedCorruptV2AndUnknownV3CoexistSafelyAcrossIdempotentEvaluations()
            throws Exception {
        File dir = temp.newFolder("mixed_coexist_idempotent");
        FileStore.DraftStore store = new FileStore.DraftStore(dir);

        String v1Uri = "content://example/doc/mix35_v1.txt";
        String v2Uri = "content://example/doc/mix35_v2.txt";
        String downUri = "content://example/doc/mix35_downgraded.txt";
        String corruptV2Uri = "content://example/doc/mix35_corrupt_v2.txt";
        String v3Uri = "content://example/doc/mix35_v3.txt";

        byte[] v1Wire = buildRawV1Bytes(
                v1Uri, "v1.txt", FileStore.sha256Hex("base1"), 10L, 5L, 100L, "legacy body");
        File v1File = store.draftFile(v1Uri);
        try (FileOutputStream out = new FileOutputStream(v1File)) {
            out.write(v1Wire);
        }

        store.saveDraft(new FileStore.Draft(
                v2Uri, "v2.txt", FileStore.sha256Hex("base2"), 20L, 5L, 300L, "verified v2 body"));

        byte[] downWire = new String(buildRawV2Bytes(
                downUri, "down.txt", FileStore.sha256Hex("base3"), 30L, 5L, 400L,
                "secret v2".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8)
                .replaceFirst("^TXTMEDRAFT2\n", "TXTMEDRAFT1\n")
                .replace("secret v2", "secret vX")
                .getBytes(StandardCharsets.UTF_8);
        File downFile = store.draftFile(downUri);
        try (FileOutputStream out = new FileOutputStream(downFile)) {
            out.write(downWire);
        }

        byte[] corruptV2Wire = buildRawV2Bytes(
                corruptV2Uri, "corrupt.txt", FileStore.sha256Hex("base4"), 40L, 5L, 500L,
                "good v2".getBytes(StandardCharsets.UTF_8));
        corruptV2Wire[corruptV2Wire.length - 1] = (byte) '!';
        File corruptV2File = store.draftFile(corruptV2Uri);
        try (FileOutputStream out = new FileOutputStream(corruptV2File)) {
            out.write(corruptV2Wire);
        }

        byte[] v3Wire = ("TXTMEDRAFT3\nuri=" + toHexUtf8(v3Uri) + "\nsavedAt=600\n---\nfuture")
                .getBytes(StandardCharsets.UTF_8);
        File v3File = store.draftFile(v3Uri);
        try (FileOutputStream out = new FileOutputStream(v3File)) {
            out.write(v3Wire);
        }

        for (int round = 0; round < 3; round++) {
            List<FileStore.Draft> listed = store.listDrafts();
            assertEquals(2, listed.size());
            assertEquals(v2Uri, listed.get(0).uri);
            assertTrue(listed.get(0).integrityVerified);
            assertEquals(v1Uri, listed.get(1).uri);
            assertFalse(listed.get(1).integrityVerified);

            assertEquals(FileStore.RecoveryAction.RESTORE_CLEAN,
                    FileStore.DraftStore.evaluateRecovery(
                            store.loadDraft(v1Uri), "base1", 10L, true).action);
            assertEquals(FileStore.RecoveryAction.RESTORE_CLEAN,
                    FileStore.DraftStore.evaluateRecovery(
                            store.loadDraft(v2Uri), "base2", 20L, true).action);
            assertEquals(FileStore.RecoveryAction.NONE,
                    FileStore.DraftStore.evaluateRecovery(
                            store.loadDraft(downUri), "base3", 30L, true).action);
            assertEquals(FileStore.RecoveryAction.NONE,
                    FileStore.DraftStore.evaluateRecovery(
                            store.loadDraft(corruptV2Uri), "base4", 40L, true).action);
            assertEquals(FileStore.RecoveryAction.NONE,
                    FileStore.DraftStore.evaluateRecovery(
                            store.loadDraft(v3Uri), "base5", 50L, true).action);
        }

        // Read-only evaluations preserve legacy V1 and all rejected files unchanged on disk.
        assertTrue(java.util.Arrays.equals(v1Wire, java.nio.file.Files.readAllBytes(v1File.toPath())));
        assertTrue(java.util.Arrays.equals(downWire, java.nio.file.Files.readAllBytes(downFile.toPath())));
        assertTrue(java.util.Arrays.equals(corruptV2Wire, java.nio.file.Files.readAllBytes(corruptV2File.toPath())));
        assertTrue(java.util.Arrays.equals(v3Wire, java.nio.file.Files.readAllBytes(v3File.toPath())));

        // Repeating V1->V2 migration idempotently yields valid TXTMEDRAFT2.
        for (int step = 0; step < 2; step++) {
            store.saveDraft(new FileStore.Draft(
                    v1Uri, "v1.txt", FileStore.sha256Hex("base1"), 10L, 5L, 700L + step,
                    "migrated body " + step));
            FileStore.Draft d = store.loadDraft(v1Uri);
            assertNotNull(d);
            assertTrue(d.integrityVerified);
            assertEquals("migrated body " + step, d.text);
        }
    }
}


