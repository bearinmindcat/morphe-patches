package io.github.tro123n.blitzer;

/**
 * Which of the patch's hooks into Maps' own code found their place in this Maps version. Each is optional: what is
 * missing only turns its feature off (shown in the settings under Diagnose). Both stubs are rewritten by the patch.
 */
final class Hooks {
    private Hooks() {}

    /** The hooks, in the order of the bits [PINS] ... [LINES]. */
    private static final String[] NAMES = {"pins", "zoom", "camera", "directions", "navigation", "mute", "route", "lines", "follow", "trip", "powersave", "limits"};
    static final int PINS = 1, ZOOM = 2, CAMERA = 4, DIRECTIONS = 8, NAVIGATION = 16, MUTE = 32, ROUTE = 64, LINES = 128, FOLLOW = 256, TRIP = 512, POWERSAVE = 1024, LIMITS = 2048;
    /** The hooks Maps' code has gone through since Maps started, a bit each. */
    private static final java.util.concurrent.atomic.AtomicInteger USED = new java.util.concurrent.atomic.AtomicInteger();

    /** Called where Maps' code reaches the extension through a hook ([PINS] ...): that hook works in this Maps version. */
    static void used(int bit) {
        if ((USED.get() & bit) == 0) USED.getAndUpdate(v -> v | bit);
    }

    /** Whether Maps' code has gone through the hook named [name] since Maps started. */
    static boolean used(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return (USED.get() & (1 << i)) != 0;
        return false;
    }

    /** "pins+ zoom+ route- ..." -- each hook's name, + when it is in, - when not. */
    static String applied() {
        return "";
    }

    /** The Maps version and the date it was patched. */
    static String patched() {
        return "";
    }

    /** applied(), taken apart once (it never changes while Maps runs; asked for at every update of the card). */
    private static volatile String[] parts;

    /** Whether the hook named [name] is in. */
    static boolean has(String name) {
        String[] p = parts;
        if (p == null) parts = p = applied().split(" ");
        int n = name.length();
        for (String part : p) if (part.length() == n + 1 && part.charAt(n) == '+' && part.startsWith(name)) return true;
        return false;
    }

    /** Why the hook named [name] is not in, if the patch wrote it down. */
    static String problem(String name) {
        for (String line : problems().split("\n")) if (line.startsWith(name + ": ")) return line.substring(name.length() + 2);
        return "";
    }

    /** Rewritten by the patch: "name: why" for each hook that is not in, one a line. */
    static String problems() {
        return "";
    }
}
