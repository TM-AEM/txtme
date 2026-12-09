package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FontAndSharingTest {

    @Test
    public void fontSizeIsClampedToInclusiveRange() {
        assertEquals(10, Prefs.MIN_FONT_SIZE);
        assertEquals(32, Prefs.MAX_FONT_SIZE);
        assertEquals(16, Prefs.DEFAULT_FONT_SIZE);

        assertEquals(Prefs.MIN_FONT_SIZE, Prefs.clampFontSize(0));
        assertEquals(Prefs.MIN_FONT_SIZE, Prefs.clampFontSize(9));
        assertEquals(Prefs.MIN_FONT_SIZE, Prefs.clampFontSize(Prefs.MIN_FONT_SIZE));
        assertEquals(16, Prefs.clampFontSize(16));
        assertEquals(Prefs.MAX_FONT_SIZE, Prefs.clampFontSize(Prefs.MAX_FONT_SIZE));
        assertEquals(Prefs.MAX_FONT_SIZE, Prefs.clampFontSize(33));
        assertEquals(Prefs.MAX_FONT_SIZE, Prefs.clampFontSize(100));
    }

    @Test
    public void shareTextLimitProtectsBinder() {
        assertTrue(EditorActivity.canShareTextInline(0));
        assertTrue(EditorActivity.canShareTextInline(EditorActivity.MAX_SHARE_TEXT_CHARS));
        assertFalse(EditorActivity.canShareTextInline(EditorActivity.MAX_SHARE_TEXT_CHARS + 1));
    }

    @Test
    public void shareUsesPlainTextMime() {
        assertEquals("text/plain", EditorActivity.SHARE_MIME_TYPE);
    }

    @Test
    public void themeValuesAreDistinct() {
        assertNotEquals(Prefs.THEME_SYSTEM, Prefs.THEME_LIGHT);
        assertNotEquals(Prefs.THEME_SYSTEM, Prefs.THEME_DARK);
        assertNotEquals(Prefs.THEME_LIGHT, Prefs.THEME_DARK);
    }
}
