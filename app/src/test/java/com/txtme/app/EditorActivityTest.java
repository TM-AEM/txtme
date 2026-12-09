package com.txtme.app;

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
}
