package cat.mewrm.safe;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Copies the chosen preference files (by default every one with "margy" in its name) into small
 * JSON files inside the app's own storage, and puts them back through the normal SharedPreferences
 * API, so the app picks the values up the same way it would after the user changed them.
 *
 * Logins, tokens, cookies and anything that looks like one are never copied.
 */
final class Backup {
    static final int KEEP = 10;
    private static final int MAX_BYTES = 2000000;
    private static final String EXPORT_NAME = "margyt-safe-latest.json";
    private static final String EXPORT_DIR = "Download/MargyT-Safe";

    static final class Info {
        File file;
        String name;
        long time;
        int files;
        int keys;
        boolean pinned;
    }

    static final class Check {
        int total;
        int missing;
    }

    private final Context ctx;
    private final Store store;
    private final File dir;

    Backup(Context c, Store s) {
        ctx = c;
        store = s;
        dir = new File(c.getFilesDir(), "mewrm_safenet");
    }

    // ---- what to protect ---------------------------------------------------

    /** Names (without .xml) of every preference file the app has. */
    List<String> allPrefs() {
        List<String> out = new ArrayList<String>();
        try {
            File d = new File(ctx.getApplicationInfo().dataDir, "shared_prefs");
            File[] list = d.listFiles();
            if (list == null) return out;
            for (int i = 0; i < list.length; i++) {
                String n = list[i].getName();
                if (n.endsWith(".xml")) out.add(n.substring(0, n.length() - 4));
            }
        } catch (Throwable t) {
            // empty list is a fine answer
        }
        Collections.sort(out);
        return out;
    }

    static boolean isAuto(String name) {
        return name.toLowerCase(Locale.ROOT).contains("margy");
    }

    /** The preference files that are protected right now. */
    List<String> targets() {
        List<String> out = new ArrayList<String>();
        List<String> extra = store.extraFiles();
        List<String> all = allPrefs();
        for (int i = 0; i < all.size(); i++) {
            String n = all.get(i);
            if (n.equals(Store.PREFS)) continue; // never our own file
            if (isAuto(n) || extra.contains(n)) out.add(n);
        }
        return out;
    }

    private static final String[] RISKY_WORDS = {
        "token", "tokens", "password", "passwd", "pwd", "pass", "secret", "auth", "authorization", "oauth",
        "cookie", "cookies", "session", "sessions", "sid", "email", "mail", "phone", "login", "credential",
        "credentials", "uid", "did", "jwt", "otp", "signature", "sig"
    };

    /** True for names that look like logins, tokens and the like. Such values are never copied. */
    static boolean sensitive(String key) {
        String s = key.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
        if (s.contains("apikey") || s.contains("privatekey") || s.contains("secretkey")) return true;
        String[] words = s.split("[^a-z0-9]+");
        for (int i = 0; i < words.length; i++) {
            for (int k = 0; k < RISKY_WORDS.length; k++) {
                if (words[i].equals(RISKY_WORDS[k])) return true;
            }
            if (words[i].startsWith("token") || words[i].startsWith("secret") || words[i].startsWith("passw")) return true;
        }
        return false;
    }

    static boolean safeName(String n) {
        return n.length() > 0 && n.length() < 120 && n.matches("[A-Za-z0-9_.\\-]+");
    }

    // ---- snapshot ----------------------------------------------------------

