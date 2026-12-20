package com.example.musicisland;

import android.content.SharedPreferences;

/** Pengaturan modul. Dibaca di SystemUI lewat XSharedPreferences, ditulis oleh SettingsActivity. */
final class Cfg {
    static final String PKG = "com.example.musicisland";
    static final String FILE = "settings";
    static final String ACTION_RELOAD = "com.example.musicisland.RELOAD";

    static final String K_OFFSET = "offset_dp";
    static final String K_SIZE = "size_pct";
    static final String K_BG = "bg_rgb";
    static final String K_BG_ALPHA = "bg_alpha";
    static final String K_TEXT = "text_rgb";
    static final String K_ACCENT = "accent_rgb";
    static final String K_PAUSE = "pause_sec";
    static final String K_COLLAPSE = "collapse_sec";
    static final String K_OUTSIDE = "outside_collapse";
    static final String K_LANDSCAPE = "hide_landscape";

    int offsetDp = 0;       // geser vertikal (dp), negatif = naik
    int sizePct = 100;      // skala ukuran pil
    int bgRgb = 0x000000;
    int bgAlpha = 100;      // 30..100 (%)
    int textRgb = 0xFFFFFF;
    int accentRgb = 0x1ED760;
    int pauseSec = 5;       // lama pil tetap tampil setelah pause
    int collapseSec = 6;    // auto-kecil setelah diperluas
    boolean outside = true; // tap layar di luar pil -> mengecil
    boolean hideLandscape = true;

    static Cfg from(SharedPreferences p) {
        Cfg c = new Cfg();
        c.offsetDp = p.getInt(K_OFFSET, c.offsetDp);
        c.sizePct = p.getInt(K_SIZE, c.sizePct);
        c.bgRgb = p.getInt(K_BG, c.bgRgb);
        c.bgAlpha = p.getInt(K_BG_ALPHA, c.bgAlpha);
        c.textRgb = p.getInt(K_TEXT, c.textRgb);
        c.accentRgb = p.getInt(K_ACCENT, c.accentRgb);
        c.pauseSec = p.getInt(K_PAUSE, c.pauseSec);
        c.collapseSec = p.getInt(K_COLLAPSE, c.collapseSec);
        c.outside = p.getBoolean(K_OUTSIDE, c.outside);
        c.hideLandscape = p.getBoolean(K_LANDSCAPE, c.hideLandscape);
        if (c.sizePct < 50) c.sizePct = 50;
        if (c.sizePct > 200) c.sizePct = 200;
        return c;
    }

    int bgColor() {
        int a = Math.round(Math.max(0, Math.min(100, bgAlpha)) * 2.55f);
        return (a << 24) | (bgRgb & 0xFFFFFF);
    }

    int textColor() { return 0xFF000000 | (textRgb & 0xFFFFFF); }

    int accentColor() { return 0xFF000000 | (accentRgb & 0xFFFFFF); }
}
