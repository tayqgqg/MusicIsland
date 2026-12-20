package com.example.musicisland;

import android.app.KeyguardManager;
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
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/** Pil pemutar musik ala Dynamic Island, berjalan di proses SystemUI. */
public class IslandController {
    private static final String TAG = "MusicIsland: ";
    /** Jenis window. Ganti ke TYPE_SYSTEM_OVERLAY (2006) kalau pil tidak muncul di atas aplikasi tertentu. */
    private static final int WINDOW_TYPE = WindowManager.LayoutParams.TYPE_STATUS_BAR_PANEL;

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private MediaSessionManager msm;
    private KeyguardManager km;

    private Cfg cfg = new Cfg();

    private LinearLayout root, topRow, controlsRow;
    private ImageView cover;
    private TextView titleView, artistView;
    private EqView eq;
    private IconView btnPrev, btnPlay, btnNext;
    private GradientDrawable bg;
    private WindowManager.LayoutParams lp;

    private boolean started, attached, expanded;
    private boolean screenOn = true, portrait = true;
    private boolean playing, wasPlaying;
    private long pausedSince, previewUntil;

    private final List<MediaController> controllers = new ArrayList<>();
    private MediaController current;
    private String title = "", artist = "";
    private Bitmap art;

    public IslandController(Context context) {
        this.ctx = context;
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
                if (i.getBooleanExtra("preview", false)) {
                    previewUntil = SystemClock.uptimeMillis() + 6000;
                }
                reload();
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

    private final Runnable collapseRunnable = new Runnable() {
        @Override
        public void run() {
            setExpanded(false);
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

        if (md != null) {
            title = firstNonEmpty(md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                    md.getString(MediaMetadata.METADATA_KEY_TITLE));
            artist = firstNonEmpty(md.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
            Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (b != null && b.getWidth() > 160) {
                try {
                    b = Bitmap.createScaledBitmap(b, 128, 128, true);
                } catch (Throwable ignored) {
                }
            }
            art = b;
        } else {
            title = "";
            artist = "";
            art = null;
        }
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

    private void buildUi() {
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        bg = new GradientDrawable();
        bg.setColor(cfg.bgColor());
        bg.setCornerRadius(dp(26));
        root.setBackground(bg);
        root.setPadding(dp(8), dp(6), dp(10), dp(6));
        root.setMinimumWidth(dp(100));

        topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        cover = new ImageView(ctx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(0x33FFFFFF);
        final int coverRadius = dp(11);
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), coverRadius);
            }
        });
        cover.setClipToOutline(true);
        topRow.addView(cover, new LinearLayout.LayoutParams(dp(22), dp(22)));

        titleView = new TextView(ctx);
        titleView.setTextColor(cfg.textColor());
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f * cfg.sizePct / 100f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(8);
        tlp.rightMargin = dp(8);
        topRow.addView(titleView, tlp);

        eq = new EqView(ctx, cfg.accentColor());
        topRow.addView(eq, new LinearLayout.LayoutParams(dp(18), dp(14)));

        root.addView(topRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        artistView = new TextView(ctx);
        artistView.setTextColor((cfg.textColor() & 0x00FFFFFF) | 0xB3000000);
        artistView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f * cfg.sizePct / 100f);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        artistView.setMaxWidth(dp(220));
        artistView.setVisibility(View.GONE);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(2);
        root.addView(artistView, alp);

        controlsRow = new LinearLayout(ctx);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        controlsRow.setVisibility(View.GONE);
        btnPrev = new IconView(ctx, IconView.PREV, cfg.textColor());
        btnPlay = new IconView(ctx, IconView.PLAY, cfg.textColor());
        btnNext = new IconView(ctx, IconView.NEXT, cfg.textColor());
        addButton(btnPrev);
        addButton(btnPlay);
        addButton(btnNext);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(4);
        root.addView(controlsRow, clp);

        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setExpanded(!expanded);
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
        applyExpanded();
        lp = buildLp();
    }

    private void addButton(IconView b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(44), dp(32));
        p.leftMargin = dp(10);
        p.rightMargin = dp(10);
        controlsRow.addView(b, p);
    }

    private WindowManager.LayoutParams buildLp() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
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

    private void bindViews() {
        if (root == null) return;
        boolean demo = current == null;
        String t = demo ? "Pratinjau pil" : (title.isEmpty() ? "Memutar musik" : title);
        String a = demo ? "Music Island" : artist;
        titleView.setText(t);
        artistView.setText(a);
        if (art != null && !demo) {
            cover.setImageBitmap(art);
        } else {
            cover.setImageDrawable(null);
        }
        boolean running = demo || playing;
        eq.setRunning(running);
        btnPlay.setType(running ? IconView.PAUSE : IconView.PLAY);
        applyExpanded();
    }

    private void applyExpanded() {
        if (root == null) return;
        boolean hasArtist = artistView.getText() != null && artistView.getText().length() > 0;
        controlsRow.setVisibility(expanded ? View.VISIBLE : View.GONE);
        artistView.setVisibility(expanded && hasArtist ? View.VISIBLE : View.GONE);
        titleView.setMaxWidth(dp(expanded ? 200 : 120));
        root.setMinimumWidth(dp(expanded ? 250 : 100));
        root.requestLayout();
    }

    private void setExpanded(boolean e) {
        expanded = e;
        applyExpanded();
        resetCollapseTimer();
    }

    private void resetCollapseTimer() {
        handler.removeCallbacks(collapseRunnable);
        if (expanded) handler.postDelayed(collapseRunnable, cfg.collapseSec * 1000L);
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
        boolean allowed = started && screenOn && !locked && !(cfg.hideLandscape && !portrait);
        boolean show = allowed && ((current != null && (playing || recentPause)) || preview);
        if (next > 0) handler.postDelayed(applyRunnable, next + 50);

        if (show) attach();
        else detach();
    }

    private void attach() {
        if (attached || root == null) return;
        try {
            wm.addView(root, lp);
            attached = true;
        } catch (Throwable t) {
            log("addView gagal: " + t);
        }
    }

    private void detach() {
        handler.removeCallbacks(collapseRunnable);
        if (expanded) {
            expanded = false;
            applyExpanded();
        }
        if (!attached || root == null) return;
        try {
            wm.removeViewImmediate(root);
        } catch (Throwable t) {
            log("removeView gagal: " + t);
        }
        attached = false;
    }
}
