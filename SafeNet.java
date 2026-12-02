package cat.mewrm.safe;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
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

    static final String VERSION = "1.0.0";
    private static final String TAG = "SafeNet";
    private static final String HANDLE_TAG = "mewrm.safenet.handle";

    private static final long SAMPLE_MS = 20000L;
    private static final long AUTOSAVE_GAP_MS = 3L * 60L * 1000L;
    private static final long CHECK_DELAY_MS = 8000L;
    private static final long EMERGENCY_GAP_MS = 60000L;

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
    private boolean checkedThisRun;

    /** Copies are only made after the start-up check, so a damaged state can never overwrite a good copy. */
    private volatile boolean checkDone;
    private volatile boolean damaged;
    private volatile Backup.Info lostBackup;
    private volatile int lostMissing;
    private volatile int lostTotal;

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

    static View.OnClickListener click(final Runnable r) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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
        main = new Handler(Looper.getMainLooper());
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
            promptLostSoon();
        }
    }

    private void detach() {
        if (main != null) main.removeCallbacks(sampler);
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
        Activity a = host;
        ViewGroup root = content;
        if (a == null || root == null) return;
        removeHandle();
        Look look = new Look(a, store);
        int size = look.dp(40);
        TextView b = new TextView(a);
        b.setText("🛡");
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setTag(HANDLE_TAG);
        b.setClickable(true);
        b.setContentDescription("Страховка margy t");
        b.setAlpha(0.92f);
        b.setBackground(look.box(Look.alpha(look.accent, 0xE0), size / 2f, true));
        b.setElevation(look.dp(4));
        b.setOnClickListener(click(new Runnable() {
            @Override
            public void run() {
                openPanel(Panel.MAIN);
            }
        }));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END);
        lp.rightMargin = look.dp(14);
        lp.bottomMargin = look.dp(96);
        handle = b;
        root.addView(b, lp);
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

    private void openPanel(int page) {
        Activity a = host;
        if (a == null || a.isFinishing() || store == null) return;
        if (panel != null && panel.isShowing()) return;
        Panel p = new Panel(a, this, page);
        panel = p;
        p.show();
    }

    // ---- sampling and copies -----------------------------------------------

    private void tick() {
        if (host == null || health == null) return;
        int p = health.sample();
        ticks++;
        long now = System.currentTimeMillis();
        boolean urgent = p >= 90 && now - lastEmergency > EMERGENCY_GAP_MS;
        if (urgent) {
            lastEmergency = now;
            saveSoon("memory " + p + "%", 0L);
        }
        if (urgent || ticks % 3 == 0) flushHealth();
        sampling = true;
        main.postDelayed(sampler, SAMPLE_MS);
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

    /** Makes a copy on the background thread, unless one was made recently or the settings look damaged. */
    private void saveSoon(final String why, long minGap) {
        if (store == null || backup == null || io == null) return;
        if (!store.autoBackup() || damaged || !checkDone) return;
        long now = System.currentTimeMillis();
        if (now - lastSave < minGap) return;
        lastSave = now;
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    backup.save(false);
                } catch (Throwable t) {
                    fail("autosave " + why, t);
                }
            }
        });
    }

    // ---- lost settings -----------------------------------------------------

    /** Compares the newest copy with the app's settings now. Runs once per launch, a few seconds after the app is up. */
    private void startupCheck() {
        if (backup == null || io == null || !store.autoBackup()) {
            checkDone = true;
            return;
        }
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<Backup.Info> all = backup.list();
                    if (all.isEmpty()) return;
                    Backup.Info newest = all.get(0);
                    if (newest.keys < 5) return;
                    if (newest.name.equals(store.snoozedBackup())) return;
                    JSONObject snap = backup.load(newest);
                    Backup.Check c = backup.check(snap);
                    if (c.total >= 5 && c.missing >= 3 && c.missing * 100 >= c.total * 25) {
                        lostBackup = newest;
                        lostMissing = c.missing;
                        lostTotal = c.total;
                        damaged = true;
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                promptLostSoon();
                            }
                        });
                    }
                } catch (Throwable t) {
                    fail("check", t);
                } finally {
                    checkDone = true;
                }
            }
        });
    }

    private void promptLostSoon() {
        Activity a = host;
        Backup.Info in = lostBackup;
        if (a == null || a.isFinishing() || in == null) return;
        if (panel != null && panel.isShowing()) return;
        Panel p = new Panel(a, this, Panel.LOST);
        p.setLost(in, lostMissing, lostTotal);
        panel = p;
        p.show();
    }
}
