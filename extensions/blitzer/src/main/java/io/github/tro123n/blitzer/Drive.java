package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.location.Location;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The drive mode (the 🚗 button): no route chosen, and still warned as on one. The road you drive on is found in
 * OpenStreetMap's roads (Roads), and from it the way you most likely go on (Horizon) -- 3 to 10 km, by your speed.
 * That way is a route for the warnings, the preview, the card and the downloads; it shows on the map as a line; Maps'
 * map follows you and the screen stays on. Off the way (you turned), it is worked out anew at the next fix.
 *
 * By the button, or by itself from 20 km/h (the setting); it goes off by itself after 20 minutes without moving, and
 * rests while Maps navigates (the route is the way then). Where no road is known yet, the warnings work as without it (straight ahead).
 */
final class Drive {
    private Drive() {}

    /** The settings: the mode offered (its button), the way as a line, the map following you, the screen kept on. */
    static volatile boolean ENABLED = true, LINE = true, FOLLOW = true, AWAKE = true;
    /** On by itself from 20 km/h; its button on the map, in the card. */
    static volatile boolean AUTO, BUTTON_MAP, BUTTON_CARD;
    /** How it shows: 0 on the map (following you), 1 as a navigation of Maps' to the way's end (DriveNav). */
    static volatile int STYLE;
    /** From this speed (m/s) the automatic mode switches on: 20 km/h, three fixes in a row. */
    static final float AUTO_SPEED = 20f / 3.6f;
    private static int fastFixes;
    /** Switched off by hand while automatic: not on again by itself until you stood 5 minutes (the next drive). */
    private static boolean heldOff;
    private static long heldOffAt;
    private static final long HELD_OFF_MS = 5 * 60_000L;
    private static volatile boolean on;
    private static volatile long onAt;
    private static final long STILL_OFF_MS = 20 * 60_000L;

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-drive");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicReference<Location> NEXT = new AtomicReference<>();

    // ---- the worker's own (its thread only) ----
    private static Roads.Graph graph;
    private static Horizon.Pos pos;
    private static Horizon.Way way, drawnWay;
    private static double lastLat = Double.NaN, lastLng, lastFixLat = Double.NaN, lastFixLng;
    private static long lastAt;
    private static int misses;
    private static double movedSinceDraw;
    private static long drawnAt;
    /** Where you were matched lately, oldest first ({lat, lng}): the line starts a little behind you. */
    private static final ArrayDeque<double[]> TRAIL = new ArrayDeque<>();

    // ---- what the rest reads ----
    private static volatile BlitzerDe.Route route;
    /** Where you were on [route] when it was made: metres from its start (it starts a little behind you). */
    private static volatile double routeHere;
    private static volatile double[] ahead;
    private static volatile long madeAt;
    private static volatile String roads = "";
    static final int S_OFF = 0, S_LOADING = 1, S_SEARCHING = 2, S_ON_WAY = 3, S_NO_ROAD = 4, S_OFFLINE = 5;
    private static volatile int state = S_OFF;

    // ---- on and off ---------------------------------------------------------------------------------

    /** On (the button), offered, and Blitzer.de on. */
    static boolean on() {
        return on && ENABLED && BlitzerDe.ON;
    }

    /** On and at work: not while Maps navigates or a route is being chosen (Maps' route is the way then). */
    static boolean active() {
        return on() && !Gps.navigatingNow() && !choosing;
    }

    /** Foreseeing the way: as active(), and also during the drive mode's own navigation (DriveNav). */
    static boolean working() {
        return on() && !choosing && (!Gps.navigatingNow() || DriveNav.ours());
    }

    /** A directions screen open (looked at every 5 s and at each change of the drive mode: a lookup through Maps' objects). */
    private static volatile boolean choosing;

    private static void lookChoosing() {
        boolean now = Hooks.has("directions") && Steer.directionsOpen();
        if (now == choosing) return;
        choosing = now;
        BlitzerDe.log(now ? "drive mode: resting while a route is chosen" : "drive mode: on again (no route chosen)");
        changed();
        BlitzerDe.MAIN.post(BlitzerWarn::driveChanged);
    }

    /** The button: on, or off again. Main thread. */
    static void toggle(Activity a) {
        if (on) {
            if (AUTO) {
                heldOff = true;
                heldOffAt = SystemClock.elapsedRealtime();
            }
            stop(AUTO ? BlitzerDe.t("Fahrmodus aus – bis zur nächsten Fahrt", "Drive mode off – until the next drive")
                    : BlitzerDe.t("Fahrmodus aus", "Drive mode off"), "button");
        } else {
            heldOff = false;
            start(a);
        }
    }

