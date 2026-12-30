package org.ungoogled.ui;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Waze's alerts on Maps' own map -- police, crashes, hazards, traffic jams, closures, speed cameras --
 * as pins, with a chime and a note as one comes up ahead, from a Waze running on the same phone.
 *
 * Waze keeps a list of the alerts it is about to warn about, around the car and along its route.
 * Patched with Share alerts with Maps it broadcasts that list on the phone (org.ungoogled.waze.ALERTS)
 * each time it changes and once a minute besides; this receives it, and asks for it
 * (org.ungoogled.waze.ALERTS_REQUEST) when switched on, as Maps starts and as it comes back on screen,
 * so the pins need not wait for Waze's next minute. Off until switched on in Waze
 * Features. Waze has to be signed in and open -- in the background is enough -- with a GPS fix of its
 * own. Which kinds show is chosen in Waze alert types, police alone to begin with; the list is dropped
 * three minutes after the last word from Waze. An alert is "ahead" by the speed cameras' test: on the
 * line you are driving along, within the distance Waze itself would warn at.
 *
 * The broadcast's "from" extra need not be Waze (issue #343): any patched app may send the same
 * org.ungoogled.waze.ALERTS format (the ids "Blitzer.de" and the like), and each sender's list is kept
 * apart -- its own 3-minute expiry, its own ids -- so one sender's update never wipes another's pins; the
 * map and the chime see the union, with same-kind alerts from different senders within DEDUPE_METERS of
 * each other counted once. A broadcast with no "from" is still read as Waze, as before this.
 */
public final class WazeAlerts {
    private WazeAlerts() {}

    /** The broadcast Waze's bridge sends; its extras are described in the Waze extension (Bridge). */
    public static final String ACTION = "org.ungoogled.waze.ALERTS";
    /** To Waze's bridge: send the list now. */
    static final String ACTION_REQUEST = "org.ungoogled.waze.ALERTS_REQUEST";
    /** Back on screen with nothing from Waze for this long: ask again. */
    private static final long ASK_AFTER_MS = 30_000L;
    public static final String KEY_ON = "waze_alerts";
    public static final String KEY_MAP = "waze_alerts_map";
    public static final String KEY_CHIME = "waze_alerts_chime";
    public static final String KEY_KINDS = "waze_alerts_kinds";
    /** Issue #207: start Waze in the background while Maps is open (or navigating). */
    public static final String KEY_START = "waze_alerts_start";
    /**
     * To Waze's bridge, as the action of a bind of Waze's AIDLService (exported in Waze's own manifest). A Waze
     * patched since #207's fix also answers it as an intent filter, so Maps finds it under any package name.
     */
    static final String ACTION_WAKE = "org.ungoogled.waze.WAKE";
    /** Waze's own package and the service its bridge listens on, for a Waze found by neither of the above. */
    private static final String WAZE = "com.waze", WAZE_SERVICE = "com.waze.AIDLService";
    /** The package the last alerts came from: Waze, whatever it is called. */
    private static final String KEY_FROM = "waze_alerts_from";

    /** The kinds Waze alert types offers; Waze's own alert types (AlerterType numbers) are grouped into them. */
    static final int POLICE = 0, CRASH = 1, HAZARD = 2, JAM = 3, CLOSURE = 4, CAMERA = 5, OTHER = 6;
    static final String[] KIND_LABELS = {
            "Police", "Crashes", "Hazards", "Traffic jams", "Road closures and construction", "Speed cameras", "Everything else",
    };
    private static final String[] KIND_NAMES = {"Police", "Crash", "Hazard", "Traffic jam", "Road closure", "Speed camera", "Waze alert"};
    private static final String[] KIND_EMOJI = {
            "👮",         // police officer
            "💥",         // collision
            "⚠️",         // warning sign
            "🚗",         // car
            "🚧",         // construction
            "📷",         // camera
            "❗",               // exclamation mark
    };
    static final int DEFAULT_KINDS = 1 << POLICE;
    /** Without a word from Waze for this long the alerts are dropped: Waze was closed. */
    private static final long STALE_MS = 3 * 60 * 1000L;

    /** Receiving at all; the alerts as pins; the chime for one ahead; Waze started with Maps. */
    static volatile boolean ON, MAP, CHIME, START;
    static volatile int KINDS = DEFAULT_KINDS;

