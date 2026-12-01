package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.Looper;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Blitzer.de's warnings, at every GPS fix (main thread): the next camera or hazard on your route within the
 * warning distance -- measured along the route -- or, without a route, on the line you are driving along.
 * A card counts the distance down (BlitzerBanner); the first warning of each camera chimes, speaks, vibrates
 * and flashes the screen's edges as chosen; a second one can follow close to it. Section control shows your
 * average speed until its end. Muted cameras, "mute for an hour" and the countries chosen stay silent.
 * The badge looks further ahead along the route (up to 5 km) and colours the last metres before a camera.
 */
final class BlitzerWarn {
    private BlitzerWarn() {}

    private static Location prevFix;
    private static volatile boolean moving;
    private static volatile long movedAt;
    private static double progress = -1;
    private static BlitzerDe.Route progressOn;
    private static final Map<Long, Long> warned = new HashMap<>();
    private static final Set<Long> secondDone = new HashSet<>();
    private static BlitzerDe.Cam lastCam;
    private static double lastMetres = Double.MAX_VALUE;
    private static float speedKmh;
    /** Since when you are slower than 11 km/h (0: not), and fixes in a row without anything ahead. */
    private static long slowSince;
    private static int missed;

    /** Moving faster than walking in the last two minutes (for the data saver and the background service). */
    static boolean moving() {
        return moving && SystemClock.elapsedRealtime() - movedAt < 120_000L;
    }

    static long movedAt() {
        return movedAt;
    }

    /** Where on [r] you are, in metres from its start, or -1. */
    static double progressOn(BlitzerDe.Route r) {
        return progressOn == r ? progress : -1;
    }

    static void gps(Location l) {
        try {
            warn(l);
        } catch (Throwable t) {
            BlitzerDe.log("warning: " + t);
        }
    }

    private static final class Hit {
        final BlitzerDe.Cam cam;
        final double metres;
        final boolean onRoute;

        Hit(BlitzerDe.Cam cam, double metres, boolean onRoute) {
            this.cam = cam; this.metres = metres; this.onRoute = onRoute;
        }
    }

