package io.github.tro123n.blitzer;

/**
 * Maps' own "the map follows your position" switch, worked from inside (no button pressed): Maps' my-location
 * tracking controller -- its mode OFF, TRACKING or COMPASS -- handed over by the patch's follow hook as Maps makes it.
 * The drive mode puts it on TRACKING when the map no longer follows you, as the location button itself does.
 */
public final class Follow {
    private Follow() {}

    private static volatile java.lang.ref.WeakReference<Object> controller = new java.lang.ref.WeakReference<>(null);
    /** Maps' location button's own handler (Lamtt-like), when the patch found it: how the button starts following. */
    private static volatile java.lang.ref.WeakReference<Object> button = new java.lang.ref.WeakReference<>(null);
    private static boolean buttonWayLogged;

    /** From the patch: a tracking controller made (right after its super constructor). */
    public static void onController(Object c) {
        controller = new java.lang.ref.WeakReference<>(c);
        Hooks.used(Hooks.FOLLOW);   // the diagnosis shows it as in use
    }

    /** From the patch: the location button's handler made (one per Maps screen; the newest is the one on it). */
    public static void onButton(Object b) {
        button = new java.lang.ref.WeakReference<>(b);
    }

    /** Rewritten by the patch: the controller's mode now, by name (OFF, TRACKING, COMPASS). */
    static String mode(Object controller) {
        return null;
    }

    /** Rewritten by the patch: the controller set to TRACKING, animated, as the location button does. */
    static void track(Object controller) {
    }

    /**
     * Rewritten by the patch where it found the button's handler: its start, as when the button is pressed with the
     * map not following -- the camera onto your position, then following. True when it ran; false where not found.
     */
    static boolean start(Object button) {
        return false;
    }

    /** Rewritten by the patch with start: the controller the button's handler works (the one of the map shown). */
    static Object controllerOf(Object button) {
        return null;
    }

    /**
     * The controller of the map on the screen: the button handler's own, else the one made last. Maps makes more
     * than one; the last made need not be the one of the map you look at.
     */
    private static Object current() {
        Object b = button.get();
        if (b != null) {
            try {
                Object c = controllerOf(b);
                if (c != null) return c;
            } catch (Throwable ignored) {
            }
        }
        return controller.get();
    }

    /** The controller is there (hook found and Maps made it). */
    static boolean ready() {
        return current() != null;
    }

    /** Whether the button's own way is there (the diagnosis). */
    static boolean buttonWay() {
        return button.get() != null;
    }

    /** The mode now, or null when not known. Main thread. */
    static String modeNow() {
        Object c = current();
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
        Object c = current();
        if (c == null) return false;
        try {
            String m = mode(c);
            if ("TRACKING".equals(m) || "COMPASS".equals(m)) return true;
            Object b = button.get();
            if (b != null && start(b)) {
                if (!buttonWayLogged) {
                    buttonWayLogged = true;
                    BlitzerDe.log("follow: started the way the location button does");
                }
                return true;
            }
            track(c);
            return true;
        } catch (Throwable t) {
            BlitzerDe.log("follow: " + t);
            return false;
        }
    }
}
