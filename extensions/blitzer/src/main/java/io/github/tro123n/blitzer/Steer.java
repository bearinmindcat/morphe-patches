package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Avoid Flock cameras: driving directions steered around them.
 *
 * Google's routing takes no "avoid this spot", but Maps' directions request carries a list of
 * pass-through points ("viapoints": a position and the leg it belongs to) that Maps itself always
 * leaves empty, and the route must pass through every one. So when Google's driving route passes Flock
 * cameras, a camera-free path between the same two ends is worked out with BRouter (an OpenStreetMap
 * router, brouter.de) -- route, block each camera on the route with a 30 m no-go circle, route again,
 * until none is left, giving up past 10 minutes or half again the plain time, whichever is more -- and
 * Maps is asked for the directions again with a pass-through point in every stretch where that path
 * leaves Google's. Google then draws, times and navigates its own route through those points. Where
 * Google still strays onto a camera it is asked once more, pinned where it strayed; a steered route that
 * is no better than the plain one is dropped, and Google's own route comes back.
 *
 * What goes online: the route's two ends and the cameras' positions to brouter.de, and the Flock
 * cameras of the squares along the route from OpenStreetMap (the Proxy setting covers both). Trips with
 * stops on the way are left alone, as is a route asked for while navigating.
 */
public final class Steer {
    private Steer() {}

