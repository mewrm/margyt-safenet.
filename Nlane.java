package cat.mewrm.safe;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * "nlane": the edition name that SafeNet adds next to the margy t version in the margy t settings.
 *
 * The plugin API has no way to change the version line, so this finds the line that holds the edition name
 * (reMargyT, rereMargyT, …) on the settings screen and in the "about" window, and adds " · nlane" to its text.
 * Only the text on the screen changes: margy t itself and its update check are not touched. If margy t is redesigned and the
 * line cannot be found, nothing happens. Switch: Options, "Метка nlane".
 */
final class Nlane {
    static final String NAME = "nlane";
    private static final String MARK = "nlane";
    private static boolean rootsBroken;

    private Nlane() {
    }

    static String tag() {
        return NAME + " " + SafeNet.VERSION;
    }

    /** Looks through the activity window and every other window of the app (the about window is one). Returns patched lines. */
    static int patchAll(Activity a) {
        int n = 0;
        try {
            List<View> roots = roots();
            View decor = a == null ? null : a.getWindow().getDecorView();
            if (decor != null && !roots.contains(decor)) roots.add(decor);
            for (int i = 0; i < roots.size(); i++) n += patch(roots.get(i), 0);
        } catch (Throwable t) {
            SafeNet.fail("nlane", t);
        }
        return n;
    }

    /** Removes the label again (when the switch goes off). */
    static void clear(Activity a) {
        try {
            List<View> roots = roots();
            View decor = a == null ? null : a.getWindow().getDecorView();
            if (decor != null && !roots.contains(decor)) roots.add(decor);
            for (int i = 0; i < roots.size(); i++) unpatch(roots.get(i), 0);
        } catch (Throwable t) {
            SafeNet.fail("nlane clear", t);
        }
    }

    private static int patch(View v, int depth) {
        if (v == null || depth > 40 || v.getVisibility() != View.VISIBLE) return 0;
        int n = 0;
        if (v instanceof TextView && !(v instanceof EditText)) {
            TextView tv = (TextView) v;
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() > 0 && cs.length() < 200 && !(cs instanceof android.text.Spanned)) {
                String old = cs.toString();
                String neu = withLabel(old);
                if (neu != null && !neu.equals(old)) {
                    tv.setText(neu);
                    n++;
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += patch(g.getChildAt(i), depth + 1);
        }
        return n;
    }

    private static void unpatch(View v, int depth) {
        if (v == null || depth > 40) return;
        if (v instanceof TextView && !(v instanceof EditText)) {
            TextView tv = (TextView) v;
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() < 220 && !(cs instanceof android.text.Spanned)) {
                String old = cs.toString();
                if (old.contains(" · " + MARK)) tv.setText(withoutLabel(old));
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) unpatch(g.getChildAt(i), depth + 1);
        }
    }

    /** "reMargyT", "rereMargyT": the edition name (needs at least one "re", plain "MargyT" is the app's title). */
    static boolean isEditionLine(String line) {
        String s = line.trim().toLowerCase(java.util.Locale.ROOT);
        if (!s.startsWith("re")) return false;
        while (s.startsWith("re")) s = s.substring(2);
        return s.equals("margyt");
    }

    /** "MargyT 2.5.1": the version line. */
    static boolean isVersionLine(String line) {
        String s = line.trim().toLowerCase(java.util.Locale.ROOT);
        if (!s.startsWith("margyt ")) return false;
        String v = s.substring(7).trim();
        if (v.length() == 0 || v.length() > 12) return false;
        boolean digit = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c >= '0' && c <= '9') digit = true;
            else if (c != '.') return false;
        }
        return digit;
    }

    /** The text with the label added, or null when there is nothing to label. */
    static String withLabel(String text) {
        if (text.contains(MARK)) return null;
        String[] lines = text.split("\n", -1);
        if (lines.length == 1) {
            return isVersionLine(text) ? text + " · " + NAME : null;
        }
        // a body of several lines (the "about" window): label the edition line with the full tag
        boolean hit = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines[i]);
            if (!hit && isEditionLine(lines[i])) {
                hit = true;
                sb.append(" · ").append(tag());
            }
        }
        return hit ? sb.toString() : null;
    }

    static String withoutLabel(String text) {
        String[] lines = text.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            String l = lines[i];
            int at = l.indexOf(" · " + MARK);
            sb.append(at >= 0 ? l.substring(0, at) : l);
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static List<View> roots() {
        if (rootsBroken) return new ArrayList<View>();
        try {
            Class<?> k = Class.forName("android.view.WindowManagerGlobal");
            Object g = k.getMethod("getInstance").invoke(null);
            Field f = k.getDeclaredField("mViews");
            f.setAccessible(true);
            Object o = f.get(g);
            if (o instanceof List) return new ArrayList<View>((List<View>) o);
        } catch (Throwable e) {
            rootsBroken = true;
        }
        return new ArrayList<View>();
    }

    /** Only margy t's own screens: settings, plugins, margy. */
    static boolean wanted(Activity a) {
        if (a == null) return false;
        String n = a.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        return n.contains("setting") || n.contains("margy") || n.contains("plugin");
    }
}
