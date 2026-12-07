package cat.mewrm.safe;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import cat.narezany.margyt.plugin.MargyPlugin;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * SafeNet for MargyT: a safety net for the mod's settings and look.
 *
 *  - keeps rolling copies of the margy t settings (never logins or tokens) and can put them back;
 *  - notices when settings have vanished (for example after a crash) and offers to restore them;
 *  - watches the memory of the app, makes a copy before memory runs out and keeps a short history
 *    that can be shown to the author of the mod.
 *
 * It does not and cannot fix bugs inside margy t or TikTok.
 *
 * Rules kept so it does not get in the way: every hook, listener and task is wrapped in try/catch;
 * file work runs on one background thread; the only view it adds is one small button, which it
 * removes whenever the screen changes; no network; no TikTok classes; only reads margy t files
 * through the normal SharedPreferences API.
 */
public class SafeNet extends MargyPlugin {

    static final String VERSION = "3.2.0";
    private static final String TAG = "SafeNet";
    private static final String HANDLE_TAG = "mewrm.safenet.handle";

    private static final long SAMPLE_MS = 20000L;
    private static final long SAMPLE_FAST_MS = 8000L;
    private static final long AUTOSAVE_GAP_MS = 3L * 60L * 1000L;
    private static final long CHANGE_DEBOUNCE_MS = 6000L;
    private static final long CHANGE_GAP_MS = 90L * 1000L;
    private static final long CHECK_DELAY_MS = 8000L;
    private static final long EMERGENCY_GAP_MS = 60000L;
    private static final long RELIEF_GAP_MS = 60000L;
    private static final long EXPORT_GAP_MS = 10L * 60L * 1000L;
    private static final long PROMPT_GAP_MS = 10L * 60L * 1000L;
    private static final long DIM_MS = 2500L;
    private static final float DIM_ALPHA = 0.45f;

    interface Job {
        String run() throws Exception;
    }

    private Context app;
    private Store store;
    private Backup backup;
    private Health health;
    private ExecutorService io;
    private Handler main;

    private Activity host;
    private ViewGroup content;
    private TextView handle;
    private Panel panel;
    private boolean sampling;
    private int ticks;
    private long lastSave;
    private long lastEmergency;
    private long lastRelief;
    private long lastExportTry;
    private long lastPrompt;
    private boolean checkedThisRun;
    private boolean watching;

    /** Copies are only made after the start-up check, so a damaged state can never overwrite a good copy. */
    private volatile boolean checkDone;
    private volatile boolean damaged;
    private volatile Backup.Info lostBackup;
    private volatile int lostMissing;
    private volatile int lostTotal;

    private final Runnable dimmer = new Runnable() {
        @Override
        public void run() {
            try {
                View h = handle;
                if (h != null) h.setAlpha(DIM_ALPHA);
            } catch (Throwable t) {
                fail("dim", t);
            }
        }
    };

    /** Called on whatever thread changed a protected value: waits a few seconds, then makes a copy. */
    private final Runnable changeRun = new Runnable() {
        @Override
        public void run() {
            try {
                long left = CHANGE_GAP_MS - (System.currentTimeMillis() - lastSave);
                if (left > 0) {
                    main.postDelayed(this, left + 500L);
                    return;
                }
                saveSoon("change", 0L);
            } catch (Throwable t) {
                fail("change", t);
            }
        }
    };

    private final Runnable onChange = new Runnable() {
        @Override
        public void run() {
            Handler h = main;
            Store st = store;
            if (h == null || st == null || !st.watch()) return;
            h.removeCallbacks(changeRun);
            h.postDelayed(changeRun, CHANGE_DEBOUNCE_MS);
        }
    };

    /** Adds the "nlane" label to the margy t version lines while the settings are on screen. */
    private final Runnable editionRun = new Runnable() {
        @Override
        public void run() {
            try {
                Activity a = host;
                if (a == null || store == null) return;
                if (store.edition() && Nlane.wanted(a)) Nlane.patchAll(a);
                main.postDelayed(this, 700L);
            } catch (Throwable t) {
                fail("edition", t);
            }
        }
    };

    private final Runnable sampler = new Runnable() {
        @Override
        public void run() {
            try {
                tick();
            } catch (Throwable t) {
                fail("tick", t);
            }
        }
    };

    static void fail(String where, Throwable t) {
        try {
            Log.w(TAG, where + ": " + t);
        } catch (Throwable ignored) {
            // nothing sensible left to do
        }
    }