    private static void warn(Location l) {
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
        speedKmh = speed * 3.6f;
        if (speed >= 3f) {
            moving = true;
            movedAt = SystemClock.elapsedRealtime();
        }
        section(l);
        if (!BlitzerDe.ALERT || BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            clear();
            return;
        }
        country(l);
        if (countryMuted()) {
            clear();
            return;
        }
        if (speed < 3f && !Gps.navigatingNow()) {   // about 11 km/h: at a light, walking, or parked
            long now = SystemClock.elapsedRealtime();
            if (slowSince == 0) slowSince = now;
            // Standing at a light, what is shown stays (it would go and come back); parked a while, it goes.
            if (now - slowSince > 90_000L) clear();
            return;
        }
        slowSince = 0;
        double reach = BlitzerDe.WARN_METRES[BlitzerDe.WARN] > 0 ? BlitzerDe.WARN_METRES[BlitzerDe.WARN] : Math.max(300, Math.min(1200, speed * 25.0));
        // On the route the badge looks further ahead than the warning; off it, as far as the warning.
        double ahead = BlitzerDe.BADGE ? Math.max(reach, BlitzerDe.BADGE_METRES[BlitzerDe.BADGE_RANGE]) : reach;
        Hit hit = routeHit(l, ahead);
        if (hit == null && !Float.isNaN(heading)) hit = headingHit(l, heading, reach);
        // The camera warned about last is behind you now.
        // One fix off the route or without a heading (the GPS wanders): what is shown stays, unless it was just passed.
        if (hit == null && lastCam != null && lastMetres >= 80 && ++missed < 3) return;
        missed = 0;
        if (lastCam != null && (hit == null || hit.cam.id != lastCam.id) && lastMetres < 80) passed(lastCam);
        if (hit == null) {
            lastCam = null;
            lastMetres = Double.MAX_VALUE;
            hideBadge();
            sectionOrHideCard();
            return;
        }
        BlitzerDe.Cam cam = hit.cam;
        lastCam = cam;
        lastMetres = hit.metres;
        String icon = BlitzerDe.emojiOf(cam), what = BlitzerDe.title(cam);
        int color = color(cam);
        badge(cam, icon, hit, color);
        // Further ahead than the warning distance: the badge only.
        if (hit.metres > reachFor(cam, reach)) {
            sectionOrHideCard();
            return;
        }
        // Only when speeding: under the limit (plus the tolerance), no card and no sound.
        int tolerance = BlitzerDe.SPEEDING_TOLERANCE[BlitzerDe.SPEEDING];
        if (tolerance >= 0 && !cam.hazard() && cam.vmax > 0 && speedKmh <= cam.vmax + tolerance) {
            sectionOrHideCard();
            return;
        }
        StringBuilder more = new StringBuilder(hit.onRoute ? BlitzerDe.t("Auf deiner Route", "On your route") : BlitzerDe.t("Voraus", "Ahead"));
        String when = BlitzerDe.shortTime(cam);
        if (!when.isEmpty()) more.append(" · ").append(when);
        String speedLine = null;
        boolean tooFast = false;
        if (BlitzerDe.SPEED_CARD && !cam.hazard()) {
            speedLine = BlitzerDe.t("Du: ", "You: ") + Math.round(speedKmh) + " km/h";
            tooFast = cam.vmax > 0 && speedKmh > cam.vmax;
        }
        if (Trace.on()) Trace.event(String.format(java.util.Locale.ROOT, "warning: %s %.0f m, on route %s", what, hit.metres, hit.onRoute));
        if (BlitzerDe.CARD) BlitzerBanner.show(cam.id, icon, what, more.toString(), speedLine, tooFast, hit.metres, color);
        else if (!showSection()) BlitzerBanner.hide();
        String distance = BlitzerDe.distance(hit.metres);
        if (BlitzerDe.BACKGROUND && !BlitzerBanner.hasHost()) BlitzerVoice.notify(icon + " " + what, distance + " · " + more);
        long now = SystemClock.elapsedRealtime();
        Long at = warned.get(cam.id);
        if (at == null || now - at > 5 * 60_000L) {
            warned.put(cam.id, now);
            secondDone.remove(cam.id);
            if (warned.size() > 200) warned.values().removeIf(t -> now - t > 10 * 60_000L);
            BlitzerDe.log("ahead: " + what + ", " + Math.round(hit.metres) + " m" + (hit.onRoute ? " on the route" : ""));
            if (BlitzerDe.CHIME) Chime.camera();
            if (BlitzerDe.VOICE) BlitzerVoice.say(announcement(cam, hit.metres));
            if (BlitzerDe.VIBRATE && !cam.hazard()) BlitzerVoice.vibrate(false);   // cameras only, never jams or roadworks
            if (BlitzerDe.FLASH) BlitzerBanner.flash(color);
            count("warn", cam);
        } else if (BlitzerDe.SECOND > 0 && !cam.hazard() && hit.metres <= BlitzerDe.SECOND_METRES[BlitzerDe.SECOND] && secondDone.add(cam.id)) {
            if (BlitzerDe.CHIME) Chime.camera();
            if (BlitzerDe.VOICE) BlitzerVoice.say(BlitzerDe.t("Noch ", "") + spoken(hit.metres) + BlitzerDe.t("", " to go"));
            if (BlitzerDe.VIBRATE) BlitzerVoice.vibrate(true);
        }
    }

    /**
     * Red for what comes and goes (mobile traps, trailers, checks), amber for fixed cameras, blue for hazards;
     * with the symbols by kind, as before: red for mobile traps, trailers and police, amber for the rest.
     */
    static int color(BlitzerDe.Cam cam) {
        if (cam.hazard()) return 0xFF4285F4;
        boolean moves = BlitzerDe.BY_KIND
                ? cam.group == BlitzerDe.G_MOBILE || cam.group == BlitzerDe.G_TRAILER || cam.group == BlitzerDe.G_POLICE
                : !BlitzerDe.fixed(cam);
        return moves ? 0xFFEA4335 : 0xFFFBBC04;
    }

    /**
     * The badge (top right): the next camera on the route and the metres to it, in colour over the last stretch,
     * where the screen's edges glow too until it is passed.
     */
    private static void badge(BlitzerDe.Cam cam, String icon, Hit hit, int color) {
        boolean here = hit.onRoute || BlitzerDe.BADGE_FREE;
        int stretch = BlitzerDe.STRETCH_METRES[BlitzerDe.STRETCH];
        int stretchColor = BlitzerDe.STRETCH_COLORS[BlitzerDe.STRETCH_COLOR];
        if (BlitzerDe.BADGE && here) {
            if (Trace.on()) Trace.event(String.format(java.util.Locale.ROOT, "ahead: %s %.0f m, on route %s", cam.code, hit.metres, hit.onRoute));
            BlitzerBanner.badge(icon, hit.metres, BlitzerDe.BADGE_LIMIT && !cam.hazard() ? cam.vmax : 0, stretch, color, stretchColor);
        } else {
            BlitzerBanner.badgeHide();
        }
        BlitzerBanner.glow(BlitzerDe.GLOW && here && stretch > 0 && hit.metres <= stretch, stretchColor);
    }

