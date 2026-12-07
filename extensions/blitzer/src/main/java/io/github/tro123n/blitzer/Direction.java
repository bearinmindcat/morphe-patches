package io.github.tro123n.blitzer;

import android.location.Location;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * Cameras for the other direction left out ("Gegenrichtung weglassen"): from 20 km/h on, with a route or without,
 * the through roads around you are loaded from OpenStreetMap (Roads, as the drive mode does) and a camera or hazard
 * whose nearest road is a one-way carriageway running against your direction -- the other side of a motorway or a
 * dual carriageway -- is no warning, as long as a carriageway in your direction runs beside it.
 *
 * Blitzer.de gives no direction itself; a camera on an ordinary two-way road stays (it may measure either way).
 */
final class Direction {
    private Direction() {}

    /** The setting (on by default); OpenStreetMap's direction of fixed cameras used too (on by default). */
    static volatile boolean ENABLED = true, OSM_FACING = true;
    /** How far OpenStreetMap's camera may be from Blitzer.de's to be the same one (metres). */
    private static final double SAME_CAMERA = 35;
    /** From this speed on (m/s, 20 km/h): slower, the heading says too little. */
    static final float MIN_SPEED = 20f / 3.6f;
    /** How far a carriageway may lie from the camera to count as its road (metres). */
    private static final double NEAR = 40;

    private static volatile boolean fast;
    private static long askedAt;
    private static volatile int dropped;

    /** Main thread, each fix (BlitzerWarn): fast enough or not; the roads around (and ahead of) you wanted. */
    static void fix(Location l, float speed, float heading) {
        // Only while warnings can come (not off): else no roads are worth loading. Muted for a while it stays: the card
        // still shows what lies ahead (silently), and the other carriageway's cameras are no more yours then.
        fast = ENABLED && BlitzerDe.ON && BlitzerDe.ALERT && speed >= MIN_SPEED;
        if (!fast || Drive.active()) return;   // the drive mode loads its own roads
        long now = SystemClock.elapsedRealtime();
        if (now - askedAt < 5000) return;
        askedAt = now;
        double lat = l.getLatitude(), lng = l.getLongitude();
        List<Long> keys = new ArrayList<>();
        keys.add(Roads.key(Roads.MAJOR, lat, lng));
        if (!Float.isNaN(heading)) {
            for (int m : new int[]{1500, 3500, 5500}) {
                double[] p = Drive.move(lat, lng, heading, m);
                long k = Roads.key(Roads.MAJOR, p[0], p[1]);
                if (!keys.contains(k)) keys.add(k);
            }
        }
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                long k = Roads.key(Roads.MAJOR, lat + dy * Roads.SIZE[0], lng + dx * Roads.SIZE[0]);
                if (!keys.contains(k)) keys.add(k);
            }
        }
        Roads.need(keys, lat, lng);
    }

    /** Whether it works now: switched on and fast enough. */
    static boolean active() {
        return fast;
    }

    /**
     * Whether [cam] lies on the carriageway of the other direction, for you travelling [travel] degrees there (the
     * route's direction at the camera, or your heading). False when unsure: no roads loaded, a two-way road, nothing
     * in your direction beside it.
     */
    static boolean otherSide(BlitzerDe.Cam cam, double travel) {
        if (!fast || Double.isNaN(travel) || "closure".equals(cam.code)) return false;
        Roads.Graph g = Roads.graph();
        if (g == null) return false;
        return otherSide(g, cam.lat, cam.lng, travel) || facesAway(g, cam, travel);
    }

    /**
     * A fixed camera that OpenStreetMap says faces the way you drive: it photographs the traffic coming towards it --
     * the other direction (fixed cameras in Germany take the driver from the front). Only for a camera mapped there
     * with one direction ("direction=90", "NE"); an unmapped one or one for both ways stays.
     */
    static boolean facesAway(Roads.Graph g, BlitzerDe.Cam cam, double travel) {
        if (!OSM_FACING || cam.group != BlitzerDe.G_FIXED || Double.isNaN(travel)) return false;
        double dir = g.cameraFacing(cam.lat, cam.lng, SAME_CAMERA);
        return !Double.isNaN(dir) && Roads.turn(dir, travel) <= 45;
    }

    /**
     * For Maps' route colour (BlitzerRoute, worked out once per line, not per fix): the test whatever your speed, where
     * the roads are loaded -- the route is the direction there.
     */
    static boolean otherSideKnown(BlitzerDe.Cam cam, double travel) {
        if (!ENABLED || !BlitzerDe.ON || Double.isNaN(travel) || "closure".equals(cam.code)) return false;
        Roads.Graph g = Roads.graph();
        return g != null && (otherSide(g, cam.lat, cam.lng, travel) || facesAway(g, cam, travel));
    }

    /** For a spot without a camera (Waze's alerts): see otherSide(Cam, double). */
    static boolean otherSide(double lat, double lng, double travel) {
        if (!fast || Double.isNaN(travel)) return false;
        Roads.Graph g = Roads.graph();
        return g != null && otherSide(g, lat, lng, travel);
    }

    /** The test itself, on graph [g]: see otherSide(Cam, double). */
    static boolean otherSide(Roads.Graph g, double lat, double lng, double travel) {
        if (!g.covers(lat, lng, Roads.MAJOR)) return false;
        double against = Double.MAX_VALUE, with = Double.MAX_VALUE;
        for (int s : g.near(lat, lng, NEAR)) {
            if (g.link(g.segWay[s])) continue;   // slip roads are neither side
            double d = g.project(s, lat, lng)[0];
            if (d > NEAR) continue;
            double bearing = g.bearing(g.segA[s], g.segB[s]);
            boolean forward = ok(g, s, true), backward = ok(g, s, false);
            // Which way may be driven here, against yours: forward (A to B) and/or backward.
            boolean mine = forward && Roads.turn(bearing, travel) <= 60 || backward && Roads.turn((bearing + 180) % 360, travel) <= 60;
            boolean theirs = forward != backward && (forward ? Roads.turn(bearing, travel) >= 120 : Roads.turn((bearing + 180) % 360, travel) >= 120);
            if (mine) with = Math.min(with, d);
            else if (theirs) against = Math.min(against, d);
        }
        // The other carriageway nearer (by 4 m) than yours, and yours there too.
        return with < NEAR && against + 4 <= with;
    }

    private static boolean ok(Roads.Graph g, int s, boolean forward) {
        int half = g.halfEdge(forward ? g.segA[s] : g.segB[s], s);
        return half < 0 || g.ok[half];
    }

    /** Counted for the settings page and the recording. */
    static void counted() {
        dropped++;
    }

    static int dropped() {
        return dropped;
    }
}
