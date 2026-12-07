package io.github.tro123n.blitzer;

import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Blitzer.de's and Waze's pins on Maps' own map. Maps draws the account's personal places -- Home, Work, labels,
 * saved places -- through one label generator; the patch routes that generator's place list through withPins(),
 * which adds the pins, made the way Maps makes its own places, so they are drawn by Maps among its own labels.
 *
 * Maps hides the generator whenever a route is drawn, in directions and in navigation. While pins can be drawn,
 * visible() keeps it shown and withPins() hands it only the pins: Maps' own places stay off the route, as Maps
 * intends.
 *
 * Other patch bundles may hook the same generator (for their own places and pins): the patch puts these hooks after
 * theirs, so what they hand on arrives here as Maps' list, and the pins are added last.
 */
public final class Pins {
    private Pins() {}

    private static WeakReference<Object> generator = new WeakReference<>(null);
    /** Our pins in the generator's list now: taken out before the next ones go in. */
    private static final Set<Object> ours = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Generators Maps wants hidden for a route, kept shown for the pins (weakly; generators keep identity). */
    private static final Set<Object> routeOnly = Collections.newSetFromMap(new WeakHashMap<>());
    /** Generators turned on now (weakly). */
    private static final Set<Object> generatorsOn = Collections.newSetFromMap(new WeakHashMap<>());
    /** Each generator's own places (the list without ours), to draw again once the route is gone. */
    private static final Map<Object, Object> mapsPlaces = new WeakHashMap<>();
    /** Pins handed to Maps since the start (the tests read it from the log). */
    private static volatile int drawn;
    private static volatile long lastDrawLog;