    /** Main thread: nothing ahead (any more). */
    static void clear() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            BlitzerDe.MAIN.post(BlitzerWarn::clear);
            return;
        }
        hideCard();
        hideBadge();
    }

    private static void hideCard() {
        BlitzerBanner.hide();
        BlitzerVoice.cancel();
    }

    private static void hideBadge() {
        BlitzerBanner.badgeHide();
        BlitzerBanner.glow(false, 0);
    }

    private static void sectionOrHideCard() {
        if (!showSection()) hideCard();
    }

    /** "Mobiler Blitzer in 400 Metern, Tempo 50" */
    private static String announcement(BlitzerDe.Cam cam, double metres) {
        String limit = cam.vmax > 0 && !cam.hazard() ? BlitzerDe.t(", Tempo " + cam.vmax, ", limit " + cam.vmax) : "";
        return BlitzerDe.nameOf(cam) + BlitzerDe.t(" in ", " in ") + spoken(metres) + limit;
    }

    private static String spoken(double metres) {
        if (metres >= 1000) {
            String km = String.format(Locale.GERMANY, "%.1f", metres / 1000).replace(",0", "");
            return BlitzerDe.t(km + " Kilometern", km.replace(',', '.') + " kilometres");
        }
        long m = Math.max(50, Math.round(metres / 50) * 50);
        return BlitzerDe.t(m + " Metern", m + " metres");
    }

    // ---- which route you are on ---------------------------------------------------------------

    /**
     * The routes offered (BlitzerDe.ROUTES, by their lines) and, per route: left (you drove off it while on another),
     * fixes in a row off it, where you are on it. Maps does not say which route was chosen in the directions screen:
     * you are on every route that you have not left. Routes that came while navigating (a reroute, a route check):
     * the first is the one navigated.
     */
    private static List<double[]> lines = java.util.Collections.emptyList();
    private static boolean[] left = new boolean[0];
    private static int[] offFixes = new int[0];
    private static double[] at = new double[0];
    private static volatile BlitzerDe.Route current;

    /** The route you are on as far as can be told: the first of those you have not left; null without a route. */
    static BlitzerDe.Route currentRoute() {
        return current;
    }

    /** Where on [r] you are (metres from its start), within 60 m of it; -1 off it. [last]: where you were. */
    private static double position(BlitzerDe.Route r, Location l, double last) {
        List<Integer> near = r.segments.get(BlitzerDe.tile(l.getLatitude(), l.getLongitude()));
        if (near == null) return -1;
        double here = -1, bestScore = Double.MAX_VALUE;
        for (int i : near) {
            double[] p = BlitzerDe.onSegment(l.getLatitude(), l.getLongitude(), r.line, r.cum, i);
            if (p[0] > 60) continue;
            // Where the route passes the same spot twice, the part nearest the last progress.
            double score = last < 0 ? p[0] : p[0] + Math.abs(p[1] - last) * 0.5;
            if (score < bestScore) {
                bestScore = score;
                here = p[1];
            }
        }
        return here;
    }

    /**
     * The next camera or hazard within reach ahead on the route -- on every route you may be on: one only on a route
     * you will not take (the directions screen offered several, another was chosen) is no warning. Off every route,
     * null (the heading decides).
     */
    private static Hit routeHit(Location l, double reach) {
        List<BlitzerDe.Route> routes = BlitzerDe.ROUTES;
        if (routes.isEmpty() || !BlitzerDe.routeLive()) {
            current = null;
            return null;
        }
        int n = routes.size();
        boolean same = lines.size() == n;
        for (int i = 0; same && i < n; i++) same = lines.get(i) == routes.get(i).line;
        if (!same) {
            List<double[]> ls = new java.util.ArrayList<>(n);
            for (BlitzerDe.Route r : routes) ls.add(r.line);
            lines = ls;
            left = new boolean[n];
            offFixes = new int[n];
            at = new double[n];
            java.util.Arrays.fill(at, -1);
            // While navigating, the first route of an answer is the one navigated.
            if (BlitzerDe.routesNavigated) for (int i = 1; i < n; i++) left[i] = true;
        }
        double[] here = new double[n];
        int on = 0;
        for (int i = 0; i < n; i++) {
            here[i] = left[i] ? -1 : position(routes.get(i), l, at[i]);
            if (here[i] >= 0) {
                at[i] = here[i];
                offFixes[i] = 0;
                on++;
            } else if (!left[i]) {
                offFixes[i]++;
            }
        }
        if (on == 0) return null;   // off every route: the heading decides
        // A route you are off three fixes in a row, while on another, is not yours.
        for (int i = 0; i < n; i++) if (!left[i] && here[i] < 0 && offFixes[i] >= 3) left[i] = true;
        List<Integer> mine = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) if (here[i] >= 0) mine.add(i);
        BlitzerDe.Route first = routes.get(mine.get(0));
        current = first;
        progressOn = first;
        progress = here[mine.get(0)];
        Map<Long, Double> ahead = aheadOn(first, here[mine.get(0)], reach, 0);
        for (int k = 1; k < mine.size() && !ahead.isEmpty(); k++) {
            ahead.keySet().retainAll(aheadOn(routes.get(mine.get(k)), here[mine.get(k)], reach, 200).keySet());
        }
        BlitzerDe.Cam best = null;
        double bestAhead = Double.MAX_VALUE;
        for (Map.Entry<Long, Double> e : ahead.entrySet()) {
            if (e.getValue() >= bestAhead) continue;
            best = first.cams.get(e.getKey());
            bestAhead = e.getValue();
        }
        return best == null ? null : new Hit(best, bestAhead, true);
    }

    /** The cameras and hazards warned about on [r] ahead of [here] within reach (plus [slack] metres): id -> metres. */
    private static Map<Long, Double> aheadOn(BlitzerDe.Route r, double here, double reach, double slack) {
        Map<Long, Double> out = new HashMap<>();
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            double ahead = e.getValue() - here;
            if (ahead <= 5) continue;
            BlitzerDe.Cam cam = r.cams.get(e.getKey());
            if (cam == null || ahead > reachFor(cam, reach) + slack || !BlitzerDe.warnable(cam) || muted(cam)) continue;
            out.put(e.getKey(), ahead);
        }
        return out;
    }

    /** Without a route: the nearest camera or hazard within reach on the line you are driving along. */
    private static Hit headingHit(Location l, float heading, double reach) {
        float[] result = new float[2];
        BlitzerDe.Cam best = null;
        double bestD = Double.MAX_VALUE;
        for (BlitzerDe.Cam cam : BlitzerDe.near(l.getLatitude(), l.getLongitude())) {
            if (!BlitzerDe.warnable(cam) || muted(cam)) continue;
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), cam.lat, cam.lng, result);
            double d = result[0];
            if (d > reachFor(cam, reach) || d < 10 || d >= bestD) continue;
            double off = Math.abs(((result[1] - heading) % 360 + 540) % 360 - 180);
            if (off > 45 || d * Math.sin(Math.toRadians(off)) > 70) continue;   // behind, or beside the road
            best = cam;
            bestD = d;
        }
        return best == null ? null : new Hit(best, bestD, false);
    }

    /** A tailback end is announced earlier, a hazard at least 600 m ahead. */
    private static double reachFor(BlitzerDe.Cam cam, double reach) {
        if (!cam.hazard()) return reach;
        int set = BlitzerDe.hazardReach(cam);
        if (set > 0) return set;
        return cam.group == 100 ? Math.max(reach, 1500) : Math.max(reach, 600);
    }

    // ---- section control: your average speed until its end -----------------------------------

    private static boolean sectionOn;
    private static long sectionStart;
    private static double sectionDone, sectionLength;
    private static int sectionLimit;
    private static Location sectionLast;

    private static void startSection(BlitzerDe.Cam cam) {
        sectionOn = true;
        sectionStart = SystemClock.elapsedRealtime();
        sectionDone = 0;
        sectionLimit = cam.vmax;
        sectionLast = null;
        sectionLength = 0;
        // Its end: the next section control on the route, within 25 km.
        BlitzerDe.Route r = BlitzerDe.route();
        Double from = r == null ? null : r.along.get(cam.id);
        if (r != null && from != null) {
            double best = Double.MAX_VALUE;
            for (Map.Entry<Long, Double> e : r.along.entrySet()) {
                BlitzerDe.Cam c = r.cams.get(e.getKey());
                double d = e.getValue() - from;
                if (c != null && c.group == BlitzerDe.G_SECTION && c.id != cam.id && d > 200 && d < 25_000 && d < best) best = d;
            }
            if (best < Double.MAX_VALUE) sectionLength = best;
        }
        BlitzerDe.log("section control from here" + (sectionLength > 0 ? ", " + Math.round(sectionLength) + " m" : ""));
    }

    private static void section(Location l) {
        if (!sectionOn) return;
        if (sectionLast != null) sectionDone += sectionLast.distanceTo(l);
        sectionLast = l;
        long ms = SystemClock.elapsedRealtime() - sectionStart;
        boolean done = sectionLength > 0 ? sectionDone >= sectionLength + 50 : sectionDone > 15_000 || ms > 20 * 60_000L;
        if (done) {
            sectionOn = false;
            String avg = Math.round(average()) + " km/h";
            BlitzerDe.log("section control done, average " + avg);
            Context c = App.context();
            if (c != null) android.widget.Toast.makeText(c, BlitzerDe.t("Abschnittskontrolle vorbei · Ø ", "Section control over · average ") + avg,
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private static double average() {
        double s = (SystemClock.elapsedRealtime() - sectionStart) / 1000.0;
        return s > 3 ? sectionDone / s * 3.6 : speedKmh;
    }

    /** The section control card, while one runs and nothing else is ahead. */
    private static boolean showSection() {
        if (!sectionOn || !BlitzerDe.SECTION) return false;
        double avg = average();
        String title = BlitzerDe.t("Abschnittskontrolle · Ø ", "Section control · average ") + Math.round(avg) + " km/h";
        String more = (sectionLimit > 0 ? BlitzerDe.t("Limit ", "Limit ") + sectionLimit + " km/h" : BlitzerDe.t("Limit unbekannt", "Limit unknown"))
                + (sectionLength > 0 ? BlitzerDe.t(" · noch ", " · ") + BlitzerDe.distance(Math.max(0, sectionLength - sectionDone))
                + BlitzerDe.t("", " to go") : "");
        boolean tooFast = sectionLimit > 0 && avg > sectionLimit;
        BlitzerBanner.show(-1, BlitzerDe.EMOJI[BlitzerDe.G_SECTION], title, more, null, tooFast,
                sectionLength > 0 ? Math.max(0, sectionLength - sectionDone) : sectionDone, tooFast ? 0xFFEA4335 : 0xFF34A853);
        return true;
    }

    // ---- passing, statistics -----------------------------------------------------------------

    private static void passed(BlitzerDe.Cam cam) {
        lastCam = null;
        lastMetres = Double.MAX_VALUE;
        count("pass", cam);
        if (!cam.hazard() && cam.vmax > 0 && speedKmh > cam.vmax) count("fast", cam);
        if (cam.group == BlitzerDe.G_SECTION && BlitzerDe.SECTION && !sectionOn) startSection(cam);
    }

    /** Today's and all-time counts: "warn", "pass", "fast". */
    private static void count(String what, BlitzerDe.Cam cam) {
        Context c = App.context();
        if (c == null || cam.hazard()) return;
        SharedPreferences p = BlitzerDe.prefs(c);
        String today = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date());
        SharedPreferences.Editor e = p.edit();
        if (!today.equals(p.getString("blitzer_stats_day", ""))) {
            e.putString("blitzer_stats_day", today).putInt("blitzer_stats_warn_today", 0).putInt("blitzer_stats_pass_today", 0).putInt("blitzer_stats_fast_today", 0);
            e.apply();
            e = p.edit();
        }
        e.putInt("blitzer_stats_" + what + "_today", p.getInt("blitzer_stats_" + what + "_today", 0) + 1)
                .putInt("blitzer_stats_" + what + "_total", p.getInt("blitzer_stats_" + what + "_total", 0) + 1).apply();
    }

    static String stats(Context c) {
        SharedPreferences p = BlitzerDe.prefs(c);
        String today = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date());
        boolean isToday = today.equals(p.getString("blitzer_stats_day", ""));
        int w = isToday ? p.getInt("blitzer_stats_warn_today", 0) : 0, ps = isToday ? p.getInt("blitzer_stats_pass_today", 0) : 0,
                f = isToday ? p.getInt("blitzer_stats_fast_today", 0) : 0;
        return BlitzerDe.t("Heute: ", "Today: ") + w + BlitzerDe.t(" Warnungen, ", " warnings, ") + ps + BlitzerDe.t(" Blitzer passiert", " cameras passed")
                + (f > 0 ? BlitzerDe.t(", " + f + "× zu schnell", ", " + f + "× too fast") : "")
                + BlitzerDe.t("\nInsgesamt: ", "\nAll time: ") + p.getInt("blitzer_stats_warn_total", 0) + BlitzerDe.t(" Warnungen, ", " warnings, ")
                + p.getInt("blitzer_stats_pass_total", 0) + BlitzerDe.t(" passiert", " passed");
    }

    static void resetStats(Context c) {
        SharedPreferences.Editor e = BlitzerDe.prefs(c).edit();
        for (String k : new String[]{"warn", "pass", "fast"}) e.remove("blitzer_stats_" + k + "_today").remove("blitzer_stats_" + k + "_total");
        e.apply();
    }

    // ---- muting ------------------------------------------------------------------------------

    private static String muteKey(double lat, double lng) {
        return String.format(Locale.ROOT, "%.4f,%.4f", lat, lng);
    }

    static boolean muted(BlitzerDe.Cam cam) {
        for (String k : BlitzerDe.MUTED) {
            int comma = k.indexOf(',');
            if (comma < 0) continue;
            try {
                double lat = Double.parseDouble(k.substring(0, comma)), lng = Double.parseDouble(k.substring(comma + 1));
                if (Math.abs(lat - cam.lat) < 0.001 && BlitzerDe.metres(lat, lng, cam.lat, cam.lng) <= 60) return true;
            } catch (NumberFormatException ignored) {
            }
        }
        return false;
    }

    /** This camera (or one within 60 m of it) never warns again. */
    static void mute(Context c, BlitzerDe.Cam cam) {
        Set<String> set = BlitzerDe.stringSet(c, BlitzerDe.KEY_MUTED);
        set.add(muteKey(cam.lat, cam.lng));
        BlitzerDe.setStringSet(c, BlitzerDe.KEY_MUTED, set);
        BlitzerDe.log("muted " + BlitzerDe.title(cam));
        clear();
    }

    /** No warnings for [minutes]; 0 = on again. */
    static void muteAll(Context c, int minutes) {
        BlitzerDe.prefs(c).edit().putLong(BlitzerDe.KEY_MUTED_UNTIL, minutes > 0 ? System.currentTimeMillis() + minutes * 60_000L : 0).commit();
        BlitzerDe.settingsChanged(c);
        if (minutes > 0) clear();
    }

    /** The camera on the card now, for its menu. */
    static BlitzerDe.Cam current() {
        return lastCam;
    }

    // ---- countries without warnings ---------------------------------------------------------

    private static volatile String country;
    private static volatile long countryTile = Long.MIN_VALUE;
    private static volatile boolean countryBusy;
    private static final ExecutorService GEO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ua-blitzer-geo");
        t.setDaemon(true);
        return t;
    });

    /** Which country you are in, from Android's geocoder, once a square (about 25 km). */
    private static void country(Location l) {
        if (BlitzerDe.COUNTRIES.isEmpty() || countryBusy) return;
        long key = BlitzerDe.tile(l.getLatitude(), l.getLongitude());
        if (key == countryTile) return;
        Context c = App.context();
        if (c == null || !android.location.Geocoder.isPresent()) return;
        countryBusy = true;
        double lat = l.getLatitude(), lng = l.getLongitude();
        GEO.execute(() -> {
            try {
                List<android.location.Address> a = new android.location.Geocoder(c, Locale.ROOT).getFromLocation(lat, lng, 1);
                if (a != null && !a.isEmpty() && a.get(0).getCountryCode() != null) {
                    country = a.get(0).getCountryCode().toUpperCase(Locale.ROOT);
                    countryTile = key;
                }
            } catch (Throwable t) {
                BlitzerDe.log("country: " + t);
                countryTile = key;   // no geocoder answer: asked again in the next square
            } finally {
                countryBusy = false;
            }
        });
    }

    static boolean countryMuted() {
        String cc = country;
        return cc != null && BlitzerDe.COUNTRIES.contains(cc);
    }

    static String countryNote() {
        if (BlitzerDe.COUNTRIES.isEmpty()) return null;
        String cc = country;
        if (cc == null) return BlitzerDe.t("Land noch unbekannt", "country not known yet");
        return countryMuted() ? BlitzerDe.t("stumm in ", "muted in ") + cc : null;
    }
}
