package io.github.tro123n.blitzer;

/**
 * Maps' own "the map follows your position" switch, worked from inside (no button pressed): Maps' my-location
 * tracking controller -- its mode OFF, TRACKING or COMPASS -- handed over by the patch's follow hook as Maps makes it.
 * The drive mode puts it on TRACKING when the map no longer follows you, as the location button itself does.
 */
public final class Follow {
    private Follow() {}

    private static volatile java.lang.ref.WeakReference<Object> controller = new java.lang.ref.WeakReference<>(null);

    /** From the patch: a tracking controller made (right after its super constructor). */
    public static void onController(Object c) {
        controller = new java.lang.ref.WeakReference<>(c);
        Hooks.used(Hooks.FOLLOW);   // the diagnosis shows it as in use
    }

    /** Rewritten by the patch: the controller's mode now, by name (OFF, TRACKING, COMPASS). */
    static String mode(Object controller) {
        return null;
    }

    /** Rewritten by the patch: the controller set to TRACKING, animated, as the location button does. */
    static void track(Object controller) {
    }

    /** The controller is there (hook found and Maps made it). */
    static boolean ready() {
        return controller.get() != null;
    }

    /** The mode now, or null when not known. Main thread. */
    static String modeNow() {
        Object c = controller.get();
        if (c == null) return null;
        try {
            return mode(c);
        } catch (Throwable t) {
            BlitzerDe.log("follow: mode " + t);
            return null;
        }
    }

    /** Puts the map on following you; true when done. Main thread. Nothing when it follows already (or by the compass). */
    static boolean followNow() {
        Object c = controller.get();
        if (c == null) return false;
        try {
            String m = mode(c);
            if ("TRACKING".equals(m) || "COMPASS".equals(m)) return true;
            track(c);
            return true;
        } catch (Throwable t) {
            BlitzerDe.log("follow: " + t);
            return false;
        }
    }
}
