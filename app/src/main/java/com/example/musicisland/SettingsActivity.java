package com.example.musicisland;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Halaman pengaturan Music Island. Perubahan langsung dikirim ke SystemUI lewat broadcast. */
public class SettingsActivity extends Activity {
    private SharedPreferences sp;
    private LinearLayout box;
    private final Cfg d = new Cfg();

    @SuppressWarnings({"deprecation", "WorldReadableFiles"})
    private SharedPreferences openPrefs() {
        try {
            return getSharedPreferences(Cfg.FILE, MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            Toast.makeText(this, "Modul belum aktif di LSPosed, pengaturan tidak bisa dibaca SystemUI",
                    Toast.LENGTH_LONG).show();
            return getSharedPreferences(Cfg.FILE, MODE_PRIVATE);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = openPrefs();
        ScrollView sv = new ScrollView(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(32), dp(20), dp(40));
        sv.addView(box);
        setContentView(sv);

        TextView h = new TextView(this);
        h.setText("Music Island");
        h.setTextSize(24);
        box.addView(h);

        section("Posisi & ukuran");
        slider("Geser vertikal", Cfg.K_OFFSET, -20, 40, d.offsetDp, " dp");
        slider("Skala keseluruhan", Cfg.K_SIZE, 70, 150, d.sizePct, " %");

        section("Pil kecil");
        slider("Lebar pil", Cfg.K_PILL_W, 80, 240, d.pillWidthDp, " dp");
        slider("Tinggi pil (panjang)", Cfg.K_PILL_H, 24, 64, d.pillHeightDp, " dp");

        section("Kartu (saat diperluas)");
        slider("Lebar kartu", Cfg.K_CARD_W, 240, 400, d.cardWidthDp, " dp");
        slider("Tinggi kartu (panjang)", Cfg.K_CARD_H, 120, 260, d.cardHeightDp, " dp");

        section("Warna");
        colorField("Latar pil", Cfg.K_BG, d.bgRgb);
        toggle("Gradien warna dari sampul album", Cfg.K_GRADIENT, d.gradient);
        slider("Transparansi latar (opasitas)", Cfg.K_BG_ALPHA, 30, 100, d.bgAlpha, " %");
        colorField("Teks & ikon", Cfg.K_TEXT, d.textRgb);
        colorField("Equalizer", Cfg.K_ACCENT, d.accentRgb);

        section("Animasi");
        choice("Gaya animasi", Cfg.K_ANIM_STYLE, Cfg.ANIM_NAMES, d.animStyle);
        slider("Kecepatan animasi", Cfg.K_ANIM_SPEED, 50, 200, d.animSpeedPct, " %");

        section("Notifikasi");
        toggle("Tampilkan notifikasi sebagai pil (menggantikan heads-up bawaan)", Cfg.K_NOTIF_PILL, d.notifPill);
        slider("Lama pil notifikasi", Cfg.K_NOTIF_SEC, 2, 15, d.notifSec, " dtk");
        toggle("Perluas notifikasi: geser ke bawah atau tahan (balas cepat & tombol aksi)", Cfg.K_NOTIF_EXPAND, d.notifExpand);

        section("Perilaku");
        toggle("Sembunyikan pil musik saat aplikasi pemutarnya terbuka", Cfg.K_HIDE_IN_APP, d.hideInApp);
        slider("Tetap tampil setelah pause", Cfg.K_PAUSE, 0, 30, d.pauseSec, " dtk");
        slider("Auto-kecil setelah diperluas", Cfg.K_COLLAPSE, 2, 30, d.collapseSec, " dtk");
        toggle("Tap layar di luar pil untuk mengecilkan", Cfg.K_OUTSIDE, d.outside);
        toggle("Sembunyikan saat landscape", Cfg.K_LANDSCAPE, d.hideLandscape);
        toggle("Beri jalan untuk notifikasi heads-up (pil muncul lagi setelahnya)", Cfg.K_AVOID_HUN, d.avoidHeadsUp);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(24), 0, 0);
        Button preview = new Button(this);
        preview.setText("Pratinjau");
        preview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                notifyReload(true);
            }
        });
        Button demo = new Button(this);
        demo.setText("Coba animasi");
        demo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                notifyReload(true, true);
            }
        });
        Button demoNotif = new Button(this);
        demoNotif.setText("Coba notifikasi");
        demoNotif.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Cfg.ACTION_RELOAD);
                i.putExtra("preview", false);
                i.putExtra("demo_notif", true);
                sendBroadcast(i);
            }
        });
        Button reset = new Button(this);
        reset.setText("Reset");
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sp.edit().clear().commit();
                notifyReload(true);
                recreate();
            }
        });
        row.addView(preview);
        row.addView(demo);
        row.addView(demoNotif);
        row.addView(reset);
        box.addView(row);

        TextView note = new TextView(this);
        note.setText("Perubahan diterapkan langsung. Kalau tidak berubah, restart SystemUI: su -c killall com.android.systemui");
        note.setTextSize(12);
        note.setPadding(0, dp(16), 0, 0);
        box.addView(note);
    }

    private void section(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setPadding(0, dp(24), 0, 0);
        box.addView(t);
    }

    private void notifyReload(boolean preview) {
        notifyReload(preview, false);
    }

    /** demo = pil otomatis membuka lalu menutup supaya animasinya kelihatan. */
    private void notifyReload(boolean preview, boolean demo) {
        Intent i = new Intent(Cfg.ACTION_RELOAD);
        i.putExtra("preview", preview);
        i.putExtra("demo", demo);
        sendBroadcast(i);
    }

    private void choice(String label, final String key, String[] names, final int def) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setPadding(0, dp(14), 0, 0);
        box.addView(tv);
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(ad);
        int cur = Math.max(0, Math.min(names.length - 1, sp.getInt(key, def)));
        spinner.setSelection(cur, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (sp.getInt(key, def) == pos) return;
                sp.edit().putInt(key, pos).commit();
                notifyReload(true, true);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        box.addView(spinner);
    }

    private void slider(final String label, final String key, final int min, final int max,
                        int def, final String unit) {
        int cur = sp.getInt(key, def);
        final TextView tv = new TextView(this);
        tv.setText(label + ": " + cur + unit);
        tv.setPadding(0, dp(14), 0, 0);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, cur - min)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                tv.setText(label + ": " + (p + min) + unit);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                sp.edit().putInt(key, s.getProgress() + min).commit();
                notifyReload(true, Cfg.K_ANIM_SPEED.equals(key));
            }
        });
        box.addView(tv);
        box.addView(sb);
    }

    private void colorField(String label, final String key, int defRgb) {
        int cur = sp.getInt(key, defRgb) & 0xFFFFFF;
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setPadding(0, dp(14), 0, 0);
        box.addView(tv);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final View sw = new View(this);
        sw.setBackgroundColor(0xFF000000 | cur);
        row.addView(sw, new LinearLayout.LayoutParams(dp(36), dp(36)));
        EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("#RRGGBB");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setText(String.format("#%06X", cur));
        et.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                String t = e.toString().trim();
                if (t.matches("#[0-9A-Fa-f]{6}")) {
                    int rgb = Color.parseColor(t) & 0xFFFFFF;
                    sw.setBackgroundColor(0xFF000000 | rgb);
                    sp.edit().putInt(key, rgb).commit();
                    notifyReload(false);
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        row.addView(et, lp);
        box.addView(row);
    }

    private void toggle(String label, final String key, boolean def) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setChecked(sp.getBoolean(key, def));
        s.setPadding(0, dp(14), 0, 0);
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                sp.edit().putBoolean(key, on).commit();
                notifyReload(false);
            }
        });
        box.addView(s);
    }
}
