package com.example.musicisland;

import android.app.KeyguardManager;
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
import android.graphics.Typeface;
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
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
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
    /** TYPE_STATUS_BAR_PANEL (API tersembunyi, jadi pakai angkanya). Alternatif: 2006 (TYPE_SYSTEM_OVERLAY). */
    private static final int WINDOW_TYPE = 2014;

    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private MediaSessionManager msm;
    private KeyguardManager km;

    private Cfg cfg = new Cfg();

    private LinearLayout root, collapsedRow, expandedCard, controlsRow;
    private ImageView coverSmall, coverBig;
    private TextView titleSmall, titleBig, artistBig, elapsedView, durationView;
    private EqView eqSmall, eqBig;
    private IconView btnLike, btnPrev, btnPlay, btnNext, btnShuffle;
    private ProgressView progress;
    private GradientDrawable bg;
    private WindowManager.LayoutParams lp;

    private boolean started, attached, expanded;
    private boolean screenOn = true, portrait = true;
    private boolean playing, wasPlaying, liked, shuffleOn;
    private long pausedSince, previewUntil, lastDuration;
    private int artColor;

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

        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        bg = new GradientDrawable();
        root.setBackground(bg);

        // ---- pil kecil
        int ph = dp(cfg.pillHeightDp);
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
        root.addView(collapsedRow, new LinearLayout.LayoutParams(WRAP, ph));

        // ---- kartu diperluas
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int pad = dp(16);
        int cardW = Math.min(dp(cfg.cardWidthDp), screenW - dp(16));
        int innerW = cardW - 2 * pad;
        int innerH = dp(cfg.cardHeightDp) - 2 * pad;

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

        root.addView(expandedCard, new LinearLayout.LayoutParams(innerW, innerH));

        // ---- aksi
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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
        bg.setCornerRadius(expanded ? dp(28) : dp(cfg.pillHeightDp) / 2f);
        if (expanded && cfg.gradient && artColor != 0) {
            int end = (cfg.bgColor() & 0xFF000000) | (artColor & 0x00FFFFFF);
            bg.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            bg.setColors(new int[]{cfg.bgColor(), end});
        } else {
            bg.setColor(cfg.bgColor());
        }
    }

    private void applyExpanded() {
        if (root == null) return;
        collapsedRow.setVisibility(expanded ? View.GONE : View.VISIBLE);
        expandedCard.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (expanded) {
            int pad = dp(16);
            root.setPadding(pad, pad, pad, pad);
            root.setMinimumWidth(0);
        } else {
            root.setPadding(dp(8), 0, dp(10), 0);
            root.setMinimumWidth(dp(cfg.pillWidthDp));
        }
        applyBackground();
        root.requestLayout();
    }

    private void setExpanded(boolean e) {
        expanded = e;
        applyExpanded();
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
            if (expanded) handler.post(tick);
        } catch (Throwable t) {
            log("addView gagal: " + t);
        }
    }

    private void detach() {
        handler.removeCallbacks(collapseRunnable);
        handler.removeCallbacks(tick);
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
