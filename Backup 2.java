package cat.mewrm.safe;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Base64;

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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Copies the chosen settings of margy t into small files and puts them back.
 *
 *  - preference files (by default every one with "margy" in its name) are read and written through
 *    the normal SharedPreferences API, so the app sees the values the same way as after a change by hand;
 *  - look files (json, text, pictures) in margy folders are copied as they are;
 *  - copies live in the app's own storage, a second copy in the app's external folder,
 *    and, on request, in Downloads and as plain text.
 *
 * Every copy carries a checksum, so a damaged copy is noticed instead of being restored.
 * Logins, tokens, cookies and anything that looks like one are never copied.
 */
final class Backup {
    static final int KEEP = 6;
    static final int KEEP_OLD = 6;
    private static final long OLD_BUCKET_MS = 8L * 3600L * 1000L;
    private static final int MAX_TEXT = 9000000;
    private static final int MAX_BLOB = 1000000;
    private static final int MAX_BLOBS_TOTAL = 3000000;
    private static final int MAX_SCAN = 4000;
    private static final String EXPORT_NAME = "margyt-safe-latest.json";
    private static final String EXPORT_DIR = "Download/MargyT-Safe";
    private static final String MAGIC = "SN2 ";
    private static final String[] BLOB_EXT = {".json", ".txt", ".xml", ".cfg", ".ini", ".properties", ".png", ".jpg", ".jpeg", ".webp", ".gif", ".ttf", ".otf"};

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

    static final class Loaded {
        Info info;
        JSONObject snap;
    }

    private final Context ctx;
    private final Store store;
    private final File dir;
    private final File mirror;
    private final Map<String, String> digests = new HashMap<String, String>();
    private String idxName = "";
    private Index idx;
    private final Set<String> bad = new HashSet<String>();
    private SharedPreferences.OnSharedPreferenceChangeListener watcher;
    private final Set<String> watched = new HashSet<String>();

