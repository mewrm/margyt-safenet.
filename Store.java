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

    private static final String K_STYLE = "style";
    private static final String K_THEME = "theme";
    private static final String K_ACCENT = "accent";
    private static final String K_SHOW = "show";
    private static final String K_AUTO = "auto";
    private static final String K_EXTRA = "extra_files";
    private static final String K_EXIT_SEEN = "exit_seen";
    private static final String K_SNOOZE = "snooze_backup";
    private static final String K_LAST_HASH = "last_hash";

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
        sp.edit().remove(K_STYLE).remove(K_THEME).remove(K_ACCENT).remove(K_SHOW).remove(K_AUTO).apply();
    }
}
