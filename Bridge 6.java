package cat.mewrm.safe;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Message board shared with the other mewrm plugins (Creator Kit and others): a private preferences file
 * that every plugin of the app can open. SafeNet writes there the times of recent app crashes and a
 * "light mode" flag (the app lags or runs out of memory), so a plugin can step back, and reads what
 * the other plugins say about themselves, so that the report names the plugin that got stuck.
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

    // ---- light mode flag ------------------------------------------------------

    private static boolean lastLite;
    private static long lastLiteAt;

    /** How many crashes the board knows of in the last hour. */
    static int recentCrashes() {
        try {
            SharedPreferences p = prefs(null);
            if (p == null) return 0;
            String s = p.getString("safenet.crashes", "");
            if (s == null || s.length() == 0) return 0;
            long now = System.currentTimeMillis();
            int n = 0;
            for (String part : s.split(",")) {
                try {
                    long v = Long.parseLong(part.trim());
                    if (now - v < KEEP_MS && now - v >= 0) n++;
                } catch (NumberFormatException ignored) {
                    // skip a damaged entry
                }
            }
            return n;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * Tells the other plugins whether the app is having a hard time. They are free to ignore it; Creator Kit,
     * for instance, drops the blur and the extra work while the flag is on. Written only when it changes
     * (or once a minute), so the board is not a source of disk traffic itself.
     */
    static synchronized void state(boolean lite, int memPercent) {
        try {
            long now = System.currentTimeMillis();
            if (lite == lastLite && now - lastLiteAt < 60000L) return;
            SharedPreferences p = prefs(null);
            if (p == null) return;
            lastLite = lite;
            lastLiteAt = now;
            p.edit().putBoolean("safenet.lite", lite).putInt("safenet.mem", memPercent)
                    .putLong("safenet.time", now).apply();
        } catch (Throwable ignored) {
            // optional
        }
    }

    // ---- who was on the stack ---------------------------------------------------

    /** The short name of an mewrm plugin whose code is on the stack ("creatorkit"), or null. SafeNet itself does not count. */
    static String culprit(StackTraceElement[] st) {
        if (st == null) return null;
        for (int i = 0; i < st.length; i++) {
            String n = pluginOf(String.valueOf(st[i]));
            if (n != null) return n;
        }
        return null;
    }

    static String pluginOf(String line) {
        if (line == null) return null;
        int i = line.indexOf("cat.mewrm.");
        if (i < 0) return null;
        int a = i + 10;
        int b = line.indexOf('.', a);
        if (b <= a || b - a > 30) return null;
        String n = line.substring(a, b);
        if (n.equals("safe")) return null;
        for (int k = 0; k < n.length(); k++) {
            char ch = n.charAt(k);
            if (!(ch >= 'a' && ch <= 'z') && !(ch >= '0' && ch <= '9')) return null;
        }
        return n;
    }

    /** Remembers that a plugin was on the stack of a hang ("hang") or of a crash ("crash"). */
    static synchronized void blame(String plugin, String kind) {
        if (plugin == null) return;
        try {
            SharedPreferences p = prefs(null);
            if (p == null) return;
            String k = "safenet.blame." + plugin + "." + kind;
            SharedPreferences.Editor ed = p.edit().putInt(k, p.getInt(k, 0) + 1)
                    .putLong("safenet.blame." + plugin + ".last", System.currentTimeMillis());
            if (kind.equals("crash")) ed.commit();
            else ed.apply();
        } catch (Throwable ignored) {
            // optional
        }
    }

    // ---- what the other plugins say ----------------------------------------------

    static String pretty(String id) {
        if (id.equals("creatorkit")) return "Creator Kit";
        return id;
    }

    /** True if Creator Kit is installed: it left a note on the board or has its own preferences file. */
    static boolean creatorKit(Context c) {
        try {
            SharedPreferences p = prefs(c);
            if (p != null && p.getString("creatorkit.version", "").length() > 0) return true;
            Context x = c != null ? c : app;
            if (x == null) return false;
            java.io.File f = new java.io.File(x.getApplicationInfo().dataDir, "shared_prefs/mewrm_creatorkit.xml");
            return f.isFile();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The version Creator Kit reported, or "". */
    static String creatorKitVersion(Context c) {
        try {
            SharedPreferences p = prefs(c);
            return p == null ? "" : p.getString("creatorkit.version", "");
        } catch (Throwable t) {
            return "";
        }
    }

    /** What the other mewrm plugins wrote about themselves, for the report. */
    static String report() {
        try {
            SharedPreferences p = prefs(null);
            if (p == null) return "";
            java.util.Map<String, ?> all = p.getAll();
            java.util.TreeSet<String> ids = new java.util.TreeSet<String>();
            for (String k : all.keySet()) {
                if (k.endsWith(".version") && !k.startsWith("safenet.")) ids.add(k.substring(0, k.length() - 8));
                if (k.startsWith("safenet.blame.")) {
                    String rest = k.substring(14);
                    int d = rest.indexOf('.');
                    if (d > 0) ids.add(rest.substring(0, d));
                }
            }
            StringBuilder sb = new StringBuilder();
            for (String id : ids) {
                sb.append(pretty(id));
                String v = p.getString(id + ".version", "");
                if (v != null && v.length() > 0) sb.append(' ').append(v);
                sb.append(':');
                String st = p.getString(id + ".state", "");
                if (st != null && st.length() > 0) sb.append(' ').append(st).append(',');
                sb.append(" ошибок ").append(p.getInt(id + ".errors", 0));
                int h = p.getInt("safenet.blame." + id + ".hang", 0);
                int cr = p.getInt("safenet.blame." + id + ".crash", 0);
                if (h > 0 || cr > 0) sb.append(", в стеке при зависаниях ").append(h).append(", при закрытиях ").append(cr);
                String cost = p.getString(id + ".cost", "");
                if (cost != null && cost.length() > 0) sb.append(", ").append(cost);
                String le = p.getString(id + ".lastError", "");
                if (le != null && le.length() > 0) sb.append(", последняя: ").append(le);
                sb.append('\n');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** What a plugin wrote about itself under the given key ("creatorkit", "state"), or "". */
    static String note(String id, String key) {
        try {
            SharedPreferences p = prefs(null);
            return p == null ? "" : p.getString(id + "." + key, "");
        } catch (Throwable t) {
            return "";
        }
    }

    /** Asks Creator Kit (if it runs and listens) to open its settings. It answers only while the app is on screen. */
    static void openCreatorKitSettings(Context c) {
        try {
            SharedPreferences p = prefs(c);
            if (p == null) return;
            p.edit().putLong("cmd.creatorkit.time", System.currentTimeMillis()).putString("cmd.creatorkit", "settings").apply();
        } catch (Throwable ignored) {
            // optional
        }
    }

    /** Short line for the panel: how often a plugin was caught on a stuck stack. */
    static String blameLine(String id) {
        try {
            SharedPreferences p = prefs(null);
            if (p == null) return "";
            int h = p.getInt("safenet.blame." + id + ".hang", 0);
            int c = p.getInt("safenet.blame." + id + ".crash", 0);
            if (h == 0 && c == 0) return "";
            return "Замечен в стеке: зависаний " + h + ", закрытий " + c;
        } catch (Throwable t) {
            return "";
        }
    }
}
