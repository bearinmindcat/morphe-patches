package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.view.Choreographer;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Höchstleistung, beyond the screen's rate (FrameRate.performance), with what an app may do in its own process:
 *
 *  - Maps' questions about the battery saver answered "no" (the patch sends them here): no 10 frames a second, no
 *    held-back drawing;
 *  - Maps' busiest threads (the map's renderer, its UI) found every 20 s by the time they used, and set to the
 *    priority Android gives the display's own threads, so the scheduler runs them first;
 *  - on Android 12 and later a performance hint session for those threads, told how long each frame took against the
 *    screen's frame time: where frames come late the phone raises its CPU clocks for them.
 *
 * All of it only while Maps is on the screen (or navigating) and given back when switched off.
 */
public final class Perf {
    private Perf() {}

    /** From the patch, in place of PowerManager.isPowerSaveMode in Maps' own code. */
    public static boolean powerSave(PowerManager pm) {
        Hooks.used(Hooks.POWERSAVE);
        if (BlitzerDe.PERF) return false;
        try {
            return pm != null && pm.isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean running;
    /** Each boosted thread and the priority it had. */
    private static final Map<Integer, Integer> BOOSTED = new HashMap<>();
    /** CPU time per thread at the last look (ticks). */
    private static Map<Integer, Long> lastTimes = new HashMap<>();
    private static Object session;
    private static Method report;
    private static long lastFrame, targetNs = 16_666_667L;
    private static int boostedCount;

    private static final Runnable LOOK = new Runnable() {
        @Override public void run() {
            if (!wanted()) {
                stop();
                return;
            }
            try {
                look();
            } catch (Throwable t) {
                BlitzerDe.log("performance: threads " + t);
            }
            BlitzerDe.MAIN.postDelayed(this, 20_000);
        }
    };

    private static final Choreographer.FrameCallback FRAME = new Choreographer.FrameCallback() {
        @Override public void doFrame(long now) {
            if (!running) return;
            if (lastFrame != 0 && session != null && report != null) {
                long took = now - lastFrame;
                if (took > 0 && took < 1_000_000_000L) {
                    try {
                        report.invoke(session, took);
                    } catch (Throwable ignored) {
                    }
                }
            }
            lastFrame = now;
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private static boolean wanted() {
        return BlitzerDe.PERF && (Gps.resumedCount() > 0 || Gps.navigatingNow());
    }

    /** From FrameRate.performance (Maps' screen shown, or the setting changed). Main thread. */
    static void check(Activity a) {
        if (a != null) {
            try {
                float hz = a.getWindowManager().getDefaultDisplay().getRefreshRate();
                float best = FrameRate.fastestHz(a);
                targetNs = (long) (1_000_000_000L / Math.max(30f, Math.max(hz, best)));
            } catch (Throwable ignored) {
            }
        }
        if (wanted() && !running) {
            running = true;
            lastFrame = 0;
            BlitzerDe.MAIN.post(LOOK);
            Choreographer.getInstance().postFrameCallback(FRAME);
            BlitzerDe.log("performance: on");
        } else if (!wanted() && running) {
            stop();
        }
    }

    private static void stop() {
        if (!running) return;
        running = false;
        BlitzerDe.MAIN.removeCallbacks(LOOK);
        Choreographer.getInstance().removeFrameCallback(FRAME);
        for (Map.Entry<Integer, Integer> e : BOOSTED.entrySet()) {
            try {
                Process.setThreadPriority(e.getKey(), e.getValue());
            } catch (Throwable ignored) {
            }
        }
        BOOSTED.clear();
        closeSession();
        BlitzerDe.log("performance: off, threads given back");
    }

    /** The busiest threads since the last look: up front, and in the hint session. */
    private static void look() {
        Map<Integer, Long> now = new HashMap<>();
        File[] tasks = new File("/proc/self/task").listFiles();
        if (tasks == null) return;
        for (File t : tasks) {
            try {
                int tid = Integer.parseInt(t.getName());
                String stat = new String(Files.readAllBytes(new File(t, "stat").toPath()), StandardCharsets.US_ASCII);
                String[] f = stat.substring(stat.lastIndexOf(')') + 2).split(" ");
                now.put(tid, Long.parseLong(f[11]) + Long.parseLong(f[12]));   // utime + stime
            } catch (Throwable ignored) {
            }
        }
        List<int[]> used = new ArrayList<>();
        for (Map.Entry<Integer, Long> e : now.entrySet()) {
            Long was = lastTimes.get(e.getKey());
            long d = was == null ? 0 : e.getValue() - was;
            if (d > 0) used.add(new int[]{e.getKey(), (int) Math.min(Integer.MAX_VALUE, d)});
        }
        lastTimes = now;
        used.sort((x, y) -> Integer.compare(y[1], x[1]));
        int[] top = new int[Math.min(4, used.size())];
        for (int i = 0; i < top.length; i++) top[i] = used.get(i)[0];
        // Threads gone or no longer busy: their priority back.
        for (Integer tid : new ArrayList<>(BOOSTED.keySet())) {
            boolean keep = false;
            for (int x : top) keep |= x == tid;
            if (!keep) {
                try {
                    if (now.containsKey(tid)) Process.setThreadPriority(tid, BOOSTED.get(tid));
                } catch (Throwable ignored) {
                }
                BOOSTED.remove(tid);
            }
        }
        for (int tid : top) {
            if (BOOSTED.containsKey(tid)) continue;
            try {
                int was = Process.getThreadPriority(tid);
                if (was <= Process.THREAD_PRIORITY_URGENT_DISPLAY) continue;
                Process.setThreadPriority(tid, Process.THREAD_PRIORITY_URGENT_DISPLAY);
                BOOSTED.put(tid, was);
            } catch (Throwable ignored) {
            }
        }
        if (top.length > 0 && top.length != boostedCount) BlitzerDe.log("performance: " + top.length + " busiest threads up front");
        boostedCount = top.length;
        hint(top);
    }

    /** Android 12+: a hint session for [tids] against the screen's frame time (by reflection: newer than the SDK here). */
    private static void hint(int[] tids) {
        if (android.os.Build.VERSION.SDK_INT < 31 || tids.length == 0) return;
        try {
            closeSession();
            Context c = App.context();
            Object phm = c == null ? null : c.getSystemService("performance_hint");
            if (phm == null) return;
            Method create = phm.getClass().getMethod("createHintSession", int[].class, long.class);
            session = create.invoke(phm, tids, targetNs);
            report = session == null ? null : session.getClass().getMethod("reportActualWorkDuration", long.class);
        } catch (Throwable t) {
            session = null;
            report = null;
        }
    }

    private static void closeSession() {
        Object s = session;
        session = null;
        report = null;
        if (s == null) return;
        try {
            s.getClass().getMethod("close").invoke(s);
        } catch (Throwable ignored) {
        }
    }

    /** For the diagnosis: what Höchstleistung does now. */
    static String state() {
        if (!BlitzerDe.PERF) return BlitzerDe.t("aus", "off");
        return (running ? BlitzerDe.f("%s Threads vorn", "%s threads up front", BOOSTED.size()) : BlitzerDe.t("wartet auf Maps", "waiting for Maps"))
                + (session != null ? BlitzerDe.t(" · CPU-Hinweis aktiv", " · CPU hint on") : "")
                + (Hooks.has("powersave") ? BlitzerDe.t(" · Energiesparmodus übergangen", " · battery saver overridden") : "");
    }
}
