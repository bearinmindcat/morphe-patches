package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.List;

/**
 * What the card works out, without Android (tested on the JVM): which of Maps' symbols stands for a camera or an
 * emoji in its texts, the metres split into number and unit, how long until something, how far ahead the preview,
 * the strip and the warning reach, when the drive is quiet enough for the card to step back, the strip of what lies
 * ahead and how its marks glide, how two routes compare, whether it is night where you drive, and the card's texts as
 * TalkBack reads them.
 */
final class CardBrain {
    private CardBrain() {}

    // ---- symbols ------------------------------------------------------------------------------------

    /** The drive mode's car in the card's texts: not 🚗, which is a jam's end there. */
    static final String CAR = "\uE000";
    /** All cameras together in the card's texts (a route's count): the camera in the text's colour, no kind's disc. */
    static final String CAMS = "\uE001";

    /** Emoji in the card's texts and the symbol drawn for each (its optional U+FE0F goes with it). */
    private static final String[] EMOJI = {
            "📷", "🚨", "🚓", "🚐", "🚦", "⏱", "👮",
            "🚗", "💥", "🚧", "⚠", "🧊", "🌫", "🔧", "⛔",
            "🔵", "●", "✓", "🔇", "⏳", "📣", "ℹ", "✕", "🚫", "📋", "🔍", "⚙", "📍", "🔕", "🔊", "🗣", "📳", "🆕",
            CAR, CAMS, "⟳"};
    private static final int[] GLYPH = {
            Icons.CAMERA_FIXED, Icons.CAMERA_MOBILE, Icons.CAMERA_MOBILE, Icons.TRAILER, Icons.RED_LIGHT, Icons.SECTION, Icons.POLICE,
            Icons.JAM, Icons.CRASH, Icons.ROADWORKS, Icons.HAZARD, Icons.ICE, Icons.FOG, Icons.BREAKDOWN, Icons.CLOSURE,
            Icons.DOT, Icons.DOT, Icons.CHECK, Icons.MUTED, Icons.HOURGLASS, Icons.REPORT, Icons.INFO, Icons.CLOSE, Icons.BLOCK,
            Icons.LIST, Icons.SEARCH, Icons.SETTINGS, Icons.PIN, Icons.BELL_OFF, Icons.VOLUME, Icons.VOICE, Icons.VIBRATE, Icons.NEW,
            Icons.CAR, Icons.CAMERA_FIXED, Icons.REFRESH};
    /** A symbol's own colour where it has one whatever the text's (Waze's blue dot); 0: the text's colour. */
    static final int WAZE_BLUE = 0xFF33CCFF;

    /** The symbol drawn for [emoji] (a whole emoji, its U+FE0F or not); -1 for one the card has no symbol for. */
    static int glyphOf(String emoji) {
        if (emoji == null) return -1;
        String e = emoji.replace("\uFE0F", "").trim();
        for (int i = 0; i < EMOJI.length; i++) if (EMOJI[i].equals(e)) return GLYPH[i];
        return -1;
    }

    /**
     * The symbol for [cam]: by its kind -- a fixed camera, a mobile one, a trailer, a red light, a section control,
     * police -- and a hazard by its own (a traffic message by what it is about).
     */
    static int glyphOf(BlitzerDe.Cam cam) {
        if (cam == null) return -1;
        if ("vwd".equals(cam.code)) return glyphOf(BlitzerDe.emojiOf(cam));
        if (cam.hazard()) {
            switch (cam.group - 100) {
                case 0: return Icons.JAM;
                case 1: return Icons.CRASH;
                case 2: case 6: return Icons.ROADWORKS;
                case 4: return Icons.ICE;
                case 5: return Icons.FOG;
                case 7: return Icons.BREAKDOWN;
                case 8: return Icons.CLOSURE;
                default: return Icons.HAZARD;
            }
        }
        switch (cam.group) {
            case BlitzerDe.G_MOBILE: return Icons.CAMERA_MOBILE;
            case BlitzerDe.G_TRAILER: return Icons.TRAILER;
            case BlitzerDe.G_RED: return Icons.RED_LIGHT;
            case BlitzerDe.G_SECTION: return Icons.SECTION;
            case BlitzerDe.G_POLICE: return Icons.POLICE;
            default: return Icons.CAMERA_FIXED;
        }
    }