    Backup(Context c, Store s) {
        ctx = c;
        store = s;
        dir = new File(c.getFilesDir(), "mewrm_safenet");
        File ext = null;
        try {
            File e = c.getExternalFilesDir(null);
            if (e != null) ext = new File(e, "mewrm_safenet");
        } catch (Throwable t) {
            // no second place is fine
        }
        mirror = ext;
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
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals(Store.PREFS) || n.equals(Bridge.FILE)) return false;
        // margy t's own files (the names of its newer sections, such as coins or gifts, keep the same word),
        // and the preferences of the other mewrm plugins, for example Creator Kit's own hashtag sets
        return n.contains("margy") || n.contains("narezany") || n.startsWith("mewrm_") || n.startsWith("mewrm.");
    }

    // ---- groups: what the copy holds, in words -----------------------------

    static final String[] GROUPS = {"Оформление", "Коины и задания", "Подарки и маркет", "Шрифты, значки, рамки", "Музыка", "Плагины mewrm", "Остальное"};

    private static boolean has(String s, String[] words) {
        for (int i = 0; i < words.length; i++) {
            if (s.contains(words[i])) return true;
        }
        return false;
    }

    private static final String[] W_COINS = {"coin", "koin", "balance", "wallet", "streak", "quest", "task", "daily", "weekly", "exchange", "promo", "bonus", "reward", "tapped", "flip"};
    private static final String[] W_GIFTS = {"gift", "present", "collect", "market", "lot", "pinned", "showcase", "upgrade", "inventory"};
    private static final String[] W_FONTS = {"font", "typeface", "badge", "frame", "gradient", "nick", "emblem", "sticker"};
    private static final String[] W_MUSIC = {"music", "track", "playlist", "lyric", "ambient", "player", "offline", "soundcloud", "youtube", "liked", "likes", "queue", "volume"};
    private static final String[] W_LOOK = {"theme", "dark", "amoled", "accent", "color", "colour", "style", "glass", "fluent", "material", "blur", "wallpaper", "icon", "layout", "animation", "tab", "shape", "round"};

    /** Which part of margy t a value belongs to. Only used to show the person what is in the copy. */
    static String group(String file, String key) {
        String f = file.toLowerCase(Locale.ROOT);
        String k = key.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
        if (f.startsWith("mewrm_") || f.startsWith("mewrm.")) return GROUPS[5];
        String all = f + " " + k;
        if (has(all, W_COINS)) return GROUPS[1];
        if (has(all, W_GIFTS)) return GROUPS[2];
        if (has(all, W_FONTS)) return GROUPS[3];
        if (has(all, W_MUSIC)) return GROUPS[4];
        if (has(all, W_LOOK)) return GROUPS[0];
        return GROUPS[6];
    }

    /** The same count for what margy t holds right now (read from the open preference files, no copy needed). */
    Map<String, Integer> liveGroups() {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < GROUPS.length; i++) out.put(GROUPS[i], 0);
        try {
            List<String> names = targets();
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                Map<String, ?> all = ctx.getSharedPreferences(n, Context.MODE_PRIVATE).getAll();
                if (all == null) continue;
                for (String k : all.keySet()) {
                    if (k == null || sensitive(k)) continue;
                    String g = group(n, k);
                    out.put(g, out.get(g) + 1);
                }
            }
        } catch (Throwable t) {
            SafeNet.fail("liveGroups", t);
        }
        return out;
    }

    /** Group name to the number of values in a copy (files and appearance values together). */
    static Map<String, Integer> groupCounts(JSONObject snap) {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < GROUPS.length; i++) out.put(GROUPS[i], 0);
        if (snap == null) return out;
        JSONObject files = snap.optJSONObject("files");
        if (files != null) {
            Iterator<String> it = files.keys();
            while (it.hasNext()) {
                String name = it.next();
                JSONObject one = files.optJSONObject(name);
                if (one == null) continue;
                Iterator<String> ks = one.keys();
                while (ks.hasNext()) {
                    String g = group(name, ks.next());
                    out.put(g, out.get(g) + 1);
                }
            }
        }
        JSONObject ui = snap.optJSONObject("ui");
        if (ui != null) {
            int n = countIn(ui);
            out.put(GROUPS[0], out.get(GROUPS[0]) + n);
        }
        return out;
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

    static boolean sensitiveValue(String v) {
        return v.startsWith("eyJ") && v.length() > 60;
    }

    static boolean safeName(String n) {
        return n.length() > 0 && n.length() < 120 && n.matches("[A-Za-z0-9_.\\-]+");
    }

    // ---- appearance settings of the host app (TikTok itself) ---------------

    private static final String[] UI_WORDS = {
        "theme", "dark", "night", "amoled", "light", "color", "colour", "accent", "font", "textsize", "text_size", "language", "locale",
        "autoplay", "auto_play", "volume", "mute", "haptic", "vibrat", "caption", "subtitle", "wifi", "datasaver", "data_saver",
        "quality", "resolution", "loop", "gesture", "swipe", "layout", "style", "skin", "wallpaper", "blur", "animation", "density",
        "scale", "fullscreen", "orientation", "sound", "notification"
    };
    private static final String[] NOT_UI_WORDS = {
        "id", "ids", "uuid", "guid", "device", "install", "imei", "udid", "ts", "time", "timestamp", "date", "count", "counter", "last",
        "cache", "cached", "version", "ver", "abtest", "experiment", "exp", "config", "hash", "md5", "sha", "fingerprint", "ip",
        "lat", "lng", "latitude", "longitude", "location", "uri", "url", "path", "json", "data", "user", "name", "nickname", "avatar",
        "address", "debug", "test", "migrated", "migration", "first", "flag", "flags", "tmp", "temp"
    };
    private static final int MAX_UI_FILE = 300000;

    /** True for names that look like a plain appearance or comfort setting and nothing else. */
    static boolean uiKey(String key) {
        if (key.length() > 80 || sensitive(key)) return false;
        String s = key.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
        boolean hit = false;
        for (int i = 0; i < UI_WORDS.length; i++) {
            if (s.contains(UI_WORDS[i])) {
                hit = true;
                break;
            }
        }
        if (!hit) return false;
        String[] words = s.split("[^a-z0-9]+");
        for (int i = 0; i < words.length; i++) {
            for (int k = 0; k < NOT_UI_WORDS.length; k++) {
                if (words[i].equals(NOT_UI_WORDS[k])) return false;
            }
        }
        return true;
    }

    private static boolean uiFile(String name) {
        return safeName(name) && !sensitive(name) && !name.equals(Store.PREFS);
    }

    private static String unescape(String v) {
        return v.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    private static final java.util.regex.Pattern ENTRY = java.util.regex.Pattern.compile(
            "<(boolean|int|long|float|string)\\s+name=\"([^\"]*)\"(?:\\s+value=\"([^\"]*)\")?\\s*(?:/>|>([^<]*)</string>)");

    /**
     * Reads appearance settings out of the other preference files straight from their xml, so the files are not loaded
     * into memory. Returns file name to (key to typed cell).
     */
    Map<String, Map<String, JSONArray>> uiScan() {
        Map<String, Map<String, JSONArray>> out = new HashMap<String, Map<String, JSONArray>>();
        if (!store.ui()) return out;
        try {
            Set<String> mine = new HashSet<String>(targets());
            File d = new File(ctx.getApplicationInfo().dataDir, "shared_prefs");
            List<String> all = allPrefs();
            for (int i = 0; i < all.size(); i++) {
                String name = all.get(i);
                if (mine.contains(name) || isAuto(name) || !uiFile(name)) continue;
                File f = new File(d, name + ".xml");
                long len = f.length();
                if (len <= 0 || len > MAX_UI_FILE) continue;
                String xml;
                try {
                    xml = new String(readBytes(f), "UTF-8");
                } catch (Throwable t) {
                    continue;
                }
                java.util.regex.Matcher m = ENTRY.matcher(xml);
                Map<String, JSONArray> keys = new HashMap<String, JSONArray>();
                while (m.find() && keys.size() < 60) {
                    String type = m.group(1);
                    String key = unescape(m.group(2));
                    if (!uiKey(key)) continue;
                    String raw = m.group(3);
                    String text = m.group(4);
                    try {
                        JSONArray cell = new JSONArray();
                        if (type.equals("boolean") && raw != null) {
                            cell.put("b");
                            cell.put("true".equals(raw));
                        } else if (type.equals("int") && raw != null) {
                            cell.put("i");
                            cell.put(Integer.parseInt(raw));
                        } else if (type.equals("long") && raw != null) {
                            cell.put("l");
                            cell.put(Long.parseLong(raw));
                        } else if (type.equals("float") && raw != null) {
                            cell.put("f");
                            cell.put(Double.parseDouble(raw));
                        } else if (type.equals("string")) {
                            String v = text == null ? (raw == null ? "" : unescape(raw)) : unescape(text);
                            if (v.length() > 40 || sensitiveValue(v)) continue;
                            cell.put("s");
                            cell.put(v);
                        } else {
                            continue;
                        }
                        keys.put(key, cell);
                    } catch (Throwable t) {
                        // skip an odd value
                    }
                }
                if (!keys.isEmpty()) out.put(name, keys);
            }
        } catch (Throwable t) {
            SafeNet.fail("uiScan", t);
        }
        return out;
    }

    // ---- look files --------------------------------------------------------

    private static boolean okExt(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (int i = 0; i < BLOB_EXT.length; i++) {
            if (n.endsWith(BLOB_EXT[i])) return true;
        }
        return false;
    }

    private static boolean safeRel(String rel) {
        if (rel.length() == 0 || rel.length() > 200 || rel.startsWith("/") || rel.contains("..")) return false;
        if (!rel.matches("[\\p{L}\\p{N}_.\\- /]+")) return false;
        String[] seg = rel.split("/");
        boolean marked = false;
        for (int i = 0; i < seg.length; i++) {
            if (isAuto(seg[i])) marked = true;
        }
        return marked && okExt(seg[seg.length - 1]);
    }

    /** Files in margy folders (or with margy in the name) under the app's files folder. */
    List<File> blobFiles() {
        List<File> out = new ArrayList<File>();
        try {
            File root = ctx.getFilesDir();
            int[] seen = {0};
            walk(root, 0, false, out, seen);
        } catch (Throwable t) {
            SafeNet.fail("blobFiles", t);
        }
        return out;
    }

    private void walk(File d, int depth, boolean inside, List<File> out, int[] seen) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (int i = 0; i < fs.length; i++) {
            if (++seen[0] > MAX_SCAN) return;
            File f = fs[i];
            String n = f.getName();
            if (f.isDirectory()) {
                if (depth < 3 && !n.equals("mewrm_safenet")) walk(f, depth + 1, inside || isAuto(n), out, seen);
            } else if ((inside || isAuto(n)) && okExt(n) && f.length() > 0 && f.length() <= MAX_BLOB) {
                out.add(f);
            }
        }
    }

    private String rel(File f) {
        String root = ctx.getFilesDir().getPath();
        String p = f.getPath();
        return p.startsWith(root + "/") ? p.substring(root.length() + 1) : p;
    }

    private String digest(File f) throws Exception {
        String key = f.getPath() + "|" + f.length() + "|" + f.lastModified();
        String d = digests.get(key);
        if (d == null) {
            d = sha1(readBytes(f));
            digests.put(key, d);
        }
        return d;
    }

    // ---- snapshot ----------------------------------------------------------

    /** blobMode: 0 = settings only, 1 = also a fingerprint of the files (no file data), 2 = files with their data. */
    JSONObject snapshot(List<String> lines, int blobMode) throws Exception {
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
                    if (sensitiveValue((String) v)) continue;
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
        root.put("v", 2);
        root.put("time", System.currentTimeMillis());
        try {
            root.put("sn", SafeNet.VERSION);
            root.put("sdk", Build.VERSION.SDK_INT);
            String hv = hostVersion();
            if (hv.length() > 0) root.put("host", hv);
        } catch (Throwable ignored) {
            // the note about versions is optional
        }
        root.put("files", files);
        Map<String, Map<String, JSONArray>> ui = uiScan();
        if (!ui.isEmpty()) {
            JSONObject uj = new JSONObject();
            for (Map.Entry<String, Map<String, JSONArray>> fe : ui.entrySet()) {
                JSONObject one = new JSONObject();
                for (Map.Entry<String, JSONArray> ke : fe.getValue().entrySet()) {
                    one.put(ke.getKey(), ke.getValue());
                    if (lines != null) lines.add("U|" + fe.getKey() + "|" + ke.getKey() + "|" + ke.getValue());
                }
                uj.put(fe.getKey(), one);
            }
            root.put("ui", uj);
        }
        if (blobMode > 0 && store.blobs()) {
            JSONObject blobs = new JSONObject();
            List<File> bf = blobFiles();
            int total = 0;
            for (int i = 0; i < bf.size(); i++) {
                File f = bf.get(i);
                String r = rel(f);
                if (!safeRel(r)) continue;
                if (total + f.length() > MAX_BLOBS_TOTAL) break;
                total += (int) f.length();
                if (lines != null) lines.add("F|" + r + "|" + digest(f));
                if (blobMode == 2) blobs.put(r, Base64.encodeToString(readBytes(f), Base64.NO_WRAP));
                else blobs.put(r, "");
            }
            if (blobs.length() > 0 && blobMode == 2) root.put("blobs", blobs);
        }
        return root;
    }

    /** Version name of the app margy t runs in (TikTok), "" if unknown. Kept in every copy, so a copy from another version is recognised. */
    String hostVersion() {
        try {
            String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    static int countKeys(JSONObject snap) {
        return countIn(snap.optJSONObject("files")) + countIn(snap.optJSONObject("ui"));
    }

    private static int countIn(JSONObject files) {
        int n = 0;
        if (files != null) {
            Iterator<String> it = files.keys();
            while (it.hasNext()) {
                JSONObject one = files.optJSONObject(it.next());
                if (one != null) n += one.length();
            }
        }
        return n;
    }

    static int countFiles(JSONObject snap) {
        JSONObject files = snap.optJSONObject("files");
        JSONObject blobs = snap.optJSONObject("blobs");
        return (files == null ? 0 : files.length()) + (blobs == null ? 0 : blobs.length());
    }

    static int countAll(JSONObject snap) {
        JSONObject blobs = snap.optJSONObject("blobs");
        return countKeys(snap) + (blobs == null ? 0 : blobs.length());
    }

    private static String hash(List<String> lines) throws Exception {
        Collections.sort(lines);
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        for (int i = 0; i < lines.size(); i++) {
            md.update(lines.get(i).getBytes("UTF-8"));
            md.update((byte) 10);
        }
        return hex(md.digest());
    }

    private static String hex(byte[] d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i++) sb.append(String.format(Locale.ROOT, "%02x", d[i] & 0xff));
        return sb.toString();
    }

    static String sha1(byte[] data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-1").digest(data));
    }

    // ---- text form with a checksum ----------------------------------------

    static String encode(JSONObject snap) throws Exception {
        String body = snap.toString();
        return MAGIC + sha1(body.getBytes("UTF-8")) + "\n" + body;
    }

    /** Reads a copy. A copy with a checksum is verified; plain JSON is accepted too. */
    static JSONObject decode(String text) throws Exception {
        String t = text.trim();
        if (t.startsWith(MAGIC)) {
            int nl = t.indexOf('\n');
            if (nl < 0) throw new IllegalStateException("broken copy");
            String sum = t.substring(MAGIC.length(), nl).trim();
            String body = t.substring(nl + 1);
            if (!sum.equals(sha1(body.getBytes("UTF-8")))) throw new IllegalStateException("checksum mismatch");
            return new JSONObject(body);
        }
        return new JSONObject(t);
    }

    // ---- saving and listing ------------------------------------------------

    /**
     * Saves the current state as a new copy. Returns null if nothing changed (and pin is false) or there is nothing to save.
     * `blobsOk` false leaves the look files out (used when memory is nearly full).
     */
    synchronized Info save(boolean pin, boolean blobsOk) throws Exception {
        List<String> lines = new ArrayList<String>();
        JSONObject probe = snapshot(lines, blobsOk ? 1 : 0);
        if (countKeys(probe) == 0 && lines.isEmpty()) return null;
        String h = hash(lines);
        if (!pin && h.equals(store.lastHash())) return null;
        JSONObject snap = snapshot(null, blobsOk ? 2 : 0);
        if (countAll(snap) == 0) return null;
        String text = encode(snap);
        if (text.length() > MAX_TEXT) throw new IllegalStateException("backup too large");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("no folder");
        long now = System.currentTimeMillis();
        String name = (pin ? "p_" : "b_") + now + "_" + countFiles(snap) + "_" + countAll(snap) + ".json";
        File out = new File(dir, name);
        writeAtomic(out, text.getBytes("UTF-8"));
        store.setLastHash(h);
        copyToMirror(out, name);
        idxName = name;
        idx = index(snap);
        rotate();
        return parse(out);
    }

    synchronized Info save(boolean pin) throws Exception {
        return save(pin, true);
    }

    private void copyToMirror(File out, String name) {
        try {
            if (mirror == null) return;
            if (!mirror.isDirectory() && !mirror.mkdirs()) return;
            writeAtomic(new File(mirror, name), readBytes(out));
        } catch (Throwable t) {
            SafeNet.fail("mirror", t);
        }
    }

    private static void writeAtomic(File out, byte[] data) throws Exception {
        File tmp = new File(out.getPath() + ".tmp");
        FileOutputStream os = new FileOutputStream(tmp);
        try {
            os.write(data);
            os.getFD().sync();
        } finally {
            os.close();
        }
        if (!tmp.renameTo(out)) {
            out.delete();
            if (!tmp.renameTo(out)) throw new IllegalStateException("rename failed");
        }
    }

    /** Keeps the newest copies, plus a few older ones spread over time, so one good copy is not pushed out within an hour. */
    private void rotate() {
        List<Info> all = list();
        int recent = 0;
        int old = 0;
        Set<Long> buckets = new HashSet<Long>();
        for (int i = 0; i < all.size(); i++) {
            Info in = all.get(i);
            if (in.pinned) continue;
            if (recent < KEEP) {
                recent++;
                continue;
            }
            long bucket = in.time / OLD_BUCKET_MS;
            if (old < KEEP_OLD && buckets.add(bucket)) {
                old++;
                continue;
            }
            delete(in);
        }
    }

    /** Newest first; copies from both places, without doubles. */
    synchronized List<Info> list() {
        Map<String, Info> byName = new LinkedHashMap<String, Info>();
        scan(dir, byName);
        scan(mirror, byName);
        List<Info> out = new ArrayList<Info>(byName.values());
        Collections.sort(out, new Comparator<Info>() {
            @Override
            public int compare(Info a, Info b) {
                return a.time < b.time ? 1 : (a.time > b.time ? -1 : 0);
            }
        });
        return out;
    }

    private static void scan(File d, Map<String, Info> into) {
        if (d == null) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (int i = 0; i < fs.length; i++) {
            Info in = parse(fs[i]);
            if (in != null && !into.containsKey(in.name)) into.put(in.name, in);
        }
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
            new File(dir, in.name).delete();
            if (mirror != null) new File(mirror, in.name).delete();
        } catch (Throwable t) {
            // nothing to do
        }
    }

    synchronized void pin(Info in) throws Exception {
        if (in.pinned) return;
        JSONObject snap = load(in);
        String text = encode(snap);
        String name = "p_" + in.time + "_" + in.files + "_" + in.keys + ".json";
        writeAtomic(new File(dir, name), text.getBytes("UTF-8"));
        copyToMirror(new File(dir, name), name);
        delete(in);
    }

    static byte[] readBytes(File f) throws Exception {
        FileInputStream is = new FileInputStream(f);
        try {
            return readAll(is, MAX_TEXT);
        } finally {
            is.close();
        }
    }

    private static byte[] readAll(InputStream is, int limit) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        int total = 0;
        while ((n = is.read(buf)) > 0) {
            total += n;
            if (total > limit) throw new IllegalStateException("file too large");
            bo.write(buf, 0, n);
        }
        return bo.toByteArray();
    }

    /** Reads and verifies a copy; falls back to the second place if the first one is damaged. */
    synchronized JSONObject load(Info in) throws Exception {
        Exception last = null;
        File[] places = {new File(dir, in.name), mirror == null ? null : new File(mirror, in.name)};
        for (int i = 0; i < places.length; i++) {
            File f = places[i];
            if (f == null || !f.isFile()) continue;
            try {
                JSONObject snap = decode(new String(readBytes(f), "UTF-8"));
                bad.remove(in.name);
                return snap;
            } catch (Exception e) {
                last = e;
            }
        }
        bad.add(in.name);
        throw last != null ? last : new IllegalStateException("copy not found");
    }

    /** The newest copy that is not damaged, or null. */
    Loaded newestValid() {
        List<Info> all = list();
        for (int i = 0; i < all.size(); i++) {
            try {
                Loaded l = new Loaded();
                l.info = all.get(i);
                l.snap = load(l.info);
                return l;
            } catch (Throwable t) {
                SafeNet.fail("damaged copy " + all.get(i).name, t);
            }
        }
        return null;
    }

    boolean isBad(Info in) {
        return bad.contains(in.name);
    }

    /** Just the names inside a copy: small, kept in memory, enough to see what has gone missing. */
    static final class Index {
        final Map<String, List<String>> prefs = new HashMap<String, List<String>>();
        final List<String> files = new ArrayList<String>();
    }

    static Index index(JSONObject snap) {
        Index x = new Index();
        JSONObject files = snap.optJSONObject("files");
        if (files != null) {
            Iterator<String> it = files.keys();
            while (it.hasNext()) {
                String name = it.next();
                JSONObject one = files.optJSONObject(name);
                if (one == null || !safeName(name)) continue;
                List<String> ks = new ArrayList<String>();
                Iterator<String> ki = one.keys();
                while (ki.hasNext()) ks.add(ki.next());
                x.prefs.put(name, ks);
            }
        }
        JSONObject blobs = snap.optJSONObject("blobs");
        if (blobs != null) {
            Iterator<String> it = blobs.keys();
            while (it.hasNext()) {
                String r = it.next();
                if (safeRel(r)) x.files.add(r);
            }
        }
        return x;
    }

    /** The index of the newest good copy; reads the copy only if it is not already known. Null if there is none. */
    synchronized Index newestIndex(Info[] which) {
        List<Info> all = list();
        if (all.isEmpty()) return null;
        Info top = all.get(0);
        if (idx != null && idxName.equals(top.name)) {
            if (which != null) which[0] = top;
            return idx;
        }
        Loaded l = newestValid();
        if (l == null) return null;
        idxName = l.info.name;
        idx = index(l.snap);
        if (which != null) which[0] = l.info;
        return idx;
    }

    static boolean lossy(Check c) {
        return c.total >= 5 && c.missing >= 3 && c.missing * 100 >= c.total * 25;
    }

    // ---- comparing and restoring -------------------------------------------

    /** How many values and files from the copy are absent from the app right now. Creates nothing. */
    Check check(JSONObject snap) {
        return check(index(snap));
    }

    Check check(Index x) {
        Check c = new Check();
        Set<String> existing = new HashSet<String>(allPrefs());
        for (Map.Entry<String, List<String>> e : x.prefs.entrySet()) {
            boolean here = existing.contains(e.getKey());
            SharedPreferences sp = here ? ctx.getSharedPreferences(e.getKey(), Context.MODE_PRIVATE) : null;
            for (int i = 0; i < e.getValue().size(); i++) {
                c.total++;
                if (sp == null || !sp.contains(e.getValue().get(i))) c.missing++;
            }
        }
        File root = ctx.getFilesDir();
        for (int i = 0; i < x.files.size(); i++) {
            c.total++;
            if (!new File(root, x.files.get(i)).isFile()) c.missing++;
        }
        return c;
    }

    /**
     * Writes the values and files back. Only protected files are touched; values that are in the app
     * already but not in the copy are left alone. Returns the number of values and files written.
     */
    /** Values the last restore left alone because the app keeps them in another type now. */
    int skipped;

    private static boolean sameType(String t, Object cur) {
        if (t.equals("b")) return cur instanceof Boolean;
        if (t.equals("i")) return cur instanceof Integer;
        if (t.equals("l")) return cur instanceof Long;
        if (t.equals("f")) return cur instanceof Float;
        if (t.equals("s")) return cur instanceof String;
        if (t.equals("t")) return cur instanceof Set;
        return true;
    }

    int restore(JSONObject snap) {
        skipped = 0;
        int written = 0;
        JSONObject files = snap.optJSONObject("files");
        if (files != null) {
            Set<String> allowed = new HashSet<String>(targets());
            List<String> extra = store.extraFiles();
            Iterator<String> it = files.keys();
            while (it.hasNext()) {
                String name = it.next();
                if (!safeName(name) || name.equals(Store.PREFS)) continue;
                if (!allowed.contains(name) && !isAuto(name) && !extra.contains(name)) continue;
                JSONObject one = files.optJSONObject(name);
                if (one == null) continue;
                SharedPreferences sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
                SharedPreferences.Editor ed = sp.edit();
                Map<String, ?> now = null;
                try {
                    now = sp.getAll();
                } catch (Throwable t) {
                    // without it the guard below is simply off
                }
                int here = 0;
                Iterator<String> ks = one.keys();
                while (ks.hasNext()) {
                    String k = ks.next();
                    if (sensitive(k)) continue;
                    try {
                        JSONArray cell = one.getJSONArray(k);
                        String t = cell.getString(0);
                        // a newer margy t may keep the same name in another type: writing the old type would
                        // make the app fail when it reads the value, so such a value is left as the app has it
                        if (now != null && now.get(k) != null && !sameType(t, now.get(k))) {
                            skipped++;
                            continue;
                        }
                        if (t.equals("b")) ed.putBoolean(k, cell.getBoolean(1));
                        else if (t.equals("i")) ed.putInt(k, cell.getInt(1));
                        else if (t.equals("l")) ed.putLong(k, cell.getLong(1));
                        else if (t.equals("f")) ed.putFloat(k, (float) cell.getDouble(1));
                        else if (t.equals("s")) {
                            String sv = cell.getString(1);
                            if (sensitiveValue(sv)) continue;
                            ed.putString(k, sv);
                        } else if (t.equals("t")) {
                            JSONArray arr = cell.getJSONArray(1);
                            HashSet<String> set = new HashSet<String>();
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
        }
        JSONObject ui = snap.optJSONObject("ui");
        if (ui != null && store.ui()) {
            Set<String> existing = new HashSet<String>(allPrefs());
            Iterator<String> it = ui.keys();
            while (it.hasNext()) {
                String name = it.next();
                if (!uiFile(name) || isAuto(name) || !existing.contains(name)) continue;
                JSONObject one = ui.optJSONObject(name);
                if (one == null) continue;
                SharedPreferences.Editor ed = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit();
                int here = 0;
                Iterator<String> ks = one.keys();
                while (ks.hasNext()) {
                    String k = ks.next();
                    if (!uiKey(k)) continue;
                    try {
                        JSONArray cell = one.getJSONArray(k);
                        String t = cell.getString(0);
                        if (t.equals("b")) ed.putBoolean(k, cell.getBoolean(1));
                        else if (t.equals("i")) ed.putInt(k, cell.getInt(1));
                        else if (t.equals("l")) ed.putLong(k, cell.getLong(1));
                        else if (t.equals("f")) ed.putFloat(k, (float) cell.getDouble(1));
                        else if (t.equals("s")) {
                            String sv = cell.getString(1);
                            if (sv.length() > 40 || sensitiveValue(sv)) continue;
                            ed.putString(k, sv);
                        } else continue;
                        here++;
                    } catch (Throwable t) {
                        SafeNet.fail("restore ui " + name + "/" + k, t);
                    }
                }
                if (here > 0 && ed.commit()) written += here;
            }
        }
        JSONObject blobs = snap.optJSONObject("blobs");
        if (blobs != null && store.blobs()) {
            File root = ctx.getFilesDir();
            Iterator<String> it = blobs.keys();
            while (it.hasNext()) {
                String r = it.next();
                try {
                    if (!safeRel(r)) continue;
                    File dest = new File(root, r);
                    String rp = root.getCanonicalPath();
                    String dp = dest.getCanonicalPath();
                    if (!dp.startsWith(rp + "/")) continue;
                    byte[] data = Base64.decode(blobs.getString(r), Base64.NO_WRAP);
                    File parent = dest.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) continue;
                    writeAtomic(dest, data);
                    written++;
                } catch (Throwable t) {
                    SafeNet.fail("restore file " + r, t);
                }
            }
        }
        return written;
    }

    // ---- watching for changes ----------------------------------------------

    /** Calls `onChange` (on the thread that changed the value) whenever a protected preference file changes. */
    synchronized void watch(final Runnable onChange) {
        if (watcher == null) {
            watcher = new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    try {
                        if (key != null && sensitive(key)) return;
                        onChange.run();
                    } catch (Throwable t) {
                        SafeNet.fail("watch", t);
                    }
                }
            };
        }
        List<String> names = targets();
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            if (watched.add(n)) {
                try {
                    ctx.getSharedPreferences(n, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(watcher);
                } catch (Throwable t) {
                    watched.remove(n);
                    SafeNet.fail("watch " + n, t);
                }
            }
        }
    }

    // ---- a copy in the Downloads folder ------------------------------------

    boolean exportSupported() {
        return Build.VERSION.SDK_INT >= 29;
    }

    /** Writes the current state to Download/MargyT-Safe/margyt-safe-latest.json. */
    void exportNow() throws Exception {
        if (!exportSupported()) throw new IllegalStateException("android 10+");
        JSONObject snap = snapshot(null, Health.percent() < 90 ? 2 : 0);
        if (countAll(snap) == 0) throw new IllegalStateException("nothing to save");
        byte[] data = encode(snap).getBytes("UTF-8");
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
        store.setFileTime(System.currentTimeMillis());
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
                return decode(new String(readAll(is, MAX_TEXT), "UTF-8"));
            } finally {
                is.close();
            }
        } finally {
            c.close();
        }
    }

    // ---- a copy as plain text ----------------------------------------------

    /** Settings only (no pictures), small enough for the clipboard or a message. */
    String asText() throws Exception {
        JSONObject snap = snapshot(null, 0);
        if (countKeys(snap) == 0) throw new IllegalStateException("nothing to save");
        return encode(snap);
    }
}
