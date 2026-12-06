package cat.mewrm.safe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Notes the start of every crash of the app (the top of the stack, the thread, the memory) in a small file, then lets the
 * crash go on as before. This gives the report real error lines instead of guesses.
 *
 * With the experimental guard on, an error on a background thread is noted and that thread ends quietly instead of
 * taking the whole app down. Errors on the main thread are never swallowed.
 */
final class CrashLog {
    private static final int KEEP_LINES = 400;
    private static final int STACK_LINES = 14;

    private final File file;
    private final Store store;
    private final Thread.UncaughtExceptionHandler previous;
    private final Thread.UncaughtExceptionHandler mine;
    private final Thread mainThread;
    private static volatile boolean busy;

    private CrashLog(File dir, Store s, Thread main) {
        file = new File(dir, "crash.log");
        store = s;
        previous = Thread.getDefaultUncaughtExceptionHandler();
        mainThread = main;
        mine = new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                handle(t, e);
            }
        };
    }

    /** Puts the handler in place once. Safe to call again. */
    static CrashLog install(File dir, Store s, Thread mainThread) {
        try {
            Thread.UncaughtExceptionHandler cur = Thread.getDefaultUncaughtExceptionHandler();
            if (cur != null && cur.getClass().getName().startsWith("cat.mewrm.safe.CrashLog")) return null;
            CrashLog c = new CrashLog(dir, s, mainThread);
            Thread.setDefaultUncaughtExceptionHandler(c.mine);
            return c;
        } catch (Throwable t) {
            SafeNet.fail("crashlog install", t);
            return null;
        }
    }

    private void handle(Thread t, Throwable e) {
        boolean swallowed = false;
        try {
            if (!busy) {
                busy = true;
                try {
                    note(t, e);
                } finally {
                    busy = false;
                }
            }
            swallowed = store.guardActive() && t != mainThread;
        } catch (Throwable ignored) {
            // the crash must go on whatever happens here
        }
        if (swallowed) return;
        try {
            if (previous != null) previous.uncaughtException(t, e);
        } catch (Throwable ignored) {
            // nothing else to do
        }
    }

    private void note(Thread t, Throwable e) throws Exception {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        String[] lines = sw.toString().split("\n");
        StringBuilder sb = new StringBuilder();
        sb.append("== ").append(new SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(new Date()))
                .append(" поток ").append(t == null ? "?" : t.getName())
                .append(", память ").append(Health.percent()).append("%")
                .append(store.guardActive() && t != mainThread ? " (поток закрыт защитой)" : "").append('\n');
        for (int i = 0; i < lines.length && i < STACK_LINES; i++) sb.append(lines[i].trim()).append('\n');

        List<String> old = new ArrayList<String>();
        if (file.isFile()) {
            String text = new String(Backup.readBytes(file), "UTF-8");
            String[] l = text.split("\n");
            for (int i = 0; i < l.length; i++) old.add(l[i]);
        }
        StringBuilder all = new StringBuilder();
        int from = Math.max(0, old.size() - KEEP_LINES);
        for (int i = from; i < old.size(); i++) all.append(old.get(i)).append('\n');
        all.append(sb);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory()) dir.mkdirs();
        FileOutputStream os = new FileOutputStream(file);
        try {
            os.write(all.toString().getBytes("UTF-8"));
        } finally {
            os.close();
        }
        Bridge.crash();
        try {
            String who = null;
            for (int i = 0; i < lines.length && who == null; i++) who = Bridge.pluginOf(lines[i]);
            if (who != null) Bridge.blame(who, "crash");
        } catch (Throwable ignored) {
            // optional
        }
    }

    /** The last noted crashes, for the report. */
    static String tail(File dir, int maxLines) {
        try {
            File f = new File(dir, "crash.log");
            if (!f.isFile()) return "";
            String[] l = new String(Backup.readBytes(f), "UTF-8").split("\n");
            StringBuilder sb = new StringBuilder();
            for (int i = Math.max(0, l.length - maxLines); i < l.length; i++) sb.append(l[i]).append('\n');
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