    /** A symbol's kind, for its colour (Look.categoryColor): what comes and goes red, fixed amber, hazards blue ... */
    static int category(int glyph) {
        switch (glyph) {
            case Icons.CAMERA_MOBILE: case Icons.POLICE: case Icons.TRAILER: case Icons.CLOSURE: case Icons.CRASH:
                return Look.CAT_RED;
            case Icons.CAMERA_FIXED: case Icons.RED_LIGHT: case Icons.SECTION:
                return Look.CAT_AMBER;
            case Icons.ROADWORKS:
                return Look.CAT_ORANGE;
            case Icons.JAM: case Icons.HAZARD: case Icons.ICE: case Icons.FOG: case Icons.BREAKDOWN:
                return Look.CAT_BLUE;
            default:
                return Look.CAT_NONE;
        }
    }

    /**
     * The symbols in [text]: {start, end, glyph, own colour (0: the text's), kind (Look.CAT_*: its disc's colour;
     * CAT_NONE: none)} each, in order -- an emoji with its U+FE0F as one.
     */
    static List<int[]> tokens(CharSequence text) {
        List<int[]> out = new ArrayList<>();
        if (text == null) return out;
        int n = text.length();
        for (int i = 0; i < n; ) {
            int found = -1, len = 0;
            for (int k = 0; k < EMOJI.length; k++) {
                String e = EMOJI[k];
                if (e.length() > len && regionMatches(text, i, e)) {
                    found = k;
                    len = e.length();
                }
            }
            if (found < 0) {
                i++;
                continue;
            }
            int end = i + len;
            if (end < n && text.charAt(end) == '\uFE0F') end++;
            String e = EMOJI[found];
            out.add(new int[]{i, end, GLYPH[found], "🔵".equals(e) ? WAZE_BLUE : 0, CAMS.equals(e) ? Look.CAT_NONE : category(GLYPH[found])});
            i = end;
        }
        return out;
    }

    private static boolean regionMatches(CharSequence text, int at, String s) {
        if (at + s.length() > text.length()) return false;
        for (int i = 0; i < s.length(); i++) if (text.charAt(at + i) != s.charAt(i)) return false;
        return true;
    }

    // ---- numbers ---------------------------------------------------------------------------------

    /** "450 m" as {"450", "m"}, "4,2 km" as {"4,2", "km"}: the number big, the unit small beside it. */
    static String[] distanceParts(String distance) {
        String d = distance == null ? "" : distance.trim();
        int space = d.lastIndexOf(' ');
        if (space <= 0) return new String[]{d, ""};
        return new String[]{d.substring(0, space), d.substring(space + 1)};
    }

    /**
     * How long until something [metres] ahead: at your speed while you drive ([kmh] from 15 on), else at the way's
     * usual speeds (BlitzerDe.etaMs). "< 1 Min.", "4 Min.", "1 Std. 5 Min."
     */
    static String eta(double metres, float kmh) {
        long ms = kmh >= 15 ? Math.round(Math.max(0, metres) / (kmh / 3.6) * 1000) : BlitzerDe.etaMs(metres);
        long minutes = Math.round(ms / 60_000.0);
        if (ms < 45_000) return BlitzerDe.t("< 1 Min.", "< 1 min");
        if (minutes < 60) return BlitzerDe.f("%s Min.", "%s min", Math.max(1, minutes));
        long h = minutes / 60, m = minutes % 60;
        return m == 0 ? BlitzerDe.f("%s Std.", "%s h", h) : BlitzerDe.f("%s Std. %s Min.", "%s h %s min", h, m);
    }

    /**
     * The seconds until the next try, small beside the card's dot: "36 s" up to 99 seconds, then whole minutes
     * rounded up ("4 min"); "" for none left.
     */
    static String waitShort(long ms) {
        if (ms <= 0) return "";
        long s = (ms + 999) / 1000;
        if (s < 100) return s + " s";
        return BlitzerDe.f("%s min", "%s min", (s + 59) / 60);
    }

