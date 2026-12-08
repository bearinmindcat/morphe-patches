package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The settings a skipped setup starts with: what the patch's author drives with (his settings file of 6 Dec 2026) --
 * Blitzer.de and Waze on, cameras and police everywhere, hazards on the map only, no chime but vibration, the drive
 * mode by itself from 20 km/h as a navigation, the card light or dark as Maps and 60 % opaque at the right edge, no
 * speed limit of OpenStreetMap's, the last 300 m before a camera in the fourth colour -- the preview's reach by itself
 * (by the speed, as everyone's since 2.33). Only what was not chosen yet is set: a setup
 * skipped later again changes nothing chosen before. Its own state (crash guards, migrations, the last view, what
 * Waze's other patch had) is not part of it.
 */
final class Preset {
    private Preset() {}

    /** Key, type ("b", "i", "f"), value. */
    private static final String[][] SKIPPED = {
            {BlitzerDe.KEY_ON, "b", "true"},
            {BlitzerDe.KEY_SHOW, "i", "63"},
            {BlitzerDe.KEY_CARD_KINDS, "i", "63"},
            {BlitzerDe.KEY_WARN_KINDS, "i", "63"},
            {BlitzerDe.KEY_HAZARDS, "i", "1023"},
            {BlitzerDe.KEY_CARD_HAZARDS, "i", "0"},
            {BlitzerDe.KEY_WARN_HAZARDS, "i", "0"},
            {BlitzerDe.KEY_CHIME, "b", "false"},
            {BlitzerDe.KEY_VIBRATE, "b", "true"},
            {BlitzerDe.KEY_FLASH, "b", "false"},
            {BlitzerDe.KEY_GLOW, "b", "false"},
            {BlitzerDe.KEY_BADGE, "b", "true"},
            {BlitzerDe.KEY_LEAD, "i", "0"},
            {BlitzerDe.KEY_STRETCH, "i", "3"},
            {BlitzerDe.KEY_STRETCH_COLOR, "i", "3"},
            {BlitzerDe.KEY_AVOID_CLOSURES, "b", "false"},
            {BlitzerDe.KEY_CLOSURE_LINES, "b", "true"},
            {BlitzerDe.KEY_PERF, "b", "true"},
            {BlitzerDe.KEY_CARD_LOOK, "i", "0"},
            {BlitzerDe.KEY_CARD_ALPHA, "i", "3"},
            {BlitzerDe.KEY_CHIP_X, "f", "1"},
            {BlitzerDe.KEY_CHIP_Y, "f", "0.23520924"},
            {BlitzerDe.KEY_CHIP_NAV_X, "f", "1"},
            {BlitzerDe.KEY_CHIP_NAV_Y, "f", "0.16414142"},
            {BlitzerDe.KEY_DRIVE_HOW, "i", "2"},
            {BlitzerDe.KEY_DRIVE_STYLE, "i", "1"},
            {SpeedLimit.KEY_SHOW, "b", "false"},
            {SpeedLimit.KEY_TONE, "i", "3"},
            {SpeedLimit.KEY_X, "f", "0.03616352"},
            {SpeedLimit.KEY_Y, "f", "0.75144303"},
            {WazeAlerts.KEY_ON, "b", "true"},
            {WazeAlerts.KEY_MAP, "b", "true"},
            {WazeHost.KEY_ONLY, "b", "true"},
    };

    /** The setup skipped: the settings above wherever nothing was chosen yet; Waze as they say. Returns how many were set. */
    static int skipped(Context c) {
        SharedPreferences p = BlitzerDe.prefs(c);
        SharedPreferences.Editor e = p.edit();
        int n = 0;
        for (String[] s : SKIPPED) {
            if (p.contains(s[0])) continue;
            switch (s[1]) {
                case "b": e.putBoolean(s[0], Boolean.parseBoolean(s[2])); break;
                case "i": e.putInt(s[0], Integer.parseInt(s[2])); break;
                default: e.putFloat(s[0], Float.parseFloat(s[2])); break;
            }
            n++;
        }
        e.apply();
        BlitzerDe.log("setup skipped: " + n + " settings from the preset");
        try {
            WazeHost.apply(c);   // Waze's alerts by Blitzer.de alone: the other patch's Waze switches off (kept to come back)
        } catch (Throwable t) {
            BlitzerDe.log("preset waze: " + t);
        }
        BlitzerDe.settingsChanged(c);
        // The speed limit sign at the preset's place now (it is put on Maps once and stays where it was).
        BlitzerDe.MAIN.post(SpeedLimit::forget);
        return n;
    }

    /** Kept while the setup is open: still there at a start, it was left open and Maps ended (no ✕, no skip). */
    static final String KEY_PENDING = "blitzer_setup_pending";

    static void opened(Context c) {
        BlitzerDe.prefs(c).edit().putBoolean(KEY_PENDING, true).apply();
    }

    static void closed(Context c) {
        BlitzerDe.prefs(c).edit().remove(KEY_PENDING).apply();
    }

    /** At Maps' start: a setup left open last time (gone home, Maps ended) counts as skipped -- the preset then. */
    static void leftOpen(Context c) {
        try {
            if (!BlitzerDe.prefs(c).getBoolean(KEY_PENDING, false)) return;
            closed(c);
            BlitzerDe.log("setup: left open last time, taken as skipped");
            skipped(c);
        } catch (Throwable t) {
            BlitzerDe.log("preset: " + t);
        }
    }

    /** For the tests: the preset's keys. */
    static String[] keys() {
        String[] k = new String[SKIPPED.length];
        for (int i = 0; i < k.length; i++) k[i] = SKIPPED[i][0];
        return k;
    }
}
