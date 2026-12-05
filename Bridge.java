package cat.mewrm.safe;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Message board shared with the other mewrm plugins (Liquid and others): a private preferences file
 * that every plugin of the app can open. SafeNet writes the times of recent app crashes there, so a
 * heavy plugin can switch to a light mode, and reads what the other plugins say about themselves
 * for the report.
 */
final class Bridge {
    private Bridge() {}

    static final String FILE = "mewrm_bridge";
    private static final long KEEP_MS = 60L * 60L * 1000L;
    private static Context app;

    private static SharedPreferences prefs(Context c) {
        Context x = c != null ? c : app;
        return x == null ? null : x.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static void init(Context c) {
        app = c;
        try {
            SharedPreferences p = prefs(c);
            if (p != null) p.edit().putString("safenet.version", SafeNet.VERSION).apply();
        } catch (Throwable ignored) {
            // the board is optional
        }
    }

    /** The app is crashing right now: write the time so that it is on disk before the process ends. */
    static void crash() {
        add(System.currentTimeMillis(), true);
    }

    /** Crashes the system reported for earlier runs (needs Android 11+); catches kills our handler never saw. */
    static void mergeExits(List<Health.Exit> exits) {
        if (exits == null) return;
        for (int i = 0; i < exits.size(); i++) {
            Health.Exit e = exits.get(i);
            if (e != null && e.crashLike()) add(e.time, false);
        }
    }

    private static synchronized void add(long t, boolean sync) {
        try {
            SharedPreferences p = prefs(null);
            if (p == null) return;
            long now = System.currentTimeMillis();
            List<Long> keep = new ArrayList<Long>();
            String s = p.getString("safenet.crashes", "");
            if (s != null && s.length() > 0) {
                for (String part : s.split(",")) {
                    try {
                        long v = Long.parseLong(part.trim());
                        if (now - v < KEEP_MS && now - v >= 0) keep.add(v);
                    } catch (NumberFormatException ignored) {
                        // skip a damaged entry
                    }
                }
            }
            if (t > 0 && now - t < KEEP_MS) {
                for (int i = 0; i < keep.size(); i++) {
                    if (Math.abs(keep.get(i) - t) < 3000L) return;     // already known
                }
                keep.add(t);
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < keep.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(keep.get(i));
            }
            SharedPreferences.Editor ed = p.edit().putString("safenet.crashes", sb.toString());
            if (sync) ed.commit();
            else ed.apply();
        } catch (Throwable ignored) {
            // never get in the way of a crash
        }
    }

    /** What the other mewrm plugins wrote about themselves, for the report. */
    static String report() {
        try {
            SharedPreferences p = prefs(null);
            if (p == null) return "";
            StringBuilder sb = new StringBuilder();
            String lv = p.getString("liquid.version", "");
            if (lv != null && lv.length() > 0) {
                sb.append("Liquid ").append(lv).append(": ").append(p.getString("liquid.state", "?"))
                        .append(", ошибок ").append(p.getInt("liquid.errors", 0));
                String le = p.getString("liquid.lastError", "");
                if (le != null && le.length() > 0) sb.append(", последняя: ").append(le);
                sb.append('\n');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
