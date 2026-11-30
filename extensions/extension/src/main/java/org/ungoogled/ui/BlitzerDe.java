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
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Blitzer.de on Maps' map: live mobile speed traps, trailers, police checks, fixed cameras and hazards
 * (tailback ends, accidents, obstacles ...), from the same request blitzer.de's own map makes
 * (www.blitzer.de/karte/api/markers).
 *
 * Where they are loaded: around you (the Camera download area), wherever you scroll the map to (when
 * BlitzerView found Maps' camera), around a place you open, and along the routes Google answers for
 * directions. Each 0.25-degree square is asked for again once it is older than the refresh interval
 * while Maps is open. Cameras and hazards are separate requests (the server caps an answer, and mixing
 * them would crowd cameras out in busy areas). Fixed cameras can be kept on the phone for a region or
 * all of Germany (Offline), for places without signal. Requests go one at a time, at least 1.5 s apart
 * and at most 40 in 5 minutes, because blitzer.de limits how often one address may ask.
 *
 * The pins are drawn the way SpeedCameras draws its own (SavedOnMap); the warnings are BlitzerWarn's,
 * the cards, the badge and the map button BlitzerBanner's. Everything is chosen on the Blitzer.de
 * page of Customization.
 */
public final class BlitzerDe {
    private BlitzerDe() {}

    // ---- settings ------------------------------------------------------------------------------

    public static final String KEY_ON = "blitzer_cameras", KEY_MAP = "blitzer_cameras_map", KEY_ALERT = "blitzer_cameras_alert",
            KEY_FOLLOW = "blitzer_cameras_follow", KEY_INTERVAL = "blitzer_cameras_interval", KEY_SHOW = "blitzer_cameras_show",
            KEY_WARN_KINDS = "blitzer_warn_kinds", KEY_CONFIRMED = "blitzer_cameras_confirmed", KEY_WARN = "blitzer_cameras_warn",
            KEY_FLASH = "blitzer_cameras_flash", KEY_HAZARDS = "blitzer_hazards2", KEY_HAZARD_WARN = "blitzer_hazards_warn",
            KEY_SPEEDING = "blitzer_speeding", KEY_SECOND = "blitzer_second", KEY_VOICE = "blitzer_voice", KEY_VOLUME = "blitzer_volume",
            KEY_CHIME = "blitzer_chime", KEY_VIBRATE = "blitzer_vibrate", KEY_SPEED_CARD = "blitzer_speed_card",
            KEY_SECTION = "blitzer_section", KEY_CARD_POS = "blitzer_card_pos", KEY_CARD_SIZE = "blitzer_card_size",
            KEY_CARD_ALPHA = "blitzer_card_alpha", KEY_BACKGROUND = "blitzer_background", KEY_SERVICE = "blitzer_service",
            KEY_COUNTRIES = "blitzer_countries", KEY_MUTED = "blitzer_muted", KEY_MUTED_UNTIL = "blitzer_muted_until",
            KEY_CHIP = "blitzer_chip", KEY_CHIP_POS = "blitzer_chip_pos", KEY_NEW = "blitzer_new",
            KEY_MAX_AGE = "blitzer_max_age", KEY_EMOJI = "blitzer_emoji_", KEY_MERGE = "blitzer_merge",
            KEY_ALTERNATIVES = "blitzer_alternatives", KEY_AVOID = "blitzer_avoid", KEY_AVOID_ALL = "blitzer_avoid_all",
            KEY_SAVER = "blitzer_saver", KEY_GERMAN = "blitzer_german", KEY_SYMBOLS = "blitzer_symbols2",
            KEY_BADGE = "blitzer_badge", KEY_BADGE_RANGE = "blitzer_badge_range", KEY_BADGE_POS = "blitzer_badge_pos",
            KEY_BADGE_LIMIT = "blitzer_badge_limit", KEY_BADGE_FREE = "blitzer_badge_free", KEY_STRETCH = "blitzer_stretch",
            KEY_STRETCH_COLOR = "blitzer_stretch_color", KEY_GLOW = "blitzer_glow", KEY_CARD = "blitzer_card",
            KEY_ROUTE_COLOUR = "blitzer_route_colour2", KEY_ROUTE_WIDTH = "blitzer_route_width", KEY_DRAG = "blitzer_drag",
            KEY_BADGE_X = "blitzer_badge_x", KEY_BADGE_Y = "blitzer_badge_y", KEY_CHIP_X = "blitzer_chip_x", KEY_CHIP_Y = "blitzer_chip_y",
            KEY_BADGE_VERTICAL = "blitzer_badge_vertical", KEY_CHIP_VERTICAL = "blitzer_chip_vertical",
            KEY_PIN_ZOOM = "blitzer_pin_zoom3", KEY_LIVE = "blitzer_live", KEY_ONLY = "blitzer_only", KEY_AVOID_CLOSURES = "blitzer_avoid_closures", KEY_CLOSURE_LINES = "blitzer_closure_lines", KEY_SEARCH_BUTTON = "blitzer_search_button", KEY_SEARCH_X = "blitzer_search_x", KEY_SEARCH_Y = "blitzer_search_y";

    private static final Map<String, Boolean> DEFAULTS = new HashMap<>();

    static {
        String[] on = {KEY_MAP, KEY_ALERT, KEY_FOLLOW, KEY_FLASH, KEY_HAZARD_WARN, KEY_CHIME, KEY_SPEED_CARD, KEY_SECTION,
                KEY_BACKGROUND, KEY_CHIP, KEY_NEW, KEY_MERGE, KEY_ALTERNATIVES, KEY_GERMAN, KEY_BADGE, KEY_BADGE_LIMIT,
                KEY_BADGE_FREE, KEY_GLOW, KEY_CARD, KEY_DRAG, KEY_SEARCH_BUTTON, KEY_LIVE, KEY_ONLY, KEY_AVOID_CLOSURES, KEY_CLOSURE_LINES};
        for (String k : on) DEFAULTS.put(k, Boolean.TRUE);
    }

    static final int[] INTERVAL_MINUTES = {2, 5, 10, 15};
    static final int[] WARN_METRES = {0, 200, 300, 500, 800, 1000};
    static final int[] SPEEDING_TOLERANCE = {-1, 0, 5, 10, 15, 20};
    static final int[] SECOND_METRES = {0, 100, 200, 300};
    static final int[] VOLUME_PERCENT = {100, 75, 50, 25};
    static final int[] CARD_ALPHA_PERCENT = {100, 90, 75, 60};
    static final int[] MAX_AGE_MINUTES = {0, 60, 120, 240, 480};
    /** The badge: from how far ahead on the route, how high on the right of the screen. */
    static final int[] BADGE_METRES = {1000, 2000, 3000, 5000};
    static final float[] BADGE_TOP = {0.20f, 0.30f, 0.45f};
    /** The last stretch before a camera: badge in colour, screen edges glowing; 0 = off. */
    static final int[] STRETCH_METRES = {0, 100, 200, 300};
    static final int[] STRETCH_COLORS = {0xFFFB8C00, 0xFFEA4335, 0xFFFBBC04, 0xFFA142F4};

    /** Whether Blitzer.de's texts are German (default) or English. */
    static volatile boolean GERMAN = true;

    static String t(String de, String en) {
        return GERMAN ? de : en;
    }

    static String[] intervalLabels() {
        return new String[]{t("Alle 2 Minuten", "Every 2 minutes"), t("Alle 5 Minuten", "Every 5 minutes"),
                t("Alle 10 Minuten", "Every 10 minutes"), t("Alle 15 Minuten", "Every 15 minutes")};
    }

    static String[] warnLabels() {
        return new String[]{t("Nach Tempo: 300 m bis 1,2 km vorher", "By speed: 300 m to 1.2 km ahead"),
                t("200 m vorher", "200 m ahead"), t("300 m vorher", "300 m ahead"), t("500 m vorher", "500 m ahead"),
                t("800 m vorher", "800 m ahead"), t("1 km vorher", "1 km ahead")};
    }

    static String[] speedingLabels() {
        return new String[]{t("Immer warnen", "Always warn"), t("Nur über dem Limit", "Only above the limit"),
                t("Ab 5 km/h darüber", "From 5 km/h above"), t("Ab 10 km/h darüber", "From 10 km/h above"),
                t("Ab 15 km/h darüber", "From 15 km/h above"), t("Ab 20 km/h darüber", "From 20 km/h above")};
    }

    static String[] secondLabels() {
        return new String[]{t("Aus", "Off"), t("Bei 100 m", "At 100 m"), t("Bei 200 m", "At 200 m"), t("Bei 300 m", "At 300 m")};
    }

    static String[] volumeLabels() {
        return new String[]{"100 %", "75 %", "50 %", "25 %"};
    }

    static String[] positionLabels() {
        return new String[]{t("Oben", "Top"), t("Mitte", "Middle"), t("Unten", "Bottom")};
    }

    static String[] sizeLabels() {
        return new String[]{t("Klein", "Small"), t("Normal", "Normal"), t("Groß", "Large")};
    }

    static String[] alphaLabels() {
        return new String[]{t("Deckend", "Opaque"), "90 %", "75 %", "60 %"};
    }

    static String[] maxAgeLabels() {
        return new String[]{t("Alle zeigen", "Show all"), t("Älter als 1 Std. ausblenden", "Hide older than 1 h"),
                t("Älter als 2 Std. ausblenden", "Hide older than 2 h"), t("Älter als 4 Std. ausblenden", "Hide older than 4 h"),
                t("Älter als 8 Std. ausblenden", "Hide older than 8 h")};
    }

    static String[] badgeRangeLabels() {
        return new String[]{t("Ab 1 km", "From 1 km"), t("Ab 2 km", "From 2 km"), t("Ab 3 km", "From 3 km"), t("Ab 5 km", "From 5 km")};
    }

    static String[] badgePositionLabels() {
        return new String[]{t("Oben rechts", "Top right"), t("Rechts, etwas tiefer", "Right, a bit lower"), t("Rechts, Mitte", "Right, middle")};
    }

    static String[] stretchLabels() {
        return new String[]{t("Aus", "Off"), t("Letzte 100 m", "Last 100 m"), t("Letzte 200 m", "Last 200 m"), t("Letzte 300 m", "Last 300 m")};
    }

    /** Index as BlitzerRoute.COLOURS: off, own colours, then the traffic colours. */
    static String[] routeColourLabels() {
        return new String[]{t("Aus", "Off"), t("Lila", "Purple"), "Pink", t("Türkis", "Turquoise"), t("Gelb", "Yellow"),
                t("Orange (wie langsamer Verkehr)", "Orange (like slower traffic)"), t("Rot (wie Stau)", "Red (like a jam)")};
    }

    /** From which zoom the pins show; Maps' own list pins start at 14 (city), Blitzer.de's app shows its own down to about 8; 0 = always. */
    static final int[] PIN_ZOOMS = {14, 12, 10, 8, 0};

    static String[] pinZoomLabels() {
        return new String[]{t("Ab Stadt-Zoom (wie Maps)", "From city zoom (as Maps)"), t("Etwas weiter raus", "A bit further out"),
                t("Region", "Region"), t("Wie Blitzer.de: bis ca. 80 km Ausschnitt", "As Blitzer.de: up to about 80 km across"),
                t("Immer, auch ganz weit raus (Standard)", "Always, far out too (default)")};
    }

    static String[] routeWidthLabels() {
        return new String[]{t("Schmal", "Narrow"), "Normal", t("Breit", "Wide")};
    }

    static String[] orientationLabels() {
        return new String[]{t("Waagerecht", "Horizontal"), t("Senkrecht", "Vertical")};
    }

    static String[] stretchColorLabels() {
        return new String[]{"Orange", t("Rot", "Red"), t("Gelb", "Yellow"), t("Lila", "Purple")};
    }

    /** Unified: one symbol for fixed cameras, one for whatever comes and goes; or one per kind, as before. */
    static String[] symbolModeLabels() {
        return new String[]{t("Einheitlich: ", "Unified: ") + EMOJI_FIXED + t(" fest, ", " fixed, ") + EMOJI_MOBILE + t(" mobil", " mobile"),
                t("Nach Art: ", "By kind: ") + android.text.TextUtils.join(" ", EMOJI),
                t("Wie Blitzer.de: Tempo im Pin (50, 🚦50, V ohne Angabe)", "As Blitzer.de: speed in the pin (50, 🚦50, V without one)")};
    }

    static String[] familyLabels() {
        return new String[]{t("Feste Blitzer", "Fixed cameras"), t("Mobile Blitzer und Kontrollen", "Mobile traps and checks")};
    }

    /** The camera kinds, as bits of KEY_SHOW and KEY_WARN_KINDS. */
    static final int G_MOBILE = 0, G_TRAILER = 1, G_FIXED = 2, G_RED = 3, G_SECTION = 4, G_POLICE = 5;
    static final int SHOW_ALL = (1 << 6) - 1;

    static String[] kindLabels() {
        return new String[]{t("Mobile Blitzer", "Mobile speed traps"), t("Blitzer-Anhänger", "Speed camera trailers"),
                t("Feste Blitzer", "Fixed speed cameras"), t("Rotlicht-Blitzer", "Red light cameras"),
                t("Abschnittskontrollen", "Section control"), t("Polizei- und Alkoholkontrollen", "Police and alcohol checks")};
    }

    /** Default symbols per camera kind; each can be changed on the Blitzer.de page. */
    static final String[] KIND_EMOJI = {"🚓", "🚐", "📷", "🚦", "⏱️", "👮"};
    /** The unified symbols: fixed cameras are always there, the others come and go. */
    static final String SYMBOL_FIXED = "📷", SYMBOL_MOBILE = "🚨";
    /** With the unified symbols, a police report is a loudspeaker, not the siren of a mobile trap. */
    private static final String POLICE_REPORT = "📢";

    /** Hazards: blitzer.de's type codes, as bits of KEY_HAZARDS (index = bit). */
    static final String[] HAZARD_CODES = {"20", "21", "22", "23", "24", "25", "26", "29", "closure", "vwd"};
    static final String[] HAZARD_EMOJI = {"🚗", "💥", "🚧", "⚠️", "🧊",
            "🌫️", "🚧", "🔧", "⛔", "🚨"};
    static final int H_ALL = (1 << HAZARD_CODES.length) - 1;
    /** All of them, roadworks included, as Blitzer.de's app shows them. */
    static final int H_DEFAULT = H_ALL;

    static String[] hazardLabels() {
        return new String[]{t("Stauende", "Tailback end"), t("Unfall", "Accident"), t("Tagesbaustelle", "Roadworks (today)"),
                t("Hindernis", "Obstacle"), t("Glätte", "Slippery road"), t("Sichtbehinderung", "Poor visibility"),
                t("Dauerbaustelle", "Long-term roadworks"), t("Pannenfahrzeug", "Broken-down vehicle"),
                t("Sperrung", "Closure"), t("Polizeimeldung", "Police report")};
    }

    /** Countries where warnings can be switched off (KEY_COUNTRIES), ISO codes and names. */
    static final String[] COUNTRY_CODES = {"DE", "AT", "CH", "FR", "IT", "NL", "BE", "LU", "PL", "CZ", "DK", "ES", "PT", "HU", "SK", "SI", "HR"};

    static String[] countryLabels() {
        return new String[]{t("Deutschland", "Germany"), t("Österreich", "Austria"), t("Schweiz", "Switzerland"),
                t("Frankreich", "France"), t("Italien", "Italy"), t("Niederlande", "Netherlands"), t("Belgien", "Belgium"),
                t("Luxemburg", "Luxembourg"), t("Polen", "Poland"), t("Tschechien", "Czechia"), t("Dänemark", "Denmark"),
                t("Spanien", "Spain"), "Portugal", t("Ungarn", "Hungary"), t("Slowakei", "Slovakia"),
                t("Slowenien", "Slovenia"), t("Kroatien", "Croatia")};
    }

    // ---- the settings, live ---------------------------------------------------------------------

    static volatile boolean ON, MAP, ALERT, FOLLOW, CONFIRMED_ONLY, FLASH, HAZARD_WARN, VOICE, CHIME, VIBRATE, SPEED_CARD,
            SECTION, BACKGROUND, SERVICE, CHIP, NEW, MERGE, ALTERNATIVES, AVOID, AVOID_ALL, SAVER, BY_KIND, DRAG = true,
            BADGE_VERTICAL, CHIP_VERTICAL, SEARCH_BUTTON = true, LIVE = true, SPEED_PINS = true, AVOID_CLOSURES = true, CLOSURE_LINES = true;
    static volatile boolean BADGE = true, BADGE_LIMIT = true, BADGE_FREE = true, GLOW = true, CARD = true;
    static volatile int SHOW = SHOW_ALL, WARN_KINDS = SHOW_ALL, HAZARDS = H_DEFAULT, WARN, SPEEDING, SECOND, VOLUME,
            CARD_POS, CARD_SIZE = 1, CARD_ALPHA = 1, CHIP_POS = 1, MAX_AGE, BADGE_RANGE = 1, BADGE_POS, STRETCH = 2, STRETCH_COLOR,
            ROUTE_COLOUR = 1, ROUTE_WIDTH = 1, PIN_ZOOM = 4;
    /** Where the badge and the button were moved to, as parts of the screen; -1: not moved. */
    static volatile float BADGE_X = -1, BADGE_Y = -1, CHIP_X = -1, CHIP_Y = -1, SEARCH_X = -1, SEARCH_Y = -1;
    /** Counts every change of the data or the settings (BlitzerRoute works its cameras out again). */
    static volatile int DATA;
    static volatile String EMOJI_FIXED = SYMBOL_FIXED, EMOJI_MOBILE = SYMBOL_MOBILE;
    static volatile long TTL = 5 * 60_000L, MUTED_UNTIL;
    /** The live refresh: cameras around you and on the route just ahead this fresh. */
    static final long LIVE_MS = 60_000L;
    static volatile Set<String> COUNTRIES = Collections.emptySet();
    /** Muted cameras: "lat,lng" rounded to 4 decimals. */
    static volatile Set<String> MUTED = Collections.emptySet();
    static final String[] EMOJI = KIND_EMOJI.clone();

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return Shapes.blitzerCamerasPatched() && prefs(c).getBoolean(KEY_ON, false);
    }

    static boolean pref(Context c, String key) {
        Boolean d = DEFAULTS.get(key);
        return prefs(c).getBoolean(key, d != null && d);
    }

    static void set(Context c, String key, boolean on) {
        prefs(c).edit().putBoolean(key, on).commit();
        settingsChanged(c);
    }

    static int choice(Context c, String key, int count, int fallback) {
        return Math.max(0, Math.min(count - 1, prefs(c).getInt(key, fallback)));
    }

    static void setPref(Context c, String key, boolean value) {
        prefs(c).edit().putBoolean(key, value).commit();
    }

    static void setChoice(Context c, String key, int value) {
        prefs(c).edit().putInt(key, value).commit();
        settingsChanged(c);
    }

    static int mask(Context c, String key, int all, int fallback) {
        return prefs(c).getInt(key, fallback) & all;
    }

    static Set<String> stringSet(Context c, String key) {
        return new HashSet<>(prefs(c).getStringSet(key, Collections.emptySet()));
    }

    static void setStringSet(Context c, String key, Set<String> value) {
        prefs(c).edit().putStringSet(key, new HashSet<>(value)).commit();
        settingsChanged(c);
    }

    /** A symbol chosen on the Blitzer.de page, or [fallback]. */
    private static String symbol(SharedPreferences p, String key, String fallback) {
        String e = p.getString(key, null);
        return e != null && !e.trim().isEmpty() ? e.trim() : fallback;
    }

    /** "All", "None" or the names of the bits set in [mask]. */
    static String summary(int mask, String[] labels) {
        int all = (1 << labels.length) - 1;
        if ((mask & all) == all) return t("Alle", "All");
        List<String> on = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) if ((mask & (1 << i)) != 0) on.add(labels[i]);
        return on.isEmpty() ? t("Keine", "None") : android.text.TextUtils.join(", ", on);
    }

    static void settingsChanged(Context c) {
        SpeedCameras.refresh(c);
        BlitzerBanner.settingsChanged();
        pump();
        redraw();
    }

    /** From SpeedCameras.refresh: at every Activity attach and after a change on the Blitzer.de page. */
    static void refresh(Context c) {
        try {
            read(c);
        } catch (Throwable t) {
            log("settings: " + t);
        }
        // Waze alerts read "only Blitzer.de" too (SpeedCameras' own cameras read it in their refresh).
        try {
            if (Shapes.wazeAlertsPatched()) WazeAlerts.refresh(c);
        } catch (Throwable t) {
            log("waze off: " + t);
        }
    }

    /**
     * Only Blitzer.de's data: while Blitzer.de is on, the cameras from OpenStreetMap (and Flock's) and Waze's
     * alerts stay off -- their pins, downloads and alerts. Read straight from the settings (SpeedCameras and
     * WazeAlerts ask before Blitzer.de has read its own).
     */
    public static boolean only(Context c) {
        return c != null && Shapes.blitzerCamerasPatched() && enabled(c) && pref(c, KEY_ONLY);
    }

    private static void read(Context c) {
        SharedPreferences p = prefs(c);
        GERMAN = pref(c, KEY_GERMAN);
        ON = enabled(c);
        MAP = ON && pref(c, KEY_MAP);
        ALERT = ON && pref(c, KEY_ALERT);
        FOLLOW = ON && pref(c, KEY_FOLLOW);
        CONFIRMED_ONLY = pref(c, KEY_CONFIRMED);
        FLASH = pref(c, KEY_FLASH);
        HAZARD_WARN = pref(c, KEY_HAZARD_WARN);
        VOICE = pref(c, KEY_VOICE);
        CHIME = pref(c, KEY_CHIME);
        VIBRATE = pref(c, KEY_VIBRATE);
        SPEED_CARD = pref(c, KEY_SPEED_CARD);
        SECTION = pref(c, KEY_SECTION);
        BACKGROUND = pref(c, KEY_BACKGROUND);
        SERVICE = ON && ALERT && pref(c, KEY_SERVICE);
        CHIP = ON && pref(c, KEY_CHIP);
        NEW = pref(c, KEY_NEW);
        MERGE = pref(c, KEY_MERGE);
        ALTERNATIVES = pref(c, KEY_ALTERNATIVES);
        AVOID = ON && pref(c, KEY_AVOID);
        AVOID_ALL = pref(c, KEY_AVOID_ALL);
        SAVER = pref(c, KEY_SAVER);
        SHOW = mask(c, KEY_SHOW, SHOW_ALL, SHOW_ALL);
        WARN_KINDS = mask(c, KEY_WARN_KINDS, SHOW_ALL, SHOW_ALL);
        HAZARDS = mask(c, KEY_HAZARDS, H_ALL, H_DEFAULT);
        TTL = INTERVAL_MINUTES[choice(c, KEY_INTERVAL, INTERVAL_MINUTES.length, 2)] * 60_000L;
        WARN = choice(c, KEY_WARN, WARN_METRES.length, 0);
        SPEEDING = choice(c, KEY_SPEEDING, SPEEDING_TOLERANCE.length, 0);
        SECOND = choice(c, KEY_SECOND, SECOND_METRES.length, 0);
        VOLUME = choice(c, KEY_VOLUME, VOLUME_PERCENT.length, 0);
        CARD_POS = choice(c, KEY_CARD_POS, 3, 0);
        CARD_SIZE = choice(c, KEY_CARD_SIZE, 3, 1);
        CARD_ALPHA = choice(c, KEY_CARD_ALPHA, CARD_ALPHA_PERCENT.length, 1);
        CHIP_POS = choice(c, KEY_CHIP_POS, 3, 1);
        MAX_AGE = choice(c, KEY_MAX_AGE, MAX_AGE_MINUTES.length, 0);
        int symbols = choice(c, KEY_SYMBOLS, 3, 2);
        BY_KIND = symbols == 1;
        SPEED_PINS = symbols == 2;
        BADGE = pref(c, KEY_BADGE);
        BADGE_LIMIT = pref(c, KEY_BADGE_LIMIT);
        BADGE_FREE = pref(c, KEY_BADGE_FREE);
        GLOW = pref(c, KEY_GLOW);
        CARD = pref(c, KEY_CARD);
        BADGE_RANGE = choice(c, KEY_BADGE_RANGE, BADGE_METRES.length, 1);
        BADGE_POS = choice(c, KEY_BADGE_POS, BADGE_TOP.length, 0);
        STRETCH = choice(c, KEY_STRETCH, STRETCH_METRES.length, 2);
        STRETCH_COLOR = choice(c, KEY_STRETCH_COLOR, STRETCH_COLORS.length, 0);
        // Its own key since 1.7.1: the own colours drew a gap in the route before.
        ROUTE_COLOUR = choice(c, KEY_ROUTE_COLOUR, BlitzerRoute.COLOURS.length, 1);
        ROUTE_WIDTH = choice(c, KEY_ROUTE_WIDTH, BlitzerRoute.WIDTHS.length, 1);
        PIN_ZOOM = choice(c, KEY_PIN_ZOOM, PIN_ZOOMS.length, 4);
        AVOID_CLOSURES = ON && pref(c, KEY_AVOID_CLOSURES);
        CLOSURE_LINES = pref(c, KEY_CLOSURE_LINES);
        LIVE = pref(c, KEY_LIVE);
        DRAG = pref(c, KEY_DRAG);
        BADGE_VERTICAL = choice(c, KEY_BADGE_VERTICAL, 2, 0) == 1;
        CHIP_VERTICAL = choice(c, KEY_CHIP_VERTICAL, 2, 0) == 1;
        BADGE_X = p.getFloat(KEY_BADGE_X, -1);
        BADGE_Y = p.getFloat(KEY_BADGE_Y, -1);
        CHIP_X = p.getFloat(KEY_CHIP_X, -1);
        CHIP_Y = p.getFloat(KEY_CHIP_Y, -1);
        SEARCH_X = p.getFloat(KEY_SEARCH_X, -1);
        SEARCH_Y = p.getFloat(KEY_SEARCH_Y, -1);
        SEARCH_BUTTON = ON && pref(c, KEY_SEARCH_BUTTON);
        EMOJI_FIXED = symbol(p, KEY_EMOJI + "fixed", SYMBOL_FIXED);
        EMOJI_MOBILE = symbol(p, KEY_EMOJI + "mobile", SYMBOL_MOBILE);
        MUTED_UNTIL = p.getLong(KEY_MUTED_UNTIL, 0);
        COUNTRIES = Collections.unmodifiableSet(stringSet(c, KEY_COUNTRIES));
        MUTED = Collections.unmodifiableSet(stringSet(c, KEY_MUTED));
        for (int g = 0; g < EMOJI.length; g++) EMOJI[g] = symbol(p, KEY_EMOJI + g, KIND_EMOJI[g]);
        if (!ALERT) BlitzerWarn.clear();
        if (!cleaned) {
            cleaned = true;
            // v1.0.x kept its squares here, in another format.
            File old = new File(c.getFilesDir(), "blitzer_cameras");
            File[] files = old.listFiles();
            if (files != null) for (File f : files) f.delete();
            old.delete();
            restoreOffline(c);
        }
        foreground();
    }

    // ---- the data ----------------------------------------------------------------------------------

    private static final String API = "https://www.blitzer.de/karte/api/markers";
    private static final String REFERER = "https://www.blitzer.de/karte/";
    private static final String AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
    private static final String CAMERA_TYPES = "0,1,2,3,4,5,6,7,ts,101,102,103,104,105,106,107,108,109,110,111,112,113,114,115,117";
    private static final String FIXED_TYPES = "101,102,103,104,105,106,107,108,109,110,111,112,113,114,115,117";
    /** Mobile and partly fixed cameras (trailers): what comes and goes, for the live refresh. */
    private static final String MOBILE_TYPES = "0,1,2,3,4,5,6,7,ts";
    private static final String HAZARD_TYPES = android.text.TextUtils.join(",", HAZARD_CODES);
    /** What a download is: cameras or hazards of 2 x 2 squares, or the offline store's fixed cameras of a 1-degree box. */
    static final int CAMS = 0, HAZ = 1, FIXED = 2, MOB = 3;

    static final double TILE = 0.25;
    private static final int MAX_PINS = 2500, MAX_ROUTE_PINS = 400, MAX_HAZARD_PINS = 1500, MAX_TILES_KEPT = 800, MAX_VIEW_TILES = 64;
    private static final int MAX_JOBS_A_RUN = 12, BUDGET = 160, OFFLINE_HEADROOM = 40;
    private static final long BUDGET_WINDOW = 5 * 60_000L, GAP_MS = 1500;
    static final float MIN_LOAD_ZOOM = 8f;
    private static final long PLACE_KEEP = 30 * 60_000L, ROUTE_KEEP = 3 * 3600_000L, ROUTE_REFETCH = 30 * 60_000L;
    private static final long FILE_KEEP = 24 * 3600_000L, FIXED_KEEP = 30L * 24 * 3600_000L;
    static final long VIEW_KEEP = 30 * 60_000L;
    private static final double ROUTE_MATCH_M = 80;
    /** Our ids: never an OpenStreetMap node id in SpeedCameras' alert bookkeeping. */
    private static final long FLAG = 1L << 62;

    static final class Cam {
        final long id;
        final double lat, lng;
        final String code;
        final int vmax;
        /** A camera kind (G_*), or 100 + the hazard's index in HAZARD_CODES. */
        final int group;
        /** SpeedCameras' kind (for its labels and the alerts' bookkeeping); -1 for a hazard. */
        final int kind;
        /** When it was reported (System.currentTimeMillis()); 0 when blitzer.de did not say. */
        final long reported;
        final boolean confirmed;
        final String where;
        /** Blitzer.de's own words: a closure's reason and until when, a traffic message; "" for none. */
        final String note;
        /** A closure's closed stretch, in its direction of travel (Google's encoded polyline); "" for none. */
        String line = "";

        Cam(long id, double lat, double lng, String code, int vmax, long reported, boolean confirmed, String where, int group) {
            this(id, lat, lng, code, vmax, reported, confirmed, where, group, "");
        }

        Cam(long id, double lat, double lng, String code, int vmax, long reported, boolean confirmed, String where, int group, String note) {
            this.id = id; this.lat = lat; this.lng = lng; this.code = code; this.vmax = vmax;
            this.reported = reported; this.confirmed = confirmed; this.where = where == null ? "" : where;
            this.group = group;
            this.kind = group >= 100 ? -1 : kindOf(group);
            this.note = note == null ? "" : note;
        }

        boolean hazard() {
            return group >= 100;
        }
    }

    private static final Map<Long, List<Cam>> TILES = new ConcurrentHashMap<>(), HTILES = new ConcurrentHashMap<>(), FTILES = new ConcurrentHashMap<>();
    /** When each square was last downloaded (System.currentTimeMillis()). */
    private static final Map<Long, Long> FETCHED = new ConcurrentHashMap<>(), HFETCHED = new ConcurrentHashMap<>(),
            MFETCHED = new ConcurrentHashMap<>();
    /** Squares the offline store has no file for (so the disk is not asked again). */
    private static final Set<Long> FMISSING = Collections.newSetFromMap(new ConcurrentHashMap<>());
    static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService NET = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ua-blitzer");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean busy, budgetPause, cleaned;
    private static volatile long retryAt, lastSuccess;
    private static volatile int failures, drawn, pinsPicked;
    private static volatile long pinsAt;
    private static volatile String lastError, asking;
    /** Request times in the last BUDGET_WINDOW (network thread only). */
    private static final ArrayDeque<Long> SENT = new ArrayDeque<>();
    private static long lastSent;

    private static volatile double gpsLat = Double.NaN, gpsLng = Double.NaN;
    private static volatile double placeLat = Double.NaN, placeLng = Double.NaN;
    private static volatile long placeAt;
    static volatile long routeAt;
    private static volatile List<Long> routeTiles = Collections.emptyList();
    private static volatile double[] routeLine;
    private static volatile List<double[]> alternatives = Collections.emptyList();
    private static volatile List<Set<Long>> alternativeTiles = Collections.emptyList();
    /** Cameras on each of the directions' routes, shown kinds only; null until counted. */
    static volatile int[] alternativeCounts;
    private static volatile double[] alternativesTold;
    /** Ids of the cameras and hazards on the route (within ROUTE_MATCH_M of it). */
    static volatile Set<Long> onRoute = Collections.emptySet();

    /** The route as the warnings use it, built whole on the network thread. */
    static final class Route {
        final double[] line;
        /** Metres from the start to each point (index = point, line index / 2). */
        final double[] cum;
        /** Square -> the first line index of each segment that passes within about 500 m of it. */
        final Map<Long, List<Integer>> segments;
        /** Id -> metres from the start, and the camera or hazard, for the ones on the route. */
        final Map<Long, Double> along;
        final Map<Long, Cam> cams;

        Route(double[] line, double[] cum, Map<Long, List<Integer>> segments, Map<Long, Double> along, Map<Long, Cam> cams) {
            this.line = line; this.cum = cum; this.segments = segments; this.along = along; this.cams = cams;
        }
    }

    static volatile Route ROUTE;

    // ---- the log, for "Share the log" ----------------------------------------------------------------

    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    static void log(String line) {
        android.util.Log.i("UA", "blitzer.de: " + line);
        synchronized (LOG) {
            LOG.addLast(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " " + line);
            while (LOG.size() > 300) LOG.pollFirst();
        }
    }

    static String logText() {
        StringBuilder b = new StringBuilder("Blitzer.de\n").append(status()).append("\n\n");
        synchronized (LOG) {
            for (String l : LOG) b.append(l).append('\n');
        }
        return b.toString();
    }

    // ---- what to load ---------------------------------------------------------------------------

    /** From SpeedCameras.moved: a GPS or rough fix. */
    static void located(double lat, double lng) {
        gpsLat = lat;
        gpsLng = lng;
        if (ON) pump();
    }

    /** pump(), never throwing into the caller (a location callback, Maps' own threads). */
    static void pump() {
        try {
            pumpNow();
        } catch (Throwable t) {
            busy = false;
            log("pump: " + t);
        }
    }

    /** From SpeedCameras.located: a GPS fix, for the warnings. */
    static void gps(Location l) {
        if (ON) BlitzerWarn.gps(l);
    }

    static double[] gpsPosition() {
        return Double.isNaN(gpsLat) ? null : new double[]{gpsLat, gpsLng};
    }

    /** From SavedPlaces.placeShown: a place sheet opened at [lat],[lng] -- a search result, a tapped pin. */
    static void lookAt(double lat, double lng) {
        if (!ON) return;
        placeLat = lat;
        placeLng = lng;
        placeAt = System.currentTimeMillis();
        pump();
        repin();   // what is already loaded there shows at once
    }

    private static volatile double searchLat = Double.NaN, searchLng;
    private static volatile int searchRing = 1;
    private static volatile long searchAt;

    /**
     * From the Blitzer button's 🔍: loads where the map looks now, whatever the zoom -- up to 7 x 7 squares
     * (about 200 km) around its middle -- and shows the pins there as for a place opened. False when it is not
     * known where the map looks.
     */
    static boolean searchHere() {
        View v = view;
        if (!ON || v == null) return false;
        searchLat = v.lat;
        searchLng = v.lng;
        searchRing = (int) Math.max(1, Math.min(3, Math.ceil(Math.max(v.latSpan, v.lngSpan) / 2 / TILE)));
        searchAt = System.currentTimeMillis();
        placeLat = v.lat;
        placeLng = v.lng;
        placeAt = searchAt;
        log("search here: " + String.format(Locale.ROOT, "%.3f,%.3f", v.lat, v.lng) + ", ring " + searchRing);
        pump();
        repin();
        return true;
    }

    /** Whether the map looks somewhere not loaded lately: the button then offers 🔍. */
    static boolean searchable() {
        View v = view;
        if (!ON || v == null || SystemClock.uptimeMillis() - v.at > VIEW_KEEP) return false;
        return !fresh(FETCHED, tile(v.lat, v.lng), System.currentTimeMillis(), TTL);
    }

    /** From Steer.response: Google's driving routes, the first the one shown; each lat, lng, lat, lng, ... */
    static void routes(List<double[]> drives) {
        if (!ON || drives == null || drives.isEmpty() || drives.get(0).length < 4) return;
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        corridor(keys, drives.get(0), 400);
        List<Set<Long>> altTiles = new ArrayList<>();
        if (ALTERNATIVES && drives.size() > 1) {
            for (double[] d : drives) {
                LinkedHashSet<Long> k = new LinkedHashSet<>();
                corridor(k, d, 400);
                altTiles.add(k);
                keys.addAll(k);
            }
        }
        routeLine = drives.get(0);
        alternatives = drives.size() > 1 ? new ArrayList<>(drives) : Collections.emptyList();
        alternativeTiles = altTiles;
        alternativeCounts = null;
        routeTiles = new ArrayList<>(keys);
        routeAt = System.currentTimeMillis();
        NET.execute(BlitzerDe::rematchRoute);
        pump();
    }

    /** The squares within about 1 km of [line], in its order, at most [max]. */
    private static void corridor(Set<Long> keys, double[] line, int max) {
        double pLat = line[0], pLng = line[1];
        for (int i = 0; i + 1 < line.length && keys.size() < max; i += 2) {
            double lat = line[i], lng = line[i + 1];
            // A long straight stretch can skip a square: fill the gap in steps of 0.1 degrees.
            int steps = (int) Math.ceil(Math.max(Math.abs(lat - pLat), Math.abs(lng - pLng)) / 0.1);
            for (int s = 1; s <= steps; s++) {
                double f = (double) s / steps;
                around(keys, pLat + (lat - pLat) * f, pLng + (lng - pLng) * f);
            }
            around(keys, lat, lng);
            pLat = lat;
            pLng = lng;
        }
    }

    private static void around(Set<Long> keys, double lat, double lng) {
        for (double dy = -0.01; dy <= 0.0101; dy += 0.01) {
            for (double dx = -0.015; dx <= 0.0151; dx += 0.015) keys.add(tile(lat + dy, lng + dx));
        }
    }

    /**
     * Asks the network thread for every square that is wanted and stale -- where the map looks, around
     * you, around the place opened last, then the route's -- cameras first, then hazards, in blocks of
     * 2 x 2 squares; when nothing else is waiting, one box of the offline download.
     */
    private static void pumpNow() {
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
        // The data saver: standing still, what is around you is not asked for again (only what is new).
        boolean idle = SAVER && !BlitzerWarn.moving() && !SpeedCameras.navigatingNow();
        Set<Long> mine = new LinkedHashSet<>();
        if (!Double.isNaN(gpsLat)) ring(mine, gpsLat, gpsLng, Math.max(1, SpeedCameras.RING));
        want.addAll(mine);
        if (!Double.isNaN(placeLat) && now - placeAt < PLACE_KEEP) ring(want, placeLat, placeLng, 1);
        if (!Double.isNaN(searchLat) && now - searchAt < PLACE_KEEP) ring(want, searchLat, searchLng, searchRing);
        boolean routeOn = now - routeAt < ROUTE_KEEP;
        boolean hazards = HAZARDS != 0;
        // Live: where you are and the route just ahead, mobile cameras every minute (they come and go).
        Set<Long> live = LIVE ? liveTiles(routeOn) : Collections.emptySet();
        List<long[]> jobs = new ArrayList<>();
        Set<Long> queued = new HashSet<>();
        Set<Long> toLoad = new LinkedHashSet<>();
        // The live ones first, one light request each -- unless the whole square is due anyway.
        for (long key : live) {
            if (fresh(MFETCHED, key, now, LIVE_MS) || !fresh(FETCHED, key, now, TTL)) continue;
            job(jobs, queued, MOB, block(key));
        }
        // Then each square its cameras and its hazards together, nearest the view first: the hazards no longer
        // wait behind every camera (a busy square takes many requests).
        for (long key : want) {
            if (!TILES.containsKey(key) && !FTILES.containsKey(key) && !FMISSING.contains(key)) toLoad.add(key);
            boolean still = idle && mine.contains(key);
            if (!(still && FETCHED.containsKey(key)) && !fresh(FETCHED, key, now, TTL)) job(jobs, queued, CAMS, block(key));
            if (hazards && !(still && HFETCHED.containsKey(key)) && !fresh(HFETCHED, key, now, TTL)) job(jobs, queued, HAZ, block(key));
        }
        // The route ahead (the next squares from where you are) as fresh as around you, mobile traps included;
        // the rest of it every half hour.
        Set<Long> ahead = routeOn ? routeAhead() : Collections.emptySet();
        if (routeOn) for (long key : routeTiles) {
            if (!TILES.containsKey(key) && !FTILES.containsKey(key) && !FMISSING.contains(key)) toLoad.add(key);
            long ttl = ahead.contains(key) ? TTL : ROUTE_REFETCH;
            if (!fresh(FETCHED, key, now, ttl)) job(jobs, queued, CAMS, block(key));
            if (hazards && !fresh(HFETCHED, key, now, ttl)) job(jobs, queued, HAZ, block(key));
        }
        if (jobs.isEmpty() && now >= offlineNotBefore) {
            Long box = nextOfflineBox();
            if (box != null) jobs.add(new long[]{FIXED, box});
        }
        if (jobs.isEmpty() && toLoad.isEmpty()) return;
        List<long[]> run = jobs.size() > MAX_JOBS_A_RUN ? new ArrayList<>(jobs.subList(0, MAX_JOBS_A_RUN)) : jobs;
        List<Long> load = new ArrayList<>(toLoad);
        busy = true;
        NET.execute(() -> {
            try {
                Context c = Shapes.appContext();
                if (c != null) for (long key : load) loadFixed(c, key);
                if (!run.isEmpty()) fetch(run);
                else redraw();
            } catch (Throwable t) {
                log("pump: " + t);
            } finally {
                busy = false;
            }
        });
    }

    /** The route's next 16 squares from the one you are in (from its start while you are not on it). */
    /** The live refresh's squares: where you are (and its neighbours within about 6 km), the route's next ones. */
    private static Set<Long> liveTiles(boolean routeOn) {
        Set<Long> out = new HashSet<>();
        if (Double.isNaN(gpsLat)) return out;
        double dLat = 0.055, dLng = 0.055 / Math.max(0.3, Math.cos(Math.toRadians(gpsLat)));
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) out.add(tile(gpsLat + y * dLat, gpsLng + x * dLng));
        List<Long> keys = routeOn ? routeTiles : null;
        if (keys != null) {
            int at = keys.indexOf(tile(gpsLat, gpsLng));
            if (at >= 0) for (int i = at; i < keys.size() && i < at + 4; i++) out.add(keys.get(i));
        }
        return out;
    }

    private static Set<Long> routeAhead() {
        List<Long> keys = routeTiles;
        Set<Long> out = new HashSet<>();
        if (keys == null || keys.isEmpty()) return out;
        int from = 0;
        if (!Double.isNaN(gpsLat)) {
            int at = keys.indexOf(tile(gpsLat, gpsLng));
            if (at >= 0) from = at;
        }
        for (int i = from; i < keys.size() && out.size() < 16; i++) out.add(keys.get(i));
        return out;
    }

    private static void job(List<long[]> jobs, Set<Long> queued, int family, long block) {
        if (queued.add(block * 4 + family)) jobs.add(new long[]{family, block});
    }

    private static boolean fresh(Map<Long, Long> fetched, long key, long now, long ttl) {
        Long at = fetched.get(key);
        return at != null && now - at < ttl;
    }

    static long tile(double lat, double lng) {
        long ty = (long) Math.floor((lat + 90) / TILE), tx = (long) Math.floor((lng + 180) / TILE);
        return ty << 32 | tx;
    }

    private static long block(long key) {
        return ((key >>> 32) >> 1) << 32 | ((key & 0xffffffffL) >> 1);
    }

    /** The squares of [r] rings around [lat],[lng], the middle first. */
    static void ring(Set<Long> out, double lat, double lng, int r) {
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

    /** The network thread: each job, one request each (more for a busy area). */
    private static void fetch(List<long[]> jobs) {
        Context c = Shapes.appContext();
        if (c == null) return;
        int total = 0, family = CAMS;
        try {
            for (long[] job : jobs) {
                if (!ON) return;
                family = (int) job[0];
                long b = job[1];
                if (family == FIXED) {
                    total += fetchBox(c, b);
                    continue;
                }
                long ty0 = (b >>> 32) * 2, tx0 = (b & 0xffffffffL) * 2;
                long[] keys = {ty0 << 32 | tx0, ty0 << 32 | (tx0 + 1), (ty0 + 1) << 32 | tx0, (ty0 + 1) << 32 | (tx0 + 1)};
                double s = ty0 * TILE - 90, n = s + 2 * TILE, w = tx0 * TILE - 180, e = w + 2 * TILE;
                asking = "www.blitzer.de";
                List<Cam> got = new ArrayList<>();
                String types = family == HAZ ? HAZARD_TYPES : family == MOB ? MOBILE_TYPES : CAMERA_TYPES;
                ask(types, s, w, n, e, 0, family == MOB ? 3 : 4, family, got);
                Map<Long, List<Cam>> split = new HashMap<>();
                for (long key : keys) split.put(key, new ArrayList<>());
                Set<Long> seen = new HashSet<>();
                for (Cam cam : got) {
                    if (!seen.add(cam.id)) continue;   // on the edge of two quarters
                    List<Cam> t = split.get(tile(cam.lat, cam.lng));
                    if (t != null) t.add(cam);
                }
                long now = System.currentTimeMillis();
                Map<Long, List<Cam>> store = family == HAZ ? HTILES : TILES;
                Map<Long, Long> fetched = family == HAZ ? HFETCHED : family == MOB ? MFETCHED : FETCHED;
                for (Map.Entry<Long, List<Cam>> t : split.entrySet()) {
                    List<Cam> cams = t.getValue();
                    if (family == MOB) {
                        // The square's fixed cameras stay; its mobile ones are the ones just asked for.
                        List<Cam> merged = new ArrayList<>(cams);
                        for (Cam old : camsOf(t.getKey())) if (fixed(old)) merged.add(old);
                        cams = merged;
                    }
                    store.put(t.getKey(), Collections.unmodifiableList(cams));
                    fetched.put(t.getKey(), now);
                    if (family == CAMS) MFETCHED.put(t.getKey(), now);
                    save(dir(c, family == MOB ? CAMS : family), t.getKey(), cams);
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
            log(total + " points in " + jobs.size() + " requests");
            // More may be wanted than one run takes.
            MAIN.postDelayed(BlitzerDe::pump, 500);
        } catch (Throwable t) {
            asking = null;
            long wait;
            if (t instanceof Wait && ((Wait) t).ours && family == FIXED) {
                // The offline download leaves the budget's last requests to the live data, and waits.
                offlineNotBefore = System.currentTimeMillis() + ((Wait) t).waitMs;
                MAIN.postDelayed(BlitzerDe::pump, ((Wait) t).waitMs + 1000);
                return;
            }
            if (t instanceof Wait) {
                Wait w = (Wait) t;
                wait = w.waitMs;
                budgetPause = w.ours;
                if (!w.ours) lastError = "HTTP 429, " + t("zu viele Anfragen", "too many requests");
                log((w.ours ? "pausing for the request limit, " : "HTTP 429, waiting ") + wait / 1000 + " s");
            } else {
                failures = Math.min(failures + 1, 7);
                wait = Math.min(30 * 60_000L, 30_000L << (failures - 1));
                String why = t.getClass().getSimpleName() + ": " + t.getMessage();
                lastError = why.length() > 200 ? why.substring(0, 200) + "..." : why;
                log("failed: " + why);
            }
            retryAt = System.currentTimeMillis() + wait;
            MAIN.postDelayed(BlitzerDe::pump, wait + 1000);
            redraw();
        }
    }

    /**
     * The cameras (or hazards) in [s],[w] .. [n],[e] into [out]. Blitzer.de answers at most a few dozen points a
     * box: where more lie close together it sends one grouped point instead (type 1000, "counter" points; once
     * "cluster"). The quarters of the box holding grouped points are asked again, at most [maxDepth] levels down.
     */
    private static void ask(String types, double s, double w, double n, double e, int depth, int maxDepth, int family, List<Cam> out) throws Exception {
        String box = family + ":" + depth + ":" + String.format(Locale.ROOT, "%.5f,%.5f", s, w);
        Long busy = BUSY.get(box);
        if (busy != null && depth < maxDepth && System.currentTimeMillis() - busy < BUSY_KEEP) {
            // Every quarter held grouped points last time: asking the whole box again would only say so.
            double mLat = (s + n) / 2, mLng = (w + e) / 2;
            ask(types, s, w, mLat, mLng, depth + 1, maxDepth, family, out);
            ask(types, s, mLng, mLat, e, depth + 1, maxDepth, family, out);
            ask(types, mLat, w, n, mLng, depth + 1, maxDepth, family, out);
            ask(types, mLat, mLng, n, e, depth + 1, maxDepth, family, out);
            return;
        }
        long now = System.currentTimeMillis();
        while (!SENT.isEmpty() && now - SENT.peekFirst() > BUDGET_WINDOW) SENT.pollFirst();
        int cap = family == FIXED ? BUDGET - OFFLINE_HEADROOM : BUDGET;
        if (SENT.size() >= cap) throw new Wait(SENT.peekFirst() + BUDGET_WINDOW - now + 1000, true);
        long gap = (family == FIXED ? 2 * GAP_MS : GAP_MS) - (SystemClock.uptimeMillis() - lastSent);
        if (gap > 0) Thread.sleep(gap);
        lastSent = SystemClock.uptimeMillis();
        SENT.addLast(System.currentTimeMillis());
        String url = API + "?type=" + types + "&z=18&box=" + String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f", s, w, n, e);
        String body = get(url).trim();
        if (!body.startsWith("{")) throw new IOException("not JSON: " + snippet(body));
        JSONObject root = new JSONObject(body);
        // An empty box answers "pois": null.
        if (root.optJSONArray("pois") == null && !body.contains("\"pois\"")) throw new IOException("no pois in answer: " + snippet(body));
        JSONArray pois = root.optJSONArray("pois");
        if (pois == null) return;
        // The single points count whatever else; then the quarters with grouped points, again.
        parse(pois, family, out);
        double mLat = (s + n) / 2, mLng = (w + e) / 2;
        boolean[] quarter = new boolean[4];
        int grouped = 0;
        for (int i = 0; i < pois.length(); i++) {
            JSONObject p = pois.optJSONObject(i);
            if (p == null || !isGroup(p.optString("type", "").trim())) continue;
            grouped += Math.max(1, p.optInt("counter", 1));
            double lat, lng;
            try {
                lat = Double.parseDouble(p.optString("lat"));
                lng = Double.parseDouble(p.optString("lng"));
            } catch (NumberFormatException x) {
                java.util.Arrays.fill(quarter, true);
                continue;
            }
            quarter[(lat >= mLat ? 2 : 0) + (lng >= mLng ? 1 : 0)] = true;
        }
        if (quarter[0] && quarter[1] && quarter[2] && quarter[3] && depth < maxDepth) {
            if (BUSY.size() > 20_000) BUSY.clear();
            BUSY.put(box, System.currentTimeMillis());
        } else {
            BUSY.remove(box);
        }
        if (grouped == 0) return;
        if (depth >= maxDepth) {
            GROUPED_LEFT.addAndGet(grouped);
            return;
        }
        if (quarter[0]) ask(types, s, w, mLat, mLng, depth + 1, maxDepth, family, out);
        if (quarter[1]) ask(types, s, mLng, mLat, e, depth + 1, maxDepth, family, out);
        if (quarter[2]) ask(types, mLat, w, n, mLng, depth + 1, maxDepth, family, out);
        if (quarter[3]) ask(types, mLat, mLng, n, e, depth + 1, maxDepth, family, out);
    }

    /** Boxes whose four quarters all held grouped points (busy towns), with when that was seen. */
    private static final Map<String, Long> BUSY = new ConcurrentHashMap<>();
    private static final long BUSY_KEEP = 12 * 3600_000L;

    /** A grouped point in Blitzer.de's answer: many points close together, sent as one. */
    private static boolean isGroup(String code) {
        return "1000".equals(code) || "cluster".equals(code);
    }

    /** Points still grouped at the deepest level asked (a very busy spot), for the status. */
    static final java.util.concurrent.atomic.AtomicInteger GROUPED_LEFT = new java.util.concurrent.atomic.AtomicInteger();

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

    /** Type codes blitzer.de sent that are not known here, with how often. */
    static final Map<String, Integer> UNKNOWN_CODES = new java.util.concurrent.ConcurrentHashMap<>();

    /** Blitzer.de's points: id, lat, lng, type, vmax, info {confirmed}, address, create_date or age_minutes. */
    static void parse(JSONArray pois, int family, List<Cam> out) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < pois.length(); i++) {
            JSONObject p = pois.optJSONObject(i);
            if (p == null) continue;
            String code = p.optString("type", "").trim();
            if (code.isEmpty() || isGroup(code)) continue;
            int group = groupFor(code, family);
            if (group < 0) {
                // Kept for the status: what blitzer.de sends that is not known here (archive entries aside).
                if (family != HAZ && !code.startsWith("2")) UNKNOWN_CODES.merge(code, 1, Integer::sum);
                continue;
            }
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
            Cam cam = new Cam(id, lat, lng, code, vmax, reported(p, now), confirmed, where, group, note(p, info));
            if ("closure".equals(code)) cam.line = p.optString("polyline", "").trim();
            out.add(cam);
        }
    }

    /** Blitzer.de's own words on a point: "Gehrstraße Vollgesperrt · bis 31.12.2026", a traffic message. */
    private static String note(JSONObject p, JSONObject info) {
        String reason = p.optString("reason", "").trim();
        if (reason.isEmpty() && info != null) reason = info.optString("reason", "").trim();
        if (reason.isEmpty() && info != null) reason = info.optString("desc", "").trim();
        if (reason.length() > 140) reason = reason.substring(0, 137).trim() + "…";
        JSONObject closure = p.optJSONObject("closure");
        String until = closure == null ? "" : closure.optString("until", "").trim();
        if (until.matches("\\d{4}-\\d{2}-\\d{2}")) {
            String date = until.substring(8, 10) + "." + until.substring(5, 7) + "." + until.substring(0, 4);
            reason = reason.isEmpty() ? t("bis ", "until ") + date : reason + " · " + t("bis ", "until ") + date;
        }
        return reason;
    }

    /** The kind of [code] in a download of [family]; -1 when it does not belong there. */
    private static int groupFor(String code, int family) {
        if (family == HAZ) {
            for (int i = 0; i < HAZARD_CODES.length; i++) if (HAZARD_CODES[i].equals(code)) return 100 + i;
            return -1;
        }
        int g = groupOf(code);
        if (family == FIXED && !(code.length() == 3 && code.startsWith("1"))) return -1;
        return g;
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

    // ---- kept on the phone -----------------------------------------------------------------------

    private static File dir(Context c, int family) {
        File d = new File(c.getFilesDir(), family == HAZ ? "blitzer_de_hazards" : family == FIXED ? "blitzer_de_fixed" : "blitzer_de");
        d.mkdirs();
        return d;
    }

    private static File file(File dir, long key) {
        return new File(dir, (key >>> 32) + "_" + (key & 0xffffffffL) + ".json");
    }

    private static void save(File dir, long key, List<Cam> cams) {
        try {
            JSONArray a = new JSONArray();
            for (Cam cam : cams) {
                a.put(new JSONArray().put(cam.id).put(cam.lat).put(cam.lng).put(cam.code).put(cam.vmax)
                        .put(cam.reported).put(cam.confirmed ? 1 : 0).put(cam.where).put(cam.note).put(cam.line));
            }
            try (OutputStream out = new FileOutputStream(file(dir, key))) {
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            log("save: " + t);
        }
    }

    private static List<Cam> read(File f, int family) throws Exception {
        JSONArray a = new JSONArray(text(new FileInputStream(f)));
        List<Cam> cams = new ArrayList<>(a.length());
        for (int i = 0; i < a.length(); i++) {
            JSONArray x = a.getJSONArray(i);
            String code = x.getString(3);
            int group = groupFor(code, family);
            if (group < 0) continue;
            Cam cam = new Cam(x.getLong(0), x.getDouble(1), x.getDouble(2), code, x.optInt(4),
                    x.optLong(5), x.optInt(6) == 1, x.optString(7, ""), group, x.optString(8, ""));
            cam.line = x.optString(9, "");
            cams.add(cam);
        }
        return Collections.unmodifiableList(cams);
    }

    /** A square of the offline store, from its file, when it is not in memory yet (network thread). */
    private static void loadFixed(Context c, long key) {
        if (FTILES.containsKey(key) || FMISSING.contains(key)) return;
        File f = file(dir(c, FIXED), key);
        if (!f.isFile()) {
            // The live squares the phone kept, under a day old, show until the server answers.
            File live = file(dir(c, CAMS), key);
            if (live.isFile() && System.currentTimeMillis() - live.lastModified() < FILE_KEEP && !TILES.containsKey(key)) {
                try {
                    TILES.put(key, read(live, CAMS));
                } catch (Throwable t) {
                    live.delete();
                }
            }
            FMISSING.add(key);
            return;
        }
        if (System.currentTimeMillis() - f.lastModified() > FIXED_KEEP) {
            f.delete();
            FMISSING.add(key);
            return;
        }
        try {
            FTILES.put(key, read(f, FIXED));
        } catch (Throwable t) {
            f.delete();
            FMISSING.add(key);
        }
    }

    /** The cameras of square [key]: the live download, else what the offline store has. */
    static List<Cam> camsOf(long key) {
        List<Cam> live = TILES.get(key);
        if (live != null) return live;
        List<Cam> kept = FTILES.get(key);
        return kept != null ? kept : Collections.emptyList();
    }

    static List<Cam> hazardsOf(long key) {
        List<Cam> h = HTILES.get(key);
        return h != null ? h : Collections.emptyList();
    }

    /** Every square with something loaded, cameras and hazards. */
    private static Set<Long> loadedKeys() {
        Set<Long> keys = new HashSet<>(TILES.keySet());
        keys.addAll(FTILES.keySet());
        keys.addAll(HTILES.keySet());
        return keys;
    }

    /** Too many squares in memory: the ones furthest from where the map looks go. */
    private static void evict() {
        if (TILES.size() + HTILES.size() <= MAX_TILES_KEPT) return;
        double[] f = focus();
        if (f == null) return;
        long center = tile(f[0], f[1]), cy = center >>> 32, cx = center & 0xffffffffL;
        Set<Long> route = new HashSet<>(routeTiles);
        List<Long> keys = new ArrayList<>(loadedKeys());
        keys.removeAll(route);
        Collections.sort(keys, (a, b) -> Long.compare(
                Math.max(Math.abs((b >>> 32) - cy), Math.abs((b & 0xffffffffL) - cx)),
                Math.max(Math.abs((a >>> 32) - cy), Math.abs((a & 0xffffffffL) - cx))));
        for (int i = 0; i < keys.size() && TILES.size() + HTILES.size() > MAX_TILES_KEPT - 100; i++) {
            long k = keys.get(i);
            TILES.remove(k);
            FETCHED.remove(k);
            HTILES.remove(k);
            HFETCHED.remove(k);
            FTILES.remove(k);
            FMISSING.remove(k);
        }
    }

    // ---- the offline store: fixed cameras for a region or Germany ---------------------------------

    private static final ArrayDeque<Long> OFFLINE = new ArrayDeque<>();
    static volatile int offlineTotal, offlineDone;
    /** The offline download waits for the request budget until then, without holding up the live downloads. */
    private static volatile long offlineNotBefore;
    static volatile String offlineName = "";

    private static long box(int lat, int lng) {
        return (long) (lat + 90) << 16 | (lng + 180);
    }

    /** Starts keeping the fixed cameras of [germany] (all of it) or the region around you, about 300 km. */
    static boolean startOffline(Context c, boolean germany) {
        List<Long> boxes = new ArrayList<>();
        String name;
        if (germany) {
            for (int lat = 47; lat <= 54; lat++) for (int lng = 5; lng <= 14; lng++) boxes.add(box(lat, lng));
            name = t("Deutschland", "Germany");
        } else {
            double[] g = gpsPosition();
            if (g == null) return false;
            int lat0 = (int) Math.floor(g[0]), lng0 = (int) Math.floor(g[1]);
            for (int lat = lat0 - 1; lat <= lat0 + 1; lat++) for (int lng = lng0 - 2; lng <= lng0 + 2; lng++) boxes.add(box(lat, lng));
            name = t("Region um dich", "Region around you");
        }
        synchronized (OFFLINE) {
            OFFLINE.clear();
            OFFLINE.addAll(boxes);
        }
        offlineTotal = boxes.size();
        offlineDone = 0;
        offlineName = name;
        saveOffline(c);
        log("offline: " + name + ", " + boxes.size() + " boxes");
        pump();
        return true;
    }

    static void stopOffline(Context c) {
        synchronized (OFFLINE) {
            OFFLINE.clear();
        }
        offlineTotal = 0;
        offlineDone = 0;
        saveOffline(c);
    }

    /** Deletes the offline store. */
    static void deleteOffline(Context c) {
        stopOffline(c);
        File[] files = dir(c, FIXED).listFiles();
        if (files != null) for (File f : files) f.delete();
        FTILES.clear();
        FMISSING.clear();
        prefs(c).edit().remove("blitzer_offline_at").remove("blitzer_offline_done_name").apply();
        redraw();
    }

    private static Long nextOfflineBox() {
        synchronized (OFFLINE) {
            return OFFLINE.peekFirst();
        }
    }

    /** One box of the offline download (network thread): its fixed cameras, kept for 30 days. */
    private static int fetchBox(Context c, long b) throws Exception {
        int lat0 = (int) (b >>> 16) - 90, lng0 = (int) (b & 0xffff) - 180;
        asking = "www.blitzer.de (offline)";
        List<Cam> got = new ArrayList<>();
        ask(FIXED_TYPES, lat0, lng0, lat0 + 1, lng0 + 1, 0, 6, FIXED, got);
        Map<Long, List<Cam>> split = new HashMap<>();
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) split.put(tile(lat0 + (y + 0.5) * TILE, lng0 + (x + 0.5) * TILE), new ArrayList<>());
        Set<Long> seen = new HashSet<>();
        for (Cam cam : got) {
            if (!seen.add(cam.id)) continue;
            List<Cam> t = split.get(tile(cam.lat, cam.lng));
            if (t != null) t.add(cam);
        }
        File d = dir(c, FIXED);
        for (Map.Entry<Long, List<Cam>> t : split.entrySet()) {
            save(d, t.getKey(), t.getValue());
            FTILES.put(t.getKey(), Collections.unmodifiableList(t.getValue()));
            FMISSING.remove(t.getKey());
        }
        synchronized (OFFLINE) {
            OFFLINE.remove(b);
        }
        offlineDone++;
        if (nextOfflineBox() == null && offlineTotal > 0) {
            prefs(c).edit().putLong("blitzer_offline_at", System.currentTimeMillis()).putString("blitzer_offline_done_name", offlineName).apply();
            log("offline: done, " + offlineName);
            offlineTotal = 0;
        }
        saveOffline(c);
        return seen.size();
    }

    private static void saveOffline(Context c) {
        StringBuilder q = new StringBuilder();
        synchronized (OFFLINE) {
            for (long b : OFFLINE) q.append(q.length() == 0 ? "" : ",").append(b);
        }
        prefs(c).edit().putString("blitzer_offline_queue", q.toString()).putInt("blitzer_offline_total", offlineTotal)
                .putInt("blitzer_offline_done", offlineDone).putString("blitzer_offline_name", offlineName).apply();
    }

    private static void restoreOffline(Context c) {
        SharedPreferences p = prefs(c);
        String q = p.getString("blitzer_offline_queue", "");
        synchronized (OFFLINE) {
            OFFLINE.clear();
            if (q != null && !q.isEmpty()) for (String s : q.split(",")) {
                try {
                    OFFLINE.add(Long.parseLong(s));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        offlineTotal = OFFLINE.isEmpty() ? 0 : p.getInt("blitzer_offline_total", OFFLINE.size());
        offlineDone = p.getInt("blitzer_offline_done", 0);
        offlineName = p.getString("blitzer_offline_name", "");
    }

    static String offlineStatus(Context c) {
        if (offlineTotal > 0) {
            return t("Lädt ", "Downloading ") + offlineName + ": " + offlineDone + " / " + offlineTotal
                    + t(" Gebiete (läuft, während Maps offen ist)", " areas (runs while Maps is open)");
        }
        long at = prefs(c).getLong("blitzer_offline_at", 0);
        int squares = 0;
        File[] files = dir(c, FIXED).listFiles();
        if (files != null) squares = files.length;
        if (at == 0 || squares == 0) return t("Nichts gespeichert", "Nothing kept");
        return prefs(c).getString("blitzer_offline_done_name", "") + t(", gespeichert am ", ", kept on ")
                + new SimpleDateFormat("d.M.yyyy", Locale.ROOT).format(new Date(at)) + t(" (30 Tage gültig)", " (good for 30 days)");
    }

    // ---- the route -----------------------------------------------------------------------------------

    /** Which loaded cameras and hazards lie on the route, how far along it, and how many each route has (network thread). */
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
            index = segmentIndex(line);
        }
        Map<Long, Double> along = new HashMap<>();
        Map<Long, Cam> cams = new HashMap<>();
        for (long key : new HashSet<>(routeTiles)) {
            List<Integer> near = index.get(key);
            if (near == null) continue;
            List<Cam> here = new ArrayList<>(camsOf(key));
            here.addAll(hazardsOf(key));
            for (Cam cam : here) {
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
        countAlternatives();
    }

    static Map<Long, List<Integer>> segmentIndex(double[] line) {
        Map<Long, List<Integer>> index = new HashMap<>();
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
        return index;
    }

    /** The cameras (shown kinds) on each of the directions' routes; told once in a note while not navigating. */
    private static void countAlternatives() {
        List<double[]> alts = alternatives;
        List<Set<Long>> tiles = alternativeTiles;
        if (!ALTERNATIVES || alts.size() < 2 || tiles.size() != alts.size()) {
            alternativeCounts = null;
            return;
        }
        int[] counts = new int[alts.size()];
        for (int r = 0; r < alts.size(); r++) {
            double[] line = alts.get(r);
            double[] cum = new double[line.length / 2];
            Map<Long, List<Integer>> index = segmentIndex(line);
            Set<Long> ids = new HashSet<>();
            for (long key : tiles.get(r)) {
                List<Integer> near = index.get(key);
                if (near == null) continue;
                for (Cam cam : camsOf(key)) {
                    if (!shown(cam) || ids.contains(cam.id)) continue;
                    for (int i : near) {
                        if (onSegment(cam.lat, cam.lng, line, cum, i)[0] <= ROUTE_MATCH_M) {
                            ids.add(cam.id);
                            break;
                        }
                    }
                }
            }
            counts[r] = ids.size();
        }
        alternativeCounts = counts;
        double[] main = routeLine;
        if (main != null && main != alternativesTold && !SpeedCameras.navigatingNow()) {
            boolean complete = true;
            long now = System.currentTimeMillis();
            for (Set<Long> s : tiles) for (long k : s) if (!fresh(FETCHED, k, now, ROUTE_REFETCH)) complete = false;
            if (!complete) return;
            alternativesTold = main;
            StringBuilder b = new StringBuilder(t("Blitzer auf den Routen: ", "Cameras on the routes: "));
            for (int i = 0; i < counts.length; i++) b.append(i == 0 ? "" : " · ").append(i + 1).append(") ").append(counts[i]);
            String text = b.toString();
            log(text);
            MAIN.post(() -> {
                Context c = Shapes.appContext();
                if (c != null) android.widget.Toast.makeText(c, text, android.widget.Toast.LENGTH_LONG).show();
            });
        }
    }

    /** {metres from [lat],[lng] to segment [i] of [line], metres along the route to the nearest point of it}. */
    static double[] onSegment(double lat, double lng, double[] line, double[] cum, int i) {
        double kx = Math.cos(Math.toRadians(lat)) * 111320, ky = 110540;
        double ax = (line[i + 1] - lng) * kx, ay = (line[i] - lat) * ky, bx = (line[i + 3] - lng) * kx, by = (line[i + 2] - lat) * ky;
        double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
        double px = ax + t * dx, py = ay + t * dy;
        return new double[]{Math.sqrt(px * px + py * py), cum[i / 2] + t * (cum[i / 2 + 1] - cum[i / 2])};
    }

    static double metres(double lat1, double lng1, double lat2, double lng2) {
        double kx = Math.cos(Math.toRadians((lat1 + lat2) / 2)) * 111320, ky = 110540;
        double dx = (lng2 - lng1) * kx, dy = (lat2 - lat1) * ky;
        return Math.sqrt(dx * dx + dy * dy);
    }

    /**
     * For Steer, on its own thread: the cameras to steer around on [line] -- mobile traps, trailers and police
     * checks, or every camera -- downloading the route's squares first (up to 90 seconds). Null when off.
     */
    static List<SpeedCameras.Camera> avoidAlong(double[] line) {
        if (!ON || !AVOID || line == null || line.length < 4) return null;
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        corridor(keys, line, 600);
        long now = System.currentTimeMillis();
        List<long[]> jobs = new ArrayList<>();
        Set<Long> queued = new HashSet<>();
        for (long key : keys) if (!fresh(FETCHED, key, now, TTL)) job(jobs, queued, CAMS, block(key));
        if (!jobs.isEmpty()) {
            try {
                NET.submit(() -> {
                    fetch(jobs);
                    return null;
                }).get(90, TimeUnit.SECONDS);
            } catch (Exception e) {
                log("avoid: download " + e);
            }
        }
        double[] cum = new double[line.length / 2];
        Map<Long, List<Integer>> index = segmentIndex(line);
        List<SpeedCameras.Camera> out = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        for (long key : keys) {
            List<Integer> near = index.get(key);
            if (near == null) continue;
            for (Cam cam : camsOf(key)) {
                boolean avoided = shown(cam) && (AVOID_ALL || cam.group == G_MOBILE || cam.group == G_TRAILER || cam.group == G_POLICE);
                if (!avoided || ids.contains(cam.id)) continue;
                for (int i : near) {
                    if (onSegment(cam.lat, cam.lng, line, cum, i)[0] <= ROUTE_MATCH_M) {
                        ids.add(cam.id);
                        out.add(new SpeedCameras.Camera(cam.id, cam.lat, cam.lng, cam.kind, cam.vmax > 0 ? cam.vmax + " km/h" : ""));
                        break;
                    }
                }
            }
        }
        log("avoid: " + out.size() + " cameras on the route");
        return out;
    }

    // ---- what is shown ---------------------------------------------------------------------------------

    static boolean young(Cam cam) {
        int max = MAX_AGE_MINUTES[MAX_AGE];
        return max == 0 || cam.reported == 0 || fixed(cam) || lasting(cam) || System.currentTimeMillis() - cam.reported <= max * 60_000L;
    }

    /** Roadworks, closures and traffic messages: set up for days or months, not reports that go stale. */
    private static boolean lasting(Cam cam) {
        return cam.hazard() && ("22".equals(cam.code) || "26".equals(cam.code) || "closure".equals(cam.code) || "vwd".equals(cam.code));
    }

    /** On the map. */
    static boolean shown(Cam cam) {
        if (cam.hazard()) return (HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam);
        return (SHOW & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed) && young(cam);
    }

    /** Warned about (muted cameras aside, see BlitzerWarn). */
    static boolean warnable(Cam cam) {
        if (cam.hazard()) return HAZARD_WARN && (HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam);
        return (WARN_KINDS & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed) && young(cam);
    }

    static boolean isNew(Cam cam) {
        return cam.reported > 0 && !fixed(cam) && System.currentTimeMillis() - cam.reported < 30 * 60_000L;
    }

    /** For SpeedCameras (merging): a Blitzer.de camera within 60 m of [lat],[lng] stands for the same one. */
    static boolean covers(double lat, double lng) {
        if (!ON || !MERGE) return false;
        Set<Long> keys = new LinkedHashSet<>();
        ring(keys, lat, lng, 1);
        for (long key : keys) {
            for (Cam cam : camsOf(key)) {
                if (cam.group == G_MOBILE || !shown(cam)) continue;
                if (Math.abs(cam.lat - lat) < 0.0006 && Math.abs(cam.lng - lng) < 0.0009 && metres(lat, lng, cam.lat, cam.lng) <= 60) return true;
            }
        }
        return false;
    }

    /** Where the map looks: the map's own camera when known, else your location, else the place opened. */
    static double[] focus() {
        View v = view;
        if (FOLLOW && v != null && SystemClock.uptimeMillis() - v.at < VIEW_KEEP) return new double[]{v.lat, v.lng};
        if (!Double.isNaN(gpsLat)) return new double[]{gpsLat, gpsLng};
        if (!Double.isNaN(placeLat)) return new double[]{placeLat, placeLng};
        return null;
    }

    static View currentView() {
        View v = view;
        return FOLLOW && v != null && SystemClock.uptimeMillis() - v.at < VIEW_KEEP ? v : null;
    }

    /** For the map button: {in view (-1 when the view is unknown), around you, on the route}. */
    /** Cameras in view (-1: view unknown), around you, on the route; then the fixed ones in view and around you. */
    static int[] counts() {
        View v = currentView();
        int inView = v == null ? -1 : 0, mine = 0, fixedInView = 0, fixedMine = 0, hazardsNear = 0;
        double[] g = gpsPosition();
        double radius = (Math.max(1, SpeedCameras.RING) + 1) * TILE;
        for (long key : loadedKeys()) {
            for (Cam cam : merged(key)) {
                if (!shown(cam)) continue;
                if (cam.hazard()) {
                    if (v != null ? Math.abs(cam.lat - v.lat) <= v.latSpan / 2 && Math.abs(cam.lng - v.lng) <= v.lngSpan / 2
                            : g != null && Math.abs(cam.lat - g[0]) <= radius && Math.abs(cam.lng - g[1]) * Math.cos(Math.toRadians(g[0])) <= radius) {
                        hazardsNear++;
                    }
                    continue;
                }
                boolean f = fixed(cam);
                if (v != null && Math.abs(cam.lat - v.lat) <= v.latSpan / 2 && Math.abs(cam.lng - v.lng) <= v.lngSpan / 2) {
                    inView++;
                    if (f) fixedInView++;
                }
                if (g != null && Math.abs(cam.lat - g[0]) <= radius && Math.abs(cam.lng - g[1]) * Math.cos(Math.toRadians(g[0])) <= radius) {
                    mine++;
                    if (f) fixedMine++;
                }
            }
        }
        int route = System.currentTimeMillis() - routeAt < ROUTE_KEEP ? routeCount() : 0;
        return new int[]{inView, mine, route, fixedInView, fixedMine, hazardsNear};
    }

    private static int routeCount() {
        Route r = ROUTE;
        if (r == null) return 0;
        int n = 0;
        for (Cam cam : r.cams.values()) if (!cam.hazard() && shown(cam)) n++;
        return n;
    }

    /** Cameras and hazards of square [key]. */
    private static List<Cam> merged(long key) {
        List<Cam> cams = camsOf(key), hazards = hazardsOf(key);
        if (hazards.isEmpty()) return cams;
        List<Cam> all = new ArrayList<>(cams);
        all.addAll(hazards);
        return all;
    }

    /** For BlitzerWarn: the cameras and hazards of the squares around [lat],[lng]. */
    static List<Cam> near(double lat, double lng) {
        Set<Long> keys = new LinkedHashSet<>();
        ring(keys, lat, lng, 1);
        List<Cam> out = new ArrayList<>();
        for (long key : keys) out.addAll(merged(key));
        return out;
    }

    /** For BlitzerRoute: the cameras warned about (not hazards, not muted) loaded within the box. */
    /** For BlitzerLines: up to [max] shown closures with a closed stretch, nearest the view (else you). */
    static List<Cam> closuresNear(int max) {
        View v = currentView();
        double lat, lng, radius;
        if (v != null) {
            lat = v.lat;
            lng = v.lng;
            radius = Math.max(0.05, Math.min(1.0, Math.max(v.latSpan, v.lngSpan)));
        } else if (!Double.isNaN(gpsLat)) {
            lat = gpsLat;
            lng = gpsLng;
            radius = 0.15;
        } else {
            return Collections.emptyList();
        }
        List<Cam> near = new ArrayList<>();
        double k = Math.cos(Math.toRadians(lat));
        long a = tile(lat - radius, lng - radius / Math.max(0.3, k)), b = tile(lat + radius, lng + radius / Math.max(0.3, k));
        if (((b >>> 32) - (a >>> 32) + 1) * ((b & 0xffffffffL) - (a & 0xffffffffL) + 1) > 4_000) return near;
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                for (Cam cam : hazardsOf(y << 32 | x)) {
                    if ("closure".equals(cam.code) && !cam.line.isEmpty() && shown(cam)
                            && Math.abs(cam.lat - lat) <= radius && Math.abs(cam.lng - lng) * k <= radius) near.add(cam);
                }
            }
        }
        if (near.size() > max) {
            final double fl = lat, fg = lng, fk = k;
            near.sort((p, q) -> Double.compare(Math.hypot(p.lat - fl, (p.lng - fg) * fk), Math.hypot(q.lat - fl, (q.lng - fg) * fk)));
            near = new ArrayList<>(near.subList(0, max));
        }
        return near;
    }

    /** A closed stretch's point this close to Google's route, going its way, puts the route on it. */
    private static final double CLOSURE_ON_ROUTE_M = 20;

    /**
     * For Steer: the closures Google's route [line] (lat/lng pairs) drives into in their closed direction (Blitzer.de
     * sends each closed direction on its own), as points along each closed stretch -- BRouter keeps out of a circle
     * around each, and Google is asked for a route around them. Null when closures are not avoided.
     */
    static List<SpeedCameras.Camera> closuresAlong(double[] line) {
        if (!ON || !AVOID_CLOSURES || line == null || line.length < 4) return null;
        double s = 90, w = 180, n = -90, e = -180;
        for (int i = 0; i + 1 < line.length; i += 2) {
            s = Math.min(s, line[i]); n = Math.max(n, line[i]);
            w = Math.min(w, line[i + 1]); e = Math.max(e, line[i + 1]);
        }
        double pad = 0.003;
        s -= pad; w -= pad; n += pad; e += pad;
        List<SpeedCameras.Camera> out = new ArrayList<>();
        long a = tile(s, w), b = tile(n, e);
        if (((b >>> 32) - (a >>> 32) + 1) * ((b & 0xffffffffL) - (a & 0xffffffffL) + 1) > 20_000) return out;
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                for (Cam cam : hazardsOf(y << 32 | x)) {
                    if (!"closure".equals(cam.code) || cam.line.isEmpty()) continue;
                    if (cam.lat < s || cam.lat > n || cam.lng < w || cam.lng > e) continue;
                    double[] stretch = decodePolyline(cam.line);
                    if (stretch.length < 4 || !drivenAlong(line, stretch)) continue;
                    for (int i = 0; i + 1 < stretch.length; i += 2) {
                        out.add(new SpeedCameras.Camera(cam.id ^ (i + 1), stretch[i], stretch[i + 1], -1, ""));
                    }
                    log("avoid closure: " + nameOf(cam) + (cam.note.isEmpty() ? "" : " (" + cam.note + ")"));
                }
            }
        }
        return out;
    }

    /** Whether [route] drives along a stretch of [closed] (lat/lng pairs, its closed direction) its way. */
    private static boolean drivenAlong(double[] route, double[] closed) {
        for (int i = 0; i + 3 < closed.length; i += 2) {
            double aLat = closed[i], aLng = closed[i + 1], bLat = closed[i + 2], bLng = closed[i + 3];
            double k = Math.cos(Math.toRadians(aLat));
            double dx = (bLng - aLng) * k, dy = bLat - aLat;
            if (Math.hypot(dx, dy) * 111_320 < 5) continue;   // a repeated point
            double mLat = (aLat + bLat) / 2, mLng = (aLng + bLng) / 2;
            double best = Double.MAX_VALUE, rdx = 0, rdy = 0;
            for (int j = 0; j + 3 < route.length; j += 2) {
                double pLat = route[j], pLng = route[j + 1], qLat = route[j + 2], qLng = route[j + 3];
                double ux = (qLng - pLng) * k, uy = qLat - pLat;
                double len2 = ux * ux + uy * uy;
                if (len2 == 0) continue;
                double t = Math.max(0, Math.min(1, (((mLng - pLng) * k) * ux + (mLat - pLat) * uy) / len2));
                double ex = (pLng - mLng) * k + t * ux, ey = (pLat - mLat) + t * uy;
                double d = Math.hypot(ex, ey) * 111_320;
                if (d < best) {
                    best = d;
                    rdx = ux;
                    rdy = uy;
                }
            }
            if (best > CLOSURE_ON_ROUTE_M) continue;
            // Going the closed way: the route's direction within 60 degrees of the stretch's.
            double cos = (rdx * dx + rdy * dy) / (Math.hypot(rdx, rdy) * Math.hypot(dx, dy));
            if (cos > 0.5) return true;
        }
        return false;
    }

    /** Google's encoded polyline as lat/lng pairs; empty when it does not read. */
    static double[] decodePolyline(String enc) {
        List<Double> pts = new ArrayList<>();
        try {
            int index = 0, lat = 0, lng = 0, len = enc.length();
            while (index < len) {
                int[] v = new int[2];
                for (int c = 0; c < 2; c++) {
                    int b, shift = 0, result = 0;
                    do {
                        if (index >= len) return new double[0];
                        b = enc.charAt(index++) - 63;
                        result |= (b & 0x1f) << shift;
                        shift += 5;
                    } while (b >= 0x20);
                    v[c] = (result & 1) != 0 ? ~(result >> 1) : (result >> 1);
                }
                lat += v[0];
                lng += v[1];
                pts.add(lat / 1e5);
                pts.add(lng / 1e5);
            }
        } catch (RuntimeException x) {
            return new double[0];
        }
        double[] out = new double[pts.size()];
        for (int i = 0; i < out.length; i++) out[i] = pts.get(i);
        return out;
    }

    static List<Cam> routeCameras(double s, double w, double n, double e) {
        List<Cam> out = new ArrayList<>();
        long a = tile(s, w), b = tile(n, e);
        if (((b >>> 32) - (a >>> 32) + 1) * ((b & 0xffffffffL) - (a & 0xffffffffL) + 1) > 20_000) return out;
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                for (Cam cam : merged(y << 32 | x)) {
                    if (cam.hazard() || cam.lat < s || cam.lat > n || cam.lng < w || cam.lng > e) continue;
                    if (warnable(cam) && !BlitzerWarn.muted(cam)) out.add(cam);
                }
            }
        }
        return out;
    }

    /** For the route list: the route's cameras and hazards with their distance from the start (or from you). */
    static List<Object[]> routeList() {
        Route r = ROUTE;
        List<Object[]> out = new ArrayList<>();
        if (r == null || System.currentTimeMillis() - routeAt > ROUTE_KEEP) return out;
        double from = BlitzerWarn.progressOn(r);
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            Cam cam = r.cams.get(e.getKey());
            if (cam == null || !shown(cam)) continue;
            double d = e.getValue() - Math.max(0, from);
            if (d < 0) continue;
            out.add(new Object[]{cam, d});
        }
        Collections.sort(out, (x, y) -> Double.compare((Double) x[1], (Double) y[1]));
        return out;
    }

    // ---- the map ---------------------------------------------------------------------------------

    /** For SpeedCameras.mapItems: every camera along the route, then the nearest to the place opened, the view and you. */
    static void pins(List<Object> out) {
        pinsAt = System.currentTimeMillis();
        if (!MAP) {
            drawn = 0;
            lastPins = 0;
            return;
        }
        List<Cam> picked = pick();
        long minute = System.currentTimeMillis() / 60_000L;
        Map<String, Object> lists = new HashMap<>();
        Map<Long, Object[]> was = ITEMS, keep = new HashMap<>();
        Set<Object> keys = Collections.newSetFromMap(new IdentityHashMap<>());
        int n = 0, hazards = 0;
        for (Cam cam : picked) {
            if (cam.hazard() && ++hazards > MAX_HAZARD_PINS) continue;
            int key = listKey(cam);
            String emoji = pinSymbol(cam);
            // What the pin shows: its list and symbol, the language, the "new" mark, a reported camera's age.
            String look = key + "|" + emoji + "|" + GERMAN + "|" + NEW + (fixed(cam) ? "" : "|" + minute);
            Object[] made = was.get(cam.id);
            Object item;
            if (made != null && made[0] == cam && look.equals(made[1])) {
                item = made[2];
            } else {
                String listId = "ungoogled:blitzer:" + key + ":" + Integer.toHexString(emoji.hashCode());
                Object list = lists.get(listId);
                if (list == null && !lists.containsKey(listId)) {
                    // The symbol is part of the id: a new symbol is a new list, never one Maps kept with the old one.
                    list = SavedOnMap.listInfo(listId, "CUSTOM", "Blitzer.de · " + listName(cam), emoji);
                    lists.put(listId, list);
                }
                item = SavedOnMap.item(0, 0, cam.lat, cam.lng, pinTitle(cam), details(cam), 0, list, false);
            }
            if (item == null) continue;
            keep.put(cam.id, new Object[]{cam, look, item});
            Object pk = pinKeyOf(item);
            if (pk != null) keys.add(pk);
            out.add(item);
            n++;
        }
        ITEMS = keep;
        synchronized (PIN_LOCK) {
            // This draw's pins and the last's: Maps may still be labelling the last list.
            Set<Object> both = Collections.newSetFromMap(new IdentityHashMap<>());
            both.addAll(lastKeys);
            both.addAll(keys);
            lastKeys = keys;
            pinKeys = both;
        }
        drawn = n;
        pinsPicked = picked.size();
        lastPins = signature(picked);
    }

    /** The cameras and hazards for the map: along the route, then nearest to the place opened, the view and you. */
    private static List<Cam> pick() {
        List<Cam> picked = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        Route r = ROUTE;
        if (r != null && System.currentTimeMillis() - routeAt < ROUTE_KEEP) {
            for (Cam cam : r.cams.values()) {
                if (picked.size() >= MAX_ROUTE_PINS) break;
                if (shown(cam) && ids.add(cam.id)) picked.add(cam);
            }
        }
        View v = currentView();
        if (!Double.isNaN(placeLat) && System.currentTimeMillis() - placeAt < PLACE_KEEP) nearest(picked, ids, placeLat, placeLng, 0.4, 300);
        if (v != null) nearest(picked, ids, v.lat, v.lng, Math.max(0.15, Math.min(2.0, Math.max(v.latSpan, v.lngSpan))), MAX_PINS);
        if (!Double.isNaN(gpsLat)) nearest(picked, ids, gpsLat, gpsLng, (Math.max(1, SpeedCameras.RING) + 1) * TILE, MAX_PINS);
        return picked;
    }

    /** Which cameras, in which order: what decides whether the pins need drawing again. */
    private static long signature(List<Cam> picked) {
        long h = 1125899906842597L ^ picked.size();
        for (Cam cam : picked) h = h * 31 + cam.id * 0x9E3779B97F4A7C15L + System.identityHashCode(cam);
        return h;
    }

    /** The pins made last, by camera: kept while the camera and its look stay (fewer objects, no stutter). */
    private static volatile Map<Long, Object[]> ITEMS = new HashMap<>();
    private static final Object PIN_LOCK = new Object();
    /** The position objects of the pins handed to Maps (by identity): Maps' copies of our pins keep them. */
    private static volatile Set<Object> pinKeys = Collections.emptySet();
    private static Set<Object> lastKeys = Collections.emptySet();

    /** Rewritten by the patch: whether Maps asks [pinZoom] for its pins' smallest zoom. */
    static boolean pinZoomHooked() { return false; }

    /** Rewritten by the patch: a pin's own position object, which Maps' copy of the pin keeps. */
    static Object pinKey(Object item) { return null; }

    private static Object pinKeyOf(Object item) {
        try {
            return pinKey(item);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * From the patched pin label builder: the smallest zoom a pin shows at. Maps gives a list's pins 14 (city
     * zoom), Home and Work 0; ours get the zoom chosen. Maps hands the builder a copy of each pin (its visibility
     * filter makes one), so ours are known by the position object the copy keeps.
     */
    public static int pinZoom(Object item, int zoom) {
        if (item == null) return zoom;
        Object key = pinKeyOf(item);
        if (key == null || !pinKeys.contains(key)) return zoom;
        return PIN_ZOOMS[Math.max(0, Math.min(PIN_ZOOMS.length - 1, PIN_ZOOM))];
    }

    /**
     * From the patched personal place labels: Maps' cap on labels per square of the map, raised by the number of
     * our pins -- zoomed out, a square holds many of them; Maps' own places keep their share.
     */
    public static int labelCap(int cap) {
        return cap <= 0 || !MAP ? cap : cap + Math.max(0, drawn);
    }

    /** Adds to [picked] up to [quota] shown cameras and hazards within [radius] degrees of [lat],[lng], nearest first. */
    private static void nearest(List<Cam> picked, Set<Long> ids, double lat, double lng, double radius, int quota) {
        final double k = Math.cos(Math.toRadians(lat));
        List<Cam> near = new ArrayList<>();
        long a = tile(lat - radius, lng - radius / Math.max(0.2, k)), b = tile(lat + radius, lng + radius / Math.max(0.2, k));
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                for (Cam cam : merged(y << 32 | x)) {
                    if (Math.abs(cam.lat - lat) > radius || Math.abs(cam.lng - lng) * k > radius) continue;
                    if (shown(cam) && !ids.contains(cam.id)) near.add(cam);
                }
            }
        }
        Collections.sort(near, (p, q) -> Double.compare(sq(p, lat, lng, k), sq(q, lat, lng, k)));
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

    private static volatile long lastRedraw;
    private static volatile boolean pinsQueued, pinsForced;
    /** The signature of the pins handed to Maps last; 0 for none. */
    private static volatile long lastPins;
    private static long queuedAt;

    /** The data or the settings changed: the button, the route's cameras and the pins, again. */
    static void redraw() {
        DATA++;
        BlitzerBanner.dataChanged();
        pinsForced = true;
        schedulePins();
    }

    /** The map moved or a place opened: the pins again only if other cameras belong on them now. */
    static void repin() {
        BlitzerBanner.dataChanged();
        schedulePins();
    }

    private static void schedulePins() {
        if (!MAP && drawn == 0) return;
        MAIN.post(() -> {
            if (pinsQueued) return;
            pinsQueued = true;
            queuedAt = SystemClock.uptimeMillis();
            MAIN.postDelayed(PINS, Math.max(150, 1500 - (queuedAt - lastRedraw)));
        });
    }

    /**
     * Has Maps draw the pins again -- at most every 1.5 s, not while the map is moving (Maps makes every pin label
     * anew then, and the map would stutter), and only when something on them changed.
     */
    private static final Runnable PINS = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            if (now - mapMovedAt() < 400 && now - queuedAt < 4000) {
                MAIN.postDelayed(this, 250);
                return;
            }
            pinsQueued = false;
            boolean forced = pinsForced;
            pinsForced = false;
            BlitzerLines.update();
            try {
                if (!forced && MAP && lastPins != 0 && signature(pick()) == lastPins) return;
            } catch (Throwable t) {
                log("pins: " + t);
            }
            lastRedraw = now;
            SavedOnMap.refresh();
        }
    };

    /** When Maps last made a new camera position (the map moving); 0 when not known. */
    private static long mapMovedAt() {
        long last = 0;
        for (long at : BlitzerView.AT) last = Math.max(last, at);
        return last;
    }

    // ---- names -----------------------------------------------------------------------------------

    /** Blitzer.de's camera type codes as the kinds of KEY_SHOW; -1 for what is not a camera (hazards, archive). */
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

    static String nameOf(Cam cam) {
        if (cam.hazard()) return hazardLabels()[cam.group - 100];
        switch (cam.code) {
            case "2": case "11": return t("Rotlicht-Kontrolle", "Red light check");
            case "3": return t("Gewichtskontrolle", "Weight check");
            case "4": return t("Polizeikontrolle", "Police check");
            case "5": return t("Alkoholkontrolle", "Alcohol check");
            case "6": return t("Abstandskontrolle", "Distance check");
            case "12": case "112": case "113": return t("Abschnittskontrolle", "Section control");
            case "ts": return t("Blitzer-Anhänger", "Speed camera trailer");
            case "101": return t("Abstandsmessung", "Distance camera");
            case "102": return t("Attrappe", "Dummy camera");
            case "103": return t("Zufahrtskontrolle", "Access camera");
            case "104": return t("Busspur-Blitzer", "Lane camera");
            case "105": return t("Einfahrtskontrolle", "Entry camera");
            case "106": return t("Fußgängerüberweg-Blitzer", "Crosswalk camera");
            case "107": case "116": return t("Fester Blitzer", "Speed camera");
            case "108": return t("Gewichtskontrolle", "Weight camera");
            case "109": return t("Höhenkontrolle", "Height camera");
            case "110": return t("Rotlicht- und Tempo-Blitzer", "Red light and speed camera");
            case "111": return t("Rotlicht-Blitzer", "Red light camera");
            case "114": return t("Tunnel-Blitzer", "Tunnel camera");
            case "115": return t("Überholverbot-Blitzer", "Overtaking camera");
            case "117": return t("Polizeistation", "Police checkpoint");
            default: return t("Mobiler Blitzer", "Mobile speed trap");
        }
    }

    static String groupName(int group) {
        if (group >= 100) return hazardLabels()[group - 100];
        return kindLabels()[group];
    }

    /**
     * A fixed camera: always there (blitzer.de's codes 101 to 117, red light and section control included);
     * everything else comes and goes -- mobile traps, trailers, checks.
     */
    static boolean fixed(Cam cam) {
        return !cam.hazard() && cam.code.length() == 3 && cam.code.charAt(0) == '1';
    }

    /** Unified: one symbol for fixed, one for mobile, so a glance tells them apart; or one per kind. */
    /**
     * The symbol in a map pin: as Blitzer.de's app shows its cameras, the speed limit ("50"; a red light
     * camera's with 🚦; "V" when Blitzer.de gives none); hazards and the other ways their emoji.
     */
    static String pinSymbol(Cam cam) {
        if (!SPEED_PINS || cam.hazard()) return emojiOf(cam);
        String speed = cam.vmax > 0 ? String.valueOf(cam.vmax) : "V";
        return cam.group == G_RED ? "🚦" + speed : speed;
    }

    static String emojiOf(Cam cam) {
        if (cam.hazard()) return !BY_KIND && "vwd".equals(cam.code) ? POLICE_REPORT : HAZARD_EMOJI[cam.group - 100];
        if (BY_KIND) return EMOJI[cam.group];
        return fixed(cam) ? EMOJI_FIXED : EMOJI_MOBILE;
    }

    /** The map list a pin belongs to -- each list has one symbol. */
    private static int listKey(Cam cam) {
        if (cam.hazard()) return cam.group;
        return BY_KIND ? 10 + cam.group * 2 + (fixed(cam) ? 1 : 0) : fixed(cam) ? 50 : 51;
    }

    /** "Feste Blitzer", "Mobile Blitzer und Kontrollen"; by kind, "Rotlicht-Blitzer (fest)". */
    private static String listName(Cam cam) {
        if (cam.hazard()) return groupName(cam.group);
        boolean f = fixed(cam);
        if (!BY_KIND) return familyLabels()[f ? 0 : 1];
        String name = groupName(cam.group);
        boolean both = cam.group == G_RED || cam.group == G_SECTION || cam.group == G_POLICE;
        return both ? name + (f ? t(" (fest)", " (fixed)") : t(" (mobil)", " (mobile)")) : name;
    }

    /** "Mobiler Blitzer · 50 km/h", "Stauende" */
    static String title(Cam cam) {
        return cam.vmax > 0 && !cam.hazard() ? nameOf(cam) + " · " + cam.vmax + " km/h" : nameOf(cam);
    }

    static String pinTitle(Cam cam) {
        return NEW && isNew(cam) ? "🆕 " + title(cam) : title(cam);
    }

    /** "Blitzer.de · gemeldet vor 25 Min. · bestätigt · Hauptstraße, Berlin" */
    static String details(Cam cam) {
        StringBuilder b = new StringBuilder("Blitzer.de");
        if (cam.reported > 0 && !fixed(cam)) b.append(" · ").append(t("gemeldet ", "reported ")).append(ago(cam.reported));
        if (cam.confirmed && !fixed(cam) && !cam.hazard()) b.append(" · ").append(t("bestätigt", "confirmed"));
        if (!cam.note.isEmpty()) b.append(" · ").append(cam.note);
        else if (!cam.where.isEmpty()) b.append(" · ").append(cam.where);
        return b.toString();
    }

    static String ago(long at) {
        long min = Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        if (min < 1) return t("gerade eben", "just now");
        if (min < 60) return t("vor " + min + " Min.", min + " min ago");
        if (min < 24 * 60) return t("vor " + (min / 60) + " Std.", (min / 60) + " h ago");
        return new SimpleDateFormat("d.M.", Locale.ROOT).format(new Date(at));
    }

    /** "350 m", "1,2 km" (German) or "1.2 km"; feet and miles where chosen. */
    static String distance(double metres) {
        String d = Ahead.distance(metres, PowerSaving.miles());
        return GERMAN ? d.replace('.', ',') : d;
    }

    static String clock(long at) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        return String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }

    // ---- Maps open or not --------------------------------------------------------------------------

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!ON || !SpeedCameras.foreground()) return;
            pump();
            MAIN.postDelayed(this, LIVE ? 20_000L : 30_000L);
        }
    };

    private static final Runnable VIEW_POLL = new Runnable() {
        @Override public void run() {
            if (!ON || !FOLLOW || !SpeedCameras.foreground()) return;
            try {
                readView();
            } catch (Throwable t) {
                log("map view: " + t);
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

    /** From SpeedCameras' lifecycle (main thread): the screen the cards go on; background warnings when the last one goes. */
    static void activity(Activity a, boolean resumed) {
        BlitzerBanner.activity(a, resumed);
        if (resumed) BlitzerService.stop(a);
        else if (SERVICE && !SpeedCameras.navigatingNow() && SpeedCameras.resumedCount() == 0) BlitzerService.start(a);
    }

    /** Tapped on the page: ask again now. */
    static void retryNow() {
        retryAt = 0;
        failures = 0;
        budgetPause = false;
        pump();
    }

    // ---- what is going on, for the Blitzer.de page ------------------------------------------------

    static String status() {
        if (!ON) return t("Aus", "Off");
        long now = System.currentTimeMillis();
        int cams = 0, hazards = 0, mobile = 0;
        for (long key : loadedKeys()) {
            for (Cam cam : merged(key)) {
                if (!shown(cam)) continue;
                if (cam.hazard()) hazards++;
                else {
                    cams++;
                    if (!fixed(cam)) mobile++;
                }
            }
        }
        StringBuilder b = new StringBuilder();
        if (cams == 0 && focus() == null) b.append(t("Wartet auf deinen Standort oder die Karte", "Waiting for your location or the map"));
        else b.append(cams).append(t(" Blitzer (", " cameras (")).append(cams - mobile).append(t(" fest, ", " fixed, ")).append(mobile)
                .append(t(" mobil)", " mobile)")).append(hazards > 0 ? t(", " + hazards + " Gefahren", ", " + hazards + " hazards") : "")
                .append(t(" geladen", " loaded"));
        if (lastSuccess > 0) b.append(" · ").append(t("aktualisiert ", "updated ")).append(clock(lastSuccess));
        int grouped = GROUPED_LEFT.get();
        if (grouped > 0) b.append(" · ").append(grouped).append(t(" an sehr dichten Stellen noch zusammengefasst", " still grouped at very busy spots"));
        if (asking != null) b.append(" · ").append(t("lädt von ", "downloading from ")).append(asking);
        long wait = retryAt - now;
        if (wait > 0) {
            long sec = (wait + 999) / 1000;
            String in = sec < 60 ? sec + t(" Sekunden", " seconds") : (sec + 59) / 60 + t(" Minuten", " minutes");
            if (budgetPause) b.append(" · ").append(t("Pause wegen des Anfrage-Limits von blitzer.de, weiter in ", "pausing for blitzer.de's request limit, again in ")).append(in);
            else b.append(" · ").append(t("Server antwortet nicht", "the server did not answer"))
                    .append(lastError != null ? " (" + lastError + ")" : "")
                    .append(t("; neuer Versuch in ", "; trying again in ")).append(in).append(t(", oder tippen", ", or tap"));
        }
        b.append('\n').append(t("Pins: ", "Pins: "));
        if (!MAP) b.append(t("aus", "off"));
        else if (pinsAt == 0) b.append(t("Maps hat noch nicht danach gefragt; öffne einmal die Karte", "Maps has not asked for them yet; open the map once"));
        else {
            b.append(drawn).append(t(" auf der Karte", " on the map"));
            if (pinsPicked > drawn) b.append(", ").append(pinsPicked - drawn).append(t(" von Maps nicht angenommen", " not taken by Maps"));
        }
        b.append('\n').append(t("Warnungen: ", "Warnings: "));
        if (!ALERT) b.append(t("aus", "off"));
        else {
            if (MUTED_UNTIL > now) b.append(t("stumm bis ", "muted until ")).append(clock(MUTED_UNTIL)).append(" · ");
            b.append(warnLabels()[WARN]);
            int onRouteCams = now - routeAt < ROUTE_KEEP ? routeCount() : 0;
            if (onRouteCams > 0) b.append(" · ").append(onRouteCams).append(t(" auf deiner Route", " on your route"));
            String country = BlitzerWarn.countryNote();
            if (country != null) b.append(" · ").append(country);
        }
        if (FOLLOW) b.append('\n').append(t("Der Karte folgen: ", "Following the map: ")).append(viewState());
        if (!UNKNOWN_CODES.isEmpty()) b.append('\n').append(t("Unbekannte Typen von blitzer.de: ", "Unknown types from blitzer.de: ")).append(UNKNOWN_CODES);
        return b.toString();
    }

    // ---- where the map looks (BlitzerView) --------------------------------------------------------

    static final class View {
        final double lat, lng, latSpan, lngSpan;
        final float zoom, bearing, tilt;
        final long at;

        View(double lat, double lng, float zoom, float bearing, float tilt, double latSpan, double lngSpan, long at) {
            this.lat = lat; this.lng = lng; this.zoom = zoom; this.bearing = bearing; this.tilt = tilt;
            this.latSpan = latSpan; this.lngSpan = lngSpan; this.at = at;
        }
    }

    private static volatile View view;
    private static volatile int viewStateCode;   // 0 waiting, 1 following, 2 not available, 3 matching
    private static String[][] spec;
    private static boolean specRead;
    private static final long[] seenAt = new long[BlitzerView.SLOTS];
    /** Per slot: how its target's position is read, once matched with your location; null until then. */
    private static final String[] how = new String[BlitzerView.SLOTS];
    private static final boolean[] howLoaded = new boolean[BlitzerView.SLOTS];
    private static final Field[] zoomFields = new Field[BlitzerView.SLOTS], targetFields = new Field[BlitzerView.SLOTS],
            bearingFields = new Field[BlitzerView.SLOTS], tiltFields = new Field[BlitzerView.SLOTS];

    static String viewState() {
        switch (viewStateCode) {
            case 1: return t("aktiv", "on");
            case 2: return t("in diesem Maps-Build nicht verfügbar; Blitzer laden um dich, entlang der Route und um geöffnete Orte",
                    "not available in this Maps build; cameras load around you, along your route and around places you open");
            case 3: return t("wartet auf den Abgleich mit deinem Standort (tippe einmal auf „Mein Standort“)",
                    "waiting to match the map with your location (tap the my-location button once)");
            default: return t("wartet auf die Karte", "waiting for the map");
        }
    }

    /** The patch's description of the hooked classes: per slot {class, zoom, target, bearing, tilt}; null when none. */
    private static String[][] spec() {
        if (!specRead) {
            specRead = true;
            String s = BlitzerView.fields();
            if (s != null && !s.isEmpty()) {
                String[] parts = s.split("\\|");
                spec = new String[parts.length][];
                for (int i = 0; i < parts.length; i++) {
                    String[] f = parts[i].split(",", -1);
                    spec[i] = new String[]{f[0], f.length > 1 ? f[1] : "", f.length > 2 ? f[2] : "", f.length > 3 ? f[3] : "", f.length > 4 ? f[4] : ""};
                }
                log("map camera hooked: " + s);
            } else {
                log("map camera not hooked in this build");
            }
        }
        return spec;
    }

    /** Main thread, about once a second: the newest camera position, if the map moved. */
    private static void readView() {
        String[][] sp = spec();
        if (sp == null) {
            viewStateCode = 2;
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
            viewChanged(got[0], got[1], (float) got[2], (float) got[3], (float) got[4], at);
            viewStateCode = 1;
            return;
        }
        if (!any) viewStateCode = 0;
        else if (unmatched && view == null) viewStateCode = 3;
    }

    private static void viewChanged(double lat, double lng, float zoom, float bearing, float tilt, long at) {
        DisplayMetrics dm = Resources.getSystem().getDisplayMetrics();
        double wDp = dm.widthPixels / dm.density, hDp = dm.heightPixels / dm.density;
        double world = 256 * Math.pow(2, zoom);
        double lngSpan = wDp / world * 360, latSpan = hDp / world * 360 * Math.cos(Math.toRadians(lat));
        View before = view;
        view = new View(lat, lng, zoom, bearing, tilt, latSpan, lngSpan, at);
        boolean moved = before == null || Math.abs(before.zoom - zoom) >= 0.75
                || Math.abs(before.lat - lat) > latSpan * 0.25 || Math.abs(before.lng - lng) > lngSpan * 0.25;
        BlitzerBanner.viewChanged();
        if (moved) {
            repin();
            pump();
        }
    }

    /** {lat, lng, zoom, bearing, tilt} of a camera position (NaN for an unknown bearing or tilt), or null. */
    private static double[] position(int slot, String[] sp, Object pos, Context c) {
        try {
            if (zoomFields[slot] == null) {
                Class<?> cls = classNamed(pos.getClass(), sp[0]);
                if (cls == null) return null;
                zoomFields[slot] = declared(cls, sp[1].isEmpty() ? "q" : sp[1]);
                if (!sp[2].isEmpty()) targetFields[slot] = declared(cls, sp[2]);
                if (!sp[3].isEmpty()) bearingFields[slot] = declared(cls, sp[3]);
                if (!sp[4].isEmpty()) tiltFields[slot] = declared(cls, sp[4]);
                if (zoomFields[slot] == null) return null;
            }
            float zoom = zoomFields[slot].getFloat(pos);
            if (!(zoom >= 2f && zoom <= 21f)) return null;
            double bearing = bearingFields[slot] != null ? bearingFields[slot].getFloat(pos) : Double.NaN;
            double tilt = tiltFields[slot] != null ? tiltFields[slot].getFloat(pos) : Double.NaN;
            List<Object> targets = new ArrayList<>();
            if (targetFields[slot] != null) targets.add(targetFields[slot].get(pos));
            else for (Field f : instanceFields(pos.getClass())) if (!f.getType().isPrimitive()) targets.add(f.get(pos));
            Location gps = SpeedCameras.lastLocation();
            boolean gpsFresh = gps != null && SystemClock.elapsedRealtimeNanos() - gps.getElapsedRealtimeNanos() < 180_000_000_000L;
            for (int ti = 0; ti < targets.size(); ti++) {
                Object t = targets.get(ti);
                if (t == null) continue;
                List<Candidate> cands = candidates(t);
                String key = targetFields[slot] != null ? "" : "t" + ti + "/";
                if (how[slot] != null) {
                    for (Candidate k : cands) if ((key + k.id).equals(how[slot])) return new double[]{k.lat, k.lng, zoom, bearing, tilt};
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
                        log("map view read as " + how[slot] + " in " + sp[0]);
                        return new double[]{best.lat, best.lng, zoom, bearing, tilt};
                    }
                } else {
                    // Without a location to match: only a position that calls itself "lat/lng".
                    for (Candidate k : cands) if ("s".equals(k.id)) return new double[]{k.lat, k.lng, zoom, bearing, tilt};
                }
            }
        } catch (Throwable t) {
            log("map view: " + t);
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