    static final class Alert {
        /** The sender's own package (WAZE for a broadcast with no "from"), and its id -- not unique alone. */
        final String from, id, title, description;
        final int type, kind, trigger;
        final double lat, lng;

        Alert(String from, String id, int type, double lat, double lng, int trigger, String title, String description) {
            this.from = from; this.id = id; this.type = type; this.kind = kind(type); this.lat = lat; this.lng = lng;
            this.trigger = trigger; this.title = title; this.description = description;
        }

        /** Unique across every source, unlike [id] alone (issue #343: two senders could reuse the same id). */
        String key() {
            return from + "\u0000" + id;
        }
    }

    /**
     * One sender's own list, kept apart from every other sender's (issue #343): Waze and, say, a patched
     * Blitzer.de each broadcast their own full snapshot, and one's update must not wipe the other's pins.
     * Keyed by the broadcast's "from" package -- WAZE when it sends none, as a Waze from before this patch
     * does -- with its own kept-alerts, received time/count and 3-minute expiry, all independent.
     */
    private static final class Source {
        final String from;
        volatile List<Alert> alerts = Collections.emptyList();
        volatile List<Alert> kept = Collections.emptyList();
        final Map<String, Long> keptSince = new HashMap<>();
        volatile long receivedAt;
        volatile int receivedCount;
        final Runnable expire;

        Source(String from) {
            this.from = from;
            expire = () -> {
                if (SystemClock.elapsedRealtime() - receivedAt >= STALE_MS) {
                    dropSource(from, "nothing from " + sourceLabel(from) + " for 3 minutes");
                }
            };
        }
    }

    /** Main thread only: every sender currently reporting, in the order first heard from. */
    private static final Map<String, Source> sources = new LinkedHashMap<>();

    /** The source for a broadcast's "from" extra, creating it if this is the first word from it. */
    private static Source source(String from) {
        String key = from == null || from.isEmpty() ? WAZE : from;
        Source s = sources.get(key);
        if (s == null) sources.put(key, s = new Source(key));
        return s;
    }

    /** The union of every source's current alerts, deduplicated; what the map and the chime read. */
    private static volatile List<Alert> alerts = Collections.emptyList();
    /**
     * Alerts a source has stopped tracking that are still ahead: Waze drops an alert from its list as soon as its own
     * warning ends ("EndAlertDescriptor ... removing from repository"), which for a speed bump is a few seconds after
     * it warned, long before the car gets there. Kept on the map until passed, at most KEEP_MS; never chimed again.
     * The union of every source's own kept list, deduplicated the same way as [alerts].
     */
    private static volatile List<Alert> kept = Collections.emptyList();
    private static final long KEEP_MS = 3 * 60 * 1000L;
    /** Kept no farther away than this. */
    private static final double KEEP_METERS = 2000.0;
    /** Same kind within this many metres, reported by different sources, count as the one alert. */
    private static final double DEDUPE_METERS = 100.0;
    /** Last broadcast received from any source: resumed-screen "ask again" only, not a per-source value. */
    private static volatile long lastReceivedAt;
    private static final Map<String, Long> alerted = new HashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile Location last;
    private static Location previous;
    private static boolean navigating, listening, tracking, registered;
    private static Context host;
    private static int resumed;

    /** Waze's AlerterType number to one of the kinds above. */
    static int kind(int type) {
        switch (type) {
            case 1: return POLICE;
            case 2: return CRASH;
            case 5: case 19: case 20: case 21: case 26: return HAZARD;   // hazard, blocked lane, bad weather, permanent hazard, animal
            case 3: case 4: case 32: return JAM;                        // jam, traffic info, sudden slowdown
            case 7: case 12: return CLOSURE;                            // construction, closure
            case 10: return CAMERA;
            default: return OTHER;
        }
    }