    /**
     * A route's line in the card, from its summary (BlitzerDe.routeSummary: cameras, closures, roadworks, other
     * hazards, the jams' delay in seconds, the fixed cameras among them): the cameras by kind as on the map --
     * [fixed]/[mobile] symbols, or all of them as one ([byKind]: the map's symbols are per kind) --, the hazards there
     * are, the delay. Parts apart by [sep].
     */
    static String routeCounts(int[] n, boolean byKind, String fixed, String mobile, String sep) {
        StringBuilder s = new StringBuilder();
        if (byKind) {
            s.append(CAMS).append(' ').append(n[0]);
        } else {
            int f = n.length > 5 ? Math.max(0, Math.min(n[0], n[5])) : 0;
            s.append(fixed).append(' ').append(f).append(sep).append(mobile).append(' ').append(n[0] - f);
        }
        if (n[1] > 0) s.append(sep).append("⛔ ").append(n[1]);
        if (n[2] > 0) s.append(sep).append("🚧 ").append(n[2]);
        if (n[3] > 0) s.append(sep).append("⚠️ ").append(n[3]);
        if (n[4] >= 60) s.append(sep).append("+").append(Math.round(n[4] / 60.0)).append(BlitzerDe.t(" Min.", " min"));
        return s.toString();
    }

    /** Whether a route's summary has anything on it at all: cameras or hazards. */
    static boolean anything(int[] n) {
        return n[0] + n[1] + n[2] + n[3] > 0;
    }

    // ---- when what comes: the distances --------------------------------------------------------------

    /**
     * By themselves the distances go by the time it takes to get there: the preview and the strip about a minute
     * ahead, the warning about 25 seconds -- less far in town than on the motorway.
     */
    static final double LEAD_S = 60, WARN_S = 25;
    /** The automatic preview's lengths (metres): a round number at the strip's end, and few changes on the way. */
    static final int[] LEAD_STEPS = {1000, 1500, 2000, 2500, 3000};

    /** How far ahead the preview and the strip reach by themselves at [mps] (m/s): a minute's drive, 1 to 3 km. */
    static int autoLead(double mps) {
        double want = Double.isNaN(mps) ? 0 : Math.max(0, mps) * LEAD_S;
        for (int s : LEAD_STEPS) if (s >= want - 1e-6) return s;
        return LEAD_STEPS[LEAD_STEPS.length - 1];
    }

    /** How far ahead the warning comes by itself at [mps]: 25 seconds' drive, 300 m to 1.2 km, to 10 m. */
    static int autoWarn(double mps) {
        double m = Math.max(300, Math.min(1200, (Double.isNaN(mps) ? 0 : Math.max(0, mps)) * WARN_S));
        return (int) (Math.round(m / 10) * 10);
    }

    /**
     * The speed the automatic distances go by (m/s): the speed [now] when it is faster than [was], else falling from
     * [was] by at most 1 km/h a second (over [seconds]) -- braking for a camera, a light or a jam pulls no warning in
     * and no preview back; a while slower, and they follow.
     */
    static double cruise(double was, double now, double seconds) {
        double v = Double.isNaN(now) || now < 0 ? 0 : now;
        if (Double.isNaN(was) || v >= was) return v;
        double s = Double.isNaN(seconds) ? 0 : Math.max(0, seconds);
        return Math.max(v, was - s / 3.6);
    }

    // ---- the quiet drive --------------------------------------------------------------------------

    /**
     * Whether the card steps back while navigating: nothing on the route within the preview's reach ([lead] metres;
     * [next]: the nearest thing, below 0 nothing at all). It comes out as something comes within [lead] -- at the
     * moment the preview opens, so it grows once -- and steps back only once nothing is nearer than half as far again
     * (at least 500 m more), so it does not flicker at the border.
     */
    static boolean quiet(boolean wasQuiet, double next, double lead) {
        if (next < 0) return true;
        double back = Math.max(500, lead), away = back + Math.max(500, back / 2);
        return wasQuiet ? next > back : next > away;
    }

    /** "Frei für 12 km": how far the way is clear, in whole kilometres (rounded down). */
    static String clearFor(double next) {
        long km = (long) Math.floor(Math.max(0, next) / 1000);
        return BlitzerDe.f("Frei für %s km", "Clear for %s km", Math.max(1, km));
    }

    // ---- the strip of what lies ahead ----------------------------------------------------------------

    /** "1 km", "1,5 km", "800 m": the strip's end, [metres] from you. */
    static String spanLabel(int metres) {
        if (metres < 1000) return Math.max(100, Math.round(metres / 100.0) * 100) + " m";
        long tenths = Math.round(metres / 100.0);
        if (tenths % 10 == 0) return tenths / 10 + " km";
        return tenths / 10 + (BlitzerDe.GERMAN || Fr.ON ? "," : ".") + tenths % 10 + " km";
    }

