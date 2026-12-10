package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EditorActivityTest {

    @Test
    public void oversizedFilesAreReadOnly() {
        assertFalse(EditorActivity.exceedsEditableLimit(FileStore.MAX_EDITABLE_BYTES, false));
        assertTrue(EditorActivity.exceedsEditableLimit(FileStore.MAX_EDITABLE_BYTES + 1L, false));
        assertTrue(EditorActivity.exceedsEditableLimit(0L, true));
        assertTrue(EditorActivity.exceedsEditableLimit(-1L, true));
        assertFalse(EditorActivity.exceedsEditableLimit(-1L, false));
    }

    @Test
    public void largeTextUsesPagedEditor() {
        assertFalse(EditorActivity.usesPagedEditor(
                EditorActivity.LARGE_PAGE_THRESHOLD_CHARS,
                EditorActivity.LONG_LINE_THRESHOLD_CHARS));
        assertTrue(EditorActivity.usesPagedEditor(
                EditorActivity.LARGE_PAGE_THRESHOLD_CHARS + 1,
                EditorActivity.LONG_LINE_THRESHOLD_CHARS));
        assertTrue(EditorActivity.usesPagedEditor(
                1024, EditorActivity.LONG_LINE_THRESHOLD_CHARS + 1));
    }

    @Test
    public void longestLineDrivesPagedMode() {
        assertFalse(EditorActivity.usesPagedEditor(
                10_000, EditorActivity.longestLineLength("short\nlines\nhere")));
        assertTrue(EditorActivity.usesPagedEditor(
                10_000,
                EditorActivity.longestLineLength("x".repeat(EditorActivity.LONG_LINE_THRESHOLD_CHARS + 1))));
        assertEquals(3, EditorActivity.longestLineLength("ab\ncde\nf"));
        assertEquals(0, EditorActivity.longestLineLength(null));
    }

    @Test
    public void pageBoundaryDoesNotSplitSurrogatePair() {
        String text = "a".repeat(EditorActivity.LARGE_PAGE_CHARS - 1) + "\uD83D\uDE00b";
        int end = EditorActivity.pageEndFor(text, 0);
        assertEquals(EditorActivity.LARGE_PAGE_CHARS + 1, end);
        assertFalse(Character.isLowSurrogate(text.charAt(end)));
        assertEquals(2, EditorActivity.pageCount(text));
    }

    @Test
    public void pageBoundaryClampsToTextLength() {
        assertEquals(0, EditorActivity.pageEndFor("", 0));
        assertEquals(3, EditorActivity.pageEndFor("abc", 0));
        assertEquals(3, EditorActivity.pageEndFor("abc", 3));
    }

    @Test
    public void cuttingEntireFirstPageAdvancesToRemainingContent() {
        String page1 = "a".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String page2 = "b".repeat(EditorActivity.LARGE_PAGE_CHARS);
        EditorActivity.PageBuffer buffer = new EditorActivity.PageBuffer();
        buffer.open(page1 + page2);

        assertTrue(buffer.move("", 1));
        assertEquals(page2, buffer.currentSlice());
        assertEquals(page2, buffer.fullText);
        assertEquals(0, buffer.history.size());
        assertEquals(0, buffer.pageStart);
    }

    @Test
    public void cuttingEntireMiddlePageKeepsHistoryConsistent() {
        String page1 = "a".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String page2 = "b".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String page3 = "c".repeat(EditorActivity.LARGE_PAGE_CHARS);
        EditorActivity.PageBuffer buffer = new EditorActivity.PageBuffer();
        buffer.open(page1 + page2 + page3);

        assertTrue(buffer.move(page1, 1));
        assertEquals(page2, buffer.currentSlice());
        assertTrue(buffer.move("", 1));
        assertEquals(page3, buffer.currentSlice());
        assertEquals(page1 + page3, buffer.fullText);
        assertEquals(1, buffer.history.size());

        assertTrue(buffer.move(page3, -1));
        assertEquals(page1, buffer.currentSlice());
        assertEquals(0, buffer.history.size());
    }

    @Test
    public void pastingLargeTextOnPageMergesAndPreservesSubsequentPages() {
        String page1 = "a".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String page2 = "b".repeat(EditorActivity.LARGE_PAGE_CHARS);
        String pasted = "عربي🚀".repeat(4000);
        EditorActivity.PageBuffer buffer = new EditorActivity.PageBuffer();
        buffer.open(page1 + page2);

        assertTrue(buffer.move(page1 + pasted, 1));
        assertEquals(page2, buffer.currentSlice());
        assertEquals(page1 + pasted + page2, buffer.fullText);
    }
}