    /**
     * Each fix (BlitzerWarn, main thread), with your speed in m/s: the automatic mode on from 20 km/h (three fixes in a
     * row, a GPS jump is none); held off by hand, again only after 5 minutes standing.
     */
    static void speed(float mps) {
        // Held off by hand: free again once you stood 5 minutes since then (the next drive).
        if (heldOff && SystemClock.elapsedRealtime() - Math.max(BlitzerWarn.movedAt(), heldOffAt) > HELD_OFF_MS) heldOff = false;
        // Not by itself where it could warn about nothing: warnings off, or in a country chosen to be quiet. Muted for an
        // hour it does start: the card still shows what comes, silently.
        boolean quiet = !BlitzerDe.ALERT || BlitzerWarn.countryMuted();
        if (!AUTO || !ENABLED || !BlitzerDe.ON || on || heldOff || quiet || Gps.navigatingNow()) {
            fastFixes = 0;
            return;
        }
        fastFixes = mps >= AUTO_SPEED ? fastFixes + 1 : 0;
        if (fastFixes < 3) return;
        fastFixes = 0;
        // Looked at now (the 5-second look runs only while it is on): a route being chosen is the way then.
        try {
            if (Hooks.has("directions") && Steer.directionsOpen()) return;
        } catch (Throwable ignored) {
        }
        BlitzerDe.log("drive mode: on by itself (" + Math.round(mps * 3.6f) + " km/h)");
        start(BlitzerBanner.mapsNow(), BlitzerDe.t("🚗 Fahrmodus an (ab 20 km/h)", "🚗 Drive mode on (from 20 km/h)"));
    }

    private static long earlyAt;

    /**
     * Each fix while the automatic mode is not on yet but you move (about 9 km/h on): the roads around and ahead are
     * loaded beforehand, so the way and its blue line are there the moment it starts at 20 km/h -- not only after
     * OpenStreetMap answered, half a kilometre further on (or not at all, in a dead spot).
     */
    static void early(Location l, float mps) {
        if (!AUTO || !ENABLED || !BlitzerDe.ON || on || heldOff || l == null || mps < 2.5f || Gps.navigatingNow()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - earlyAt < 15_000) return;
        earlyAt = now;
        double heading = l.hasBearing() ? l.getBearing() : Double.NaN;
        try {
            Roads.need(wanted(l.getLatitude(), l.getLongitude(), heading, mps), l.getLatitude(), l.getLongitude());
        } catch (Throwable t) {
            BlitzerDe.log("drive mode: roads ahead " + t);
        }
    }

    static void start(Activity a) {
        start(a, BlitzerDe.t("🚗 Fahrmodus an – Blitzer auf deinem Weg, ohne Route", "🚗 Drive mode on – cameras on your way, no route needed"));
    }

    private static void start(Activity a, String say) {
        if (on || !ENABLED || !BlitzerDe.ON) return;
        heldOff = false;
        // Precise location: checked also when it starts by itself (no screen at hand) -- with the rough one only it
        // would wait for GPS that never comes.
        Context pc = a != null ? a : App.context();
        if (pc != null && pc.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (a != null) toast(a, BlitzerDe.t("Der Fahrmodus braucht deinen genauen Standort", "The drive mode needs your precise location"));
            else BlitzerDe.log("drive mode: not on by itself, no precise location");
            return;
        }
        on = true;
        onAt = SystemClock.elapsedRealtime();
        DriveNav.driveChanged(true);
        state = S_LOADING;
        try {
            choosing = Hooks.has("directions") && Steer.directionsOpen();
        } catch (Throwable t) {
            choosing = false;
        }
        BlitzerDe.log("drive mode on");
        Trace.event("FAHRMODUS AN");
        Context tc = a != null ? a : App.context();
        if (tc != null && say != null) toast(tc, say);
        Gps.slow(false);
        followSoon(true);
        BlitzerDe.MAIN.removeCallbacks(TICK);
        BlitzerDe.MAIN.postDelayed(TICK, 5000);
        Location l = Gps.lastLocation();
        if (l != null && android.location.LocationManager.GPS_PROVIDER.equals(l.getProvider())
                && SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() < 30_000_000_000L) fix(l);   // a fresh one only
        changed();
    }