    /** Set from the panel switch: a short tick on every tap in the SafeNet window. */
    static volatile boolean hapticOn = true;

    static View.OnClickListener click(final Runnable r) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (hapticOn && v != null) v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                } catch (Throwable ignored) {
                    // no vibration is fine
                }
                try {
                    r.run();
                } catch (Throwable t) {
                    fail("click", t);
                }
            }
        };
    }

    static View.OnLongClickListener longClick(final Runnable r) {
        return new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                try {
                    r.run();
                } catch (Throwable t) {
                    fail("longClick", t);
                }
                return true;
            }
        };
    }

    // ---- services used by the panel ----------------------------------------

    Store store() {
        return store;
    }

    Backup backup() {
        return backup;
    }

    Health health() {
        return health;
    }

    boolean isDamaged() {
        return damaged;
    }

    void toast(String s) {
        try {
            Context c = host != null ? host : app;
            if (c != null) Toast.makeText(c, s, Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            fail("toast", t);
        }
    }

    /** Runs a job on the background thread, then shows its message and runs `after` on the main thread. */
    void job(final String what, final Job j, final Runnable after) {
        if (io == null) return;
        io.execute(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    msg = j.run();
                } catch (Throwable t) {
                    fail(what, t);
                    msg = "Не получилось: " + what;
                }
                final String m = msg;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (m != null && m.length() > 0) toast(m);
                            if (after != null) after.run();
                        } catch (Throwable t) {
                            fail("job ui", t);
                        }
                    }
                });
            }
        });
    }

    /** The user restored or chose to keep the current state: copies may be made again. */
    void clearDamage() {
        damaged = false;
        lostBackup = null;
    }

    void snoozeLost() {
        Backup.Info in = lostBackup;
        if (in != null && store != null) store.setSnoozedBackup(in.name);
        clearDamage();
    }

    // ---- hooks -------------------------------------------------------------

    @Override
    public void onStart(Context c) {
        try {
            init(c);
        } catch (Throwable t) {
            fail("onStart", t);
        }
    }

    private void init(Context c) {
        if (store != null || c == null) return;
        app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        store = new Store(app);
        backup = new Backup(app, store);
        health = new Health(app);
        Bridge.init(app);
        try {
            Bridge.mergeExits(health.exits(8));
        } catch (Throwable ignored) {
            // optional
        }
        CrashLog.install(new java.io.File(app.getFilesDir(), "mewrm_safenet"), store, Looper.getMainLooper().getThread());
        main = new Handler(Looper.getMainLooper());
        hapticOn = store.haptic();
        Pulse.start(main, true);
        io = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "safenet-io");
                t.setDaemon(true);
                return t;
            }
        });
    }

    @Override
    public void onActivityResumed(Activity a) {
        try {
            detach();
            if (a == null || a.isFinishing()) return;
            init(a);
            attach(a);
        } catch (Throwable t) {
            fail("onActivityResumed", t);
            try {
                detach();
            } catch (Throwable ignored) {
                // give up quietly
            }
        }
    }

    @Override
    public void onActivityPaused(Activity a) {
        try {
            if (host != null) saveSoon("pause", AUTOSAVE_GAP_MS / 3);
            // leaving a screen: with a busy memory, ask the app to drop what it will not need any more
            if (store != null && store.relief() && store.shield() >= Store.SHIELD_BALANCED && main != null
                    && Health.percent() >= store.reliefAt() - 12
                    && System.currentTimeMillis() - lastRelief > RELIEF_GAP_MS) {
                lastRelief = System.currentTimeMillis();
                relieve(20);
            }
            detach();
            flushHealth();
        } catch (Throwable t) {
            fail("onActivityPaused", t);
        }
    }

    @Override
    public void onStop() {
        try {
            detach();
            flushHealth();
        } catch (Throwable t) {
            fail("onStop", t);
        }
    }

    // ---- attach / detach ---------------------------------------------------

    private void attach(Activity a) {
        host = a;
        View root = a.findViewById(android.R.id.content);
        if (root instanceof FrameLayout) {
            content = (ViewGroup) root;
            removeStrayHandles(content);
            if (wantHandle(a)) showHandle();
        }
        health.sample();
        Pulse.resume();
        Pulse.watch(a, store.jank());
        main.removeCallbacks(editionRun);
        if (store.edition() && Nlane.wanted(a)) main.postDelayed(editionRun, 300L);
        saveSoon("resume", AUTOSAVE_GAP_MS);
        if (!sampling) {
            sampling = true;
            main.postDelayed(sampler, SAMPLE_MS);
        }
        if (!checkedThisRun) {
            checkedThisRun = true;
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        startupCheck();
                    } catch (Throwable t) {
                        fail("startupCheck", t);
                    }
                }
            }, CHECK_DELAY_MS);
        } else if (damaged) {
            promptLostSoon(false);
        }
    }

    private void detach() {
        if (main != null) {
            main.removeCallbacks(sampler);
            main.removeCallbacks(dimmer);
            main.removeCallbacks(editionRun);
        }
        Pulse.unwatch();
        Pulse.pause();
        sampling = false;
        removeHandle();
        Panel p = panel;
        panel = null;
        if (p != null) p.dismiss();
        host = null;
        content = null;
    }

    private static void removeStrayHandles(ViewGroup root) {
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View v = root.getChildAt(i);
            if (HANDLE_TAG.equals(v.getTag())) root.removeViewAt(i);
        }
    }

    // ---- the shield button -------------------------------------------------

    private boolean wantHandle(Activity a) {
        int mode = store.show();
        if (mode == Store.SHOW_HIDDEN) return false;
        if (mode == Store.SHOW_EVERYWHERE) return true;
        String n = a.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        return n.contains("setting") || n.contains("margy") || n.contains("plugin");
    }

    private void showHandle() {
        final Activity a = host;
        final ViewGroup root = content;
        if (a == null || root == null) return;
        removeHandle();
        final Look look = new Look(a, store);
        final int size = look.dp(store.handleSize() == 0 ? 30 : (store.handleSize() == 2 ? 44 : 36));
        final int edge = look.dp(4);
        final int slop = look.dp(8);
        final TextView b = new TextView(a);
        b.setText("🛡");
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setTag(HANDLE_TAG);
        b.setClickable(true);
        b.setContentDescription("Страховка margy t");
        b.setBackground(look.box(Look.alpha(look.accent, 0xE6), size / 2f, true));
        b.setElevation(look.dp(3));
        b.setOnClickListener(click(new Runnable() {
            @Override
            public void run() {
                openPanel(Panel.MAIN);
            }
        }));
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START);
        int rw = rootWidth(root);
        int rh = rootHeight(root);
        int px = store.handleX();
        int py = store.handleY();
        lp.leftMargin = px < 0 ? edge : edge + Math.round((rw - size - 2 * edge) * Math.min(1000, px) / 1000f);
        lp.topMargin = py < 0 ? Math.round(rh * 0.72f) : Math.round((rh - size) * Math.min(1000, py) / 1000f);
        lp.leftMargin = clamp(lp.leftMargin, 0, Math.max(0, rw - size));
        lp.topMargin = clamp(lp.topMargin, 0, Math.max(0, rh - size));
        b.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startL;
            private int startT;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                try {
                    int w = rootWidth(root);
                    int h = rootHeight(root);
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downX = e.getRawX();
                            downY = e.getRawY();
                            startL = lp.leftMargin;
                            startT = lp.topMargin;
                            dragging = false;
                            main.removeCallbacks(dimmer);
                            v.setAlpha(1f);
                            if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                            return true;
                        case MotionEvent.ACTION_MOVE: {
                            float dx = e.getRawX() - downX;
                            float dy = e.getRawY() - downY;
                            if (!dragging && (Math.abs(dx) > slop || Math.abs(dy) > slop)) dragging = true;
                            if (dragging) {
                                lp.leftMargin = clamp(Math.round(startL + dx), 0, Math.max(0, w - size));
                                lp.topMargin = clamp(Math.round(startT + dy), 0, Math.max(0, h - size));
                                v.setLayoutParams(lp);
                            }
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                            if (dragging) {
                                boolean left = lp.leftMargin + size / 2 < w / 2;
                                lp.leftMargin = left ? edge : Math.max(0, w - size - edge);
                                v.setLayoutParams(lp);
                                int span = Math.max(1, w - size - 2 * edge);
                                int fx = left ? 0 : 1000;
                                int fy = Math.round(1000f * lp.topMargin / Math.max(1, h - size));
                                store.setHandle(fx, clamp(fy, 0, 1000));
                                if (span < 0) store.resetHandle();
                            } else {
                                v.performClick();
                            }
                            scheduleDim();
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                            scheduleDim();
                            return true;
                        default:
                            return true;
                    }
                } catch (Throwable t) {
                    fail("handle touch", t);
                    return true;
                }
            }
        });
        handle = b;
        root.addView(b, lp);
        scheduleDim();
    }

    private void scheduleDim() {
        if (main == null) return;
        main.removeCallbacks(dimmer);
        main.postDelayed(dimmer, DIM_MS);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private int rootWidth(ViewGroup root) {
        int w = root.getWidth();
        return w > 0 ? w : host.getResources().getDisplayMetrics().widthPixels;
    }

    private int rootHeight(ViewGroup root) {
        int h = root.getHeight();
        return h > 0 ? h : host.getResources().getDisplayMetrics().heightPixels;
    }

    private void removeHandle() {
        View h = handle;
        handle = null;
        if (h != null) {
            try {
                if (h.getParent() instanceof ViewGroup) ((ViewGroup) h.getParent()).removeView(h);
            } catch (Throwable t) {
                fail("removeHandle", t);
            }
        }
    }

    /** The panel switched the nlane label on or off. */
    void editionChanged() {
        try {
            Activity a = host;
            if (a == null || main == null) return;
            main.removeCallbacks(editionRun);
            if (store.edition() && Nlane.wanted(a)) main.post(editionRun);
            else Nlane.clear(a);
        } catch (Throwable t) {
            fail("editionChanged", t);
        }
    }

    /** The panel switched the smoothness monitor on or off. */
    void jankChanged() {
        try {
            Pulse.watch(host, store.jank());
        } catch (Throwable t) {
            fail("jankChanged", t);
        }
    }

    private void openPanel(int page) {
        Activity a = host;
        if (a == null || a.isFinishing() || store == null) return;
        if (panel != null && panel.isShowing()) return;
        Panel p = new Panel(a, this, page);
        panel = p;
        p.show();
    }

    // ---- sampling, relief and copies ---------------------------------------

    private void tick() {
        if (host == null || health == null) return;
        int p = health.sample();
        ticks++;
        long now = System.currentTimeMillis();
        boolean urgent = p >= store.emergencyAt() && now - lastEmergency > EMERGENCY_GAP_MS;
        if (urgent) {
            lastEmergency = now;
            saveSoon("memory " + p + "%", 0L);
        }
        // memory is relieved from the level's threshold; when the app is also janky, a bit earlier
        int from = store.reliefAt();
        if (Pulse.laggy()) from = Math.max(60, from - 12);
        if (p >= from && store.relief() && now - lastRelief > RELIEF_GAP_MS) {
            lastRelief = now;
            relieve(p >= 93 ? 15 : 10);
        }
        Bridge.state(Pulse.laggy() || Bridge.recentCrashes() >= 2 || p >= from, p);
        if (urgent || ticks % 3 == 0) flushHealth();
        sampling = true;
        main.postDelayed(sampler, p >= store.reliefAt() - 5 ? SAMPLE_FAST_MS : SAMPLE_MS);
    }

    /**
     * Asks the app to let go of caches the way the system does when memory is low (ComponentCallbacks2.onTrimMemory),
     * then runs the garbage collector. Must be called on the main thread. Safe to call: it frees only what the app
     * itself is ready to give up.
     */
    private void trim(int level) {
        try {
            if (app instanceof Application) ((Application) app).onTrimMemory(level);
        } catch (Throwable t) {
            fail("onTrimMemory", t);
        }
    }

    private void relieve(int level) {
        trim(level);
        if (io == null) return;
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(600L);
                    Runtime.getRuntime().gc();
                    store.addRelief();
                } catch (Throwable t) {
                    fail("relief", t);
                }
            }
        });
    }

    /** The button "free memory": returns a message with the reading before and after. Runs on the background thread. */
    String reliefNow() throws Exception {
        final long before = Health.usedBytes();
        main.post(new Runnable() {
            @Override
            public void run() {
                trim(15);
            }
        });
        Thread.sleep(900L);
        Runtime.getRuntime().gc();
        Thread.sleep(300L);
        long after = Health.usedBytes();
        store.addRelief();
        long freed = Health.mb(before) - Health.mb(after);
        if (freed >= 1) return "Освобождено примерно " + freed + " МБ: было " + Health.mb(before) + ", стало " + Health.mb(after) + " МБ";
        return "Почти ничего не освободилось: приложение держит " + Health.mb(after) + " МБ. Если лаги остаются, перезапусти TikTok.";
    }

    private void flushHealth() {
        final Health h = health;
        if (h == null || io == null) return;
        io.execute(new Runnable() {
            @Override
            public void run() {
                h.flush();
            }
        });
    }

    /** Clears old cache files; returns a message. Runs on the background thread. */
    String cleanNow() {
        long before = Cleaner.size(app);
        long freed = Cleaner.clean(app, Cleaner.QUARTER, 0L);
        if (freed < 1024L * 1024L) return "Кэш уже чистый: " + (before / (1024L * 1024L)) + " МБ, свежие файлы не трогаю";
        return "Очищено " + (freed / (1024L * 1024L)) + " МБ кэша. Он вернётся сам, это нормально.";
    }

    /** Starts watching the protected files for changes (again, after the list of files changed). */
    void rewatch() {
        if (io == null || backup == null) return;
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    backup.watch(onChange);
                } catch (Throwable t) {
                    fail("rewatch", t);
                }
            }
        });
    }

    /** Makes a copy on the background thread, unless one was made recently or the settings look damaged. */
    private void saveSoon(final String why, long minGap) {
        if (store == null || backup == null || io == null) return;
        if (!store.autoBackup() || damaged || !checkDone) return;
        long now = System.currentTimeMillis();
        if (now - lastSave < minGap) return;
        lastSave = now;
        final boolean emergency = why.startsWith("memory");
        io.execute(new Runnable() {
            @Override
            public void run() {
                runSave(why, emergency);
            }
        });
    }

    /** On the background thread: first checks that nothing has been lost, then saves. */
    private void runSave(String why, boolean emergency) {
        try {
            if (damaged) return;
            Backup.Info[] which = new Backup.Info[1];
            Backup.Index x = backup.newestIndex(which);
            if (x != null && which[0] != null && !which[0].name.equals(store.snoozedBackup())) {
                Backup.Check c = backup.check(x);
                if (Backup.lossy(c)) {
                    markDamaged(which[0], c);
                    return;
                }
            }
            Backup.Info in = backup.save(false, !emergency && Health.percent() < 90);
            if (in != null) maybeExport();
        } catch (Throwable t) {
            fail("autosave " + why, t);
        }
    }

    private void maybeExport() {
        long now = System.currentTimeMillis();
        if (!store.autoFile() || !backup.exportSupported()) return;
        if (now - store.fileTime() < EXPORT_GAP_MS || now - lastExportTry < EXPORT_GAP_MS) return;
        lastExportTry = now;
        try {
            backup.exportNow();
        } catch (Throwable t) {
            fail("autoexport", t);
        }
    }

    // ---- lost settings -----------------------------------------------------

    private void markDamaged(Backup.Info in, Backup.Check c) {
        lostBackup = in;
        lostMissing = c.missing;
        lostTotal = c.total;
        damaged = true;
        main.post(new Runnable() {
            @Override
            public void run() {
                promptLostSoon(false);
            }
        });
    }

    /** Compares the newest good copy with the app's settings now. Runs once per launch, a few seconds after the app is up. */
    private void startupCheck() {
        if (backup == null || io == null || !store.autoBackup()) {
            checkDone = true;
            return;
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Backup.Info[] which = new Backup.Info[1];
                    Backup.Index x = backup.newestIndex(which);
                    if (x != null && which[0] != null && !which[0].name.equals(store.snoozedBackup())) {
                        Backup.Check c = backup.check(x);
                        if (Backup.lossy(c)) markDamaged(which[0], c);
                    }
                } catch (Throwable t) {
                    fail("check", t);
                } finally {
                    checkDone = true;
                }
                backup.watch(onChange);
                watching = true;
                saveSoon("start", 0L);
                try {
                    long limit = store.cacheLimit();
                    if (store.cacheAuto() && Cleaner.size(app) > limit) {
                        Cleaner.clean(app, Cleaner.DAY, limit * 6L / 10L);
                    }
                } catch (Throwable t) {
                    fail("auto clean", t);
                }
            }
        });
    }

    private void promptLostSoon(boolean force) {
        Activity a = host;
        Backup.Info in = lostBackup;
        if (a == null || a.isFinishing() || in == null) return;
        if (panel != null && panel.isShowing()) return;
        long now = System.currentTimeMillis();
        if (!force && lastPrompt != 0 && now - lastPrompt < PROMPT_GAP_MS) return;
        lastPrompt = now;
        Panel p = new Panel(a, this, Panel.LOST);
        p.setLost(in, lostMissing, lostTotal);
        panel = p;
        p.show();
    }
}