    /** From the generator's place setter: [places] (Maps') with the pins added -- only the pins while a route is drawn. */
    public static Object withPins(Object labels, Object places) {
        Hooks.used(Hooks.PINS);
        try {
            // Without the patch's stubs (a half-patched Maps), Maps' list goes on as it came.
            if (immutable(new ArrayList<>()) instanceof ArrayList) return places;
            generator = new WeakReference<>(labels);
            boolean route;
            synchronized (routeOnly) {
                route = routeOnly.contains(labels);
            }
            List<Object> maps = new ArrayList<>();
            synchronized (ours) {
                if (places instanceof Iterable) for (Object o : (Iterable<?>) places) if (!ours.contains(o)) maps.add(o);
                ours.clear();
            }
            synchronized (routeOnly) {
                mapsPlaces.put(labels, immutable(new ArrayList<>(maps)));
            }
            List<Object> out = route ? new ArrayList<>() : maps;
            if (route) {
                // Maps' own places go on a route; another bundle's pins (bearinmind's Waze alerts, cameras) stay.
                java.util.Set<?> theirs = WazeHost.theirPins();
                if (theirs != null) {
                    synchronized (theirs) {
                        for (Object o : maps) if (theirs.contains(o)) out.add(o);
                    }
                }
            }
            if (Trace.on()) Trace.event("maps asks for its places: " + maps.size() + " of Maps', route only: " + route);
            List<Object> pins = new ArrayList<>();
            // While NavPins draws them over the navigation map, Maps gets none of them: no pin shows twice (and none is
            // made for Maps only to be thrown away, each time Maps asks while it zooms along the drive).
            boolean overNav = NavPins.drawing();
            if (!overNav) {
                try {
                    BlitzerDe.pins(pins);
                } catch (Throwable t) {
                    BlitzerDe.log("pins: " + t);
                }
                try {
                    pins.addAll(WazeAlerts.mapItems());
                } catch (Throwable t) {
                    BlitzerDe.log("waze pins: " + t);
                }
            }
            synchronized (ours) {
                ours.addAll(pins);
            }
            out.addAll(pins);
            drawn = pins.size();
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastDrawLog > 30_000L) {
                lastDrawLog = now;
                BlitzerDe.log("pins: " + pins.size() + " drawn" + (route ? " on the route" : "") + ", " + maps.size() + " of Maps' places, "
                        + BlitzerDe.labelled() + " labelled by Maps");
            }
            return immutable(out);
        } catch (Throwable t) {
            BlitzerDe.log("pins: " + t);
            return places;
        }
    }

    /**
     * From the route visibility toggle, with its generator (null while it is not created): Maps [wanted] it shown,
     * or hidden for a route. Hidden only when no pin could be drawn on the route.
     */
    public static boolean visible(Object labels, boolean wanted) {
        Hooks.used(Hooks.PINS);
        if (Trace.on()) Trace.event("maps: places layer " + (wanted ? "on" : "off wanted (kept on for the pins: " + pinsOnRoute() + ")"));
        if (labels == null) return wanted;
        try {
            boolean changed;
            synchronized (routeOnly) {
                if (wanted) changed = routeOnly.remove(labels);
                else if (pinsOnRoute()) changed = routeOnly.add(labels);
                else {
                    routeOnly.remove(labels);    // hidden for real: it comes back with everything
                    return false;
                }
            }
            if (changed) {
                generator = new WeakReference<>(labels);
                refresh();
            }
            return true;
        } catch (Throwable t) {
            BlitzerDe.log("pins: " + t);
            return wanted;
        }
    }

    /** Whether a pin may be drawn on a route: Blitzer.de's or Waze's turned on for the map. */
    private static boolean pinsOnRoute() {
        return BlitzerDe.MAP || WazeAlerts.MAP;
    }

    /** From the generator's redraw: the list to draw again -- its own places, not a route's pins only. */
    public static Object placesFor(Object labels, Object current) {
        synchronized (routeOnly) {
            Object kept = mapsPlaces.get(labels);
            return kept != null ? kept : current;
        }
    }

    /** From the generator turning on or off, with the map: on, it draws the pins too. */
    public static void shown(Object labels, boolean on) {
        if (Trace.on()) Trace.event("maps: places generator " + (on ? "shown" : "hidden"));
        // Maps asks again and again while a route is drawn (kept on by visible()): draw only when it comes on.
        synchronized (routeOnly) {
            if (on ? !generatorsOn.add(labels) : !generatorsOn.remove(labels)) return;
        }
        if (!on) return;
        generator = new WeakReference<>(labels);
        refresh();
    }

    /**
     * From the generator's place filter: a place sheet (a search result, a list) wants only its own places labelled
     * ([only]). With Blitzer.de's pins on the map the filter stays off, so the pins stay on the map behind the sheet.
     */
    public static boolean filtered(boolean only) {
        boolean keep = only && BlitzerDe.ON && BlitzerDe.MAP;
        if (Trace.on()) Trace.event("maps: place sheet filter " + only + (keep ? " (kept off for the pins)" : ""));
        return keep ? false : only;
    }

    /**
     * From the generator's route style setter: while a route is shown Maps labels its places in a route style, in
     * which ours are left out when zoomed out. With Blitzer.de's pins on the map the normal style stays.
     */
    public static boolean routeStyle(boolean on) {
        boolean keep = on && BlitzerDe.ON && BlitzerDe.MAP;
        if (Trace.on()) Trace.event("maps: route style " + on + (keep ? " (kept normal for the pins)" : ""));
        return keep ? false : on;
    }

    /** How many of our pins Maps' visibility filter would have dropped and were kept (for the recording). */
    static volatile int keptFromFilter;
    private static volatile boolean keptLogged;

    /**
     * From Maps' visibility filter for its places: while navigating it strips each place down and drops what is
     * left without a reason to show -- all of Blitzer.de's pins, so they were gone once zoomed out. True for one of
     * ours (the filter then hands it on unchanged), false for everything else (Maps filters it as before).
     */
    public static boolean ours(Object item) {
        try {
            if (!BlitzerDe.ON || !BlitzerDe.MAP || !Gps.navigatingNow()) return false;
            if (!BlitzerDe.isPin(item)) return false;
            keptFromFilter++;
            if (!keptLogged && Trace.on()) {
                keptLogged = true;
                Trace.event("maps: visibility filter keeps the pins while navigating");
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * From the generator, in a list or navigation context, where Maps labels only places with a list or a star:
     * whether [item] is one of Blitzer.de's pins, which is labelled anyway.
     */
    public static boolean mine(Object item) {
        try {
            return BlitzerDe.ON && BlitzerDe.MAP && BlitzerDe.isPin(item);
        } catch (Throwable t) {
            return false;
        }
    }

    private static volatile int lastLabelTile = -1;

    /**
     * From Maps' label builder: the zoom of the map square a label is made for ([tile]) against the zoom from which
     * Maps gives its labels their full set of looks ([full]). While navigating, Maps draws the labels of squares
     * below that zoom (building outlines gone) no more -- the pins vanished when zooming out. With Blitzer.de's
     * pins on the map every label gets the full set then.
     */
    public static int labelTile(int tile, int full) {
        int z = tile;
        if (tile < full && BlitzerDe.ON && BlitzerDe.MAP && Gps.navigatingNow()) z = full;
        if (z != lastLabelTile) {
            lastLabelTile = z;
            if (Trace.on()) Trace.event("maps: labels for squares at zoom " + tile + " made as at " + z + " (full looks from " + full + ")");
        }
        return z;
    }

    /** From Maps' tile source, with each call: the map's camera (NavPins projects the pins with it). */
    public static void camera(Object camera) {
        NavPins.camera(camera);
    }

    /** Rewritten by the patch: the projection of the map's [camera] now (Maps' own, as it draws the map). */
    static Object projection(Object camera) {
        return null;
    }

    /**
     * Rewritten by the patch: where [lat],[lng] is on the map's surface by [projection], in its pixels, into [out]
     * (x, y); false when the point is behind the camera.
     */
    static boolean screen(Object projection, double lat, double lng, float[] out) {
        return false;
    }

    /** Rewritten by the patch: the projection's two sizes (width and height of the map's surface, in some order). */
    static void sizes(Object projection, int[] out) {}

    /** The tile zoom Maps' generator asked its places at last (for the recording). */
    static volatile int lastTileZoom = -1;

    /**
     * From the generator's tile source: the tile zoom it takes from its table ([table]) for the camera's [zoom].
     * While navigating with Blitzer.de's pins on the map, the camera's own zoom: Maps' tilted navigation map draws
     * the places of those tiles, and the table's (14 from zoom 16.9 down) were made but never drawn.
     */
    public static int tileZoom(int table, float zoom) {
        int z = table;
        if (BlitzerDe.ON && BlitzerDe.MAP && Gps.navigatingNow()) z = Math.max(0, Math.min(22, (int) zoom));
        if (z != lastTileZoom) {
            lastTileZoom = z;
            if (Trace.on()) Trace.event("maps: places asked per tile at zoom " + z + " (table " + table + ", camera " + zoom + ")");
        }
        return z;
    }

    /** Whether Maps' generator has been seen (the pins hook works in this Maps). */
    static boolean seen() {
        return generator.get() != null;
    }

    static int drawn() {
        return drawn;
    }

    /** Draws the pins again: after new data, a setting change, a new route. */
    static void refresh() {
        Object labels = generator.get();
        if (labels == null) return;
        // A route asked for and not in yet: the pins (Maps lays all of them out again) wait for it, at most 30 s.
        if (Steer.awaitingAnswer()) {
            main.removeCallbacks(LATER);
            main.postDelayed(LATER, 1000);
            return;
        }
        main.post(() -> {
            try {
                long t0 = android.os.SystemClock.uptimeMillis();
                redraw(labels);
                if (Trace.on()) Trace.event("pins handed to Maps: " + BlitzerDe.drawnNow() + " (" + (android.os.SystemClock.uptimeMillis() - t0) + " ms)");
            } catch (Throwable t) {
                BlitzerDe.log("pins: " + t);
            }
        });
    }

    private static final Runnable LATER = Pins::refresh;

    /** Rewritten by the patch: the generator draws its place list again (through withPins). */
    static void redraw(Object labels) {}

    /** Rewritten by the patch: Maps' own immutable list of [places]. */
    static Object immutable(List<Object> places) {
        return places;
    }

    /**
     * Rewritten by the patch: Maps' description of the list [id] -- [type] is its kind's name (FAVORITES,
     * CUSTOM, ...); a CUSTOM list with an [emoji] is drawn with it.
     */
    static Object listInfo(String id, String type, String name, String emoji) {
        return null;
    }

    /**
     * Rewritten by the patch: one of Maps' personal places at [lat],[lng] with feature id [high]:[low]
     * (0:0 for a bare spot), named [title]; [alias] Home, Work or a label, [list] a listInfo or null,
     * [starred] for Starred places.
     */
    static Object item(long high, long low, double lat, double lng, String title, String subtitle, int alias, Object list, boolean starred) {
        return null;
    }
}
