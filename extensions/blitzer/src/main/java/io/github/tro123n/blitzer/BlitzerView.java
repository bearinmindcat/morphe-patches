package io.github.tro123n.blitzer;

/**
 * Where Maps' map is looking, for Blitzer.de (BlitzerDe follows the map).
 *
 * The Blitzer.de cameras patch looks for Maps' camera position class by its shape -- the class
 * whose constructor clamps the zoom to [2, 21] and keeps three or more floats (zoom, tilt, bearing)
 * and a target -- and has each such constructor hand the new position to [mapCamera0] (or 1, 2 when
 * more than one class looks like it). Maps makes a new position every frame the map moves, so the
 * last one is what is on the screen.
 *
 * Kept tiny on purpose: these run on Maps' render thread, every frame, so all they do is keep a
 * reference. BlitzerDe reads the fields later, on the main thread, about once a second.
 */
public final class BlitzerView {
    private BlitzerView() {}

    static final int SLOTS = 3;
    static final Object[] LAST = new Object[SLOTS];
    /** android.os.SystemClock.uptimeMillis() of each slot's last position; 0 = never. */
    static final long[] AT = new long[SLOTS];

    public static void mapCamera0(Object position) {
        Hooks.used(Hooks.CAMERA);
        LAST[0] = position;
        AT[0] = android.os.SystemClock.uptimeMillis();
    }

    public static void mapCamera1(Object position) {
        Hooks.used(Hooks.CAMERA);
        LAST[1] = position;
        AT[1] = android.os.SystemClock.uptimeMillis();
    }

    public static void mapCamera2(Object position) {
        Hooks.used(Hooks.CAMERA);
        LAST[2] = position;
        AT[2] = android.os.SystemClock.uptimeMillis();
    }

    /**
     * Rewritten by the patch: per hooked class, in slot order and separated by "|", the class, its
     * zoom field, its target field, its bearing field and its tilt field (the last two may be empty)
     * -- "Lbjow;,q,a,r,s". Null while no class was hooked.
     */
    static String fields() {
        return null;
    }
}