    /** Reads the current values. Returns the snapshot and, in lines, a sorted text for hashing. */
    JSONObject snapshot(List<String> lines) throws Exception {
        JSONObject root = new JSONObject();
        JSONObject files = new JSONObject();
        List<String> names = targets();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            SharedPreferences sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
            Map<String, ?> all = sp.getAll();
            if (all == null) continue;
            JSONObject one = new JSONObject();
            for (Map.Entry<String, ?> e : all.entrySet()) {
                String key = e.getKey();
                Object v = e.getValue();
                if (key == null || v == null || sensitive(key)) continue;
                JSONArray cell = new JSONArray();
                String text;
                if (v instanceof Boolean) {
                    cell.put("b");
                    cell.put(((Boolean) v).booleanValue());
                    text = "b" + v;
                } else if (v instanceof Integer) {
                    cell.put("i");
                    cell.put(((Integer) v).intValue());
                    text = "i" + v;
                } else if (v instanceof Long) {
                    cell.put("l");
                    cell.put(((Long) v).longValue());
                    text = "l" + v;
                } else if (v instanceof Float) {
                    cell.put("f");
                    cell.put(((Float) v).doubleValue());
                    text = "f" + v;
                } else if (v instanceof String) {
                    cell.put("s");
                    cell.put((String) v);
                    text = "s" + v;
                } else if (v instanceof Set) {
                    cell.put("t");
                    JSONArray arr = new JSONArray();
                    TreeSet<String> sorted = new TreeSet<String>();
                    for (Object o : (Set<?>) v) {
                        if (o != null) sorted.add(String.valueOf(o));
                    }
                    for (String s : sorted) arr.put(s);
                    cell.put(arr);
                    text = "t" + sorted;
                } else {
                    continue;
                }
                one.put(key, cell);
                if (lines != null) lines.add(name + "|" + key + "|" + text);
            }
            if (one.length() > 0) files.put(name, one);
        }
        root.put("v", 1);
        root.put("time", System.currentTimeMillis());
        root.put("files", files);
        return root;
    }

    static int countKeys(JSONObject snap) {
        int n = 0;
        JSONObject files = snap.optJSONObject("files");
        if (files == null) return 0;
        Iterator<String> it = files.keys();
        while (it.hasNext()) {
            JSONObject one = files.optJSONObject(it.next());
            if (one != null) n += one.length();
        }
        return n;
    }

    static int countFiles(JSONObject snap) {
        JSONObject files = snap.optJSONObject("files");
        return files == null ? 0 : files.length();
    }

    private static String hash(List<String> lines) throws Exception {
        Collections.sort(lines);
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        for (int i = 0; i < lines.size(); i++) {
            md.update(lines.get(i).getBytes("UTF-8"));
            md.update((byte) 10);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i++) sb.append(String.format(Locale.ROOT, "%02x", d[i] & 0xff));
        return sb.toString();
    }

    // ---- saving and listing ------------------------------------------------

    /**
     * Saves the current state as a new copy. Returns null if nothing changed since the last copy
     * (and pin is false) or if there is nothing to save.
     */
    synchronized Info save(boolean pin) throws Exception {
        List<String> lines = new ArrayList<String>();
        JSONObject snap = snapshot(lines);
        int keys = countKeys(snap);
        if (keys == 0) return null;
        String h = hash(lines);
        if (!pin && h.equals(store.lastHash())) return null;
        String text = snap.toString();
        if (text.length() > MAX_BYTES) throw new IllegalStateException("backup too large");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("no folder");
        long now = System.currentTimeMillis();
        String name = (pin ? "p_" : "b_") + now + "_" + countFiles(snap) + "_" + keys + ".json";
        File tmp = new File(dir, name + ".tmp");
        File out = new File(dir, name);
        write(tmp, text);
        if (!tmp.renameTo(out)) throw new IllegalStateException("rename failed");
        store.setLastHash(h);
        rotate();
        return parse(out);
    }

    private static void write(File f, String text) throws Exception {
        FileOutputStream os = new FileOutputStream(f);
        try {
            os.write(text.getBytes("UTF-8"));
            os.getFD().sync();
        } finally {
            os.close();
        }
    }

    private void rotate() {
        List<Info> all = list();
        int seen = 0;
        for (int i = 0; i < all.size(); i++) {
            Info in = all.get(i);
            if (in.pinned) continue;
            seen++;
            if (seen > KEEP) {
                try {
                    in.file.delete();
                } catch (Throwable t) {
                    // leftovers are harmless
                }
            }
        }
    }

    /** Newest first. */
    synchronized List<Info> list() {
        List<Info> out = new ArrayList<Info>();
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        for (int i = 0; i < fs.length; i++) {
            Info in = parse(fs[i]);
            if (in != null) out.add(in);
        }
        Collections.sort(out, new Comparator<Info>() {
            @Override
            public int compare(Info a, Info b) {
                return a.time < b.time ? 1 : (a.time > b.time ? -1 : 0);
            }
        });
        return out;
    }

    private static Info parse(File f) {
        try {
            String n = f.getName();
            if (!n.endsWith(".json")) return null;
            String[] p = n.substring(0, n.length() - 5).split("_");
            if (p.length != 4 || !(p[0].equals("b") || p[0].equals("p"))) return null;
            Info in = new Info();
            in.file = f;
            in.name = n;
            in.pinned = p[0].equals("p");
            in.time = Long.parseLong(p[1]);
            in.files = Integer.parseInt(p[2]);
            in.keys = Integer.parseInt(p[3]);
            return in;
        } catch (Throwable t) {
            return null;
        }
    }

    synchronized void delete(Info in) {
        try {
            in.file.delete();
        } catch (Throwable t) {
            // nothing to do
        }
    }

    synchronized void pin(Info in) throws Exception {
        if (in.pinned) return;
        String text = readText(in.file);
        File out = new File(dir, "p_" + in.time + "_" + in.files + "_" + in.keys + ".json");
        write(out, text);
        in.file.delete();
    }

    static String readText(File f) throws Exception {
        FileInputStream is = new FileInputStream(f);
        try {
            return readAll(is);
        } finally {
            is.close();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = is.read(buf)) > 0) {
            total += n;
            if (total > MAX_BYTES) throw new IllegalStateException("file too large");
            bo.write(buf, 0, n);
        }
        return bo.toString("UTF-8");
    }

    JSONObject load(Info in) throws Exception {
        return new JSONObject(readText(in.file));
    }

    // ---- comparing and restoring -------------------------------------------

    /** How many values from the copy are absent from the app's preferences right now. */
    Check check(JSONObject snap) {
        Check c = new Check();
        JSONObject files = snap.optJSONObject("files");
        if (files == null) return c;
        Iterator<String> it = files.keys();
        while (it.hasNext()) {
            String name = it.next();
            JSONObject one = files.optJSONObject(name);
            if (one == null || !safeName(name)) continue;
            SharedPreferences sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
            Iterator<String> ks = one.keys();
            while (ks.hasNext()) {
                String k = ks.next();
                c.total++;
                if (!sp.contains(k)) c.missing++;
            }
        }
        return c;
    }

    /**
     * Writes the values back. Only files that are protected right now are touched, and values that
     * are in the app already but not in the copy are left alone. Returns the number of values written.
     */
    int restore(JSONObject snap) {
        int written = 0;
        JSONObject files = snap.optJSONObject("files");
        if (files == null) return 0;
        List<String> allowed = targets();
        Iterator<String> it = files.keys();
        while (it.hasNext()) {
            String name = it.next();
            if (!safeName(name) || !allowed.contains(name)) continue;
            JSONObject one = files.optJSONObject(name);
            if (one == null) continue;
            SharedPreferences sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = sp.edit();
            int here = 0;
            Iterator<String> ks = one.keys();
            while (ks.hasNext()) {
                String k = ks.next();
                if (sensitive(k)) continue;
                try {
                    JSONArray cell = one.getJSONArray(k);
                    String t = cell.getString(0);
                    if (t.equals("b")) ed.putBoolean(k, cell.getBoolean(1));
                    else if (t.equals("i")) ed.putInt(k, cell.getInt(1));
                    else if (t.equals("l")) ed.putLong(k, cell.getLong(1));
                    else if (t.equals("f")) ed.putFloat(k, (float) cell.getDouble(1));
                    else if (t.equals("s")) ed.putString(k, cell.getString(1));
                    else if (t.equals("t")) {
                        JSONArray arr = cell.getJSONArray(1);
                        java.util.HashSet<String> set = new java.util.HashSet<String>();
                        for (int i = 0; i < arr.length(); i++) set.add(arr.getString(i));
                        ed.putStringSet(k, set);
                    } else continue;
                    here++;
                } catch (Throwable t) {
                    SafeNet.fail("restore " + name + "/" + k, t);
                }
            }
            if (here > 0 && ed.commit()) written += here;
        }
        return written;
    }

    // ---- a copy in the Downloads folder ------------------------------------

    boolean exportSupported() {
        return Build.VERSION.SDK_INT >= 29;
    }

    /** Writes the current state to Download/MargyT-Safe/margyt-safe-latest.json. */
    void exportNow() throws Exception {
        if (!exportSupported()) throw new IllegalStateException("android 10+");
        JSONObject snap = snapshot(null);
        if (countKeys(snap) == 0) throw new IllegalStateException("nothing to save");
        byte[] data = snap.toString().getBytes("UTF-8");
        ContentResolver cr = ctx.getContentResolver();
        Uri base = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        try {
            cr.delete(base, MediaStore.MediaColumns.DISPLAY_NAME + "=?", new String[]{EXPORT_NAME});
        } catch (Throwable t) {
            // an old file we do not own stays, the new one gets another name
        }
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, EXPORT_NAME);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, EXPORT_DIR);
        Uri u = cr.insert(base, cv);
        if (u == null) throw new IllegalStateException("insert failed");
        OutputStream os = cr.openOutputStream(u);
        if (os == null) throw new IllegalStateException("open failed");
        try {
            os.write(data);
        } finally {
            os.close();
        }
    }

    /** Reads the newest margyt-safe file this app put into Downloads. Returns null if there is none. */
    JSONObject importLatest() throws Exception {
        if (!exportSupported()) throw new IllegalStateException("android 10+");
        ContentResolver cr = ctx.getContentResolver();
        Uri base = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        Cursor c = cr.query(base, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?", new String[]{"margyt-safe-latest%"},
                MediaStore.MediaColumns.DATE_ADDED + " DESC");
        if (c == null) return null;
        try {
            if (!c.moveToFirst()) return null;
            long id = c.getLong(0);
            Uri u = Uri.withAppendedPath(base, String.valueOf(id));
            InputStream is = cr.openInputStream(u);
            if (is == null) return null;
            try {
                return new JSONObject(readAll(is));
            } finally {
                is.close();
            }
        } finally {
            c.close();
        }
    }
}