    /**
     * The strip's length now: [held] (metres; 0: none yet) while something is on it ([onIt]) -- its marks move
     * towards you, not the strip's scale under them -- or longer, should the [lead] have grown; once it is empty, the
     * lead's own.
     */
    static int span(int held, int lead, boolean onIt) {
        if (held <= 0 || !onIt) return Math.max(1, lead);
        return Math.max(held, lead);
    }

    /**
     * Whether the strip shows, the nearest thing on it [nearest] metres ahead (below 0: nothing) on a strip [span]
     * long: from the moment it comes onto the strip, and until it is a tenth past its end (no blinking at the border).
     */
    static boolean bandShows(boolean was, double nearest, int span) {
        if (nearest < 0 || span <= 0) return false;
        return was ? nearest <= span * 1.1 + 50 : nearest <= span;
    }

    /**
     * Where a mark of the strip is now: [metres] ahead at the last update, [secs] ago, at [mps] -- driven on since,
     * for 6 s at most (a late update does not run it past) -- never behind you.
     */
    static double glide(double metres, double secs, double mps) {
        double s = Double.isNaN(secs) ? 0 : Math.max(0, Math.min(secs, 6));
        double v = Double.isNaN(mps) ? 0 : Math.max(0, mps);
        return Math.max(0, metres - v * s);
    }

    /**
     * What is left after [ms] of a step of [offset] metres between where a mark was drawn and where an update put it:
     * gone within [total] ms, fast at first -- the mark slides over instead of jumping.
     */
    static double settle(double offset, long ms, long total) {
        if (total <= 0 || ms >= total) return 0;
        double f = 1 - Math.max(0, ms) / (double) total;
        return offset * f * f;
    }

