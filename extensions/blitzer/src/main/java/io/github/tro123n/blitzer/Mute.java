package io.github.tro123n.blitzer;

import android.content.Context;

/**
 * Navigation's Mute state (Settings > Navigation > Mute state, or the speaker button while navigating): the chime
 * and voice of Blitzer.de keep quiet while it says Muted, as Maps' own sounds do. "Alerts only" still lets them
 * through: they are alerts.
 */
public final class Mute {
    private Mute() {}

    /** Maps' mute controller, handed over by the patch's mute hook as Maps makes it. */
    private static volatile Object controller;

    public static void onController(Object c) {
        Hooks.used(Hooks.MUTE);
        controller = c;
    }

    /** Rewritten by the patch: the controller's mute level now, by name -- UNMUTED, MINIMAL or MUTED. */
    static String level(Object controller) {
        return null;
    }

    static boolean muted() {
        Object c = controller;
        if (c != null) {
            try {
                String level = level(c);
                if (level != null) return "MUTED".equals(level);
            } catch (Throwable t) {
                android.util.Log.w(App.TAG, "navigation mute", t);
            }
        }
        // No controller made yet, or no hook: Maps' stored setting (Muted is kept as binary_mute_level).
        try {
            Context ctx = App.context();
            return ctx != null && ctx.getSharedPreferences("settings_preference", Context.MODE_PRIVATE)
                    .getBoolean("binary_mute_level", false);
        } catch (Throwable t) {
            return false;
        }
    }
}
