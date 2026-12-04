package cat.mewrm.safe;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Clears old files from the app's cache folders. The system is allowed to empty these folders at any
 * time, so nothing that matters lives there; files touched recently are left alone, so a video that is
 * playing right now is not pulled out from under the player.
 */
final class Cleaner {
    static final long AUTO_LIMIT = 400L * 1024L * 1024L;
    static final long AUTO_TARGET = 250L * 1024L * 1024L;
    static final long DAY = 24L * 3600L * 1000L;
    static final long QUARTER = 30L * 60L * 1000L;
    private static final int MAX_FILES = 30000;

    private Cleaner() {
    }

    private static List<File> roots(Context c) {
        List<File> out = new ArrayList<File>();
        try {
            File a = c.getCacheDir();
            if (a != null) out.add(a);
        } catch (Throwable t) {
            // skip
        }
        try {
            File b = c.getExternalCacheDir();
            if (b != null) out.add(b);
        } catch (Throwable t) {
            // skip
        }
        return out;
    }

    private static void collect(File d, List<File> into, int depth) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (int i = 0; i < fs.length && into.size() < MAX_FILES; i++) {
            File f = fs[i];
            if (f.isDirectory()) {
                if (depth < 8) collect(f, into, depth + 1);
            } else {
                into.add(f);
            }
        }
    }

    /** Total size of the cache folders in bytes. */
    static long size(Context c) {
        long total = 0;
        List<File> all = new ArrayList<File>();
        List<File> r = roots(c);
        for (int i = 0; i < r.size(); i++) collect(r.get(i), all, 0);
        for (int i = 0; i < all.size(); i++) total += all.get(i).length();
        return total;
    }

    /** Free space on the phone's storage in bytes, or -1. */
    static long freeSpace(Context c) {
        try {
            return c.getFilesDir().getUsableSpace();
        } catch (Throwable t) {
            return -1L;
        }
    }

    /**
     * Deletes files older than `minAge`, oldest first. If `keepBytes` is above zero it stops as soon as the cache
     * is that small. Returns the number of bytes freed.
     */
    static long clean(Context c, long minAge, long keepBytes) {
        List<File> all = new ArrayList<File>();
        List<File> r = roots(c);
        for (int i = 0; i < r.size(); i++) collect(r.get(i), all, 0);
        long total = 0;
        for (int i = 0; i < all.size(); i++) total += all.get(i).length();
        Collections.sort(all, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                long x = a.lastModified();
                long y = b.lastModified();
                return x < y ? -1 : (x > y ? 1 : 0);
            }
        });
        long now = System.currentTimeMillis();
        long freed = 0;
        for (int i = 0; i < all.size(); i++) {
            if (keepBytes > 0 && total - freed <= keepBytes) break;
            File f = all.get(i);
            if (now - f.lastModified() < minAge) break;
            long len = f.length();
            try {
                if (f.delete()) freed += len;
            } catch (Throwable t) {
                // a locked file stays
            }
        }
        return freed;
    }
}
