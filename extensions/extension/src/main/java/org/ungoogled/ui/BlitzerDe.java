package org.ungoogled.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Blitzer.de's cameras on Maps' map: live mobile speed traps, trailers, police checks and fixed
 * cameras, from the same request blitzer.de's own map makes (www.blitzer.de/karte/api/markers).
 *
 * Where they are loaded: around you (the Camera download area), wherever you scroll the map to
 * (from about zoom 9 in, when BlitzerView found Maps' camera), around a place you open, and along
 * the route Google answers for directions. Each 0.25-degree square is asked for again once it is
 * older than the refresh interval (5 minutes by default) while Maps is open; a route's squares
 * further away every 30 minutes. Requests go one at a time, at least 1.5 s apart and at most 40 in
 * 5 minutes, because blitzer.de limits how often one address may ask.
 *
 * The pins are drawn the way SpeedCameras draws its own (SavedOnMap): the nearest to where the map
 * looks, and every one along the route, so they stay on the map in navigation and while searching.
 * Which kinds are shown and warned about is chosen in Customization.
 */
public final class BlitzerDe {
    private BlitzerDe() {}

    // ---- settings ------------------------------------------------------------------------------

    public static final String KEY_ON = "blitzer_cameras";
    public static final String KEY_MAP = "blitzer_cameras_map";
    public static final String KEY_ALERT = "blitzer_cameras_alert";
    public static final String KEY_FOLLOW = "blitzer_cameras_follow";
    public static final String KEY_INTERVAL = "blitzer_cameras_interval";
    public static final String KEY_SHOW = "blitzer_cameras_show";
    public static final String KEY_CONFIRMED = "blitzer_cameras_confirmed";
    public static final String KEY_WARN = "blitzer_cameras_warn";
    public static final String KEY_FLASH = "blitzer_cameras_flash";

    /** How far ahead a camera is announced: by speed (25 s ahead, 300 m to 1.2 km), or a fixed distance. */
    static final String[] WARN_LABELS = {"By speed: 300 m to 1.2 km ahead", "200 m ahead", "300 m ahead", "500 m ahead", "800 m ahead", "1 km ahead"};
    private static final int[] WARN_METRES = {0, 200, 300, 500, 800, 1000};

    static final int[] INTERVAL_MINUTES = {2, 5, 10, 15};
    static final String[] INTERVAL_LABELS = {"Every 2 minutes", "Every 5 minutes", "Every 10 minutes", "Every 15 minutes"};
    static final int INTERVAL_DEFAULT = 1;

    /** The kinds that can be shown and warned about, as bits of KEY_SHOW. */
    static final int G_MOBILE = 0, G_TRAILER = 1, G_FIXED = 2, G_RED = 3, G_SECTION = 4, G_POLICE = 5;
    static final String[] SHOW_LABELS = {
            "Mobile speed traps",
            "Speed camera trailers",
            "Fixed speed cameras",
            "Red light cameras",
            "Section control",
            "Police and alcohol checks",
    };
    static final int SHOW_ALL = (1 << SHOW_LABELS.length) - 1;

    static volatile boolean ON, MAP, ALERT, FOLLOW, CONFIRMED_ONLY, FLASH;
    static volatile int SHOW = SHOW_ALL;
    static volatile long TTL = 5 * 60_000L;
    static volatile int WARN = 0;

    // ---- the server ----------------------------------------------------------------------------

    private static final String API = "https://www.blitzer.de/karte/api/markers";
    private static final String REFERER = "https://www.blitzer.de/karte/";
    private static final String AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
    /** Mobile controls 0-6, trailers, fixed cameras 101-117: everything; what is shown is picked here. */
    private static final String TYPES = "0,1,2,3,4,5,6,ts,101,102,103,104,105,106,107,108,109,110,111,112,113,114,115,117";

    private static final double TILE = 0.25;
    private static final int MAX_PINS = 800, MAX_ROUTE_PINS = 400, MAX_TILES_KEPT = 600, MAX_VIEW_TILES = 36;
    private static final int MAX_BLOCKS_A_RUN = 12, BUDGET = 40;
    private static final long BUDGET_WINDOW = 5 * 60_000L, GAP_MS = 1500;
    private static final float MIN_LOAD_ZOOM = 9f;
    private static final long PLACE_KEEP = 30 * 60_000L, ROUTE_KEEP = 3 * 3600_000L, ROUTE_REFETCH = 30 * 60_000L;
    private static final long FILE_KEEP = 24 * 3600_000L, VIEW_KEEP = 30 * 60_000L;
    /** Our ids: never an OpenStreetMap node id in SpeedCameras' alert bookkeeping. */
    private static final long FLAG = 1L << 62;

    static final class Cam {
        final long id;
        final double lat, lng;
        final String code;
        final int vmax, group, kind;
        /** When it was reported (System.currentTimeMillis()); 0 when blitzer.de did not say. */
        final long reported;
        final boolean confirmed;
        final String where;

        Cam(long id, double lat, double lng, String code, int vmax, long reported, boolean confirmed, String where) {
            this.id = id; this.lat = lat; this.lng = lng; this.code = code; this.vmax = vmax;
            this.reported = reported; this.confirmed = confirmed; this.where = where == null ? "" : where;
            this.group = groupOf(code);
            this.kind = kindOf(group);
        }
    }

    private static final Map<Long, List<Cam>> TILES = new ConcurrentHashMap<>();
    /** When each square was last downloaded (System.currentTimeMillis()). */
    private static final Map<Long, Long> FETCHED = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService NET = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ua-blitzer");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean busy, budgetPause, cleaned;
    private static volatile long retryAt, lastSuccess;
    private static volatile int failures, drawn, pinsPicked;
    /** When Maps last asked for the pins (System.currentTimeMillis()); 0 = never since start. */
    private static volatile long pinsAt;
    private static volatile String lastError, asking;
    /** Request times in the last BUDGET_WINDOW (network thread only). */
    private static final ArrayDeque<Long> SENT = new ArrayDeque<>();
    private static long lastSent;

    private static volatile double gpsLat = Double.NaN, gpsLng = Double.NaN;
    private static volatile double placeLat = Double.NaN, placeLng = Double.NaN;
    private static volatile long placeAt, routeAt;
    private static volatile List<Long> routeTiles = Collections.emptyList();
    private static volatile double[] routeLine;
    /** Ids of the cameras on the route (within ROUTE_MATCH_M of it). */
    private static volatile Set<Long> onRoute = Collections.emptySet();
    private static final double ROUTE_MATCH_M = 80;

    /** The route as the warnings use it, built whole on the network thread. */
    private static final class Route {
        final double[] line;
        /** Metres from the start to each point (index = point, line index / 2). */
        final double[] cum;
        /** Square -> the first line index of each segment that passes within about 500 m of it. */
        final Map<Long, List<Integer>> segments;
        /** Camera id -> metres from the start, and the camera, for the cameras on the route. */
        final Map<Long, Double> along;
        final Map<Long, Cam> cams;

        Route(double[] line, double[] cum, Map<Long, List<Integer>> segments, Map<Long, Double> along, Map<Long, Cam> cams) {
            this.line = line; this.cum = cum; this.segments = segments; this.along = along; this.cams = cams;
        }
    }

    private static volatile Route ROUTE;

    // ---- settings, read and written ---------------------------------------------------------------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return Shapes.blitzerCamerasPatched() && prefs(c).getBoolean(KEY_ON, false);
    }

    static boolean pref(Context c, String key) {
        return prefs(c).getBoolean(key, !KEY_ON.equals(key) && !KEY_CONFIRMED.equals(key));
    }

    static void set(Context c, String key, boolean on) {
        prefs(c).edit().putBoolean(key, on).commit();
        settingsChanged(c);
    }

    static int interval(Context c) {
        int i = prefs(c).getInt(KEY_INTERVAL, INTERVAL_DEFAULT);
        return Math.max(0, Math.min(INTERVAL_MINUTES.length - 1, i));
    }

    static void setInterval(Context c, int i) {
        prefs(c).edit().putInt(KEY_INTERVAL, Math.max(0, Math.min(INTERVAL_MINUTES.length - 1, i))).commit();
        settingsChanged(c);
    }

    static int warn(Context c) {
        return Math.max(0, Math.min(WARN_LABELS.length - 1, prefs(c).getInt(KEY_WARN, 0)));
    }

    static void setWarn(Context c, int i) {
        prefs(c).edit().putInt(KEY_WARN, Math.max(0, Math.min(WARN_LABELS.length - 1, i))).commit();
        settingsChanged(c);
    }

    static int show(Context c) {
        return prefs(c).getInt(KEY_SHOW, SHOW_ALL) & SHOW_ALL;
    }

    static void setShow(Context c, int mask) {
        prefs(c).edit().putInt(KEY_SHOW, mask & SHOW_ALL).commit();
        settingsChanged(c);
    }

    /** The kinds switched on, for the Customization row: "All", "None" or "Mobile speed traps, Section control". */
    static String showSummary(int mask) {
        if ((mask & SHOW_ALL) == SHOW_ALL) return "All kinds";
        List<String> on = new ArrayList<>();
        for (int i = 0; i < SHOW_LABELS.length; i++) if ((mask & (1 << i)) != 0) on.add(SHOW_LABELS[i]);
        return on.isEmpty() ? "None" : android.text.TextUtils.join(", ", on);
    }

    private static void settingsChanged(Context c) {
        SpeedCameras.refresh(c);
        pump();
        redraw();
    }

    /** From SpeedCameras.refresh: at every Activity attach and after a change in Customization. */
    static void refresh(Context c) {
        SharedPreferences p = prefs(c);
        ON = enabled(c);
        MAP = ON && p.getBoolean(KEY_MAP, true);
        ALERT = ON && p.getBoolean(KEY_ALERT, true);
        FOLLOW = ON && p.getBoolean(KEY_FOLLOW, true);
        CONFIRMED_ONLY = p.getBoolean(KEY_CONFIRMED, false);
        FLASH = ALERT && p.getBoolean(KEY_FLASH, true);
        SHOW = show(c);
        TTL = INTERVAL_MINUTES[interval(c)] * 60_000L;
        WARN = warn(c);
        if (!ALERT) clearWarning();
        if (!cleaned) {
            cleaned = true;
            // v1.0.x kept its squares here, in another format.
            File old = new File(c.getFilesDir(), "blitzer_cameras");
            File[] files = old.listFiles();
            if (files != null) for (File f : files) f.delete();
            old.delete();
        }
        foreground();
    }

    // ---- what to load ---------------------------------------------------------------------------

    /** From SpeedCameras.moved: a GPS or rough fix. */
    static void located(double lat, double lng) {
        gpsLat = lat;
        gpsLng = lng;
        if (ON) pump();
    }

    /** From SavedPlaces.placeShown: a place sheet opened at [lat],[lng] -- a search result, a tapped pin. */
    static void lookAt(double lat, double lng) {
        if (!ON) return;
        placeLat = lat;
        placeLng = lng;
        placeAt = System.currentTimeMillis();
        pump();
        redraw();   // what is already loaded there shows at once
    }

    /** From Steer.response: Google's driving route, [latLng] as lat, lng, lat, lng, ... */
    static void route(double[] latLng) {
        if (!ON || latLng == null || latLng.length < 4) return;
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        double pLat = latLng[0], pLng = latLng[1];
        for (int i = 0; i + 1 < latLng.length && keys.size() < 400; i += 2) {
            double lat = latLng[i], lng = latLng[i + 1];
            // A long straight stretch can skip a square: fill the gap in steps of 0.1 degrees.
            int steps = (int) Math.ceil(Math.max(Math.abs(lat - pLat), Math.abs(lng - pLng)) / 0.1);
            for (int s = 1; s <= steps; s++) {
                double f = (double) s / steps;
                corridor(keys, pLat + (lat - pLat) * f, pLng + (lng - pLng) * f);
            }
            corridor(keys, lat, lng);
            pLat = lat;
            pLng = lng;
        }
        routeLine = latLng;
        routeTiles = new ArrayList<>(keys);
        routeAt = System.currentTimeMillis();
        NET.execute(BlitzerDe::rematchRoute);
        pump();
    }

    /** The squares within about 1 km of [lat],[lng]. */
    private static void corridor(Set<Long> keys, double lat, double lng) {
        for (double dy = -0.01; dy <= 0.0101; dy += 0.01) {
            for (double dx = -0.015; dx <= 0.0151; dx += 0.015) keys.add(tile(lat + dy, lng + dx));
        }
    }

    /**
     * Asks the network thread for every square that is wanted and stale: where the map looks, around
     * you, around the place opened last; then the route's. In blocks of 2 x 2 squares, one request each.
     */
    static void pump() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(BlitzerDe::pump);
            return;
        }
        if (!ON || busy) return;
        long now = System.currentTimeMillis();
        if (now < retryAt) return;
        budgetPause = false;
        LinkedHashSet<Long> want = new LinkedHashSet<>();
        View v = view;
        if (FOLLOW && v != null && v.zoom >= MIN_LOAD_ZOOM && SystemClock.uptimeMillis() - v.at < VIEW_KEEP) viewTiles(want, v);
        if (!Double.isNaN(gpsLat)) ring(want, gpsLat, gpsLng, Math.max(1, SpeedCameras.RING));
        if (!Double.isNaN(placeLat) && now - placeAt < PLACE_KEEP) ring(want, placeLat, placeLng, 1);
        LinkedHashMap<Long, Boolean> blocks = new LinkedHashMap<>();
        for (long key : want) if (!fresh(key, now, TTL)) blocks.put(block(key), Boolean.TRUE);
        if (now - routeAt < ROUTE_KEEP) {
            for (long key : routeTiles) if (!fresh(key, now, ROUTE_REFETCH)) blocks.put(block(key), Boolean.TRUE);
        }
        if (blocks.isEmpty()) return;
        List<Long> run = new ArrayList<>();
        for (long b : blocks.keySet()) {
            run.add(b);
            if (run.size() >= MAX_BLOCKS_A_RUN) break;
        }
        busy = true;
        NET.execute(() -> {
            try {
                fetch(run);
            } catch (Throwable t) {
                android.util.Log.w("UA", "blitzer.de", t);
            } finally {
                busy = false;
            }
        });
    }

    private static boolean fresh(long key, long now, long ttl) {
        Long at = FETCHED.get(key);
        return at != null && now - at < ttl;
    }

    private static long tile(double lat, double lng) {
        long ty = (long) Math.floor((lat + 90) / TILE), tx = (long) Math.floor((lng + 180) / TILE);
        return ty << 32 | tx;
    }

    private static long block(long key) {
        return ((key >>> 32) >> 1) << 32 | ((key & 0xffffffffL) >> 1);
    }

    /** The squares of [r] rings around [lat],[lng], the middle first. */
    private static void ring(Set<Long> out, double lat, double lng, int r) {
        long center = tile(lat, lng), ty = center >>> 32, tx = center & 0xffffffffL;
        for (int d = 0; d <= r; d++) {
            for (long y = ty - d; y <= ty + d; y++) {
                for (long x = tx - d; x <= tx + d; x++) {
                    if (Math.max(Math.abs(y - ty), Math.abs(x - tx)) == d) out.add(y << 32 | x);
                }
            }
        }
    }

    /** The squares the map shows, with a margin for tilt; at most MAX_VIEW_TILES, the middle first. */
    private static void viewTiles(Set<Long> out, View v) {
        double s = v.lat - v.latSpan * 0.7, n = v.lat + v.latSpan * 0.7;
        double w = v.lng - v.lngSpan * 0.7, e = v.lng + v.lngSpan * 0.7;
        long y0 = tile(s, w) >>> 32, y1 = tile(n, e) >>> 32;
        long x0 = tile(s, w) & 0xffffffffL, x1 = tile(n, e) & 0xffffffffL;
        long center = tile(v.lat, v.lng), cy = center >>> 32, cx = center & 0xffffffffL;
        List<Long> keys = new ArrayList<>();
        for (long y = y0; y <= y1; y++) for (long x = x0; x <= x1; x++) keys.add(y << 32 | x);
        Collections.sort(keys, (a, b) -> Long.compare(
                Math.max(Math.abs((a >>> 32) - cy), Math.abs((a & 0xffffffffL) - cx)),
                Math.max(Math.abs((b >>> 32) - cy), Math.abs((b & 0xffffffffL) - cx))));
        for (int i = 0; i < keys.size() && i < MAX_VIEW_TILES; i++) out.add(keys.get(i));
    }

    // ---- downloading ----------------------------------------------------------------------------

    /** Blitzer.de asked us to wait ([waitMs]), or we stopped ourselves to stay under its limit. */
    private static final class Wait extends IOException {
        final long waitMs;
        final boolean ours;

        Wait(long waitMs, boolean ours) {
            super(ours ? "request limit" : "HTTP 429");
            this.waitMs = waitMs;
            this.ours = ours;
        }
    }

    /** The network thread: each 2 x 2 block of [blocks], one request each (more for a busy area). */
    private static void fetch(List<Long> blocks) {
        Context c = Shapes.appContext();
        if (c == null) return;
        int total = 0;
        try {
            for (long b : blocks) {
                if (!ON) return;
                long ty0 = (b >>> 32) * 2, tx0 = (b & 0xffffffffL) * 2;
                long[] keys = {ty0 << 32 | tx0, ty0 << 32 | (tx0 + 1), (ty0 + 1) << 32 | tx0, (ty0 + 1) << 32 | (tx0 + 1)};
                // What the phone kept is shown while the server is asked.
                for (long key : keys) if (!TILES.containsKey(key)) load(c, key);
                double s = ty0 * TILE - 90, n = s + 2 * TILE, w = tx0 * TILE - 180, e = w + 2 * TILE;
                asking = "www.blitzer.de";
                List<Cam> cams = new ArrayList<>();
                ask(s, w, n, e, 0, cams);
                Map<Long, List<Cam>> split = new HashMap<>();
                for (long key : keys) split.put(key, new ArrayList<>());
                Set<Long> seen = new HashSet<>();
                for (Cam cam : cams) {
                    if (!seen.add(cam.id)) continue;   // on the edge of two quarters
                    List<Cam> t = split.get(tile(cam.lat, cam.lng));
                    if (t != null) t.add(cam);
                }
                long now = System.currentTimeMillis();
                for (Map.Entry<Long, List<Cam>> t : split.entrySet()) {
                    TILES.put(t.getKey(), Collections.unmodifiableList(t.getValue()));
                    FETCHED.put(t.getKey(), now);
                    save(c, t.getKey(), t.getValue());
                }
                total += seen.size();
                lastSuccess = now;
                failures = 0;
                lastError = null;
                rematchRoute();
                redraw();
            }
            asking = null;
            evict();
            android.util.Log.i("UA", "blitzer.de: " + total + " cameras in " + blocks.size() + " blocks");
            // More may be wanted than one run takes.
            MAIN.postDelayed(BlitzerDe::pump, 500);
        } catch (Throwable t) {
            asking = null;
            long wait;
            if (t instanceof Wait) {
                Wait w = (Wait) t;
                wait = w.waitMs;
                budgetPause = w.ours;
                if (!w.ours) lastError = "HTTP 429, too many requests";
            } else {
                failures = Math.min(failures + 1, 7);
                wait = Math.min(30 * 60_000L, 30_000L << (failures - 1));
                String why = t.getClass().getSimpleName() + ": " + t.getMessage();
                lastError = why.length() > 200 ? why.substring(0, 200) + "..." : why;
                android.util.Log.w("UA", "blitzer.de: " + why);
            }
            retryAt = System.currentTimeMillis() + wait;
            MAIN.postDelayed(BlitzerDe::pump, wait + 1000);
            redraw();
        }
    }

    /**
     * The cameras in [s],[w] .. [n],[e] into [out]. A cluster in the answer (a busy area) asks again
     * for the box in quarters, at most three levels down.
     */
    private static void ask(double s, double w, double n, double e, int depth, List<Cam> out) throws Exception {
        long now = System.currentTimeMillis();
        while (!SENT.isEmpty() && now - SENT.peekFirst() > BUDGET_WINDOW) SENT.pollFirst();
        if (SENT.size() >= BUDGET) throw new Wait(SENT.peekFirst() + BUDGET_WINDOW - now + 1000, true);
        long gap = GAP_MS - (SystemClock.uptimeMillis() - lastSent);
        if (gap > 0) Thread.sleep(gap);
        lastSent = SystemClock.uptimeMillis();
        SENT.addLast(System.currentTimeMillis());
        String url = API + "?type=" + TYPES + "&z=18&box="
                + String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f", s, w, n, e);
        String body = get(url).trim();
        if (!body.startsWith("{")) throw new IOException("not JSON: " + snippet(body));
        JSONObject root = new JSONObject(body);
        // An empty box answers "pois": null.
        if (root.optJSONArray("pois") == null && !body.contains("\"pois\"")) throw new IOException("no pois in answer: " + snippet(body));
        JSONArray pois = root.optJSONArray("pois");
        if (pois == null) return;
        boolean cluster = false;
        for (int i = 0; i < pois.length() && !cluster; i++) {
            JSONObject p = pois.optJSONObject(i);
            cluster = p != null && "cluster".equals(p.optString("type", ""));
        }
        if (cluster && depth < 3) {
            double mLat = (s + n) / 2, mLng = (w + e) / 2;
            ask(s, w, mLat, mLng, depth + 1, out);
            ask(s, mLng, mLat, e, depth + 1, out);
            ask(mLat, w, n, mLng, depth + 1, out);
            ask(mLat, mLng, n, e, depth + 1, out);
            return;
        }
        parse(pois, out);
    }

    private static String get(String url) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(15000);
            http.setReadTimeout(30000);
            http.setRequestMethod("GET");
            http.setRequestProperty("User-Agent", AGENT);
            http.setRequestProperty("Accept", "application/json, text/plain, */*");
            http.setRequestProperty("Referer", REFERER);
            int code = http.getResponseCode();
            if (code == 429) {
                long seconds = 120;
                try {
                    String after = http.getHeaderField("Retry-After");
                    if (after != null) seconds = Long.parseLong(after.trim());
                } catch (NumberFormatException ignored) {
                }
                throw new Wait(Math.max(60, Math.min(3600, seconds)) * 1000L, false);
            }
            if (code != 200) {
                String body = "";
                try {
                    if (http.getErrorStream() != null) body = " " + snippet(text(http.getErrorStream()));
                } catch (Exception ignored) {
                }
                throw new IOException("HTTP " + code + body);
            }
            return text(http.getInputStream());
        } finally {
            http.disconnect();
        }
    }

    private static String text(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = is.read(buf)) > 0; ) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String snippet(String body) {
        String one = body.replaceAll("\\s+", " ");
        return one.length() > 80 ? one.substring(0, 80) + "..." : one;
    }

    /** Blitzer.de's points: id, lat, lng, type, vmax, info {confirmed}, address, create_date or age_minutes. */
    static void parse(JSONArray pois, List<Cam> out) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < pois.length(); i++) {
            JSONObject p = pois.optJSONObject(i);
            if (p == null) continue;
            String code = p.optString("type", "").trim();
            if (code.isEmpty() || "cluster".equals(code) || groupOf(code) < 0) continue;
            double lat, lng;
            try {
                lat = Double.parseDouble(p.optString("lat"));
                lng = Double.parseDouble(p.optString("lng"));
            } catch (NumberFormatException e) {
                continue;
            }
            if (Double.isNaN(lat) || Double.isNaN(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) continue;
            String rawId = p.optString("id", "").trim();
            long id;
            try {
                id = Long.parseLong(rawId);
            } catch (NumberFormatException e) {
                id = rawId.isEmpty() ? Double.doubleToLongBits(lat * 31 + lng) : rawId.hashCode();
            }
            id = FLAG | (id & (FLAG - 1));
            int vmax = 0;
            String v = p.optString("vmax", "").trim();
            if (v.matches("\\d{1,3}")) vmax = Integer.parseInt(v);
            JSONObject info = null;
            Object rawInfo = p.opt("info");
            if (rawInfo instanceof JSONObject) info = (JSONObject) rawInfo;
            else if (rawInfo instanceof String && ((String) rawInfo).trim().startsWith("{")) {
                try {
                    info = new JSONObject((String) rawInfo);
                } catch (Exception ignored) {
                }
            }
            String flag = info == null ? "" : info.optString("confirmed", "");
            boolean permanent = code.length() == 3 && (code.startsWith("1") || code.startsWith("2"));
            boolean confirmed = "1".equals(flag) || (flag.isEmpty() && (permanent || "ts".equals(code)));
            String where = "";
            JSONObject address = p.optJSONObject("address");
            if (address != null) {
                String street = address.optString("street", "").trim(), city = address.optString("city", "").trim();
                where = street.isEmpty() ? city : city.isEmpty() ? street : street + ", " + city;
            }
            out.add(new Cam(id, lat, lng, code, vmax, reported(p, now), confirmed, where));
        }
    }

    /** When a point was reported: from age_minutes, or create_date ("14:10" today, or a full date). */
    private static long reported(JSONObject p, long now) {
        String age = p.optString("age_minutes", "").trim();
        if (age.matches("\\d{1,6}")) return now - Long.parseLong(age) * 60_000L;
        String created = p.optString("create_date", "").trim();
        if (created.isEmpty() || created.startsWith("0000")) return 0;
        TimeZone berlin = TimeZone.getTimeZone("Europe/Berlin");
        try {
            if (created.matches("\\d{1,2}:\\d{2}")) {
                Calendar cal = Calendar.getInstance(berlin);
                String[] hm = created.split(":");
                cal.set(Calendar.HOUR_OF_DAY, Integer.parseInt(hm[0]));
                cal.set(Calendar.MINUTE, Integer.parseInt(hm[1]));
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                long t = cal.getTimeInMillis();
                return t > now + 5 * 60_000L ? t - 24 * 3600_000L : t;
            }
            if (created.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}(:\\d{2})?")) {
                SimpleDateFormat f = new SimpleDateFormat(created.length() > 16 ? "yyyy-MM-dd HH:mm:ss" : "yyyy-MM-dd HH:mm", Locale.ROOT);
                f.setTimeZone(berlin);
                Date d = f.parse(created);
                return d == null ? 0 : d.getTime();
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "blitzer_de");
        d.mkdirs();
        return d;
    }

    private static File file(Context c, long key) {
        return new File(dir(c), (key >>> 32) + "_" + (key & 0xffffffffL) + ".json");
    }

    private static void save(Context c, long key, List<Cam> cams) {
        try {
            JSONArray a = new JSONArray();
            for (Cam cam : cams) {
                a.put(new JSONArray().put(cam.id).put(cam.lat).put(cam.lng).put(cam.code).put(cam.vmax)
                        .put(cam.reported).put(cam.confirmed ? 1 : 0).put(cam.where));
            }
            try (OutputStream out = new FileOutputStream(file(c, key))) {
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            android.util.Log.w("UA", "blitzer.de: save", t);
        }
    }

    /** A square the phone kept, under a day old: shown until the server answers. */
    private static void load(Context c, long key) {
        File f = file(c, key);
        if (!f.isFile()) return;
        if (System.currentTimeMillis() - f.lastModified() > FILE_KEEP) {
            f.delete();
            return;
        }
        try {
            JSONArray a = new JSONArray(text(new FileInputStream(f)));
            List<Cam> cams = new ArrayList<>(a.length());
            for (int i = 0; i < a.length(); i++) {
                JSONArray x = a.getJSONArray(i);
                cams.add(new Cam(x.getLong(0), x.getDouble(1), x.getDouble(2), x.getString(3), x.optInt(4),
                        x.optLong(5), x.optInt(6) == 1, x.optString(7, "")));
            }
            TILES.put(key, Collections.unmodifiableList(cams));
        } catch (Throwable t) {
            f.delete();
        }
    }

    /** Too many squares in memory: the ones furthest from where the map looks go. */
    private static void evict() {
        if (TILES.size() <= MAX_TILES_KEPT) return;
        double[] f = focus();
        if (f == null) return;
        long center = tile(f[0], f[1]), cy = center >>> 32, cx = center & 0xffffffffL;
        Set<Long> route = new HashSet<>(routeTiles);
        List<Long> keys = new ArrayList<>(TILES.keySet());
        keys.removeAll(route);
        Collections.sort(keys, (a, b) -> Long.compare(
                Math.max(Math.abs((b >>> 32) - cy), Math.abs((b & 0xffffffffL) - cx)),
                Math.max(Math.abs((a >>> 32) - cy), Math.abs((a & 0xffffffffL) - cx))));
        for (int i = 0; i < keys.size() && TILES.size() > MAX_TILES_KEPT - 100; i++) {
            TILES.remove(keys.get(i));
            FETCHED.remove(keys.get(i));
        }
    }

    /** Which loaded cameras lie on the route, and how far along it (network thread). */
    private static void rematchRoute() {
        double[] line = routeLine;
        if (line == null || line.length < 4 || System.currentTimeMillis() - routeAt > ROUTE_KEEP) {
            ROUTE = null;
            onRoute = Collections.emptySet();
            return;
        }
        Route old = ROUTE;
        double[] cum;
        Map<Long, List<Integer>> index;
        if (old != null && old.line == line) {
            cum = old.cum;
            index = old.segments;
        } else {
            cum = new double[line.length / 2];
            for (int i = 2; i + 1 < line.length; i += 2) cum[i / 2] = cum[i / 2 - 1] + metres(line[i - 2], line[i - 1], line[i], line[i + 1]);
            index = new HashMap<>();
            for (int i = 0; i + 3 < line.length; i += 2) {
                double s = Math.min(line[i], line[i + 2]) - 0.005, n = Math.max(line[i], line[i + 2]) + 0.005;
                double w = Math.min(line[i + 1], line[i + 3]) - 0.007, e = Math.max(line[i + 1], line[i + 3]) + 0.007;
                long a = tile(s, w), b = tile(n, e);
                for (long y = a >>> 32; y <= b >>> 32; y++) {
                    for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                        List<Integer> l = index.get(y << 32 | x);
                        if (l == null) index.put(y << 32 | x, l = new ArrayList<>());
                        l.add(i);
                    }
                }
            }
        }
        Map<Long, Double> along = new HashMap<>();
        Map<Long, Cam> cams = new HashMap<>();
        for (long key : new HashSet<>(routeTiles)) {
            List<Cam> t = TILES.get(key);
            List<Integer> near = index.get(key);
            if (t == null || near == null) continue;
            for (Cam cam : t) {
                double[] best = null;
                for (int i : near) {
                    double[] p = onSegment(cam.lat, cam.lng, line, cum, i);
                    if (best == null || p[0] < best[0]) best = p;
                }
                if (best != null && best[0] <= ROUTE_MATCH_M) {
                    along.put(cam.id, best[1]);
                    cams.put(cam.id, cam);
                }
            }
        }
        ROUTE = new Route(line, cum, index, along, cams);
        onRoute = Collections.unmodifiableSet(new HashSet<>(along.keySet()));
    }

    /** {metres from [lat],[lng] to segment [i] of [line], metres along the route to the nearest point of it}. */
    private static double[] onSegment(double lat, double lng, double[] line, double[] cum, int i) {
        double kx = Math.cos(Math.toRadians(lat)) * 111320, ky = 110540;
        double ax = (line[i + 1] - lng) * kx, ay = (line[i] - lat) * ky, bx = (line[i + 3] - lng) * kx, by = (line[i + 2] - lat) * ky;
        double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
        double px = ax + t * dx, py = ay + t * dy;
        return new double[]{Math.sqrt(px * px + py * py), cum[i / 2] + t * (cum[i / 2 + 1] - cum[i / 2])};
    }

    private static double metres(double lat1, double lng1, double lat2, double lng2) {
        double kx = Math.cos(Math.toRadians((lat1 + lat2) / 2)) * 111320, ky = 110540;
        double dx = (lng2 - lng1) * kx, dy = (lat2 - lat1) * ky;
        return Math.sqrt(dx * dx + dy * dy);
    }

    // ---- the map ---------------------------------------------------------------------------------

    static boolean shown(Cam cam) {
        return cam.group >= 0 && (SHOW & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed);
    }

    /** Where the map looks: the map's own camera when known, else your location, else the place opened. */
    private static double[] focus() {
        View v = view;
        if (FOLLOW && v != null && SystemClock.uptimeMillis() - v.at < VIEW_KEEP) return new double[]{v.lat, v.lng};
        if (!Double.isNaN(gpsLat)) return new double[]{gpsLat, gpsLng};
        if (!Double.isNaN(placeLat)) return new double[]{placeLat, placeLng};
        return null;
    }

    /** For SpeedCameras.mapItems: every camera along the route, then the nearest to where the map looks. */
    static void pins(List<Object> out) {
        pinsAt = System.currentTimeMillis();
        if (!MAP) return;
        List<Cam> picked = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        Set<Long> route = onRoute;
        if (!route.isEmpty() && System.currentTimeMillis() - routeAt < ROUTE_KEEP) {
            outer:
            for (List<Cam> t : TILES.values()) {
                for (Cam cam : t) {
                    if (route.contains(cam.id) && shown(cam) && ids.add(cam.id)) {
                        picked.add(cam);
                        if (picked.size() >= MAX_ROUTE_PINS) break outer;
                    }
                }
            }
        }
        // Then, each nearest first: around the place opened last (a search), where the map looks, around you.
        View v = view;
        boolean looking = FOLLOW && v != null && SystemClock.uptimeMillis() - v.at < VIEW_KEEP;
        if (!Double.isNaN(placeLat) && System.currentTimeMillis() - placeAt < PLACE_KEEP) {
            nearest(picked, ids, placeLat, placeLng, 0.4, 300);
        }
        if (looking) nearest(picked, ids, v.lat, v.lng, Math.max(0.15, Math.min(2.0, Math.max(v.latSpan, v.lngSpan))), MAX_PINS);
        if (!Double.isNaN(gpsLat)) nearest(picked, ids, gpsLat, gpsLng, (Math.max(1, SpeedCameras.RING) + 1) * TILE, MAX_PINS);
        Map<Integer, Object> lists = new HashMap<>();
        int n = 0;
        List<Cam> chosen = picked;
        for (Cam cam : chosen) {
            Object list = lists.get(cam.kind);
            if (list == null && !lists.containsKey(cam.kind)) {
                list = SavedOnMap.listInfo("ungoogled:blitzer:" + cam.kind, "CUSTOM", "Blitzer.de · " + listName(cam.kind), SpeedCameras.emoji(cam.kind));
                lists.put(cam.kind, list);
            }
            Object item = SavedOnMap.item(0, 0, cam.lat, cam.lng, title(cam), details(cam), 0, list, false);
            if (item != null) {
                out.add(item);
                n++;
            }
        }
        drawn = n;
        pinsPicked = chosen.size();
    }

    /** Adds to [picked] up to [quota] shown cameras within [radius] degrees of [lat],[lng], nearest first. */
    private static void nearest(List<Cam> picked, Set<Long> ids, double lat, double lng, double radius, int quota) {
        final double k = Math.cos(Math.toRadians(lat));
        List<Cam> near = new ArrayList<>();
        for (List<Cam> t : TILES.values()) {
            for (Cam cam : t) {
                if (Math.abs(cam.lat - lat) > radius || Math.abs(cam.lng - lng) * k > radius) continue;
                if (shown(cam) && !ids.contains(cam.id)) near.add(cam);
            }
        }
        Collections.sort(near, (a, b) -> Double.compare(sq(a, lat, lng, k), sq(b, lat, lng, k)));
        int added = 0;
        for (Cam cam : near) {
            if (added >= quota || picked.size() >= MAX_PINS) break;
            if (!ids.add(cam.id)) continue;
            picked.add(cam);
            added++;
        }
    }

    private static double sq(Cam c, double lat, double lng, double k) {
        double dy = c.lat - lat, dx = (c.lng - lng) * k;
        return dx * dx + dy * dy;
    }

    /** Draws the pins again, at most every 1.5 s. */
    private static volatile long lastRedraw;
    private static volatile boolean redrawQueued;

    static void redraw() {
        if (!MAP && drawn == 0) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastRedraw >= 1500) {
            lastRedraw = now;
            SavedOnMap.refresh();
        } else if (!redrawQueued) {
            redrawQueued = true;
            MAIN.postDelayed(() -> {
                redrawQueued = false;
                lastRedraw = SystemClock.uptimeMillis();
                SavedOnMap.refresh();
            }, 1500 - (now - lastRedraw));
        }
    }

    // ---- warnings ------------------------------------------------------------------------------

    private static Location prevFix;
    private static double progress = -1;
    private static Route progressOn;
    private static final Map<Long, Long> warned = new HashMap<>();

    /** From SpeedCameras.located (main thread): a GPS fix -- is a camera coming up? */
    static void gps(Location l) {
        if (!ON) return;
        try {
            warn(l);
        } catch (Throwable t) {
            android.util.Log.w("UA", "blitzer.de: warning", t);
        }
    }

    private static final class Hit {
        final Cam cam;
        final double metres;
        final boolean onRoute;

        Hit(Cam cam, double metres, boolean onRoute) {
            this.cam = cam; this.metres = metres; this.onRoute = onRoute;
        }
    }

    private static void warn(Location l) {
        if (!ALERT) {
            clearWarning();
            return;
        }
        // Speed and heading: the fix's own, or worked out from the last fix 8 m or more away.
        float speed = l.hasSpeed() ? l.getSpeed() : 0f;
        boolean bearingGood = l.hasBearing() && speed >= 2f && (!l.hasBearingAccuracy() || l.getBearingAccuracyDegrees() <= 25f);
        float heading = bearingGood ? l.getBearing() : Float.NaN;
        if (prevFix == null) {
            prevFix = l;
        } else {
            float moved = prevFix.distanceTo(l);
            if (moved >= 8f) {
                long dt = l.getElapsedRealtimeNanos() - prevFix.getElapsedRealtimeNanos();
                if (speed < 0.5f && dt > 0) speed = moved / (dt / 1e9f);
                if (Float.isNaN(heading)) heading = prevFix.bearingTo(l);
                prevFix = l;
            }
        }
        if (speed < 3f && !SpeedCameras.navigatingNow()) {   // about 11 km/h: walking, or parked
            clearWarning();
            return;
        }
        double reach = WARN_METRES[WARN] > 0 ? WARN_METRES[WARN] : Math.max(300, Math.min(1200, speed * 25.0));
        Hit hit = routeHit(l, reach);
        if (hit == null && !Float.isNaN(heading)) hit = headingHit(l, heading, reach);
        if (hit == null) {
            clearWarning();
            return;
        }
        Cam cam = hit.cam;
        String icon = SpeedCameras.emoji(cam.kind), what = title(cam);
        StringBuilder more = new StringBuilder(hit.onRoute ? "On your route" : "Ahead");
        if (cam.reported > 0 && cam.group != G_FIXED) more.append(" · reported ").append(ago(cam.reported));
        boolean mobile = cam.group == G_MOBILE || cam.group == G_TRAILER || cam.group == G_POLICE;
        BlitzerBanner.show(cam.id, icon, what, more.toString(), hit.metres, mobile);
        Ahead.report(Ahead.BLITZER, icon, what, hit.metres);
        long now = SystemClock.elapsedRealtime();
        Long at = warned.get(cam.id);
        if (at == null || now - at > 5 * 60_000L) {
            warned.put(cam.id, now);
            if (warned.size() > 200) warned.values().removeIf(t -> now - t > 10 * 60_000L);
            android.util.Log.i("UA", "blitzer.de ahead: " + what + ", " + Math.round(hit.metres) + " m" + (hit.onRoute ? " on the route" : ""));
            Chime.camera();
            if (FLASH) BlitzerBanner.flash(mobile);
        }
    }

    static void clearWarning() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(BlitzerDe::clearWarning);
            return;
        }
        BlitzerBanner.hide();
        Ahead.none(Ahead.BLITZER);
    }

    /** The next camera on the route within [reach] metres ahead along it, while you are on the route. */
    private static Hit routeHit(Location l, double reach) {
        Route r = ROUTE;
        if (r == null || System.currentTimeMillis() - routeAt > ROUTE_KEEP || r.along.isEmpty()) return null;
        if (progressOn != r) {
            progressOn = r;
            progress = -1;
        }
        List<Integer> near = r.segments.get(tile(l.getLatitude(), l.getLongitude()));
        if (near == null) return null;
        double here = -1, bestScore = Double.MAX_VALUE;
        for (int i : near) {
            double[] p = onSegment(l.getLatitude(), l.getLongitude(), r.line, r.cum, i);
            if (p[0] > 60) continue;
            // Where the route passes the same spot twice, the part nearest the last progress.
            double score = progress < 0 ? p[0] : p[0] + Math.abs(p[1] - progress) * 0.5;
            if (score < bestScore) {
                bestScore = score;
                here = p[1];
            }
        }
        if (here < 0) return null;   // off the route: the heading decides
        progress = here;
        Cam best = null;
        double bestAhead = Double.MAX_VALUE;
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            double ahead = e.getValue() - here;
            if (ahead <= 5 || ahead > reach || ahead >= bestAhead) continue;
            Cam cam = r.cams.get(e.getKey());
            if (cam == null || !shown(cam)) continue;
            best = cam;
            bestAhead = ahead;
        }
        return best == null ? null : new Hit(best, bestAhead, true);
    }

    /** Without a route: the nearest camera within [reach] on the line you are driving along. */
    private static Hit headingHit(Location l, float heading, double reach) {
        Set<Long> keys = new LinkedHashSet<>();
        ring(keys, l.getLatitude(), l.getLongitude(), 1);
        float[] result = new float[2];
        Cam best = null;
        double bestD = Double.MAX_VALUE;
        for (long key : keys) {
            List<Cam> t = TILES.get(key);
            if (t == null) continue;
            for (Cam cam : t) {
                if (!shown(cam)) continue;
                Location.distanceBetween(l.getLatitude(), l.getLongitude(), cam.lat, cam.lng, result);
                double d = result[0];
                if (d > reach || d < 10 || d >= bestD) continue;
                double off = Math.abs(((result[1] - heading) % 360 + 540) % 360 - 180);
                if (off > 45 || d * Math.sin(Math.toRadians(off)) > 70) continue;   // behind, or beside the road
                best = cam;
                bestD = d;
            }
        }
        return best == null ? null : new Hit(best, bestD, false);
    }

    /** From SpeedCameras' lifecycle: the screen the banner goes on. */
    static void activity(Activity a, boolean resumed) {
        BlitzerBanner.activity(a, resumed);
    }

    // ---- names -----------------------------------------------------------------------------------

    /** Blitzer.de's type codes as the kinds of KEY_SHOW; -1 for what is not a control (hazards, archive). */
    static int groupOf(String code) {
        switch (code) {
            case "0": case "1": case "3": case "6": case "7": return G_MOBILE;
            case "ts": return G_TRAILER;
            case "2": case "11": case "110": case "111": return G_RED;
            case "12": case "112": case "113": return G_SECTION;
            case "4": case "5": case "117": return G_POLICE;
            default: return code.matches("1(0[1-9]|1[0-6])") ? G_FIXED : -1;
        }
    }

    private static int kindOf(int group) {
        switch (group) {
            case G_MOBILE: return SpeedCameras.MOBILE;
            case G_TRAILER: return SpeedCameras.SEMI;
            case G_RED: return SpeedCameras.RED_LIGHT;
            case G_SECTION: return SpeedCameras.AVERAGE;
            case G_POLICE: return SpeedCameras.CHECK;
            default: return SpeedCameras.SPEED;
        }
    }

    static String nameOf(String code) {
        switch (code) {
            case "2": case "11": return "Red light check";
            case "3": return "Weight check";
            case "4": return "Police check";
            case "5": return "Alcohol check";
            case "6": return "Distance check";
            case "12": case "112": case "113": return "Section control";
            case "ts": return "Speed camera trailer";
            case "101": return "Distance camera";
            case "102": return "Dummy camera";
            case "103": return "Access camera";
            case "104": return "Lane camera";
            case "105": return "Entry camera";
            case "106": return "Crosswalk camera";
            case "107": case "116": return "Speed camera";
            case "108": return "Weight camera";
            case "109": return "Height camera";
            case "110": return "Red light and speed camera";
            case "111": return "Red light camera";
            case "114": return "Tunnel camera";
            case "115": return "Overtaking camera";
            case "117": return "Police checkpoint";
            default: return "Mobile speed trap";
        }
    }

    private static String listName(int kind) {
        if (kind == SpeedCameras.MOBILE) return "Mobile speed traps";
        if (kind == SpeedCameras.SEMI) return "Speed camera trailers";
        if (kind == SpeedCameras.RED_LIGHT) return "Red light cameras";
        if (kind == SpeedCameras.AVERAGE) return "Section control";
        if (kind == SpeedCameras.CHECK) return "Police checks";
        return "Fixed speed cameras";
    }

    /** "Mobile speed trap · 50 km/h" */
    static String title(Cam cam) {
        return cam.vmax > 0 ? nameOf(cam.code) + " · " + cam.vmax + " km/h" : nameOf(cam.code);
    }

    /** "Blitzer.de · reported 25 min ago · confirmed · Hauptstraße, Berlin" */
    static String details(Cam cam) {
        StringBuilder b = new StringBuilder("Blitzer.de");
        if (cam.reported > 0) b.append(" · reported ").append(ago(cam.reported));
        if (cam.confirmed && cam.group != G_FIXED) b.append(" · confirmed");
        if (!cam.where.isEmpty()) b.append(" · ").append(cam.where);
        return b.toString();
    }

    private static String ago(long at) {
        long min = Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        if (min < 1) return "just now";
        if (min < 60) return min + " min ago";
        if (min < 24 * 60) return (min / 60) + " h ago";
        return new SimpleDateFormat("d MMM", Locale.ROOT).format(new Date(at));
    }

    private static String clock(long at) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        return String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }

    // ---- Maps open or not --------------------------------------------------------------------------

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!ON || !SpeedCameras.foreground()) return;
            pump();
            MAIN.postDelayed(this, 30_000L);
        }
    };

    private static final Runnable VIEW_POLL = new Runnable() {
        @Override public void run() {
            if (!ON || !FOLLOW || !SpeedCameras.foreground()) return;
            try {
                readView();
            } catch (Throwable t) {
                android.util.Log.w("UA", "blitzer.de: map view", t);
            }
            if (spec() != null) MAIN.postDelayed(this, 1000L);   // no hook in this build: nothing to read
        }
    };

    /** From SpeedCameras.listen and refresh: Maps came to the front or went away, or a setting changed. */
    static void foreground() {
        MAIN.post(() -> {
            MAIN.removeCallbacks(TICK);
            MAIN.removeCallbacks(VIEW_POLL);
            if (!ON || !SpeedCameras.foreground()) return;
            MAIN.post(TICK);
            if (FOLLOW) MAIN.postDelayed(VIEW_POLL, 500L);
        });
    }

    /** Tapped in Customization: ask again now. */
    static void retryNow() {
        retryAt = 0;
        failures = 0;
        budgetPause = false;
        pump();
    }

    // ---- what is going on, for Customization ---------------------------------------------------

    static String status() {
        if (!ON) return "Off";
        long now = System.currentTimeMillis();
        int loaded = 0;
        for (List<Cam> t : TILES.values()) for (Cam cam : t) if (shown(cam)) loaded++;
        StringBuilder b = new StringBuilder();
        if (loaded == 0 && focus() == null) b.append("Waiting for your location or the map");
        else b.append(loaded == 1 ? "1 camera" : loaded + " cameras").append(" loaded");
        if (lastSuccess > 0) b.append(" · updated ").append(clock(lastSuccess));
        if (asking != null) b.append(" · downloading from ").append(asking);
        long wait = retryAt - now;
        if (wait > 0) {
            long sec = (wait + 999) / 1000;
            String in = sec < 60 ? sec + " seconds" : (sec + 59) / 60 + " minutes";
            if (budgetPause) b.append(" · pausing to stay under blitzer.de's request limit; again in ").append(in);
            else b.append(" · the server did not answer")
                    .append(lastError != null ? " (" + lastError + ")" : "")
                    .append("; trying again in ").append(in).append(", or tap to try now");
        }
        b.append("\nPins: ");
        if (!MAP) b.append("off");
        else if (pinsAt == 0) b.append("Maps has not asked for its place pins yet; open the map once");
        else {
            b.append(drawn).append(" on the map");
            if (pinsPicked > drawn) b.append(", ").append(pinsPicked - drawn).append(" not taken by Maps");
            b.append(" (Maps shows its place pins from about town zoom in)");
        }
        b.append("\nWarnings: ");
        if (!ALERT) b.append("off");
        else {
            b.append(WARN_LABELS[WARN]);
            if (!onRoute.isEmpty() && now - routeAt < ROUTE_KEEP) b.append(" · ").append(onRoute.size()).append(" on your route");
        }
        if (FOLLOW) b.append("\nFollowing the map: ").append(viewState);
        return b.toString();
    }

    // ---- where the map looks (BlitzerView) --------------------------------------------------------

    private static final class View {
        final double lat, lng, latSpan, lngSpan;
        final float zoom;
        final long at;

        View(double lat, double lng, float zoom, double latSpan, double lngSpan, long at) {
            this.lat = lat; this.lng = lng; this.zoom = zoom; this.latSpan = latSpan; this.lngSpan = lngSpan; this.at = at;
        }
    }

    private static volatile View view;
    private static volatile String viewState = "waiting for the map";
    private static String[][] spec;
    private static boolean specRead;
    private static final long[] seenAt = new long[BlitzerView.SLOTS];
    /** Per slot: how its target's position is read, once matched with your location; null until then. */
    private static final String[] how = new String[BlitzerView.SLOTS];
    private static final boolean[] howLoaded = new boolean[BlitzerView.SLOTS];
    private static final Field[] zoomFields = new Field[BlitzerView.SLOTS], targetFields = new Field[BlitzerView.SLOTS];

    /** The patch's description of the hooked classes: per slot {class, zoom field, target field}; null when none. */
    private static String[][] spec() {
        if (!specRead) {
            specRead = true;
            String s = BlitzerView.fields();
            if (s != null && !s.isEmpty()) {
                String[] parts = s.split("\\|");
                spec = new String[parts.length][];
                for (int i = 0; i < parts.length; i++) {
                    String[] f = parts[i].split(",", -1);
                    spec[i] = new String[]{f[0], f.length > 1 ? f[1] : "", f.length > 2 ? f[2] : ""};
                }
            }
        }
        return spec;
    }

    /** Main thread, about once a second: the newest camera position, if the map moved. */
    private static void readView() {
        String[][] sp = spec();
        if (sp == null) {
            viewState = "not available in this Maps build, so they load around you, along your route and around places you open";
            return;
        }
        Context c = Shapes.appContext();
        int slots = Math.min(sp.length, BlitzerView.SLOTS);
        boolean any = false, unmatched = false;
        for (int i = 0; i < slots; i++) {
            long at = BlitzerView.AT[i];
            if (at == 0) continue;
            any = true;
            if (at == seenAt[i]) continue;
            Object pos = BlitzerView.LAST[i];
            if (pos == null) continue;
            seenAt[i] = at;
            if (c != null && !howLoaded[i]) {
                howLoaded[i] = true;
                String saved = prefs(c).getString("blitzer_view_" + i, null);
                if (saved != null && saved.startsWith(sp[i][0] + "#")) how[i] = saved.substring(sp[i][0].length() + 1);
            }
            double[] got = position(i, sp[i], pos, c);
            if (got == null) {
                if (how[i] == null) unmatched = true;
                continue;
            }
            viewChanged(got[0], got[1], (float) got[2], at);
            viewState = "following the map";
            return;
        }
        if (!any) viewState = "waiting for the map";
        else if (unmatched && view == null) viewState = "waiting to match the map with your location (tap the my-location button once)";
    }

    private static void viewChanged(double lat, double lng, float zoom, long at) {
        DisplayMetrics dm = Resources.getSystem().getDisplayMetrics();
        double wDp = dm.widthPixels / dm.density, hDp = dm.heightPixels / dm.density;
        double world = 256 * Math.pow(2, zoom);
        double lngSpan = wDp / world * 360, latSpan = hDp / world * 360 * Math.cos(Math.toRadians(lat));
        View before = view;
        view = new View(lat, lng, zoom, latSpan, lngSpan, at);
        boolean moved = before == null || Math.abs(before.zoom - zoom) >= 0.75
                || Math.abs(before.lat - lat) > latSpan * 0.25 || Math.abs(before.lng - lng) > lngSpan * 0.25;
        if (moved) {
            redraw();
            pump();
        }
    }

    /** {lat, lng, zoom} of a camera position, or null when it cannot be read (yet). */
    private static double[] position(int slot, String[] sp, Object pos, Context c) {
        try {
            if (zoomFields[slot] == null) {
                Class<?> cls = classNamed(pos.getClass(), sp[0]);
                if (cls == null) return null;
                zoomFields[slot] = declared(cls, sp[1].isEmpty() ? "q" : sp[1]);
                if (!sp[2].isEmpty()) targetFields[slot] = declared(cls, sp[2]);
                if (zoomFields[slot] == null) return null;
            }
            float zoom = zoomFields[slot].getFloat(pos);
            if (!(zoom >= 2f && zoom <= 21f)) return null;
            List<Object> targets = new ArrayList<>();
            if (targetFields[slot] != null) targets.add(targetFields[slot].get(pos));
            else for (Field f : instanceFields(pos.getClass())) if (!f.getType().isPrimitive()) targets.add(f.get(pos));
            Location gps = SpeedCameras.lastLocation();
            boolean gpsFresh = gps != null && SystemClock.elapsedRealtimeNanos() - gps.getElapsedRealtimeNanos() < 180_000_000_000L;
            for (int ti = 0; ti < targets.size(); ti++) {
                Object t = targets.get(ti);
                if (t == null) continue;
                List<Candidate> cands = candidates(t);
                String key = (targetFields[slot] != null ? "" : "t" + ti + "/");
                if (how[slot] != null) {
                    for (Candidate k : cands) if ((key + k.id).equals(how[slot])) return new double[]{k.lat, k.lng, zoom};
                    continue;
                }
                if (gpsFresh) {
                    Candidate best = null;
                    float[] d = new float[1];
                    float bestD = Float.MAX_VALUE;
                    for (Candidate k : cands) {
                        Location.distanceBetween(gps.getLatitude(), gps.getLongitude(), k.lat, k.lng, d);
                        if (d[0] < bestD) {
                            bestD = d[0];
                            best = k;
                        }
                    }
                    if (best != null && bestD < 3000) {
                        how[slot] = key + best.id;
                        if (c != null) prefs(c).edit().putString("blitzer_view_" + slot, sp[0] + "#" + how[slot]).apply();
                        android.util.Log.i("UA", "blitzer.de: map view read as " + how[slot] + " in " + sp[0]);
                        return new double[]{best.lat, best.lng, zoom};
                    }
                } else {
                    // Without a location to match: only a position that calls itself "lat/lng".
                    for (Candidate k : cands) if ("s".equals(k.id)) return new double[]{k.lat, k.lng, zoom};
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("UA", "blitzer.de: map view", t);
        }
        return null;
    }

    private static final class Candidate {
        final String id;
        final double lat, lng;

        Candidate(String id, double lat, double lng) {
            this.id = id; this.lat = lat; this.lng = lng;
        }
    }

    /** Every reading of [t] that makes a position: its "lat/lng: (..)" text, pairs of doubles, of ints (E7, world units), of getters. */
    private static List<Candidate> candidates(Object t) {
        List<Candidate> out = new ArrayList<>();
        String s = String.valueOf(t);
        int open = s.indexOf("lat/lng: (");
        if (open >= 0) {
            int comma = s.indexOf(',', open), close = s.indexOf(')', comma);
            if (comma > 0 && close > comma) {
                try {
                    add(out, "s", Double.parseDouble(s.substring(open + 10, comma).trim()), Double.parseDouble(s.substring(comma + 1, close).trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        List<Field> doubles = new ArrayList<>(), ints = new ArrayList<>();
        for (Field f : instanceFields(t.getClass())) {
            if (f.getType() == double.class && doubles.size() < 4) doubles.add(f);
            else if (f.getType() == int.class && ints.size() < 4) ints.add(f);
        }
        try {
            for (Field a : doubles) for (Field b : doubles) {
                if (a != b) add(out, "d:" + a.getName() + "," + b.getName(), a.getDouble(t), b.getDouble(t));
            }
            double world = 1 << 30;
            for (Field a : ints) for (Field b : ints) {
                if (a == b) continue;
                int x = a.getInt(t), y = b.getInt(t);
                String names = a.getName() + "," + b.getName();
                add(out, "e:" + names, y / 1e7, x / 1e7);
                add(out, "m:" + names, mercator(y, world), x * 360.0 / world);
                add(out, "n:" + names, mercator(-y, world), x * 360.0 / world);
            }
        } catch (IllegalAccessException ignored) {
        }
        if (out.isEmpty()) {
            List<Method> getters = new ArrayList<>();
            for (Method m : t.getClass().getDeclaredMethods()) {
                if (m.getReturnType() == double.class && m.getParameterTypes().length == 0 && !Modifier.isStatic(m.getModifiers())) {
                    m.setAccessible(true);
                    getters.add(m);
                    if (getters.size() >= 4) break;
                }
            }
            try {
                for (Method a : getters) for (Method b : getters) {
                    if (a != b) add(out, "g:" + a.getName() + "," + b.getName(), (Double) a.invoke(t), (Double) b.invoke(t));
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private static double mercator(double y, double world) {
        return Math.toDegrees(Math.atan(Math.sinh(y / world * 2 * Math.PI)));
    }

    private static void add(List<Candidate> out, String id, double lat, double lng) {
        if (Double.isNaN(lat) || Double.isNaN(lng) || Math.abs(lat) > 85.1 || Math.abs(lng) > 180) return;
        if (Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6) return;
        out.add(new Candidate(id, lat, lng));
    }

    /** [cls] or the superclass of it that the patch named ("Lbjow;"). */
    private static Class<?> classNamed(Class<?> cls, String descriptor) {
        String name = descriptor.startsWith("L") && descriptor.endsWith(";")
                ? descriptor.substring(1, descriptor.length() - 1).replace('/', '.') : descriptor;
        for (Class<?> k = cls; k != null; k = k.getSuperclass()) if (k.getName().equals(name)) return k;
        return null;
    }

    private static Field declared(Class<?> cls, String name) {
        try {
            Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /** [cls]'s instance fields and its superclasses', up to the framework's. */
    private static List<Field> instanceFields(Class<?> cls) {
        List<Field> out = new ArrayList<>();
        for (Class<?> k = cls; k != null && !k.getName().startsWith("java.") && !k.getName().startsWith("android."); k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                out.add(f);
            }
        }
        return out;
    }
}
