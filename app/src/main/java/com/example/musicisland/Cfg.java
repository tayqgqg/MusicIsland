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
    static final String K_PILL_W = "pill_w_dp";
    static final String K_PILL_H = "pill_h_dp";
    static final String K_CARD_W = "card_w_dp";
    static final String K_CARD_H = "card_h_dp";
    static final String K_GRADIENT = "gradient";
    static final String K_NOTIF_PILL = "notif_pill";
    static final String K_NOTIF_SEC = "notif_sec";
    static final String K_NOTIF_EXPAND = "notif_expand";
    static final String K_HIDE_IN_APP = "hide_in_app";
    static final String K_AVOID_HUN = "avoid_hun";
    static final String K_ANIM_STYLE = "anim_style";
    static final String K_ANIM_SPEED = "anim_speed";

    /** Urutan harus sama dengan tabel ANIM di IslandController. */
    static final String[] ANIM_NAMES = {
            "iOS (pegas, membal halus)",
            "OxygenOS (lembut, nyaris tanpa membal)",
            "One UI (ease-out tanpa membal)",
            "HyperOS (pegas membal)",
            "Pixel / Material (seimbang)",
            "Tanpa animasi"
    };
    static final int ANIM_NONE = 5;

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
    int pillWidthDp = 130;  // lebar pil kecil
    int pillHeightDp = 34;  // tinggi ("panjang") pil kecil
    int cardWidthDp = 330;  // lebar kartu saat diperluas
    int cardHeightDp = 165; // tinggi kartu saat diperluas
    boolean gradient = true; // gradien warna dari sampul album
    boolean notifPill = true;    // notifikasi heads-up ditampilkan sebagai pil
    int notifSec = 5;            // lama pil notifikasi tampil
    boolean hideInApp = true;    // pil musik hilang selagi aplikasi pemutarnya terbuka
    boolean notifExpand = true;  // geser ke bawah / tahan: perluas notifikasi (balas, aksi)
    boolean avoidHeadsUp = true; // sembunyikan pil selagi ada notifikasi heads-up
    int animStyle = 0;      // indeks ANIM_NAMES
    int animSpeedPct = 100; // 50..200, makin besar makin cepat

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
        c.pillWidthDp = p.getInt(K_PILL_W, c.pillWidthDp);
        c.pillHeightDp = p.getInt(K_PILL_H, c.pillHeightDp);
        c.cardWidthDp = p.getInt(K_CARD_W, c.cardWidthDp);
        c.cardHeightDp = p.getInt(K_CARD_H, c.cardHeightDp);
        c.gradient = p.getBoolean(K_GRADIENT, c.gradient);
        c.notifPill = p.getBoolean(K_NOTIF_PILL, c.notifPill);
        c.notifSec = p.getInt(K_NOTIF_SEC, c.notifSec);
        c.notifExpand = p.getBoolean(K_NOTIF_EXPAND, c.notifExpand);
        c.hideInApp = p.getBoolean(K_HIDE_IN_APP, c.hideInApp);
        if (c.notifSec < 2) c.notifSec = 2;
        if (c.notifSec > 30) c.notifSec = 30;
        c.avoidHeadsUp = p.getBoolean(K_AVOID_HUN, c.avoidHeadsUp);
        c.animStyle = p.getInt(K_ANIM_STYLE, c.animStyle);
        c.animSpeedPct = p.getInt(K_ANIM_SPEED, c.animSpeedPct);
        if (c.animStyle < 0 || c.animStyle >= ANIM_NAMES.length) c.animStyle = 0;
        if (c.animSpeedPct < 25) c.animSpeedPct = 25;
        if (c.animSpeedPct > 300) c.animSpeedPct = 300;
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
