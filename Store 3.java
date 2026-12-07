package cat.mewrm.creatorkit;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The plugin's own settings and data. Lives in the plugin's own SharedPreferences, nothing else is touched. */
final class Store {
    static final String PREFS = "mewrm_creatorkit";

    static final int STYLE_AUTO = 0, STYLE_M3 = 1, STYLE_GLASS = 2, STYLE_FLUENT = 3;
    static final int THEME_AUTO = 0, THEME_DARK = 1, THEME_LIGHT = 2, THEME_AMOLED = 3;
    static final int PLACE_FIELD = 0, PLACE_TOP = 1, PLACE_BOTTOM = 2;
    static final int SCOPE_ALL = 0, SCOPE_LONG = 1, SCOPE_POST = 2;
    static final int INSERT_CURSOR = 0, INSERT_END = 1;

    private static final String K_STYLE = "style";
    private static final String K_THEME = "theme";
    private static final String K_ACCENT = "accent";
    private static final String K_PLACE = "place";
    private static final String K_SIZE = "size";
    private static final String K_SCOPE = "scope";
    private static final String K_RECENT = "recent";
    private static final String K_FAV = "favorites";
    private static final String K_ROUND = "round";
    private static final String K_TEXT = "text_size";
    private static final String K_DIM = "button_dim";
    private static final String K_INSERT = "insert_mode";
    private static final String K_WARN = "warn_many";
    private static final String K_LITE = "force_lite";
    private static final int FAV_MAX = 60;
    private static final String K_CUSTOM = "custom_sets";
    private static final int RECENT_MAX = 14;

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

    private void put(String key, int value) {
        sp.edit().putInt(key, value).apply();
    }

    int style() { return num(K_STYLE, STYLE_AUTO); }
    int theme() { return num(K_THEME, THEME_AUTO); }
    int accent() { return num(K_ACCENT, 0); }
    int place() { return num(K_PLACE, PLACE_FIELD); }
    int size() { return num(K_SIZE, 1); }
    int scope() { return num(K_SCOPE, SCOPE_POST); }   // only the description of a video, unless chosen otherwise
    int round() { return num(K_ROUND, 1); }
    int textSize() { return num(K_TEXT, 1); }
    int dim() { return num(K_DIM, 0); }
    int insertMode() { return num(K_INSERT, INSERT_CURSOR); }
    boolean warnMany() { return num(K_WARN, 1) == 1; }
    boolean forceLite() { return num(K_LITE, 0) == 1; }

    void setStyle(int v) { put(K_STYLE, v); }
    void setTheme(int v) { put(K_THEME, v); }
    void setAccent(int v) { put(K_ACCENT, v); }
    void setPlace(int v) { put(K_PLACE, v); }
    void setSize(int v) { put(K_SIZE, v); }
    void setScope(int v) { put(K_SCOPE, v); }
    void setRound(int v) { put(K_ROUND, v); }
    void setTextSize(int v) { put(K_TEXT, v); }
    void setDim(int v) { put(K_DIM, v); }
    void setInsertMode(int v) { put(K_INSERT, v); }
    void setWarnMany(boolean v) { put(K_WARN, v ? 1 : 0); }
    void setForceLite(boolean v) { put(K_LITE, v ? 1 : 0); }

    /** Settings only; the user's own sets and the recent list stay. */
    void resetSettings() {
        sp.edit().remove(K_STYLE).remove(K_THEME).remove(K_ACCENT)
                .remove(K_PLACE).remove(K_SIZE).remove(K_SCOPE).remove(K_ROUND).remove(K_TEXT).remove(K_DIM)
                .remove(K_INSERT).remove(K_WARN).remove(K_LITE).apply();
    }

    // ---- recent tags -------------------------------------------------------

