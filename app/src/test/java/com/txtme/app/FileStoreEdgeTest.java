package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class FileStoreEdgeTest {

    @Test
    public void emptyStreamIsNotTruncated() throws Exception {
        FileStore.Content content = FileStore.readUtf8(
                new ByteArrayInputStream(new byte[0]), 10);
        assertEquals("", content.text);
        assertFalse(content.truncated);
    }

    @Test
    public void zeroByteLimitTruncatesNonEmptyStream() throws Exception {
        FileStore.Content content = FileStore.readUtf8(
                new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)), 0);
        assertEquals("", content.text);
        assertTrue(content.truncated);
    }

    @Test
    public void snippetAtStartHasNoLeadingEllipsis() {
        String snippet = FileStore.snippet("needle at start", "needle");
        assertNotNull(snippet);
        assertTrue(snippet.startsWith("needle"));
        assertFalse(snippet.startsWith("\u2026"));
    }

    @Test
    public void snippetAtEndHasNoTrailingEllipsis() {
        String snippet = FileStore.snippet("text ends with needle", "needle");
        assertNotNull(snippet);
        assertTrue(snippet.endsWith("needle"));
        assertFalse(snippet.endsWith("\u2026"));
    }

    @Test
    public void longQueryIsBounded() {
        String query = "a".repeat(200);
        String snippet = FileStore.snippet("prefix " + query + " suffix", query);
        assertNotNull(snippet);
        assertTrue(snippet.contains(query.substring(0, 80)));
        assertTrue(snippet.length() <= 170);
    }

    @Test
    public void nameMatchTrimsQuery() {
        assertTrue(FileStore.nameMatches("notes.txt", "  note  "));
    }

    @Test
    public void formatSizeAtOneMegabyteBoundary() {
        assertEquals("1.0 MB", FileStore.formatSize(1024L * 1024L));
    }

    @Test(expected = IOException.class)
    public void missingInputStreamIsReported() throws Exception {
        FileStore.readUtf8(null, 10);
    }

    @Test(expected = IOException.class)
    public void streamReadFailureIsPropagated() throws Exception {
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("provider failure");
            }
        };
        FileStore.readUtf8(failing, 10);
    }

    @Test(expected = IOException.class)
    public void renameFailureIsReported() throws Exception {
        FileStore.requireRenamed(null);
    }
}
