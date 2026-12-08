package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.List;

/**
 * The card's look and reckoning without Android: Maps' symbols read from their SVG paths (every one, whole and inside
 * its square), which symbol stands for which emoji and camera, the metres split, how long until something, the quiet
 * drive's hysteresis, the strip's scale and its grouping, two routes compared, day and night where you drive, what
 * TalkBack reads, the sizes, and the colours' arithmetic.
 */
public class LookTest {
    static int failed;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    /** Records what a path says, as text: "M10,10 L20,20 Z". */
    static final class Rec implements SvgPath.Sink {
        final StringBuilder s = new StringBuilder();
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        int closes, pieces;

        private void at(float x, float y) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            pieces++;
        }

        private static String n(float v) {
            return v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v);
        }

        @Override public void moveTo(float x, float y) { at(x, y); s.append("M").append(n(x)).append(",").append(n(y)).append(" "); }
        @Override public void lineTo(float x, float y) { at(x, y); s.append("L").append(n(x)).append(",").append(n(y)).append(" "); }
        @Override public void quadTo(float x1, float y1, float x, float y) {
            at(x, y);
            s.append("Q").append(n(x1)).append(",").append(n(y1)).append(",").append(n(x)).append(",").append(n(y)).append(" ");
        }
        @Override public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
            at(x, y);
            s.append("C").append(n(x1)).append(",").append(n(y1)).append(",").append(n(x2)).append(",").append(n(y2))
                    .append(",").append(n(x)).append(",").append(n(y)).append(" ");
        }
        @Override public void close() { closes++; s.append("Z "); }

        String text() {
            return s.toString().trim();
        }
    }

    static String parse(String d) {
        Rec r = new Rec();
        boolean ok = SvgPath.parse(d, r);
        return (ok ? "" : "!") + r.text();
    }

    public static void main(String[] args) {
        android.util.Log.QUIET = true;

        // ---- SVG paths ----
        check("absolute lines and close", parse("M10 10L20 20H30V40Z").equals("M10,10 L20,20 L30,20 L30,40 Z"));
        check("relative, numbers run together", parse("m10-10l5.5-.5h-2v.5z").equals("M10,-10 L15.5,-10.5 L13.5,-10.5 L13.5,-10 Z"));
        check("\"-.5.5\" is two numbers", parse("M0 0l-.5.5").equals("M0,0 L-0.5,0.5"));
        check("pairs after a move are lines", parse("M0 0 10 0 10 10").equals("M0,0 L10,0 L10,10"));
        check("pairs after a relative move are relative lines", parse("m5 5 10 0 0 10").equals("M5,5 L15,5 L15,15"));
        check("exponents", parse("M1e1 2E+1").equals("M10,20"));
        check("quadratic, its mirror (T, t)", parse("M0 0Q10 10 20 0T40 0t20 0").equals("M0,0 Q10,10,20,0 Q30,-10,40,0 Q50,10,60,0"));
        check("cubic, its mirror (S)", parse("M0 0C0 10 10 10 10 0S20-10 20 0").equals("M0,0 C0,10,10,10,10,0 C10,-10,20,-10,20,0"));
        check("relative cubic", parse("M10 10c0 10 10 10 10 0").equals("M10,10 C10,20,20,20,20,10"));
        check("after a close, back at the start", parse("M10 10l10 0z l5 5").equals("M10,10 L20,10 Z L15,15"));
        check("garbage is said", parse("M10 10 L").startsWith("!") && parse("10 10").startsWith("!"));
        check("nothing is nothing", parse("").isEmpty() && parse(null).isEmpty());

        // ---- every symbol the card draws: read whole, inside its square, closed ----
        int whole = 0;
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < Icons.COUNT; i++) {
            Rec r = new Rec();
            boolean ok = SvgPath.parse(Icons.path(i), r);
            boolean inside = r.minX >= -1 && r.maxX <= 961 && r.minY >= -961 && r.maxY <= 1;
            if (ok && inside && r.closes > 0 && r.pieces > 3) whole++;
            else bad.add(i + (ok ? "" : " unreadable") + (inside ? "" : " outside") + (r.closes > 0 ? "" : " open"));
        }
        check("all " + Icons.COUNT + " symbols read whole, inside their square" + (bad.isEmpty() ? "" : ": " + bad), whole == Icons.COUNT);

        // ---- which symbol for what ----
        check("emoji: 📷 fixed camera, 🚨 mobile", CardBrain.glyphOf("📷") == Icons.CAMERA_FIXED && CardBrain.glyphOf("🚨") == Icons.CAMERA_MOBILE);
        check("emoji: ⚠️ with or without its selector", CardBrain.glyphOf("⚠️") == Icons.HAZARD && CardBrain.glyphOf("⚠") == Icons.HAZARD);
        check("emoji: 🚗 is a jam, the drive mode's car its own", CardBrain.glyphOf("🚗") == Icons.JAM && CardBrain.glyphOf(CardBrain.CAR) == Icons.CAR);
        check("emoji: an own one has none", CardBrain.glyphOf("🦔") == -1 && CardBrain.glyphOf((String) null) == -1);
        BlitzerDe.Cam mobile = new BlitzerDe.Cam(1, 51, 7, "1", 50, 0, true, "", BlitzerDe.G_MOBILE);
        BlitzerDe.Cam fixed = new BlitzerDe.Cam(2, 51, 7, "107", 50, 0, true, "", BlitzerDe.G_FIXED);
        BlitzerDe.Cam red = new BlitzerDe.Cam(3, 51, 7, "111", 50, 0, true, "", BlitzerDe.G_RED);
        BlitzerDe.Cam police = new BlitzerDe.Cam(4, 51, 7, "4", 0, 0, true, "", BlitzerDe.G_POLICE);
        BlitzerDe.Cam closure = new BlitzerDe.Cam(5, 51, 7, "closure", 0, 0, true, "", 108);
        BlitzerDe.Cam works = new BlitzerDe.Cam(6, 51, 7, "26", 0, 0, true, "", 106);
        BlitzerDe.Cam jam = new BlitzerDe.Cam(7, 51, 7, "20", 0, 0, true, "", 100);
        BlitzerDe.Cam message = new BlitzerDe.Cam(8, 51, 7, "vwd", 0, 0, true, "", 109, "A1: Unfall, rechter Fahrstreifen blockiert");
        check("cameras by kind", CardBrain.glyphOf(mobile) == Icons.CAMERA_MOBILE && CardBrain.glyphOf(fixed) == Icons.CAMERA_FIXED
                && CardBrain.glyphOf(red) == Icons.RED_LIGHT && CardBrain.glyphOf(police) == Icons.POLICE);
        check("hazards by kind, a traffic message by its words", CardBrain.glyphOf(closure) == Icons.CLOSURE
                && CardBrain.glyphOf(works) == Icons.ROADWORKS && CardBrain.glyphOf(jam) == Icons.JAM && CardBrain.glyphOf(message) == Icons.CRASH);
        check("colours: what comes and goes red, fixed amber, roadworks orange, hazards blue",
                CardBrain.category(Icons.CAMERA_MOBILE) == Look.CAT_RED && CardBrain.category(Icons.CAMERA_FIXED) == Look.CAT_AMBER
                        && CardBrain.category(Icons.ROADWORKS) == Look.CAT_ORANGE && CardBrain.category(Icons.JAM) == Look.CAT_BLUE
                        && CardBrain.category(Icons.CHECK) == Look.CAT_NONE);

        // ---- symbols in texts ----
        String line = "📷 2 ⚠️ 3 · " + CardBrain.CAMS + " 5 🔵 1 ● aktuell";
        List<int[]> tokens = CardBrain.tokens(line);
        check("tokens: five, in order", tokens.size() == 5);
        if (tokens.size() == 5) {
            check("token 📷 at 0..2 (a surrogate pair)", tokens.get(0)[0] == 0 && tokens.get(0)[1] == 2 && tokens.get(0)[2] == Icons.CAMERA_FIXED);
            int[] w = tokens.get(1);
            check("token ⚠️ takes its selector along", line.substring(w[0], w[1]).equals("⚠️") && w[4] == Look.CAT_BLUE);
            check("all cameras: the camera with no kind's disc", tokens.get(2)[2] == Icons.CAMERA_FIXED && tokens.get(2)[4] == Look.CAT_NONE);
            check("Waze's dot in its own blue", tokens.get(3)[2] == Icons.DOT && tokens.get(3)[3] != 0);
            check("the freshness dot in the text's colour", tokens.get(4)[2] == Icons.DOT && tokens.get(4)[3] == 0);
        }
        check("no symbols, no tokens", CardBrain.tokens("Route frei").isEmpty() && CardBrain.tokens(null).isEmpty());
        check("read aloud: symbols as words, the parts apart",
                CardBrain.spoken("📷 2 🚨 1").equals("feste Blitzer 2, mobile Blitzer 1"));
        check("read aloud: all cameras", CardBrain.spoken(CardBrain.CAMS + " 4").equals("Blitzer 4"));

        // ---- numbers ----
        String[] p = CardBrain.distanceParts("450 m"), q = CardBrain.distanceParts("4,2 km"), r = CardBrain.distanceParts("12");
        check("metres split: 450 | m, 4,2 | km", p[0].equals("450") && p[1].equals("m") && q[0].equals("4,2") && q[1].equals("km")
                && r[0].equals("12") && r[1].isEmpty());
        check("eta: 4.2 km at 84 km/h is 3 minutes", CardBrain.eta(4200, 84).equals("3 Min."));
        check("eta: 300 m at 50 km/h is under a minute", CardBrain.eta(300, 50).equals("< 1 Min."));
        check("eta: standing, 120 km at the way's speeds: " + CardBrain.eta(120_000, 0), CardBrain.eta(120_000, 0).equals("1 Std. 27 Min."));
        check("eta: exactly an hour", CardBrain.eta(100_000, 100).equals("1 Std."));

        // ---- the distances ----
        check("lead: in town (50 km/h) 1 km", CardBrain.autoLead(50 / 3.6) == 1000);
        check("lead: 100 km/h 2 km", CardBrain.autoLead(100 / 3.6) == 2000);
        check("lead: 130 km/h 2,5 km", CardBrain.autoLead(130 / 3.6) == 2500);
        check("lead: very fast at most 3 km, standing 1 km", CardBrain.autoLead(250 / 3.6) == 3000 && CardBrain.autoLead(0) == 1000
                && CardBrain.autoLead(Double.NaN) == 1000);
        check("warn: 50 km/h 350 m", CardBrain.autoWarn(50 / 3.6) == 350);
        check("warn: 100 km/h 690 m", CardBrain.autoWarn(100 / 3.6) == 690);
        check("warn: at least 300 m, at most 1.2 km", CardBrain.autoWarn(0) == 300 && CardBrain.autoWarn(300 / 3.6) == 1200);
        check("cruise: faster at once", CardBrain.cruise(10, 20, 1) == 20);
        check("cruise: braking, it falls 1 km/h a second", Math.abs(CardBrain.cruise(30, 10, 3) - (30 - 3 / 3.6)) < 1e-9);
        check("cruise: a long while slower, the speed now", CardBrain.cruise(30, 10, 600) == 10);
        check("cruise: no speed is standing", CardBrain.cruise(Double.NaN, Double.NaN, 1) == 0 && CardBrain.cruise(5, -1, 0) == 5);
        check("lead set: 1 km whatever the speed", BlitzerDe.leadMetres(1, 0, 130 / 3.6) == 1000);
        check("lead by itself: 2,5 km at 130", BlitzerDe.leadMetres(0, 0, 130 / 3.6) == 2500);
        check("lead never short of the warning", BlitzerDe.leadMetres(1, 5, 30 / 3.6) == 1000 && BlitzerDe.leadMetres(0, 5, 30 / 3.6) == 1000);
        check("warning set: 500 m", BlitzerDe.warnMetres(3, 40) == 500 && BlitzerDe.warnMetres(0, 100 / 3.6) == 690);

        // ---- the quiet drive ----
        check("quiet: nothing within half as far again as the lead", CardBrain.quiet(false, 3100, 2000));
        check("quiet: 2.5 km ahead with a 2 km lead, in full: stays in full", !CardBrain.quiet(false, 2500, 2000));
        check("quiet: 2.5 km ahead, already quiet: stays quiet", CardBrain.quiet(true, 2500, 2000));
        check("quiet: within the lead, in full again (with the preview)", !CardBrain.quiet(true, 2000, 2000));
        check("quiet: a short lead keeps 500 m between", CardBrain.quiet(false, 1600, 1000) && !CardBrain.quiet(false, 1400, 1000));
        check("quiet: nothing at all ahead", CardBrain.quiet(false, -1, 2000) && CardBrain.quiet(true, -1, 2000));
        check("clear for 12 km (rounded down), at least 1", CardBrain.clearFor(12_900).equals("Frei für 12 km") && CardBrain.clearFor(500).equals("Frei für 1 km"));
        check("wait: 36 s, 99 s, then minutes rounded up, nothing left",
                CardBrain.waitShort(35_200).equals("36 s") && CardBrain.waitShort(99_000).equals("99 s")
                        && CardBrain.waitShort(181_000).equals("4 min") && CardBrain.waitShort(0).isEmpty() && CardBrain.waitShort(-5).isEmpty());
        String counts = CardBrain.routeCounts(new int[]{3, 1, 0, 2, 420, 1}, false, "📷", "🚨", " ");
        check("route counts: fixed and mobile apart, closures, hazards, the delay: " + counts, counts.equals("📷 1 🚨 2 ⛔ 1 ⚠️ 2 +7 Min."));
        check("route counts by kind: all cameras as one", CardBrain.routeCounts(new int[]{4, 0, 0, 0, 0, 2}, true, "📷", "🚨", " ").equals(CardBrain.CAMS + " 4"));
        check("route counts: nothing on it", !CardBrain.anything(new int[]{0, 0, 0, 0, 900, 0}) && CardBrain.anything(new int[]{0, 0, 1, 0, 0, 0}));

        // ---- the strip ----
        check("strip: its end 1 km, 1,5 km, 800 m", CardBrain.spanLabel(1000).equals("1 km") && CardBrain.spanLabel(1500).equals("1,5 km")
                && CardBrain.spanLabel(800).equals("800 m") && CardBrain.spanLabel(2500).equals("2,5 km"));
        check("strip: its length held while something is on it", CardBrain.span(2000, 1500, true) == 2000);
        check("strip: a longer lead lengthens it", CardBrain.span(1500, 2000, true) == 2000);
        check("strip: empty, the lead's own", CardBrain.span(2000, 1000, false) == 1000 && CardBrain.span(0, 1500, true) == 1500);
        check("strip: shows from its end on, stays until a tenth past it", CardBrain.bandShows(false, 2000, 2000) && !CardBrain.bandShows(false, 2050, 2000)
                && CardBrain.bandShows(true, 2240, 2000) && !CardBrain.bandShows(true, 2300, 2000) && !CardBrain.bandShows(true, -1, 2000));
        check("strip: marks glide on at the speed, 6 s at most, never behind you",
                CardBrain.glide(1000, 2, 25) == 950 && CardBrain.glide(1000, 60, 25) == 850 && CardBrain.glide(100, 10, 30) == 0
                        && CardBrain.glide(500, Double.NaN, 20) == 500);
        check("strip: an update's step eases away", CardBrain.settle(40, 0, 400) == 40 && CardBrain.settle(40, 400, 400) == 0
                && Math.abs(CardBrain.settle(40, 200, 400) - 10) < 1e-9);
        int[][] g = CardBrain.groups(new float[]{0, 10, 25, 26, 60}, 20);
        check("strip: close ones as one", g.length == 3 && g[0][0] == 0 && g[0][1] == 2 && g[1][0] == 2 && g[1][1] == 2 && g[2][0] == 4 && g[2][1] == 1);
        check("strip: none, no groups", CardBrain.groups(new float[0], 20).length == 0);

        // ---- routes compared ----
        check("compare: 2 cameras fewer", CardBrain.compare(new int[]{1, 0, 0, 0, 0}, new int[]{3, 0, 0, 0, 0}).equals("2 Blitzer weniger"));
        check("compare: a closure more", CardBrain.compare(new int[]{3, 1, 0, 0, 0}, new int[]{3, 0, 0, 0, 0}).equals("1 Sperrung mehr"));
        check("compare: closures and cameras", CardBrain.compare(new int[]{4, 0, 0, 0, 0}, new int[]{3, 2, 0, 0, 0})
                .equals("2 Sperrungen weniger · 1 Blitzer mehr"));
        check("compare: the same, a longer jam", CardBrain.compare(new int[]{2, 0, 0, 0, 600}, new int[]{2, 0, 0, 0, 0})
                .equals("gleich viele Blitzer · +10 Min. Stau"));

        // ---- day and night (Berlin) ----
        double lat = 52.52, lng = 13.405;
        long june = java.time.Instant.parse("2026-06-21T11:00:00Z").toEpochMilli();
        double noon = CardBrain.sunAltitude(lat, lng, june);
        check("sun at noon in June over Berlin: " + Math.round(noon) + "°", noon > 58 && noon < 63);
        check("June, 00:30 in Berlin: night", CardBrain.night(lat, lng, java.time.Instant.parse("2026-06-21T22:30:00Z").toEpochMilli()));
        check("June, 21:00 in Berlin: still light", !CardBrain.night(lat, lng, java.time.Instant.parse("2026-06-21T19:00:00Z").toEpochMilli()));
        check("December, 16:30 in Berlin: night", CardBrain.night(lat, lng, java.time.Instant.parse("2026-12-21T15:30:00Z").toEpochMilli()));
        check("December, 12:00 in Berlin: day", !CardBrain.night(lat, lng, java.time.Instant.parse("2026-12-21T11:00:00Z").toEpochMilli()));
        check("Sydney at Berlin's midnight in June: day", !CardBrain.night(-33.87, 151.21, java.time.Instant.parse("2026-06-21T22:30:00Z").toEpochMilli()));

        // ---- sizes ----
        check("font size: up to 1.3 times", CardBrain.fontScale(2f) == 1.3f && CardBrain.fontScale(1.15f) == 1.15f
                && CardBrain.fontScale(0.5f) == 0.85f && CardBrain.fontScale(Float.NaN) == 1f);
        check("width upright: 240 dp", CardBrain.cardWidth(1080, 2340, 2.625f, 1f) == 630);
        check("width lying: 240 dp still (40 % is more)", CardBrain.cardWidth(2340, 1080, 2.625f, 1f) == 630);
        check("width lying, the large card in a low window: 40 %", CardBrain.cardWidth(1280, 720, 2f, 1.2f) == 512);
        check("width in a narrow window: at least 196 dp", CardBrain.cardWidth(600, 1000, 2.625f, 1f) == 515);
        check("small window: under 360 dp wide", CardBrain.compact(900, 2340, 2.625f) && !CardBrain.compact(1080, 2340, 2.625f));
        check("small window: under 400 dp high", CardBrain.compact(1080, 1000, 2.625f));

        // ---- colours ----
        check("contrast: black on white 21", Math.abs(Look.contrast(0xFF000000, 0xFFFFFFFF) - 21) < 0.01);
        check("on amber: dark; on red and blue: white", Look.on(0xFFF9AB00) == 0xFF1F1F1F && Look.on(0xFFD93025) == 0xFFFFFFFF
                && Look.on(0xFF1A73E8) == 0xFFFFFFFF);
        check("mix: halfway", Look.mix(0xFF000000, 0xFFFFFFFF, 0.5f) == 0xFF808080);
        check("alpha", Look.alpha(0xFF123456, 0.5f) == 0x80123456 && Look.alpha(0x00123456, 2f) == 0xFF123456);
        check("Maps' palettes: light card white, dark card dark, text readable on both",
                Look.LIGHT.card == 0xFFFFFFFF && Look.luminance(Look.DARK.card) < 0.05
                        && Look.contrast(Look.LIGHT.onSurface, Look.LIGHT.card) > 7 && Look.contrast(Look.DARK.onSurface, Look.DARK.card) > 7
                        && Look.contrast(Look.LIGHT.onSurfaceVariant, Look.LIGHT.card) > 4.5 && Look.contrast(Look.DARK.onSurfaceVariant, Look.DARK.card) > 4.5);
        check("notes readable in amber on both", Look.contrast(Look.LIGHT.warning, Look.LIGHT.card) > 4.5 && Look.contrast(Look.DARK.warning, Look.DARK.card) > 4.5);

        // ---- Maps' low emission zone notice ----
        check("notice: Route geht durch: Umweltzone Duisburg", Notices.lezNotice("Route geht durch: Umweltzone Duisburg"));
        check("notice: English", Notices.lezNotice("Route goes through: Greater London Low Emission Zone"));
        check("notice: a place named so in a list is not it", !Notices.lezNotice("Umweltzone Duisburg") && !Notices.lezNotice("Route frei"));

        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }
}
