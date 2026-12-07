package io.github.tro123n.blitzer;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.location.Location;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashSet;

/**
 * The speed limit of the road you drive, by OpenStreetMap: a round sign on the map (bottom left, where you put it),
 * red with a chime when you are faster than it -- for where Maps shows no limit of its own. The roads are the drive
 * mode's (loaded from Overpass, kept on the phone 30 days); while the drive mode is off, the few around you are loaded
 * for it. Each fix: the road under you whose direction is yours, and its limit that way ("maxspeed:forward" too).
 */
final class SpeedLimit {
    private SpeedLimit() {}

    static final String KEY_SHOW = "blitzer_osm_limit", KEY_TONE = "blitzer_osm_limit_tone",
            KEY_X = "blitzer_osm_limit_x", KEY_Y = "blitzer_osm_limit_y";
    /** The sign shown; the chime from this many km/h over (-1: never). */
    static volatile boolean SHOW = true;
    static volatile int TONE_OVER = 6;
    static final int[] TONES = {-1, 3, 6, 10};

    static String[] toneLabels() {
        return new String[]{BlitzerDe.t("Kein Ton", "No chime"), BlitzerDe.t("ab 3 km/h zu schnell", "from 3 km/h too fast"),
                BlitzerDe.t("ab 6 km/h zu schnell", "from 6 km/h too fast"), BlitzerDe.t("ab 10 km/h zu schnell", "from 10 km/h too fast")};
    }

    private static WeakReference<Sign> sign = new WeakReference<>(null);
    /** The limit now (km/h; 0 unknown, Roads.UNLIMITED none), the one seen at the last fix (taken at the second alike). */
    private static volatile int limit, candidate;
    private static int way = -1;
    private static long fixAt, neededAt, overSince, chimedAt;
    private static int chimedFor;
    private static float kmh;

    /** The limit now, for the diagnosis and the tests: km/h, 0 unknown. */
    static int now() {
        return limit;
    }

    /** From Gps (main thread): each GPS fix. */
    static void fix(Location l) {
        if (!SHOW || !BlitzerDe.ON || l == null) {
            show();
            return;
        }
        double lat = l.getLatitude(), lng = l.getLongitude();
        kmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0;
        fixAt = SystemClock.elapsedRealtime();
        want(lat, lng, l.hasBearing() ? l.getBearing() : Double.NaN);
        Roads.Graph g = Roads.graph();
        int found = g == null ? 0 : match(g, lat, lng, l.hasBearing() && kmh >= 8 ? l.getBearing() : Double.NaN);
        // A new limit counts from its second fix: a junction's side road crossed for a moment does not flash it.
        if (found == limit || found == candidate || limit == 0) limit = found;
        candidate = found;
        warn();
        show();
    }

    /** The roads around you, when nothing else loads them (the drive mode does while it is on). */
    private static void want(double lat, double lng, double heading) {
        // The drive mode loads them only while it works -- not while Maps navigates or a route is chosen.
        if (Drive.working() || fixAt - neededAt < 15_000) return;
        neededAt = fixAt;
        Roads.Graph g = Roads.graph();
        if (g != null && g.covers(lat, lng, Roads.MAJOR) && g.covers(lat, lng, Roads.MINOR) && !Roads.loading()) {
            // Both kinds here already: only the square ahead is asked for besides, when you leave this one soon.
            if (Double.isNaN(heading)) return;
        }
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        keys.add(Roads.key(Roads.MAJOR, lat, lng));
        keys.add(Roads.key(Roads.MINOR, lat, lng));
        if (!Double.isNaN(heading)) {
            double r = Math.toRadians(heading), m = 1500;
            double aLat = lat + Math.cos(r) * m / 110540.0, aLng = lng + Math.sin(r) * m / (111320.0 * Math.cos(Math.toRadians(lat)));
            keys.add(Roads.key(Roads.MAJOR, aLat, aLng));
            keys.add(Roads.key(Roads.MINOR, aLat, aLng));
        }
        try {
            Roads.need(new ArrayList<>(keys), lat, lng);
        } catch (Throwable t) {
            BlitzerDe.log("speed limit: " + t);
        }
    }

    /**
     * The limit of the road at [lat],[lng] going [heading] (NaN: unknown -- then only a limit alike both ways counts):
     * the nearest segment within 25 m whose direction is yours (45° off at most), the way you were on before a little
     * preferred. 0: none found or not tagged.
     */
    static int match(Roads.Graph g, double lat, double lng, double heading) {
        int best = -1;
        boolean bestForward = true;
        double bestScore = Double.MAX_VALUE;
        for (int s : g.near(lat, lng, 25)) {
            double[] p = g.project(s, lat, lng);
            if (p[0] > 25) continue;
            int w = g.segWay[s];
            boolean forward = true;
            double off = 0;
            if (!Double.isNaN(heading)) {
                double b = g.bearing(g.segA[s], g.segB[s]);
                double along = Roads.turn(heading, b), against = Roads.turn(heading, (b + 180) % 360);
                forward = along <= against;
                off = Math.min(along, against);
                if (off > 45) continue;
            }
            double score = p[0] + off * 0.3 - (w == way ? 6 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = s;
                bestForward = forward;
            }
        }
        if (best < 0) {
            way = -1;
            return 0;
        }
        int w = g.segWay[best];
        way = w;
        if (Double.isNaN(heading)) {
            int f = g.speed(w, true), b = g.speed(w, false);
            return f == b ? f : 0;
        }
        return g.speed(w, bestForward);
    }

