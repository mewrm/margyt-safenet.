package cat.mewrm.safe;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** The plugin's own settings. Lives in the plugin's own SharedPreferences, nothing else is touched. */
final class Store {
    static final String PREFS = "mewrm_safenet";

    static final int STYLE_AUTO = 0, STYLE_M3 = 1, STYLE_GLASS = 2, STYLE_FLUENT = 3;
    static final int THEME_AUTO = 0, THEME_DARK = 1, THEME_LIGHT = 2, THEME_AMOLED = 3;
    static final int SHOW_SETTINGS = 0, SHOW_EVERYWHERE = 1, SHOW_HIDDEN = 2;
    /** Protection level: 0 = light, 1 = balanced (default), 2 = maximum. */
    static final int SHIELD_LIGHT = 0, SHIELD_BALANCED = 1, SHIELD_MAX = 2;

    private static final String K_STYLE = "style";
    private static final String K_THEME = "theme";
    private static final String K_ACCENT = "accent";
    private static final String K_SHOW = "show";
    private static final String K_AUTO = "auto";
    private static final String K_EXTRA = "extra_files";
    private static final String K_EXIT_SEEN = "exit_seen";
    private static final String K_SNOOZE = "snooze_backup";
    private static final String K_LAST_HASH = "last_hash";
    private static final String K_BLOBS = "blobs";
    private static final String K_WATCH = "watch";
    private static final String K_AUTOFILE = "autofile";
    private static final String K_RELIEF = "relief";
    private static final String K_RELIEF_N = "relief_n";
    private static final String K_RELIEF_T = "relief_t";
    private static final String K_HX = "handle_x";
    private static final String K_HY = "handle_y";
    private static final String K_FILE_T = "file_t";
    private static final String K_CACHE = "cache_auto";
    private static final String K_UI = "ui_keys";
    private static final String K_GUARD = "thread_guard";
    private static final String K_SHIELD = "shield";
    private static final String K_EDITION = "edition";
    private static final String K_JANK = "jank";
    private static final String K_ROUND = "round";
    private static final String K_GLASS = "glass";
    private static final String K_HSIZE = "hsize";
    private static final String K_HAPTIC = "haptic";

    private final SharedPreferences sp;

