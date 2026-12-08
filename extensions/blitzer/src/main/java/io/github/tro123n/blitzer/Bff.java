package io.github.tro123n.blitzer;

import android.content.Context;
import android.location.Location;

import java.util.Locale;

import io.github.tro123n.blitzer.bff.BlitzerBffSource;

/**
 * The bridge to Blitzer.de's app server (BFF, gRPC): its point alerts carry the camera's own
 * direction (degrees + tolerance) -- what the web API lacks. Fed from Gps with every GPS fix,
 * throttled inside (never faster than the real app publishes). Everything received lands in the
 * log first; feeding the warnings comes after the live test. Off by default: the settings turn
 * it on, and off really stops it (no socket left behind).
 */
final class Bff {
    private Bff() {}

    /** On until the settings turn it off. */
    static volatile boolean ENABLED = false;

    private static volatile BlitzerBffSource src;

    /** From Gps.located() with every GPS fix. Main thread. */
    static void onFix(Location l) {
        if (!ENABLED || l == null) return;
        double heading = l.hasBearing() ? l.getBearing() : 0;
        BlitzerBffSource s = ensure();
        if (s != null) s.onNewLocation(l.getLatitude(), l.getLongitude(), heading);
    }

    /** Started lazily on the first fix, kept alive from then on. */
    private static BlitzerBffSource ensure() {
        BlitzerBffSource s = src;
        if (s != null) return s;
        synchronized (Bff.class) {
            if (src == null) {
                Context c = App.context();
                if (c == null) return null;
                src = new BlitzerBffSource(c, new BlitzerBffSource.Listener() {
                    @Override public void onPointAlert(double lat, double lng, double dirDeg, double tolDeg,
                                                       int radius, int level, int type, int minSpeed, int vmax) {
                        // The live test's proof: real alerts with a real direction, from the app server.
                        BlitzerDe.log(String.format(Locale.ROOT,
                                "bff: alert %.5f,%.5f dir=%.0f deg +/- %.0f deg r=%dm lvl=%d",
                                lat, lng, dirDeg, tolDeg, radius, level));
                    }
                    @Override public void onStateChanged(BlitzerBffSource.State st) {
                        BlitzerDe.log("bff: " + st);
                    }
                });
                src.start();
                BlitzerDe.log("bff: started");
            }
            return src;
        }
    }

    /** From the settings (stage 2's switch): on starts lazily, off shuts down for real. */
    static void setEnabled(boolean on) {
        ENABLED = on;
        if (on) {
            BlitzerDe.log("bff: enabled (starts with the first GPS fix)");
        } else {
            BlitzerBffSource s = src;
            src = null;
            if (s != null) s.shutdown();
            BlitzerDe.log("bff: disabled");
        }
    }
}