    // ---- settings ----------------------------------------------------------------------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return Shapes.wazeAlertsPatched() && prefs(c).getBoolean(KEY_ON, false);
    }

    public static boolean onMap(Context c) {
        return prefs(c).getBoolean(KEY_MAP, true);
    }

    public static boolean chime(Context c) {
        return prefs(c).getBoolean(KEY_CHIME, true);
    }

    public static int kinds(Context c) {
        return prefs(c).getInt(KEY_KINDS, DEFAULT_KINDS);
    }

    public static boolean startWaze(Context c) {
        return prefs(c).getBoolean(KEY_START, false);
    }

    public static void setStartWaze(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_START, on).commit();
        refresh(c);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ON, on).commit();
        refresh(c);
        SavedOnMap.refresh();
    }

    public static void setOnMap(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_MAP, on).commit();
        refresh(c);
        SavedOnMap.refresh();
    }

    public static void setChime(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_CHIME, on).commit();
        refresh(c);
    }

    public static void setKinds(Context c, int mask) {
        prefs(c).edit().putInt(KEY_KINDS, mask).commit();
        refresh(c);
        SavedOnMap.refresh();
    }

    /** "Police, Crashes": the kinds ticked, or "None". */
    static String kindsSummary(Context c) {
        int mask = kinds(c);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < KIND_LABELS.length; i++) {
            if ((mask & (1 << i)) == 0) continue;
            if (out.length() > 0) out.append(", ");
            out.append(KIND_LABELS[i]);
        }
        return out.length() == 0 ? "None" : out.toString();
    }

    /** At every Activity attach and after a change in Waze & external data source: re-reads the settings. */
    static void refresh(Context c) {
        ON = enabled(c);
        MAP = ON && onMap(c);
        CHIME = ON && chime(c);
        START = ON && startWaze(c);
        KINDS = kinds(c);
        Context app = c.getApplicationContext();
        if (!tracking && app instanceof Application) {
            tracking = true;
            ((Application) app).registerActivityLifecycleCallbacks(new Lifecycle());
        }
        if (ON) Ahead.track(app);
        MAIN.post(() -> {
            receiver(app);
            listen();
            wake();
        });
    }

    /** From the navigation camera hook: about once a second while guidance runs, false when it ends. */
    static void navigating(boolean on) {
        if (navigating == on) return;
        MAIN.post(() -> {
            navigating = on;
            listen();
            wake();
        });
    }

    // ---- Waze started with Maps (issue #207) -------------------------------------------

    private static ServiceConnection waze;
    private static int started;

    /**
     * Main thread: bound to Waze while Maps is on screen or navigating, with Start Waze with Maps on. The bind
     * starts Waze's process and its bridge starts Waze itself (patched with Share alerts with Maps); a bound
     * Waze counts as in the foreground, and with BIND_INCLUDE_CAPABILITIES it may use location as Maps does.
     */
    private static void wake() {
        Context c = Shapes.appContext();
        if (c == null) return;
        boolean want = START && (started > 0 || navigating);
        if (want == (waze != null)) return;
        try {
            if (want) {
                ServiceConnection conn = new ServiceConnection() {
                    @Override public void onServiceConnected(ComponentName n, IBinder b) {
                        android.util.Log.i("UA", "waze alerts: Waze started");
                        // Waze's bridge is up with its process; its engine follows. Ask now and once it is online.
                        MAIN.postDelayed(WazeAlerts::ask, 2_000L);
                        MAIN.postDelayed(WazeAlerts::ask, 20_000L);
                    }
                    @Override public void onServiceDisconnected(ComponentName n) {
                        android.util.Log.i("UA", "waze alerts: Waze closed");
                    }
                };
                ComponentName service = wazeService(c);
                if (service == null) {
                    android.util.Log.i("UA", "waze alerts: no Waze to start");
                    return;
                }
                int flags = Context.BIND_AUTO_CREATE;
                if (Build.VERSION.SDK_INT >= 30) flags |= Context.BIND_INCLUDE_CAPABILITIES;
                Intent i = new Intent(ACTION_WAKE).setComponent(service).putExtra("from", c.getPackageName());
                if (c.bindService(i, conn, flags)) {
                    android.util.Log.i("UA", "waze alerts: starting " + service.getPackageName());
                    waze = conn;
                } else {
                    try {
                        c.unbindService(conn);
                    } catch (Throwable ignored) {
                    }
                    android.util.Log.i("UA", "waze alerts: Waze is not installed");
                }
            } else {
                c.unbindService(waze);
                waze = null;
            }
        } catch (Throwable t) {
            waze = null;
            android.util.Log.w("UA", "waze alerts: start Waze", t);
        }
    }

    /**
     * Waze's wake-up service under whatever package name Waze has: the one answering ACTION_WAKE; else (a Waze
     * patched before that, or a root mount install, whose stock manifest has no such filter) AIDLService in the
     * package the last alerts came from, or in Waze's own package. Null when none is installed (or visible).
     */
    static ComponentName wazeService(Context c) {
        PackageManager pm = c.getPackageManager();
        try {
            for (android.content.pm.ResolveInfo r : pm.queryIntentServices(new Intent(ACTION_WAKE), 0)) {
                if (r.serviceInfo != null && r.serviceInfo.exported) return new ComponentName(r.serviceInfo.packageName, r.serviceInfo.name);
            }
        } catch (Throwable ignored) {
        }
        for (String pkg : new String[] {prefs(c).getString(KEY_FROM, null), WAZE}) {
            if (pkg == null || pkg.isEmpty()) continue;
            try {
                ComponentName n = new ComponentName(pkg, WAZE_SERVICE);
                if (pm.getServiceInfo(n, 0).exported) return n;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * True only if [pkg] genuinely hosts Waze's own bridge service: the broadcast's "from" extra is just a
     * self-reported string (any sender could put "com.waze" there), so before it is trusted to drive Start
     * Waze with Maps (issue #343's third point) it must structurally check out the way {@link #wazeService}
     * already resolves a real Waze -- answering ACTION_WAKE, or exporting AIDLService under that package.
     */
    private static boolean isWaze(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) return false;
        // No shortcut for pkg.equals(WAZE): the literal string "com.waze" is exactly what an
        // impersonator would send, so it must pass the same structural check as any other name.
        try {
            PackageManager pm = c.getPackageManager();
            for (android.content.pm.ResolveInfo r : pm.queryIntentServices(new Intent(ACTION_WAKE), 0)) {
                if (r.serviceInfo != null && pkg.equals(r.serviceInfo.packageName)) return true;
            }
            return pm.getServiceInfo(new ComponentName(pkg, WAZE_SERVICE), 0).exported;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** For Waze & external data source: why Start Waze with Maps can't be used now, or null. */
    static String startUnusable(Context c) {
        if (!Shapes.wazeAlertsPatched()) return "Needs Maps patched with Waze alerts";
        if (!enabled(c)) return "Turn on Alerts from Waze first";
        if (wazeService(c) == null) return "Needs Waze patched with Share alerts with Maps";
        return null;
    }

    // ---- the list from Waze ------------------------------------------------------------

    /** Main thread: registered while switched on, on the Application, so it outlives any one screen. */
    private static void receiver(Context app) {
        if (ON == registered) return;
        try {
            if (ON) {
                IntentFilter f = new IntentFilter(ACTION);
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(RECEIVER, f, Context.RECEIVER_EXPORTED);
                else app.registerReceiver(RECEIVER, f);
                host = app;
                registered = true;
                ask();
            } else {
                if (host != null) host.unregisterReceiver(RECEIVER);
                host = null;
                lastReceivedAt = 0;
                clearAll("switched off");
            }
            registered = ON;
        } catch (Throwable t) {
            android.util.Log.w("UA", "waze alerts: receiver", t);
        }
    }

    private static final BroadcastReceiver RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent in) {
            try {
                received(in);
            } catch (Throwable t) {
                android.util.Log.w("UA", "waze alerts", t);
            }
        }
    };

    /** Main thread: the whole list one sender is tracking now, in place of that sender's last one. */
    private static void received(Intent in) {
        if (!ON) return;
        int[] type = in.getIntArrayExtra("type"), lat = in.getIntArrayExtra("lat"), lng = in.getIntArrayExtra("lng");
        int[] trigger = in.getIntArrayExtra("trigger");
        String[] id = in.getStringArrayExtra("id"), title = in.getStringArrayExtra("title");
        String[] description = in.getStringArrayExtra("description");
        if (type == null || lat == null || lng == null || lat.length != type.length || lng.length != type.length) return;
        Source src = source(in.getStringExtra("from"));
        List<Alert> out = new ArrayList<>(type.length);
        for (int i = 0; i < type.length; i++) {
            if (lat[i] == 0 && lng[i] == 0) continue;
            out.add(new Alert(src.from, at(id, i, lat[i] + "," + lng[i]), type[i], lat[i] / 1e6, lng[i] / 1e6,
                    trigger != null && i < trigger.length ? trigger[i] : 0, at(title, i, ""), at(description, i, "")));
        }
        keep(src, out);
        src.alerts = Collections.unmodifiableList(out);
        src.receivedAt = lastReceivedAt = SystemClock.elapsedRealtime();
        src.receivedCount = out.size();
        android.util.Log.i("UA", "waze alerts: " + out.size() + " from " + src.from);
        // KEY_FROM drives Start Waze with Maps -- only trust it once the sender checks out as really Waze.
        if (host != null && isWaze(host, src.from) && !src.from.equals(prefs(host).getString(KEY_FROM, null))) {
            prefs(host).edit().putString(KEY_FROM, src.from).apply();
        }
        MAIN.removeCallbacks(src.expire);
        if (!out.isEmpty()) MAIN.postDelayed(src.expire, STALE_MS + 1000L);
        recombine();
        if (MAP) SavedOnMap.refresh();
        Location l = last;
        // With a fresh fix, one of the new alerts may already be right ahead.
        if (l != null && SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() < 15_000_000_000L) alert(l);
    }

    /** Recomputes the drawn/chimed union from every live source's alerts and kept lists, deduplicated. */
    private static void recombine() {
        List<Alert> allAlerts = new ArrayList<>(), allKept = new ArrayList<>();
        for (Source s : sources.values()) {
            allAlerts.addAll(s.alerts);
            allKept.addAll(s.kept);
        }
        alerts = Collections.unmodifiableList(dedupe(allAlerts));
        kept = Collections.unmodifiableList(dedupe(allKept));
    }

    /** Alerts of the same kind within DEDUPE_METERS of an earlier one in the list are dropped (first wins). */
    private static List<Alert> dedupe(List<Alert> in) {
        if (in.size() < 2) return in;
        List<Alert> out = new ArrayList<>(in.size());
        float[] r = new float[2];
        outer:
        for (Alert a : in) {
            for (Alert b : out) {
                if (b.kind != a.kind) continue;
                Location.distanceBetween(a.lat, a.lng, b.lat, b.lng, r);
                if (r[0] <= DEDUPE_METERS) continue outer;
            }
            out.add(a);
        }
        return out;
    }

    /** Asks Waze's bridge for its list now; it answers only while Waze runs. Main thread. */
    static void ask() {
        Context c = host;
        if (c == null || !ON) return;
        try {
            c.sendBroadcast(new Intent(ACTION_REQUEST)
                    .putExtra("from", c.getPackageName())
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND | Intent.FLAG_INCLUDE_STOPPED_PACKAGES));
        } catch (Throwable t) {
            android.util.Log.w("UA", "waze alerts: ask", t);
        }
    }

    /** For Waze & external data source: the last word from Waze (and any other source), in a line. */
    static String status() {
        if (!ON) return "Off";
        if (sources.isEmpty()) return "Nothing from Waze yet. Waze sends its alerts while it is open; tap to ask again";
        if (sources.size() == 1) return sourceStatus(sources.values().iterator().next());
        StringBuilder out = new StringBuilder();
        for (Source s : sources.values()) {
            if (out.length() > 0) out.append("; ");
            out.append(sourceStatus(s));
        }
        return out.toString();
    }

    /** "3 alerts from Waze, just now" -- the same wording as before this source had company. */
    private static String sourceStatus(Source s) {
        int n = s.receivedCount, shown = 0;
        for (Alert a : s.alerts) if ((KINDS & (1 << a.kind)) != 0) shown++;
        String count = n == 1 ? "1 alert" : n + " alerts";
        if (n > 0 && shown != n) count += ", " + shown + " of the types chosen";
        return count + " from " + sourceLabel(s.from) + ", " + ago(SystemClock.elapsedRealtime() - s.receivedAt);
    }

    /** "Waze" for Waze's own package, else the sender's raw package name. */
    private static String sourceLabel(String pkg) {
        return WAZE.equals(pkg) ? "Waze" : pkg;
    }

    /** "just now", "40 seconds ago", "3 minutes ago". */
    static String ago(long ms) {
        long s = ms / 1000;
        if (s < 5) return "just now";
        if (s < 60) return s + " seconds ago";
        long m = s / 60;
        return m == 1 ? "a minute ago" : m + " minutes ago";
    }

    private static String at(String[] a, int i, String fallback) {
        return a != null && i < a.length && a[i] != null ? a[i] : fallback;
    }

    /** Main thread: the alerts of [s]'s last list that are not in [now] and still ahead join [s]'s kept ones. */
    private static void keep(Source s, List<Alert> now) {
        Map<String, Alert> next = new HashMap<>();
        for (Alert a : s.kept) next.put(a.id, a);
        for (Alert a : s.alerts) next.put(a.id, a);
        for (Alert a : now) next.remove(a.id);
        long t = SystemClock.elapsedRealtime();
        List<Alert> out = new ArrayList<>();
        for (Alert a : next.values()) {
            Long since = s.keptSince.get(a.id);
            if (since == null) s.keptSince.put(a.id, since = t);
            if (t - since < KEEP_MS && !passed(a, last)) out.add(a);
        }
        s.keptSince.keySet().retainAll(next.keySet());
        s.kept = Collections.unmodifiableList(out);
    }

    /** Behind the car, or too far away to matter; not known without a fix. */
    private static boolean passed(Alert a, Location l) {
        if (l == null) return false;
        float[] r = new float[2];
        Location.distanceBetween(l.getLatitude(), l.getLongitude(), a.lat, a.lng, r);
        if (r[0] > KEEP_METERS) return true;
        float heading = lastHeading;
        if (Float.isNaN(heading) || r[0] < 40) return false;
        return Math.abs(((r[1] - heading) % 360 + 540) % 360 - 180) > 100;
    }

    /** Main thread, at each fix: every source's kept alerts passed or too old are dropped, and the map follows. */
    private static void prune(Location l) {
        boolean changed = false;
        for (Source s : sources.values()) {
            List<Alert> list = s.kept;
            if (list.isEmpty()) continue;
            long t = SystemClock.elapsedRealtime();
            List<Alert> out = new ArrayList<>(list.size());
            for (Alert a : list) {
                Long since = s.keptSince.get(a.id);
                if (since != null && t - since < KEEP_MS && !passed(a, l)) out.add(a);
                else s.keptSince.remove(a.id);
            }
            if (out.size() != list.size()) {
                s.kept = Collections.unmodifiableList(out);
                changed = true;
            }
        }
        if (!changed) return;
        recombine();
        android.util.Log.i("UA", "waze alerts: " + kept.size() + " kept");
        if (MAP) SavedOnMap.refresh();
    }

    /** One source's own expiry (its 3 minutes are up) or Waze & external data source turning everything off. */
    private static void dropSource(String key, String why) {
        Source s = sources.remove(key);
        if (s == null) return;
        MAIN.removeCallbacks(s.expire);
        android.util.Log.i("UA", "waze alerts: dropped (" + sourceLabel(key) + "), " + why);
        recombine();
        Location l = last;
        if (l != null) {
            try {
                alert(l);
            } catch (Throwable ignored) {
            }
        } else if (sources.isEmpty()) {
            Ahead.none(Ahead.WAZE);
        }
        if (MAP) SavedOnMap.refresh();
    }

    /** Switched off: every source dropped at once. */
    private static void clearAll(String why) {
        Ahead.none(Ahead.WAZE);
        if (sources.isEmpty()) return;
        for (Source s : sources.values()) MAIN.removeCallbacks(s.expire);
        sources.clear();
        alerts = Collections.emptyList();
        kept = Collections.emptyList();
        android.util.Log.i("UA", "waze alerts: dropped, " + why);
        SavedOnMap.refresh();
    }

    // ---- location, for the chime -------------------------------------------------------

    private static final LocationListener GPS = new LocationListener() {
        @Override public void onLocationChanged(Location l) { located(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    /** GPS on while the chime is on and Maps is open or navigating; off otherwise. Main thread. */
    private static void listen() {
        Context c = Shapes.appContext();
        if (c == null) return;
        boolean want = CHIME && (resumed > 0 || navigating);
        if (want == listening) return;
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            if (want) {
                if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, GPS, Looper.getMainLooper());
            } else {
                lm.removeUpdates(GPS);
                previous = null;
            }
            listening = want;
        } catch (Throwable t) {
            android.util.Log.w("UA", "waze alerts: location", t);
        }
    }

    private static void located(Location l) {
        last = l;
        try {
            alert(l);
            prune(l);
        } catch (Throwable t) {
            android.util.Log.w("UA", "waze alerts: alert", t);
        }
    }

    /** The heading worked out at the last fix that had one (NaN: none yet), for passed(). */
    private static volatile float lastHeading = Float.NaN;

    /**
     * Chimes for the nearest alert of a chosen kind on the line we are driving along, once each, and tells the
     * power saving screen the nearest one ahead (kept ones too).
     */
    private static void alert(Location l) {
        if (!CHIME) return;
        List<Alert> list = alerts, still = kept;
        if (list.isEmpty() && still.isEmpty()) {
            Ahead.none(Ahead.WAZE);
            return;
        }
        // Speed and heading as the speed cameras work them out: the fix's own while it reports moving,
        // else from the last fix 8 m or more away.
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
        if (!Float.isNaN(heading)) lastHeading = heading;
        if (speed < 3f || Float.isNaN(heading)) return;   // about 7 mph: walking, or stopped at the lights

        Alert best = null, shown = null;
        double bestDistance = Double.MAX_VALUE, shownDistance = Double.MAX_VALUE;
        float[] result = new float[2];
        List<Alert> all = new ArrayList<>(list.size() + still.size());
        all.addAll(list);
        all.addAll(still);
        for (Alert a : all) {
            if ((KINDS & (1 << a.kind)) == 0) continue;
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), a.lat, a.lng, result);
            double d = result[0];
            // Within the distance Waze itself warns at (kept to 300 m .. 1.5 km), else 20 seconds away.
            double reach = a.trigger > 0 ? Math.max(300.0, Math.min(1500.0, a.trigger)) : Math.max(300.0, Math.min(1000.0, speed * 20.0));
            if (d > reach) continue;
            double off = Math.abs(((result[1] - heading) % 360 + 540) % 360 - 180);
            if (off > 80) continue;                                  // behind, or off to the side
            if (d * Math.sin(Math.toRadians(off)) > 80) continue;    // not on the line we are driving
            if (d < shownDistance) {
                shown = a;
                shownDistance = d;
            }
            if (d < bestDistance && list.contains(a)) {
                best = a;
                bestDistance = d;
            }
        }
        if (shown == null) Ahead.none(Ahead.WAZE);
        else Ahead.report(Ahead.WAZE, KIND_EMOJI[shown.kind], label(shown), shownDistance);
        if (best == null) return;
        long now = SystemClock.elapsedRealtime();
        String key = best.key();
        Long at = alerted.get(key);
        if (at != null && now - at < 10 * 60 * 1000L) return;
        if (alerted.size() > 200) alerted.values().removeIf(t -> now - t > 10 * 60 * 1000L);
        alerted.put(key, now);
        android.util.Log.i("UA", "waze alert ahead: " + label(best) + ", " + Math.round(bestDistance) + " m");
        Chime.alert();
        Context c = Shapes.appContext();
        if (c != null) Toast.makeText(c, KIND_EMOJI[best.kind] + " " + label(best), Toast.LENGTH_LONG).show();
    }

    /** Waze's own title ("Police reported ahead"), else the kind. */
    static String label(Alert a) {
        return a.title.isEmpty() ? KIND_NAMES[a.kind] : a.title;
    }

    // ---- the map -----------------------------------------------------------------------

    /** For SavedOnMap: the alerts of the kinds chosen, as Maps' personal places, one list a kind. */
    static List<Object> mapItems() {
        List<Object> out = new ArrayList<>();
        if (!MAP) return out;
        Map<Integer, Object> lists = new HashMap<>();
        List<Alert> all = new ArrayList<>(alerts);
        all.addAll(kept);
        for (Alert a : all) {
            if ((KINDS & (1 << a.kind)) == 0) continue;
            Object list = lists.get(a.kind);
            if (list == null && !lists.containsKey(a.kind)) {
                list = SavedOnMap.listInfo("ungoogled:waze:" + a.kind, "CUSTOM", KIND_LABELS[a.kind], KIND_EMOJI[a.kind]);
                lists.put(a.kind, list);
            }
            String name = label(a);
            String description = a.description.isEmpty() ? "From " + sourceLabel(a.from) : a.description;
            Object item = SavedOnMap.item(0, 0, a.lat, a.lng, name, description, 0, list, false);
            if (item != null) out.add(item);
        }
        return out;
    }

    // ---- Maps open or not --------------------------------------------------------------

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity a) {
            resumed++;
            listen();
            // Back on screen with nothing recent from Waze: ask, rather than wait for its next minute.
            if (registered && SystemClock.elapsedRealtime() - lastReceivedAt > ASK_AFTER_MS) ask();
        }
        @Override public void onActivityPaused(Activity a) { resumed = Math.max(0, resumed - 1); listen(); }
        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStarted(Activity a) { started++; wake(); }
        @Override public void onActivityStopped(Activity a) { started = Math.max(0, started - 1); wake(); }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) {}
    }
}
