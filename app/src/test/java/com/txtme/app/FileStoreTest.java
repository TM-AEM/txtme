package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class FileStoreTest {

    @Test
    public void formatSizeBytes() {
        assertEquals("0 B", FileStore.formatSize(0));
        assertEquals("512 B", FileStore.formatSize(512));
        assertEquals("1023 B", FileStore.formatSize(1023));
    }

    @Test
    public void formatSizeKilobytes() {
        assertEquals("1.0 KB", FileStore.formatSize(1024));
        assertEquals("1.5 KB", FileStore.formatSize(1536));
    }

    @Test
    public void formatSizeMegabytes() {
        assertEquals("1.5 MB", FileStore.formatSize(1536L * 1024L));
    }

    @Test
    public void uniqueNameAppendsTxt() {
        assertEquals("note.txt", FileStore.uniqueName("note", Collections.emptyList()));
    }

    @Test
    public void uniqueNameKeepsExistingSuffix() {
        assertEquals("note.txt", FileStore.uniqueName("note.txt", Collections.emptyList()));
    }

    @Test
    public void uniqueNameAvoidsDuplicate() {
        assertEquals("note (1).txt", FileStore.uniqueName("note", Collections.singletonList("note.txt")));
    }

    @Test
    public void uniqueNameAvoidsDuplicateIgnoringCase() {
        assertEquals("note (1).txt", FileStore.uniqueName("note", Collections.singletonList("NOTE.TXT")));
    }

    @Test
    public void uniqueNameIncrements() {
        assertEquals("note (3).txt", FileStore.uniqueName("note.txt",
                Arrays.asList("note.txt", "note (1).txt", "note (2).txt")));
    }

    @Test
    public void isTxtMatchesExtensionIgnoringCase() {
        assertTrue(FileStore.isTxt(doc("Note.TXT", "text/plain")));
        assertTrue(FileStore.isTxt(doc("plain.txt", "application/octet-stream")));
    }

    @Test
    public void isTxtRejectsOtherFiles() {
        assertFalse(FileStore.isTxt(doc("note.md", "text/markdown")));
        assertFalse(FileStore.isTxt(doc("note", "text/plain")));
        assertFalse(FileStore.isTxt(doc(null, "text/plain")));
    }

    @Test
    public void sortNewestFirstOrdersByModificationDate() {
        FileStore.Doc older = docAt("older.txt", 1000L);
        FileStore.Doc newest = docAt("newest.txt", 3000L);
        FileStore.Doc middle = docAt("middle.txt", 2000L);
        List<FileStore.Doc> docs = new ArrayList<>(Arrays.asList(older, newest, middle));

        FileStore.sortNewestFirst(docs);

        assertEquals("newest.txt", docs.get(0).name);
        assertEquals("middle.txt", docs.get(1).name);
        assertEquals("older.txt", docs.get(2).name);
    }

    @Test
    public void utf8RoundTripsArabic() throws Exception {
        assertRoundTrip("اختبار عربي");
    }

    @Test
    public void utf8RoundTripsEmoji() throws Exception {
        assertRoundTrip("🚀 😀");
    }

    @Test
    public void utf8RoundTripsMixedMultilineSpecialCharacters() throws Exception {
        assertRoundTrip("txtme اختبار عربي English 123 🚀 😀\n\nline 2\t\"quotes\" & <tags>\r\nسطر أخير");
    }

    @Test
    public void utf8ExactLimitIsNotTruncated() throws Exception {
        FileStore.Content content = read("abc", 3);
        assertEquals("abc", content.text);
        assertFalse(content.truncated);
    }

    @Test
    public void utf8TruncationStopsAtCharacterBoundary() throws Exception {
        FileStore.Content content = read("اب", 3);
        assertEquals("ا", content.text);
        assertTrue(content.truncated);
        assertFalse(content.text.contains("\uFFFD"));
    }

    @Test
    public void utf8TruncationDropsPartialThreeByteCharacter() throws Exception {
        FileStore.Content oneByte = read("€", 1);
        assertEquals("", oneByte.text);
        assertTrue(oneByte.truncated);
        assertFalse(oneByte.text.contains("\uFFFD"));

        FileStore.Content twoBytes = read("€", 2);
        assertEquals("", twoBytes.text);
        assertTrue(twoBytes.truncated);
        assertFalse(twoBytes.text.contains("\uFFFD"));
    }

    @Test
    public void utf8TruncationKeepsCompleteThreeBytePrefix() throws Exception {
        FileStore.Content content = read("€€", 4);
        assertEquals("€", content.text);
        assertTrue(content.truncated);
        assertFalse(content.text.contains("\uFFFD"));
    }

    @Test
    public void utf8TruncationDropsPartialFourByteEmoji() throws Exception {
        FileStore.Content partial = read("🚀", 3);
        assertEquals("", partial.text);
        assertTrue(partial.truncated);
        assertFalse(partial.text.contains("\uFFFD"));

        FileStore.Content exact = read("🚀", 4);
        assertEquals("🚀", exact.text);
        assertFalse(exact.truncated);
    }

    @Test
    public void utf8FiveMegabyteBoundaryKeepsValidText() throws Exception {
        int chars = (int) (FileStore.MAX_EDITABLE_BYTES / 2) + 1;
        StringBuilder text = new StringBuilder(chars);
        for (int i = 0; i < chars; i++) {
            text.append('ا');
        }

        FileStore.Content content = read(text.toString(), FileStore.MAX_EDITABLE_BYTES);

        assertTrue(content.truncated);
        assertEquals((int) (FileStore.MAX_EDITABLE_BYTES / 2), content.text.length());
        assertFalse(content.text.contains("\uFFFD"));
        assertEquals('ا', content.text.charAt(0));
        assertEquals('ا', content.text.charAt(content.text.length() - 1));
    }

    @Test
    public void editableLimitIsFiveMegabytes() {
        assertEquals(5L * 1024L * 1024L, FileStore.MAX_EDITABLE_BYTES);
    }

    private static void assertRoundTrip(String text) throws Exception {
        FileStore.Content content = read(text, Long.MAX_VALUE);
        assertEquals(text, content.text);
        assertFalse(content.truncated);
    }

    private static FileStore.Content read(String text, long maxBytes) throws IOException {
        return FileStore.readUtf8(
                new ByteArrayInputStream(FileStore.encodeUtf8(text)), maxBytes);
    }

    private static FileStore.Doc doc(String name, String mime) {
        return new FileStore.Doc(name, mime, null, 0L, 0L, false);
    }

    private static FileStore.Doc docAt(String name, long modified) {
        return new FileStore.Doc(name, "text/plain", null, modified, 0L, false);
    }
}
