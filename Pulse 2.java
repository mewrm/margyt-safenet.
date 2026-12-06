package cat.mewrm.safe;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.FrameMetrics;
import android.view.Window;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Watches how smooth the app is, so lags have numbers and a cause instead of a feeling.
 *
 * Frames: the system reports the time of every frame that is really drawn (Android 7+), so nothing runs while the screen is
 * still. A frame longer than about two screen refreshes counts as janky, one over 700 ms as a freeze.
 *
 * Hangs: a tiny watcher thread asks the main thread once a second to answer. If the answer is late by more than 3.5 s the
 * top of the main thread's stack is noted, so the report can say WHERE the app was stuck.
 *
 * Nothing here changes the app. It only measures and writes notes.
 */
final class Pulse {
    private static final long JANK_MS = 24L;
    private static final long FREEZE_MS = 700L;
    private static final int WINDOW_FRAMES = 240;
    private static final long HANG_MS = 3500L;
    private static final int KEEP_HANGS = 6;
    private static final int STACK_LINES = 10;

    private static final Object LOCK = new Object();

    // frames
    private static int winFrames, winJank, winFreeze;
    private static long winSumMs;
    private static volatile int score = -1;      // percent of smooth frames in the last full window
    private static volatile int avgMs = -1;
    private static volatile int bad = 0;         // how many windows in a row were below 85 %
    private static int totalFreezes;
    private static HandlerThread frameThread;
    private static Handler frameHandler;
    private static Window watched;
    private static Object listener;

    // hangs
    private static volatile boolean active;
    private static volatile long ack;
    private static Thread watcher;
    private static int hangCount;
    private static final List<String> hangs = new ArrayList<String>();
    private static volatile boolean beating;

    private Pulse() {
    }

    // ---- frames --------------------------------------------------------------

    /** Starts measuring the frames of this activity's window. Main thread. */
    static void watch(Activity a, boolean on) {
        try {
            unwatch();
            if (!on || a == null || Build.VERSION.SDK_INT < 24) return;
            if (frameThread == null) {
                frameThread = new HandlerThread("safenet-frames");
                frameThread.setDaemon(true);
                frameThread.start();
                frameHandler = new Handler(frameThread.getLooper());
            }
            final Window w = a.getWindow();
            Window.OnFrameMetricsAvailableListener l = new Window.OnFrameMetricsAvailableListener() {
                @Override
                public void onFrameMetricsAvailable(Window window, FrameMetrics fm, int dropped) {
                    try {
                        long total = fm.getMetric(FrameMetrics.TOTAL_DURATION) / 1000000L;
                        frame(total);
                    } catch (Throwable ignored) {
                        // a metric this device does not know: skip the frame
                    }
                }
            };
            w.addOnFrameMetricsAvailableListener(l, frameHandler);
            watched = w;
            listener = l;
        } catch (Throwable t) {
            SafeNet.fail("pulse watch", t);
        }
    }

    static void unwatch() {
        try {
            Window w = watched;
            Object l = listener;
            watched = null;
            listener = null;
            if (w != null && l != null && Build.VERSION.SDK_INT >= 24) {
                w.removeOnFrameMetricsAvailableListener((Window.OnFrameMetricsAvailableListener) l);
            }
        } catch (Throwable ignored) {
            // the window is already gone
        }
    }

    private static void frame(long ms) {
        synchronized (LOCK) {
            winFrames++;
            winSumMs += ms;
            if (ms >= FREEZE_MS) {
                winFreeze++;
                totalFreezes++;
            }
            if (ms >= JANK_MS) winJank++;
            if (winFrames >= WINDOW_FRAMES) {
                int sc = 100 - Math.round(winJank * 100f / winFrames);
                score = Math.max(0, Math.min(100, sc));
                avgMs = Math.round(winSumMs / (float) winFrames);
                bad = score < 85 ? bad + 1 : 0;
                winFrames = 0;
                winJank = 0;
                winFreeze = 0;
                winSumMs = 0;
            }
        }
    }

