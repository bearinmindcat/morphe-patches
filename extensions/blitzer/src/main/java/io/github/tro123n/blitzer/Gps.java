package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the phone is, whether Maps is on the screen, and whether it is navigating -- what Blitzer.de and the
 * Waze alerts work from. Location comes straight from Android (GPS, plus the network and other apps' fixes until
 * GPS has one), only while Blitzer.de is on and Maps is open, navigating, or warning in the background.
 * Navigation's start and end come from the navigation hook (Nav); without it Maps still works, the warnings
 * just do not know a guided trip from a free drive.
 */
final class Gps {
    private Gps() {}

    /** Squares (0.25 degrees) around you that Blitzer.de keeps loaded: 1 = the square you are in and the eight around it. */
    static volatile int RING = 1;
    /** A GPS fix younger than this keeps the rough sources from moving where we are. */
    private static final long GPS_FRESH_NS = 60_000_000_000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Location last;
    private static volatile boolean navigating;
    private static boolean listening, tracking;
    /** GPS every 10 s instead of every second: the screen-off guard after 10 minutes standing still. */
    private static volatile boolean slow;
    private static boolean listeningSlow;
    /** Whether GPS itself is asked (not only the rough sources: "approximate location" only, at first). */
    private static boolean listeningGps;
    private static volatile int resumed;

    /** At start, at every screen of Maps and after a change in the settings: re-reads them and listens as needed. */
    static void refresh(Context c) {
        if (c == null) return;
        BlitzerDe.refresh(c);
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        if (!tracking && app instanceof Application) {
            tracking = true;
            ((Application) app).registerActivityLifecycleCallbacks(new Lifecycle());
        }
        MAIN.post(Gps::listen);
    }

    /** The last fix (GPS or rough), or null. */
    static Location lastLocation() {
        return last;
    }

    /** Screens of Maps on the screen now (the background service starts when the last one goes). */
    static int resumedCount() {
        return resumed;
    }

    /** Listens again (for BlitzerService: on, the location keeps coming while Maps is away). */
    static void relisten() {
        MAIN.post(Gps::listen);
    }

    /** Maps is on the screen or navigating. */
    static boolean foreground() {
        return resumed > 0 || navigating;
    }

    /** Whether guidance is running. */
    static boolean navigatingNow() {
        return navigating;
    }

    /** From the navigation hook (Nav): about once a second while guidance runs, false when it ends. */
    static void navigating(boolean on) {
        if (navigating == on) return;
        MAIN.post(() -> {
            if (navigating == on) return;
            navigating = on;
            BlitzerDe.log(on ? "navigation started" : "navigation ended");
            Trace.event(on ? "NAVIGATION GESTARTET" : "NAVIGATION BEENDET");
            listen();
            BlitzerDe.foreground();
            Steer.navigation(on);
            DriveNav.navigation(on);
            if (!on) BlitzerDe.routeEnded();
            BlitzerWarn.driveChanged();
            BlitzerBanner.driveChanged();
            BlitzerLines.updateDrive();
            if (!on) Pocket.navigationEnded();
            BlitzerBanner.dataChanged();   // the card: navigation's line and place
            NavPins.kick();
            try {
                WazeAlerts.navigating(on);
            } catch (Throwable t) {
                BlitzerDe.log("waze: " + t);
            }
        });
    }

    // ---- location ----------------------------------------------------------------------

