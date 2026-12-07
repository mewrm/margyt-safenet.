package cat.mewrm.creatorkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import java.io.File;
import java.util.Map;

/**
 * Best-effort read of margy t's own settings (interface style, accent, AMOLED),
 * so the plugin can dress itself like the app. Everything here is optional:
 * if nothing is found the caller falls back to the phone colours or defaults.
 * Only preference files with "margy" in their name are opened, and only read.
 */
final class Margy {
    int style;        // 0 = unknown, otherwise Store.STYLE_*
    int accent;       // 0 = unknown
    int amoled = -1;  // -1 = unknown, 0 = off, 1 = on

    private static Margy cache;
    private static long cachedAt;

    static Margy read(Context c) {
        long now = System.currentTimeMillis();
        Margy hit = cache;
        if (hit != null && now - cachedAt < 15000L) return hit;
        Margy m = new Margy();
        try {
            m.scan(c, null);
        } catch (Throwable t) {
            // unknown is a valid answer
        }
        cache = m;
        cachedAt = now;
        return m;
    }

    /** A short text for the developer: which margy t preference files exist and what is in them. */
    static String dump(Context c) {
        StringBuilder sb = new StringBuilder("Creator Kit 2.0, данные margy t\n");
        try {
            new Margy().scan(c, sb);
        } catch (Throwable t) {
            sb.append("ошибка: ").append(t).append('\n');
        }
        return sb.toString();
    }

    private void scan(Context c, StringBuilder dump) {
        File dir = new File(c.getApplicationInfo().dataDir, "shared_prefs");
        String[] names = dir.list();
        if (names == null) {
            if (dump != null) dump.append("папка shared_prefs недоступна\n");
            return;
        }
        int listed = 0;
        boolean found = false;
        for (int i = 0; i < names.length; i++) {
            String n = names[i];
            if (!n.endsWith(".xml")) continue;
            String base = n.substring(0, n.length() - 4);
            String low = base.toLowerCase(java.util.Locale.ROOT);
            boolean mine = low.contains("margy");
            if (!mine) {
                if (dump != null && listed < 25 && (low.contains("theme") || low.contains("style")
                        || low.contains("palette") || low.contains("mod"))) {
                    dump.append("другой файл: ").append(base).append('\n');
                    listed++;
                }
                continue;
            }
            found = true;
            SharedPreferences sp = c.getSharedPreferences(base, Context.MODE_PRIVATE);
            Map<String, ?> all = sp.getAll();
            if (all == null) continue;
            if (dump != null) dump.append("== ").append(base).append(" ==\n");
            for (Map.Entry<String, ?> e : all.entrySet()) {
                String key = e.getKey();
                Object v = e.getValue();
                if (key == null || v == null) continue;
                if (dump != null && dump.length() < 3500) {
                    String sv = String.valueOf(v);
                    String lk = key.toLowerCase(java.util.Locale.ROOT);
                    if (lk.contains("token") || lk.contains("pass") || lk.contains("secret") || lk.contains("auth")
                            || lk.contains("cookie") || lk.contains("session") || lk.contains("mail")
                            || lk.contains("phone") || lk.contains("key") || lk.contains("user")) {
                        sv = "(скрыто)";
                    }
                    if (sv.length() > 80) sv = sv.substring(0, 80) + "…";
                    dump.append(key).append('=').append(sv).append('\n');
                }
                read(key.toLowerCase(java.util.Locale.ROOT), v);
            }
        }
        if (dump != null && !found) dump.append("файлов с margy в имени нет\n");
    }

    private void read(String key, Object v) {
        if (key.contains("style") || key.contains("design") || key.contains("skin") || key.contains("variant")) {
            String s = String.valueOf(v).toLowerCase(java.util.Locale.ROOT);
            if (s.contains("liquid") || s.contains("glass")) style = Store.STYLE_GLASS;
            else if (s.contains("fluent")) style = Store.STYLE_FLUENT;
            else if (s.contains("material") || s.equals("m3") || s.equals("md3")) style = Store.STYLE_M3;
        } else if (key.contains("amoled")) {
            if (v instanceof Boolean) amoled = ((Boolean) v).booleanValue() ? 1 : 0;
        } else if (key.contains("accent") || key.contains("seed") || key.contains("primary") || key.contains("tint")) {
            int col = asColor(v);
            if (col != 0) accent = col;
        }
    }

    private static int asColor(Object v) {
        try {
            if (v instanceof Integer) {
                int x = ((Integer) v).intValue();
                if ((x >>> 24) != 0) return x | 0xFF000000;
                return 0;
            }
            if (v instanceof String) {
                String s = ((String) v).trim();
                if (s.startsWith("#") && (s.length() == 7 || s.length() == 9)) {
                    return Color.parseColor(s) | 0xFF000000;
                }
            }
        } catch (Throwable t) {
            // not a colour
        }
        return 0;
    }
}