    /** Percent of smooth frames in the last full window, or -1 when there is no data yet. */
    static int score() {
        return score;
    }

    static int avgFrameMs() {
        return avgMs;
    }

    /** True when the last two full windows were both below 85 % smooth. */
    static boolean laggy() {
        return bad >= 2;
    }

    static int freezes() {
        return totalFreezes;
    }

    /** "Плавно" / "Местами рывки" / "Сильные лаги" for the panel. */
    static String word() {
        int s = score;
        if (s < 0) return "мало данных";
        if (s >= 95) return "плавно";
        if (s >= 85) return "почти плавно";
        if (s >= 70) return "местами рывки";
        return "сильные лаги";
    }

    // ---- hangs ---------------------------------------------------------------

    /** Starts the hang watcher once; it only works while an activity is on screen. */
    static void start(final Handler main, final boolean on) {
        active = on;
        if (!on || watcher != null || main == null) return;
        try {
            ack = System.currentTimeMillis();
            final Runnable answer = new Runnable() {
                @Override
                public void run() {
                    ack = System.currentTimeMillis();
                    beating = false;
                }
            };
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    boolean noted = false;
                    while (true) {
                        try {
                            Thread.sleep(1000L);
                            if (!active) {
                                noted = false;
                                continue;
                            }
                            long now = System.currentTimeMillis();
                            if (!beating) {
                                beating = true;
                                main.post(answer);
                            } else if (now - ack > HANG_MS && !noted) {
                                noted = true;
                                noteHang(now - ack);
                            }
                            if (now - ack < 1500L) noted = false;
                        } catch (InterruptedException e) {
                            return;
                        } catch (Throwable ignored) {
                            // keep watching
                        }
                    }
                }
            }, "safenet-watch");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
            watcher = t;
        } catch (Throwable t) {
            SafeNet.fail("pulse start", t);
        }
    }

    static void pause() {
        active = false;
    }

    static void resume() {
        ack = System.currentTimeMillis();
        beating = false;
        active = true;
    }

    private static void noteHang(long lateMs) {
        try {
            Thread mt = Looper.getMainLooper().getThread();
            StackTraceElement[] st = mt.getStackTrace();
            StringBuilder sb = new StringBuilder();
            sb.append(new SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(new Date()))
                    .append(" главный поток завис на ").append(lateMs / 1000L).append(" с, память ").append(Health.percent()).append("%\n");
            int n = 0;
            for (int i = 0; i < st.length && n < STACK_LINES; i++) {
                String s = st[i].toString();
                if (s.startsWith("android.os.Looper") || s.startsWith("android.os.Handler")) continue;
                sb.append("  ").append(s).append('\n');
                n++;
            }
            try {
                String who = Bridge.culprit(st);
                if (who != null) {
                    sb.append("  (в стеке плагин ").append(Bridge.pretty(who)).append(")\n");
                    Bridge.blame(who, "hang");
                }
            } catch (Throwable ignored) {
                // optional
            }
            synchronized (LOCK) {
                hangCount++;
                hangs.add(sb.toString());
                while (hangs.size() > KEEP_HANGS) hangs.remove(0);
            }
        } catch (Throwable ignored) {
            // a note is optional
        }
    }

    static int hangCount() {
        return hangCount;
    }

    /** Text for the report: smoothness and the last hangs. */
    static String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("Плавность: ");
        int s = score;
        if (s < 0) sb.append("мало данных");
        else sb.append(s).append("% плавных кадров, средний кадр ").append(avgMs).append(" мс (").append(word()).append(")");
        sb.append(", кадров дольше 0,7 с: ").append(totalFreezes).append('\n');
        synchronized (LOCK) {
            sb.append("Зависаний главного потока за этот запуск: ").append(hangCount).append('\n');
            for (int i = 0; i < hangs.size(); i++) sb.append(hangs.get(i));
        }
        return sb.toString();
    }
}