    private static final LocationListener GPS = new LocationListener() {
        @Override public void onLocationChanged(Location l) { located(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    /** The phone's network location, and fixes other apps (Maps itself, too) asked for: where, roughly. */
    private static final LocationListener ROUGH = new LocationListener() {
        @Override public void onLocationChanged(Location l) { roughly(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    private static boolean active() {
        return BlitzerDe.ON;
    }

    /** The screen-off guard: GPS slower ([on], standing a long while) or at its full pace again. */
    static void slow(boolean on) {
        if (slow == on) return;
        slow = on;
        BlitzerDe.log(on ? "location: slower (standing still)" : "location: every second again");
        MAIN.post(Gps::listen);
    }

    static boolean slowNow() {
        return slow;
    }

    /** GPS (and the rough sources) on while switched on and Maps is open or navigating; off otherwise. Main thread. */
    static void listen() {
        Context c = App.context();
        if (c == null) return;
        boolean want = active() && (resumed > 0 || navigating || BlitzerService.running);
        // Slower only while nothing else needs it fast: Maps not in front, not navigating.
        boolean slowNow = slow && resumed == 0 && !navigating;
        // Listening already: GPS at the other pace -- or GPS at all, once precise location was allowed afterwards
        // (it was "approximate" only; until now that waited for Maps to be closed completely).
        boolean fine = c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (want && listening && (slowNow != listeningSlow || (!listeningGps && fine))) {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            try {
                if (lm != null && lm.getAllProviders().contains(LocationManager.GPS_PROVIDER) && fine) {
                    lm.removeUpdates(GPS);
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, slowNow ? 10_000L : 1000L, 0f, GPS, Looper.getMainLooper());
                    if (!listeningGps) BlitzerDe.log("location: GPS too now (precise location allowed)");
                    listeningGps = true;
                }
                listeningSlow = slowNow;
            } catch (Throwable t) {
                BlitzerDe.log("location: " + t);
            }
        }
        if (want == listening) return;
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            if (want) {
                if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                        && c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    BlitzerDe.log("location: no permission yet");
                    return;
                }
                List<String> providers = lm.getAllProviders();
                listeningGps = false;
                if (providers.contains(LocationManager.GPS_PROVIDER) && fine) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, slowNow ? 10_000L : 1000L, 0f, GPS, Looper.getMainLooper());
                    listeningGps = true;
                }
                listeningSlow = slowNow;
                List<String> rough = new ArrayList<>();
                rough.add(LocationManager.PASSIVE_PROVIDER);
                rough.add(LocationManager.NETWORK_PROVIDER);
                for (String p : rough) {
                    if (!providers.contains(p)) continue;
                    try {
                        lm.requestLocationUpdates(p, 10_000L, 100f, ROUGH, Looper.getMainLooper());
                    } catch (Throwable t) {
                        BlitzerDe.log("location " + p + ": " + t);
                    }
                }
                // To begin with, the newest fix any source still has.
                Location known = null;
                for (String p : providers) {
                    Location k;
                    try {
                        k = lm.getLastKnownLocation(p);
                    } catch (Throwable t) {
                        continue;
                    }
                    if (k != null && (known == null || k.getElapsedRealtimeNanos() > known.getElapsedRealtimeNanos())) known = k;
                }
                if (known != null) {
                    // A GPS fix of the last minute or so is where you are; an older one only roughly (downloads, the
                    // map) -- its speed and heading are from back then and would warn or start the drive mode.
                    long age = android.os.SystemClock.elapsedRealtimeNanos() - known.getElapsedRealtimeNanos();
                    if (LocationManager.GPS_PROVIDER.equals(known.getProvider()) && age < 90_000_000_000L) located(known);
                    else moved(known);
                }
                BlitzerDe.log("location: listening");
            } else {
                lm.removeUpdates(GPS);
                lm.removeUpdates(ROUGH);
                listeningGps = false;
                BlitzerDe.log("location: off");
            }
            listening = want;
        } catch (Throwable t) {
            BlitzerDe.log("location: " + t);
        }
    }

    /** Hands a fix on as if it came from GPS (the tests, and the background service's own updates). */
    static void located(Location l) {
        if (l == null) return;
        // Moving again after a long stand: GPS at its full pace at once.
        if (slow && l.hasSpeed() && l.getSpeed() >= 3f) slow(false);
        moved(l);
        try {
            Drive.fix(l);   // the drive mode's way ahead, on its own thread (the warnings use the last one)
            Drive.followCheck();   // the map back on you, when it no longer shows you
        } catch (Throwable t) {
            BlitzerDe.log("drive mode: " + t);
        }
   try {
            SpeedLimit.fix(l);   // OpenStreetMap's limit of the road under you
        } catch (Throwable t) {
            BlitzerDe.log("speed limit: " + t);
        }
        try {
            BlitzerDe.gps(l);
        } catch (Throwable t) {
            BlitzerDe.log("warn: " + t);
        }
        try {
            Bff.onFix(l);   // the app server (BFF): feeds it our fix, receives directed alerts
        } catch (Throwable t) {
            BlitzerDe.log("bff: " + t);
        }
    }

    /** A fix from a rough source: used for where to download and draw while GPS has none. No warnings. */
    private static void roughly(Location l) {
        if (l == null || LocationManager.GPS_PROVIDER.equals(l.getProvider())) return;   // GPS's own come to GPS
        Location g = last;
        if (g != null && LocationManager.GPS_PROVIDER.equals(g.getProvider())
                && android.os.SystemClock.elapsedRealtimeNanos() - g.getElapsedRealtimeNanos() < GPS_FRESH_NS) return;
        moved(l);
    }

    /** [l] is where we are now: Blitzer.de downloads around it. */
    private static void moved(Location l) {
        last = l;
        BlitzerDe.located(l.getLatitude(), l.getLongitude());
    }

    /** Maps' screens coming and going: GPS only while one is on the screen; the card goes on each. */
    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity a) {
            resumed++;
            listen();
            BlitzerDe.activity(a, true);
            BlitzerDe.foreground();
        }

        @Override public void onActivityPaused(Activity a) {
            resumed = Math.max(0, resumed - 1);
            listen();
            BlitzerDe.activity(a, false);
            BlitzerDe.foreground();
        }

        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) {}
    }
}
