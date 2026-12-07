package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;

import java.util.Locale;

/**
 * The drive mode as a navigation ("Als Navigation"): instead of following you on the plain map, Maps navigates --
 * its tilted view, the green banner, the turns -- to the end of the way the drive mode foresees (3 to 10 km ahead).
 * The drive mode goes on foreseeing meanwhile; before you get there, or when you leave that way, the destination moves
 * on to the new way's end. Ended by hand (Maps' ✕): no new one until the drive mode is switched on again.
 */
final class DriveNav {
    private DriveNav() {}

    /** Navigations started by us: never closer together than this (each one is announced by Maps). */
    private static final long MIN_GAP_MS = 60_000;
    /** A new destination: this close to the old one, or the way ahead this far from it. */
    private static final double NEAR_END_M = 1500, OFF_WAY_M = 300;
    /** A way shorter than this is no destination (a dead end, a car park). */
    private static final double MIN_WAY_M = 2000;

    private static volatile boolean ours, endedByHand;
    private static volatile double toLat = Double.NaN, toLng;
    private static volatile long startedAt;

    /** Whether the navigation running now is the drive mode's own. */
    static boolean ours() {
        return ours && Gps.navigatingNow();
    }

    /** From the drive mode's worker, each way it foresees ([line]: lat, lng, ... from about where you are). */
    static void consider(double[] line, double lat, double lng) {
        if (Drive.STYLE != 1 || endedByHand || line == null || line.length < 4) return;
        if (Drive.lengthOf(line) < MIN_WAY_M) return;
        double endLat = line[line.length - 2], endLng = line[line.length - 1];
        long now = SystemClock.elapsedRealtime();
        boolean navigating = Gps.navigatingNow();
        if (navigating && !ours) return;   // your own navigation: left alone
        if (navigating) {
            boolean near = BlitzerDe.metres(lat, lng, toLat, toLng) < NEAR_END_M;
            boolean off = Drive.distanceToLine(toLat, toLng, line) > OFF_WAY_M;
            if (!(near || off) || now - startedAt < MIN_GAP_MS) return;
        } else if (startedAt > 0 && now - startedAt < MIN_GAP_MS) {
            return;
        }
        // Only with Maps on the screen: a new destination would pull Maps over the app you are in (music, messages).
        // The navigation running goes on meanwhile; back in Maps, the next way moves it on.
        if (Gps.resumedCount() == 0) return;
        go(endLat, endLng);
    }

    private static void go(double lat, double lng) {
        BlitzerDe.MAIN.post(() -> {
            Context c = BlitzerBanner.mapsNow();
            if (c == null) c = App.context();
            if (c == null || Drive.STYLE != 1 || !Drive.on() || endedByHand) return;
            if (Gps.resumedCount() == 0) return;   // gone behind another app meanwhile (see consider)
            try {
                Intent i = new Intent(Intent.ACTION_VIEW,
                        Uri.parse(String.format(Locale.ROOT, "google.navigation:q=%.6f,%.6f&mode=d", lat, lng)))
                        .setPackage(c.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                toLat = lat;
                toLng = lng;
                startedAt = SystemClock.elapsedRealtime();
                ours = true;
                c.startActivity(i);
                BlitzerDe.log(String.format(Locale.ROOT, "drive mode: navigating to the way's end %.5f,%.5f", lat, lng));
            } catch (Throwable t) {
                BlitzerDe.log("drive mode navigation: " + t);
            }
        });
    }

    /** From Gps: navigation began or ended. Ended by you (not our own new destination): no new one this drive. */
    static void navigation(boolean on) {
        if (on || !ours) return;
        if (SystemClock.elapsedRealtime() - startedAt < 20_000) return;   // our own restart, on its way
        ours = false;
        if (Drive.on() && Drive.STYLE == 1) {
            endedByHand = true;
            BlitzerDe.log("drive mode: navigation ended by hand, none again until the drive mode is switched on anew");
        }
    }

    /** From Drive: switched on (a new drive) or off. */
    static void driveChanged(boolean on) {
        endedByHand = false;
        if (!on) {
            ours = false;
            startedAt = 0;
            toLat = Double.NaN;
        }
    }

    /** For the settings' diagnosis. */
    static String state() {
        if (Drive.STYLE != 1) return BlitzerDe.t("aus", "off");
        if (endedByHand) return BlitzerDe.t("von Hand beendet", "ended by hand");
        if (ours()) return BlitzerDe.t("navigiert zum Ende des Wegs", "navigating to the way's end");
        return BlitzerDe.t("wartet auf einen Weg", "waiting for a way");
    }
}
