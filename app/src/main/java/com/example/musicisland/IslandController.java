package com.example.musicisland;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Region;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.Rating;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Pil pemutar musik ala Dynamic Island, berjalan di proses SystemUI. */
public class IslandController {
    private static final String TAG = "MusicIsland: ";
    /** TYPE_STATUS_BAR_PANEL (API tersembunyi, jadi pakai angkanya). Alternatif: 2006 (TYPE_SYSTEM_OVERLAY). */
    private static final int WINDOW_TYPE = 2014;

    /**
     * Tabel gaya animasi (urutan = Cfg.ANIM_NAMES). Kolom: response buka, damping buka,
     * response tutup, damping tutup, skala awal isi kartu.
     * Response lebih kecil = lebih cepat; damping 1 = tanpa membal, makin kecil makin membal.
     */
    private static final float[][] ANIM = {
            {0.42f, 0.78f, 0.36f, 0.88f, 0.90f}, // iOS
            {0.46f, 0.90f, 0.40f, 0.95f, 0.94f}, // OxygenOS
            {0.40f, 1.00f, 0.34f, 1.00f, 0.96f}, // One UI
            {0.52f, 0.60f, 0.42f, 0.72f, 0.85f}, // HyperOS
            {0.44f, 0.82f, 0.38f, 0.90f, 0.92f}, // Pixel / Material
            {0.30f, 1.00f, 0.30f, 1.00f, 1.00f}, // tanpa animasi (tidak dipakai)
    };

    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private MediaSessionManager msm;
    private KeyguardManager km;

    private Cfg cfg = new Cfg();

    /** root = isi window (transparan); island = pil/kartu yang dipotong dengan outline animasi. */
    private FrameLayout root, island;
    private View shade;
    private LinearLayout collapsedRow, expandedCard, controlsRow;
    private ImageView coverSmall, coverBig;
    private TextView titleSmall, titleBig, artistBig, elapsedView, durationView;
    private EqView eqSmall, eqBig;
    private IconView btnLike, btnPrev, btnPlay, btnNext, btnShuffle;
    private ProgressView progress;
    private GradientDrawable bg, shadeBg;
    private WindowManager.LayoutParams lp;

    // ---- animasi pegas (spring) ala iOS
    /** Ruang kosong di sisi window selama animasi, supaya overshoot pegas tidak terpotong. */
    private int margin;
    private int cardW, cardH, pillW, pillH, panelRadius;
    private boolean shadeOn, animating;
    /** true = window tidak pernah diubah ukurannya; area sentuh dibatasi lewat touchable region. */
    private boolean fixedWindow;
    private Object insetsProxy;
    private long lastFrameNanos;
    private float visW, visH, visR;
    private final Spring pSpring = new Spring(); // 0 = pil, 1 = kartu
    private final Spring wSpring = new Spring(); // lebar pil (berubah mengikuti judul)

    /** Pegas teredamp sederhana: x'' = -k(x - target) - c x'. */
    private static final class Spring {
        float x, v, target;
        float k = 300f, c = 30f;
        float restDelta = 0.002f, restSpeed = 0.02f;

        void tune(float response, float dampingRatio) {
            float w = (float) (2 * Math.PI / response);
            k = w * w;
            c = 2f * dampingRatio * w;
        }

        void snap(float value) {
            x = value;
            target = value;
            v = 0f;
        }

        void step(float dt) {
            final float h = 1f / 240f;
            while (dt > 0f) {
                float d = Math.min(h, dt);
                v += (-k * (x - target) - c * v) * d;
                x += v * d;
                dt -= d;
            }
        }

        boolean atRest() {
            return Math.abs(x - target) < restDelta && Math.abs(v) < restSpeed;
        }
    }

    // ---- pil notifikasi
    private LinearLayout notifRow;
    private ImageView notifIcon;
    private TextView notifTitle, notifText;
    private final Spring nSpring = new Spring(); // 0 = tidak ada notifikasi, 1 = pil notifikasi
    private boolean notifVisible, musicShown;
    private PendingIntent notifIntent;
    private int notifW, notifH;
    private long swipeAt;
    private float downY;

    private boolean headsUp;
    private Object hunMgr;
    private int hunIdle;
    private long hunSince;
    private boolean started, attached, expanded;
    private boolean screenOn = true, portrait = true;
    private boolean playing, wasPlaying, liked, shuffleOn;
    private long pausedSince, previewUntil, lastDuration;
    private int artColor;

    private final List<MediaController> controllers = new ArrayList<>();
    private MediaController current;
    private String title = "", artist = "";
    private Bitmap art;

    /** Dipakai hook HeadsUpManager di MainHook. */
    static volatile IslandController instance;

    public IslandController(Context context) {
        this.ctx = context;
        instance = this;
        wSpring.restDelta = 0.3f;
        wSpring.restSpeed = 4f;
        wSpring.tune(0.40f, 0.85f);
        pSpring.tune(0.36f, 0.88f);
    }

