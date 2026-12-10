package com.txtme.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

public class AccessibilityResourcesTest {

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    @Test
    public void accessibilityStringsExistInEnglishAndArabic() throws Exception {
        Map<String, String> en = loadStrings("values/strings.xml");
        Map<String, String> ar = loadStrings("values-ar/strings.xml");

        String[] requiredLocalized = {
                "untitled",
                "font_size_decrease",
                "font_size_increase",
                "monospace",
                "share",
                "page_prev",
                "page_next",
                "clear_search",
                "file_name_hint",
                "back",
                "search",
                "new_file",
                "more",
                "file",
                "read_only",
                "pick_folder",
                "open",
                "later",
                "draft_recover_title",
                "draft_recover_message",
                "draft_conflict_message",
                "draft_unavailable_message",
                "draft_restore",
                "draft_discard",
                "draft_use",
                "draft_save_copy",
                "draft_view",
                "draft_restored",
                "draft_source_unavailable",
                "draft_main_message"
        };

        for (String key : requiredLocalized) {
            assertTrue("Missing English string: " + key, en.containsKey(key) && !en.get(key).trim().isEmpty());
            assertTrue("Missing Arabic string: " + key, ar.containsKey(key) && !ar.get(key).trim().isEmpty());
        }

        assertFalse(en.get("font_down_symbol").trim().isEmpty());
        assertFalse(en.get("font_up_symbol").trim().isEmpty());
        assertFalse(en.get("page_prev_symbol").trim().isEmpty());
        assertFalse(en.get("page_next_symbol").trim().isEmpty());
    }

    @Test
    public void editorLayoutMeetsAccessibilityTargetsAndLabels() throws Exception {
        Document doc = parseXml("layout/activity_editor.xml");
        Map<String, String> en = loadStrings("values/strings.xml");
        Map<String, String> ar = loadStrings("values-ar/strings.xml");

        Element title = findById(doc, "title");
        assertNotNull(title);
        assertEquals("@id/editor", title.getAttributeNS(ANDROID_NS, "labelFor"));
        assertEquals("@string/untitled", title.getAttributeNS(ANDROID_NS, "text"));

        Element editor = findById(doc, "editor");
        assertNotNull(editor);
        assertEquals("", editor.getAttributeNS(ANDROID_NS, "hint"));

        String[] interactiveButtons = {
                "btnBack",
                "btnMonospace",
                "btnFontDown",
                "btnFontUp",
                "btnShare",
                "btnPagePrev",
                "btnPageNext"
        };
        for (String id : interactiveButtons) {
            Element view = findById(doc, id);
            assertNotNull("Missing view: " + id, view);
            assertMin48dp(id, view);
            assertLocalizedContentDescription(id, view, en, ar);
        }

        Element fontDown = findById(doc, "btnFontDown");
        assertEquals("true", fontDown.getAttributeNS(ANDROID_NS, "clickable"));
        assertEquals("true", fontDown.getAttributeNS(ANDROID_NS, "focusable"));
        assertEquals("@string/font_down_symbol", fontDown.getAttributeNS(ANDROID_NS, "text"));

        Element fontUp = findById(doc, "btnFontUp");
        assertEquals("true", fontUp.getAttributeNS(ANDROID_NS, "clickable"));
        assertEquals("true", fontUp.getAttributeNS(ANDROID_NS, "focusable"));
        assertEquals("@string/font_up_symbol", fontUp.getAttributeNS(ANDROID_NS, "text"));

        Element pagePrev = findById(doc, "btnPagePrev");
        assertEquals("true", pagePrev.getAttributeNS(ANDROID_NS, "clickable"));
        assertEquals("true", pagePrev.getAttributeNS(ANDROID_NS, "focusable"));

        Element pageNext = findById(doc, "btnPageNext");
        assertEquals("true", pageNext.getAttributeNS(ANDROID_NS, "clickable"));
        assertEquals("true", pageNext.getAttributeNS(ANDROID_NS, "focusable"));
    }

    @Test
    public void mainLayoutMeetsAccessibilityTargetsAndLabels() throws Exception {
        Document doc = parseXml("layout/activity_main.xml");
        Map<String, String> en = loadStrings("values/strings.xml");
        Map<String, String> ar = loadStrings("values-ar/strings.xml");

        String[] interactiveButtons = {"btnSearch", "btnAdd", "btnMore", "btnClearSearch"};
        for (String id : interactiveButtons) {
            Element view = findById(doc, id);
            assertNotNull("Missing view: " + id, view);
            assertMin48dp(id, view);
            assertLocalizedContentDescription(id, view, en, ar);
        }

        Element searchInput = findById(doc, "searchInput");
        assertNotNull(searchInput);
        assertEquals("@string/search_hint", searchInput.getAttributeNS(ANDROID_NS, "hint"));
    }

    @Test
    public void itemFileIconHasLocalizedContentDescription() throws Exception {
        Document doc = parseXml("layout/item_file.xml");
        NodeList images = doc.getElementsByTagName("ImageView");
        assertEquals(1, images.getLength());
        Element icon = (Element) images.item(0);
        assertEquals("@string/file", icon.getAttributeNS(ANDROID_NS, "contentDescription"));
    }

    private static void assertMin48dp(String id, Element view) {
        int width = parseDp(view.getAttributeNS(ANDROID_NS, "layout_width"));
        int height = parseDp(view.getAttributeNS(ANDROID_NS, "layout_height"));
        assertTrue(id + " width must be >= 48dp, was " + width, width >= 48);
        assertTrue(id + " height must be >= 48dp, was " + height, height >= 48);
    }

    private static void assertLocalizedContentDescription(
            String id, Element view, Map<String, String> en, Map<String, String> ar) {
        String desc = view.getAttributeNS(ANDROID_NS, "contentDescription");
        assertTrue(id + " must use @string/ contentDescription, was: " + desc,
                desc != null && desc.startsWith("@string/"));
        String key = desc.substring("@string/".length());
        assertTrue(id + " missing en string: " + key, en.containsKey(key));
        assertTrue(id + " missing ar string: " + key, ar.containsKey(key));
    }

    private static int parseDp(String value) {
        assertNotNull(value);
        assertTrue("Expected dp dimension, got: " + value, value.endsWith("dp"));
        return Integer.parseInt(value.substring(0, value.length() - 2));
    }

    private static Element findById(Document doc, String id) {
        String expected = "@+id/" + id;
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (expected.equals(el.getAttributeNS(ANDROID_NS, "id"))) {
                return el;
            }
        }
        return null;
    }

    private static Map<String, String> loadStrings(String relativePath) throws Exception {
        Document doc = parseXml(relativePath);
        NodeList nodes = doc.getElementsByTagName("string");
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            map.put(el.getAttribute("name"), el.getTextContent());
        }
        return map;
    }

    private static Document parseXml(String relativePath) throws Exception {
        File resFile = resolveResFile(relativePath);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(resFile);
    }

    private static File resolveResFile(String relativePath) {
        File direct = new File("src/main/res", relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromRoot = new File("app/src/main/res", relativePath);
        if (fromRoot.isFile()) {
            return fromRoot;
        }
        throw new IllegalStateException("Could not find resource file: " + relativePath
                + " from " + new File(".").getAbsolutePath());
    }
}
