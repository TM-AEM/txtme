package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class IntegrationTest {

    @Test
    public void textMimeAcceptsTextAndNull() {
        assertTrue(MainActivity.isTextMime(null));
        assertTrue(MainActivity.isTextMime("text/plain"));
        assertTrue(MainActivity.isTextMime("text/html"));
        assertTrue(MainActivity.isTextMime("text/plain;charset=utf-8"));
        assertTrue(MainActivity.isTextMime("TEXT/PLAIN"));
        assertFalse(MainActivity.isTextMime("application/pdf"));
        assertFalse(MainActivity.isTextMime("image/png"));
    }

    @Test
    public void extraTextIsPreferredOverClipText() {
        assertEquals("extra", MainActivity.firstNonEmpty("extra", "clip"));
        assertEquals("clip", MainActivity.firstNonEmpty(null, "clip"));
        assertEquals("clip", MainActivity.firstNonEmpty("", "clip"));
    }

    @Test
    public void sharedTextPreservesArabicEmojiUrlsAndNewlines() {
        String text = "مرحبا 🚀\nhttps://example.com\nسطر أخير";
        assertEquals(text, MainActivity.firstNonEmpty(text));
        assertEquals(text, MainActivity.firstNonEmpty(null, text));
    }

    @Test
    public void emptyClipItemsAreSkipped() {
        assertEquals("second", MainActivity.firstNonEmpty(null, "", null, "second"));
        assertNull(MainActivity.firstNonEmpty(null, "", null));
        assertNull(MainActivity.firstNonEmpty(null));
    }

    @Test
    public void sharedTextIsNotTrimmed() {
        assertEquals("  ", MainActivity.firstNonEmpty("  "));
    }
}
