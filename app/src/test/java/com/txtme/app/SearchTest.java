package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;

public class SearchTest {

    @Test
    public void filenamePartialMatch() {
        assertTrue(FileStore.nameMatches("meeting-notes.txt", "note"));
    }

    @Test
    public void filenameCaseInsensitive() {
        assertTrue(FileStore.nameMatches("NOTES.TXT", "notes"));
        assertTrue(FileStore.nameMatches("Notes.txt", "NOTES"));
    }

    @Test
    public void arabicFilenameMatch() {
        assertTrue(FileStore.nameMatches("ملاحظات-اليوم.txt", "ملاحظ"));
        assertTrue(FileStore.nameMatches("تقرير.txt", "تقر"));
    }

    @Test
    public void emptyOrWhitespaceQueryDoesNotMatch() {
        assertFalse(FileStore.nameMatches("notes.txt", ""));
        assertFalse(FileStore.nameMatches("notes.txt", "   "));
        assertNull(FileStore.snippet("anything", ""));
    }

    @Test
    public void englishContentMatch() {
        String snippet = FileStore.snippet("Hello World from txtme", "world");
        assertNotNull(snippet);
        assertTrue(snippet.contains("World"));
    }

    @Test
    public void arabicContentMatch() {
        String snippet = FileStore.snippet("مرحبا بالعالم الجميل", "العالم");
        assertNotNull(snippet);
        assertTrue(snippet.contains("العالم"));
    }

    @Test
    public void mixedArabicEnglishContentMatch() {
        String snippet = FileStore.snippet("txtme اختبار English 123", "اختبار");
        assertNotNull(snippet);
        assertTrue(snippet.contains("اختبار"));
        assertTrue(snippet.contains("txtme"));
    }

    @Test
    public void contentCaseInsensitive() {
        String snippet = FileStore.snippet("Hello World", "HELLO");
        assertNotNull(snippet);
        assertTrue(snippet.contains("Hello"));
    }

    @Test
    public void partialPhraseMatch() {
        String snippet = FileStore.snippet("the quick brown fox jumps", "quick brown");
        assertNotNull(snippet);
        assertTrue(snippet.contains("quick brown"));
    }

    @Test
    public void emptyFileHasNoSnippet() {
        assertNull(FileStore.snippet("", "anything"));
        assertNull(FileStore.snippet(null, "anything"));
    }

    @Test
    public void noMatchReturnsNull() {
        assertNull(FileStore.snippet("hello world", "absent"));
    }

    @Test
    public void emojiContentMatch() {
        String snippet = FileStore.snippet("hello 🚀 world", "🚀");
        assertNotNull(snippet);
        assertTrue(snippet.contains("🚀"));
    }