    Store(Context c) {
        sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private int num(String key, int def) {
        try {
            return sp.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private String str(String key) {
        try {
            return sp.getString(key, "");
        } catch (Throwable t) {
            return "";
        }
    }

    int style() { return num(K_STYLE, STYLE_AUTO); }
    int theme() { return num(K_THEME, THEME_AUTO); }
    int accent() { return num(K_ACCENT, 0); }
    int show() { return num(K_SHOW, SHOW_SETTINGS); }
    boolean autoBackup() { return num(K_AUTO, 1) == 1; }

    boolean blobs() { return num(K_BLOBS, 1) == 1; }
    boolean watch() { return num(K_WATCH, 1) == 1; }
    boolean autoFile() { return num(K_AUTOFILE, 1) == 1; }
    boolean ui() { return num(K_UI, 1) == 1; }
    void setUi(boolean v) { sp.edit().putInt(K_UI, v ? 1 : 0).apply(); }
    boolean threadGuard() { return num(K_GUARD, 0) == 1; }
    /** True when background-thread errors are caught: the switch is on, or the protection level is maximum. */
    boolean guardActive() { return threadGuard() || shield() == SHIELD_MAX; }
    void setThreadGuard(boolean v) { sp.edit().putInt(K_GUARD, v ? 1 : 0).apply(); }

    // ---- nlane: protection level, edition label, monitor, look extras ----
    int shield() { return Math.max(0, Math.min(2, num(K_SHIELD, SHIELD_BALANCED))); }
    void setShield(int v) { sp.edit().putInt(K_SHIELD, v).apply(); }
    boolean edition() { return num(K_EDITION, 1) == 1; }
    void setEdition(boolean v) { sp.edit().putInt(K_EDITION, v ? 1 : 0).apply(); }
    boolean jank() { return num(K_JANK, 1) == 1; }
    void setJank(boolean v) { sp.edit().putInt(K_JANK, v ? 1 : 0).apply(); }
    /** Corner roundness: 0 = tighter, 1 = normal, 2 = rounder. */
    int round() { return Math.max(0, Math.min(2, num(K_ROUND, 1))); }
    void setRound(int v) { sp.edit().putInt(K_ROUND, v).apply(); }
    /** Window transparency: 0 = clear, 1 = normal, 2 = solid. */
    int glass() { return Math.max(0, Math.min(2, num(K_GLASS, 1))); }
    void setGlass(int v) { sp.edit().putInt(K_GLASS, v).apply(); }
    /** Shield button size: 0 = small, 1 = normal, 2 = big. */
    int handleSize() { return Math.max(0, Math.min(2, num(K_HSIZE, 1))); }
    void setHandleSize(int v) { sp.edit().putInt(K_HSIZE, v).apply(); }
    boolean haptic() { return num(K_HAPTIC, 1) == 1; }
    void setHaptic(boolean v) { sp.edit().putInt(K_HAPTIC, v ? 1 : 0).apply(); }

    /** The memory fill (percent) from which memory is relieved on its own. */
    int reliefAt() { int s = shield(); return s == SHIELD_MAX ? 70 : (s == SHIELD_BALANCED ? 80 : 88); }
    /** The percent from which an emergency copy is made. */
    int emergencyAt() { int s = shield(); return s == SHIELD_MAX ? 82 : (s == SHIELD_BALANCED ? 88 : 92); }
    /** Cache size that starts the start-up cleaning. */
    long cacheLimit() { int s = shield(); return (s == SHIELD_MAX ? 200L : (s == SHIELD_BALANCED ? 300L : 400L)) * 1024L * 1024L; }
    boolean cacheAuto() { return num(K_CACHE, 1) == 1; }
    void setCacheAuto(boolean v) { sp.edit().putInt(K_CACHE, v ? 1 : 0).apply(); }
    boolean relief() { return num(K_RELIEF, 1) == 1; }
    int reliefCount() { return num(K_RELIEF_N, 0); }
    int handleX() { return num(K_HX, -1); }
    int handleY() { return num(K_HY, -1); }

    void setBlobs(boolean v) { sp.edit().putInt(K_BLOBS, v ? 1 : 0).apply(); }
    void setWatch(boolean v) { sp.edit().putInt(K_WATCH, v ? 1 : 0).apply(); }
    void setAutoFile(boolean v) { sp.edit().putInt(K_AUTOFILE, v ? 1 : 0).apply(); }
    void setRelief(boolean v) { sp.edit().putInt(K_RELIEF, v ? 1 : 0).apply(); }
    void addRelief() { sp.edit().putInt(K_RELIEF_N, reliefCount() + 1).putString(K_RELIEF_T, String.valueOf(System.currentTimeMillis())).apply(); }

    long reliefTime() {
        try {
            return Long.parseLong(str(K_RELIEF_T));
        } catch (Throwable t) {
            return 0L;
        }
    }

    long fileTime() {
        try {
            return Long.parseLong(str(K_FILE_T));
        } catch (Throwable t) {
            return 0L;
        }
    }

    void setFileTime(long t) { sp.edit().putString(K_FILE_T, String.valueOf(t)).apply(); }

    /** Position of the shield button as permille of the free space, -1 = default place. */
    void setHandle(int x, int y) { sp.edit().putInt(K_HX, x).putInt(K_HY, y).apply(); }
    void resetHandle() { sp.edit().remove(K_HX).remove(K_HY).apply(); }

    void setStyle(int v) { sp.edit().putInt(K_STYLE, v).apply(); }
    void setTheme(int v) { sp.edit().putInt(K_THEME, v).apply(); }
    void setAccent(int v) { sp.edit().putInt(K_ACCENT, v).apply(); }
    void setShow(int v) { sp.edit().putInt(K_SHOW, v).apply(); }
    void setAutoBackup(boolean v) { sp.edit().putInt(K_AUTO, v ? 1 : 0).apply(); }

    long exitSeen() {
        try {
            return Long.parseLong(str(K_EXIT_SEEN));
        } catch (Throwable t) {
            return 0L;
        }
    }

    void setExitSeen(long v) { sp.edit().putString(K_EXIT_SEEN, String.valueOf(v)).apply(); }

    String snoozedBackup() { return str(K_SNOOZE); }
    void setSnoozedBackup(String name) { sp.edit().putString(K_SNOOZE, name).apply(); }

    String lastHash() { return str(K_LAST_HASH); }
    void setLastHash(String h) { sp.edit().putString(K_LAST_HASH, h).apply(); }

    /** Extra preference files the user chose to protect (names without .xml). */
    List<String> extraFiles() {
        List<String> out = new ArrayList<String>();
        String raw = str(K_EXTRA);
        if (raw.length() == 0) return out;
        String[] parts = raw.split("\\|");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].length() > 0) out.add(parts[i]);
        }
        return out;
    }

    void toggleExtra(String name) {
        List<String> now = extraFiles();
        if (now.contains(name)) now.remove(name);
        else now.add(name);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < now.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(now.get(i));
        }
        sp.edit().putString(K_EXTRA, sb.toString()).apply();
    }

    void resetSettings() {
        sp.edit().remove(K_STYLE).remove(K_THEME).remove(K_ACCENT).remove(K_SHOW).remove(K_AUTO).remove(K_BLOBS)
                .remove(K_WATCH).remove(K_AUTOFILE).remove(K_RELIEF).remove(K_CACHE).remove(K_UI).remove(K_GUARD).remove(K_SHIELD).remove(K_EDITION).remove(K_JANK).remove(K_ROUND).remove(K_GLASS).remove(K_HSIZE).remove(K_HAPTIC).remove(K_HX).remove(K_HY).apply();
    }
}