    /** Off: the way, its line and its warnings go. [say]: a note to show (null: none); [why]: for the log. */
    static void stop(String say, String why) {
        if (!on) return;
        boolean navigation = DriveNav.ours();
        on = false;
        DriveNav.driveChanged(false);
        if (navigation && say != null) say += BlitzerDe.t(" · die Navigation beendest du mit ✕", " · end the navigation with ✕");
        BlitzerDe.log("drive mode off (" + why + ")");
        Trace.event("FAHRMODUS AUS (" + why + ")");
        BlitzerDe.MAIN.removeCallbacks(TICK);
        WORK.execute(Drive::forget);
        route = null;
        ahead = null;
        roads = "";
        state = S_OFF;
        Roads.stop();
        Context c = App.context();
        if (say != null && c != null) toast(c, say);
        changed();
    }

    /** The settings changed (the mode switched off there: it ends). */
    static void settingsChanged() {
        if (on && (!ENABLED || !BlitzerDe.ON)) stop(null, "settings");
        changed();
    }

    private static void changed() {
        BlitzerDe.MAIN.post(() -> {
            BlitzerBanner.driveChanged();
            BlitzerLines.updateDrive();
            BlitzerWarn.driveChanged();
            BlitzerDe.pump();
        });
    }

    /** A short note -- only while Maps is on the screen: not over another app (music, messages) you are in. */
    private static void toast(Context c, String text) {
        BlitzerDe.MAIN.post(() -> {
            if (Gps.resumedCount() == 0 && !(c instanceof BlitzerSettings)) {
                BlitzerDe.log("drive mode note (Maps not in front): " + text);
                return;
            }
            android.widget.Toast.makeText(c, text, android.widget.Toast.LENGTH_SHORT).show();
        });
    }

