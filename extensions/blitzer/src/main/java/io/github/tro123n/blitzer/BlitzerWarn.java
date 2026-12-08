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
 * The preview looks further ahead along the route and colours the last metres before a camera. How far both reach
 * goes by the speed of the last while (CardBrain.cruise) unless set; what shows stays until it is passed -- braking
 * for it, slowing under its limit, a wobble of GPS at a border take nothing back that comes again a moment later.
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
    /** How far ahead each camera was when its first warning came (the guard's near pattern only when it was farther). */
    private static final Map<Long, Double> firstAt = new HashMap<>();
    private static BlitzerDe.Cam lastCam;
    private static double lastMetres = Double.MAX_VALUE;
    private static float speedKmh;
    /** Since when you are slower than 11 km/h (0: not), and fixes in a row without anything ahead. */
    private static long slowSince;
    private static int missed;
    /** The speed the automatic distances go by (CardBrain.cruise, m/s), and when it was last worked out (elapsed ms). */
    private static volatile double cruise;
    private static long cruiseAt;
    /**
     * The camera whose warning shows: it stays until passed -- braking for it shrinks the distance by the speed, and
     * slowing under its limit is what the warning asked for (it does not go and come back).
     */
    private static long alertFor = Long.MIN_VALUE;
    /** The camera whose last metres show in colour: so until it is passed (no blinking where GPS wobbles at their start). */
    private static long stretchFor = Long.MIN_VALUE;
    /** The distances last written to the recording (written again as they change). */
    private static int leadTold;
    private static double reachTold;

    /** Moving faster than walking in the last two minutes (for the data saver and the background service). */
    static boolean moving() {
        return moving && SystemClock.elapsedRealtime() - movedAt < 120_000L;
    }

    static long movedAt() {
        return movedAt;
    }

    /** Where you last got 150 m on from, and when (elapsedRealtime): however slowly -- a jam is a drive too. */
    private static Location gotOnFrom;
    private static volatile long gotOnAt;

    static long gotOnAt() {
        return gotOnAt;
    }

    /** The speed the distances go by (m/s): the speed now, or falling slowly from a faster one (CardBrain.cruise). */
    static double cruise() {
        return cruise;
    }

    /** Your speed at the last fix, km/h. */
    static float speed() {
        return speedKmh;
    }

    // ---- what the last minute and a half looked like: a report's guess ----------------------

    /** Speeds of the last 90 s: when (elapsedRealtime) and how fast (km/h), oldest first. */
    private static final long[] SPEED_AT = new long[120];
    private static final float[] SPEED_KMH = new float[120];
    private static int speedCount, speedNext;

    private static synchronized void remember(float kmh) {
        SPEED_AT[speedNext] = SystemClock.elapsedRealtime();
        SPEED_KMH[speedNext] = kmh;
        speedNext = (speedNext + 1) % SPEED_AT.length;
        speedCount = Math.min(SPEED_AT.length, speedCount + 1);
    }

    /** The speeds kept, oldest first, from the last [ms]: {when, km/h} each. */
    static synchronized float[][] speeds(long ms) {
        long now = SystemClock.elapsedRealtime();
        java.util.List<float[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < speedCount; i++) {
            int k = (speedNext - speedCount + i + SPEED_AT.length) % SPEED_AT.length;
            if (now - SPEED_AT[k] <= ms) out.add(new float[]{(now - SPEED_AT[k]) / -1000f, SPEED_KMH[k]});
        }
        return out.toArray(new float[0][]);
    }

    /**
     * What you might be about to report, from how you drove (a report where you are): {index of Report.KINDS, why}
     * -- hard braking from speed, or standing after a fast drive: a tailback's end; nothing clear: null.
     * [speeds]: {seconds ago (negative), km/h}, oldest first.
     */
    static Object[] guess(float[][] speeds) {
        if (speeds == null || speeds.length < 3) return null;
        float now = speeds[speeds.length - 1][1], fastest = 0;
        for (float[] s : speeds) fastest = Math.max(fastest, s[1]);
        // Braking hard: 35 km/h or more lost within 12 s from 50 or more, slow now.
        for (int i = 0; i < speeds.length; i++) {
            if (speeds[i][1] < 50) continue;
            for (int j = i + 1; j < speeds.length && speeds[j][0] - speeds[i][0] <= 12; j++) {
                if (speeds[j][1] <= speeds[i][1] - 35 && now < 30) {
                    return new Object[]{5, BlitzerDe.t("du hast gerade stark gebremst", "you just braked hard")};
                }
            }
        }
        if (fastest >= 70 && now < 8) return new Object[]{5, BlitzerDe.t("du stehst nach schneller Fahrt", "you stopped after a fast drive")};
        return null;
    }

    /** Where on [r] you are, in metres from its start, or -1. */
    static double progressOn(BlitzerDe.Route r) {
        return progressOn == r ? progress : -1;
    }

    static void gps(Location l) {
        long t0 = System.nanoTime();
        try {
            warn(l);
        } catch (Throwable t) {
            BlitzerDe.log("warning: " + t);
        }
        Trace.slow("warning: the fix", t0);
    }

    private static final class Hit {
        final BlitzerDe.Cam cam;
        final double metres;
        final boolean onRoute;
        /** On the drive mode's way (Drive), not on a route of Maps'. */
        final boolean onWay;

        Hit(BlitzerDe.Cam cam, double metres, boolean onRoute) {
            this(cam, metres, onRoute, false);
        }

        Hit(BlitzerDe.Cam cam, double metres, boolean onRoute, boolean onWay) {
            this.cam = cam; this.metres = metres; this.onRoute = onRoute; this.onWay = onWay;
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
        remember(speedKmh);
        // The automatic drive mode: on from 20 km/h -- by the speed GPS itself measured on a good fix only (a position
        // jumping about indoors makes a speed too, and would switch it on at home).
        boolean measured = l.hasSpeed() && android.location.LocationManager.GPS_PROVIDER.equals(l.getProvider())
                && (!l.hasAccuracy() || l.getAccuracy() <= 30f);
        Drive.speed(measured ? l.getSpeed() : 0f);
        if (measured) Drive.early(l, l.getSpeed());
        // Every fix, also slow or muted: below 20 km/h it stops leaving cameras out (a jumping position is no speed).
        Direction.fix(l, measured ? l.getSpeed() : 0f, heading);
        if (speed >= 3f) {
            moving = true;
            movedAt = SystemClock.elapsedRealtime();
        }
        if (!l.hasAccuracy() || l.getAccuracy() <= 40f) {
            if (gotOnFrom == null || gotOnFrom.distanceTo(l) > 150f) {
                if (gotOnFrom != null) gotOnAt = SystemClock.elapsedRealtime();
                gotOnFrom = l;
            }
        }
        section(l);
        if (!BlitzerDe.ALERT) {
            clear();
            return;
        }
        // Muted for a while: the card still shows what lies ahead -- silently (no chime, voice, buzz, flash or glow).
        boolean silent = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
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
        // How far ahead the warning and the preview (with the card's strip) reach: as set, or by the speed -- the
        // speed of the last while (CardBrain.cruise), so braking pulls no warning in and no preview back.
        long nowMs = SystemClock.elapsedRealtime();
        cruise = CardBrain.cruise(cruise, speed, cruiseAt == 0 ? 0 : (nowMs - cruiseAt) / 1000.0);
        cruiseAt = nowMs;
        double reach = BlitzerDe.warnMetres(cruise);
        int lead = BlitzerDe.leadMetres(cruise);
        if (Trace.on() && (lead != leadTold || Math.abs(reach - reachTold) >= 50)) {
            leadTold = lead;
            reachTold = reach;
            Trace.event(String.format(java.util.Locale.ROOT, "Abstände: Vorschau %d m, Warnung %.0f m (nach %.0f km/h)", lead, reach, cruise * 3.6));
        }
        // On the route the preview looks further ahead than the warning; off it, as far as the warning. What shows
        // now is looked for until it is passed, however the distances change meanwhile.
        double ahead = BlitzerDe.BADGE ? Math.max(reach, lead) : reach;
        if (lastCam != null && lastMetres < 50_000) ahead = Math.max(ahead, lastMetres + 150);
        Hit hit = routeHit(l, ahead);
        // No route of Maps': the drive mode's way ahead is one (Drive); else the line you are driving along.
        if (hit == null) hit = driveHit(l, ahead);
        if (hit == null && !Float.isNaN(heading)) hit = headingHit(l, heading, reach);
        // The camera warned about last is behind you now -- also when the last fix had it 80 m or more ahead (fast, or
        // fixes far apart): then by where it lies from you now.
        boolean lastBehind = lastCam != null && lastMetres >= 80 && behind(l, lastCam, heading);
        // One fix off the route or without a heading (the GPS wanders): what is shown stays, unless it was just passed.
        if (hit == null && lastCam != null && lastMetres >= 80 && !lastBehind && ++missed < 3) return;
        missed = 0;
        if (lastCam != null && (hit == null || hit.cam.id != lastCam.id) && (lastMetres < 80 || lastBehind)) passed(lastCam);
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
        // In the card only (the setting "Warnen" off for its kind): shown there silently -- no chime, voice,
        // flashing, vibration, glow or notification.
        boolean loud = BlitzerDe.warnable(cam) && !silent;
        String icon = BlitzerDe.emojiOf(cam), what = BlitzerDe.title(cam);
        int color = color(cam);
        // Only when speeding: under the limit (plus the tolerance), no card, no sound -- and no glowing edges either.
        int tolerance = BlitzerDe.SPEEDING_TOLERANCE[BlitzerDe.SPEEDING];
        boolean underLimit = tolerance >= 0 && !cam.hazard() && cam.vmax > 0 && speedKmh <= cam.vmax + tolerance;
        // Its warning showing already: it stays until passed (see alertFor).
        boolean held = cam.id == alertFor;
        badge(cam, icon, hit, color, loud && (!underLimit || held));
        // Further ahead than the warning distance: the preview only.
        if (hit.metres > reachFor(cam, reach) && !held) {
            sectionOrHideCard();
            return;
        }
        if (underLimit && !held) {
            sectionOrHideCard();
            return;
        }
        alertFor = cam.id;
        StringBuilder more = new StringBuilder(hit.onWay ? BlitzerDe.t("Auf deinem Weg", "On your way")
                : hit.onRoute ? BlitzerDe.t("Auf deiner Route", "On your route") : BlitzerDe.t("Voraus", "Ahead"));
        String when = BlitzerDe.shortTime(cam);
        if (!when.isEmpty()) more.append(" · ").append(when);
        String sure = BlitzerDe.trustLabel(cam);
        if (!sure.isEmpty()) more.append(" · ").append(sure);
        // Which way it measures, where Blitzer.de's description says so (it gives no direction otherwise).
        String way = way(cam);
        if (!way.isEmpty()) more.append(" · ").append(BlitzerDe.t("misst ", "measures ")).append(way);
        // Hazards close behind it: "+2 weitere auf 2 km".
        int behind = hit.onRoute ? clusterAfter(cam, hit.metres) : 0;
        if (behind > 0) more.append(" · +").append(behind).append(BlitzerDe.t(" weitere auf 2 km", " more within 2 km"));
        String speedLine = null;
        boolean tooFast = false;
        if (BlitzerDe.SPEED_CARD && !cam.hazard()) {
            // Your speed beside its limit: "Du 87 · erlaubt 50", red above it.
            speedLine = BlitzerDe.t("Du ", "You ") + Math.round(speedKmh) + " km/h"
                    + (cam.vmax > 0 ? BlitzerDe.t(" · erlaubt ", " · limit ") + cam.vmax : "");
            tooFast = cam.vmax > 0 && speedKmh > cam.vmax;
        }
        if (Trace.on()) Trace.event(String.format(java.util.Locale.ROOT, "warning: %s %.0f m, on route %s", what, hit.metres, hit.onRoute));
        BlitzerBanner.show(cam.id, icon, CardBrain.glyphOf(cam), what, more.toString(), speedLine, tooFast, hit.metres, color, loud);
        // The card only -- or slowed under its limit since its warning came: nothing more to say (no second warning).
        if (!loud || underLimit) return;
        String distance = BlitzerDe.distance(hit.metres);
        if (BlitzerDe.BACKGROUND && !BlitzerBanner.hasHost()) BlitzerVoice.notify(cam.id, icon + " " + what, distance + " · " + more);
        long now = SystemClock.elapsedRealtime();
        Long at = warned.get(cam.id);
        if (at == null || now - at > 5 * 60_000L) {
            warned.put(cam.id, now);
            secondDone.remove(cam.id);
            if (warned.size() > 200) warned.values().removeIf(t -> now - t > 10 * 60_000L);
            BlitzerDe.log("ahead: " + what + ", " + Math.round(hit.metres) + " m" + (hit.onRoute ? " on the route" : ""));
            if (BlitzerDe.CHIME) Chime.camera();
            // The voice after the chime, not over it.
            if (BlitzerDe.VOICE) BlitzerVoice.sayAfter(announcement(cam, hit.metres), BlitzerDe.CHIME && !Mute.muted() ? Chime.CAMERA_MS : 0);
            // The screen-off guard's own pattern (cameras and police checks only); else the plain buzz, as chosen.
            boolean guard = Pocket.warn(cam, false);
            if (!guard && BlitzerDe.VIBRATE && !cam.hazard()) BlitzerVoice.vibrate(false);   // cameras only, never jams or roadworks
            firstAt.put(cam.id, hit.metres);
            if (firstAt.size() > 200) firstAt.clear();
            if (BlitzerDe.FLASH) BlitzerBanner.flash(color);
            count("warn", cam);
        } else if (!cam.hazard() && secondDue(cam.id, hit.metres) && secondDone.add(cam.id)) {
            boolean second = BlitzerDe.SECOND > 0 && hit.metres <= BlitzerDe.SECOND_METRES[BlitzerDe.SECOND];
            if (second && BlitzerDe.CHIME) Chime.camera();
            if (second && BlitzerDe.VOICE) BlitzerVoice.sayAfter(BlitzerDe.t("Noch ", "") + spoken(hit.metres, true) + BlitzerDe.t("", " to go"),
                    BlitzerDe.CHIME && !Mute.muted() ? Chime.CAMERA_MS : 0);
            boolean guard = Pocket.warn(cam, true);
            if (second && !guard && BlitzerDe.VIBRATE) BlitzerVoice.vibrate(true);
        }
    }

    /** Whether [cam] lies behind you at fix [l] (driving [heading], NaN: not known): within 40 m, or back and near. */
    private static boolean behind(Location l, BlitzerDe.Cam cam, float heading) {
        float[] r = new float[2];
        Location.distanceBetween(l.getLatitude(), l.getLongitude(), cam.lat, cam.lng, r);
        if (r[0] < 40) return true;
        if (Float.isNaN(heading)) return false;
        double off = Math.abs(((r[1] - heading) % 360 + 540) % 360 - 180);
        return off > 110 && r[0] < 250;   // well back, and near (a hairpin's far side ahead is neither)
    }

    /**
     * A test warning, from the settings: a mobile camera 500 m ahead, 50 -- the chime, the voice and the vibration as
     * set now, at the volume set. Returns what it did, for the note on the screen.
     */
    static String sample() {
        BlitzerDe.Cam cam = new BlitzerDe.Cam(-777, 0, 0, "1", 50, 0, true, "", BlitzerDe.G_MOBILE, "");
        java.util.List<String> did = new java.util.ArrayList<>();
        if (BlitzerDe.CHIME) {
            Chime.camera();
            did.add(BlitzerDe.t("Ton", "chime"));
        }
        if (BlitzerDe.VOICE) {
            // The test speaks also while the warnings are muted for a while (that holds back only real warnings' voice).
            String said = announcement(cam, 500);
            long after = BlitzerDe.CHIME && !Mute.muted() ? Chime.CAMERA_MS : 0;
            if (after > 0) BlitzerDe.MAIN.postDelayed(() -> BlitzerVoice.say(said), after);
            else BlitzerVoice.say(said);
            did.add(BlitzerDe.t("Ansage", "voice"));
        }
        if (BlitzerDe.VIBRATE) {
            BlitzerVoice.vibrate(false);
            did.add(BlitzerDe.t("Vibration", "vibration"));
        }
        if (did.isEmpty()) return BlitzerDe.t("Ton, Ansage und Vibration sind alle aus", "Chime, voice and vibration are all off");
        return BlitzerDe.t("Probe: ", "Test: ") + String.join(", ", did) + (Mute.muted() ? BlitzerDe.t(" – stumm geschaltet!", " -- muted!") : "");
    }

    /** Which way each camera measures, read from its description once (not at every fix while it is ahead). */
    private static final Map<Long, String[]> WAYS = new HashMap<>();

    private static String way(BlitzerDe.Cam cam) {
        if (cam.hazard()) return "";
        String text = cam.desc + " " + cam.note;
        String[] kept = WAYS.get(cam.id);
        // Kept with the text it came from: a description changed in a new download is read again.
        if (kept != null && kept[0].equals(text)) return BlitzerText.local(kept[1]);
        if (WAYS.size() > 300) WAYS.clear();
        String way = BlitzerText.direction(text);
        WAYS.put(cam.id, new String[]{text, way});
        return BlitzerText.local(way);
    }

    /**
     * Whether the second warning is due [metres] before camera [id]: the second warning's distance (the setting), or
     * the screen-off guard's near pattern 200 m before it -- unless the first warning came that close already.
     */
    private static boolean secondDue(long id, double metres) {
        Double first = firstAt.get(id);
        // The first warning came that close already (you turned into the road just before it): no second one a
        // second later -- it would chime and speak twice in a row.
        if (BlitzerDe.SECOND > 0 && metres <= BlitzerDe.SECOND_METRES[BlitzerDe.SECOND]) {
            return first == null || first > BlitzerDe.SECOND_METRES[BlitzerDe.SECOND] + 80;
        }
        if (!Pocket.on() || metres > Pocket.NEAR_METRES) return false;
        return first == null || first > Pocket.NEAR_METRES + 80;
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
    private static void badge(BlitzerDe.Cam cam, String icon, Hit hit, int color, boolean loud) {
        boolean here = hit.onRoute || BlitzerDe.BADGE_FREE;
        int stretch = BlitzerDe.STRETCH_METRES[BlitzerDe.STRETCH];
        int stretchColor = BlitzerDe.STRETCH_COLORS[BlitzerDe.STRETCH_COLOR];
        // The last metres: from their start until passed -- 60 m of GPS wobble back over their start change nothing.
        boolean last = stretch > 0 && (hit.metres <= stretch || (cam.id == stretchFor && hit.metres <= stretch + 60));
        stretchFor = last ? cam.id : Long.MIN_VALUE;
        if (BlitzerDe.BADGE && here) {
            if (Trace.on()) Trace.event(String.format(java.util.Locale.ROOT, "ahead: %s %.0f m, on route %s", cam.code, hit.metres, hit.onRoute));
            BlitzerBanner.badge(cam.id, icon, CardBrain.glyphOf(cam), hit.metres, BlitzerDe.BADGE_LIMIT && !cam.hazard() ? cam.vmax : 0,
                    stretch, last, color, stretchColor);
        } else {
            BlitzerBanner.badgeHide();
        }
        // The glowing edges are a warning: not for what is in the card only.
        BlitzerBanner.glow(loud && BlitzerDe.GLOW && here && last, stretchColor);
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
        alertFor = Long.MIN_VALUE;
        BlitzerBanner.hide();
        BlitzerVoice.cancel();
    }

    private static void hideBadge() {
        stretchFor = Long.MIN_VALUE;
        BlitzerBanner.badgeHide();
        BlitzerBanner.glow(false, 0);
    }

    private static void sectionOrHideCard() {
        if (!showSection()) hideCard();
    }

    /** The hazards on your route within 2 km after [cam] ([metres] ahead) -- a cluster of them ahead. */
    private static int clusterAfter(BlitzerDe.Cam cam, double metres) {
        BlitzerDe.Route r = current;
        if (r == null || !cam.hazard()) return 0;
        double here = progressOn(r);
        if (here < 0) return 0;
        double at = here + metres;
        int n = 0;
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            if (e.getKey() == cam.id) continue;
            double d = e.getValue() - at;
            if (d <= 0 || d > 2000) continue;
            BlitzerDe.Cam c = r.cams.get(e.getKey());
            if (c != null && c.hazard() && BlitzerDe.carded(c) && !muted(c) && !dismissed(c)) n++;
        }
        return n;
    }

    /** "Mobiler Blitzer in 400 Metern, Tempo 50" */
    private static String announcement(BlitzerDe.Cam cam, double metres) {
        String limit = cam.vmax > 0 && !cam.hazard() ? BlitzerDe.f(", Tempo %s", ", limit %s", cam.vmax) : "";
        return BlitzerDe.nameOf(cam) + BlitzerDe.t(" in ", " in ") + spoken(metres) + limit;
    }

    /** "400 Metern", "1,5 Kilometern": after "in" (the warning). */
    private static String spoken(double metres) {
        return spoken(metres, false);
    }

    /** As above; [left]: after "Noch" (the second warning) -- "Noch 200 Meter", not "Noch 200 Metern". */
    private static String spoken(double metres, boolean left) {
        if (metres >= 1000) {
            String km = String.format(Locale.GERMANY, "%.1f", metres / 1000).replace(",0", "");
            // "in 1 Kilometer", not "in 1 Kilometern" (one kilometre, not kilometres).
            if (km.equals("1")) return BlitzerDe.t("1 Kilometer", "1 kilometre");
            String n = BlitzerDe.GERMAN ? km : km.replace(',', '.');
            return left ? BlitzerDe.f("%s Kilometer", "%s kilometres", n) : BlitzerDe.f("%s Kilometern", "%s kilometres", n);
        }
        long m = Math.max(50, Math.round(metres / 50) * 50);
        return left ? BlitzerDe.f("%s Meter", "%s metres", m) : BlitzerDe.f("%s Metern", "%s metres", m);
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

    /**
     * For Waze's alerts: metres along Maps' route you are on to [lat],[lng] (40 m beside it at most), -1 when it is not
     * on the route ahead, NaN without a route you are on (they go by the drive mode's way or the heading then).
     */
    static double aheadOnRoute(double lat, double lng) {
        BlitzerDe.Route r = current;
        if (r == null || !BlitzerDe.ROUTES.contains(r) || !BlitzerDe.routeLive()) return Double.NaN;
        double here = progressOn(r);
        if (here < 0) return Double.NaN;
        double best = Double.MAX_VALUE, along = -1;
        List<Integer> near = r.segments.get(BlitzerDe.tile(lat, lng));
        if (near == null) return -1;
        for (int i : near) {
            double[] p = BlitzerDe.onSegment(lat, lng, r.line, r.cum, i);
            if (p[1] - here < 5) continue;
            if (p[0] < best) {
                best = p[0];
                along = p[1];
            }
        }
        return best > 40 ? -1 : along - here;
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
        if (on == 0) {
            // Off every route still counted, yet on one set aside: Maps guides along that one after all (an answer's
            // first route is not always the one driven) -- it is yours again, and the card counts what lies on it.
            for (int i = 0; i < n; i++) {
                if (!left[i]) continue;
                double p = position(routes.get(i), l, at[i]);
                if (p < 0) continue;
                left[i] = false;
                here[i] = at[i] = p;
                offFixes[i] = 0;
                on++;
            }
            if (on == 0) return null;   // off every route: the heading decides
            if (Trace.on()) Trace.event("route: on another of the routes offered, counted as yours");
        }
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
            if (cam == null || ahead > reachFor(cam, reach) + slack || !BlitzerDe.carded(cam) || muted(cam) || dismissed(cam)) continue;
            if (Direction.active() && Direction.otherSide(cam, bearingAt(r, e.getValue()))) {
                otherSide(cam);
                continue;
            }
            out.put(e.getKey(), ahead);
        }
        return out;
    }

    /** The direction of route [r] at [metres] from its start (degrees), NaN when not known. */
    static double bearingAt(BlitzerDe.Route r, double metres) {
        double[] line = r.line, cum = r.cum;
        int n = Math.min(cum.length, line.length / 2);
        if (n < 2) return Double.NaN;
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (cum[mid] <= metres) lo = mid;
            else hi = mid;
        }
        // Over 30 m or so around the spot: one short bend of the line says little.
        int a = lo, b = hi;
        while (a > 0 && metres - cum[a] < 15) a--;
        while (b < n - 1 && cum[b] - metres < 15) b++;
        return Roads.bearing(line[2 * a], line[2 * a + 1], line[2 * b], line[2 * b + 1]);
    }

    /** Cameras left out for the other direction (logged and counted once each, however often they come up). */
    private static final Set<Long> otherSideIds = new HashSet<>();

    private static void otherSide(BlitzerDe.Cam cam) {
        if (otherSideIds.size() > 500) otherSideIds.clear();
        if (!otherSideIds.add(cam.id)) return;
        Direction.counted();
        BlitzerDe.log("direction: " + cam.code + " " + cam.id + " on the other carriageway, left out");
        if (Trace.on()) Trace.event("Gegenrichtung: " + cam.code + " " + cam.id + " weggelassen");
    }

    /** The drive mode's way last used, and where on it you were. */
    private static BlitzerDe.Route driveOn;
    private static double driveAt = -1;

    /** The drive mode on or off, or its way gone: where you were on it is forgotten. Main thread. */
    static void driveChanged() {
        driveOn = null;
        driveAt = -1;
        if (!Drive.active() && current != null && !BlitzerDe.ROUTES.contains(current)) current = null;
    }

    /**
     * The drive mode (Drive): its way ahead is the route -- the next camera or hazard on it within reach, measured along
     * it. Off it (or no way yet), null: the line you drive along decides.
     */
    private static Hit driveHit(Location l, double reach) {
        BlitzerDe.Route r = Drive.route();
        if (r == null) return null;
        // A new way each fix or so: where you were on the last one says little about this one.
        double here = position(r, l, r == driveOn ? driveAt : -1);
        if (here < 0) return null;
        driveOn = r;
        driveAt = here;
        current = r;
        progressOn = r;
        progress = here;
        BlitzerDe.Cam best = null;
        double bestAhead = Double.MAX_VALUE;
        for (Map.Entry<Long, Double> e : aheadOn(r, here, reach, 0).entrySet()) {
            if (e.getValue() >= bestAhead) continue;
            best = r.cams.get(e.getKey());
            bestAhead = e.getValue();
        }
        return best == null ? null : new Hit(best, bestAhead, true, true);
    }

    /** Without a route: the nearest camera or hazard (closures aside) within reach on the line you are driving along. */
    private static Hit headingHit(Location l, float heading, double reach) {
        float[] result = new float[2];
        BlitzerDe.Cam best = null;
        double bestD = Double.MAX_VALUE;
        for (BlitzerDe.Cam cam : BlitzerDe.near(l.getLatitude(), l.getLongitude())) {
            // A closure is a route's matter: without a route chosen it never comes up (only on the route's warnings).
            if ("closure".equals(cam.code) || !BlitzerDe.carded(cam) || muted(cam) || dismissed(cam)) continue;
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), cam.lat, cam.lng, result);
            double d = result[0];
            if (d > reachFor(cam, reach) || d < 10 || d >= bestD) continue;
            double off = Math.abs(((result[1] - heading) % 360 + 540) % 360 - 180);
            if (off > 45 || d * Math.sin(Math.toRadians(off)) > 70) continue;   // behind, or beside the road
            if (Direction.active() && Direction.otherSide(cam, heading)) {
                otherSide(cam);
                continue;
            }
            best = cam;
            bestD = d;
        }
        return best == null ? null : new Hit(best, bestD, false);
    }

    /**
     * How far ahead [cam] comes up, [reach] being the cameras' (the warning's or the preview's): a hazard as set for its
     * kind, else by itself at least 600 m ahead -- a tailback's end 1.5 km, at speed a minute's drive (up to 3 km).
     */
    private static double reachFor(BlitzerDe.Cam cam, double reach) {
        if (!cam.hazard()) return reach;
        int set = BlitzerDe.hazardReach(cam);
        if (set > 0) return set;
        if (cam.group == 100) return Math.max(reach, Math.min(3000, Math.max(1500, cruise * 60)));
        return Math.max(reach, 600);
    }

    // ---- section control: your average speed until its end -----------------------------------

    private static boolean sectionOn;
    private static long sectionStart;
    private static double sectionDone, sectionLength;
    private static int sectionLimit;
    private static Location sectionLast;
    /** The camera that ends the section running or just over: passing it starts no new one. */
    private static long sectionEndId = Long.MIN_VALUE;

    private static void startSection(BlitzerDe.Cam cam) {
        sectionOn = true;
        sectionStart = SystemClock.elapsedRealtime();
        sectionDone = 0;
        sectionLimit = cam.vmax;
        sectionLast = null;
        sectionLength = 0;
        // Its end: the next section control on the route (or the drive mode's way), within 25 km.
        BlitzerDe.Route r = BlitzerDe.route();
        if (r == null || !r.along.containsKey(cam.id)) r = Drive.route();
        Double from = r == null ? null : r.along.get(cam.id);
        sectionEndId = Long.MIN_VALUE;
        if (r != null && from != null) {
            double best = Double.MAX_VALUE;
            for (Map.Entry<Long, Double> e : r.along.entrySet()) {
                BlitzerDe.Cam c = r.cams.get(e.getKey());
                double d = e.getValue() - from;
                if (c != null && c.group == BlitzerDe.G_SECTION && c.id != cam.id && d > 200 && d < 25_000 && d < best) {
                    best = d;
                    sectionEndId = c.id;
                }
            }
            if (best < Double.MAX_VALUE) sectionLength = best;
        }
        BlitzerDe.log("section control from here" + (sectionLength > 0 ? ", " + Math.round(sectionLength) + " m" : ""));
    }

    private static void section(Location l) {
        if (!sectionOn) return;
        // Standing in a jam the position wanders a few metres each fix: not driven. Counted once it moved clearly
        // (beyond the fix's accuracy) or the fix itself says it moves.
        if (sectionLast == null) {
            sectionLast = l;
        } else {
            float d = sectionLast.distanceTo(l);
            float noise = Math.max(8f, l.hasAccuracy() ? Math.min(30f, l.getAccuracy()) : 10f);
            if ((l.hasSpeed() && l.getSpeed() >= 1.5f) || d >= noise) {
                sectionDone += d;
                sectionLast = l;
            }
        }
        long ms = SystemClock.elapsedRealtime() - sectionStart;
        boolean done = sectionLength > 0 ? sectionDone >= sectionLength + 50 : sectionDone > 15_000 || ms > 20 * 60_000L;
        // A section whose length is known but left (a turn off it, the GPS lost for long): over after twice its time.
        if (!done && sectionLength > 0 && ms > Math.max(20 * 60_000L, (long) (sectionLength / 8.0 * 1000) * 2)) done = true;
        if (done) sectionOver();
    }

    private static void sectionOver() {
        if (!sectionOn) return;
        sectionOn = false;
        String avg = Math.round(average()) + " km/h";
        BlitzerDe.log("section control done, average " + avg);
        BlitzerDe.toastInMaps(BlitzerDe.t("Abschnittskontrolle vorbei · Ø ", "Section control over · average ") + avg, true);
    }

    private static double average() {
        double s = (SystemClock.elapsedRealtime() - sectionStart) / 1000.0;
        return s > 3 ? sectionDone / s * 3.6 : speedKmh;
    }

    /**
     * The section control running now: {your average km/h, its limit (0: not known), metres still to go (-1: not
     * known), the most you may drive the rest (km/h; 0: no limit to keep; -1: the average stays above the limit)};
     * null when none runs.
     */
    static double[] sectionNow() {
        if (!sectionOn || !BlitzerDe.SECTION) return null;
        double left = sectionLength > 0 ? Math.max(0, sectionLength - sectionDone) : -1;
        double seconds = (SystemClock.elapsedRealtime() - sectionStart) / 1000.0;
        double most = sectionLimit > 0 && left > 0 ? required(sectionLimit, sectionDone, left, seconds) : 0;
        return new double[]{average(), sectionLimit, left, most};
    }

    /**
     * The fastest you may drive the [left] metres still to go so that your average over the whole section stays
     * within [limit] km/h, having done [done] metres in [seconds]: km/h; 0 when any speed will do (slow enough so
     * far); -1 when only a crawl (under 20 km/h) would still bring the average under the limit.
     */
    static double required(int limit, double done, double left, double seconds) {
        if (limit <= 0 || left <= 0) return 0;
        double allowed = (done + left) / (limit / 3.6);   // the least time all of it may take at the limit
        double rest = allowed - seconds;
        if (rest <= 0) return 0;
        double most = left / rest * 3.6;
        return most < 20 ? -1 : most;
    }

    /** "Rest max. 74 km/h", "Ø bleibt wohl über dem Limit", or "" (nothing to keep). */
    static String requiredLine(double most) {
        if (most < 0) return BlitzerDe.t("Ø bleibt wohl über dem Limit", "average likely stays above the limit");
        if (most <= 0 || most > 250) return "";
        return BlitzerDe.t("Rest max. ", "rest at most ") + Math.round(Math.floor(most)) + " km/h";
    }

    /** The section control card, while one runs and nothing else is ahead. */
    private static boolean showSection() {
        if (!sectionOn || !BlitzerDe.SECTION) return false;
        double avg = average();
        String title = BlitzerDe.t("Abschnittskontrolle · Ø ", "Section control · average ") + Math.round(avg) + " km/h";
        double[] now = sectionNow();
        String keep = now == null ? "" : requiredLine(now[3]);
        String more = (sectionLimit > 0 ? BlitzerDe.t("Limit ", "Limit ") + sectionLimit + " km/h" : BlitzerDe.t("Limit unbekannt", "Limit unknown"))
                + (sectionLength > 0 ? BlitzerDe.t(" · noch ", " · ") + BlitzerDe.distance(Math.max(0, sectionLength - sectionDone))
                + BlitzerDe.t("", " to go") : "") + (keep.isEmpty() ? "" : " · " + keep);
        boolean tooFast = sectionLimit > 0 && avg > sectionLimit;
        BlitzerBanner.show(-1, BlitzerDe.EMOJI[BlitzerDe.G_SECTION], Icons.SECTION, title, more, null, tooFast,
                sectionLength > 0 ? Math.max(0, sectionLength - sectionDone) : sectionDone, tooFast ? 0xFFEA4335 : 0xFF34A853, true);
        return true;
    }

    // ---- passing, statistics -----------------------------------------------------------------

    private static void passed(BlitzerDe.Cam cam) {
        lastCam = null;
        lastMetres = Double.MAX_VALUE;
        BlitzerBanner.passed(cam);   // a tick on the card for a moment
        count("pass", cam);
        if (!cam.hazard() && cam.vmax > 0 && speedKmh > cam.vmax) count("fast", cam);
        // The end of the section just driven (it may be over a fix before its camera counts as passed) starts none.
        if (cam.group == BlitzerDe.G_SECTION && BlitzerDe.SECTION && !sectionOn && cam.id != sectionEndId) startSection(cam);
        if (cam.id == sectionEndId && sectionOn && sectionDone >= sectionLength - 300) sectionOver();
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
                + (f > 0 ? BlitzerDe.f(", %s× zu schnell", ", %s× too fast", f) : "")
                + BlitzerDe.t("\nInsgesamt: ", "\nAll time: ") + p.getInt("blitzer_stats_warn_total", 0) + BlitzerDe.t(" Warnungen, ", " warnings, ")
                + p.getInt("blitzer_stats_pass_total", 0) + BlitzerDe.t(" passiert", " passed")
                + (p.getInt("blitzer_stats_fast_total", 0) > 0
                        ? BlitzerDe.f(", %s× zu schnell", ", %s× too fast", p.getInt("blitzer_stats_fast_total", 0)) : "");
    }

    static void resetStats(Context c) {
        SharedPreferences.Editor e = BlitzerDe.prefs(c).edit();
        for (String k : new String[]{"warn", "pass", "fast"}) e.remove("blitzer_stats_" + k + "_today").remove("blitzer_stats_" + k + "_total");
        e.apply();
    }

    // ---- dismissing, and learning from it ------------------------------------------------------

    /** Warnings dismissed from the card: camera id -> until when (ms) it stays away. */
    private static final Map<Long, Long> dismissedUntil = new HashMap<>();

    static boolean dismissed(BlitzerDe.Cam cam) {
        Long until = dismissedUntil.get(cam.id);
        return until != null && System.currentTimeMillis() < until;
    }

    /** "Diese Warnung ausblenden": gone until it is passed (20 minutes at most); learnt from. */
    static void dismiss(android.app.Activity a, BlitzerDe.Cam cam) {
        long now = System.currentTimeMillis();
        dismissedUntil.values().removeIf(t -> t < now);
        dismissedUntil.put(cam.id, now + 20 * 60_000L);
        BlitzerDe.log("dismissed " + BlitzerDe.title(cam));
        clear();
        learn(a, cam);
    }

    private static String kindKey(BlitzerDe.Cam cam) {
        return cam.hazard() ? "h" + (cam.group - 100) : "c" + cam.group;
    }

    /**
     * Learning: a kind of warning dismissed or muted three times within two weeks -- asked once whether to warn about
     * that kind at all any more (on the map it stays). Never asked twice for a kind.
     */
    static void learn(android.app.Activity a, BlitzerDe.Cam cam) {
        if (a == null || a.isFinishing() || cam == null) return;
        try {
            SharedPreferences p = BlitzerDe.prefs(a);
            String key = "blitzer_learn_" + kindKey(cam), asked = "blitzer_learn_asked_" + kindKey(cam);
            if (p.getBoolean(asked, false)) return;
            long now = System.currentTimeMillis();
            StringBuilder kept = new StringBuilder();
            int n = 0;
            for (String t : (p.getString(key, "") + "," + now).split(",")) {
                if (t.isEmpty()) continue;
                long at;
                try {
                    at = Long.parseLong(t.trim());
                } catch (NumberFormatException e) {
                    continue;   // a broken entry: left out, the counting goes on
                }
                if (now - at > 14L * 24 * 3600_000L) continue;
                kept.append(kept.length() > 0 ? "," : "").append(at);
                n++;
            }
            p.edit().putString(key, kept.toString()).apply();
            if (n < 3) return;
            p.edit().putBoolean(asked, true).apply();
            boolean loud = BlitzerDe.warnable(cam);
            // Driving: no dialog over the map now -- asked the next time Maps shows its map standing (learnLater).
            if (Gps.navigatingNow() || speedKmh > 15) {
                p.edit().putString(KEY_LEARN_LATER, cam.group + "," + n + "," + (loud ? 1 : 0)).apply();
                BlitzerDe.log("learn: " + BlitzerDe.groupName(cam.group) + " asked about once you stand");
                return;
            }
            ask(a, cam.group, n, loud);
        } catch (Throwable t) {
            BlitzerDe.log("learn: " + t);
        }
    }

    /** A question learnt while driving, waiting to be asked: "group,times,loud". */
    private static final String KEY_LEARN_LATER = "blitzer_learn_later";

    /** Maps' map shown, standing and not navigating: the question learnt on the way, now. Main thread. */
    static void learnLater(android.app.Activity a) {
        if (a == null || a.isFinishing() || Gps.navigatingNow() || speedKmh > 15) return;
        try {
            SharedPreferences p = BlitzerDe.prefs(a);
            String later = p.getString(KEY_LEARN_LATER, null);
            if (later == null) return;
            p.edit().remove(KEY_LEARN_LATER).apply();
            String[] f = later.split(",");
            if (f.length < 3) return;
            ask(a, Integer.parseInt(f[0]), Integer.parseInt(f[1]), "1".equals(f[2]));
        } catch (Throwable t) {
            BlitzerDe.log("learn later: " + t);
        }
    }

    /** "Mitgelernt": stop warning about kind [group] ([loud]), else stop showing it in the card -- [n] dismissals. */
    private static void ask(android.app.Activity a, int group, int n, boolean loud) {
        String kind = BlitzerDe.groupName(group);
        // Warned about: the warning goes (the card keeps it, silently). In the card only: out of the card too.
        // Light or dark as Maps looks now (it was always dark, glaring against Maps' light map).
        int theme = BlitzerBanner.mapsDark(a) ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        new android.app.AlertDialog.Builder(a, theme)
                .setTitle(BlitzerDe.t("Mitgelernt", "Learnt"))
                .setMessage(loud
                        ? BlitzerDe.f("Du hast „%1$s“ jetzt %2$s-mal weggeklickt. Davor nicht mehr warnen (kein Ton, keine Ansage)? "
                                + "Im Kästchen und auf der Karte bleiben sie; ändern unter „Was wo erscheint“.",
                        "You dismissed \"%1$s\" %2$s times now. Stop warning about it (no chime, no voice)? "
                                + "It stays in the card and on the map; change it under \"What shows where\".", kind, n)
                        : BlitzerDe.f("Du hast „%1$s“ jetzt %2$s-mal weggeklickt. Nicht mehr im Kästchen zeigen? "
                                + "Auf der Karte bleiben sie; ändern unter „Was wo erscheint“.",
                        "You dismissed \"%1$s\" %2$s times now. Stop showing it in the card? "
                                + "It stays on the map; change it under \"What shows where\".", kind, n))
                .setPositiveButton(loud ? BlitzerDe.t("Nicht mehr warnen", "Stop warning") : BlitzerDe.t("Nicht mehr im Kästchen", "Not in the card"),
                        (d, w) -> stopWarning(a, group, loud))
                .setNegativeButton(BlitzerDe.t("Weiter warnen", "Keep warning"), null)
                .show();
    }

    /**
     * [cam]'s kind no longer warned about ([loud]), else no longer in the card -- in the settings themselves ("Was wo
     * erscheint"), so what was learnt is what the settings show, nowhere else.
     */
    private static void stopWarning(android.content.Context c, int group, boolean loud) {
        boolean hazards = group >= 100;
        int bit = 1 << (hazards ? group - 100 : group);
        int level = loud ? 2 : 1;
        int[] m = BlitzerDe.levels(c, hazards);
        BlitzerDe.setLevel(c, hazards, level, m[level] & ~bit);
        BlitzerDe.log("learnt: " + BlitzerDe.groupName(group) + (loud ? " no longer warned about" : " no longer in the card"));
    }

    // ---- muting ------------------------------------------------------------------------------

    private static String muteKey(double lat, double lng) {
        return String.format(Locale.ROOT, "%.4f,%.4f", lat, lng);
    }

    /** The muted spots read from BlitzerDe.MUTED once per set (it was parsed anew for every camera at every fix). */
    private static volatile Object mutedFor;
    private static volatile double[] mutedSpots = new double[0];

    static boolean muted(BlitzerDe.Cam cam) {
        java.util.Set<String> set = BlitzerDe.MUTED;
        double[] spots = mutedSpots;
        if (mutedFor != set) {
            double[] parsed = new double[set.size() * 2];
            int n = 0;
            for (String k : set) {
                int comma = k.indexOf(',');
                if (comma < 0) continue;
                try {
                    parsed[n] = Double.parseDouble(k.substring(0, comma));
                    parsed[n + 1] = Double.parseDouble(k.substring(comma + 1));
                    n += 2;
                } catch (NumberFormatException ignored) {
                }
            }
            spots = java.util.Arrays.copyOf(parsed, n);
            mutedSpots = spots;
            mutedFor = set;
        }
        for (int i = 0; i + 1 < spots.length; i += 2) {
            if (Math.abs(spots[i] - cam.lat) < 0.001 && BlitzerDe.metres(spots[i], spots[i + 1], cam.lat, cam.lng) <= 60) return true;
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
        if (c instanceof android.app.Activity) learn((android.app.Activity) c, cam);
    }

    /** No warnings for [minutes]; 0 = on again. */
    static void muteAll(Context c, int minutes) {
        BlitzerDe.prefs(c).edit().putLong(BlitzerDe.KEY_MUTED_UNTIL, minutes > 0 ? System.currentTimeMillis() + minutes * 60_000L : 0).apply();
        BlitzerDe.settingsChanged(c);
        // Muted: what is being said stops, the edges stop glowing; the card goes on showing what lies ahead, silently.
        if (minutes > 0) {
            BlitzerVoice.quiet();
            BlitzerVoice.cancel();
            BlitzerBanner.glow(false, 0);
        }
        // The guard's notification says it (muted until, or vibrating again).
        BlitzerService.refreshNotification(c);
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
                }
                // Asked for this square: an empty answer too (at sea, a border river) -- not asked again at every fix.
                countryTile = key;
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
