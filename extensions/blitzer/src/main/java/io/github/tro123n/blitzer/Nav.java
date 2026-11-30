package io.github.tro123n.blitzer;

/**
 * Called from Maps' navigation camera controller (the patch's navigation hook): navCam about once a second while
 * guidance runs, navEnded as it is torn down.
 */
public final class Nav {
    private Nav() {}

    private static volatile long lastAt;

    public static void navCam(Object controller) {
        Hooks.used(Hooks.NAVIGATION);
        if (controller == null) return;
        lastAt = android.os.SystemClock.uptimeMillis();
        try {
            Gps.navigating(true);
        } catch (Throwable t) {
            android.util.Log.w(App.TAG, "navigation", t);
        }
    }

    public static void navEnded() {
        lastAt = 0L;
        try {
            Gps.navigating(false);
        } catch (Throwable t) {
            android.util.Log.w(App.TAG, "navigation", t);
        }
    }

    /** When the hook last said guidance runs (0: never, or it ended). */
    static long lastAt() {
        return lastAt;
    }
}