    /** Every 5 s while on: off after 20 minutes without moving; the map back on you when it was moved away. */
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!on) return;
            try {
                if (!ENABLED || !BlitzerDe.ON) {
                    stop(null, "off");
                    return;
                }
                long now = SystemClock.elapsedRealtime();
                // Crawling in a jam (under 11 km/h for long) is driving too: 150 m on counts (BlitzerWarn.gotOnAt).
                long still = now - Math.max(Math.max(BlitzerWarn.movedAt(), onAt), BlitzerWarn.gotOnAt());
                if (still > STILL_OFF_MS) {
                    stop(BlitzerDe.t("Fahrmodus aus – 20 Minuten ohne Bewegung", "Drive mode off – 20 minutes without moving"), "standing");
                    return;
                }
                lookChoosing();
                follow();
            } catch (Throwable t) {
                BlitzerDe.log("drive mode: " + t);
            }
            BlitzerDe.MAIN.postDelayed(this, 5000);
        }
    };

    // ---- the map follows you --------------------------------------------------------------------------

    private static long followedAt;
    /** Times asked in a row while the map stayed OFF. */
    private static int followTries;
    /** Switched on just now (or Maps in front again): the map is put on you at once. */
    private static boolean followFirst;

    private static void followSoon(boolean first) {
        if (first) followFirst = true;
        BlitzerDe.MAIN.postDelayed(Drive::follow, 600);
    }

    /** From the lifecycle: Maps in front again -- the map back on you (when switched on from the settings, now). */
    static void resumed() {
        if (on()) followSoon(true);
    }

    /** From Gps each fix (main thread): checked then as well as every 5 s. */
    static void followCheck() {
        if (!on()) return;
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) BlitzerDe.MAIN.post(Drive::follow);
        else follow();
    }

    /**
     * The map follows you: Maps' own tracking (Follow, the controller the location button works) put on TRACKING
     * from inside -- no button is pressed. When it went OFF (a finger moved the map), again 10 s after the finger,
     * while driving; at most every 3 s. Following already (or turning by the compass): left as it is.
     */
    private static void follow() {
        if (!FOLLOW || !active() || BlitzerBanner.coveredNow()) return;   // a page over the map: its own business there
        if (Gps.resumedCount() == 0) return;   // Maps behind another app or the screen off: its map is not worked from outside
        if (!Hooks.has("follow") || !Follow.ready()) {
            if (followFirst) {
                followFirst = false;
                BlitzerDe.log("drive mode: the map cannot be made to follow (Maps' tracking not found in this version)");
                if (Trace.on()) Trace.event("Fahrmodus: Mitführen nicht verfügbar (Hook fehlt)");
            }
            return;
        }
        String mode = Follow.modeNow();
        if (mode == null || !"OFF".equals(mode)) {
            followFirst = false;
            followTries = 0;
            return;
        }
        long now = SystemClock.uptimeMillis();
        // A finger on the map lately, or Maps' list half up (search results, a place): you are looking elsewhere.
        boolean touched = now - BlitzerBanner.mapTouchedAt() < 10_000 || BlitzerBanner.sheetUpNow();
        boolean due = (followFirst && !BlitzerBanner.sheetUpNow()) || (!touched && BlitzerWarn.speed() > 10);
        // Asked a few times and the map still does not follow (no position in Maps yet, say): every 30 s then.
        if (!due || now - followedAt < (followTries >= 3 ? 30_000 : 3000)) return;
        followFirst = false;
        followedAt = now;
        followTries++;
        if (Follow.followNow()) {
            BlitzerDe.log("drive mode: the map follows you again");
            if (Trace.on()) Trace.event("Fahrmodus: Karte folgt wieder (Maps-Tracking an)");
        }
    }

    // ---- each fix ----------------------------------------------------------------------------------------

    /** From Gps (main thread): a GPS fix. Worked on on the drive mode's own thread, the newest only. */
    static void fix(Location l) {
        if (l == null || !working()) return;
        if (NEXT.getAndSet(l) == null) WORK.execute(Drive::work);
    }

    private static void work() {
        Location l = NEXT.getAndSet(null);
        if (l == null || !working()) return;
        long t0 = System.nanoTime();
        try {
            step(l);
        } catch (Throwable t) {
            BlitzerDe.log("drive mode: " + t);
        }
        Trace.slow("drive mode: the fix", t0);
    }

    private static void forget() {
        pos = null;
        way = null;
        drawnWay = null;
        graph = null;
        TRAIL.clear();
        lastLat = lastFixLat = Double.NaN;
        misses = 0;
    }

    private static void step(Location l) {
        double lat = l.getLatitude(), lng = l.getLongitude();
        float speed = l.hasSpeed() ? l.getSpeed() : 0f;
        double heading = Double.NaN;
        if (l.hasBearing() && speed >= 2f && (!l.hasBearingAccuracy() || l.getBearingAccuracyDegrees() <= 30f)) heading = l.getBearing();
        if (!Double.isNaN(lastFixLat)) {
            double moved = BlitzerDe.metres(lastFixLat, lastFixLng, lat, lng);
            if (moved >= 8) {
                if (Double.isNaN(heading)) heading = Roads.bearing(lastFixLat, lastFixLng, lat, lng);
                if (speed < 0.5f) speed = 3f;
                lastFixLat = lat;
                lastFixLng = lng;
            }
        } else {
            lastFixLat = lat;
            lastFixLng = lng;
        }
        double accuracy = l.hasAccuracy() ? l.getAccuracy() : 15;
        if (!working()) return;   // switched off while this fix waited: no roads asked for, no way made
        Roads.need(wanted(lat, lng, heading, speed), lat, lng);
        Roads.Graph g = Roads.graph();
        if (g == null || !g.covers(lat, lng, Roads.MAJOR)) {
            // Not loaded here yet: loading -- or the roads cannot be had now (no connection, Overpass failing).
            state = Roads.failingNow() ? S_OFFLINE : S_LOADING;
            if (g == null) {
                publish(null, null, g);
                return;
            }
        }
        if (g != graph) {
            // A new graph (more roads loaded): its nodes are numbered anew.
            graph = g;
            pos = null;
            way = null;
            drawnWay = null;
        }
        long now = SystemClock.elapsedRealtime();
        double moved = Double.isNaN(lastLat) ? 0 : BlitzerDe.metres(lastLat, lastLng, lat, lng);
        Horizon.Pos prev = now - lastAt < 15_000 ? pos : null;
        Horizon.Pos p = Horizon.match(g, lat, lng, heading, speed, accuracy, prev, moved);
        lastLat = lat;
        lastLng = lng;
        lastAt = now;
        if (p == null) {
            // One fix off the roads keeps the way (a car park entrance, a jump of the GPS); four in a row end it.
            if (++misses >= 4) {
                pos = null;
                way = null;
                TRAIL.clear();
                if (state != S_LOADING) state = S_NO_ROAD;
                publish(null, null, g);
            }
            return;
        }
        misses = 0;
        if (pos != null && way != null && (p.seg != pos.seg || p.dir != pos.dir) && Horizon.onWay(g, way, p) < 0) TRAIL.clear();   // turned off the way
        pos = p;
        trail(p.lat, p.lng);
        double length = length(speed);
        Horizon.Way w = Horizon.walk(g, p, length, way, cameFrom(p));
        way = w;
        movedSinceDraw += moved;
        double[] aheadLine = w.line(g);
        double[] line = withTrail(aheadLine);
        BlitzerDe.Route r = BlitzerDe.lineRoute(line);
        r = filter(g, w, r);
        routeHere = r.cum[(line.length - aheadLine.length) / 2];
        state = S_ON_WAY;
        String names = w.roads(g);
        if (!names.equals(roads)) {
            roads = names;
            BlitzerDe.log(String.format(Locale.ROOT, "drive mode: way %.1f km: %s", w.length() / 1000, names));
        }
        if (Trace.on()) Trace.event(String.format(Locale.ROOT, "drive: on %s, way %.0f m, %d on it", g.ref[g.segWay[p.seg]].isEmpty()
                ? g.name[g.segWay[p.seg]] : g.ref[g.segWay[p.seg]], w.length(), r.along.size()));
        boolean redraw = drawnWay == null || Horizon.onWay(g, drawnWay, p) < 0 || movedSinceDraw > 400
                || now - drawnAt > 60_000 || drawnWay.length() - movedSinceDraw < length * 0.6;
        if (redraw) {
            drawnWay = w;
            drawnAt = now;
            movedSinceDraw = 0;
        }
        publish(r, redraw ? aheadLine : null, g);
        if (STYLE == 1) DriveNav.consider(aheadLine, lat, lng);
    }

    /** The length of [line] (lat, lng, ...) in metres. */
    static double lengthOf(double[] line) {
        double m = 0;
        for (int i = 0; i + 3 < line.length; i += 2) m += BlitzerDe.metres(line[i], line[i + 1], line[i + 2], line[i + 3]);
        return m;
    }

    /** How far ahead the way goes: 2.5 minutes' drive, 3 to 10 km -- and past the preview's and the warnings' reach. */
    static double length(float speed) {
        double reach = Math.max(BlitzerDe.BADGE_METRES[Math.max(0, Math.min(BlitzerDe.BADGE_METRES.length - 1, BlitzerDe.BADGE_RANGE))], 2000);
        return Math.max(reach + 1500, Math.max(3000, Math.min(10_000, speed * 150.0)));
    }

    private static void trail(double lat, double lng) {
        double[] last = TRAIL.peekLast();
        if (last != null && BlitzerDe.metres(last[0], last[1], lat, lng) < 5) return;
        TRAIL.addLast(new double[]{lat, lng});
        // About 250 m kept.
        double run = 0;
        double[] prev = null;
        Iterator<double[]> it = TRAIL.descendingIterator();
        int keep = 0;
        while (it.hasNext()) {
            double[] q = it.next();
            if (prev != null) run += BlitzerDe.metres(prev[0], prev[1], q[0], q[1]);
            prev = q;
            keep++;
            if (run > 250) break;
        }
        while (TRAIL.size() > keep) TRAIL.pollFirst();
    }

    /** The direction you came in over the last 100 m or so (NaN: not that far yet), for a roundabout you are in. */
    private static double cameFrom(Horizon.Pos p) {
        double run = 0;
        double[] prev = null;
        Iterator<double[]> it = TRAIL.descendingIterator();
        while (it.hasNext()) {
            double[] q = it.next();
            if (prev != null) run += BlitzerDe.metres(prev[0], prev[1], q[0], q[1]);
            prev = q;
            if (run >= 80) return Roads.bearing(q[0], q[1], p.lat, p.lng);
        }
        return Double.NaN;
    }

    /** The way with up to 150 m of where you came from before it (the warnings place you on it with a GPS a bit behind). */
    private static double[] withTrail(double[] wayLine) {
        List<double[]> back = new ArrayList<>();
        double run = 0;
        double[] prev = null;
        Iterator<double[]> it = TRAIL.descendingIterator();
        if (it.hasNext()) prev = it.next();   // the newest is where you are: the way's own start
        while (it.hasNext() && prev != null) {
            double[] q = it.next();
            run += BlitzerDe.metres(prev[0], prev[1], q[0], q[1]);
            if (run > 150) break;
            back.add(q);
            prev = q;
        }
        if (back.isEmpty()) return wayLine;
        double[] out = new double[back.size() * 2 + wayLine.length];
        int k = 0;
        for (int i = back.size() - 1; i >= 0; i--) {
            out[k++] = back.get(i)[0];
            out[k++] = back.get(i)[1];
        }
        System.arraycopy(wayLine, 0, out, k, wayLine.length);
        return out;
    }

    /**
     * The cameras and hazards matched to the way (50 m, as for Maps' routes), without those that rather lie on another
     * road -- the other carriageway, a street alongside (Horizon.onOtherRoad). Closures go by their own direction.
     */
    private static BlitzerDe.Route filter(Roads.Graph g, Horizon.Way w, BlitzerDe.Route r) {
        if (r.cams.isEmpty()) return r;
        Set<Integer> segs = Horizon.segments(w);
        Map<Long, Double> along = new HashMap<>(r.along);
        Map<Long, BlitzerDe.Cam> cams = new HashMap<>(r.cams);
        int dropped = 0;
        for (BlitzerDe.Cam cam : r.cams.values()) {
            if ("closure".equals(cam.code)) continue;
            double d = distanceToLine(cam.lat, cam.lng, r.line);
            if (Horizon.onOtherRoad(g, segs, cam.lat, cam.lng, d)) {
                along.remove(cam.id);
                cams.remove(cam.id);
                dropped++;
            }
        }
        if (dropped == 0) return r;
        return new BlitzerDe.Route(r.line, r.cum, r.segments, along, cams);
    }

    static double distanceToLine(double lat, double lng, double[] line) {
        double best = Double.MAX_VALUE;
        double kx = Math.cos(Math.toRadians(lat)) * 111320, ky = 110540;
        for (int i = 0; i + 3 < line.length; i += 2) {
            double ax = (line[i + 1] - lng) * kx, ay = (line[i] - lat) * ky, bx = (line[i + 3] - lng) * kx, by = (line[i + 2] - lat) * ky;
            double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            double t = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
            double px = ax + t * dx, py = ay + t * dy;
            best = Math.min(best, Math.sqrt(px * px + py * py));
        }
        return best;
    }

    private static void publish(BlitzerDe.Route r, double[] aheadLine, Roads.Graph g) {
        if (!on) return;   // switched off meanwhile (stop() let everything go)
        boolean was = route != null;
        route = r;
        madeAt = SystemClock.elapsedRealtime();
        if (r == null) {
            if (ahead != null) {
                ahead = null;
                BlitzerDe.MAIN.post(BlitzerLines::updateDrive);
            }
        } else {
            if (aheadLine != null) ahead = aheadLine;
            BlitzerDe.MAIN.post(BlitzerLines::updateDrive);   // the line, or the pieces before the cameras on it
        }
        if (was != (r != null)) BlitzerDe.MAIN.post(BlitzerBanner::driveChanged);
        BlitzerBanner.dataChanged();
        BlitzerDe.pump();
    }

    /** The squares of roads wanted now, most urgent first: where you are, the way ahead, the squares around. */
    private static List<Long> wanted(double lat, double lng, double heading, float speed) {
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        Roads.Graph g = graph;
        Horizon.Pos p = pos;
        boolean streets = speed < 22 || p == null || g == null || p.seg >= g.segs || g.rank[g.segWay[p.seg]] >= 6;
        keys.add(Roads.key(Roads.MAJOR, lat, lng));
        if (streets) keys.add(Roads.key(Roads.MINOR, lat, lng));
        double[] line = ahead;
        if (line != null && line.length >= 4) {
            double run = 0;
            for (int i = 2; i + 1 < line.length; i += 2) {
                run += BlitzerDe.metres(line[i - 2], line[i - 1], line[i], line[i + 1]);
                keys.add(Roads.key(Roads.MAJOR, line[i], line[i + 1]));
                if (streets && run < 2500) keys.add(Roads.key(Roads.MINOR, line[i], line[i + 1]));
            }
        } else if (!Double.isNaN(heading)) {
            for (int km = 2; km <= 8; km += 2) {
                double[] q = move(lat, lng, heading, km * 1000);
                keys.add(Roads.key(Roads.MAJOR, q[0], q[1]));
            }
        }
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) keys.add(Roads.key(Roads.MAJOR, lat + dy * Roads.SIZE[0], lng + dx * Roads.SIZE[0]));
        }
        if (streets) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) keys.add(Roads.key(Roads.MINOR, lat + dy * Roads.SIZE[1], lng + dx * Roads.SIZE[1]));
            }
        }
        return new ArrayList<>(keys);
    }

    static double[] move(double lat, double lng, double bearing, double metres) {
        double b = Math.toRadians(bearing);
        double dLat = metres * Math.cos(b) / 110540.0, dLng = metres * Math.sin(b) / (111320.0 * Math.cos(Math.toRadians(lat)));
        return new double[]{lat + dLat, lng + dLng};
    }

    // ---- what the rest reads -----------------------------------------------------------------------------

    /** The way ahead as a route for the warnings, the card and the list; null when there is none (or it is old). */
    static BlitzerDe.Route route() {
        BlitzerDe.Route r = route;
        if (r == null || !active() || SystemClock.elapsedRealtime() - madeAt > 30_000) return null;
        return r;
    }

    /** Where you are on [r] (metres from its start): the warnings' own measure, else where you were when it was made. */
    static double hereOn(BlitzerDe.Route r) {
        double at = BlitzerWarn.progressOn(r);
        return at >= 0 ? at : r == route ? routeHere : 0;
    }

    /** The way ahead from where you were (lat, lng, ...) for the line and the downloads; null without one. */
    static double[] line() {
        return active() ? ahead : null;
    }

    /**
     * For Waze's alerts: metres from you to [lat],[lng] along the way (40 m beside it at most), -1 when it is not on
     * the way ahead, NaN when there is no way (they go by the heading then).
     */
    static double aheadOnWay(double lat, double lng) {
        BlitzerDe.Route r = route();
        if (r == null) return Double.NaN;
        double here = hereOn(r);
        double best = Double.MAX_VALUE, at = -1;
        for (int i = 0; i + 3 < r.line.length; i += 2) {
            double[] p = BlitzerDe.onSegment(lat, lng, r.line, r.cum, i);
            if (p[0] < best) {
                best = p[0];
                at = p[1];
            }
        }
        if (best > 40 || at - here < 5) return -1;
        return at - here;
    }

    /** The state for the card and the settings. */
    static int state() {
        return on() ? (Gps.navigatingNow() ? S_OFF : state) : S_OFF;
    }

    /** "auf der A 7 · 8,4 km voraus" -- or why there is no way, for the card and the settings. */
    static String stateText() {
        if (!on()) return BlitzerDe.t("aus", "off");
        if (Gps.navigatingNow()) return BlitzerDe.t("ruht, solange Maps navigiert", "resting while Maps navigates");
        switch (state) {
            case S_LOADING: return BlitzerDe.t("lädt die Straßen …", "loading the roads …");
            case S_NO_ROAD: return BlitzerDe.t("keine Straße erkannt – warnt geradeaus", "no road found – warning straight ahead");
            case S_OFFLINE: return BlitzerDe.t("Straßen gerade nicht ladbar – warnt geradeaus", "roads cannot be loaded now – warning straight ahead");
            case S_ON_WAY: {
                BlitzerDe.Route r = route();
                if (r == null) return BlitzerDe.t("sucht deine Straße …", "finding your road …");
                String km = BlitzerDe.distance(r.cum[r.cum.length - 1] - hereOn(r));
                return roads.isEmpty() ? BlitzerDe.t("Weg ", "way ") + km + BlitzerDe.t(" voraus", " ahead")
                        : roads.split(" › ")[0] + " · " + km + BlitzerDe.t(" voraus", " ahead");
            }
            default: return BlitzerDe.t("sucht deine Straße …", "finding your road …");
        }
    }

    /** For the settings' diagnosis: the roads' loading. */
    static String roadsText() {
        String p = Roads.problem();
        return Roads.stats() + (p.isEmpty() ? "" : " · " + p);
    }

    /** For the tests: the worker's state let go, a fix worked on at once on the caller's thread. */
    static void testStep(Location l) {
        step(l);
    }

    static void testReset() {
        forget();
        route = null;
        ahead = null;
        roads = "";
        state = S_OFF;
    }

    /** For the tests: on without a screen. */
    static void testOn(boolean value) {
        on = value;
        onAt = SystemClock.elapsedRealtime();
    }

    /** The way's roads for the log and the tests. */
    static String roads() {
        return roads;
    }
}