    @Test
    public void snippetIsShortAndCollapsesWhitespace() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            text.append("word ");
        }
        text.append("needle");
        for (int i = 0; i < 50; i++) {
            text.append(" tail");
        }
        String snippet = FileStore.snippet(text.toString(), "needle");
        assertNotNull(snippet);
        assertTrue(snippet.contains("needle"));
        assertTrue(snippet.length() <= 170);
        assertTrue(snippet.contains("\u2026"));
        assertFalse(snippet.contains("\n"));
    }

    @Test
    public void snippetCollapsesNewlines() {
        String snippet = FileStore.snippet("line one\n\nline two needle line three", "needle");
        assertNotNull(snippet);
        assertTrue(snippet.contains("needle"));
        assertFalse(snippet.contains("\n"));
    }

    @Test
    public void snippetDoesNotSplitSurrogatePairs() {
        String text = "aaaaaaaaa" + "\uD83D\uDE00" + "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
                + "needle";
        String snippet = FileStore.snippet(text, "needle");
        assertNotNull(snippet);
        assertFalse(snippet.contains("\uFFFD"));
        assertTrue(snippet.contains("needle"));
    }

    @Test
    public void duplicateResultsAreRemoved() {
        FileStore.Doc contentOnly = new FileStore.Doc(
                "note.txt", "text/plain", null, 1000L, 10L, false, "snippet", false);
        FileStore.Doc nameMatch = new FileStore.Doc(
                "note.txt", "text/plain", null, 2000L, 10L, false, null, true);

        List<FileStore.Doc> unique = FileStore.dedupeByUri(Arrays.asList(contentOnly, nameMatch));

        assertEquals(1, unique.size());
        assertTrue(unique.get(0).nameMatch);
    }

    @Test
    public void filenameMatchesSortBeforeContentMatches() {
        FileStore.Doc contentNew = new FileStore.Doc(
                "content.txt", "text/plain", null, 3000L, 10L, false, "snippet", false);
        FileStore.Doc nameOld = new FileStore.Doc(
                "name.txt", "text/plain", null, 1000L, 10L, false, null, true);

        List<FileStore.Doc> sorted = FileStore.dedupeByUri(Arrays.asList(contentNew, nameOld));
        FileStore.sortSearchResults(sorted);

        assertTrue(sorted.get(0).nameMatch);
        assertEquals("name.txt", sorted.get(0).name);
        assertFalse(sorted.get(1).nameMatch);
    }

    @Test
    public void newestFirstWithinEachGroup() {
        FileStore.Doc nameOld = new FileStore.Doc(
                "old-name.txt", "text/plain", null, 1000L, 10L, false, null, true);
        FileStore.Doc nameNew = new FileStore.Doc(
                "new-name.txt", "text/plain", null, 3000L, 10L, false, null, true);
        FileStore.Doc contentOld = new FileStore.Doc(
                "old-content.txt", "text/plain", null, 2000L, 10L, false, "a", false);
        FileStore.Doc contentNew = new FileStore.Doc(
                "new-content.txt", "text/plain", null, 4000L, 10L, false, "b", false);

        List<FileStore.Doc> sorted = Arrays.asList(nameOld, contentNew, nameNew, contentOld);
        FileStore.sortSearchResults(sorted);

        assertEquals("new-name.txt", sorted.get(0).name);
        assertEquals("old-name.txt", sorted.get(1).name);
        assertEquals("new-content.txt", sorted.get(2).name);
        assertEquals("old-content.txt", sorted.get(3).name);
    }

    @Test
    public void contentLimitIsTwoMegabytes() {
        assertTrue(FileStore.isWithinContentSearchLimit(0L));
        assertTrue(FileStore.isWithinContentSearchLimit(2L * 1024L * 1024L));
        assertFalse(FileStore.isWithinContentSearchLimit(2L * 1024L * 1024L + 1L));
        assertTrue(FileStore.isWithinContentSearchLimit(-1L));
    }

    @Test
    public void contentReadIsBoundedAtTwoMegabytes() throws Exception {
        byte[] data = new byte[(int) FileStore.MAX_CONTENT_SEARCH_BYTES + 1];
        Arrays.fill(data, (byte) 'a');

        FileStore.Content content = FileStore.readUtf8(
                new ByteArrayInputStream(data), FileStore.MAX_CONTENT_SEARCH_BYTES);

        assertTrue(content.truncated);
        assertEquals((int) FileStore.MAX_CONTENT_SEARCH_BYTES, content.text.length());
    }

    @Test
    public void oversizedFilesStillMatchByName() {
        assertTrue(FileStore.nameMatches("big-report.txt", "report"));
        assertFalse(FileStore.isWithinContentSearchLimit(3L * 1024L * 1024L));
    }

    @Test
    public void searchDepthLimit() {
        assertTrue(FileStore.withinSearchDepth(0));
        assertTrue(FileStore.withinSearchDepth(FileStore.MAX_SEARCH_DEPTH));
        assertFalse(FileStore.withinSearchDepth(FileStore.MAX_SEARCH_DEPTH + 1));
    }

    @Test
    public void cancellationIsObserved() {
        assertFalse(FileStore.isCancelled(null));
        assertFalse(FileStore.isCancelled(() -> false));
        assertTrue(FileStore.isCancelled(() -> true));
    }

    @Test
    public void arabicSearchMatchesLargePaginatedSizedContent() {
        String filler = "نص عربي طويل ".repeat(25_000);
        String doc = filler + "كلمة_مفتاحية_عربية 🚀" + " نهاية";
        assertTrue(doc.length() > EditorActivity.LARGE_PAGE_THRESHOLD_CHARS);
        assertTrue(FileStore.isWithinContentSearchLimit(FileStore.encodeUtf8(doc).length));

        String snippet = FileStore.snippet(doc, "  كلمة_مفتاحية_عربية  ");
        assertNotNull(snippet);
        assertTrue(snippet.contains("كلمة_مفتاحية_عربية"));
        assertTrue(snippet.contains("🚀"));
    }

    @Test
    public void arabicFilenameMatchTrimsQuery() {
        assertTrue(FileStore.nameMatches("مذكرة_سفر_2026.txt", "  سفر  "));
        assertFalse(FileStore.nameMatches("مذكرة_سفر_2026.txt", "   "));
    }
}
