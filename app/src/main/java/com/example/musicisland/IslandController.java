package com.example.musicisland;

import android.animation.LayoutTransition;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * Menampilkan pil pemutar musik di bawah notch sebagai window sendiri
 * (tipe TYPE_STATUS_BAR_PANEL) dari dalam proses SystemUI.
 */
public class IslandController {

    // ---- Pengaturan yang bisa diubah ----
    /** Geser pil dari bawah status bar (dp). Positif = turun, negatif = naik. */
    private static final int TOP_OFFSET_DP = 0;
    /** Pil tetap tampil sekian ms setelah lagu di-pause. */
    private static final int PAUSE_GRACE_MS = 5000;
    /** Pil otomatis mengecil sekian ms setelah diperluas. */
    private static final int AUTO_COLLAPSE_MS = 5000;
    /** WindowManager.LayoutParams.TYPE_STATUS_BAR_PANEL (disembunyikan dari SDK publik). */
    private static final int WINDOW_TYPE = 2014;

    private final Context ctx;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final WindowManager wm;
    private final MediaSessionManager msm;
    private final KeyguardManager km;

    private LinearLayout root, controlsRow;
    private ImageView cover;
    private TextView title, artist;
    private EqView eq;
    private IconView btnPlay;
    private GradientDrawable bg;
    private WindowManager.LayoutParams lp;

    private boolean attached, expanded, screenOn = true;
    private boolean hasMedia, playing;
    private long pausedSince = 0;

    private final List<MediaController> controllers = new ArrayList<>();
    private MediaController current;

    public IslandController(Context ctx) {
        this.ctx = ctx;
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
    }

    static void log(String s) {
        try {
            XposedBridge.log("MusicIsland: " + s);
        } catch (Throwable ignored) {
        }
    }

