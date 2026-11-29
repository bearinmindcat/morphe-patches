package org.ungoogled.ui;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Speed and red light cameras from OpenStreetMap, the part of Waze people keep it for: a chime and
 * a note as a camera comes up ahead, and every camera as a pin on Maps' own map. With the Flock cameras
 * patch, the same for Flock and other license plate readers (ALPR), which DeFlock's volunteers map
 * into OpenStreetMap.
 *
 * Each is off until switched on in Customization, because it goes online: the cameras around you come
 * from an OpenStreetMap server (the Overpass API), in 0.25-degree squares -- about 25 km across: the
 * square you are in and, by the Camera download area setting, the ring of squares around it (none, one
 * -- the default, about 75 km across -- two or three). Speed cameras and plate readers are separate
 * requests, kept apart on the phone. Each square is kept for a week, so the server learns little more
 * than which squares you pass through, and the Proxy setting covers these requests too. The location
 * comes from Android's GPS while Maps is open or navigating; until GPS has a fix (indoors, just
 * opened), a fix another app asked for -- Maps' own, too -- or the phone's network location (only when
 * Maps' Location source is Android's, so no other location service is asked) decides where to
 * download and draw -- the alerts wait for GPS. A server that fails or hangs is passed over for a while, and a
 * failed download is tried again by itself: after 30 seconds, then 1, 2, 4 ... up to 30 minutes.
 *
 * A camera is "ahead" when it lies on the line you are driving along: within 60 m of it, in front,
 * and close enough for the speed -- 20 seconds away, at least 250 m and at most 1 km. Each camera
 * alerts once, then not again for five minutes.
 */
public final class SpeedCameras {
    private SpeedCameras() {}

    public static final String KEY_ON = "speed_cameras";
    public static final String KEY_MAP = "speed_cameras_map";
    /** Flock cameras: downloads and alerts, the pins, the chime and note. */
    public static final String KEY_FLOCK = "flock_cameras";
    public static final String KEY_FLOCK_MAP = "flock_cameras_map";
    public static final String KEY_FLOCK_ALERT = "flock_cameras_alert";
    /** Avoid Flock cameras: driving directions steered around them (Steer). */
    public static final String KEY_FLOCK_AVOID = "flock_cameras_avoid";
    /** Blitzer.de cameras (Atudo): downloads and alerts, the pins, and whether fixed cameras come too. */
    public static final String KEY_BLITZER = "blitzer_cameras";
    public static final String KEY_BLITZER_MAP = "blitzer_cameras_map";
    public static final String KEY_BLITZER_FIXED = "blitzer_cameras_fixed";
    /** Rings of squares around the one you are in: 0 = about 25 km across, 1 = about 75 km (default), 2, 3. */
    public static final String KEY_AREA = "speed_cameras_area";
    static final int AREA_DEFAULT = 1, AREA_MAX = 3;
    /** The Camera download area's choices, in ring order. */
    static final String[] AREA_LABELS = {
            "About 25 km (the square you are in)",
            "About 75 km (and the squares around it)",
            "About 125 km",
            "About 175 km",
    };

    static final int SPEED = 0, RED_LIGHT = 1, AVERAGE = 2, STOP = 3, PLATE = 4;
    /** Blitzer.de's own kinds: a mobile trap someone reported, a trailer (teilstationär), a police check. */
    static final int MOBILE = 5, SEMI = 6, CHECK = 7;

    /** Speed cameras: alerts and downloads; their pins on the map. */
    static volatile boolean ON, MAP;
    /** Flock cameras: downloads; their pins; their chime and note. */
    static volatile boolean FLOCK, FLOCK_MAP, FLOCK_ALERT, FLOCK_AVOID;
    /** Blitzer.de cameras: downloads and alerts; their pins; fixed cameras as well as mobile ones. */
    static volatile boolean BLITZER, BLITZER_MAP, BLITZER_FIXED;
    /** Rings of squares downloaded and drawn around the one you are in. */
    static volatile int RING = AREA_DEFAULT;

    /** Pins drawn at most, nearest first: plate readers run to thousands in a city. */
    private static final int MAX_CAMERA_PINS = 600, MAX_FLOCK_PINS = 1500, MAX_BLITZER_PINS = 800;
    /**
     * Blitzer.de's live map, the same request www.blitzer.de/karte makes (since October 2026; the old
     * cdn2.atudo.net servers are gone). Mobile traps come and go within hours, so a Blitzer.de square
     * is kept ten minutes, not a week. z=18 asks for single cameras; a cluster that still comes back
     * is asked for again in quarters.
     */
    private static final String BLITZER_API = "https://www.blitzer.de/karte/api/markers";
    private static final String BLITZER_REFERER = "https://www.blitzer.de/karte/";
    private static final String ATUDO_MOBILE = "0,1,2,3,4,5,6";
    private static final String ATUDO_FIXED = "ts,101,102,103,104,105,106,107,108,109,110,111,112,113,114,115,117";
    private static final long BLITZER_TTL = 10 * 60 * 1000L;

    private static final double TILE = 0.25;
    private static final long WEEK = 7L * 24 * 60 * 60 * 1000;
    /**
     * Public Overpass servers, tried in this order (passing over any that failed lately): the main
     * one, then its two machines by name -- the main name sends a request to either, and one of them
     * is often too busy (504) while the other answers -- then VK's and private.coffee's (which
     * overpass.kumi.systems also points at).
     */
    private static final String[] SERVERS = {
            "https://overpass-api.de/api/interpreter",
            "https://lz4.overpass-api.de/api/interpreter",
            "https://z.overpass-api.de/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
    };
    /** Per server: until when it is passed over, after a failure (System.currentTimeMillis()). */
    private static final long[] SERVER_RESTING = new long[SERVERS.length];
    /** Per server: its last failure was a wait that ran out -- connected, then nothing. */
    private static final boolean[] SERVER_HUNG = new boolean[SERVERS.length];
    /** A server that failed rests this long; one that answered nothing at all, longer. */
    private static final long REST_MS = 10 * 60 * 1000L, REST_HUNG_MS = 30 * 60 * 1000L;
    /** Rough fixes (network, other apps') are used while GPS has had nothing this long. */
    private static final long GPS_FRESH_NS = 60_000_000_000L;
    private static final String AGENT = "Ungoogled-Maps-speed-cameras/1.0";

    static final class Camera {
        final long id;
        final double lat, lng;
        final int kind;
        /** A speed camera's limit ("25 mph"), a plate reader's maker ("Flock Safety"); may be empty. */
        final String limit;

