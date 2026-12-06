package cat.mewrm.safe;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Watches how full the app's memory is and what the system says about earlier exits of the app.
 * It cannot fix anything; it records facts so a crash can be shown to the author of the mod.
 */
final class Health {
    static final class Exit {
        long time;
        int reason;
        String desc;

        boolean crashLike() {
            return reason == 4 || reason == 5 || reason == 6 || reason == 3 || reason == 9 || reason == 7;
        }
    }

    private static final int KEEP = 60;

    private final Context ctx;
    private final File file;
    private final List<String> now = new ArrayList<String>();
    private List<String> before = new ArrayList<String>();

    Health(Context c) {
        ctx = c;
        file = new File(new File(c.getFilesDir(), "mewrm_safenet"), "heap.log");
        loadBefore();
    }

    private void loadBefore() {
        try {
            if (!file.isFile()) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                List<String> lines = new ArrayList<String>();
                String s;
                while ((s = r.readLine()) != null) lines.add(s);
                before = lines;
            } finally {
                r.close();
            }
        } catch (Throwable t) {
            SafeNet.fail("loadBefore", t);
        }
    }

    // ---- memory ------------------------------------------------------------

    static long usedBytes() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    static long maxBytes() {
        return Runtime.getRuntime().maxMemory();
    }

    static int percent() {
        long max = maxBytes();
        return max <= 0 ? 0 : (int) (usedBytes() * 100L / max);
    }

    static long mb(long bytes) {
        return bytes / (1024L * 1024L);
    }

    /** Remembers one reading. Returns the fill in percent. */
    synchronized int sample() {
        int p = percent();
        now.add(System.currentTimeMillis() + "|" + mb(usedBytes()) + "|" + mb(maxBytes()));
        while (now.size() > KEEP) now.remove(0);
        return p;
    }

    /** Writes the readings to disk, so they survive a crash. Call from a background thread. */
    synchronized void flush() {
        try {
            File dir = file.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < now.size(); i++) sb.append(now.get(i)).append('\n');
            File tmp = new File(dir, "heap.log.tmp");
            FileOutputStream os = new FileOutputStream(tmp);
            try {
                os.write(sb.toString().getBytes("UTF-8"));
            } finally {
                os.close();
            }
            if (!tmp.renameTo(file)) {
                file.delete();
                tmp.renameTo(file);
            }
        } catch (Throwable t) {
            SafeNet.fail("flush", t);
        }
    }

    // ---- earlier exits -----------------------------------------------------

    List<Exit> exits(int max) {
        List<Exit> out = new ArrayList<Exit>();
        if (Build.VERSION.SDK_INT < 30) return out;
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return out;
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(null, 0, max);
            if (list == null) return out;
            for (int i = 0; i < list.size(); i++) {
                ApplicationExitInfo in = list.get(i);
                Exit e = new Exit();
                e.time = in.getTimestamp();
                e.reason = in.getReason();
                e.desc = in.getDescription();
                out.add(e);
            }
        } catch (Throwable t) {
            SafeNet.fail("exits", t);
        }
        return out;
    }

    /** How many earlier exits in the last `hours` hours look like a crash (needs Android 11+). */
    int crashesSince(int hours) {
        long from = System.currentTimeMillis() - hours * 3600L * 1000L;
        int n = 0;
        List<Exit> ex = exits(20);
        for (int i = 0; i < ex.size(); i++) {
            if (ex.get(i).time >= from && ex.get(i).crashLike()) n++;
        }
        return n;
    }

    static String reasonName(int r) {
        switch (r) {
            case 1: return "выход самого приложения";
            case 2: return "убит сигналом";
            case 3: return "нехватка памяти в системе";
            case 4: return "вылет (исключение)";
            case 5: return "вылет в нативном коде";
            case 6: return "приложение не отвечало";
            case 7: return "не запустилось";
            case 8: return "системное разрешение";
            case 9: return "чрезмерное потребление ресурсов";
            case 10: return "закрыто пользователем";
            case 11: return "остановлено пользователем";
            case 12: return "зависимость умерла";
            case 13: return "другая причина";
            case 14: return "заморожено системой";
            default: return "код " + r;
        }
    }

    static String when(long t) {
        long d = System.currentTimeMillis() - t;
        if (d < 0) d = 0;
        long min = d / 60000L;
        if (min < 1) return "только что";
        if (min < 60) return min + " мин назад";
        long h = min / 60;
        if (h < 48) return h + " ч назад";
        return (h / 24) + " дн назад";
    }

    // ---- the report --------------------------------------------------------

    String report(Backup backup, Store store) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT);
        sb.append("Отчёт SafeNet ").append(SafeNet.VERSION).append(" (").append(Nlane.NAME).append(")\n");
        sb.append("Приложение: ").append(ctx.getPackageName()).append('\n');
        sb.append("Телефон: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) sb.append("Классы памяти: обычный ").append(am.getMemoryClass()).append(" МБ, большой ")
                    .append(am.getLargeMemoryClass()).append(" МБ\n");
        } catch (Throwable t) {
            // optional line
        }
        sb.append("Потолок памяти процесса: ").append(mb(maxBytes())).append(" МБ, занято сейчас ")
                .append(mb(usedBytes())).append(" МБ (").append(percent()).append("%)\n\n");

        List<Exit> ex = exits(8);
        sb.append("Последние закрытия приложения по данным системы:\n");
        if (ex.isEmpty()) sb.append("нет данных (нужен Android 11+)\n");
        for (int i = 0; i < ex.size(); i++) {
            Exit e = ex.get(i);
            sb.append(f.format(new Date(e.time))).append(" — ").append(reasonName(e.reason));
            if (e.desc != null && e.desc.length() > 0) sb.append(" [").append(clip(e.desc, 120)).append(']');
            sb.append('\n');
        }

        String crashes = CrashLog.tail(file.getParentFile(), 40);
        sb.append("\nЗаписи о падениях (что поймал SafeNet):\n");
        sb.append(crashes.length() == 0 ? "нет\n" : crashes);
        sb.append("\nПлавность и зависания (nlane):\n").append(Pulse.report());
        if (store != null) {
            sb.append("Режим защиты: ").append(store.shield() == Store.SHIELD_MAX ? "максимум" : (store.shield() == Store.SHIELD_BALANCED ? "сбалансированный" : "лёгкий"))
                    .append(", защита потоков ").append(store.guardActive() ? "вкл" : "выкл").append('\n');
        }
        String others = Bridge.report();
        if (others.length() > 0) sb.append("\nДругие плагины mewrm:\n").append(others);

        sb.append("\nПамять перед прошлым закрытием (время, занято МБ из потолка):\n");
        appendTail(sb, before, f, 12);
        sb.append("\nПамять в этом запуске:\n");
        synchronized (this) {
            appendTail(sb, now, f, 12);
        }
        if (backup != null) {
            sb.append("\nКопий настроек: ").append(backup.list().size());
            sb.append(", защищено файлов настроек: ").append(backup.targets().size());
            sb.append(", файлов оформления: ").append(backup.blobFiles().size()).append('\n');
        }
        if (store != null) {
            sb.append("Облегчений памяти за всё время: ").append(store.reliefCount());
            if (store.reliefTime() > 0) sb.append(" (последнее ").append(when(store.reliefTime())).append(')');
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String clip(String s, int n) {
        String one = s.replace('\n', ' ');
        return one.length() > n ? one.substring(0, n) + "…" : one;
    }

    private static void appendTail(StringBuilder sb, List<String> lines, SimpleDateFormat f, int n) {
        if (lines.isEmpty()) {
            sb.append("нет данных\n");
            return;
        }
        int from = Math.max(0, lines.size() - n);
        for (int i = from; i < lines.size(); i++) {
            try {
                String[] p = lines.get(i).split("\\|");
                sb.append(f.format(new Date(Long.parseLong(p[0])))).append("  ").append(p[1]).append(" / ").append(p[2]).append('\n');
            } catch (Throwable t) {
                // skip a broken line
            }
        }
    }
}