    /** A camera this close to the route counts as on it. */
    private static final double ON_ROUTE_M = 25;
    /** No-go circle around a camera for BRouter. */
    private static final int NOGO_M = 30;
    /**
     * Around each point of a closed stretch (Blitzer.de's closures, kind -1, every 20 m along it): small, so the
     * roads beside and across it stay open; and the route counts as on it only this close.
     */
    private static final int CLOSED_NOGO_M = 15, CLOSED_ON_ROUTE_M = 12;
    /**
     * A closure the card shows on the route that has no closed stretch of its own, or whose stretch lies a little off
     * the road (kind -2): counts as on the route within 20 m, and is blocked with 25 m around each of its points.
     */
    private static final int SPOT_NOGO_M = 25, SPOT_ON_ROUTE_M = 20;
    /** Where the camera-free path is this far from Google's route, it has left it. */
    private static final double LEFT_ROUTE_M = 60;
    private static final int MAX_VIAS = 12;
    /** The camera-free path may take this much longer than the plain one: the larger of the two. */
    private static final double EXTRA_SECONDS = 600, EXTRA_SHARE = 0.5;
    /** Google's steered route may be at most this much longer than its plain one, else it is dropped. */
    private static final double MAX_LENGTH_RATIO = 1.5;
    /**
     * A pass-through list is offered to every request for this long after it is made, or until the
     * answer to one carrying it comes back: Maps builds each fetch's request twice, and only one is sent.
     */
    private static final long ARMED_MS = 90_000;
    /** Plain answers for a trip while its steered one is awaited, before giving up on it. */
    private static final int MAX_PLAIN_WHILE_ASKING = 3;
    private static final String BROUTER = "https://brouter.de/brouter";
    private static final String AGENT = "Ungoogled-Maps-avoid-flock/1.0";

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-steer");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /**
     * The route tapped, handed on (BlitzerDe.routes) on a thread of its own: WORK may be waiting seconds for BRouter
     * (a way around), and the card and the warnings would keep the old route all that time.
     */
    private static final ExecutorService PICK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-route-pick");
        t.setDaemon(true);
        return t;
    });

    /**
     * The directions screen's request session (wkn), from its start: its controller re-requests the
     * directions the way Maps does when a route option changes, and the screen shows that answer.
     */
    private static volatile java.lang.ref.WeakReference<Object> session = new java.lang.ref.WeakReference<>(null);
    /**
     * Google's plain route from an answer that came with no directions screen open (the place sheet's
     * prefetch of the drive): worked out only once a directions screen opens, so a place merely looked at
     * goes nowhere.
     */
    private static volatile double[] waiting;
    /**
     * Routes Maps worked out with no directions screen open and not navigating -- a place's drive time, a search
     * result's: nobody chose them, so they are no route of yours (no "Sperrung" on the card, no route pins). Kept for
     * two minutes: the directions screen opening (or navigation starting) uses what was prefetched.
     */
    private static volatile List<double[]> prefetched;
    private static volatile long prefetchedAt;
    /** The pass-through points for the next request, and until when they are offered. */
    private static volatile List<double[]> armed;
    private static volatile long armedUntil;
    /** When the points last went into a request. */
    private static volatile long injectedAt;

    /** One trip being steered: its ends, the camera-free path, the points asked for and how it went. */
    private static final class Trip {
        final String key;
        final double[] clean;
        final int before;
        /** Google's plain route, in metres. */
        double plainLength;
        List<double[]> asked = new ArrayList<>();
        int rounds;
        /** When the last ask went out, and plain answers that came back since. */
        long askedAt;
        int plainSince;
        /** Asked for by the card's button (navigation starts again through the points; no "too long"). */
        boolean forced;
        /** Where the trip ends: navigation starts again to here. */
        double[] end;
        /** Worked out to the end (steered, or given up): the button stops showing it is busy. */
        volatile boolean finished;

        Trip(String key, double[] clean, int before) {
            this.key = key; this.clean = clean; this.before = before;
        }
    }

    private static volatile Trip current;
    /** Google's last plain route (asked for without pass-through points): planned again when a closure turns up on it. */
    private static volatile double[] lastPlain;
    private static volatile long replannedAt;

    /**
     * From BlitzerDe: a closure turned up on the route after it was planned (its data came later, or is new). The
     * route is planned again -- in the directions screen, and while navigating (Maps' next reroute or route check
     * then passes the points around it, as for a steered route).
     */
    static void closuresChanged(double[] route) {
        boolean navigating = Gps.navigatingNow();
        // Before navigating: Google's plain route of the directions screen; navigating: the rest of yours, from here.
        final double[] plain = navigating ? route : lastPlain != null ? lastPlain : route;
        if (plain == null || plain.length < 4 || !on() || !BlitzerDe.AVOID_CLOSURES) return;
        if (!navigating && !sessionOpen()) return;
        if (armed != null) return;   // a steered answer is on its way: it is checked as it comes
        long now = System.currentTimeMillis();
        if (now - replannedAt < 20_000) return;
        replannedAt = now;
        String key = tripKey(plain);
        declined.remove(key);
        done.remove(key);
        WORK.execute(() -> {
            try {
                plan(plain);
            } catch (Throwable t) {
                android.util.Log.w("Blitzer", "steer: replan", t);
            }
        });
    }

    /** Whether any of [hits] is a point of a closed stretch (Blitzer.de's closures). */
    private static boolean closed(List<Camera> hits) {
        for (Camera c : hits) if (c.kind == -1 || c.kind == -2) return true;
        return false;
    }
    /**
     * Trips already worked out (their pass-through points), and trips given up on. At most the last 40: navigating,
     * every reroute starts where you are -- a new trip each, with its whole way around kept.
     */
    private static final Map<String, Trip> done = Collections.synchronizedMap(new java.util.LinkedHashMap<String, Trip>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Trip> eldest) {
            return size() > 40;
        }
    });
    /**
     * The trip whose steered route the directions screen shows now, and the one being navigated: Maps
     * sends its reroutes with no pass-through points, so the points still ahead are put back in.
     */
    private static volatile Trip steered, navTrip;
    private static final Set<String> declined = Collections.synchronizedSet(Collections.newSetFromMap(
            new java.util.LinkedHashMap<String, Boolean>(16, 0.75f, false) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > 200;
                }
            }));
    private static volatile String told;

    /** Per-request and per-answer log lines, only with `adb shell setprop log.tag.UA DEBUG`. */
    private static boolean debug() {
        return android.util.Log.isLoggable("Blitzer", android.util.Log.DEBUG);
    }

    private static boolean on() {
        return (false && false) || blitzer();
    }

    /** Blitzer.de steers by itself: its cameras or its closures avoided (the card's button steers only its own trip: forcedFor). */
    private static boolean blitzer() {
        return true && BlitzerDe.ON && (BlitzerDe.AVOID || BlitzerDe.AVOID_CLOSURES);
    }

    /** The trip the card's button was tapped for: its end ("lat,lng" of its key), until when it is steered. */
    private static volatile String forcedEnd;
    private static volatile long forcedUntil;

    private static String endOf(String key) {
        int i = key.indexOf('>');
        return i < 0 ? key : key.substring(i + 1);
    }

    /** Whether the trip [key] is the one the button was tapped for (by its end: navigating, its start moves). */
    private static boolean forcedFor(String key) {
        String end = forcedEnd;
        return end != null && System.currentTimeMillis() < forcedUntil && end.equals(endOf(key));
    }

    /** The card's button was tapped and its trip is still worked on: its notes are Blitzer.de's (German, ⛔). */
    private static boolean buttonNow() {
        return forcedEnd != null && System.currentTimeMillis() < forcedUntil;
    }

    /**
     * The route is gone (no directions screen, not navigating, not starting again): what the button started is
     * dropped -- no route comes back by itself. From the card, as it looks.
     */
    static void dropIfGone() {
        if (forcedEnd == null || canAvoid() || System.currentTimeMillis() < restartUntil) return;
        BlitzerDe.log("steer: the route is gone, the way around is dropped");
        forcedEnd = null;
        forcedUntil = 0;
        Trip t = current;
        if (t != null && t.forced) {
            armed = null;
            current = null;
        }
        if (steered != null && steered.forced) steered = null;
        if (navTrip != null && navTrip.forced) navTrip = null;
        restartTrip = null;
    }

    // ---- the card's button: around the route's closures, now ---------------------------------

    /** How long a tap on the button lets closures be steered around (the setting may be off). */
    private static final long FORCED_MS = 5 * 60_000L;
    private static volatile boolean planning;
    private static volatile long tappedAt;

    /** Whether the button can do something now: a directions screen open, or navigating. */
    static boolean canAvoid() {
        return Gps.navigatingNow() || sessionOpen();
    }

    /** Navigating: until when the points go into every request (navigation starts again through them), and whether its answer came. */
    private static volatile long restartUntil;
    private static volatile boolean restartDone;
    /** The trip navigation was started again for: the new guidance keeps its points for its reroutes. */
    private static volatile Trip restartTrip;
    /** The waypoints of the last answer: 2 without stops on the way. */
    private static volatile int lastWaypoints = 2;

    /** Whether a way around is being worked out or asked for after a tap (the button shows it). */
    static boolean avoidBusy() {
        long now = System.currentTimeMillis();
        if (now - tappedAt > 120_000) return false;
        if (planning) return true;
        if (now < restartUntil && !restartDone) return true;
        // Until the button's trip is worked out to the end (a second ask included), not between its steps.
        Trip t = current;
        return t != null && t.forced && !t.finished && now - t.askedAt < 90_000;
    }

    /**
     * The button's tap: the chosen route (the rest of it while navigating) planned around its closures at once --
     * the same way as "Sperrungen umfahren" does by itself, and then Google asked for the route through the way
     * around (navigating: Maps' next reroute takes it). Null when it started, else why not, in a line.
     */
    static String avoidClosuresNow() {
        if (!BlitzerDe.ON) return BlitzerDe.t("Blitzer.de ist aus", "Blitzer.de is off");
        boolean navigating = Gps.navigatingNow();
        if (!navigating && !sessionOpen()) return BlitzerDe.t("Zuerst eine Route wählen", "Choose a route first");
        double[] own = BlitzerDe.routeForAvoiding();
        final double[] plain = navigating ? own : lastPlain != null ? lastPlain : own;
        if (plain == null || plain.length < 4) return BlitzerDe.t("Keine Route bekannt", "No route known");
        // Navigation starts again to the route's end: with stops on the way they would be lost.
        if (navigating && lastWaypoints > 2) {
            return BlitzerDe.t("Mit Zwischenstopps kann die Route nicht neu gestartet werden", "Not with stops on the way");
        }
        long now = System.currentTimeMillis();
        BlitzerDe.closuresForcedUntil = now + FORCED_MS;
        tappedAt = now;
        String key = tripKey(plain);
        forcedEnd = endOf(key);
        forcedUntil = now + FORCED_MS;
        declined.remove(key);
        done.remove(key);
        told = null;
        armed = null;
        current = null;
        replannedAt = now;
        planning = true;
        BlitzerDe.log("steer: the card's button, around the closures of " + key + (navigating ? " (navigating)" : ""));
        WORK.execute(() -> {
            try {
                plan(plain, true);
            } catch (Throwable t) {
                android.util.Log.w("Blitzer", "steer: button", t);
                tell(BlitzerDe.t("Umweg konnte nicht berechnet werden", "Couldn't work out a way around"));
            } finally {
                planning = false;
            }
        });
        return null;
    }

    /** A note in German when Blitzer.de steers (its texts are German), else Flock's English one. */
    private static String say(String en, String de) {
        if (!(blitzer() || buttonNow()) || !BlitzerDe.GERMAN) return en;
        return Fr.ON ? french(de) : de;
    }

    /** The German note [de] in French (the language "Français"): the notes are made of these few sentences. */
    private static String french(String de) {
        String x = de.replace("Blitzer oder Sperrungen", "|ou").replace("Blitzer und Sperrungen", "|et");
        boolean both = x.contains("|"), or = x.contains("|ou"), cams = !both && x.contains("Blitzer");
        String none = both ? "Aucun radar ni fermeture" : cams ? "Aucun radar" : "Aucune fermeture";
        String list = both ? (or ? "Radars ou fermetures" : "Radars et fermetures") : cams ? "Radars" : "Fermetures";
        String obj = both ? "les radars et les fermetures" : cams ? "les radars" : "les fermetures";
        if (de.startsWith("Konnte die Route nicht um ")) return "Impossible de contourner " + obj + " sur cet itinéraire";
        if (de.startsWith("Keine ")) return none + " sur cet itinéraire";
        if (de.contains("; kein Umweg innerhalb")) return list + " sur cet itinéraire ; aucun détour en 10 minutes ou avec moitié plus de temps";
        if (de.endsWith(" auf dieser Route")) return list + " sur cet itinéraire";
        if (de.startsWith("Der Umweg um ")) return "Éviter " + obj + " rallongerait trop l’itinéraire";
        if (de.startsWith("Route führt um ")) return "L’itinéraire contourne " + obj;
        if (de.startsWith("Route umgelenkt")) return "Itinéraire dévié, une partie reste sur le trajet";
        if (de.startsWith("Sperrung auf der Route")) return "Fermeture sur l’itinéraire – « Contourner la fermeture » dans l’encadré fait le détour";
        return de;
    }

    /** What to steer around on [google]: Flock cameras when they are avoided, Blitzer.de's when they are (BlitzerDe). */
    private static List<Camera> obstacles(double[] google) throws Exception {
        return obstacles(google, false);
    }

    /** [forced] (the card's button): also every closure the card shows on the route, as it shows them. */
    private static List<Camera> obstacles(double[] google, boolean forced) throws Exception {
        List<Camera> out = null;
        if (false) {
            List<Camera> flock = Camera.none(google);
            if (flock != null) out = new ArrayList<>(flock);
        }
        List<Camera> blitzer = BlitzerDe.avoidAlong(google);
        if (blitzer != null) {
            if (out == null) out = new ArrayList<>();
            out.addAll(blitzer);
        }
        // Closures Google's route drives into the closed way, as points along each closed stretch.
        List<Camera> closed = forced ? BlitzerDe.closuresForButton(google) : BlitzerDe.closuresAlong(google);
        if (closed != null) {
            if (out == null) out = new ArrayList<>();
            out.addAll(closed);
        }
        return out;
    }

    // ---- hooks -------------------------------------------------------------------------------

    /**
     * From Maps' request builder, right after it takes the iterator over its pass-through list (Maps' own, always
     * empty, and whatever another bundle put in): the list to go through instead -- the same, plus our points.
     * Always one of Maps' immutable lists (the patch's iterator stub casts it).
     */
    private static volatile boolean builderSeen;

    /** Directions requests built since Maps started (for the log). */
    private static volatile int built;

    static Object viasFrom(Object params, Object iterator) {
        Hooks.used(Hooks.DIRECTIONS);
        built++;
        if (!builderSeen) {
            builderSeen = true;
            BlitzerDe.log("steer: Maps builds its directions requests through the hook (" + Thread.currentThread().getName() + ")");
        }
        List<Object> list = new ArrayList<>();
        if (iterator instanceof java.util.Iterator) {
            java.util.Iterator<?> it = (java.util.Iterator<?>) iterator;
            while (it.hasNext()) list.add(it.next());
        }
        return vias(params, immutable(list));
    }

    /**
     * Rewritten by the patch: an iterator over viasFrom's list, of the iterator type Maps' builder works with. Public:
     * Maps' builder calls it (the patch keeps a stub's access).
     */
    public static Object viasIterator(Object params, Object iterator) {
        return iterator;
    }

    /** [list] (the request's pass-through points) for the request parameters [request]: with ours added, or as it is. */
    static Object vias(Object request, Object list) {
        try {
            if (debug()) {
                android.util.Log.d("Blitzer", "steer: request built here, with Maps' own "
                        + (list instanceof List ? ((List<?>) list).size() : -1) + " pass-through points", new Throwable());
            }
            List<double[]> points = armed;
            boolean reroute = false;
            if (points == null) {
                points = debugVias();
                if (points == null) {
                    points = navigationVias(list);
                    reroute = points != null;
                }
                if (points == null) return list;
            } else if (!on() && !(current != null && current.forced) && System.currentTimeMillis() > restartUntil) {
                return list;
            } else if (System.currentTimeMillis() > armedUntil) {
                armed = null;
                return list;
            }
            if (reroute) BlitzerDe.log("steer: " + points.size() + " pass-through points kept for navigation");
            // A trip with stops is never steered; Maps' own requests often fill the waypoints in later.
            List<?> waypoints = waypoints(request);
            if (debug()) android.util.Log.d("Blitzer", "steer: request mode " + requestMode(request) + ", "
                    + (waypoints == null ? "?" : String.valueOf(waypoints.size())) + " waypoints");
            if (waypoints != null && waypoints.size() > 2) return list;
            List<Object> out = new ArrayList<>();
            if (list instanceof List) out.addAll((List<?>) list);
            for (double[] p : points) out.add(via(p[0], p[1], 0));
            injectedAt = System.currentTimeMillis();
            if (debug()) android.util.Log.d("Blitzer", "steer: " + points.size() + " pass-through points in the request");
            return immutable(out);
        } catch (Throwable t) {
            android.util.Log.w("Blitzer", "steer: vias", t);
            return list;
        }
    }

    /**
     * Test harness, only with `adb shell setprop log.tag.UA DEBUG`: pass-through points from
     * files/ua_via.txt ("lat,lng" per line) for every request, to see how Google treats them.
     */
    private static List<double[]> debugVias() {
        try {
            if (!android.util.Log.isLoggable("Blitzer", android.util.Log.DEBUG)) return null;
            Context c = App.context();
            java.io.File f = c == null ? null : new java.io.File(c.getFilesDir(), "blitzer_via.txt");
            if (f == null || !f.isFile()) return null;
            List<double[]> out = new ArrayList<>();
            for (String line : text(new java.io.FileInputStream(f)).split("\\s+")) {
                String[] p = line.trim().split(",");
                if (p.length >= 2) out.add(new double[]{Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim())});
            }
            return out.isEmpty() ? null : out;
        } catch (Throwable t) {
            return null;
        }
    }

    /** From the navigation camera hook: guidance started or ended. */
    static void navigation(boolean on) {
        if (on) Limits.navigationStarted();
        if (on) usePrefetched();
        Trip again = restartTrip;
        boolean restarting = again != null && System.currentTimeMillis() < restartUntil + 60_000;
        navTrip = on ? (restarting ? again : steered) : null;
        if (on && navTrip != null) BlitzerDe.log("steer: navigating the steered route, " + navTrip.asked.size() + " points");
    }

    /**
     * While navigating a steered route, for a request with no pass-through points of its own (a reroute,
     * or the faster-route check): the points still ahead along the camera-free path; else null.
     */
    private static List<double[]> navigationVias(Object list) {
        Trip t = navTrip;
        if (t == null || !(on() || t.forced) || !Gps.navigatingNow()) return null;
        if (list instanceof List && !((List<?>) list).isEmpty()) return null;
        android.location.Location l = Gps.lastLocation();
        if (l == null) return t.asked.isEmpty() ? null : t.asked;
        double[] here = {l.getLatitude(), l.getLongitude()};
        List<double[]> out = new ArrayList<>();
        if (t.clean != null) {
            int at = nearestIndex(t.clean, here);
            for (double[] p : t.asked) {
                if (nearestIndex(t.clean, p) > at + 2 && metres(here[0], here[1], p[0], p[1]) > 100) out.add(p);
            }
        } else {
            for (double[] p : t.asked) if (metres(here[0], here[1], p[0], p[1]) > 300) out.add(p);
        }
        return out.isEmpty() ? null : out;
    }

    // ---- the route you picked ---------------------------------------------------------------------------

    /** The last answer's driving routes, and the trip index of each in it (BlitzerDe gets the picked one first). */
    private static volatile List<double[]> lastDrives;
    private static volatile int[] driveTrips = new int[0];
    /** The trip Maps shows as the chosen one (its index in the answer): the route you tapped; 0 at first. */
    private static volatile int primary;

    /** Rewritten by the patch: the primary trip's index of Maps' trips state [state]. */
    static int primaryOf(Object state) {
        return -1;
    }

    /**
     * From the patch: Maps made a state of the directions screen's trips. Another route tapped, the warnings, the
     * card's counts and "this route has the fewest cameras" go by that one -- not by Google's first.
     */
    public static void trips(Object state) {
        Hooks.used(Hooks.TRIP);
        int p;
        try {
            p = primaryOf(state);
        } catch (Throwable t) {
            return;
        }
        if (p < 0 || p == primary) return;
        primary = p;
        PICK.execute(() -> {
            try {
                List<double[]> drives = lastDrives;
                if (drives == null || Gps.navigatingNow() || !BlitzerDe.ON) return;
                BlitzerDe.log("route: route " + (p + 1) + " picked");
                BlitzerDe.routes(picked(drives, driveTrips));
            } catch (Throwable t) {
                BlitzerDe.log("route picked: " + t);
            }
        });
    }

    /** [drives] with the picked one ([primary], by its trip index [trips]) first, the others in their order after it. */
    static List<double[]> picked(List<double[]> drives, int[] trips) {
        int k = -1;
        for (int i = 0; i < trips.length && i < drives.size(); i++) if (trips[i] == primary) k = i;
        if (k <= 0) return drives;
        List<double[]> out = new ArrayList<>(drives.size());
        out.add(drives.get(k));
        for (int i = 0; i < drives.size(); i++) if (i != k) out.add(drives.get(i));
        return out;
    }

    /** From the directions screen, as it starts its request session [s] (prefetched directions too). */
    public static void session(Object s) {
        BlitzerDe.log("steer: directions screen asks for routes" + (on() ? " (steering on)" : ""));
        final long at = System.currentTimeMillis();
        sessionAt = at;
        answered = false;
        MAIN.postDelayed(() -> {
            if (sessionAt == at && !answered) {
                BlitzerDe.log("steer: no answer 12 s after the directions screen asked; steering " + on() + ", points "
                        + (armed != null) + ", trip " + (current != null) + ", performance " + Perf.state()
                        + ", requests built " + built + ", Maps' threads now:");
                // Where Maps' threads stand while the route does not come: which one waits on what (for the log).
                BlitzerDe.dumpThreads();
            }
        }, 12_000);
        session = new java.lang.ref.WeakReference<>(s);
        primary = 0;   // a new directions screen: Google's first route until you tap another
        usePrefetched();
        final double[] route = waiting;
        waiting = null;
        final boolean forced = route != null && route.length >= 4 && forcedFor(tripKey(route));
        if (route != null && (on() || forced)) {
            WORK.execute(() -> {
                try {
                    plan(route, forced);
                } catch (Throwable t) {
                    android.util.Log.w("Blitzer", "steer", t);
                }
            });
        }
    }

    /** The routes Maps worked out ahead (prefetched), now that a directions screen opened or navigation started. */
    private static void usePrefetched() {
        List<double[]> p = prefetched;
        prefetched = null;
        if (p == null || System.currentTimeMillis() - prefetchedAt > 120_000L || !BlitzerDe.ON) return;
        try {
            BlitzerDe.routes(p);
        } catch (Throwable t) {
            BlitzerDe.log("route: " + t);
        }
    }

    /** Whether Maps' directions screen is open now (its request session started and not ended). */
    static boolean directionsOpen() {
        return sessionOpen();
    }

    /** Whether a directions screen is open: the last session started and has not ended. */
    private static boolean sessionOpen() {
        Object s = session.get();
        try {
            return s != null && sessionActive(s);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Whether a directions screen asked within the last 30 s and has no answer yet: Maps is busy with the route, and
     * new pins (a list of up to 2500 places it must lay out again) wait until it is in (Pins.refresh).
     */
    static boolean awaitingAnswer() {
        long at = sessionAt;
        return at > 0 && !answered && System.currentTimeMillis() - at < 30_000;
    }

    /** When the last directions screen asked, and whether an answer came since (for the log: a route that never loads). */
    private static volatile long sessionAt;
    private static volatile boolean answered;

    /** From the directions fetcher: Google's answer [response] to [request]. */
    public static void response(Object f, Object request, Object response) {
        Hooks.used(Hooks.DIRECTIONS);
        long t0 = android.os.SystemClock.uptimeMillis();
        try {
            responseNow(request, response);
        } finally {
            long took = android.os.SystemClock.uptimeMillis() - t0;
            if (!answered || took > 150) {
                answered = true;
                BlitzerDe.log("steer: answer " + (response == null ? "empty" : "with trips") + " after "
                        + (sessionAt > 0 ? (System.currentTimeMillis() - sessionAt) + " ms" : "?") + ", ours took " + took + " ms on "
                        + Thread.currentThread().getName());
            }
        }
    }

    private static void responseNow(Object request, Object response) {
        try {
            if (response == null) return;
            int[] n = counts(request);
            int trips = tripCount(response);
            if (BlitzerDe.ON) {
                // Blitzer.de's cameras along every driving route of the answer (the first is the one shown).
                List<double[]> drives = new ArrayList<>();
                List<Integer> tripOf = new ArrayList<>();
                for (int i = 0; i < trips && drives.size() < 4; i++) {
                    if (tripMode(response, i) != 0) continue;
                    double[] d = polyline(response, i);
                    if (d != null && d.length >= 4) {
                        drives.add(d);
                        tripOf.add(i);
                    }
                }
                if (!drives.isEmpty()) {
                    if (Gps.navigatingNow() || sessionOpen()) {
                        prefetched = null;
                        int[] t = new int[tripOf.size()];
                        for (int i = 0; i < t.length; i++) t[i] = tripOf.get(i);
                        lastDrives = drives;
                        driveTrips = t;
                        BlitzerDe.routes(Gps.navigatingNow() ? drives : picked(drives, t));
                    } else {
                        prefetched = drives;
                        prefetchedAt = System.currentTimeMillis();
                        Trace.event("route from Maps kept back: no directions screen open (worked out ahead)");
                    }
                }
            }
            if (debug()) android.util.Log.d("Blitzer", "steer: answer with " + trips + " trips to a request with "
                    + (n == null ? "?" : n[0] + " waypoints, " + n[1] + " pass-through points"));
            // With stops on the way or not: the route navigation started on comes from the directions screen.
            if (n != null && n[0] >= 2) lastWaypoints = n[0];
            if (n == null || n[0] != 2) {           // no trip, or one with stops
                if (n != null && n[1] == 0 && !Gps.navigatingNow()) steered = null;
                return;
            }
            double[] route = null;
            for (int i = 0; i < trips && route == null; i++) {
                if (tripMode(response, i) == 0) route = polyline(response, i);   // ckaj.DRIVE
            }
            boolean withPoints = n[1] > 0;
            // Google's own route of the trip: what the card's button plans around -- kept with steering off too.
            if (!withPoints && route != null && route.length >= 4) lastPlain = route;
            // Steered by itself (the settings), or the trip the button was tapped for, or the answer to its ask.
            Trip asking = current;
            boolean forced = route != null && route.length >= 4 && forcedFor(tripKey(route));
            boolean buttons = withPoints && asking != null && asking.forced;
            if (!on() && !forced && !buttons) {
                if (!withPoints && !Gps.navigatingNow()) steered = null;
                return;
            }
            if (route == null || route.length < 4) {
                // Google found no driving route through the points (the screen shows its error page):
                // give the trip up and ask for Google's own route again.
                Trip t = current;
                if (n[1] > 0 && t != null) {
                    WORK.execute(() -> giveUp(t, say("Couldn't steer around the " + plural() + " on this route",
                            "Konnte die Route nicht um " + whatDe(false) + " lenken")));
                }
                return;
            }
            if (n[1] > 0) {
                // How close Google's driving route came to each point it was asked to pass.
                List<double[]> asked = current != null ? current.asked : debugVias();
                StringBuilder d = new StringBuilder();
                if (asked != null) for (double[] p : asked) d.append(Math.round(distanceToLine(p[0], p[1], route))).append(" m ");
                BlitzerDe.log("steer: driving route passes its points at " + d);
            }
            final double[] google = route;
            final boolean steered = withPoints;
            final boolean planForced = forced;
            if (!steered && !sessionOpen()) {
                waiting = google;
                return;
            }
            if (steered) {
                // The steered answer is in: stop offering the points -- unless navigation is starting again through
                // them (an answer to one of the old guidance's checks can come first).
                if (System.currentTimeMillis() > restartUntil) armed = null;
                else restartDone = true;
            }
            WORK.execute(() -> {
                try {
                    if (steered) checkSteered(google);
                    else plan(google, planForced);
                } catch (Throwable t) {
                    android.util.Log.w("Blitzer", "steer", t);
                }
            });
        } catch (Throwable t) {
            android.util.Log.w("Blitzer", "steer: response", t);
        }
    }

    // ---- planning ----------------------------------------------------------------------------

    private static String tripKey(double[] route) {
        int n = route.length;
        return String.format(Locale.ROOT, "%.3f,%.3f>%.3f,%.3f", route[0], route[1], route[n - 2], route[n - 1]);
    }

    /** Google's plain route [google]: when it passes Flock cameras, a camera-free path and a second ask. */
    private static void plan(double[] google) throws Exception {
        plan(google, false);
    }

    /** [forced]: asked for by the card's button (its closures as the card shows them; navigation starts again). */
    private static void plan(double[] google, boolean forced) throws Exception {
        String key = tripKey(google);
        Trip shown = steered;
        if (shown != null && !shown.key.equals(key) && !Gps.navigatingNow()) steered = null;
        if (declined.contains(key)) return;
        // A plain answer while the steered one is awaited (Maps' own refreshes, or the points not taken).
        Trip asking = current;
        if (asking != null && asking.key.equals(key) && armed != null) {
            if (++asking.plainSince >= MAX_PLAIN_WHILE_ASKING) {
                armed = null;
                declined.add(key);
                current = null;
                tellOnce(key + "#declined", say("Couldn't steer around the " + plural() + " on this route",
                        "Konnte die Route nicht um " + whatDe(false) + " lenken"));
            }
            return;
        }
        List<Camera> cams = obstacles(google, forced);
        if (cams == null) return;
        List<Camera> hits = onRoute(google, cams);
        BlitzerDe.log("steer: Google's route " + key + " passes " + hits.size() + " Flock cameras");
        if (forced) BlitzerDe.log("steer: button, " + hits.size() + " points of closures on the route");
        if (hits.isEmpty()) {
            tellOnce(key, say("No " + plural() + " on this route", "Keine " + whatDe(true) + " auf dieser Route"));
            return;
        }
        if (Gps.navigatingNow() && !closed(hits)) {
            tellOnce(key, say(count(hits.size()) + " on this route", whatDe(true) + " auf dieser Route"));
            return;
        }
        // Asked before (Maps refreshes its directions now and then): the same points again.
        Trip known = done.get(key);
        if (known != null) {
            Trip t = new Trip(key, known.clean, hits.size());
            t.rounds = 2;
            t.plainLength = length(google);
            t.forced = forced;
            t.end = new double[]{google[google.length - 2], google[google.length - 1]};
            current = t;
            ask(t, known.asked);
            return;
        }
        double[] path = cleanPath(google, cams, hits);
        if (path == null) {
            if (forced) BlitzerDe.log("steer: button, no way around within the time allowed");
            declined.add(key);
            tellOnce(key, say(count(hits.size()) + " on this route; no way around them within 10 minutes or half again the time",
                    whatDe(true) + " auf dieser Route; kein Umweg innerhalb von 10 Minuten oder der Hälfte mehr Zeit"));
            return;
        }
        List<double[]> points = detours(path, google, closed(hits));
        if (points.isEmpty()) {
            if (forced) {
                BlitzerDe.log("steer: button, the way around never leaves Google's route");
                tell(BlitzerDe.t("Kein anderer Weg um die Sperrung gefunden", "No other way around the closure found"));
            }
            return;
        }
        Trip t = new Trip(key, path, hits.size());
        t.rounds = 1;
        t.plainLength = length(google);
        t.forced = forced;
        t.end = new double[]{google[google.length - 2], google[google.length - 1]};
        current = t;
        ask(t, points);
    }

    /** The answer to a steered request, [google]: done, one more ask, or back to Google's own route. */
    private static void checkSteered(double[] google) throws Exception {
        Trip t = current;
        if (t == null) return;
        String key = tripKey(google);
        // Navigating, the route starts wherever you are now: the same trip by its end.
        boolean same = t.key.equals(key) || (Gps.navigatingNow() && t.key.substring(t.key.indexOf('>')).equals(key.substring(key.indexOf('>'))));
        if (!same) return;
        List<Camera> cams = obstacles(google, t.forced);
        if (cams == null) return;
        List<Camera> hits = onRoute(google, cams);
        BlitzerDe.log("steer: steered route passes " + hits.size() + " Flock cameras (round " + t.rounds + ", was " + t.before + ")");
        boolean lastRound = t.clean == null || t.rounds >= 2 || Gps.navigatingNow();
        double steeredLength = length(google);
        BlitzerDe.log(String.format(Locale.ROOT, "steer: steered route %.1f km, plain %.1f km",
                steeredLength / 1000, t.plainLength / 1000));
        if (!t.forced && t.plainLength > 0 && steeredLength > MAX_LENGTH_RATIO * t.plainLength) {
            giveUp(t, say("Avoiding the " + plural() + " on this route would make it too long",
                    "Der Umweg um " + whatDe(false) + " wäre zu lang"));
            return;
        }
        if (hits.size() >= t.before && lastRound) {
            giveUp(t, say("Couldn't steer around the " + plural() + " on this route",
                    "Konnte die Route nicht um " + whatDe(false) + " lenken"));
            return;
        }
        String extra = t.plainLength > 0 ? " (" + extra(steeredLength - t.plainLength) + ")" : "";
        if (hits.isEmpty() || lastRound) {
            t.finished = true;
            done.put(t.key, t);
            steered = t;
            tellOnce(t.key + "#steered", say(hits.isEmpty()
                    ? "Route steered around " + count(t.before)
                    : "Route steered: " + count(hits.size()) + " left of " + t.before,
                    hits.isEmpty() ? "Route führt um " + whatDe(false) + " herum" : "Route umgelenkt, ein Teil liegt noch auf dem Weg") + extra);
            return;
        }
        // Where Google still strayed from the camera-free path, pin it to that path as well.
        List<double[]> all = new ArrayList<>(t.asked);
        for (double[] p : detours(t.clean, google, true)) {
            boolean near = false;
            for (double[] q : all) near |= metres(p[0], p[1], q[0], q[1]) < 300;
            if (!near && all.size() < MAX_VIAS) all.add(p);
        }
        if (all.size() == t.asked.size()) {
            t.finished = true;
            done.put(t.key, t);
            steered = t;
            tellOnce(t.key + "#steered", say("Route steered: " + count(hits.size()) + " left of " + t.before,
                    "Route umgelenkt, ein Teil liegt noch auf dem Weg") + extra);
            return;
        }
        t.rounds++;
        ask(t, sortAlong(all, t.clean));
    }

    /** No better than Google's own (or no route at all): drop the points and let the plain route come back. */
    private static void giveUp(Trip t, String why) {
        t.finished = true;
        if (current != t) return;
        armed = null;
        declined.add(t.key);
        done.remove(t.key);
        current = null;
        if (steered == t) steered = null;
        tellOnce(t.key + "#declined", why);
        refetchNow();
    }

    /** The length of the route [line] in metres. */
    private static double length(double[] line) {
        double out = 0;
        for (int i = 0; i + 3 < line.length; i += 2) out += metres(line[i], line[i + 1], line[i + 2], line[i + 3]);
        return out;
    }

    /** "+2.3 mi" where miles are the custom (US, UK, Liberia, Myanmar), else "+3.7 km". */
    private static String extra(double metres) {
        String country = Locale.getDefault().getCountry();
        boolean miles = "US".equals(country) || "GB".equals(country) || "LR".equals(country) || "MM".equals(country);
        double v = miles ? metres / 1609.344 : metres / 1000;
        return String.format(Locale.getDefault(), "%+.1f %s", v, miles ? "mi" : "km");
    }

    /** Offers [points] to the next request and runs the last directions fetch again. */
    private static void ask(Trip t, List<double[]> points) {
        if (!Gps.navigatingNow() && !sessionOpen()) {
            // The directions screen closed meanwhile: asking again would bring a route back nobody asked for.
            BlitzerDe.log("steer: no route open any more, not asking");
            if (current == t) current = null;
            return;
        }
        t.asked = points;
        t.askedAt = System.currentTimeMillis();
        t.plainSince = 0;
        if (Gps.navigatingNow()) {
            navTrip = t;
            steered = t;
            if (t.forced && t.end != null) {
                // The button: Maps keeps the route it drives when its checks find a slower one (and the way around is
                // slower), so navigation starts again, to the same end, through the points.
                restartThrough(t, points);
                return;
            }
            // By itself: Maps' own next reroute carries the points still ahead (navigationVias), never one behind you
            // -- but its route checks keep the faster route, so the card's button is the way to go around it now.
            tellOnce(t.key + "#navigating", say("Closure on the route: tap \"Avoid the closure\" on the card to go around it",
                    "Sperrung auf der Route – „Sperrung umfahren“ im Kästchen fährt drumherum"));
            return;
        }
        armed = points;
        armedUntil = System.currentTimeMillis() + ARMED_MS;
        BlitzerDe.log("steer: asking again through " + points.size() + " points");
        refetchNow();
        // Maps can still be busy with the last answer: when no request has taken the points, once more.
        final long asked = t.askedAt;
        MAIN.postDelayed(() -> {
            if (armed != null && injectedAt < asked) {
                BlitzerDe.log("steer: no request took the points yet, asking once more");
                refetchNow();
            }
        }, 25_000);
    }

    /**
     * Navigating, for the button: navigation started again from where you are to the trip's end, its request carrying
     * [points] (every request of the next 30 s does: an answer to one of the old guidance's checks can come first).
     * Maps' reroutes after that get the points still ahead (navigationVias).
     */
    private static void restartThrough(Trip t, List<double[]> points) {
        long now = System.currentTimeMillis();
        restartTrip = t;
        restartDone = false;
        restartUntil = now + 30_000;
        armed = points;
        armedUntil = now + 30_000;
        BlitzerDe.log(String.format(Locale.ROOT, "steer: navigation again to %.5f,%.5f through %d points", t.end[0], t.end[1], points.size()));
        MAIN.post(() -> {
            try {
                Activity a = BlitzerBanner.mapsNow();
                Context c = a != null ? a : App.context();
                if (c == null) throw new IllegalStateException("no context");
                // Maps' own navigation link (MapsActivity takes it), to this Maps itself.
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(String.format(Locale.ROOT, "google.navigation:q=%.6f,%.6f&mode=d", t.end[0], t.end[1])));
                i.setPackage(c.getPackageName());
                i.putExtra("noconfirm", true);
                if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                Trace.event("steer: navigation started again around the closure");
                tell(BlitzerDe.t("Neue Route um die Sperrung wird berechnet …", "Working out a route around the closure …"));
            } catch (Throwable e) {
                armed = null;
                restartUntil = 0;
                BlitzerDe.log("steer: navigation again: " + e);
                tell(BlitzerDe.t("Navigation konnte nicht neu gestartet werden", "Couldn't start the navigation again"));
            }
        });
        MAIN.postDelayed(() -> {
            if (restartTrip == t && !restartDone && System.currentTimeMillis() >= restartUntil) {
                armed = null;
                BlitzerDe.log("steer: no answer through the points after starting again");
                tell(BlitzerDe.t("Maps hat keine Route um die Sperrung geliefert", "Maps gave no route around the closure"));
            }
        }, 31_000);
    }

    /** Runs Maps' last directions fetch again, a moment from now: Maps finishes with the last answer first. */
    private static void refetchNow() {
        MAIN.postDelayed(() -> {
            try {
                Object s = session.get();
                if (s == null) {
                    BlitzerDe.log("steer: no directions session to ask again");
                    return;
                }
                BlitzerDe.log("steer: fetching the directions again");
                refetch(s);
            } catch (Throwable e) {
                android.util.Log.w("Blitzer", "steer: refetch", e);
            }
        }, 1500);
    }

    /** A BRouter path: its points and its time. */
    private static final class Path {
        final double[] points;
        final double seconds;

        Path(double[] points, double seconds) {
            this.points = points; this.seconds = seconds;
        }
    }

    /**
     * BRouter's fastest path from [google]'s start to its end, with a 30 m no-go circle on every Flock
     * camera on Google's route [hits] and on its own, again until none is left (at most eight rounds) or the
     * path gets more than 10 minutes / half again slower than BRouter's plain one. The path with the fewest
     * cameras within that, if it has fewer than Google's route; else null.
     */
    private static double[] cleanPath(double[] google, List<Camera> cams, List<Camera> hits) throws Exception {
        int n = google.length;
        double lat1 = google[0], lng1 = google[1], lat2 = google[n - 2], lng2 = google[n - 1];
        Path plain = brouter(lat1, lng1, lat2, lng2, Collections.emptyList());
        if (plain == null) return null;
        double limit = plain.seconds + Math.max(EXTRA_SECONDS, EXTRA_SHARE * plain.seconds);
        List<Camera> nogos = new ArrayList<>(hits);
        for (Camera c : onRoute(plain.points, cams)) if (!nogos.contains(c)) nogos.add(c);
        double[] best = null;
        int bestHits = hits.size();
        for (int round = 0; round < 8; round++) {
            Path path = brouter(lat1, lng1, lat2, lng2, nogos);
            if (path == null) break;
            List<Camera> around = Camera.none(path.points);
            List<Camera> on = onRoute(path.points, around == null ? cams : around);
            BlitzerDe.log(String.format(Locale.ROOT, "steer: BRouter round %d, %d blocked, %d on its path, %.1f min (plain %.1f)",
                    round + 1, nogos.size(), on.size(), path.seconds / 60, plain.seconds / 60));
            if (path.seconds > limit) break;
            if (on.size() < bestHits) {
                best = path.points;
                bestHits = on.size();
            }
            if (on.isEmpty()) break;
            int added = 0;
            for (Camera c : on) {
                if (!nogos.contains(c)) {
                    nogos.add(c);
                    added++;
                }
            }
            if (added == 0) break;
        }
        return best;
    }

    /**
     * The pass-through points that hold Google to [path]: for every stretch of [path] more than 60 m from
     * [google] and over 100 m long, its point farthest from [google], and on a stretch over 3 km two more
     * at a quarter and three quarters of the way. In order along [path], at most twelve.
     */
    private static List<double[]> detours(double[] path, double[] google) {
        return detours(path, google, false);
    }

    /**
     * [dense] (around a closure): a stretch over 300 m gets the points at a quarter and three quarters of the way too, so
     * Google keeps to the way around rather than reaching its middle through the closed street.
     */
    private static List<double[]> detours(double[] path, double[] google, boolean dense) {
        List<double[]> out = new ArrayList<>();
        int n = path.length / 2;
        int start = -1;
        for (int i = 0; i <= n; i++) {
            boolean off = i < n && distanceToLine(path[2 * i], path[2 * i + 1], google) > LEFT_ROUTE_M;
            if (off && start < 0) start = i;
            if (!off && start >= 0) {
                int end = i - 1;
                double length = 0, far = -1;
                int apex = start;
                for (int j = start; j <= end; j++) {
                    if (j > start) length += metres(path[2 * j - 2], path[2 * j - 1], path[2 * j], path[2 * j + 1]);
                    double d = distanceToLine(path[2 * j], path[2 * j + 1], google);
                    if (d > far) {
                        far = d;
                        apex = j;
                    }
                }
                if (length >= 100) {
                    boolean more = length > (dense ? 300 : 3000);
                    if (more) out.add(pointAt(path, start, end, 0.25));
                    out.add(new double[]{path[2 * apex], path[2 * apex + 1]});
                    if (more) out.add(pointAt(path, start, end, 0.75));
                }
                start = -1;
            }
        }
        while (out.size() > MAX_VIAS) out.remove(out.size() / 2);
        return out;
    }

    /** The point [fraction] of the way along [path] from point [from] to point [to]. */
    private static double[] pointAt(double[] path, int from, int to, double fraction) {
        double total = 0;
        for (int j = from + 1; j <= to; j++) total += metres(path[2 * j - 2], path[2 * j - 1], path[2 * j], path[2 * j + 1]);
        double want = total * fraction, run = 0;
        for (int j = from + 1; j <= to; j++) {
            run += metres(path[2 * j - 2], path[2 * j - 1], path[2 * j], path[2 * j + 1]);
            if (run >= want) return new double[]{path[2 * j], path[2 * j + 1]};
        }
        return new double[]{path[2 * to], path[2 * to + 1]};
    }

    /** [points] in the order [path] reaches them. */
    private static List<double[]> sortAlong(List<double[]> points, double[] path) {
        List<double[]> out = new ArrayList<>(points);
        Collections.sort(out, (a, b) -> Integer.compare(nearestIndex(path, a), nearestIndex(path, b)));
        return out;
    }

    private static int nearestIndex(double[] path, double[] p) {
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < path.length / 2; i++) {
            double d = metres(p[0], p[1], path[2 * i], path[2 * i + 1]);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    // ---- geometry ----------------------------------------------------------------------------

    /** The cameras of [cams] within 25 m of the route [line] (lat, lng, lat, lng, ...). */
    static List<Camera> onRoute(double[] line, List<Camera> cams) {
        List<Camera> out = new ArrayList<>();
        double minLat = 90, maxLat = -90, minLng = 180, maxLng = -180;
        for (int i = 0; i + 1 < line.length; i += 2) {
            minLat = Math.min(minLat, line[i]); maxLat = Math.max(maxLat, line[i]);
            minLng = Math.min(minLng, line[i + 1]); maxLng = Math.max(maxLng, line[i + 1]);
        }
        for (Camera c : cams) {
            if (c.lat < minLat - 0.001 || c.lat > maxLat + 0.001 || c.lng < minLng - 0.001 || c.lng > maxLng + 0.001) continue;
            double within = c.kind == -1 ? CLOSED_ON_ROUTE_M : c.kind == -2 ? SPOT_ON_ROUTE_M : ON_ROUTE_M;
            if (distanceToLine(c.lat, c.lng, line) <= within) out.add(c);
        }
        return out;
    }

    /** Metres from [lat],[lng] to the nearest point of the polyline [line]. */
    static double distanceToLine(double lat, double lng, double[] line) {
        double k = Math.cos(Math.toRadians(lat)) * 111320, m = 110540;
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 3 < line.length; i += 2) {
            double ax = (line[i + 1] - lng) * k, ay = (line[i] - lat) * m;
            double bx = (line[i + 3] - lng) * k, by = (line[i + 2] - lat) * m;
            // quick reject: both ends farther than the best so far on the same side
            if ((ax > best && bx > best) || (ax < -best && bx < -best) || (ay > best && by > best) || (ay < -best && by < -best)) continue;
            double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            double t = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
            double px = ax + t * dx, py = ay + t * dy;
            best = Math.min(best, Math.sqrt(px * px + py * py));
        }
        return best;
    }

    static double metres(double lat1, double lng1, double lat2, double lng2) {
        double k = Math.cos(Math.toRadians((lat1 + lat2) / 2)) * 111320;
        return Math.hypot((lng2 - lng1) * k, (lat2 - lat1) * 110540);
    }

    // ---- BRouter -----------------------------------------------------------------------------

    /** BRouter's car-fast path between two points with [nogos] blocked, or null when it does not answer. */
    /** At most this many points to avoid in one BRouter request (about 30 characters each in its address). */
    private static final int MAX_NOGOS = 220;

    private static Path brouter(double lat1, double lng1, double lat2, double lng2, List<Camera> nogos) {
        StringBuilder url = new StringBuilder(BROUTER).append(String.format(Locale.ROOT,
                "?lonlats=%.6f,%.6f|%.6f,%.6f&profile=car-fast&alternativeidx=0&format=geojson", lng1, lat1, lng2, lat2));
        if (!nogos.isEmpty()) {
            // A long trip can pass hundreds: the address would grow past what a server takes (HTTP 414). The first
            // ones in the list are those on Google's route; beyond MAX_NOGOS the rest is left to the next round.
            if (nogos.size() > MAX_NOGOS) {
                BlitzerDe.log("steer: " + nogos.size() + " points to avoid, the first " + MAX_NOGOS + " asked for");
                nogos = nogos.subList(0, MAX_NOGOS);
            }
            url.append("&nogos=");
            for (int i = 0; i < nogos.size(); i++) {
                Camera c = nogos.get(i);
                if (i > 0) url.append('|');
                url.append(String.format(Locale.ROOT, "%.6f,%.6f,%d", c.lng, c.lat, c.kind == -1 ? CLOSED_NOGO_M : c.kind == -2 ? SPOT_NOGO_M : NOGO_M));
            }
        }
        try {
            HttpURLConnection http = (HttpURLConnection) new URL(url.toString()).openConnection();
            try {
                http.setConnectTimeout(15000);
                http.setReadTimeout(60000);
                http.setRequestProperty("User-Agent", AGENT);
                int code = http.getResponseCode();
                if (code != 200) {
                    String why = "";
                    try {
                        why = text(http.getErrorStream());
                    } catch (Throwable ignored) {
                    }
                    android.util.Log.w("Blitzer", "steer: BRouter HTTP " + code + " " + why.replace('\n', ' ').trim());
                    return null;
                }
                JSONObject feature = new JSONObject(text(http.getInputStream())).getJSONArray("features").getJSONObject(0);
                JSONArray coords = feature.getJSONObject("geometry").getJSONArray("coordinates");
                double[] out = new double[coords.length() * 2];
                for (int i = 0; i < coords.length(); i++) {
                    JSONArray c = coords.getJSONArray(i);
                    out[2 * i] = c.getDouble(1);
                    out[2 * i + 1] = c.getDouble(0);
                }
                return new Path(out, feature.getJSONObject("properties").optDouble("total-time", 0));
            } finally {
                http.disconnect();
            }
        } catch (Throwable t) {
            android.util.Log.w("Blitzer", "steer: BRouter " + t);
            return null;
        }
    }

    private static String text(InputStream in) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    /** "Flock cameras", "speed cameras" or "cameras": what is avoided. */
    private static String plural() {
        return count(2).substring(2);
    }

    private static String count(int n) {
        String what = BlitzerDe.AVOID && BlitzerDe.AVOID_CLOSURES ? "camera or closure" : BlitzerDe.AVOID ? "speed camera" : "closure";
        return n == 1 ? "1 " + what : n + " " + what + "s";
    }

    /** What is steered around, by the switches (and the card's button): Blitzer, Sperrungen, or both ([or]: "oder", else "und"). */
    private static String whatDe(boolean or) {
        boolean closures = BlitzerDe.AVOID_CLOSURES || System.currentTimeMillis() < BlitzerDe.closuresForcedUntil;
        if (BlitzerDe.AVOID && closures) return or ? "Blitzer oder Sperrungen" : "Blitzer und Sperrungen";
        return BlitzerDe.AVOID ? "Blitzer" : "Sperrungen";
    }

    /** A note, every time (the card's button asked for it). */
    private static void tell(String text) {
        BlitzerDe.log("steer: " + text);
        BlitzerDe.toastInMaps("⛔ " + text, true);
    }

    /** A note, once per [key]: Maps refreshes its directions now and then, and each refresh comes back here. */
    private static void tellOnce(String key, String text) {
        if (key.equals(told)) return;
        told = key;
        BlitzerDe.log("steer: " + text);
        // Blitzer.de's closures alone: their sign; its cameras too: a camera.
        String icon = buttonNow() ? "⛔ " : blitzer() ? (BlitzerDe.AVOID ? "📷 " : "⛔ ") : "📹 ";
        BlitzerDe.toastInMaps(icon + text, true);
    }

    // ---- written by the patch against Maps' classes --------------------------------------------

    /** Rewritten by the patch: {waypoints, pass-through points} in a request. */
    static int[] counts(Object request) { return null; }

    /** Rewritten by the patch: a pass-through point at [lat],[lng] on leg [leg]. */
    static Object via(double lat, double lng, int leg) { return null; }

    /** Rewritten by the patch: the request parameters' waypoints, start first. */
    static List<?> waypoints(Object request) { return null; }

    /** Rewritten by the patch: the request parameters' travel mode (0 driving, 6 several), or -1. */
    static int requestMode(Object params) { return -1; }

    /** Rewritten by the patch: Maps' own immutable list of [items]. */
    static Object immutable(List<Object> items) { return items; }

    /** Rewritten by the patch: the number of trips in a directions answer. */
    static int tripCount(Object response) { return 0; }

    /** Rewritten by the patch: trip [i]'s travel mode (0 = driving). */
    static int tripMode(Object response, int i) { return -1; }

    /** Rewritten by the patch: trip [i]'s route as lat, lng, lat, lng, ... in degrees, or null. */
    static double[] polyline(Object response, int i) { return null; }

    /** Rewritten by the patch: whether the session [s] is still going (its controller has a session key). */
    static boolean sessionActive(Object s) { return false; }

    /**
     * Rewritten by the patch: the session's controller asks for its directions again, as for a changed
     * route option (an OPTIONS_CHANGED request); nothing when the session has ended.
     */
    static void refetch(Object session) {}
}
