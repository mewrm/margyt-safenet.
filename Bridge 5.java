package cat.mewrm.creatorkit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The small message board shared with the other mewrm plugins (SafeNet and others): a private preferences
 * file that every plugin of the app can open.
 *
 * Creator Kit writes a few lines about itself there (version, state, errors it caught, how much time its checks take),
 * so SafeNet can put them into its report. It reads:
 *  - "safenet.lite": SafeNet switches it on when the app lags or is short of memory. While it is on, Creator Kit
 *    gives up the blur of the glass window and moves its button less often;
 *  - "cmd.creatorkit" = "settings": SafeNet's "open settings" button, for when the "#" button is not on screen.
 * It also keeps itself out of the way: after too many caught errors in one run it switches itself off until the app restarts.
 * Everything here is optional; if the board is not there, nothing changes.
 */
final class Bridge {
    private Bridge() {}

    private static final String FILE = "mewrm_bridge";
    private static final int MAX_ERRORS = 8;
    private static final long FLUSH_MS = 30000L;

    private static Context app;
    private static boolean lite;
    private static long liteAt;
    private static boolean force;
    private static int errors;
    private static boolean stopped;

    private static long costNanos;
    private static int costN;
    private static long costFlushAt;

    /** Held by us: SharedPreferences keeps its listeners only weakly. */
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;

    static void init(Context c) {
        try {
            app = c;
            SharedPreferences p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
            p.edit().putString("creatorkit.version", CreatorKit.VERSION)
                    .putString("creatorkit.state", "работает")
                    .putInt("creatorkit.errors", 0).apply();
            errors = 0;
            stopped = false;
            if (listener == null) {
                listener = new SharedPreferences.OnSharedPreferenceChangeListener() {
                    @Override
                    public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                        try {
                            if (!"cmd.creatorkit".equals(key)) return;
                            String v = sp.getString("cmd.creatorkit", "");
                            long t = sp.getLong("cmd.creatorkit.time", 0L);
                            if (!"settings".equals(v)) return;
                            sp.edit().remove("cmd.creatorkit").apply();
                            if (Math.abs(System.currentTimeMillis() - t) < 20000L) CreatorKit.fromBridge();
                        } catch (Throwable ignored) {
                            // optional
                        }
                    }
                };
            }
            p.registerOnSharedPreferenceChangeListener(listener);
        } catch (Throwable ignored) {
            // the board is optional
        }
    }

    /** A caught error: counted and noted, so that the author sees it in the SafeNet report. */
    static void error(String where, Throwable t) {
        try {
            Context c = app;
            if (c == null) return;
            errors++;
            String msg = where + ": " + (t == null ? "?" : t.getClass().getSimpleName());
            SharedPreferences.Editor ed = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                    .putInt("creatorkit.errors", errors).putString("creatorkit.lastError", msg);
            if (errors >= MAX_ERRORS && !stopped) {
                stopped = true;
                ed.putString("creatorkit.state", "отключился сам: слишком много ошибок");
            }
            ed.apply();
        } catch (Throwable ignored) {
            // never throw from here
        }
    }

    /** True once Creator Kit has caught too many errors in this run: it stays quiet until the app restarts. */
    static boolean broken() {
        return stopped;
    }

    /** The person's own "always light" switch from the settings. */
    static void force(boolean on) {
        force = on;
    }

    /** True while SafeNet asks the plugins to go light (or the person asked for it). SafeNet's note is re-read at most every three seconds. */
    static boolean lite() {
        if (force) return true;
        try {
            long now = System.currentTimeMillis();
            if (now - liteAt < 3000L) return lite;
            liteAt = now;
            Context c = app;
            if (c == null) return false;
            SharedPreferences p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
            lite = p.getBoolean("safenet.lite", false) && now - p.getLong("safenet.time", 0L) < 10L * 60L * 1000L;
            return lite;
        } catch (Throwable t) {
            return false;
        }
    }

    /** One check of a field took this long. The average goes to the board at most every 30 seconds. */
    static void timed(long nanos) {
        try {
            costNanos += nanos;
            costN++;
            long now = System.currentTimeMillis();
            Context c = app;
            if (c == null || now - costFlushAt < FLUSH_MS) return;
            costFlushAt = now;
            double ms = costNanos / 1e6 / Math.max(1, costN);
            c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                    .putString("creatorkit.cost", String.format(java.util.Locale.ROOT, "проверка поля %.1f мс в среднем, проверок %d", ms, costN)).apply();
        } catch (Throwable ignored) {
            // optional
        }
    }
}
