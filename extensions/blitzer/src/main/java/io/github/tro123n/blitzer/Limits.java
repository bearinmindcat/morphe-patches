package io.github.tro123n.blitzer;

import android.content.Context;

/**
 * Maps' own speed limit sign, switched on: Google's server decides per phone whether Maps shows the limit while
 * driving without navigation and in which countries -- off for many, so only the speedometer shows. The patch sends
 * both of Maps' switches here as its speed limit source is made (when Maps starts); on unless switched off in the
 * settings ("Tempolimit von Google immer zeigen"), then Google's own answer.
 */
public final class Limits {
    private Limits() {}

    static final String KEY = "blitzer_google_limits";

    /** From the patch: one of the server's switches for Maps' speed limit; true unless the setting is off. */
    public static boolean server(boolean google) {
        Hooks.used(Hooks.LIMITS);
        try {
            Context c = App.context();
            if (c != null && !BlitzerDe.prefs(c).getBoolean(KEY, true)) return google;
        } catch (Throwable ignored) {
        }
        return true;
    }
}
