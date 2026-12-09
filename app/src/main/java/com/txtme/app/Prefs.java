package com.txtme.app;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {

    static final int THEME_SYSTEM = 0;
    static final int THEME_LIGHT = 1;
    static final int THEME_DARK = 2;

    static final int MIN_FONT_SIZE = 10;
    static final int MAX_FONT_SIZE = 32;
    static final int DEFAULT_FONT_SIZE = 16;

    private static final String FILE = "txtme_prefs";
    private static final String KEY_THEME = "theme";
    private static final String KEY_FONT_SIZE = "font_size";
    private static final String KEY_MONOSPACE = "monospace";
    private static final String KEY_TREE_URI = "tree_uri";

    private final SharedPreferences sp;

    Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    int theme() {
        return sp.getInt(KEY_THEME, THEME_SYSTEM);
    }

    void setTheme(int value) {
        sp.edit().putInt(KEY_THEME, value).apply();
    }

    int fontSize() {
        return clampFontSize(sp.getInt(KEY_FONT_SIZE, DEFAULT_FONT_SIZE));
    }

    void setFontSize(int value) {
        sp.edit().putInt(KEY_FONT_SIZE, clampFontSize(value)).apply();
    }

    static int clampFontSize(int value) {
        return Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, value));
    }

    boolean monospace() {
        return sp.getBoolean(KEY_MONOSPACE, false);
    }

    void setMonospace(boolean value) {
        sp.edit().putBoolean(KEY_MONOSPACE, value).apply();
    }

    String treeUri() {
        return sp.getString(KEY_TREE_URI, null);
    }

    void setTreeUri(String value) {
        sp.edit().putString(KEY_TREE_URI, value).apply();
    }
}
