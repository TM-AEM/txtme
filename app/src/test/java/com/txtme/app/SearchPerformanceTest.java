package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class SearchPerformanceTest {

    @Test
    public void searchLogicWith100Files() {
        run(100);
    }

    @Test
    public void searchLogicWith500Files() {
        run(500);
    }

    private void run(int count) {
        List<Entry> entries = dataset(count);
        long started = System.nanoTime();
        int scanned = 0;
        int skipped = 0;
        int matches = 0;

        for (Entry entry : entries) {
            scanned++;
            FileStore.Doc doc = new FileStore.Doc(
                    entry.name, "text/plain", null, 0L, entry.size, false);
            if (!FileStore.isTxt(doc)) {
                skipped++;
                continue;
            }
            if (FileStore.nameMatches(entry.name, "note")) {
                matches++;
                continue;
            }
            if (!FileStore.isWithinContentSearchLimit(entry.size)) {
                skipped++;
                continue;
            }
            if (FileStore.snippet(entry.content, "عربي") != null) {
                matches++;
            }
        }

        long elapsedUs = (System.nanoTime() - started) / 1_000L;
        System.out.println("PERF files=" + count
                + " scanned=" + scanned
                + " skipped=" + skipped
                + " matches=" + matches
                + " us=" + elapsedUs);

        assertEquals(count, scanned);
        assertTrue(skipped > 0);
        assertTrue(matches > 0);
    }

    private static List<Entry> dataset(int count) {
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (i % 10 == 0) {
                entries.add(new Entry("big-" + i + ".txt", "small content",
                        3L * 1024L * 1024L));
            } else if (i % 7 == 0) {
                entries.add(new Entry("note-" + i + ".md", "markdown", 100L));
            } else if (i % 2 == 0) {
                entries.add(new Entry("note-" + i + ".txt", "English content " + i, 100L));
            } else {
                entries.add(new Entry("ملاحظة-" + i + ".txt", "محتوى عربي " + i, 100L));
            }
        }
        return entries;
    }

    private static final class Entry {
        final String name;
        final String content;
        final long size;

        Entry(String name, String content, long size) {
            this.name = name;
            this.content = content;
            this.size = size;
        }
    }
}