    List<String> recent() {
        List<String> out = new ArrayList<String>();
        try {
            String raw = sp.getString(K_RECENT, null);
            if (raw != null && raw.length() > 0) {
                String[] parts = raw.split(" ");
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].length() > 1) out.add(parts[i]);
                }
            }
        } catch (Throwable t) {
            // a broken value just means an empty list
        }
        return out;
    }

    void pushRecent(List<String> used) {
        List<String> next = new ArrayList<String>();
        for (int i = 0; i < used.size(); i++) {
            if (!next.contains(used.get(i))) next.add(used.get(i));
        }
        List<String> old = recent();
        for (int i = 0; i < old.size() && next.size() < RECENT_MAX; i++) {
            if (!next.contains(old.get(i))) next.add(old.get(i));
        }
        while (next.size() > RECENT_MAX) next.remove(next.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < next.size(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(next.get(i));
        }
        sp.edit().putString(K_RECENT, sb.toString()).apply();
    }

    // ---- favourites --------------------------------------------------------

    List<String> favorites() {
        List<String> out = new ArrayList<String>();
        try {
            String raw = sp.getString(K_FAV, null);
            if (raw != null && raw.length() > 0) {
                String[] parts = raw.split(" ");
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].length() > 1 && !out.contains(parts[i])) out.add(parts[i]);
                }
            }
        } catch (Throwable t) {
            // a broken value just means an empty list
        }
        return out;
    }

    boolean isFavorite(String tag) {
        return favorites().contains(tag);
    }

    /** Adds the tag to the favourites, or takes it out if it is there. Returns true if it is a favourite now. */
    boolean toggleFavorite(String tag) {
        List<String> now = favorites();
        boolean on;
        if (now.contains(tag)) {
            now.remove(tag);
            on = false;
        } else {
            now.add(0, tag);
            while (now.size() > FAV_MAX) now.remove(now.size() - 1);
            on = true;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < now.size(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(now.get(i));
        }
        sp.edit().putString(K_FAV, sb.toString()).apply();
        return on;
    }

    // ---- user sets ---------------------------------------------------------

    private JSONArray readCustom() {
        try {
            String raw = sp.getString(K_CUSTOM, null);
            if (raw != null && raw.length() > 0) return new JSONArray(raw);
        } catch (Throwable t) {
            // fall through to an empty list
        }
        return new JSONArray();
    }

    /** Each entry is {name, tags}. */
    List<String[]> customSets() {
        List<String[]> out = new ArrayList<String[]>();
        JSONArray arr = readCustom();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            out.add(new String[]{o.optString("n", "Мой набор"), o.optString("t", "")});
        }
        return out;
    }

    void addCustom(String name, String tags) throws Exception {
        JSONArray arr = readCustom();
        JSONObject o = new JSONObject();
        o.put("n", name);
        o.put("t", tags);
        JSONArray next = new JSONArray();
        next.put(o);
        for (int i = 0; i < arr.length(); i++) next.put(arr.get(i));
        sp.edit().putString(K_CUSTOM, next.toString()).apply();
    }

    void removeCustom(int index) throws Exception {
        JSONArray arr = readCustom();
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            if (i != index) next.put(arr.get(i));
        }
        sp.edit().putString(K_CUSTOM, next.toString()).apply();
    }

    /** "fyp, #Viral ##x" -> "#fyp #Viral #x". Duplicates are dropped. */
    static String normalize(String raw) {
        StringBuilder sb = new StringBuilder();
        List<String> seen = new ArrayList<String>();
        String[] parts = raw.split("[\\s,;]+");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            while (p.startsWith("##")) p = p.substring(1);
            if (p.length() == 0) continue;
            if (p.charAt(0) != '#') p = "#" + p;
            if (p.length() < 2) continue;
            String low = p.toLowerCase(java.util.Locale.ROOT);
            if (seen.contains(low)) continue;
            seen.add(low);
            if (sb.length() > 0) sb.append(' ');
            sb.append(p);
        }
        return sb.toString();
    }
}