    /** Too fast for a few seconds: the chime, once per limit (again after a minute still too fast). */
    private static void warn() {
        int over = TONE_OVER;
        boolean fast = limit > 0 && limit != Roads.UNLIMITED && kmh > limit + Math.max(0, over);
        if (!fast) {
            overSince = 0;
            return;
        }
        if (overSince == 0) overSince = fixAt;
        if (over < 0 || fixAt - overSince < 3000) return;
        if (chimedFor == limit && fixAt - chimedAt < 60_000) return;
        chimedFor = limit;
        chimedAt = fixAt;
        try {
            // Quiet as Blitzer.de's warnings are: muted for a while, warnings off, or in a country chosen to be quiet.
            if (System.currentTimeMillis() >= BlitzerDe.MUTED_UNTIL && BlitzerDe.ALERT && !BlitzerWarn.countryMuted()) Chime.speeding();
        } catch (Throwable t) {
            BlitzerDe.log("speed limit chime: " + t);
        }
    }

    /** Whether the sign shows: a limit known, a fix of the last 20 s. */
    private static boolean visible() {
        return SHOW && BlitzerDe.ON && limit > 0 && limit != Roads.UNLIMITED && SystemClock.elapsedRealtime() - fixAt < 20_000;
    }

    private static void show() {
        Sign v = sign.get();
        if (v == null) return;
        boolean vis = visible();
        v.setVisibility(vis ? View.VISIBLE : View.GONE);
        if (!vis) return;
        boolean fast = kmh > limit + 1;
        if (v.value != limit || v.fast != fast) {
            v.value = limit;
            v.fast = fast;
            v.setContentDescription(BlitzerDe.f("Tempolimit %s", "Speed limit %s", limit));
            v.invalidate();
        }
    }

    /** Maps' screen shown: the sign put there (hidden until a limit is known). */
    static void attach(Activity a, ViewGroup decor, int screenW, int screenH) {
        if (!SHOW || sign.get() != null && sign.get().getParent() == decor) return;
        Sign v = new Sign(a);
        int size = Math.round(54 * a.getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT);
        float fx = BlitzerDe.prefs(a).getFloat(KEY_X, -1), fy = BlitzerDe.prefs(a).getFloat(KEY_Y, -1);
        if (!BlitzerBanner.placeMoved(lp, screenW, screenH, fx, fy)) {
            lp.leftMargin = Math.round(12 * a.getResources().getDisplayMetrics().density);
            lp.topMargin = Math.round(screenH * 0.64f);
        }
        v.setElevation(6 * a.getResources().getDisplayMetrics().density);
        BlitzerBanner.draggable(a, v, KEY_X, KEY_Y);
        decor.addView(v, lp);
        FrameRate.neutral(v);
        sign = new WeakReference<>(v);
        show();
    }

    /** "Positionen zurücksetzen": the sign goes, and the next screen of Maps puts it back where it starts. Main thread. */
    static void forget() {
        Sign v = sign.get();
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        sign = new WeakReference<>(null);
    }

    /** The settings changed. */
    static void settingsChanged() {
        if (!SHOW) {
            limit = candidate = 0;
            Sign v = sign.get();
            if (v != null) v.setVisibility(View.GONE);
        }
    }

    /** For the diagnosis: "Tempo 100 (OpenStreetMap)" or why none. */
    static String state() {
        if (!SHOW) return BlitzerDe.t("aus", "off");
        if (SystemClock.elapsedRealtime() - fixAt > 20_000) return BlitzerDe.t("kein GPS gerade", "no GPS now");
        if (limit == Roads.UNLIMITED) return BlitzerDe.t("ohne Limit", "no limit");
        if (limit > 0) return BlitzerDe.f("Tempo %s", "Limit %s", limit);
        return Roads.graph() == null ? BlitzerDe.t("Straßen laden …", "Loading roads …") : BlitzerDe.t("hier nicht eingetragen", "not mapped here");
    }

    /** A plain round limit sign, drawn: a red ring, the number in black; red all over when too fast. */
    static final class Sign extends View {
        int value;
        boolean fast;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);

        Sign(Activity a) {
            super(a);
            ring.setStyle(Paint.Style.STROKE);
            ring.setColor(0xFFD32F2F);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            setClickable(true);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f, stroke = r * 0.2f;
            fill.setColor(fast ? 0xFFD32F2F : Color.WHITE);
            c.drawCircle(w / 2, h / 2, r - 1, fill);
            ring.setStrokeWidth(stroke);
            ring.setColor(fast ? Color.WHITE : 0xFFD32F2F);
            c.drawCircle(w / 2, h / 2, r - stroke / 2 - 1, ring);
            String s = String.valueOf(value);
            text.setColor(fast ? Color.WHITE : Color.BLACK);
            text.setTextSize(r * (s.length() >= 3 ? 0.78f : 0.95f));
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(s, w / 2, h / 2 - (fm.ascent + fm.descent) / 2, text);
        }
    }
}