        Camera(long id, double lat, double lng, int kind, String limit) {
            this.id = id; this.lat = lat; this.lng = lng; this.kind = kind; this.limit = limit;
        }
    }

    /**
     * One kind of download: speed cameras or plate readers. Each has its own squares in memory and on
     * the phone, its own request and back-off, and its own thread -- a city's plate readers can take
     * the server minutes, and the speed cameras should not wait behind them.
     */
    private static final class Layer {
        final String name, dir;
        final boolean plates;
        /** Blitzer.de (Atudo) rather than OpenStreetMap; its squares go stale after [ttl]. */
        final boolean blitzer;
        final long ttl;
        /** When each square in [fresh] was loaded or downloaded (System.currentTimeMillis()). */
        final Map<Long, Long> freshAt = new ConcurrentHashMap<>();
        final Map<Long, List<Camera>> tiles = new ConcurrentHashMap<>();
        /** Squares loaded, or downloaded, under a week ago; others in [tiles] are older copies. */
        final Set<Long> fresh = Collections.newSetFromMap(new ConcurrentHashMap<>());
        volatile boolean busy;
        volatile long retryAt;
        /** The server being asked now, for the status line; null when none. */
        volatile String asking;
        /** Why the last download failed, shown in the status line (Blitzer.de only); null after a success. */
        volatile String lastError;
        int failures;
        final ExecutorService net;
        /** Tries again when [retryAt] comes, location or not. */
        final Runnable retry = () -> {
            Location l = last;
            if (l != null && on()) around(this, l.getLatitude(), l.getLongitude());
        };

        Layer(String name, String dir, boolean plates) {
            this(name, dir, plates, false, WEEK);
        }

