package io.github.tro123n.blitzer;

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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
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
        final String id, title, description;
        final int type, kind, trigger;
        final double lat, lng;

        Alert(String id, int type, double lat, double lng, int trigger, String title, String description) {
            this.id = id; this.type = type; this.kind = kind(type); this.lat = lat; this.lng = lng;
            this.trigger = trigger; this.title = title; this.description = description;
        }
    }

    private static volatile List<Alert> alerts = Collections.emptyList();
    /**
     * Alerts Waze has stopped tracking that are still ahead: Waze drops an alert from its list as soon as its own
     * warning ends ("EndAlertDescriptor ... removing from repository"), which for a speed bump is a few seconds after
     * it warned, long before the car gets there. Kept on the map until passed, at most KEEP_MS; never chimed again.
     */
    private static volatile List<Alert> kept = Collections.emptyList();
    private static final Map<String, Long> keptSince = new HashMap<>();
    private static final long KEEP_MS = 3 * 60 * 1000L;
    /** Kept no farther away than this. */
    private static final double KEEP_METERS = 2000.0;
    private static volatile long receivedAt;
    private static volatile int receivedCount;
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
        return c.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return true && prefs(c).getBoolean(KEY_ON, false);
    }

    public static boolean onMap(Context c) {
        return prefs(c).getBoolean(KEY_MAP, true);
    }

    public static boolean chime(Context c) {
        return prefs(c).getBoolean(KEY_CHIME, true);
    }

    /**
     * The kinds shown, chosen on Blitzer.de's page: its own setting (bearinmind's "Waze alert types" is theirs, and
     * started with police alone -- most of Waze's alerts never showed here). Every kind but "everything else" at first.
     */
    public static int kinds(Context c) {
        return prefs(c).getInt(KEY_SHOWN, SHOWN_DEFAULT) & ALL_KINDS;
    }

    /** Blitzer.de's choice of Waze alert kinds (bit = kind). */
    static final String KEY_SHOWN = "blitzer_waze_kinds";
    static final int ALL_KINDS = (1 << 7) - 1;
    static final int SHOWN_DEFAULT = ALL_KINDS & ~(1 << 6);

    /** For Blitzer.de's page: the kinds' names in its language. */
    static String[] kindLabels() {
        return new String[]{BlitzerDe.t("Polizei", "Police"), BlitzerDe.t("Unfälle", "Crashes"), BlitzerDe.t("Gefahren", "Hazards"),
                BlitzerDe.t("Staus", "Traffic jams"), BlitzerDe.t("Sperrungen und Baustellen", "Road closures and construction"),
                BlitzerDe.t("Blitzer", "Speed cameras"), BlitzerDe.t("Sonstiges", "Everything else")};
    }

    public static boolean startWaze(Context c) {
        return prefs(c).getBoolean(KEY_START, false);
    }

    public static void setStartWaze(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_START, on).apply();
        refresh(c);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ON, on).apply();
        refresh(c);
        Pins.refresh();
    }

    public static void setOnMap(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_MAP, on).apply();
        refresh(c);
        Pins.refresh();
    }

    public static void setChime(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_CHIME, on).apply();
        refresh(c);
    }

    public static void setKinds(Context c, int mask) {
        prefs(c).edit().putInt(KEY_SHOWN, mask & ALL_KINDS).apply();
        refresh(c);
        Pins.refresh();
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
        // With Blitzer.de on too, Waze's alerts come besides, marked blue; one Blitzer.de has as well shows once (its own).
        boolean wasMap = MAP;
        int wasKinds = KINDS;
        ON = enabled(c);
        MAP = ON && onMap(c);
        CHIME = ON && chime(c);
        START = ON && startWaze(c);
        KINDS = kinds(c);
        // Other kinds chosen (on Blitzer.de's page): the pins follow at once, not with Waze's next list.
        if (MAP != wasMap || KINDS != wasKinds) MAIN.post(Pins::refresh);
        Context app = c.getApplicationContext();
        if (!tracking && app instanceof Application) {
            tracking = true;
            ((Application) app).registerActivityLifecycleCallbacks(new Lifecycle());
        }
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
        Context c = App.context();
        if (c == null) return;
        boolean want = START && (started > 0 || navigating);
        if (want == (waze != null)) return;
        try {
            if (want) {
                ServiceConnection conn = new ServiceConnection() {
                    @Override public void onServiceConnected(ComponentName n, IBinder b) {
                        android.util.Log.i("Blitzer", "waze alerts: Waze started");
                        // Waze's bridge is up with its process; its engine follows. Ask now and once it is online.
                        MAIN.postDelayed(WazeAlerts::ask, 2_000L);
                        MAIN.postDelayed(WazeAlerts::ask, 20_000L);
                    }
                    @Override public void onServiceDisconnected(ComponentName n) {
                        android.util.Log.i("Blitzer", "waze alerts: Waze closed");
                    }
                };
                ComponentName service = wazeService(c);
                if (service == null) {
                    note("no Waze to start");
                    return;
                }
                int flags = Context.BIND_AUTO_CREATE;
                if (Build.VERSION.SDK_INT >= 30) flags |= Context.BIND_INCLUDE_CAPABILITIES;
                Intent i = new Intent(ACTION_WAKE).setComponent(service).putExtra("from", c.getPackageName());
                if (c.bindService(i, conn, flags)) {
                    note("starting " + service.getPackageName());
                    waze = conn;
                } else {
                    try {
                        c.unbindService(conn);
                    } catch (Throwable ignored) {
                    }
                    note("Waze is not installed");
                }
            } else {
                c.unbindService(waze);
                waze = null;
            }
        } catch (Throwable t) {
            waze = null;
            android.util.Log.w("Blitzer", "waze alerts: start Waze", t);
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

    /** For Waze & external data source: why Start Waze with Maps can't be used now, or null. */
    static String startUnusable(Context c) {
        if (!true) return "Needs Maps patched with Waze alerts";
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
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(RECEIVER, f, 0x2 /* Context.RECEIVER_EXPORTED, API 33 */);
                else app.registerReceiver(RECEIVER, f);
                host = app;
                registered = true;
                note("on, kinds " + Integer.toBinaryString(KINDS) + ", asking Waze");
                ask();
            } else {
                if (host != null) host.unregisterReceiver(RECEIVER);
                host = null;
                receivedAt = 0;
                clear("switched off");
            }
            registered = ON;
        } catch (Throwable t) {
            note("receiver: " + t);
        }
    }

    private static final BroadcastReceiver RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent in) {
            try {
                received(in);
            } catch (Throwable t) {
                note("" + t);
            }
        }
    };

    /** Main thread: the whole list Waze is tracking now, in place of the last one. */
    private static void received(Intent in) {
        if (!ON) return;
        int[] type = in.getIntArrayExtra("type"), lat = in.getIntArrayExtra("lat"), lng = in.getIntArrayExtra("lng");
        int[] trigger = in.getIntArrayExtra("trigger");
        String[] id = in.getStringArrayExtra("id"), title = in.getStringArrayExtra("title");
        String[] description = in.getStringArrayExtra("description");
        if (type == null || lat == null || lng == null || lat.length != type.length || lng.length != type.length) return;
        List<Alert> out = new ArrayList<>(type.length);
        for (int i = 0; i < type.length; i++) {
            if (lat[i] == 0 && lng[i] == 0) continue;
            out.add(new Alert(at(id, i, lat[i] + "," + lng[i]), type[i], lat[i] / 1e6, lng[i] / 1e6,
                    trigger != null && i < trigger.length ? trigger[i] : 0, at(title, i, ""), at(description, i, "")));
        }
        keep(alerts, out);
        alerts = Collections.unmodifiableList(out);
        receivedAt = SystemClock.elapsedRealtime();
        receivedCount = out.size();
        String from = in.getStringExtra("from");
        if (out.size() != lastLogged || SystemClock.elapsedRealtime() - lastLoggedAt > 60_000L) {
            lastLogged = out.size();
            lastLoggedAt = SystemClock.elapsedRealtime();
            note(out.size() + " alerts from " + from + ", " + shownCount() + " shown");
        }
        if (from != null && host != null && !from.equals(prefs(host).getString(KEY_FROM, null))) {
            prefs(host).edit().putString(KEY_FROM, from).apply();
        }
        MAIN.removeCallbacks(EXPIRE);
        if (!out.isEmpty()) MAIN.postDelayed(EXPIRE, STALE_MS + 1000L);
        if (MAP) Pins.refresh();
        Location l = last;
        // With a fresh fix, one of the new alerts may already be right ahead.
        if (l != null && SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() < 15_000_000_000L) alert(l);
    }

    private static volatile int lastLogged = -1;
    private static volatile long lastLoggedAt;

    /** Into Blitzer.de's log (the settings and the recording show it) and Android's. */
    private static void note(String what) {
        android.util.Log.i("Blitzer", "waze alerts: " + what);
        try {
            BlitzerDe.log("waze: " + what);
        } catch (Throwable ignored) {
        }
    }

    private static volatile int shownN = -1;
    private static volatile long shownAt;
    private static volatile Object shownOf, shownKept;

    /**
     * How many of Waze's alerts show now: of the kinds chosen, not shown as Blitzer.de's. Counted again when the
     * alerts changed, else at most every 3 s (each one is looked up among Blitzer.de's).
     */
    static int shownCount() {
        long now = SystemClock.uptimeMillis();
        List<Alert> list = alerts, still = kept;
        if (shownN >= 0 && shownOf == list && shownKept == still && now - shownAt < 3000) return shownN;
        int n = 0;
        try {
            boolean blitzer = blitzerOn();
            for (Alert a : current()) if (!blitzer || BlitzerDe.blitzerFor(a.lat, a.lng, a.kind) == null) n++;
        } catch (Throwable ignored) {
        }
        shownN = n;
        shownAt = now;
        shownOf = list;
        shownKept = still;
        return n;
    }

    /** For Blitzer.de's page and the recording: what came from Waze, in German (or English). */
    static String statusText() {
        if (!ON) return BlitzerDe.t("Aus", "Off");
        long at = receivedAt;
        if (at == 0) {
            return BlitzerDe.t("Noch nichts von Waze. Waze muss offen sein (Hintergrund reicht) und „Meldungen mit Maps teilen“ an haben – tippen zum Nachfragen",
                    "Nothing from Waze yet. Waze has to be open (the background is enough) with Share alerts with Maps on -- tap to ask");
        }
        long s = (SystemClock.elapsedRealtime() - at) / 1000;
        String ago = s < 5 ? BlitzerDe.t("gerade eben", "just now") : s < 60 ? BlitzerDe.f("vor %s s", "%s s ago", s)
                : BlitzerDe.f("vor %s Min.", "%s min ago", s / 60);
        return BlitzerDe.f("%1$s Meldungen von Waze, %2$s · %3$s davon auf der Karte", "%1$s alerts from Waze, %2$s · %3$s of them on the map",
                receivedCount, ago, shownCount());
    }

    /** For the recording: a short line. */
    static String traceState() {
        if (!ON) return "aus";
        long at = receivedAt;
        if (at == 0) return "an, noch nichts von Waze";
        return receivedCount + " von Waze vor " + (SystemClock.elapsedRealtime() - at) / 1000 + " s, " + shownCount() + " gezeigt" + (MAP ? "" : " (Karte aus)");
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
            android.util.Log.w("Blitzer", "waze alerts: ask", t);
        }
    }

    /** For Waze & external data source: the last word from Waze, in a line. */
    static String status() {
        if (!ON) return "Off";
        long at = receivedAt;
        if (at == 0) return "Nothing from Waze yet. Waze sends its alerts while it is open; tap to ask again";
        int n = receivedCount, shown = 0;
        for (Alert a : alerts) if ((KINDS & (1 << a.kind)) != 0) shown++;
        String count = n == 1 ? "1 alert" : n + " alerts";
        if (n > 0 && shown != n) count += ", " + shown + " of the types chosen";
        return count + " from Waze, " + ago(SystemClock.elapsedRealtime() - at);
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

    private static final Runnable EXPIRE = () -> {
        if (SystemClock.elapsedRealtime() - receivedAt >= STALE_MS) clear("nothing from Waze for 3 minutes");
    };

    /** Main thread: the alerts of [before] that are not in [now] and still ahead join the kept ones. */
    private static void keep(List<Alert> before, List<Alert> now) {
        Map<String, Alert> next = new HashMap<>();
        for (Alert a : kept) next.put(a.id, a);
        for (Alert a : before) next.put(a.id, a);
        for (Alert a : now) next.remove(a.id);
        long t = SystemClock.elapsedRealtime();
        List<Alert> out = new ArrayList<>();
        for (Alert a : next.values()) {
            Long since = keptSince.get(a.id);
            if (since == null) keptSince.put(a.id, since = t);
            if (t - since < KEEP_MS && !passed(a, last)) out.add(a);
        }
        keptSince.keySet().retainAll(next.keySet());
        kept = Collections.unmodifiableList(out);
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

    /** Main thread, at each fix: kept alerts passed or too old are dropped, and the map follows. */
    private static void prune(Location l) {
        List<Alert> list = kept;
        if (list.isEmpty()) return;
        long t = SystemClock.elapsedRealtime();
        List<Alert> out = new ArrayList<>(list.size());
        for (Alert a : list) {
            Long since = keptSince.get(a.id);
            if (since != null && t - since < KEEP_MS && !passed(a, l)) out.add(a);
            else keptSince.remove(a.id);
        }
        if (out.size() == list.size()) return;
        kept = Collections.unmodifiableList(out);
        android.util.Log.i("Blitzer", "waze alerts: " + (list.size() - out.size()) + " passed, " + out.size() + " kept");
        if (MAP) Pins.refresh();
    }

    private static void clear(String why) {
        if (alerts.isEmpty() && kept.isEmpty()) return;
        kept = Collections.emptyList();
        keptSince.clear();
        alerts = Collections.emptyList();
        note("dropped, " + why);
        Pins.refresh();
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
        Context c = App.context();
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
            android.util.Log.w("Blitzer", "waze alerts: location", t);
        }
    }

    private static void located(Location l) {
        last = l;
        try {
            alert(l);
            prune(l);
        } catch (Throwable t) {
            android.util.Log.w("Blitzer", "waze alerts: alert", t);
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
        // Blitzer.de's warnings off or a country chosen quiet: Waze keeps quiet with them. Muted for an hour: shown on
        // the card still, without the chime (as Blitzer.de's own then).
        if (blitzerOn() && (!BlitzerDe.ALERT || BlitzerWarn.countryMuted())) return;
        boolean silent = blitzerOn() && BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        List<Alert> list = alerts, still = kept;
        if (list.isEmpty() && still.isEmpty()) {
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
            // Blitzer.de's own kind for it not in the card ("Was wo erscheint"): no note on the way for Waze's either.
            if (!blitzerLevel(a.kind, false)) continue;
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), a.lat, a.lng, result);
            double d = result[0];
            // Within the distance Waze itself warns at (kept to 300 m .. 1.5 km), else 20 seconds away.
            double reach = a.trigger > 0 ? Math.max(300.0, Math.min(1500.0, a.trigger)) : Math.max(300.0, Math.min(1000.0, speed * 20.0));
            if (d > reach) continue;
            // Maps' route you are on, else the drive mode's way ahead (Drive): on it, measured along it; beside it, not ahead.
            double onWay = BlitzerWarn.aheadOnRoute(a.lat, a.lng);
            if (Double.isNaN(onWay)) onWay = Drive.aheadOnWay(a.lat, a.lng);
            if (!Double.isNaN(onWay)) {
                if (onWay < 0 || onWay > reach) continue;
                d = onWay;
            } else {
                double off = Math.abs(((result[1] - heading) % 360 + 540) % 360 - 180);
                if (off > 80) continue;                                  // behind, or off to the side
                if (d * Math.sin(Math.toRadians(off)) > 80) continue;    // not on the line we are driving
            }
            // On the other carriageway of a motorway or dual carriageway (Direction): not for you.
            if (Direction.active() && Direction.otherSide(a.lat, a.lng, heading)) continue;
            if (d < shownDistance) {
                shown = a;
                shownDistance = d;
            }
            if (d < bestDistance && list.contains(a)) {
                best = a;
                bestDistance = d;
            }
        }
        if (best == null) return;
        // Blitzer.de has it too: its warning is the one.
        if (blitzerOn() && BlitzerDe.blitzerFor(best.lat, best.lng, best.kind) != null) return;
        long now = SystemClock.elapsedRealtime();
        Long at = alerted.get(best.id);
        if (at != null && now - at < 10 * 60 * 1000L) return;
        if (alerted.size() > 200) alerted.values().removeIf(t -> now - t > 10 * 60 * 1000L);
        alerted.put(best.id, now);
        // The chime only where Blitzer.de warns about its own kind too ("🔔 Warnen"); in the card only: silent.
        boolean warned = blitzerLevel(best.kind, true);
        note("ahead: " + label(best) + ", " + Math.round(bestDistance) + " m" + (silent ? " (muted)" : warned ? "" : " (card only)"));
        if (!silent && warned) Chime.alert();
        // On Blitzer.de's card, blue, for a while; a note only where there is no card to show it.
        boolean onCard = false;
        try {
            onCard = BlitzerBanner.wazeAhead(KIND_EMOJI[best.kind], name(best), bestDistance);
        } catch (Throwable ignored) {
        }
        if (!onCard) BlitzerDe.toastInMaps(KIND_EMOJI[best.kind] + " " + name(best), true);
    }

    /**
     * With Blitzer.de on: whether its own kind for a Waze alert of [kind] is in the card ([warn]: warned about) under
     * "Was wo erscheint" -- police as its police checks, cameras as its cameras, jams, accidents, closures and roadworks,
     * other hazards as its hazards. So a closure taken out of the card is out of it from Waze too.
     */
    static boolean blitzerLevel(int kind, boolean warn) {
        if (!blitzerOn()) return true;
        int cams = warn ? BlitzerDe.WARN_KINDS : BlitzerDe.CARD_KINDS;
        int haz = (warn ? BlitzerDe.WARN_HAZARDS : BlitzerDe.CARD_HAZARDS) & BlitzerDe.HAZARDS;
        switch (kind) {
            case POLICE: return (cams & (1 << BlitzerDe.G_POLICE)) != 0;
            case CAMERA: return (cams & BlitzerDe.SHOW_ALL & ~(1 << BlitzerDe.G_POLICE)) != 0;
            case JAM: return (haz & 1) != 0;                                      // "20" jam
            case CRASH: return (haz & (1 << 1)) != 0;                             // "21" accident
            case CLOSURE: return (haz & ((1 << 2) | (1 << 6) | (1 << 8))) != 0;   // roadworks, a day's roadworks, closure
            case HAZARD: return (haz & ((1 << 3) | (1 << 4) | (1 << 5) | (1 << 7))) != 0;   // danger, ice, fog, broken down
            default: return (haz & ((1 << 3) | (1 << 9))) != 0;                  // danger, traffic messages
        }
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
        boolean blitzer = blitzerOn();
        Map<Integer, Object> lists = new HashMap<>();
        for (Alert a : current()) {
            // One Blitzer.de shows too is shown once, as Blitzer.de's (marked "+ Waze" there).
            if (blitzer && BlitzerDe.blitzerFor(a.lat, a.lng, a.kind) != null) continue;
            Object list = lists.get(a.kind);
            String symbol = blitzer ? BLUE + KIND_EMOJI[a.kind] : KIND_EMOJI[a.kind];
            if (list == null && !lists.containsKey(a.kind)) {
                list = Pins.listInfo("ungoogled:waze:" + a.kind + (blitzer ? ":blue" : ""), "CUSTOM", "Waze · " + kindName(a.kind), symbol);
                lists.put(a.kind, list);
            }
            String name = blitzer ? "Waze · " + name(a) : label(a);
            String more = a.description.isEmpty() ? (blitzer && BlitzerDe.GERMAN ? (Fr.ON ? "De Waze" : "Von Waze") : "From Waze") : "Waze · " + a.description;
            Object item = Pins.item(0, 0, a.lat, a.lng, name, more, 0, list, false);
            if (item != null) out.add(item);
        }
        return out;
    }

    /** The symbol of [a]'s kind (NavPins). */
    static String emoji(Alert a) {
        return KIND_EMOJI[Math.max(0, Math.min(KIND_EMOJI.length - 1, a.kind))];
    }

    /** Waze's pins beside Blitzer.de's carry a blue mark in front of their symbol. */
    static final String BLUE = "🔵";

    /** With Blitzer.de on: Waze's alerts are marked blue, named in its language, and shown once with it. */
    private static boolean blitzerOn() {
        return true && BlitzerDe.ON;
    }

    /** The alerts shown now: Waze's list and the ones kept until passed, of the kinds chosen. */
    static List<Alert> current() {
        List<Alert> all = new ArrayList<>(alerts);
        all.addAll(kept);
        all.removeIf(a -> (KINDS & (1 << a.kind)) == 0);
        return all;
    }

    private static final String[] KIND_NAMES_DE = {"Polizei", "Unfall", "Gefahr", "Stau", "Sperrung oder Baustelle", "Blitzer", "Meldung"};
    private static final String[] KIND_NAMES_FR = {"Police", "Accident", "Danger", "Embouteillage", "Fermeture ou travaux", "Radar", "Signalement"};

    private static String[] kindNames() {
        return Fr.ON ? KIND_NAMES_FR : KIND_NAMES_DE;
    }

    /** A kind's name, German beside Blitzer.de's German texts. */
    static String kindName(int kind) {
        return blitzerOn() && BlitzerDe.GERMAN ? kindNames()[kind] : KIND_NAMES[kind];
    }

    /** An alert's name beside Blitzer.de: its kind in Blitzer.de's language (Waze's own title is English). */
    static String name(Alert a) {
        return blitzerOn() && BlitzerDe.GERMAN ? kindNames()[a.kind] : label(a);
    }

    // ---- Maps open or not --------------------------------------------------------------

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity a) {
            resumed++;
            listen();
            // Back on screen with nothing recent from Waze: ask, rather than wait for its next minute.
            if (registered && SystemClock.elapsedRealtime() - receivedAt > ASK_AFTER_MS) ask();
        }
        @Override public void onActivityPaused(Activity a) { resumed = Math.max(0, resumed - 1); listen(); }
        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStarted(Activity a) { started++; wake(); }
        @Override public void onActivityStopped(Activity a) { started = Math.max(0, started - 1); wake(); }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) {}
    }
}