    private void log(String s) {
        try {
            XposedBridge.log(TAG + s);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ start

    public void start() {
        try {
            wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) screenOn = pm.isInteractive();
            portrait = ctx.getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;

            cfg = loadCfg();
            buildUi();

            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            f.addAction(Cfg.ACTION_RELOAD);
            ctx.registerReceiver(receiver, f);
            ctx.registerComponentCallbacks(componentCallbacks);

            msm.addOnActiveSessionsChangedListener(sessionsListener, (ComponentName) null, handler);
            started = true;
            setControllers(msm.getActiveSessions((ComponentName) null));
            log("started");
        } catch (Throwable t) {
            log("gagal start: " + t);
        }
    }

    private Cfg loadCfg() {
        try {
            XSharedPreferences p = new XSharedPreferences(Cfg.PKG, Cfg.FILE);
            p.makeWorldReadable();
            p.reload();
            return Cfg.from(p);
        } catch (Throwable t) {
            log("gagal baca pengaturan: " + t);
            return new Cfg();
        }
    }

    /** Dipanggil saat SettingsActivity mengirim broadcast. */
    private void reload() {
        cfg = loadCfg();
        detach();
        buildUi();
        bindViews();
        applyVisibility();
    }

    // ------------------------------------------------------------------ listeners

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (a == null) return;
            if (Cfg.ACTION_RELOAD.equals(a)) {
                handler.removeCallbacks(demoOpen);
                handler.removeCallbacks(demoClose);
                handler.removeCallbacks(demoNotif);
                if (i.getBooleanExtra("preview", false)) {
                    previewUntil = SystemClock.uptimeMillis() + 7000;
                }
                reload();
                if (i.getBooleanExtra("demo_notif", false)) {
                    handler.postDelayed(demoNotif, 600);
                }
                if (i.getBooleanExtra("demo", false)) {
                    handler.postDelayed(demoOpen, 600);
                    handler.postDelayed(demoClose, 3600);
                }
                return;
            }
            if (Intent.ACTION_SCREEN_OFF.equals(a)) screenOn = false;
            else if (Intent.ACTION_SCREEN_ON.equals(a)) screenOn = true;
            applyVisibility();
        }
    };

    private final ComponentCallbacks componentCallbacks = new ComponentCallbacks() {
        @Override
        public void onConfigurationChanged(Configuration newConfig) {
            portrait = newConfig.orientation != Configuration.ORIENTATION_LANDSCAPE;
            applyVisibility();
        }

        @Override
        public void onLowMemory() {
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> list) {
                    setControllers(list);
                }
            };

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata m) {
            update();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState s) {
            update();
        }

        @Override
        public void onSessionDestroyed() {
            try {
                setControllers(msm.getActiveSessions((ComponentName) null));
            } catch (Throwable t) {
                log("gagal membaca sesi media: " + t);
            }
        }
    };

    private final Runnable applyRunnable = new Runnable() {
        @Override
        public void run() {
            applyVisibility();
        }
    };

    /** Dipakai tombol "Coba animasi": buka lalu tutup otomatis. */
    private final Runnable demoOpen = new Runnable() {
        @Override
        public void run() {
            if (attached) setExpanded(true);
        }
    };

    private final Runnable demoClose = new Runnable() {
        @Override
        public void run() {
            if (attached && expanded) setExpanded(false);
        }
    };

    // ------------------------------------------------------------------ heads-up

    /** Dipanggil dari hook HeadsUpManager (thread mana pun). added=false untuk penghapusan. */
    void onHeadsUp(final Object mgr, final boolean added) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (!cfg.avoidHeadsUp) return;
                if (mgr != null) hunMgr = mgr;
                if (added) {
                    headsUp = true;
                    hunSince = SystemClock.uptimeMillis();
                    hunIdle = 0;
                    applyVisibility();
                }
                if (headsUp) {
                    handler.removeCallbacks(hunPoll);
                    handler.postDelayed(hunPoll, added ? 500 : 150);
                }
            }
        });
    }

    private Boolean readPinned() {
        Object m = hunMgr;
        if (m == null) return null;
        try {
            return (Boolean) XposedHelpers.callMethod(m, "hasPinnedHeadsUp");
        } catch (Throwable ignored) {
        }
        try {
            return (Boolean) XposedHelpers.callMethod(m, "hasHeadsUp");
        } catch (Throwable ignored) {
        }
        return null;
    }

    private final Runnable hunPoll = new Runnable() {
        @Override
        public void run() {
            if (!headsUp) return;
            long age = SystemClock.uptimeMillis() - hunSince;
            Boolean pinned = readPinned();
            boolean done;
            if (pinned == null) {
                done = age > 6500; // tidak bisa membaca status: tebak lama tampil heads-up
            } else {
                hunIdle = pinned ? 0 : hunIdle + 1;
                done = hunIdle >= 2;
            }
            if (age > 15000) done = true;
            if (done) {
                headsUp = false;
                applyVisibility();
            } else {
                handler.postDelayed(this, 300);
            }
        }
    };

    // ------------------------------------------------------------------ pil notifikasi

    private boolean allowedNow() {
        boolean locked = false;
        try {
            locked = km != null && km.isKeyguardLocked();
        } catch (Throwable ignored) {
        }
        return started && screenOn && !locked && !(cfg.hideLandscape && !portrait);
    }

    private static boolean skipCategory(String c) {
        return Notification.CATEGORY_CALL.equals(c) || Notification.CATEGORY_ALARM.equals(c)
                || Notification.CATEGORY_NAVIGATION.equals(c) || Notification.CATEGORY_TRANSPORT.equals(c)
                || Notification.CATEGORY_PROGRESS.equals(c) || Notification.CATEGORY_SERVICE.equals(c);
    }

    /**
     * Dipanggil dari hook HeadsUpManager.showNotification. Return true kalau pil mengambil alih
     * notifikasi ini; heads-up bawaan lalu dilewati. Telepon, alarm, navigasi, notifikasi
     * berjalan (ongoing), dan yang punya full-screen intent tetap memakai tampilan bawaan.
     */
    boolean takeOver(Object entry) {
        try {
            if (!cfg.notifPill || !allowedNow() || root == null) return false;
            Object o = null;
            try {
                o = XposedHelpers.callMethod(entry, "getSbn");
            } catch (Throwable ignored) {
            }
            if (o == null) {
                try {
                    o = XposedHelpers.getObjectField(entry, "notification");
                } catch (Throwable ignored) {
                }
            }
            if (!(o instanceof StatusBarNotification)) return false;
            final StatusBarNotification sbn = (StatusBarNotification) o;
            final Notification n = sbn.getNotification();
            if (n == null || sbn.isOngoing() || n.fullScreenIntent != null) return false;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;
            if (skipCategory(n.category)) return false;
            Bundle ex = n.extras;
            if (ex == null) return false;
            CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence x = ex.getCharSequence(Notification.EXTRA_TEXT);
            if (x == null) x = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (TextUtils.isEmpty(t) && TextUtils.isEmpty(x)) return false;
            if (TextUtils.isEmpty(t)) {
                try {
                    t = ctx.getPackageManager().getApplicationLabel(
                            ctx.getPackageManager().getApplicationInfo(sbn.getPackageName(), 0));
                } catch (Throwable ignored) {
                }
            }
            final CharSequence title = t, text = x;
            handler.post(new Runnable() {
                @Override
                public void run() {
                    Drawable d = null;
                    boolean tinted = false;
                    try {
                        Icon li = n.getLargeIcon();
                        if (li != null) d = li.loadDrawable(ctx);
                    } catch (Throwable ignored) {
                    }
                    if (d == null) {
                        try {
                            Icon si = n.getSmallIcon();
                            if (si != null) {
                                d = si.loadDrawable(ctx);
                                tinted = true;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    showNotif(title, text, d, tinted, n.contentIntent);
                }
            });
            return true;
        } catch (Throwable t) {
            log("takeOver gagal: " + t);
            return false;
        }
    }

    private void showNotif(CharSequence title, CharSequence text, Drawable icon, boolean tinted,
                           PendingIntent pi) {
        if (root == null || !started) return;
        notifIntent = pi;
        notifTitle.setText(title == null ? "" : title);
        notifText.setText(text == null ? "" : text);
        notifText.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        if (tinted) {
            int pd = dp(8);
            notifIcon.setPadding(pd, pd, pd, pd);
            notifIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            notifIcon.setColorFilter(0xFFFFFFFF);
        } else {
            notifIcon.setPadding(0, 0, 0, 0);
            notifIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            notifIcon.clearColorFilter();
        }
        notifIcon.setImageDrawable(icon);
        notifVisible = true;
        handler.removeCallbacks(notifTimeout);
        handler.postDelayed(notifTimeout, Math.max(2, cfg.notifSec) * 1000L);
        if (expanded) setExpanded(false);
        nSpring.target = 1f;
        applyVisibility();
        if (!attached) {
            // tidak boleh tampil sekarang (layar mati/terkunci): batalkan
            notifVisible = false;
            nSpring.snap(0f);
            handler.removeCallbacks(notifTimeout);
            return;
        }
        startAnim();
    }

    private void dismissNotif() {
        if (!notifVisible) return;
        notifVisible = false;
        handler.removeCallbacks(notifTimeout);
        nSpring.target = 0f;
        startAnim();
    }

    private void openNotif() {
        PendingIntent pi = notifIntent;
        if (pi == null) return;
        try {
            pi.send();
        } catch (Throwable t) {
            log("buka notifikasi gagal: " + t);
        }
    }

    private final Runnable notifTimeout = new Runnable() {
        @Override
        public void run() {
            dismissNotif();
        }
    };

    private final Runnable demoNotif = new Runnable() {
        @Override
        public void run() {
            showNotif("Music Island", "Contoh notifikasi: ketuk untuk membuka, geser ke atas untuk menutup",
                    null, false, null);
        }
    };

    private final Runnable collapseRunnable = new Runnable() {
        @Override
        public void run() {
            setExpanded(false);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (attached && expanded) handler.postDelayed(this, 500);
        }
    };

    // ------------------------------------------------------------------ media

    private void setControllers(List<MediaController> list) {
        for (MediaController c : controllers) {
            try {
                c.unregisterCallback(callback);
            } catch (Throwable ignored) {
            }
        }
        controllers.clear();
        if (list != null) {
            for (MediaController c : list) {
                controllers.add(c);
                try {
                    c.registerCallback(callback, handler);
                } catch (Throwable t) {
                    log("registerCallback gagal: " + t);
                }
            }
        }
        update();
    }

    private static boolean sameSession(MediaController a, MediaController b) {
        if (a == null || b == null) return false;
        try {
            return a.getSessionToken().equals(b.getSessionToken());
        } catch (Throwable t) {
            return false;
        }
    }

    private MediaController pickBest() {
        MediaController keep = null;
        for (MediaController c : controllers) {
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) return c;
            if (sameSession(c, current)) keep = c;
        }
        return keep;
    }

    private static String firstNonEmpty(String... v) {
        for (String s : v) if (s != null && s.trim().length() > 0) return s.trim();
        return "";
    }

    private static int averageColor(Bitmap b) {
        try {
            Bitmap one = Bitmap.createScaledBitmap(b, 1, 1, true);
            int c = one.getPixel(0, 0);
            int r = (int) (((c >> 16) & 0xFF) * 0.8f);
            int g = (int) (((c >> 8) & 0xFF) * 0.8f);
            int bl = (int) ((c & 0xFF) * 0.8f);
            return 0xFF000000 | (r << 16) | (g << 8) | bl;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void update() {
        current = pickBest();
        PlaybackState st = null;
        MediaMetadata md = null;
        if (current != null) {
            try {
                st = current.getPlaybackState();
                md = current.getMetadata();
            } catch (Throwable ignored) {
            }
        }
        boolean nowPlaying = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        if (nowPlaying) pausedSince = 0;
        else if (wasPlaying) pausedSince = SystemClock.uptimeMillis();
        wasPlaying = nowPlaying;
        playing = nowPlaying;

        String oldTitle = title;
        if (md != null) {
            title = firstNonEmpty(md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                    md.getString(MediaMetadata.METADATA_KEY_TITLE));
            artist = firstNonEmpty(md.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
            lastDuration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (b != null && b.getWidth() > 200) {
                try {
                    b = Bitmap.createScaledBitmap(b, 160, 160, true);
                } catch (Throwable ignored) {
                }
            }
            art = b;
            artColor = b == null ? 0 : averageColor(b);
        } else {
            title = "";
            artist = "";
            art = null;
            artColor = 0;
            lastDuration = 0;
        }
        if (!title.equals(oldTitle)) liked = false;
        bindViews();
        applyVisibility();
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        float d = ctx.getResources().getDisplayMetrics().density;
        return Math.round(v * d * cfg.sizePct / 100f);
    }

    private int statusBarHeight() {
        try {
            int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return ctx.getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {
        }
        return Math.round(24 * ctx.getResources().getDisplayMetrics().density);
    }

    private ImageView makeCover(final int radius) {
        ImageView v = new ImageView(ctx);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setBackgroundColor(0x33FFFFFF);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        v.setClipToOutline(true);
        return v;
    }

    private TextView makeText(float size, boolean bold, int color) {
        TextView t = new TextView(ctx);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * cfg.sizePct / 100f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private IconView makeButton(int type, float scale) {
        IconView v = new IconView(ctx, type, cfg.textColor(), cfg.accentColor());
        v.setScale(scale);
        controlsRow.addView(v, new LinearLayout.LayoutParams(0, dp(34), 1f));
        return v;
    }

    private void buildUi() {
        int textColor = cfg.textColor();
        int dim = (textColor & 0x00FFFFFF) | 0xB3000000;

        pillH = dp(cfg.pillHeightDp);
        panelRadius = dp(28);
        margin = dp(24);
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int pad = dp(16);
        cardW = Math.min(dp(cfg.cardWidthDp), screenW - dp(16));
        cardH = dp(cfg.cardHeightDp);
        int innerW = cardW - 2 * pad;
        int innerH = cardH - 2 * pad;

        root = new FrameLayout(ctx);
        island = new FrameLayout(ctx);
        bg = new GradientDrawable();
        island.setBackground(bg);
        // Bentuk pil/kartu digambar lewat outline yang dianimasikan, bukan lewat layout ulang.
        island.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = Math.max(1, Math.round(visW));
                int h = Math.max(1, Math.round(visH));
                int l = Math.round((cardW - visW) / 2f);
                outline.setRoundRect(l, 0, l + w, h, Math.min(visR, Math.min(w, h) / 2f));
            }
        });
        island.setClipToOutline(true);
        root.addView(island, new FrameLayout.LayoutParams(cardW, cardH, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // lapisan gradasi warna sampul (memudar masuk saat kartu terbuka)
        shadeBg = new GradientDrawable();
        shade = new View(ctx);
        shade.setBackground(shadeBg);
        island.addView(shade, new FrameLayout.LayoutParams(cardW, cardH));

        // ---- pil kecil
        int ph = pillH;
        int cs = Math.max(dp(14), ph - dp(12));
        int eqW = dp(18);
        collapsedRow = new LinearLayout(ctx);
        collapsedRow.setOrientation(LinearLayout.HORIZONTAL);
        collapsedRow.setGravity(Gravity.CENTER_VERTICAL);
        coverSmall = makeCover(cs / 2);
        collapsedRow.addView(coverSmall, new LinearLayout.LayoutParams(cs, cs));
        titleSmall = makeText(12f, true, textColor);
        titleSmall.setMaxWidth(Math.max(dp(30), dp(cfg.pillWidthDp) - cs - eqW - dp(34)));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        tlp.leftMargin = dp(8);
        tlp.rightMargin = dp(8);
        collapsedRow.addView(titleSmall, tlp);
        eqSmall = new EqView(ctx, cfg.accentColor());
        collapsedRow.addView(eqSmall, new LinearLayout.LayoutParams(eqW, dp(14)));
        island.addView(collapsedRow, new FrameLayout.LayoutParams(WRAP, ph, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // ---- kartu diperluas

        expandedCard = new LinearLayout(ctx);
        expandedCard.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        coverBig = makeCover(dp(12));
        header.addView(coverBig, new LinearLayout.LayoutParams(dp(58), dp(58)));
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        titleBig = makeText(17f, true, textColor);
        artistBig = makeText(14f, false, dim);
        col.addView(titleBig, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(MATCH, WRAP);
        alp.topMargin = dp(2);
        col.addView(artistBig, alp);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        clp.leftMargin = dp(12);
        clp.rightMargin = dp(8);
        header.addView(col, clp);
        FrameLayout circle = new FrameLayout(ctx);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.OVAL);
        cbg.setColor(0x33FFFFFF);
        circle.setBackground(cbg);
        eqBig = new EqView(ctx, cfg.accentColor());
        FrameLayout.LayoutParams eqlp = new FrameLayout.LayoutParams(dp(16), dp(14), Gravity.CENTER);
        circle.addView(eqBig, eqlp);
        header.addView(circle, new LinearLayout.LayoutParams(dp(38), dp(38)));
        expandedCard.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        controlsRow = new LinearLayout(ctx);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER_VERTICAL);
        btnLike = makeButton(IconView.HEART, 0.8f);
        btnPrev = makeButton(IconView.PREV, 1f);
        btnPlay = makeButton(IconView.PLAY, 1.1f);
        btnNext = makeButton(IconView.NEXT, 1f);
        btnShuffle = makeButton(IconView.SHUFFLE, 0.8f);
        expandedCard.addView(controlsRow, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout prow = new LinearLayout(ctx);
        prow.setOrientation(LinearLayout.HORIZONTAL);
        prow.setGravity(Gravity.CENTER_VERTICAL);
        elapsedView = makeText(12f, false, dim);
        durationView = makeText(12f, false, dim);
        progress = new ProgressView(ctx, textColor);
        prow.addView(elapsedView, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(22), 1f);
        plp.leftMargin = dp(6);
        plp.rightMargin = dp(6);
        prow.addView(progress, plp);
        prow.addView(durationView, new LinearLayout.LayoutParams(WRAP, WRAP));
        expandedCard.addView(prow, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(innerW, innerH, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        elp.topMargin = pad;
        island.addView(expandedCard, elp);

        // ---- pil notifikasi
        notifW = Math.min(cardW, dp(300));
        notifH = dp(52);
        notifRow = new LinearLayout(ctx);
        notifRow.setOrientation(LinearLayout.HORIZONTAL);
        notifRow.setGravity(Gravity.CENTER_VERTICAL);
        notifRow.setPadding(dp(12), 0, dp(16), 0);
        notifIcon = makeCover(dp(17));
        notifRow.addView(notifIcon, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout ncol = new LinearLayout(ctx);
        ncol.setOrientation(LinearLayout.VERTICAL);
        notifTitle = makeText(13f, true, textColor);
        notifText = makeText(12f, false, dim);
        ncol.addView(notifTitle, new LinearLayout.LayoutParams(MATCH, WRAP));
        ncol.addView(notifText, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams nclp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        nclp.leftMargin = dp(10);
        notifRow.addView(ncol, nclp);
        island.addView(notifRow, new FrameLayout.LayoutParams(notifW, notifH, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        notifRow.setAlpha(0f);
        notifRow.setVisibility(View.INVISIBLE);
        notifVisible = false;
        nSpring.snap(0f);

        // ---- aksi
        island.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (notifVisible) {
                    if (SystemClock.uptimeMillis() - swipeAt < 400) return;
                    openNotif();
                    dismissNotif();
                    return;
                }
                if (!expanded) {
                    setExpanded(true);
                } else {
                    openMediaApp();
                    setExpanded(false);
                }
            }
        });
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (current != null) current.getTransportControls().skipToPrevious();
                } catch (Throwable ignored) {
                }
                resetCollapseTimer();
            }
        });
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (current != null) {
                        if (playing) current.getTransportControls().pause();
                        else current.getTransportControls().play();
                    }
                } catch (Throwable ignored) {
                }
                resetCollapseTimer();
            }
        });
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (current != null) current.getTransportControls().skipToNext();
                } catch (Throwable ignored) {
                }
                resetCollapseTimer();
            }
        });
        // Suka dan acak: tergantung dukungan aplikasi pemutar (best-effort).
        btnLike.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                liked = !liked;
                btnLike.setActive(liked);
                try {
                    if (current != null) {
                        current.getTransportControls().setRating(Rating.newHeartRating(liked));
                    }
                } catch (Throwable ignored) {
                }
                resetCollapseTimer();
            }
        });
        btnShuffle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shuffleOn = !shuffleOn;
                btnShuffle.setActive(shuffleOn);
                try {
                    if (current != null) {
                        Bundle b = new Bundle();
                        b.putInt("android.support.v4.media.session.ACTION_ARGUMENT_SHUFFLE_MODE",
                                shuffleOn ? 1 : 0);
                        current.getTransportControls().sendCustomAction(
                                "android.support.v4.media.session.action.SET_SHUFFLE_MODE", b);
                    }
                } catch (Throwable ignored) {
                }
                resetCollapseTimer();
            }
        });
        progress.setOnSeek(new ProgressView.OnSeek() {
            @Override
            public void onSeek(float fraction) {
                try {
                    if (current != null && lastDuration > 0) {
                        current.getTransportControls().seekTo((long) (fraction * lastDuration));
                    }
                } catch (Throwable ignored) {
                }
                resetCollapseTimer();
            }
        });

        // Geser ke atas pada pil notifikasi -> tutup.
        island.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (!notifVisible) return false;
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    downY = e.getY();
                } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    if (downY - e.getY() > dp(18)) {
                        swipeAt = SystemClock.uptimeMillis();
                        dismissNotif();
                    }
                }
                return false;
            }
        });

        // Tap di luar pil (window memakai FLAG_WATCH_OUTSIDE_TOUCH) -> mengecil langsung.
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
                    if (expanded && cfg.outside) setExpanded(false);
                    return true;
                }
                return false;
            }
        });

        expanded = false;
        lp = buildLp();
        updatePillTarget();
        pSpring.snap(0f);
        wSpring.snap(wSpring.target);
        animating = false;
        render();
        settleWindow();
    }

    private WindowManager.LayoutParams buildLp() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                Math.max(1, pillW),
                Math.max(1, pillH),
                WINDOW_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = statusBarHeight() + Math.round(cfg.offsetDp * ctx.getResources().getDisplayMetrics().density);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        p.setTitle("MusicIsland");
        return p;
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        long sec = s % 60;
        return (s / 60) + ":" + (sec < 10 ? "0" : "") + sec;
    }

    private void bindViews() {
        if (root == null) return;
        boolean demo = current == null;
        String t = demo ? "Pratinjau pil" : (title.isEmpty() ? "Memutar musik" : title);
        String a = demo ? "Music Island" : artist;
        titleSmall.setText(t);
        titleBig.setText(t);
        artistBig.setText(a);
        if (art != null && !demo) {
            coverSmall.setImageBitmap(art);
            coverBig.setImageBitmap(art);
        } else {
            coverSmall.setImageDrawable(null);
            coverBig.setImageDrawable(null);
        }
        boolean running = demo || playing;
        eqSmall.setRunning(running);
        eqBig.setRunning(running);
        btnPlay.setType(running ? IconView.PAUSE : IconView.PLAY);
        btnLike.setActive(liked);
        btnShuffle.setActive(shuffleOn);
        applyBackground();
        updateProgress();
        boolean widthChanged = updatePillTarget();
        if (!animating) render();
        if (widthChanged) startAnim();
    }

    private void updateProgress() {
        if (progress == null || progress.isDragging()) return;
        if (current == null) {
            progress.setFraction(0f);
            elapsedView.setText("0:00");
            durationView.setText("0:00");
            return;
        }
        long pos = 0;
        try {
            PlaybackState st = current.getPlaybackState();
            if (st != null) {
                pos = st.getPosition();
                if (st.getState() == PlaybackState.STATE_PLAYING) {
                    long delta = SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime();
                    pos += (long) (delta * st.getPlaybackSpeed());
                }
            }
        } catch (Throwable ignored) {
        }
        if (lastDuration > 0 && pos > lastDuration) pos = lastDuration;
        if (pos < 0) pos = 0;
        progress.setFraction(lastDuration > 0 ? (float) pos / (float) lastDuration : 0f);
        elapsedView.setText(fmt(pos));
        durationView.setText(lastDuration > 0 ? fmt(lastDuration) : "--:--");
    }

    private void applyBackground() {
        if (bg == null) return;
        bg.setColor(cfg.bgColor());
        shadeOn = cfg.gradient && artColor != 0;
        if (shadeOn) {
            int end = (cfg.bgColor() & 0xFF000000) | (artColor & 0x00FFFFFF);
            shadeBg.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            shadeBg.setColors(new int[]{end & 0x00FFFFFF, end});
        }
    }

    // ------------------------------------------------------------------ animasi

    /** Hitung lebar pil dari judul saat ini. Return true kalau target lebar berubah. */
    private boolean updatePillTarget() {
        if (collapsedRow == null) return false;
        int w = dp(cfg.pillWidthDp);
        try {
            collapsedRow.measure(View.MeasureSpec.makeMeasureSpec(cardW, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(pillH, View.MeasureSpec.EXACTLY));
            w = Math.max(w, collapsedRow.getMeasuredWidth() + dp(18));
        } catch (Throwable ignored) {
        }
        w = Math.min(w, cardW);
        boolean changed = Math.abs(w - wSpring.target) > 0.5f;
        pillW = w;
        wSpring.target = w;
        if (!attached && !animating) wSpring.snap(w);
        return changed && attached;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float smooth(float t) {
        t = clamp01(t);
        return t * t * (3f - 2f * t);
    }

    /** Gambar satu frame dari nilai pegas saat ini: ukuran, sudut, dan transparansi isi. */
    private void render() {
        if (island == null) return;
        float p = pSpring.x;
        float pc = clamp01(p);
        float pw = wSpring.x;
        float w = pw + (cardW - pw) * p;
        float h = pillH + (cardH - pillH) * p;
        w = Math.max(Math.min(w, cardW + 2 * margin), pw * 0.92f);
        h = Math.max(Math.min(h, cardH + margin), pillH * 0.92f);
        float r = (pillH / 2f) + (panelRadius - pillH / 2f) * pc;
        float n = nSpring.x;
        float nc = clamp01(n);
        if (n > 0f) {
            // bentuk melebur ke pil notifikasi
            w = Math.min(w + (notifW - w) * n, cardW + 2 * margin);
            h = Math.min(h + (notifH - h) * n, cardH + margin);
            r = r + (notifH / 2f - r) * nc;
        }
        visW = w;
        visH = h;
        visR = r;
        island.invalidateOutline();
        // saat tidak ada musik, pil notifikasi memudar masuk (bukan pil kosong yang muncul tiba-tiba)
        island.setAlpha(musicShown ? 1f : smooth(nc / 0.25f));

        float hideBase = 1f - smooth(nc / 0.4f);
        float nIn = smooth((nc - 0.3f) / 0.6f);
        notifRow.setAlpha(nIn);
        notifRow.setVisibility(nIn <= 0.01f ? View.INVISIBLE : View.VISIBLE);

        float cOut = (1f - smooth(pc / 0.35f)) * hideBase;
        float cIn = smooth((pc - 0.3f) / 0.55f) * hideBase;
        collapsedRow.setAlpha(cOut);
        collapsedRow.setVisibility(cOut <= 0.01f ? View.INVISIBLE : View.VISIBLE);
        float s1 = 1f - 0.1f * pc;
        collapsedRow.setScaleX(s1);
        collapsedRow.setScaleY(s1);
        expandedCard.setAlpha(cIn);
        expandedCard.setVisibility(cIn <= 0.01f ? View.INVISIBLE : View.VISIBLE);
        expandedCard.setPivotX((cardW - 2 * dp(16)) / 2f);
        expandedCard.setPivotY(0f);
        float s0 = animParams()[4];
        float s2 = s0 + (1f - s0) * pc;
        expandedCard.setScaleX(s2);
        expandedCard.setScaleY(s2);
        shade.setAlpha(pc * hideBase);
        shade.setVisibility(shadeOn && pc * hideBase > 0.01f ? View.VISIBLE : View.INVISIBLE);
    }

    private void setWindowSize(int w, int h) {
        if (lp == null) return;
        w = Math.max(1, w);
        h = Math.max(1, h);
        if (lp.width == w && lp.height == h) return;
        lp.width = w;
        lp.height = h;
        if (attached && root != null) {
            try {
                wm.updateViewLayout(root, lp);
            } catch (Throwable t) {
                log("updateViewLayout gagal: " + t);
            }
        }
    }

    /** Window pas seukuran pil/kartu saat diam, supaya area kosong tidak menelan sentuhan. */
    private void settleWindow() {
        if (fixedWindow) {
            growWindow();
            return;
        }
        if (nSpring.target > 0.5f) {
            setWindowSize(notifW, notifH);
            return;
        }
        setWindowSize(expanded ? cardW : pillW, expanded ? cardH : pillH);
    }

    /** Selama animasi window dibuat besar sekali, jadi tidak perlu layout ulang tiap frame. */
    private void growWindow() {
        setWindowSize(Math.max(cardW, pillW) + 2 * margin, cardH + margin);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long nanos) {
            if (!animating) return;
            float dt = lastFrameNanos == 0 ? 1f / 60f : (nanos - lastFrameNanos) / 1e9f;
            lastFrameNanos = nanos;
            dt = Math.max(0.001f, Math.min(dt, 0.05f));
            pSpring.step(dt);
            wSpring.step(dt);
            nSpring.step(dt);
            render();
            if (pSpring.atRest() && wSpring.atRest() && nSpring.atRest()) {
                finishAnim();
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    /**
     * Batasi area sentuh window ke pil/kartu yang kelihatan, jadi ukuran window bisa tetap.
     * Mengubah ukuran window saat animasi membuat ROM menganimasikan window-nya (pil terlihat bergeser).
     * Memakai API tersembunyi lewat refleksi; kalau gagal, jatuh ke cara ubah-ukuran-window.
     */
    private void installTouchRegion() {
        fixedWindow = false;
        insetsProxy = null;
        try {
            Class<?> li = Class.forName("android.view.ViewTreeObserver$OnComputeInternalInsetsListener");
            Object proxy = Proxy.newProxyInstance(li.getClassLoader(), new Class<?>[]{li},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object p, Method m, Object[] a) {
                            String n = m.getName();
                            if ("onComputeInternalInsets".equals(n) && a != null && a.length > 0) {
                                try {
                                    fillTouchRegion(a[0]);
                                } catch (Throwable ignored) {
                                }
                                return null;
                            }
                            if ("hashCode".equals(n)) return System.identityHashCode(p);
                            if ("equals".equals(n)) return p == (a == null ? null : a[0]);
                            return null;
                        }
                    });
            XposedHelpers.callMethod(root.getViewTreeObserver(), "addOnComputeInternalInsetsListener", proxy);
            insetsProxy = proxy;
            fixedWindow = true;
        } catch (Throwable t) {
            log("touch region tidak tersedia, pakai ubah-ukuran-window: " + t);
        }
    }

    private void removeTouchRegion() {
        if (insetsProxy != null && root != null) {
            try {
                XposedHelpers.callMethod(root.getViewTreeObserver(),
                        "removeOnComputeInternalInsetsListener", insetsProxy);
            } catch (Throwable ignored) {
            }
        }
        insetsProxy = null;
        fixedWindow = false;
    }

    private void fillTouchRegion(Object info) {
        int w = root.getWidth() > 0 ? root.getWidth() : lp.width;
        int l = Math.round((w - visW) / 2f);
        Region r = (Region) XposedHelpers.getObjectField(info, "touchableRegion");
        r.set(l, 0, l + Math.round(visW), Math.round(visH));
        XposedHelpers.callMethod(info, "setTouchableInsets", 3); // TOUCHABLE_INSETS_REGION
    }

    private float[] animParams() {
        int i = Math.max(0, Math.min(ANIM.length - 1, cfg.animStyle));
        return ANIM[i];
    }

    private void tuneSprings(boolean expanding) {
        float[] a = animParams();
        float speed = Math.max(0.25f, cfg.animSpeedPct / 100f);
        if (expanding) pSpring.tune(a[0] / speed, a[1]);
        else pSpring.tune(a[2] / speed, a[3]);
        wSpring.tune(0.40f / speed, 0.85f);
        if (nSpring.target > 0.5f) nSpring.tune(a[0] / speed, a[1]);
        else nSpring.tune(a[2] / speed, a[3]);
    }

    private void startAnim() {
        if (!attached || cfg.animStyle == Cfg.ANIM_NONE) {
            pSpring.snap(pSpring.target);
            wSpring.snap(wSpring.target);
            nSpring.snap(nSpring.target);
            render();
            settleWindow();
            if (attached && !notifVisible) applyVisibility();
            return;
        }
        if (animating) return;
        animating = true;
        lastFrameNanos = 0;
        tuneSprings(pSpring.target > 0.5f);
        growWindow();
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private void finishAnim() {
        animating = false;
        pSpring.snap(pSpring.target);
        wSpring.snap(wSpring.target);
        nSpring.snap(nSpring.target);
        render();
        settleWindow();
        if (!notifVisible) applyVisibility(); // pil notifikasi selesai menutup: lepas window kalau tidak ada musik
    }

    private void setExpanded(boolean e) {
        if (expanded != e) {
            expanded = e;
            tuneSprings(e);
            pSpring.target = e ? 1f : 0f;
            startAnim();
        }
        resetCollapseTimer();
        handler.removeCallbacks(tick);
        if (expanded && attached) handler.post(tick);
    }

    private void resetCollapseTimer() {
        handler.removeCallbacks(collapseRunnable);
        if (expanded) handler.postDelayed(collapseRunnable, cfg.collapseSec * 1000L);
    }

    /** Buka aplikasi pemutar yang sedang memutar musik. */
    private void openMediaApp() {
        if (current == null) return;
        try {
            PendingIntent pi = current.getSessionActivity();
            if (pi != null) {
                pi.send();
                return;
            }
        } catch (Throwable t) {
            log("sessionActivity gagal: " + t);
        }
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(current.getPackageName());
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            }
        } catch (Throwable t) {
            log("buka aplikasi gagal: " + t);
        }
    }

    // ------------------------------------------------------------------ window

    private void applyVisibility() {
        handler.removeCallbacks(applyRunnable);
        long now = SystemClock.uptimeMillis();
        long grace = cfg.pauseSec * 1000L;
        long next = -1;

        boolean recentPause = current != null && !playing && pausedSince > 0 && (now - pausedSince) < grace;
        if (recentPause) next = grace - (now - pausedSince);
        boolean preview = now < previewUntil;
        if (preview) {
            long left = previewUntil - now;
            next = next < 0 ? left : Math.min(next, left);
        }

        boolean locked = false;
        try {
            locked = km != null && km.isKeyguardLocked();
        } catch (Throwable ignored) {
        }
        boolean allowed = started && screenOn && !locked && !(headsUp && cfg.avoidHeadsUp) && !(cfg.hideLandscape && !portrait);
        boolean musicShow = (current != null && (playing || recentPause)) || preview;
        musicShown = musicShow;
        boolean show = allowed && (musicShow || notifVisible || nSpring.x > 0.01f);
        if (next > 0) handler.postDelayed(applyRunnable, next + 50);

        if (show) attach();
        else detach();
    }

    private void attach() {
        if (attached || root == null) return;
        try {
            updatePillTarget();
            wSpring.snap(wSpring.target);
            pSpring.snap(expanded ? 1f : 0f);
            animating = false;
            installTouchRegion();
            render();
            settleWindow();
            wm.addView(root, lp);
            attached = true;
            if (expanded) handler.post(tick);
        } catch (Throwable t) {
            log("addView gagal: " + t);
        }
    }

    private void detach() {
        notifVisible = false;
        nSpring.snap(0f);
        handler.removeCallbacks(notifTimeout);
        handler.removeCallbacks(collapseRunnable);
        handler.removeCallbacks(tick);
        Choreographer.getInstance().removeFrameCallback(frame);
        animating = false;
        if (expanded) {
            expanded = false;
            pSpring.snap(0f);
            wSpring.snap(wSpring.target);
            render();
            settleWindow();
        }
        if (!attached || root == null) {
            removeTouchRegion();
            return;
        }
        removeTouchRegion();
        try {
            wm.removeViewImmediate(root);
        } catch (Throwable t) {
            log("removeView gagal: " + t);
        }
        attached = false;
    }
}