        Layer(String name, String dir, boolean plates, boolean blitzer, long ttl) {
            this.name = name; this.dir = dir; this.plates = plates; this.blitzer = blitzer; this.ttl = ttl;
            this.net = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ua-" + dir);
                t.setDaemon(true);
                return t;
            });
        }

        boolean on() { return blitzer ? BLITZER : plates ? FLOCK : ON; }

        /** [key] is loaded and not yet stale. */
        boolean isFresh(long key) {
            if (!fresh.contains(key)) return false;
            if (ttl >= WEEK) return true;
            Long at = freshAt.get(key);
            return at != null && System.currentTimeMillis() - at < ttl;
        }

        void markFresh(long key, long at) {
            fresh.add(key);
            freshAt.put(key, at);
        }
    }

    private static final Layer CAMERAS = new Layer("speed cameras", "speed_cameras", false);
    private static final Layer FLOCKS = new Layer("flock cameras", "flock_cameras", true);
    private static final Layer BLITZERS = new Layer("blitzer.de cameras", "blitzer_cameras", false, true, BLITZER_TTL);
    private static final Layer[] LAYERS = {CAMERAS, FLOCKS, BLITZERS};

    private static final Map<Long, Long> alerted = new HashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile Location last;
    private static Location previous;
    private static boolean navigating, listening, tracking;
    private static int resumed;

    // ---- settings ----------------------------------------------------------------------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return Shapes.speedCamerasPatched() && prefs(c).getBoolean(KEY_ON, false);
    }

    public static boolean onMap(Context c) {
        return prefs(c).getBoolean(KEY_MAP, true);
    }

    public static boolean flockEnabled(Context c) {
        return Shapes.flockCamerasPatched() && prefs(c).getBoolean(KEY_FLOCK, false);
    }

    public static boolean flockOnMap(Context c) {
        return prefs(c).getBoolean(KEY_FLOCK_MAP, true);
    }

    public static boolean flockAlert(Context c) {
        return prefs(c).getBoolean(KEY_FLOCK_ALERT, true);
    }

    public static boolean flockAvoid(Context c) {
        return Shapes.flockAvoidPatched() && prefs(c).getBoolean(KEY_FLOCK_AVOID, false);
    }

    public static void setFlockAvoid(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_FLOCK_AVOID, on).commit();
        changedSettings(c);
    }

    public static boolean blitzerEnabled(Context c) {
        return Shapes.blitzerCamerasPatched() && prefs(c).getBoolean(KEY_BLITZER, false);
    }

    public static boolean blitzerOnMap(Context c) {
        return prefs(c).getBoolean(KEY_BLITZER_MAP, true);
    }

    public static boolean blitzerFixed(Context c) {
        return prefs(c).getBoolean(KEY_BLITZER_FIXED, true);
    }

    public static void setBlitzerEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BLITZER, on).commit();
        changedSettings(c);
    }

    public static void setBlitzerOnMap(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BLITZER_MAP, on).commit();
        changedSettings(c);
    }

    /** Fixed cameras too, or mobile ones only: what is kept no longer matches, so it is fetched again. */
    public static void setBlitzerFixed(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BLITZER_FIXED, on).commit();
        BLITZERS.fresh.clear();
        BLITZERS.freshAt.clear();
        BLITZERS.tiles.clear();
        File dir = new File(c.getFilesDir(), BLITZERS.dir);
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        changedSettings(c);
    }

    public static int area(Context c) {
        int ring = prefs(c).getInt(KEY_AREA, AREA_DEFAULT);
        return Math.max(0, Math.min(AREA_MAX, ring));
    }

    public static void setArea(Context c, int ring) {
        prefs(c).edit().putInt(KEY_AREA, Math.max(0, Math.min(AREA_MAX, ring))).commit();
        changedSettings(c);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ON, on).commit();
        changedSettings(c);
    }

    public static void setOnMap(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_MAP, on).commit();
        changedSettings(c);
    }

    public static void setFlockEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_FLOCK, on).commit();
        changedSettings(c);
    }

    public static void setFlockOnMap(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_FLOCK_MAP, on).commit();
        changedSettings(c);
    }

    public static void setFlockAlert(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_FLOCK_ALERT, on).commit();
        changedSettings(c);
    }

    /** After a change in Customization: re-reads the settings, fetches what is now wanted, redraws. */
    private static void changedSettings(Context c) {
        refresh(c);
        Location l = last;
        if (l != null) MAIN.post(() -> around(l.getLatitude(), l.getLongitude()));
        SavedOnMap.refresh();
    }

    /** Downloads or alerts of either kind: the GPS listener is needed. */
    private static boolean active() {
        return ON || FLOCK || BLITZER;
    }

    /** At every Activity attach and after a change in Customization: re-reads the settings. */
    static void refresh(Context c) {
        ON = enabled(c);
        MAP = ON && onMap(c);
        FLOCK = flockEnabled(c);
        FLOCK_MAP = FLOCK && flockOnMap(c);
        FLOCK_ALERT = FLOCK && flockAlert(c);
        FLOCK_AVOID = FLOCK && flockAvoid(c);
        BLITZER = blitzerEnabled(c);
        BLITZER_MAP = BLITZER && blitzerOnMap(c);
        BLITZER_FIXED = blitzerFixed(c);
        RING = area(c);
        Context app = c.getApplicationContext();
        if (!tracking && app instanceof Application) {
            tracking = true;
            ((Application) app).registerActivityLifecycleCallbacks(new Lifecycle());
        }
        if (active()) Ahead.track(app);
        MAIN.post(SpeedCameras::listen);
    }

    /** The last GPS fix (for Steer: which pass-through points are still ahead). */
    static Location lastLocation() {
        return last;
    }

    /** Whether guidance is running (for Steer: no second ask for directions while navigating). */
    static boolean navigatingNow() {
        return navigating;
    }

    /** From the navigation camera hook: about once a second while guidance runs, false when it ends. */
    static void navigating(boolean on) {
        if (navigating == on) return;
        MAIN.post(() -> {
            navigating = on;
            listen();
            if (Shapes.flockAvoidPatched()) Steer.navigation(on);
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

    /** GPS (and the rough sources) on while switched on and Maps is open or navigating; off otherwise. Main thread. */
    private static void listen() {
        Context c = Shapes.appContext();
        if (c == null) return;
        boolean want = active() && (resumed > 0 || navigating);
        if (want == listening) return;
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            if (want) {
                if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, GPS, Looper.getMainLooper());
                List<String> providers = lm.getAllProviders();
                // Android's network location only when Maps itself asks it (Location source: Android):
                // with Google's or microG's chosen, it may be served by the other one.
                List<String> rough = new ArrayList<>();
                rough.add(LocationManager.PASSIVE_PROVIDER);
                if (!Shapes.playLocation()) rough.add(LocationManager.NETWORK_PROVIDER);
                for (String p : rough) {
                    if (!providers.contains(p)) continue;
                    try {
                        lm.requestLocationUpdates(p, 10_000L, 100f, ROUGH, Looper.getMainLooper());
                    } catch (Throwable t) {
                        android.util.Log.w("UA", "speed cameras: " + p + " location", t);
                    }
                }
                // To begin with, the newest fix any source still has.
                Location known = null;
                for (String p : providers) {
                    Location k = lm.getLastKnownLocation(p);
                    if (k != null && (known == null || k.getElapsedRealtimeNanos() > known.getElapsedRealtimeNanos())) known = k;
                }
                if (known != null) {
                    if (LocationManager.GPS_PROVIDER.equals(known.getProvider())) located(known);
                    else roughly(known);
                }
            } else {
                lm.removeUpdates(GPS);
                lm.removeUpdates(ROUGH);
                previous = null;
            }
            listening = want;
        } catch (Throwable t) {
            android.util.Log.w("UA", "speed cameras: location", t);
        }
    }

    private static void located(Location l) {
        moved(l);
        try {
            alert(l);
        } catch (Throwable t) {
            android.util.Log.w("UA", "speed cameras: alert", t);
        }
    }

    /** A fix from a rough source: used for where to download and draw while GPS has none. No alerts. */
    private static void roughly(Location l) {
        if (l == null || LocationManager.GPS_PROVIDER.equals(l.getProvider())) return;   // GPS's own come to GPS
        Location g = last;
        if (g != null && LocationManager.GPS_PROVIDER.equals(g.getProvider())
                && android.os.SystemClock.elapsedRealtimeNanos() - g.getElapsedRealtimeNanos() < GPS_FRESH_NS) return;
        if (g == null) android.util.Log.i("UA", "speed cameras: location from " + l.getProvider() + " until GPS has one");
        moved(l);
    }

    /** [l] is where we are now: download around it, and redraw once in a new square. */
    private static void moved(Location l) {
        Location before = last;
        last = l;
        around(l.getLatitude(), l.getLongitude());
        if (before == null || tile(before.getLatitude(), before.getLongitude()) != tile(l.getLatitude(), l.getLongitude())) {
            if (MAP || FLOCK_MAP || BLITZER_MAP) SavedOnMap.refresh();
        }
    }

    // ---- alerts ------------------------------------------------------------------------

    private static void alert(Location l) {
        if (!ON && !FLOCK_ALERT && !BLITZER) return;
        // Speed and heading: the fix's own while it reports moving, else worked out from the last fix
        // 8 m or more away -- some receivers, and the emulator, report 0 for both. A bearing is used
        // only when it claims to be good to 20 degrees; the emulator's is 0 (north) give or take 30.
        float speed = l.hasSpeed() ? l.getSpeed() : 0f;
        boolean bearingGood = l.hasBearing() && speed >= 2f
                && (!l.hasBearingAccuracy() || l.getBearingAccuracyDegrees() <= 20f);
        float heading = bearingGood ? l.getBearing() : Float.NaN;
        if (previous == null) {
            previous = l;
        } else {
            float moved = previous.distanceTo(l);
            if (moved >= 8f) {
                long dt = l.getElapsedRealtimeNanos() - previous.getElapsedRealtimeNanos();
                if (speed < 0.5f && dt > 0) speed = moved / (dt / 1e9f);
                if (Float.isNaN(heading)) heading = previous.bearingTo(l);
                previous = l;
            }
        }
        if (speed < 4f || Float.isNaN(heading)) return;   // about 9 mph: walking, or stopped at the lights

        double reach = Math.max(250.0, Math.min(1000.0, speed * 20.0));
        Camera best = null;
        double bestDistance = Double.MAX_VALUE;
        float[] result = new float[2];
        for (Camera cam : alertable(l.getLatitude(), l.getLongitude())) {
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), cam.lat, cam.lng, result);
            double d = result[0];
            if (d > reach) continue;
            double off = Math.abs(((result[1] - heading) % 360 + 540) % 360 - 180);
            if (off > 80) continue;                                  // behind, or off to the side
            if (d * Math.sin(Math.toRadians(off)) > 60) continue;    // not on the line we are driving
            if (d < bestDistance) {
                best = cam;
                bestDistance = d;
            }
        }
        if (best == null) {
            Ahead.none(Ahead.CAMERAS);
            return;
        }
        Ahead.report(Ahead.CAMERAS, emoji(best.kind), label(best), bestDistance);
        long now = android.os.SystemClock.elapsedRealtime();
        Long at = alerted.get(best.id);
        if (at != null && now - at < 5 * 60 * 1000L) return;
        if (alerted.size() > 200) alerted.values().removeIf(t -> now - t > 5 * 60 * 1000L);
        // The camera, and any other mapped within 50 m of it: the same camera drawn twice, or a pair
        // at one junction, chime once.
        for (Camera cam : alertable(best.lat, best.lng)) {
            Location.distanceBetween(best.lat, best.lng, cam.lat, cam.lng, result);
            if (result[0] <= 50) alerted.put(cam.id, now);
        }
        android.util.Log.i("UA", "camera ahead: " + label(best) + ", " + Math.round(bestDistance) + " m");
        Chime.camera();
        Context c = Shapes.appContext();
        if (c != null) Toast.makeText(c, emoji(best.kind) + " " + label(best) + " ahead", Toast.LENGTH_LONG).show();
    }

    /** The cameras around [lat],[lng] that may alert: speed cameras when on, plate readers when their alert is. */
    private static List<Camera> alertable(double lat, double lng) {
        List<Camera> out = new ArrayList<>();
        if (ON) out.addAll(near(CAMERAS, lat, lng, 1));
        if (FLOCK_ALERT) out.addAll(near(FLOCKS, lat, lng, 1));
        if (BLITZER) out.addAll(near(BLITZERS, lat, lng, 1));
        return out;
    }

    /** "Speed camera · 25 mph", "Red light camera", "Flock camera", "License plate reader · Genetec", ... */
    static String label(Camera c) {
        if (c.kind == PLATE) {
            String maker = c.limit == null ? "" : c.limit.trim();
            if (maker.toLowerCase(Locale.ROOT).startsWith("flock")) return "Flock camera";
            boolean known = !maker.isEmpty() && !maker.equalsIgnoreCase("unknown");
            return known ? "License plate reader · " + maker : "License plate reader";
        }
        String what;
        switch (c.kind) {
            case RED_LIGHT: what = "Red light camera"; break;
            case AVERAGE: what = "Average speed camera"; break;
            case STOP: what = "Stop sign camera"; break;
            case MOBILE: what = "Mobile speed trap"; break;
            case SEMI: what = "Speed camera trailer"; break;
            case CHECK: what = "Police check"; break;
            default: what = "Speed camera";
        }
        return c.limit == null || c.limit.isEmpty() ? what : what + " · " + c.limit;
    }

    /** The name of a kind's list on the map. */
    private static String listName(int kind) {
        if (kind == PLATE) return "Flock cameras";
        return label(new Camera(0, 0, 0, kind, null)) + "s";
    }

    static String emoji(int kind) {
        switch (kind) {
            case RED_LIGHT: return "\uD83D\uDEA6";   // vertical traffic light
            case STOP: return "\uD83D\uDED1";        // stop sign
            case PLATE: return "\uD83D\uDCF9";       // video camera
            case MOBILE: case SEMI: return "\uD83D\uDE93";   // police car
            case CHECK: return "\uD83D\uDC6E";      // police officer
            default: return "\uD83D\uDCF7";          // camera
        }
    }

    // ---- the map -----------------------------------------------------------------------

    /** For SavedOnMap: the cameras around the last location, nearest first, as Maps' personal places. */
    static List<Object> mapItems() {
        List<Object> out = new ArrayList<>();
        Location l = last;
        if (l == null) return out;
        Map<Integer, Object> lists = new HashMap<>();
        if (MAP) pins(out, lists, CAMERAS, l, MAX_CAMERA_PINS);
        if (FLOCK_MAP) pins(out, lists, FLOCKS, l, MAX_FLOCK_PINS);
        if (BLITZER_MAP) pins(out, lists, BLITZERS, l, MAX_BLITZER_PINS);
        return out;
    }

    private static void pins(List<Object> out, Map<Integer, Object> lists, Layer layer, Location l, int max) {
        List<Camera> cams = new ArrayList<>(near(layer, l.getLatitude(), l.getLongitude(), RING));
        final double lat = l.getLatitude(), lng = l.getLongitude();
        Collections.sort(cams, (a, b) -> Double.compare(sq(a, lat, lng), sq(b, lat, lng)));
        int added = 0;
        for (Camera cam : cams) {
            if (added >= max) break;
            int listKey = layer.blitzer ? 100 + cam.kind : cam.kind;
            Object list = lists.get(listKey);
            if (list == null && !lists.containsKey(listKey)) {
                list = layer.blitzer
                        ? SavedOnMap.listInfo("ungoogled:blitzer:" + cam.kind, "CUSTOM", "Blitzer.de · " + listName(cam.kind), emoji(cam.kind))
                        : SavedOnMap.listInfo("ungoogled:cameras:" + cam.kind, "CUSTOM", listName(cam.kind), emoji(cam.kind));
                lists.put(listKey, list);
            }
            String name = label(cam);
            Object item = SavedOnMap.item(0, 0, cam.lat, cam.lng, name, name, 0, list, false);
            if (item != null) {
                out.add(item);
                added++;
            }
        }
    }

    private static double sq(Camera c, double lat, double lng) {
        double dy = c.lat - lat, dx = (c.lng - lng) * Math.cos(Math.toRadians(lat));
        return dx * dx + dy * dy;
    }

    // ---- the cameras, a square at a time -------------------------------------------------

    private static long tile(double lat, double lng) {
        long ty = (long) Math.floor((lat + 90) / TILE), tx = (long) Math.floor((lng + 180) / TILE);
        return ty << 32 | tx;
    }

    /** [layer]'s cameras of the square at [lat],[lng] and [ring] rings of squares around it, as far as they are loaded. */
    private static List<Camera> near(Layer layer, double lat, double lng, int ring) {
        List<Camera> out = new ArrayList<>();
        long center = tile(lat, lng), ty = center >>> 32, tx = center & 0xffffffffL;
        for (long y = ty - ring; y <= ty + ring; y++) {
            for (long x = tx - ring; x <= tx + ring; x++) {
                List<Camera> t = layer.tiles.get(y << 32 | x);
                if (t != null) out.addAll(t);
            }
        }
        return out;
    }

    /**
     * For Steer, on its own thread: the Flock cameras in every square within about 300 m of the route
     * [latLng] (lat, lng, lat, lng, ...), loading or downloading the squares first -- in blocks of up to
     * 4 x 4 squares, so a long route is never one huge request. Null when Flock cameras are off.
     */
    static List<Camera> flocksAlong(double[] latLng) throws Exception {
        if (!FLOCK) return null;
        java.util.Set<Long> keys = new java.util.HashSet<>();
        for (int i = 0; i + 1 < latLng.length; i += 2) {
            for (double dy = -0.003; dy <= 0.0031; dy += 0.003) {
                for (double dx = -0.004; dx <= 0.0041; dx += 0.004) keys.add(tile(latLng[i] + dy, latLng[i + 1] + dx));
            }
        }
        Map<Long, List<Long>> blocks = new HashMap<>();
        for (long key : keys) {
            if (FLOCKS.fresh.contains(key)) continue;
            long block = ((key >>> 32) / 4) << 32 | ((key & 0xffffffffL) / 4);
            List<Long> b = blocks.get(block);
            if (b == null) blocks.put(block, b = new ArrayList<>());
            b.add(key);
        }
        for (List<Long> block : blocks.values()) {
            FLOCKS.net.submit(() -> {
                fill(FLOCKS, block);
                return null;
            }).get(300, java.util.concurrent.TimeUnit.SECONDS);
        }
        List<Camera> out = new ArrayList<>();
        for (long key : keys) {
            List<Camera> t = FLOCKS.tiles.get(key);
            if (t != null) out.addAll(t);
        }
        return out;
    }

    /** Each switched-on layer: its squares around [lat],[lng]. */
    private static void around(double lat, double lng) {
        for (Layer layer : LAYERS) if (layer.on()) around(layer, lat, lng);
    }

    /**
     * Loads, or downloads, [layer]'s square at [lat],[lng] and the Camera download area's rings around it
     * (at least one, the squares the alerts look into): those kept on the phone from the phone, the rest in
     * one request for the rectangle around them -- nine requests at once got the app rate-limited. After a
     * failed request the next waits 30 seconds, then 1, 2, 4 ... up to 30 minutes (see fill).
     */
    private static void around(Layer layer, double lat, double lng) {
        long center = tile(lat, lng), ty = center >>> 32, tx = center & 0xffffffffL;
        List<Long> missing = new ArrayList<>();
        int ring = Math.max(1, RING);   // the alerts look one square ahead in every direction
        for (long y = ty - ring; y <= ty + ring; y++) {
            for (long x = tx - ring; x <= tx + ring; x++) {
                long key = y << 32 | x;
                if (!layer.isFresh(key)) missing.add(key);
            }
        }
        if (missing.isEmpty() || layer.busy) return;
        layer.busy = true;
        layer.net.execute(() -> {
            try {
                fill(layer, missing);
            } catch (Throwable t) {
                android.util.Log.w("UA", layer.name, t);
            } finally {
                layer.busy = false;
            }
        });
    }

    private static File file(Context c, Layer layer, long key) {
        File dir = new File(c.getFilesDir(), layer.dir);
        dir.mkdirs();
        return new File(dir, (key >>> 32) + "_" + (key & 0xffffffffL) + ".json");
    }

    /** [layer]'s network thread: [keys] from the phone when under a week old, else from the server. */
    private static void fill(Layer layer, List<Long> keys) throws Exception {
        Context c = Shapes.appContext();
        if (c == null || !layer.on()) return;
        List<Long> remaining = new ArrayList<>();
        for (long key : keys) {
            File f = file(c, layer, key);
            if (f.isFile() && System.currentTimeMillis() - f.lastModified() < layer.ttl && keep(layer, key, f)) layer.markFresh(key, f.lastModified());
            else remaining.add(key);
        }
        if (remaining.isEmpty() || System.currentTimeMillis() < layer.retryAt) {
            // An old copy is still better than none, until the server answers.
            for (long key : remaining) if (!layer.tiles.containsKey(key) && file(c, layer, key).isFile()) keep(layer, key, file(c, layer, key));
            changed();
            return;
        }
        long y0 = Long.MAX_VALUE, y1 = Long.MIN_VALUE, x0 = Long.MAX_VALUE, x1 = Long.MIN_VALUE;
        for (long key : remaining) {
            y0 = Math.min(y0, key >>> 32); y1 = Math.max(y1, key >>> 32);
            x0 = Math.min(x0, key & 0xffffffffL); x1 = Math.max(x1, key & 0xffffffffL);
        }
        if (layer.blitzer) {
            fillBlitzer(c, layer, remaining, y0, y1, x0, x1);
            return;
        }
        double s = y0 * TILE - 90, n = (y1 + 1) * TILE - 90, w = x0 * TILE - 180, e = (x1 + 1) * TILE - 180;
        for (int k : serverOrder()) {
            String server = SERVERS[k];
            layer.asking = host(server);
            try {
                JSONObject root = new JSONObject(layer.plates
                        ? post(server, plateQuery(s, w, n, e), 240000)
                        : post(server, query(s, w, n, e), 75000));
                // A query the server stopped (time or memory) still answers 200, with what it had so far
                // and a remark: that is not the whole square, so it is not kept.
                String remark = root.optString("remark", "");
                if (remark.contains("error")) throw new java.io.IOException(remark);
                List<Camera> cams = layer.plates ? parsePlates(root) : parse(root);
                Map<Long, JSONArray> saved = new HashMap<>();
                Map<Long, List<Camera>> split = new HashMap<>();
                for (long y = y0; y <= y1; y++) {
                    for (long x = x0; x <= x1; x++) {
                        saved.put(y << 32 | x, new JSONArray());
                        split.put(y << 32 | x, new ArrayList<>());
                    }
                }
                for (Camera cam : cams) {
                    long key = tile(cam.lat, cam.lng);
                    if (!split.containsKey(key)) continue;
                    split.get(key).add(cam);
                    saved.get(key).put(new JSONArray().put(cam.id).put(cam.lat).put(cam.lng).put(cam.kind).put(cam.limit == null ? "" : cam.limit));
                }
                for (Map.Entry<Long, JSONArray> t : saved.entrySet()) {
                    try (OutputStream out = new FileOutputStream(file(c, layer, t.getKey()))) {
                        out.write(t.getValue().toString().getBytes(StandardCharsets.UTF_8));
                    }
                    layer.tiles.put(t.getKey(), Collections.unmodifiableList(split.get(t.getKey())));
                    layer.markFresh(t.getKey(), System.currentTimeMillis());
                }
                layer.failures = 0;
                layer.retryAt = 0;
                layer.asking = null;
                synchronized (SERVER_RESTING) {
                    SERVER_RESTING[k] = 0;
                    SERVER_HUNG[k] = false;
                }
                android.util.Log.i("UA", layer.name + ": " + cams.size() + " in " + saved.size() + " squares from " + server);
                changed();
                return;
            } catch (Throwable t) {
                // Passed over for a while: 30 minutes when it took the whole wait and said nothing.
                boolean hung = t instanceof java.net.SocketTimeoutException;
                synchronized (SERVER_RESTING) {
                    SERVER_RESTING[k] = System.currentTimeMillis() + (hung ? REST_HUNG_MS : REST_MS);
                    SERVER_HUNG[k] = hung;
                }
                android.util.Log.w("UA", layer.name + ": " + server + " " + t);
            }
        }
        layer.asking = null;
        layer.failures = Math.min(layer.failures + 1, 7);
        // 30 s, 1, 2, 4, 8, 16, then 30 minutes; tried by itself then, not only at the next fix.
        long wait = Math.min(30 * 60 * 1000L, 30_000L << (layer.failures - 1));
        layer.retryAt = System.currentTimeMillis() + wait;
        MAIN.removeCallbacks(layer.retry);
        MAIN.postDelayed(layer.retry, wait + 1000L);
        for (long key : remaining) if (!layer.tiles.containsKey(key) && file(c, layer, key).isFile()) keep(layer, key, file(c, layer, key));
        changed();
    }

    /**
     * The servers to ask, in order: those not resting. If every one is, those that answered with an
     * error (busy servers often answer the next time), the soonest back first; one that answered
     * nothing at all only when every server did -- each costs the whole wait again.
     */
    private static List<Integer> serverOrder() {
        long now = System.currentTimeMillis();
        List<Integer> out = new ArrayList<>();
        synchronized (SERVER_RESTING) {
            for (int k = 0; k < SERVERS.length; k++) if (SERVER_RESTING[k] <= now) out.add(k);
            if (out.isEmpty()) {
                for (int k = 0; k < SERVERS.length; k++) if (!SERVER_HUNG[k]) out.add(k);
                if (out.isEmpty()) for (int k = 0; k < SERVERS.length; k++) out.add(k);
                Collections.sort(out, (a, b) -> Long.compare(SERVER_RESTING[a], SERVER_RESTING[b]));
            }
        }
        return out;
    }

    private static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Throwable t) {
            return url;
        }
    }

    // ---- what is going on, for Customization -----------------------------------------------

    /** One line on speed cameras ([plates] false) or Flock cameras: how many, or what they wait for. */
    static String status(boolean plates) {
        return status(plates ? FLOCKS : CAMERAS);
    }

    /** The same line for Blitzer.de's cameras. */
    static String blitzerStatus() {
        return status(BLITZERS);
    }

    private static String status(Layer layer) {
        if (!layer.on()) return "Off";
        Location l = last;
        if (l == null) return "Waiting for your location";
        long center = tile(l.getLatitude(), l.getLongitude()), ty = center >>> 32, tx = center & 0xffffffffL;
        int ring = RING, missing = 0;
        for (long y = ty - ring; y <= ty + ring; y++) {
            for (long x = tx - ring; x <= tx + ring; x++) if (!layer.isFresh(y << 32 | x)) missing++;
        }
        int n = near(layer, l.getLatitude(), l.getLongitude(), ring).size();
        String count = n == 1 ? "1 camera" : n + " cameras";
        String asking = layer.asking;
        if (asking != null) return count + " so far, downloading from " + asking;
        if (missing == 0) return count + " around you";
        long wait = layer.retryAt - System.currentTimeMillis();
        if (wait > 0) {
            long s = (wait + 999) / 1000;
            String in = s < 60 ? s + " seconds" : (s + 59) / 60 + " minutes";
            String why = layer.lastError != null ? " (" + layer.lastError + ")" : "";
            return count + " so far. The server did not answer" + why + "; trying again in " + in + ", or tap to try now";
        }
        return count + " so far, downloading";
    }

    /**
     * Tapped in Customization: every switched-on layer downloads now, from every server that answered
     * last time, even with an error; one that answered nothing still rests (each costs the whole wait).
     */
    static void retryNow() {
        synchronized (SERVER_RESTING) {
            for (int k = 0; k < SERVERS.length; k++) if (!SERVER_HUNG[k]) SERVER_RESTING[k] = 0;
        }
        for (Layer layer : LAYERS) {
            if (!layer.on() || layer.busy) continue;
            layer.retryAt = 0;
            MAIN.removeCallbacks(layer.retry);
            MAIN.post(layer.retry);
        }
    }

    /** Puts [layer]'s square saved in [f] in memory; false when it cannot be read. */
    private static boolean keep(Layer layer, long key, File f) {
        try {
            layer.tiles.put(key, read(new JSONArray(text(new FileInputStream(f)))));
            return true;
        } catch (Throwable t) {
            f.delete();
            return false;
        }
    }

    private static void changed() {
        if (MAP || FLOCK_MAP || BLITZER_MAP) SavedOnMap.refresh();
    }

    private static List<Camera> read(JSONArray saved) throws Exception {
        List<Camera> out = new ArrayList<>(saved.length());
        for (int i = 0; i < saved.length(); i++) {
            JSONArray a = saved.getJSONArray(i);
            out.add(new Camera(a.getLong(0), a.getDouble(1), a.getDouble(2), a.getInt(3), a.optString(4, "")));
        }
        return Collections.unmodifiableList(out);
    }

    private static String bbox(double s, double w, double n, double e) {
        return String.format(Locale.ROOT, "%.5f,%.5f,%.5f,%.5f", s, w, n, e);
    }

    /** Cameras as nodes, and enforcement relations (red light, average speed, ...) by their device node. */
    static String query(double s, double w, double n, double e) {
        String bbox = bbox(s, w, n, e);
        return "[out:json][timeout:60];"
                + "node[\"highway\"=\"speed_camera\"](" + bbox + ")->.c;"
                + "relation[\"type\"=\"enforcement\"](" + bbox + ")->.r;"
                + "node(r.r:\"device\")->.d;"
                + "(.c;.r;.d;);out body qt;";
    }

    /**
     * License plate readers, the way DeFlock maps them (surveillance:type=ALPR), each cut down to its
     * position and maker on the server: a city's run to thousands, with a dozen tags apiece.
     */
    static String plateQuery(double s, double w, double n, double e) {
        return "[out:json][timeout:90];"
                + "node[\"surveillance:type\"=\"ALPR\"](" + bbox(s, w, n, e) + ");"
                + "convert r ::id=id(),::geom=geom(),m=t[\"manufacturer\"];"
                + "out geom qt;";
    }

    static List<Camera> parsePlates(JSONObject root) throws Exception {
        JSONArray els = root.getJSONArray("elements");
        List<Camera> out = new ArrayList<>(els.length());
        for (int i = 0; i < els.length(); i++) {
            JSONObject el = els.getJSONObject(i);
            JSONObject geom = el.optJSONObject("geometry");
            JSONArray at = geom == null ? null : geom.optJSONArray("coordinates");
            if (at == null || at.length() < 2) continue;
            JSONObject tags = el.optJSONObject("tags");
            out.add(new Camera(el.getLong("id"), at.getDouble(1), at.getDouble(0), PLATE, tags == null ? "" : tags.optString("m", "")));
        }
        return Collections.unmodifiableList(out);
    }

    static List<Camera> parse(JSONObject root) throws Exception {
        JSONArray els = root.getJSONArray("elements");
        Map<Long, double[]> where = new HashMap<>();
        Map<Long, Camera> cams = new HashMap<>();
        List<JSONObject> relations = new ArrayList<>();
        for (int i = 0; i < els.length(); i++) {
            JSONObject el = els.getJSONObject(i);
            if ("node".equals(el.optString("type"))) {
                long id = el.getLong("id");
                double lat = el.getDouble("lat"), lng = el.getDouble("lon");
                where.put(id, new double[]{lat, lng});
                JSONObject tags = el.optJSONObject("tags");
                if (tags != null && "speed_camera".equals(tags.optString("highway"))) {
                    cams.put(id, new Camera(id, lat, lng, SPEED, limit(tags.optString("maxspeed"))));
                }
            } else if ("relation".equals(el.optString("type"))) {
                relations.add(el);
            }
        }
        for (JSONObject rel : relations) {
            JSONObject tags = rel.optJSONObject("tags");
            if (tags == null) continue;
            int kind;
            switch (tags.optString("enforcement")) {
                case "maxspeed": case "mindistance": kind = SPEED; break;
                case "average_speed": kind = AVERAGE; break;
                case "traffic_signals": kind = RED_LIGHT; break;
                case "stop": kind = STOP; break;
                default: continue;
            }
            JSONArray members = rel.optJSONArray("members");
            if (members == null) continue;
            for (int i = 0; i < members.length(); i++) {
                JSONObject m = members.getJSONObject(i);
                if (!"node".equals(m.optString("type")) || !"device".equals(m.optString("role"))) continue;
                long id = m.getLong("ref");
                double[] p = where.get(id);
                if (p == null) continue;
                String limit = limit(tags.optString("maxspeed"));
                Camera node = cams.get(id);
                if (limit.isEmpty() && node != null) limit = node.limit;
                cams.put(id, new Camera(id, p[0], p[1], kind, limit));
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(cams.values()));
    }

    /** OpenStreetMap's maxspeed as shown: "25 mph" stays, a bare "50" is km/h. */
    private static String limit(String maxspeed) {
        if (maxspeed == null) return "";
        String v = maxspeed.trim();
        if (v.matches("\\d+")) return v + " km/h";
        return v.matches("\\d+ ?(mph|km/h|knots)") ? v : "";
    }

    private static String post(String server, String query, int readTimeoutMs) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(server).openConnection();
        try {
            http.setConnectTimeout(15000);
            http.setReadTimeout(readTimeoutMs);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("User-Agent", AGENT);
            http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream out = http.getOutputStream()) {
                out.write(("data=" + URLEncoder.encode(query, "UTF-8")).getBytes(StandardCharsets.UTF_8));
            }
            int code = http.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            return text(http.getInputStream());
        } finally {
            http.disconnect();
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

    // ---- Blitzer.de (Atudo) ------------------------------------------------------------

    /**
     * [layer]'s network thread: the Blitzer.de cameras of the rectangle of squares [y0]..[y1] x [x0]..[x1],
     * in blocks of up to 4 x 4 squares (about 1 degree), one GET each. A failure backs off the same way
     * as the OpenStreetMap downloads: 30 seconds, then 1, 2, 4 ... up to 30 minutes.
     */
    private static void fillBlitzer(Context c, Layer layer, List<Long> remaining, long y0, long y1, long x0, long x1) {
        layer.asking = host(BLITZER_API);
        String types = BLITZER_FIXED ? ATUDO_MOBILE + "," + ATUDO_FIXED : ATUDO_MOBILE;
        int total = 0;
        try {
            for (long by = y0; by <= y1; by += 2) {
                for (long bx = x0; bx <= x1; bx += 2) {
                    long ey = Math.min(y1, by + 1), ex = Math.min(x1, bx + 1);
                    double s = by * TILE - 90, n = (ey + 1) * TILE - 90, w = bx * TILE - 180, e = (ex + 1) * TILE - 180;
                    List<Camera> cams = new ArrayList<>();
                    askBlitzer(layer, types, s, w, n, e, 0, cams);
                    total += cams.size();
                    Map<Long, JSONArray> saved = new HashMap<>();
                    Map<Long, List<Camera>> split = new HashMap<>();
                    for (long y = by; y <= ey; y++) {
                        for (long x = bx; x <= ex; x++) {
                            saved.put(y << 32 | x, new JSONArray());
                            split.put(y << 32 | x, new ArrayList<>());
                        }
                    }
                    java.util.Set<Long> seen = new java.util.HashSet<>();
                    for (Camera cam : cams) {
                        if (!seen.add(cam.id)) continue;   // on the edge of two quarters
                        long key = tile(cam.lat, cam.lng);
                        if (!split.containsKey(key)) continue;
                        split.get(key).add(cam);
                        saved.get(key).put(new JSONArray().put(cam.id).put(cam.lat).put(cam.lng).put(cam.kind).put(cam.limit == null ? "" : cam.limit));
                    }
                    long now = System.currentTimeMillis();
                    for (Map.Entry<Long, JSONArray> t : saved.entrySet()) {
                        try (OutputStream out = new FileOutputStream(file(c, layer, t.getKey()))) {
                            out.write(t.getValue().toString().getBytes(StandardCharsets.UTF_8));
                        }
                        layer.tiles.put(t.getKey(), Collections.unmodifiableList(split.get(t.getKey())));
                        layer.markFresh(t.getKey(), now);
                    }
                    changed();
                }
            }
            layer.failures = 0;
            layer.retryAt = 0;
            layer.asking = null;
            layer.lastError = null;
            android.util.Log.i("UA", layer.name + ": " + total + " from " + BLITZER_API);
            changed();
        } catch (Throwable t) {
            android.util.Log.w("UA", layer.name + ": " + t);
            layer.asking = null;
            layer.failures = Math.min(layer.failures + 1, 7);
            long wait = Math.min(30 * 60 * 1000L, 30_000L << (layer.failures - 1));
            layer.retryAt = System.currentTimeMillis() + wait;
            MAIN.removeCallbacks(layer.retry);
            MAIN.postDelayed(layer.retry, wait + 1000L);
            for (long key : remaining) if (!layer.tiles.containsKey(key) && file(c, layer, key).isFile()) keep(layer, key, file(c, layer, key));
            changed();
        }
    }

    /**
     * The cameras in [s],[w] .. [n],[e] into [out]. A cluster in the answer (a busy area) asks again
     * for its quarter of the box, at most three levels down. A failure is kept for the status line.
     */
    private static void askBlitzer(Layer layer, String types, double s, double w, double n, double e, int depth, List<Camera> out) throws Exception {
        String url = BLITZER_API + "?type=" + types + "&z=18&box=" + bbox(s, w, n, e);
        JSONObject root;
        try {
            String body = get(url, 30000).trim();
            if (!body.startsWith("{")) throw new java.io.IOException("not JSON: " + snippet(body));
            root = new JSONObject(body);
            // An empty box answers "pois": null.
            if (root.optJSONArray("pois") == null && !body.contains("\"pois\"")) throw new java.io.IOException("no pois in answer: " + snippet(body));
        } catch (Exception ex) {
            String why = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            android.util.Log.w("UA", layer.name + ": " + url + " -> " + why);
            layer.lastError = why.length() > 300 ? why.substring(0, 300) + "..." : why;
            throw ex;
        }
        if (depth >= 3 || !hasCluster(root)) {
            out.addAll(parseBlitzer(root));
            return;
        }
        // the quarters bring this box's single cameras again, along with what the clusters hid
        double mLat = (s + n) / 2, mLng = (w + e) / 2;
        askBlitzer(layer, types, s, w, mLat, mLng, depth + 1, out);
        askBlitzer(layer, types, s, mLng, mLat, e, depth + 1, out);
        askBlitzer(layer, types, mLat, w, n, mLng, depth + 1, out);
        askBlitzer(layer, types, mLat, mLng, n, e, depth + 1, out);
    }

    private static boolean hasCluster(JSONObject root) {
        JSONArray pois = root.optJSONArray("pois");
        if (pois == null) return false;
        for (int i = 0; i < pois.length(); i++) {
            JSONObject p = pois.optJSONObject(i);
            if (p != null && "cluster".equals(p.optString("type", ""))) return true;
        }
        return false;
    }

    private static String snippet(String body) {
        String one = body.replaceAll("\\s+", " ");
        return one.length() > 80 ? one.substring(0, 80) + "..." : one;
    }

    /**
     * Atudo's answer: {"pois":[{"id":"…","lat":"…","lng":"…","type":"1","vmax":"50",…},…]}. Clusters
     * (only at low zoom) and anything without a position are skipped. Ids are Atudo's, offset so they
     * never meet an OpenStreetMap node id in the alert bookkeeping.
     */
    static List<Camera> parseBlitzer(JSONObject root) {
        JSONArray pois = root.optJSONArray("pois");
        List<Camera> out = new ArrayList<>();
        if (pois == null) return out;
        for (int i = 0; i < pois.length(); i++) {
            JSONObject p = pois.optJSONObject(i);
            if (p == null) continue;
            String type = p.optString("type", "");
            if (type.isEmpty() || "cluster".equals(type)) continue;
            double lat, lng;
            try {
                lat = Double.parseDouble(p.optString("lat"));
                lng = Double.parseDouble(p.optString("lng"));
            } catch (NumberFormatException e) {
                continue;
            }
            if (Double.isNaN(lat) || Double.isNaN(lng)) continue;
            int kind = blitzerKind(type);
            if (kind < 0) continue;
            long id;
            String rawId = p.optString("id", "");
            try {
                id = Long.parseLong(rawId);
            } catch (NumberFormatException e) {
                id = rawId.isEmpty() ? Double.doubleToLongBits(lat * 31 + lng) : rawId.hashCode();
            }
            id = (1L << 62) | (id & 0x3fffffffffffffffL);
            String vmax = p.optString("vmax", "").trim();
            String limit = vmax.matches("\\d{1,3}") && !"0".equals(vmax) ? vmax + " km/h" : "";
            out.add(new Camera(id, lat, lng, kind, limit));
        }
        return out;
    }

    /**
     * Blitzer.de's type codes as our kinds; -1 for what is not a camera or check (hazards, archive, ...).
     * Below 100: reported (mobile) controls; "ts": trailers; 101 ... 117: fixed cameras.
     */
    private static int blitzerKind(String type) {
        switch (type) {
            case "2": case "11": case "110": case "111": return RED_LIGHT;
            case "12": case "112": case "113": return AVERAGE;
            case "4": case "5": case "117": return CHECK;
            case "ts": return SEMI;
            case "0": case "1": case "3": case "6": case "7": return MOBILE;
        }
        if (type.matches("1(0[1-9]|1[0-7])")) return SPEED;
        return -1;
    }

    private static String get(String url, int readTimeoutMs) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(15000);
            http.setReadTimeout(readTimeoutMs);
            http.setRequestMethod("GET");
            http.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36");
            http.setRequestProperty("Accept", "application/json, text/plain, */*");
            http.setRequestProperty("Referer", BLITZER_REFERER);
            int code = http.getResponseCode();
            if (code != 200) {
                String body = "";
                try {
                    if (http.getErrorStream() != null) body = " " + snippet(text(http.getErrorStream()));
                } catch (Exception ignored) {
                }
                throw new java.io.IOException("HTTP " + code + body);
            }
            return text(http.getInputStream());
        } finally {
            http.disconnect();
        }
    }

    // ---- Maps open or not --------------------------------------------------------------

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity a) { resumed++; listen(); }
        @Override public void onActivityPaused(Activity a) { resumed = Math.max(0, resumed - 1); listen(); }
        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) {}
    }
}
