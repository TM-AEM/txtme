package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DebouncerTest {

    @Test
    public void autosaveDelayIsTwoSeconds() {
        assertEquals(2000L, EditorActivity.AUTOSAVE_DELAY_MS);
    }

    @Test
    public void usesTwoSecondDelay() {
        FakeScheduler scheduler = new FakeScheduler();
        Runnable action = () -> {
        };

        EditorActivity.Debouncer debouncer = new EditorActivity.Debouncer(scheduler, 2000L, action);
        debouncer.schedule();

        assertEquals(2000L, debouncer.delayMillis());
        assertEquals(2000L, scheduler.delayMillis);
        assertSame(action, scheduler.pending);
    }

    @Test
    public void reschedulingCancelsPreviousRun() {
        FakeScheduler scheduler = new FakeScheduler();
        Runnable action = () -> {
        };
        EditorActivity.Debouncer debouncer = new EditorActivity.Debouncer(scheduler, 2000L, action);

        debouncer.schedule();
        debouncer.schedule();

        assertEquals(2, scheduler.posts);
        assertEquals(2, scheduler.removes);
        assertSame(action, scheduler.pending);
    }

    @Test
    public void cancelRemovesPendingRun() {
        FakeScheduler scheduler = new FakeScheduler();
        EditorActivity.Debouncer debouncer = new EditorActivity.Debouncer(scheduler, 2000L, () -> {
        });

        debouncer.schedule();
        debouncer.cancel();

        assertNull(scheduler.pending);
        assertEquals(2, scheduler.removes);
    }

    @Test
    public void cancelThenRescheduleUsesFreshPendingRun() {
        FakeScheduler scheduler = new FakeScheduler();
        Runnable action = () -> {
        };
        EditorActivity.Debouncer debouncer = new EditorActivity.Debouncer(scheduler, 2000L, action);

        debouncer.schedule();
        debouncer.cancel();
        debouncer.schedule();

        assertEquals(2, scheduler.posts);
        assertEquals(3, scheduler.removes);
        assertSame(action, scheduler.pending);
    }

    @Test
    public void pendingRunInvokesAction() {
        FakeScheduler scheduler = new FakeScheduler();
        boolean[] ran = {false};
        EditorActivity.Debouncer debouncer = new EditorActivity.Debouncer(scheduler, 2000L, () -> ran[0] = true);

        debouncer.schedule();
        scheduler.pending.run();

        assertTrue(ran[0]);
    }

    private static final class FakeScheduler implements EditorActivity.Debouncer.Scheduler {
        Runnable pending;
        long delayMillis = -1L;
        int posts;
        int removes;

        @Override
        public void postDelayed(Runnable action, long delayMillis) {
            this.pending = action;
            this.delayMillis = delayMillis;
            this.posts++;
        }

        @Override
        public void removeCallbacks(Runnable action) {
            if (pending == action) {
                pending = null;
            }
            this.removes++;
        }
    }
}
