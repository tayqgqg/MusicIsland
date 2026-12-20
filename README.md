# Music Island (modul LSPosed)

Pil pemutar musik ala Dynamic Island di bawah notch, berjalan di dalam proses
`com.android.systemui` (dibuat untuk MIUI 12 / Android 10).

## Cara build (lewat GitHub, tanpa Android Studio)
1. Buat repo baru di GitHub, unggah seluruh isi folder ini (termasuk `.github/`).
2. Buka tab **Actions** > workflow **Build APK** > jalankan (atau tunggu otomatis setelah push).
3. Setelah selesai, unduh artifact `MusicIsland-debug` (isinya `app-debug.apk`).

Kalau build gagal karena dependency `de.robv.android.xposed:api:82` tidak ditemukan,
unduh `api-82.jar`, taruh di `app/libs/`, lalu di `app/build.gradle` ganti baris dependency dengan:
`compileOnly files('libs/api-82.jar')` dan hapus repo `api.xposed.info` di `settings.gradle`.

## Cara pakai
1. Pasang APK.
2. Buka LSPosed > Modul > **Music Island** > aktifkan, scope: **System UI** (`com.android.systemui`).
3. Restart SystemUI (`su -c killall com.android.systemui`) atau reboot.
4. Putar lagu. Pil muncul di bawah notch. Ketuk untuk memperluas (prev / play-pause / next).

## Perilaku
- Tampil saat lagu diputar, tetap 5 detik setelah pause, lalu hilang.
- Tersembunyi saat layar mati, layar terkunci, atau orientasi landscape.
- Sumber data: `MediaSessionManager` (semua pemutar musik yang memakai MediaSession).

## Penyesuaian (di `IslandController.java`)
- `TOP_OFFSET_DP`: geser posisi pil naik/turun.
- `PAUSE_GRACE_MS`, `AUTO_COLLAPSE_MS`: durasi tampil setelah pause dan waktu auto-kecil.
- Ukuran: lihat `buildUi()`.

## Debug
Lihat log LSPosed (tab Log) dan cari baris berawalan `MusicIsland:`.
Untuk melepas modul: matikan di LSPosed lalu restart SystemUI.