    public void start() {
        buildUi();

        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, null, h);
            setControllers(msm.getActiveSessions(null));
        } catch (Throwable t) {
            log("gagal membaca sesi media: " + t);
        }

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        ctx.registerReceiver(screenReceiver, f, null, h);

        ctx.registerComponentCallbacks(new ComponentCallbacks() {
            @Override
            public void onConfigurationChanged(Configuration newConfig) {
                applyVisibility();
            }

            @Override
            public void onLowMemory() {
            }
        });
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics());
    }

    private void buildUi() {
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(6), dp(12), dp(6));
        root.setMinimumWidth(dp(150));
        bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setCornerRadius(dp(20));
        root.setBackground(bg);
        LayoutTransition lt = new LayoutTransition();
        lt.enableTransitionType(LayoutTransition.CHANGING);
        root.setLayoutTransition(lt);
        root.setOnClickListener(v -> toggleExpanded());

        // Baris atas: cover | judul + artis | equalizer
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        cover = new ImageView(ctx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(0x33FFFFFF);
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(6));
            }
        });
        cover.setClipToOutline(true);
        top.addView(cover, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        title = new TextView(ctx);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMaxWidth(dp(120));
        artist = new TextView(ctx);
        artist.setTextColor(0xB3FFFFFF);
        artist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        artist.setMaxWidth(dp(200));
        artist.setVisibility(View.GONE);
        texts.addView(title);
        texts.addView(artist);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(8);
        tlp.rightMargin = dp(8);
        top.addView(texts, tlp);

        eq = new EqView(ctx);
        top.addView(eq, new LinearLayout.LayoutParams(dp(16), dp(14)));
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Baris kontrol (hanya tampil saat diperluas)
        controlsRow = new LinearLayout(ctx);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        controlsRow.setVisibility(View.GONE);
        IconView prev = new IconView(ctx, IconView.PREV);
        btnPlay = new IconView(ctx, IconView.PLAY);
        IconView next = new IconView(ctx, IconView.NEXT);
        prev.setOnClickListener(v -> {
            if (current != null) current.getTransportControls().skipToPrevious();
            resetCollapseTimer();
        });
        next.setOnClickListener(v -> {
            if (current != null) current.getTransportControls().skipToNext();
            resetCollapseTimer();
        });
        btnPlay.setOnClickListener(v -> {
            if (current != null) {
                if (playing) current.getTransportControls().pause();
                else current.getTransportControls().play();
            }
            resetCollapseTimer();
        });
        controlsRow.addView(prev, new LinearLayout.LayoutParams(dp(52), dp(40)));
        controlsRow.addView(btnPlay, new LinearLayout.LayoutParams(dp(52), dp(40)));
        controlsRow.addView(next, new LinearLayout.LayoutParams(dp(52), dp(40)));
        root.addView(controlsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Window: tipe status-bar panel, di bawah status bar (di bawah notch)
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WINDOW_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = statusBarHeight() + dp(TOP_OFFSET_DP);
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setTitle("MusicIsland");
    }

    private int statusBarHeight() {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? ctx.getResources().getDimensionPixelSize(id) : dp(26);
    }

    private final Runnable collapseRunnable = () -> {
        if (expanded) {
            expanded = false;
            applyExpanded();
            applyVisibility();
        }
    };

    private void toggleExpanded() {
        expanded = !expanded;
        applyExpanded();
        resetCollapseTimer();
    }

    private void resetCollapseTimer() {
        h.removeCallbacks(collapseRunnable);
        if (expanded) h.postDelayed(collapseRunnable, AUTO_COLLAPSE_MS);
    }

    private void applyExpanded() {
        controlsRow.setVisibility(expanded ? View.VISIBLE : View.GONE);
        artist.setVisibility(expanded ? View.VISIBLE : View.GONE);
        title.setMaxWidth(dp(expanded ? 200 : 120));
        root.setMinimumWidth(dp(expanded ? 270 : 150));
        bg.setCornerRadius(dp(expanded ? 28 : 20));
        root.requestLayout();
    }

    // ------------------------------------------------------------ Window

    private final Runnable applyRunnable = this::applyVisibility;

    private void applyVisibility() {
        boolean portrait = ctx.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        boolean locked = km != null && km.isKeyguardLocked();
        boolean recentPause = pausedSince > 0
                && SystemClock.uptimeMillis() - pausedSince < PAUSE_GRACE_MS;
        boolean show = hasMedia && screenOn && portrait && !locked
                && (playing || recentPause || expanded);

        if (show && !attached) {
            try {
                wm.addView(root, lp);
                attached = true;
            } catch (Throwable t) {
                log("addView gagal: " + t);
            }
        } else if (!show && attached) {
            try {
                wm.removeViewImmediate(root);
            } catch (Throwable t) {
                log("removeView gagal: " + t);
            }
            attached = false;
            if (expanded) {
                expanded = false;
                applyExpanded();
            }
        }
    }

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) screenOn = false;
            else if (Intent.ACTION_SCREEN_ON.equals(a)) screenOn = true;
            applyVisibility();
        }
    };

    // ------------------------------------------------------------- Media

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::setControllers;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            update();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            update();
        }

        @Override
        public void onSessionDestroyed() {
            update();
        }
    };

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
                    c.registerCallback(callback, h);
                } catch (Throwable t) {
                    log("registerCallback gagal: " + t);
                }
            }
        }
        update();
    }

    private static boolean isPlaying(PlaybackState s) {
        if (s == null) return false;
        int st = s.getState();
        return st == PlaybackState.STATE_PLAYING
                || st == PlaybackState.STATE_BUFFERING
                || st == PlaybackState.STATE_CONNECTING;
    }

    private void update() {
        MediaController best = null;
        boolean bestPlaying = false;
        for (MediaController c : controllers) {
            if (c.getMetadata() == null) continue;
            boolean p = isPlaying(c.getPlaybackState());
            if (best == null || (p && !bestPlaying)) {
                best = c;
                bestPlaying = p;
            }
        }

        boolean wasPlaying = playing;
        current = best;
        hasMedia = best != null;
        playing = bestPlaying;

        if (hasMedia) {
            MediaMetadata md = best.getMetadata();
            String t = firstNonEmpty(md.getString(MediaMetadata.METADATA_KEY_TITLE),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
            String a = firstNonEmpty(md.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                    md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
            title.setText(t);
            artist.setText(a);

            Bitmap bm = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            cover.setImageBitmap(bm == null ? null : scale(bm));

            btnPlay.setType(playing ? IconView.PAUSE : IconView.PLAY);
            if (playing) eq.start();
            else eq.stop();
        } else {
            eq.stop();
        }

        if (playing) {
            pausedSince = 0;
        } else if (wasPlaying) {
            pausedSince = SystemClock.uptimeMillis();
            h.removeCallbacks(applyRunnable);
            h.postDelayed(applyRunnable, PAUSE_GRACE_MS + 50);
        }
        applyVisibility();
    }

    private Bitmap scale(Bitmap b) {
        int max = dp(56);
        int w = b.getWidth(), hh = b.getHeight();
        if (w <= max && hh <= max) return b;
        float s = max / (float) Math.max(w, hh);
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * s)),
                Math.max(1, Math.round(hh * s)), true);
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return "";
    }
}