    /**
     * Symbols at [xs] (ascending) closer together than [gap] drawn as one: {first index, how many} each, drawn at the
     * first one's place -- so no two drawn are closer than [gap].
     */
    static int[][] groups(float[] xs, float gap) {
        List<int[]> out = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= xs.length; i++) {
            if (i == xs.length || xs[i] - xs[start] >= gap) {
                out.add(new int[]{start, i - start});
                start = i;
            }
        }
        return out.toArray(new int[0][]);
    }

    // ---- routes compared --------------------------------------------------------------------------

    /**
     * Route [mine] against the first one, [base] (BlitzerDe.routeSummary: cameras, closures, roadworks, other hazards,
     * the jams' delay in seconds): "2 Blitzer weniger", "1 Sperrung mehr · 1 Blitzer weniger", "gleich viele Blitzer",
     * "+6 Min. Stau".
     */
    static String compare(int[] mine, int[] base) {
        List<String> parts = new ArrayList<>();
        int closures = mine[1] - base[1], cameras = mine[0] - base[0];
        if (closures != 0) {
            int n = Math.abs(closures);
            parts.add(closures < 0
                    ? (n == 1 ? BlitzerDe.t("1 Sperrung weniger", "1 closure fewer") : BlitzerDe.f("%s Sperrungen weniger", "%s closures fewer", n))
                    : (n == 1 ? BlitzerDe.t("1 Sperrung mehr", "1 closure more") : BlitzerDe.f("%s Sperrungen mehr", "%s closures more", n)));
        }
        if (cameras != 0) {
            int n = Math.abs(cameras);
            parts.add(cameras < 0
                    ? (n == 1 ? BlitzerDe.t("1 Blitzer weniger", "1 camera fewer") : BlitzerDe.f("%s Blitzer weniger", "%s cameras fewer", n))
                    : (n == 1 ? BlitzerDe.t("1 Blitzer mehr", "1 camera more") : BlitzerDe.f("%s Blitzer mehr", "%s cameras more", n)));
        } else if (closures == 0) {
            parts.add(BlitzerDe.t("gleich viele Blitzer", "as many cameras"));
        }
        long delay = Math.round((mine[4] - base[4]) / 60.0);
        if (Math.abs(delay) >= 2) {
            parts.add(delay > 0 ? BlitzerDe.f("+%s Min. Stau", "+%s min jam", delay) : BlitzerDe.f("%s Min. weniger Stau", "%s min less jam", -delay));
        }
        return String.join(" · ", parts);
    }

    // ---- night where you drive ---------------------------------------------------------------------

    /** Whether the sun is set at [lat], [lng] at [utcMillis] (its centre 0.833° under the horizon, as almanacs reckon). */
    static boolean night(double lat, double lng, long utcMillis) {
        return sunAltitude(lat, lng, utcMillis) < -0.833;
    }

    /** The sun's height over the horizon in degrees (the US Naval Observatory's short formula, a few tenths exact). */
    static double sunAltitude(double lat, double lng, long utcMillis) {
        double d = utcMillis / 86_400_000.0 + 2440587.5 - 2451545.0;   // days since J2000.0
        double g = Math.toRadians(357.529 + 0.98560028 * d);           // mean anomaly
        double q = 280.459 + 0.98564736 * d;                           // mean longitude
        double l = Math.toRadians(q + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g));
        double e = Math.toRadians(23.439 - 0.00000036 * d);
        double ra = Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l));
        double dec = Math.asin(Math.sin(e) * Math.sin(l));
        double gmst = 18.697374558 + 24.06570982441908 * d;              // hours
        double hourAngle = Math.toRadians(gmst * 15 + lng) - ra;
        double phi = Math.toRadians(lat);
        return Math.toDegrees(Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(hourAngle)));
    }

    // ---- read aloud -------------------------------------------------------------------------------

    /** The card's text as TalkBack reads it: its symbols as words, its dots as pauses. */
    static String spoken(CharSequence text) {
        if (text == null) return "";
        StringBuilder s = new StringBuilder();
        List<int[]> tokens = tokens(text);
        int at = 0;
        for (int[] t : tokens) {
            s.append(text, at, t[0]);
            String word = CAMS.contentEquals(text.subSequence(t[0], t[1])) ? BlitzerDe.t("Blitzer", "cameras") : word(t[2]);
            if (!word.isEmpty()) s.append(word).append(' ');
            at = t[1];
        }
        s.append(text, at, text.length());
        return s.toString().replace(" · ", ", ").replace("\u2003", ", ").replace('\n', ',').replaceAll(" {2,}", " ").trim();
    }

    private static String word(int glyph) {
        switch (glyph) {
            case Icons.CAMERA_FIXED: return BlitzerDe.t("feste Blitzer", "fixed cameras");
            case Icons.CAMERA_MOBILE: return BlitzerDe.t("mobile Blitzer", "mobile cameras");
            case Icons.TRAILER: return BlitzerDe.t("Blitzer-Anhänger", "camera trailers");
            case Icons.RED_LIGHT: return BlitzerDe.t("Rotlicht-Blitzer", "red light cameras");
            case Icons.SECTION: return BlitzerDe.t("Abschnittskontrolle", "section control");
            case Icons.POLICE: return BlitzerDe.t("Polizeikontrollen", "police checks");
            case Icons.JAM: return BlitzerDe.t("Stau", "jam");
            case Icons.CRASH: return BlitzerDe.t("Unfall", "accident");
            case Icons.ROADWORKS: return BlitzerDe.t("Baustellen", "roadworks");
            case Icons.HAZARD: return BlitzerDe.t("Gefahren", "hazards");
            case Icons.ICE: return BlitzerDe.t("Glätte", "slippery road");
            case Icons.FOG: return BlitzerDe.t("Sichtbehinderung", "poor visibility");
            case Icons.BREAKDOWN: return BlitzerDe.t("Pannenfahrzeug", "broken-down vehicle");
            case Icons.CLOSURE: return BlitzerDe.t("Sperrungen", "closures");
            case Icons.MUTED: return BlitzerDe.t("stumm", "muted");
            case Icons.CAR: return BlitzerDe.t("Fahrmodus", "drive mode");
            default: return "";
        }
    }

    // ---- sizes -------------------------------------------------------------------------------------

    /** The card's texts grow with Android's font size, up to 1.3 times: larger still, they would cover the map. */
    static float fontScale(float system) {
        if (Float.isNaN(system) || system <= 0) return 1f;
        return Math.max(0.85f, Math.min(1.3f, system));
    }

    /**
     * The card's width in pixels for a window [w] x [h]: 240 dp (times [scale], the size chosen), at most three quarters
     * of an upright window and 40 % of one lying on its side (the map needs the room), at least 196 dp where it fits.
     */
    static int cardWidth(int w, int h, float density, float scale) {
        int want = Math.round(240 * density * scale);
        float share = w > h ? 0.40f : 0.74f;
        want = Math.min(want, Math.round(w * share));
        int least = Math.min(Math.round(196 * density), w - Math.round(16 * density));
        return Math.max(Math.max(1, least), want);
    }

    /** A small window (split screen, a pop-up): narrower than 360 dp or lower than 400 dp. */
    static boolean compact(int w, int h, float density) {
        return w < 360 * density || h < 400 * density;
    }
}
