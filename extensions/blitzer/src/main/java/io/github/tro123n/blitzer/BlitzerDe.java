package io.github.tro123n.blitzer;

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
 * Where they are loaded, the most urgent first (one queue): the box the map shows (when BlitzerView found
 * Maps' camera) and around you, then the route -- each asked for itself, everything once and what comes and
 * goes (mobile cameras, jams, closures, traffic messages) every minute; then the 0.25-degree squares around,
 * whole, as often as the refresh interval. Each answer replaces what was stored for its box: new points come,
 * gone ones go, moved ones move. What the phone kept shows at once after a start. Fixed cameras can be kept on
 * the phone for a region or all of Germany (Offline), for places without signal. Requests go one at a time, at
 * least 1.5 s apart and at most 160 in 5 minutes, because blitzer.de limits how often one address may ask.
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
            KEY_SECTION = "blitzer_section", KEY_CARD_POS = "blitzer_card_pos", KEY_CARD_SIZE = "blitzer_card_size", KEY_NAV_CAM_SIZE = "blitzer_nav_cam_size",
            KEY_CARD_ALPHA = "blitzer_card_alpha", KEY_BACKGROUND = "blitzer_background", KEY_SERVICE = "blitzer_service",
            KEY_COUNTRIES = "blitzer_countries", KEY_MUTED = "blitzer_muted", KEY_MUTED_UNTIL = "blitzer_muted_until",
            KEY_CHIP = "blitzer_chip", KEY_CHIP_POS = "blitzer_chip_pos", KEY_NEW = "blitzer_new",
            KEY_MAX_AGE = "blitzer_max_age", KEY_EMOJI = "blitzer_emoji_", KEY_MERGE = "blitzer_merge",
            KEY_ALTERNATIVES = "blitzer_alternatives", KEY_AVOID = "blitzer_avoid", KEY_AVOID_ALL = "blitzer_avoid_all",
            KEY_SAVER = "blitzer_saver", KEY_GERMAN = "blitzer_german", KEY_SYMBOLS = "blitzer_symbols2",
            KEY_BADGE = "blitzer_badge", KEY_LEAD = "blitzer_lead", KEY_BADGE_POS = "blitzer_badge_pos",
            KEY_BADGE_LIMIT = "blitzer_badge_limit", KEY_BADGE_FREE = "blitzer_badge_free", KEY_STRETCH = "blitzer_stretch",
            KEY_STRETCH_COLOR = "blitzer_stretch_color", KEY_GLOW = "blitzer_glow", KEY_CARD = "blitzer_card",
            KEY_ROUTE_COLOUR = "blitzer_route_colour2", KEY_ROUTE_WIDTH = "blitzer_route_width", KEY_DRAG = "blitzer_drag",
            KEY_BADGE_X = "blitzer_badge_x", KEY_BADGE_Y = "blitzer_badge_y", KEY_CHIP_X = "blitzer_card_right", KEY_CHIP_Y = "blitzer_card_top",
            KEY_BADGE_VERTICAL = "blitzer_badge_vertical", KEY_CHIP_VERTICAL = "blitzer_chip_vertical",
            KEY_PIN_ZOOM = "blitzer_pin_zoom3", KEY_LIVE = "blitzer_live", KEY_PERF = "blitzer_performance", KEY_ONLY = "blitzer_only", KEY_AVOID_CLOSURES = "blitzer_avoid_closures", KEY_CLOSURE_LINES = "blitzer_closure_lines", KEY_SEARCH_BUTTON = "blitzer_search_button", KEY_SEARCH_X = "blitzer_search_x", KEY_SEARCH_Y = "blitzer_search_y", KEY_NAV_PINS = "blitzer_nav_pins", KEY_AVOID_BUTTON = "blitzer_avoid_button", KEY_CARD_BURST = "blitzer_card_burst", KEY_CARD_LOOK = "blitzer_card_look",
            KEY_PIN_DETAILS = "blitzer_pin_details", KEY_REPORT_HOLD = "blitzer_report_hold", KEY_REPORT_CHANNEL = "blitzer_report_channel",
            KEY_POCKET = "blitzer_pocket", KEY_POCKET_PATTERN = "blitzer_pocket_pattern", KEY_POCKET_WHEN = "blitzer_pocket_when",
            KEY_CHIP_NAV_X = "blitzer_card_nav_right", KEY_CHIP_NAV_Y = "blitzer_card_nav_top", KEY_CARD_MINI = "blitzer_card_mini",
            KEY_CARD_BAND = "blitzer_card_band", KEY_CARD_QUIET = "blitzer_card_quiet",
            KEY_HAZARD_NOWARN = "blitzer_hazard_nowarn", KEY_MENU_FR = "blitzer_menu_fr",
            KEY_DRIVE = "blitzer_drive_mode", KEY_DRIVE_HOW = "blitzer_drive_how2", KEY_DRIVE_BUTTON_AT = "blitzer_drive_button_at2", KEY_DRIVE_LINE = "blitzer_drive_line", KEY_DRIVE_FOLLOW = "blitzer_drive_follow", KEY_DRIVE_STYLE = "blitzer_drive_style",
            KEY_DRIVE_AWAKE = "blitzer_drive_awake", KEY_DIRECTION = "blitzer_direction_filter", KEY_DIRECTION_OSM = "blitzer_direction_osm", KEY_DRIVE_X = "blitzer_drive_x", KEY_DRIVE_Y = "blitzer_drive_y";

    private static final Map<String, Boolean> DEFAULTS = new HashMap<>();

    static {
        String[] on = {KEY_MAP, KEY_ALERT, KEY_FOLLOW, KEY_FLASH, KEY_HAZARD_WARN, KEY_CHIME, KEY_SPEED_CARD, KEY_SECTION,
                KEY_BACKGROUND, KEY_CHIP, KEY_NEW, KEY_MERGE, KEY_ALTERNATIVES, KEY_GERMAN, KEY_BADGE, KEY_BADGE_LIMIT,
                KEY_BADGE_FREE, KEY_GLOW, KEY_CARD, KEY_DRAG, KEY_SEARCH_BUTTON, KEY_LIVE, KEY_ONLY, KEY_CLOSURE_LINES,
                KEY_NAV_PINS, KEY_AVOID_BUTTON, KEY_PIN_DETAILS, KEY_REPORT_HOLD, KEY_POCKET, KEY_CARD_MINI,
                KEY_CARD_BAND, KEY_CARD_QUIET, Notices.KEY_NO_LEZ,
                KEY_DRIVE_LINE, KEY_DRIVE_FOLLOW, KEY_DRIVE_AWAKE, KEY_DIRECTION, KEY_DIRECTION_OSM};
        for (String k : on) DEFAULTS.put(k, Boolean.TRUE);
    }

    static final int[] INTERVAL_MINUTES = {2, 5, 10, 15};
    static final int[] WARN_METRES = {0, 200, 300, 500, 800, 1000};
    /** How far ahead closures and roadworks, and other hazards (jams, accidents, ...), come up: 0 as before. */
    static final int[] HAZARD_METRES = {0, 100, 200, 300, 500, 800, 1000, 2000};
    static final String KEY_CLOSURE_REACH = "blitzer_closure_reach", KEY_HAZARD_REACH = "blitzer_hazard_reach";
    /**
     * What shows where, per kind (bits as KEY_SHOW / KEY_HAZARDS): in the card (silently, when it is ahead) and warned
     * about (chime, voice, flashing, vibration, the notification). Always map ⊇ card ⊇ warning -- one setting cannot
     * contradict another (norm). Default: cameras and police all three, hazards on the map and in the card only.
     */
    static final String KEY_CARD_KINDS = "blitzer_card_kinds", KEY_CARD_HAZARDS = "blitzer_card_hazards", KEY_WARN_HAZARDS = "blitzer_warn_hazards";
    /**
     * The card's freshness in words as before ("Limit, weiter in 4 min · 12 im Bild gespeichert") instead of its dot
     * alone; on the map without a route the cameras in view counted, as before; the pins' look while navigating
     * (NavPins.LOOK). All three off (0) unless chosen: the card says what matters for a route, in a dot.
     */
    static final String KEY_CARD_STATUS_TEXT = "blitzer_card_status_text", KEY_CARD_IN_VIEW = "blitzer_card_in_view",
            KEY_NAV_PIN_LOOK = "blitzer_nav_pin_look";
    static volatile boolean CARD_STATUS_TEXT, CARD_IN_VIEW;
    static int CLOSURE_REACH, HAZARD_REACH;
    static final int[] SPEEDING_TOLERANCE = {-1, 0, 5, 10, 15, 20};
    static final int[] SECOND_METRES = {0, 100, 200, 300};
    static final int[] VOLUME_PERCENT = {100, 75, 50, 25};
    static final int[] CARD_ALPHA_PERCENT = {100, 90, 75, 60};
    static final int[] MAX_AGE_MINUTES = {0, 60, 120, 240, 480};
    /**
     * The preview, and the card's strip with it: from how far ahead -- 0 by itself (CardBrain.autoLead: about a minute's
     * drive, 1 to 3 km), else 1, 2, 3 or 5 km. Its own key since 2.33 (it was 1 to 5 km, with no "by itself").
     */
    static final int[] LEAD_METRES = {0, 1000, 2000, 3000, 5000};
    /** The card: how high on the right of the screen (under Maps' layers button). */
    static final float[] BADGE_TOP = {0.27f, 0.35f, 0.45f};
    /** The last stretch before a camera: badge in colour, screen edges glowing; 0 = off. */
    static final int[] STRETCH_METRES = {0, 100, 200, 300};
    static final int[] STRETCH_COLORS = {0xFFFB8C00, 0xFFEA4335, 0xFFFBBC04, 0xFFA142F4};

    /** Whether Blitzer.de's texts are German (default) or English. */
    static volatile boolean GERMAN = true;

    static String t(String de, String en) {
        // French (the language choice "Français") everywhere: settings, card, buttons, warnings, voice.
        if (Fr.ON) {
            String f = Fr.get(de);
            if (f != null) return f;
        }
        return GERMAN ? de : en;
    }

    /**
     * t() for a text with numbers or names in it: [de] and [en] with %s (or %1$s ...) where they go; the French one
     * is found by the German pattern.
     */
    static String f(String de, String en, Object... args) {
        String pattern = t(de, en);
        try {
            return String.format(Locale.ROOT, pattern, args);
        } catch (Throwable e) {
            return pattern;
        }
    }

    static String[] intervalLabels() {
        return new String[]{t("Alle 2 Minuten", "Every 2 minutes"), t("Alle 5 Minuten", "Every 5 minutes"),
                t("Alle 10 Minuten", "Every 10 minutes"), t("Alle 15 Minuten", "Every 15 minutes")};
    }

    static String[] warnLabels() {
        return new String[]{t("Automatisch nach Tempo: etwa 25 Sekunden vorher (300 m bis 1,2 km)", "By speed: about 25 seconds ahead (300 m to 1.2 km)"),
                t("200 m vorher", "200 m ahead"), t("300 m vorher", "300 m ahead"), t("500 m vorher", "500 m ahead"),
                t("800 m vorher", "800 m ahead"), t("1 km vorher", "1 km ahead")};
    }

    static String[] hazardWarnLabels(boolean closures) {
        return new String[]{closures ? t("Automatisch: wie Blitzer, mindestens 600 m", "By itself: as cameras, at least 600 m")
                : t("Automatisch: wie Blitzer, mindestens 600 m – Stauende 1,5 km, schnell bis 3 km", "By itself: as cameras, at least 600 m -- tailback ends 1.5 km, fast up to 3 km"),
                t("100 m vorher", "100 m ahead"), t("200 m vorher", "200 m ahead"), t("300 m vorher", "300 m ahead"),
                t("500 m vorher", "500 m ahead"), t("800 m vorher", "800 m ahead"), t("1 km vorher", "1 km ahead"),
                t("2 km vorher", "2 km ahead")};
    }

    static String[] driveHowLabels() {
        return new String[]{t("Aus", "Off"), t("Per Knopf", "By the button"), t("Automatisch ab 20 km/h", "By itself from 20 km/h")};
    }

    static String[] driveButtonLabels() {
        return new String[]{t("Auf der Karte und im Kästchen", "On the map and in the card"), t("Nur im Kästchen", "In the card only"),
                t("Nur auf der Karte", "On the map only"), t("Kein extra Knopf – nur im Kästchen unter Aktionen (Standard)", "No extra button -- only in the card's actions (default)")};
    }

    /** For a hazard: how far ahead it comes up by the settings, 0 when it goes by the camera warning's distance. */
    static int hazardReach(Cam cam) {
        if (!cam.hazard()) return 0;
        return HAZARD_METRES[lasting(cam) ? CLOSURE_REACH : HAZARD_REACH];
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

    static String[] cardLookLabels() {
        return new String[]{t("Wie Maps (hell, dunkel, nachts dunkel)", "Like Maps (light, dark, dark at night)"), t("Dunkel", "Dark"), t("Hell", "Light")};
    }

    /** Which messenger a report goes to Blitzer.de's traffic desk through (0: ask each time, with both buttons). */
    static String[] reportChannelLabels() {
        return new String[]{t("Jedes Mal fragen", "Ask each time"), t("WhatsApp", "WhatsApp"), t("Telegram", "Telegram")};
    }

    static String[] navPinLookLabels() {
        return new String[]{t("Wie im Kästchen: Symbol und Tempolimit", "As in the card: symbol and speed limit"),
                t("Wie bisher: Ring mit Zahl", "As before: a ring with the number")};
    }

    static String[] navCamSizeLabels() {
        return new String[]{t("Normal", "Normal"), t("Groß", "Large"), t("Sehr groß", "Very large")};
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

    /** The preview's (and the strip's) reach: by itself, or 1, 2, 3, 5 km (LEAD_METRES). */
    static String[] leadLabels() {
        return new String[]{t("Automatisch nach Tempo: etwa 1 Minute vorher (1 bis 3 km)", "By speed: about a minute ahead (1 to 3 km)"),
                t("Ab 1 km", "From 1 km"), t("Ab 2 km", "From 2 km"), t("Ab 3 km", "From 3 km"), t("Ab 5 km", "From 5 km")};
    }

    /**
     * How far ahead the preview and the card's strip reach now, the distances going by [mps] (BlitzerWarn.cruise): as
     * set, or by itself -- never short of the warning's distance.
     */
    static int leadMetres(double mps) {
        return leadMetres(LEAD, WARN, mps);
    }

    /** How far ahead the warning comes now ([mps] as above): as set, or by itself (CardBrain.autoWarn: 25 s, 300 m to 1.2 km). */
    static int warnMetres(double mps) {
        return warnMetres(WARN, mps);
    }

    /**
     * From how far ahead the card shows what is coming ([mps] as above): the preview's reach -- with the preview off,
     * the warning's. The card's strip reaches as far, and navigating the card grows only then.
     */
    static int cardLead(double mps) {
        return BADGE ? leadMetres(mps) : warnMetres(mps);
    }

    /** The preview's reach for the choices [lead] (LEAD_METRES) and [warn] (WARN_METRES) at [mps] -- the settings' page shows it. */
    static int leadMetres(int lead, int warn, double mps) {
        int set = LEAD_METRES[Math.max(0, Math.min(LEAD_METRES.length - 1, lead))];
        return Math.max(set > 0 ? set : CardBrain.autoLead(mps), warnMetres(warn, mps));
    }

    /** The warning's distance for the choice [warn] (WARN_METRES) at [mps]. */
    static int warnMetres(int warn, double mps) {
        int set = WARN_METRES[Math.max(0, Math.min(WARN_METRES.length - 1, warn))];
        return set > 0 ? set : CardBrain.autoWarn(mps);
    }

    static String[] badgePositionLabels() {
        return new String[]{t("Oben rechts", "Top right"), t("Rechts, etwas tiefer", "Right, a bit lower"), t("Rechts, Mitte", "Right, middle")};
    }

    static String[] stretchLabels() {
        return new String[]{t("Aus", "Off"), t("Letzte 100 m", "Last 100 m"), t("Letzte 200 m", "Last 200 m"), t("Letzte 300 m", "Last 300 m")};
    }

    /** Index as BlitzerRoute.COLOURS: off, own colours, then the traffic colours. */
    static String[] routeColourLabels() {
        return new String[]{t("Aus", "Off"), t("Lila", "Purple"), t("Pink", "Pink"), t("Türkis", "Turquoise"), t("Gelb", "Yellow"),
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
        return new String[]{t("Schmal", "Narrow"), t("Normal", "Normal"), t("Breit", "Wide")};
    }

    static String[] orientationLabels() {
        return new String[]{t("Waagerecht", "Horizontal"), t("Senkrecht", "Vertical")};
    }

    static String[] stretchColorLabels() {
        return new String[]{t("Orange", "Orange"), t("Rot", "Red"), t("Gelb", "Yellow"), t("Lila", "Purple")};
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

    /** Hazards: blitzer.de's type codes, as bits of KEY_HAZARDS (index = bit). */
    static final String[] HAZARD_CODES = {"20", "21", "22", "23", "24", "25", "26", "29", "closure", "vwd"};
    static final String[] HAZARD_EMOJI = {"🚗", "💥", "🚧", "⚠️", "🧊",
            "🌫️", "🚧", "🔧", "⛔", "⚠️"};
    static final int H_ALL = (1 << HAZARD_CODES.length) - 1;
    /** All of them, roadworks included, as Blitzer.de's app shows them. */
    static final int H_DEFAULT = H_ALL;

    static String[] hazardLabels() {
        return new String[]{t("Stauende", "Tailback end"), t("Unfall", "Accident"), t("Tagesbaustelle", "Roadworks (today)"),
                t("Hindernis", "Obstacle"), t("Glätte", "Slippery road"), t("Sichtbehinderung", "Poor visibility"),
                t("Dauerbaustelle", "Long-term roadworks"), t("Pannenfahrzeug", "Broken-down vehicle"),
                t("Sperrung", "Closure"), t("Verkehrsmeldung", "Traffic report")};
    }

    /** Countries where warnings can be switched off (KEY_COUNTRIES), ISO codes and names. */
    static final String[] COUNTRY_CODES = {"DE", "AT", "CH", "FR", "IT", "NL", "BE", "LU", "PL", "CZ", "DK", "ES", "PT", "HU", "SK", "SI", "HR"};

    static String[] countryLabels() {
        return new String[]{t("Deutschland", "Germany"), t("Österreich", "Austria"), t("Schweiz", "Switzerland"),
                t("Frankreich", "France"), t("Italien", "Italy"), t("Niederlande", "Netherlands"), t("Belgien", "Belgium"),
                t("Luxemburg", "Luxembourg"), t("Polen", "Poland"), t("Tschechien", "Czechia"), t("Dänemark", "Denmark"),
                t("Spanien", "Spain"), t("Portugal", "Portugal"), t("Ungarn", "Hungary"), t("Slowakei", "Slovakia"),
                t("Slowenien", "Slovenia"), t("Kroatien", "Croatia")};
    }

    // ---- the settings, live ---------------------------------------------------------------------

    /** While navigating, the pins drawn over the map (NavPins): Maps' navigation map drops them once zoomed out. */
    static volatile boolean NAV_PINS = true;
    /** The card's "Sperrung umfahren" button, while a route with a closure on it is chosen or driven. */
    static volatile boolean AVOID_BUTTON = true;
    /** A new warning spreads the card over the screen's width for 5 seconds (then back to its own width). Off unless chosen. */
    static volatile boolean CARD_BURST;
    /** A tap on one of the pins shows its details (PinTaps), instead of Maps' sheet for a place there. */
    static volatile boolean PIN_DETAILS = true;
    /** Held on the map: "Hier melden" comes up there (PinTaps, Report). */
    static volatile boolean REPORT_HOLD = true;
    /** Which messenger a report goes through: 0 ask (both buttons), 1 WhatsApp first, 2 Telegram first. */
    static volatile int REPORT_CHANNEL;
    /** The screen-off guard (Pocket): on, its pattern, and when (0: screen off or locked, 1: always). */
    static volatile boolean POCKET = true;
    static volatile int POCKET_PATTERN, POCKET_WHEN;
    /** The card's look: 0 as Maps is (dark in Maps' dark mode and, navigating, after sunset where you drive; the default), 1 dark, 2 light. */
    static volatile int CARD_LOOK;
    /** Until when closures are steered around though the setting is off: the card's button was tapped. */
    static volatile long closuresForcedUntil;
    static volatile boolean ON, MAP, ALERT, FOLLOW, CONFIRMED_ONLY, FLASH, HAZARD_WARN, VOICE, CHIME, VIBRATE, SPEED_CARD,
            SECTION, BACKGROUND, SERVICE, CHIP, NEW, MERGE, ALTERNATIVES, AVOID, AVOID_ALL, SAVER, BY_KIND, DRAG = true,
            BADGE_VERTICAL, CHIP_VERTICAL, SEARCH_BUTTON = true, LIVE = true, SPEED_PINS = true, AVOID_CLOSURES, CLOSURE_LINES = true;
    static volatile boolean BADGE = true, BADGE_LIMIT = true, BADGE_FREE = true, GLOW = true, CARD = true;
    /** "Höchstleistung": Maps as smooth as the phone allows (FrameRate.performance), fewer pins far out. */
    static volatile boolean PERF;

    /** In the card (CARD_*), warned about (WARN_*): see KEY_CARD_KINDS. */
    static volatile int CARD_KINDS = SHOW_ALL, CARD_HAZARDS = H_ALL, WARN_HAZARDS = 0;
    static volatile int SHOW = SHOW_ALL, WARN_KINDS = SHOW_ALL, HAZARDS = H_DEFAULT, WARN, SPEEDING, SECOND, VOLUME,
            CARD_POS, CARD_SIZE = 1, CARD_ALPHA = 1, CHIP_POS = 1, MAX_AGE, LEAD, BADGE_POS, STRETCH = 2, STRETCH_COLOR,
            ROUTE_COLOUR = 1, ROUTE_WIDTH = 1, PIN_ZOOM = 4;
    /** Where the badge and the button were moved to, as parts of the screen; -1: not moved. */
    static volatile float BADGE_X = -1, BADGE_Y = -1, CHIP_X = -1, CHIP_Y = -1, SEARCH_X = -1, SEARCH_Y = -1, DRIVE_X = -1, DRIVE_Y = -1;
    /** Where the card was moved to while navigating (its own place then); -1: not moved. */
    static volatile float CHIP_NAV_X = -1, CHIP_NAV_Y = -1;
    /** The card small (a symbol, a number, the dot) while nothing goes on. */
    static volatile boolean CARD_MINI = true;
    /** Navigating: the strip of the way ahead in the card (as far as the preview reaches); small while nothing is within it. */
    static volatile boolean CARD_BAND = true, CARD_QUIET = true;
    /** Hazard kinds never warned about (learnt: always dismissed), as bits of HAZARD_CODES. */
    static volatile int HAZARD_NOWARN;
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
        return c.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE);
    }

    /** On unless switched off: whoever patches Maps with this wants it. */
    public static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_ON, true);
    }

    static boolean pref(Context c, String key) {
        Boolean d = DEFAULTS.get(key);
        return prefs(c).getBoolean(key, d != null && d);
    }

    static void set(Context c, String key, boolean on) {
        // apply(): no disk write on the main thread; the rest after the switch has moved, so its thumb does not stutter.
        prefs(c).edit().putBoolean(key, on).apply();
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        MAIN.removeCallbacks(SETTINGS_LATER);
        settingsLaterFor = app;
        MAIN.postDelayed(SETTINGS_LATER, 300);
    }

    /** As set, at once: for switches whose screen is built again right away (language, Blitzer.de on). */
    static void setNow(Context c, String key, boolean on) {
        prefs(c).edit().putBoolean(key, on).apply();
        MAIN.removeCallbacks(SETTINGS_LATER);
        settingsChanged(c);
    }

    private static Context settingsLaterFor;
    private static final Runnable SETTINGS_LATER = () -> {
        Context c = settingsLaterFor;
        if (c != null) settingsChanged(c);
    };

    static int choice(Context c, String key, int count, int fallback) {
        return Math.max(0, Math.min(count - 1, prefs(c).getInt(key, fallback)));
    }

    static void setPref(Context c, String key, boolean value) {
        prefs(c).edit().putBoolean(key, value).apply();
    }

    static void setChoice(Context c, String key, int value) {
        prefs(c).edit().putInt(key, value).apply();
        settingsChanged(c);
    }

    static int mask(Context c, String key, int all, int fallback) {
        return prefs(c).getInt(key, fallback) & all;
    }

    /** The keys of the three levels -- map, card, warning -- for cameras (incl. police) or hazards. */
    static String[] levelKeys(boolean hazards) {
        return hazards ? new String[]{KEY_HAZARDS, KEY_CARD_HAZARDS, KEY_WARN_HAZARDS} : new String[]{KEY_SHOW, KEY_CARD_KINDS, KEY_WARN_KINDS};
    }

    /** The defaults of the three levels: cameras and police everywhere; hazards on the map and in the card, not warned. */
    static int[] levelDefaults(boolean hazards) {
        return hazards ? new int[]{H_DEFAULT, H_ALL, 0} : new int[]{SHOW_ALL, SHOW_ALL, SHOW_ALL};
    }

    /** map ⊇ card ⊇ warning: what is not on the map is not in the card, what is not in the card is not warned about. */
    static int[] norm(int[] m) {
        int map = m[0], card = m[1] & map, warn = m[2] & card;
        return new int[]{map, card, warn};
    }

    /** [m] with [level] set to [mask], the other levels following it (see setLevel). */
    static int[] cascade(int[] levels, int level, int mask) {
        int[] m = levels.clone();
        int added = mask & ~m[level], removed = m[level] & ~mask;
        m[level] = mask;
        for (int i = 0; i < level; i++) m[i] |= added;        // warned or in the card: on the map (and in the card) too
        for (int i = level + 1; i < 3; i++) m[i] &= ~removed;  // off the map or the card: no card, no warning
        return norm(m);
    }

    /** The three levels as kept, made consistent (and kept so, when they were not). */
    static int[] levels(Context c, boolean hazards) {
        String[] k = levelKeys(hazards);
        int[] d = levelDefaults(hazards);
        int all = hazards ? H_ALL : SHOW_ALL;
        int[] m = {mask(c, k[0], all, d[0]), mask(c, k[1], all, d[1]), mask(c, k[2], all, d[2])};
        int[] n = norm(m);
        if (n[1] != m[1] || n[2] != m[2]) prefs(c).edit().putInt(k[1], n[1]).putInt(k[2], n[2]).apply();
        return n;
    }

    /**
     * One level changed to [mask] ([level] 0 map, 1 card, 2 warning): the others follow so nothing contradicts --
     * switched on for a warning puts it in the card and on the map; off the map takes it out of card and warning.
     */
    static int[] setLevel(Context c, boolean hazards, int level, int mask) {
        int[] m = cascade(levels(c, hazards), level, mask);
        String[] k = levelKeys(hazards);
        prefs(c).edit().putInt(k[0], m[0]).putInt(k[1], m[1]).putInt(k[2], m[2]).apply();
        settingsChanged(c);
        return m;
    }

    static Set<String> stringSet(Context c, String key) {
        return new HashSet<>(prefs(c).getStringSet(key, Collections.emptySet()));
    }

    static void setStringSet(Context c, String key, Set<String> value) {
        prefs(c).edit().putStringSet(key, new HashSet<>(value)).apply();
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
        Gps.refresh(c);
        try {
            Pocket.settingsChanged(c.getApplicationContext() != null ? c.getApplicationContext() : c);
        } catch (Throwable t) {
            log("guard: " + t);
        }
        BlitzerBanner.settingsChanged();
        Drive.settingsChanged();
        pump();
        redraw();
        NavPins.kick();
    }

    /** From Gps.refresh: at every Activity attach and after a change on the Blitzer.de page. */
    static void refresh(Context c) {
        try {
            read(c);
        } catch (Throwable t) {
            log("settings: " + t);
        }
        // Waze's alerts mark themselves blue beside Blitzer.de (SpeedCameras' own cameras read "only Blitzer.de").
        try {
            if (true) WazeAlerts.refresh(c);
        } catch (Throwable t) {
            log("waze off: " + t);
        }
    }

    /**
     * Only Blitzer.de's cameras: while Blitzer.de is on, the cameras from OpenStreetMap (and Flock's) stay off --
     * their pins, downloads and alerts. Waze's alerts come besides, marked blue (WazeAlerts). Read straight from the
     * settings (SpeedCameras asks before Blitzer.de has read its own).
     */
    public static boolean only(Context c) {
        return c != null && true && enabled(c) && pref(c, KEY_ONLY);
    }

    private static void read(Context c) {
        SharedPreferences p = prefs(c);
        GERMAN = pref(c, KEY_GERMAN);
        Fr.ON = pref(c, KEY_MENU_FR);
        ON = enabled(c);
        MAP = ON && pref(c, KEY_MAP);
        NAV_PINS = pref(c, KEY_NAV_PINS);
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
        int[] kinds = levels(c, false);
        CARD_KINDS = kinds[1];
        WARN_KINDS = kinds[2];
        int[] hz = levels(c, true);
        CARD_HAZARDS = hz[1];
        WARN_HAZARDS = hz[2];
        int hazards = mask(c, KEY_HAZARDS, H_ALL, H_DEFAULT);
        if (hazards != HAZARDS && cleaned) {
            // Other hazards asked for: what was downloaded lacks them.
            FETCHED.clear();
            CELLS.clear();
            WHOLE_ALL.clear();
            WHOLE_LIVE.clear();
            PART_ALL.clear();
            PART_LIVE.clear();
        }
        HAZARDS = hazards;
        TTL = INTERVAL_MINUTES[choice(c, KEY_INTERVAL, INTERVAL_MINUTES.length, 2)] * 60_000L;
        WARN = choice(c, KEY_WARN, WARN_METRES.length, 0);
        CLOSURE_REACH = choice(c, KEY_CLOSURE_REACH, HAZARD_METRES.length, 0);
        HAZARD_REACH = choice(c, KEY_HAZARD_REACH, HAZARD_METRES.length, 0);
        SPEEDING = choice(c, KEY_SPEEDING, SPEEDING_TOLERANCE.length, 0);
        SECOND = choice(c, KEY_SECOND, SECOND_METRES.length, 0);
        VOLUME = choice(c, KEY_VOLUME, VOLUME_PERCENT.length, 0);
        CARD_POS = choice(c, KEY_CARD_POS, 3, 0);
        CARD_SIZE = choice(c, KEY_CARD_SIZE, 3, 1);
        NavPins.CAMERA_SCALE = NavPins.CAMERA_SCALES[choice(c, KEY_NAV_CAM_SIZE, NavPins.CAMERA_SCALES.length, 1)];
        if (!p.getBoolean("blitzer_card_maps_look", false)) {
            // 2.29: the card looks like Maps' own -- once, for who had the patch before: its look as Maps is and opaque
            // (both can be set again). A new install only notes it: its setup (or the preset, skipped) decides.
            SharedPreferences.Editor e = p.edit().putBoolean("blitzer_card_maps_look", true);
            if (p.getBoolean(BlitzerSettings.KEY_SETUP_DONE, false)) e.putInt(KEY_CARD_LOOK, 0).putInt(KEY_CARD_ALPHA, 0);
            e.apply();
        }
        CARD_ALPHA = choice(c, KEY_CARD_ALPHA, CARD_ALPHA_PERCENT.length, 0);
        CHIP_POS = choice(c, KEY_CHIP_POS, 3, 1);
        MAX_AGE = choice(c, KEY_MAX_AGE, MAX_AGE_MINUTES.length, 0);
        int symbols = choice(c, KEY_SYMBOLS, 3, 2);
        BY_KIND = symbols == 1;
        SPEED_PINS = symbols == 2;
        BADGE = pref(c, KEY_BADGE);
        BADGE_LIMIT = pref(c, KEY_BADGE_LIMIT);
        BADGE_FREE = pref(c, KEY_BADGE_FREE);
        GLOW = pref(c, KEY_GLOW);
        // The card's warnings are set per kind now ("Im Kästchen"): the old switch for all of them no longer counts.
        CARD = true;
        LEAD = choice(c, KEY_LEAD, LEAD_METRES.length, 0);
        BADGE_POS = choice(c, KEY_BADGE_POS, BADGE_TOP.length, 0);
        STRETCH = choice(c, KEY_STRETCH, STRETCH_METRES.length, 2);
        STRETCH_COLOR = choice(c, KEY_STRETCH_COLOR, STRETCH_COLORS.length, 0);
        // Its own key since 1.7.1: the own colours drew a gap in the route before.
        ROUTE_COLOUR = choice(c, KEY_ROUTE_COLOUR, BlitzerRoute.COLOURS.length, 1);
        ROUTE_WIDTH = choice(c, KEY_ROUTE_WIDTH, BlitzerRoute.WIDTHS.length, 1);
        PIN_ZOOM = choice(c, KEY_PIN_ZOOM, PIN_ZOOMS.length, 4);
        if (!p.getBoolean("blitzer_avoid_on_demand", false)) {
            // Up to 2.8.4 closures were steered around by themselves: from now on only with the card's button
            // ("nach Wunsch"), unless switched on again.
            p.edit().putBoolean(KEY_AVOID_CLOSURES, false).putBoolean("blitzer_avoid_on_demand", true).apply();
        }
        AVOID_CLOSURES = ON && pref(c, KEY_AVOID_CLOSURES);
        AVOID_BUTTON = ON && pref(c, KEY_AVOID_BUTTON);
        if (!p.getBoolean("blitzer_one_warning", false)) {
            // 2.33: one warning, shown once -- the card no longer spreads over the screen for a new one unless chosen
            // again (it is in the card already, which grew for it with the preview).
            p.edit().putBoolean(KEY_CARD_BURST, false).putBoolean("blitzer_one_warning", true).apply();
        }
        CARD_BURST = pref(c, KEY_CARD_BURST);
        PIN_DETAILS = pref(c, KEY_PIN_DETAILS);
        REPORT_HOLD = pref(c, KEY_REPORT_HOLD);
        REPORT_CHANNEL = choice(c, KEY_REPORT_CHANNEL, 3, 0);
        POCKET = pref(c, KEY_POCKET);
        POCKET_PATTERN = choice(c, KEY_POCKET_PATTERN, 3, 0);
        POCKET_WHEN = choice(c, KEY_POCKET_WHEN, 2, 0);
        CARD_LOOK = choice(c, KEY_CARD_LOOK, 3, 0);
        if (!p.getBoolean("blitzer_lines_back", false)) {
            // Up to 2.4.1 the crash guard switched the lines off for good when Maps closed while drawing: once on again.
            p.edit().putBoolean(KEY_CLOSURE_LINES, true).putBoolean("blitzer_lines_back", true).apply();
        }
        CLOSURE_LINES = pref(c, KEY_CLOSURE_LINES);
        LIVE = pref(c, KEY_LIVE);
        PERF = prefs(c).getBoolean(KEY_PERF, false);
        DRAG = pref(c, KEY_DRAG);
        BADGE_VERTICAL = choice(c, KEY_BADGE_VERTICAL, 2, 0) == 1;
        CHIP_VERTICAL = choice(c, KEY_CHIP_VERTICAL, 2, 0) == 1;
        BADGE_X = p.getFloat(KEY_BADGE_X, -1);
        BADGE_Y = p.getFloat(KEY_BADGE_Y, -1);
        CHIP_X = p.getFloat(KEY_CHIP_X, -1);
        CHIP_Y = p.getFloat(KEY_CHIP_Y, -1);
        CHIP_NAV_X = p.getFloat(KEY_CHIP_NAV_X, -1);
        CHIP_NAV_Y = p.getFloat(KEY_CHIP_NAV_Y, -1);
        CARD_MINI = pref(c, KEY_CARD_MINI);
        CARD_BAND = pref(c, KEY_CARD_BAND);
        CARD_STATUS_TEXT = p.getBoolean(KEY_CARD_STATUS_TEXT, false);
        CARD_IN_VIEW = p.getBoolean(KEY_CARD_IN_VIEW, false);
        NavPins.LOOK = choice(c, KEY_NAV_PIN_LOOK, 2, 0);
        Notices.NO_LEZ = pref(c, Notices.KEY_NO_LEZ);
        CARD_QUIET = pref(c, KEY_CARD_QUIET);
        HAZARD_NOWARN = p.getInt(KEY_HAZARD_NOWARN, 0);
        SEARCH_X = p.getFloat(KEY_SEARCH_X, -1);
        SEARCH_Y = p.getFloat(KEY_SEARCH_Y, -1);
        SEARCH_BUTTON = ON && pref(c, KEY_SEARCH_BUTTON);
        // How the drive mode steps in: off, by the button, or by itself from 20 km/h (before: the button's switch).
        int how = choice(c, KEY_DRIVE_HOW, 3, 0);   // off unless chosen (the old button switch no longer counts)
        Drive.ENABLED = ON && how != 0;
        Drive.AUTO = how == 2;
        // No extra button unless chosen: the drive mode is in the card's actions (a new key: the old default had both).
        int at = choice(c, KEY_DRIVE_BUTTON_AT, 4, 3);
        Drive.BUTTON_MAP = at == 0 || at == 2;
        Drive.BUTTON_CARD = at == 0 || at == 1;
        Drive.LINE = pref(c, KEY_DRIVE_LINE);
        Drive.FOLLOW = pref(c, KEY_DRIVE_FOLLOW);
        Drive.STYLE = choice(c, KEY_DRIVE_STYLE, 2, 0);
        Drive.AWAKE = pref(c, KEY_DRIVE_AWAKE);
        Direction.ENABLED = pref(c, KEY_DIRECTION);
        Direction.OSM_FACING = pref(c, KEY_DIRECTION_OSM);
        SpeedLimit.SHOW = ON && pref(c, SpeedLimit.KEY_SHOW);
        SpeedLimit.TONE_OVER = SpeedLimit.TONES[choice(c, SpeedLimit.KEY_TONE, SpeedLimit.TONES.length, 2)];
        SpeedLimit.settingsChanged();
        DRIVE_X = p.getFloat(KEY_DRIVE_X, -1);
        DRIVE_Y = p.getFloat(KEY_DRIVE_Y, -1);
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
            // Squares never come back to: their files would stay for ever (they go only when read again).
            Context app = c.getApplicationContext();
            NET.execute(() -> sweep(app));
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
    /** Where the phone keeps what it downloaded: cameras, hazards, the offline store's fixed cameras. */
    static final int CAMS = 0, HAZ = 1, FIXED = 2;
    /**
     * What a download asks for: everything (the cameras and the hazards shown), what comes and goes (mobile cameras
     * and every hazard but long-term roadworks -- jams, accidents, closures, traffic messages ...), or the offline
     * store's fixed cameras. Cameras and hazards go in one request: one answer, one tree of grouped boxes.
     */
    static final int F_ALL = 10, F_LIVE = 11, F_FIXED = 12;

    static final double TILE = 0.25;
    /** The live refresh's grid: 1/16 of a square, about 1.7 x 1.1 km. */
    static final double CELL = TILE / 16;
    private static final int MAX_PINS = 2500, MAX_ROUTE_PINS = 400, MAX_HAZARD_PINS = 1500, MAX_TILES_KEPT = 800, MAX_VIEW_TILES = 64;
    /** Requests in 5 minutes: all of them; whole squares leave the last 35 to what is near (live), the offline download 60. */
    private static final int TILES_HEADROOM = 35, OFFLINE_HEADROOM = 60;
    /**
     * The far part of the route and the other routes offered leave the last 25 to what is urgent -- the next 15 km, the
     * map's box, around you: they never use up the limit so the stretch just ahead has to wait (the card said
     * "Limit, weiter in 7 min" while navigating).
     */
    private static final int ROUTE_HEADROOM = 25;
    private static final long BUDGET_WINDOW = 5 * 60_000L;
    /** Not final: the tests ask faster and without a limit. */
    private static int BUDGET = 160;
    private static long GAP_MS = 1500;
    static final float MIN_LOAD_ZOOM = 8f;
    /** From this zoom (a city, a bit more) the box the map shows is asked for itself, first, then the squares around. */
    static final float LIVE_ZOOM = 11f;
    private static final long PLACE_KEEP = 30 * 60_000L, ROUTE_KEEP = 3 * 3600_000L, ROUTE_REFETCH = 30 * 60_000L;
    private static final long FIXED_KEEP = 30L * 24 * 3600_000L;
    static final long VIEW_KEEP = 30 * 60_000L;
    /** A camera or hazard this close to the route counts as on it (a closure: when the route drives along it). */
    private static final double ROUTE_MATCH_M = 50;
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
        /** A jam's delay in seconds and its length in km (Blitzer.de's traffic data); 0 when not given. */
        int delay;
        double km;
        /**
         * When a traffic message or a closure applies: from, until (ms, 0: not said), and a daily window in minutes
         * after midnight (-1: none). Shown only then (Blitzer.de's app does the same).
         */
        long from, until;
        long dayFrom = -1, dayUntil = -1;
        /** When it was last confirmed (ms, 0: not said), how often it was, Blitzer.de's description (fixed cameras). */
        long confirmedAt;
        int confirmations;
        String desc = "";
        /** A traffic message's symbol, worked out once from its words. */
        String symbol;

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
    /** When each square was last downloaded whole (System.currentTimeMillis()). */
    private static final Map<Long, Long> FETCHED = new ConcurrentHashMap<>();
    /** Squares already looked for on the phone (the offline store, what was kept from the live downloads). */
    private static final Set<Long> RESTORED = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /** Squares to look for on the phone, on the network thread before it asks the server. */
    private static final Set<Long> RESTORE = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /** Squares whose download changed since they were written to the phone: kind * 2^60 + square. */
    private static final Set<Long> DIRTY = Collections.newSetFromMap(new ConcurrentHashMap<>());
    static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService NET = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-blitzer");
        t.setDaemon(true);
        return t;
    });
    /**
     * A new route (another one tapped, a navigation's answer) matched against what is loaded on a thread of its own: on
     * the network thread it waited behind the whole queue of downloads, and the card counted the old route for seconds.
     */
    private static final ExecutorService ROUTE_WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-route");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean budgetPause, cleaned;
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
    /** Every route offered (the first is ROUTE), for the warnings: which of them you are on decides. */
    static volatile List<Route> ROUTES = Collections.emptyList();
    /** Whether the routes came while navigating: then the first is the one navigated (a reroute, a route check). */
    static volatile boolean routesNavigated;

    /** The route you are on, as far as the warnings can tell (the first offered before that). */
    static Route route() {
        Route mine = BlitzerWarn.currentRoute();
        List<Route> all = ROUTES;
        if (mine != null && all.contains(mine)) return mine;
        return ROUTE;
    }

    // ---- the log, for "Share the log" ----------------------------------------------------------------

    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    private static long lastLoadedLog;

    /** Cameras and hazards kept in memory now (for the log). */
    static int storedCount() {
        int n = 0;
        for (List<Cam> l : TILES.values()) n += l.size();
        for (List<Cam> l : HTILES.values()) n += l.size();
        return n;
    }

    static void log(String line) {
        android.util.Log.i("Blitzer", "blitzer.de: " + line);
        synchronized (LOG) {
            LOG_TIME.setTimeZone(java.util.TimeZone.getDefault());   // after a trip into another time zone: its clock
            LOG.addLast(LOG_TIME.format(new Date()) + " " + line);
            while (LOG.size() > 300) LOG.pollFirst();
        }
    }

    /**
     * Into the log: what Maps' threads are doing now -- every thread not idle (not parked in a pool, a looper or a
     * queue), with its top frames. For a route that never comes: who waits on whom.
     */
    static void dumpThreads() {
        try {
            int shown = 0, idle = 0;
            for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                Thread th = e.getKey();
                StackTraceElement[] st = e.getValue();
                if (st.length == 0) continue;
                boolean main = th == Looper.getMainLooper().getThread();
                if (!main && th.getState() != Thread.State.BLOCKED && th.getState() != Thread.State.RUNNABLE && idleStack(st)) {
                    idle++;
                    continue;
                }
                if (!main && th.getState() == Thread.State.RUNNABLE && idleStack(st)) {
                    idle++;
                    continue;
                }
                StringBuilder b = new StringBuilder("  ").append(th.getName()).append(' ').append(th.getState()).append(": ");
                for (int i = 0; i < Math.min(9, st.length); i++) {
                    if (i > 0) b.append(" < ");
                    b.append(st[i].getClassName()).append('.').append(st[i].getMethodName());
                    if (st[i].getLineNumber() > 0) b.append(':').append(st[i].getLineNumber());
                }
                log(b.toString());
                if (++shown >= 30) break;
            }
            log("  (" + idle + " threads idle)");
        } catch (Throwable t) {
            log("threads: " + t);
        }
    }

    /** A stack waiting for work: parked in a pool, a looper, a queue or a socket's accept -- nothing stuck. */
    private static boolean idleStack(StackTraceElement[] st) {
        for (int i = 0; i < Math.min(st.length, 14); i++) {
            String f = st[i].getClassName() + "." + st[i].getMethodName();
            if (f.endsWith("MessageQueue.nativePollOnce") || f.endsWith("ThreadPoolExecutor.getTask")
                    || f.endsWith("LinkedBlockingQueue.take") || f.endsWith("LinkedBlockingQueue.poll")
                    || f.endsWith("SynchronousQueue.poll") || f.endsWith("SynchronousQueue.take")
                    || f.endsWith("DelayedWorkQueue.take") || f.endsWith("ForkJoinPool.awaitWork")
                    || f.endsWith("ForkJoinPool.runWorker") && i > 2 || f.endsWith("ReferenceQueue.remove")
                    || f.endsWith("Daemons$Daemon.run") || f.endsWith("Binder.joinThreadPool")
                    || f.startsWith("dalvik.system.VMRuntime") || f.endsWith("Object.wait") && i == 0 && st.length < 6) return true;
        }
        return false;
    }

    /** One formatter for the log's times (used under LOG's lock only). */
    private static final SimpleDateFormat LOG_TIME = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);

    static String logText() {
        StringBuilder b = new StringBuilder("Blitzer.de\n").append(status()).append("\n\n");
        synchronized (LOG) {
            for (String l : LOG) b.append(l).append('\n');
        }
        return b.toString();
    }

    // ---- what to load ---------------------------------------------------------------------------

    /** Whether every square along the chosen route was downloaded, so its cameras and hazards are all known. */
    static boolean routeLoaded() {
        if (ROUTE == null) return false;
        long now = System.currentTimeMillis();
        for (long k : routeTiles) if (!fresh(FETCHED, k, now, ROUTE_REFETCH)) return false;
        return true;
    }

    /** Whether route [i] offered (0: the one shown) is downloaded along all of it; several routes: each its own squares. */
    static boolean routeLoaded(int i) {
        List<Set<Long>> alt = alternativeTiles;
        if (alt == null || alt.size() < 2 || i >= alt.size()) return i == 0 ? routeLoaded() : true;
        long now = System.currentTimeMillis();
        for (long k : alt.get(i)) if (!fresh(FETCHED, k, now, ROUTE_REFETCH)) return false;
        return true;
    }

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

    /** Whether the map looks somewhere not loaded, too far out to load by itself: the button then offers 🔍. */
    static boolean searchable() {
        View v = view;
        if (!ON || v == null || SystemClock.uptimeMillis() - v.at > VIEW_KEEP) return false;
        if (FOLLOW && v.zoom >= MIN_LOAD_ZOOM) return false;   // it loads by itself
        return !fresh(FETCHED, tile(v.lat, v.lng), System.currentTimeMillis(), TTL);
    }

    /** From Steer.response: Google's driving routes, the first the one shown; each lat, lng, lat, lng, ... */
    static void routes(List<double[]> drives) {
        if (!ON || drives == null || drives.isEmpty() || drives.get(0).length < 4) return;
        Trace.event("route from Maps: " + drives.size() + " route(s), navigating " + Gps.navigatingNow());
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
        Map<double[], double[]> cums = new IdentityHashMap<>();
        for (double[] d : drives) cums.put(d, cumulative(d));
        CUMS = cums;
        routesNavigated = Gps.navigatingNow();
        routeLine = drives.get(0);
        alternatives = drives.size() > 1 ? new ArrayList<>(drives) : Collections.emptyList();
        alternativeTiles = altTiles;
        alternativeCounts = null;
        routeTiles = new ArrayList<>(keys);
        routeAt = System.currentTimeMillis();
        ROUTE_WORK.execute(() -> {
            rematchRoute();
            BlitzerBanner.routeChanged();   // the card counts the new route at once
        });
        lastPump = 0;   // the new route's stretches are asked for now
        pump();
    }

    /**
     * Whether the last route is still yours: while navigating, or for 10 minutes after Maps last planned it (a route
     * looked at and left, or a navigation whose end was not seen, stops warning "on your route").
     */
    static boolean routeLive() {
        long age = System.currentTimeMillis() - routeAt;
        if (age >= ROUTE_KEEP) return false;
        if (Gps.navigatingNow()) return true;
        // With the directions screen and navigation known (the patch's hooks in): a route is yours only while you look
        // at it or drive it -- one looked at and left, or worked out ahead for a place, is none (no closure on the card).
        if (Hooks.has("directions") && Hooks.has("navigation")) return Steer.directionsOpen();
        return age < 10 * 60_000L;
    }

    /**
     * How long it takes to get [metres] ahead, roughly: 60 km/h for the first 20 km, 90 km/h after that -- for a
     * closure or a traffic message that applies only at certain times (does it, once you are there?).
     */
    static long etaMs(double metres) {
        double m = Math.max(0, metres), far = Math.max(0, m - 20_000), near = m - far;
        return Math.round((near / 16.7 + far / 25.0) * 1000);
    }

    /** Whether [cam] applies when you get there, [metresAhead] ahead (Blitzer.de's times; what says none, always). */
    static boolean appliesWhenThere(Cam cam, double metresAhead) {
        return BlitzerText.applies(cam.from, cam.until, cam.dayFrom, cam.dayUntil, System.currentTimeMillis() + etaMs(metresAhead));
    }

    /** A kind shown on the map (its time aside: whether it applies is asked apart). */
    static boolean shownKind(Cam cam) {
        if (cam.hazard()) return (HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam);
        return shown(cam);
    }

    /**
     * Navigation ended: its route goes (no more "on your route" warnings, no route pins, no closure lines along it),
     * and the card closes.
     */
    static void routeEnded() {
        Trace.event("route cleared (navigation ended)");
        routeAt = 0;
        routeLine = null;
        alternatives = Collections.emptyList();
        alternativeCounts = null;
        ROUTE_WORK.execute(BlitzerDe::rematchRoute);
        BlitzerWarn.clear();
        redraw();
    }

    /** The squares within about 1 km of [line], in its order, at most [max]. */
    private static void corridor(Set<Long> keys, double[] line, int max) {
        double pLat = line[0], pLng = line[1];
        for (int i = 0; i + 1 < line.length && keys.size() < max; i += 2) {
            double lat = line[i], lng = line[i + 1];
            // A long straight stretch can skip a square (or cut a corner of one): fill the gap in steps of 0.02 degrees,
            // so that every point of the line lies in a square of the corridor -- what the card's "Route frei" goes by.
            int steps = (int) Math.ceil(Math.max(Math.abs(lat - pLat), Math.abs(lng - pLng)) / 0.02);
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

    private static long lastPump;
    private static boolean pumpQueued;
    /** Metres along each of the routes offered, worked out once per answer. */
    private static volatile Map<double[], double[]> CUMS = new IdentityHashMap<>();

    private static double[] cumOf(double[] line) {
        double[] c = CUMS.get(line);
        return c != null ? c : cumulative(line);
    }

    /**
     * Works out what is wanted and not fresh, the most urgent first, for the network thread:
     *  1. the box the map shows (from a city's zoom in): everything once, then what comes and goes every minute;
     *  2. around you, the same;
     *  3. the route: the next 15 km every minute while navigating (every 3 minutes before), the rest of every
     *     route offered up to 150 km every 10 minutes -- mobile cameras, jams, closures, traffic messages;
     *  4. whole squares, everything, as often as the refresh interval: the map's, yours, the place opened's, the
     *     route's (its far part every half hour);
     *  5. one box of the offline download, when nothing else waits.
     * What the phone kept of a square shows first, until the server answers.
     */
    private static void pumpNow() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(BlitzerDe::pump);
            return;
        }
        if (!ON) return;
        long up = SystemClock.uptimeMillis();
        if (up - lastPump < 1000) {
            // A GPS fix every second, the map moving: working it out once a second is plenty.
            if (!pumpQueued) {
                pumpQueued = true;
                MAIN.postDelayed(() -> {
                    pumpQueued = false;
                    pump();
                }, 1000 - (up - lastPump));
            }
            return;
        }
        lastPump = up;
        long now = System.currentTimeMillis();
        List<Job> add = new ArrayList<>();
        View v = currentView();
        boolean nav = Gps.navigatingNow();
        boolean idle = SAVER && !BlitzerWarn.moving() && !nav;
        // 1. The box the map shows (a bit more, for the edges and tilt).
        double[] viewBox = null;
        if (v != null && v.zoom >= LIVE_ZOOM) {
            double hs = v.latSpan * 0.6, hw = v.lngSpan * 0.6;
            viewBox = new double[]{v.lat - hs, v.lng - hw, v.lat + hs, v.lng + hw};
            dropViews(viewBox);
            boxJob(add, K_VIEW, P_VIEW, viewBox, LIVE_MS, false, 4);
        }
        // 2. Around you, about 2 km each way (standing still with the data saver: not again).
        if (!Double.isNaN(gpsLat) && !idle) {
            double dLat = 0.02, dLng = 0.02 / Math.max(0.3, Math.cos(Math.toRadians(gpsLat)));
            boxJob(add, K_GPS, P_GPS, new double[]{gpsLat - dLat, gpsLng - dLng, gpsLat + dLat, gpsLng + dLng}, LIVE_MS, false, 4);
        }
        // 3. The route.
        boolean routeOn = now - routeAt < ROUTE_KEEP;
        if (routeOn && LIVE) routeJobs(add, nav);
        // 3b. The drive mode's way ahead (no route): what comes and goes along it, every minute.
        double[] driveLine = Drive.line();
        if (LIVE && driveLine != null && driveLine.length >= 4 && !(routeOn && nav)) {
            for (double[] box : routeBoxes(driveLine, cumulative(driveLine), 0, 12_000, 3_000)) {
                boxJob(add, K_AHEAD, P_AHEAD, box, LIVE_MS, true, 3);
            }
        }
        // 4. Whole squares.
        LinkedHashSet<Long> want = new LinkedHashSet<>();
        if (FOLLOW && v != null && v.zoom >= MIN_LOAD_ZOOM) viewTiles(want, v);
        Set<Long> mine = new LinkedHashSet<>();
        if (!Double.isNaN(gpsLat)) ring(mine, gpsLat, gpsLng, Math.max(1, Gps.RING));
        want.addAll(mine);
        if (!Double.isNaN(placeLat) && now - placeAt < PLACE_KEEP) ring(want, placeLat, placeLng, 1);
        if (!Double.isNaN(searchLat) && now - searchAt < PLACE_KEEP) ring(want, searchLat, searchLng, searchRing);
        Set<Long> blocks = new HashSet<>();
        for (long key : want) {
            if (!RESTORED.contains(key)) RESTORE.add(key);
            blocks.add(block(key));
            boolean still = idle && mine.contains(key) && FETCHED.containsKey(key);
            if (!still && !fresh(FETCHED, key, now, TTL)) tileJob(add, key, P_TILES);
        }
        if (routeOn) {
            Set<Long> ahead = routeAhead();
            for (long key : routeTiles) {
                if (!RESTORED.contains(key)) RESTORE.add(key);
                blocks.add(block(key));
                if (!fresh(FETCHED, key, now, ahead.contains(key) ? TTL : ROUTE_REFETCH)) tileJob(add, key, P_ROUTE_TILES);
            }
        }
        dropTiles(blocks);
        enqueue(add);
        // 5. The offline download, when nothing else waits.
        if (add.isEmpty() && now >= offlineNotBefore && idleQueue()) offlineJob();
        kick();
    }

    /** The route's next 15 km often, the rest of it and of the other routes offered now and then (all: what comes and goes). */
    private static void routeJobs(List<Job> add, boolean nav) {
        Route r = route();
        double[] line = r != null ? r.line : routeLine;
        if (line == null || line.length < 4) return;
        double[] cum = r != null ? r.cum : cumOf(line);
        double at = r != null ? Math.max(0, BlitzerWarn.progressOn(r)) : 0;
        for (double[] box : routeBoxes(line, cum, at, at + 15_000, 3_000)) {
            boxJob(add, K_AHEAD, P_AHEAD, box, nav ? LIVE_MS : 3 * LIVE_MS, true, 3);
        }
        List<double[]> lines = new ArrayList<>();
        lines.add(line);
        for (double[] alt : alternatives) if (alt != line) lines.add(alt);
        for (double[] l : lines) {
            double[] c = l == line ? cum : cumOf(l);
            for (double[] box : routeBoxes(l, c, l == line ? at + 15_000 : 0, 150_000, 5_000)) {
                boxJob(add, K_ROUTE, P_ROUTE, box, 10 * LIVE_MS, true, 3);
            }
        }
    }

    /** Metres from the start of [line] to each of its points. */
    static double[] cumulative(double[] line) {
        double[] cum = new double[line.length / 2];
        for (int i = 2; i + 1 < line.length; i += 2) cum[i / 2] = cum[i / 2 - 1] + metres(line[i - 2], line[i - 1], line[i], line[i + 1]);
        return cum;
    }

    /** Boxes (s, w, n, e) around the stretch of [line] from [from] to [to] metres along it, one per [chunk] metres, about 300 m around. */
    static List<double[]> routeBoxes(double[] line, double[] cum, double from, double to, double chunk) {
        List<double[]> out = new ArrayList<>();
        int n = line.length / 2;
        if (n < 2 || cum.length < n || from >= cum[n - 1]) return out;
        int i = 0;
        while (i + 1 < n && cum[i + 1] < from) i++;
        double s = 90, w = 180, nn = -90, e = -180, startAt = cum[i];
        for (; i < n; i++) {
            double lat = line[2 * i], lng = line[2 * i + 1];
            s = Math.min(s, lat); nn = Math.max(nn, lat);
            w = Math.min(w, lng); e = Math.max(e, lng);
            boolean last = i + 1 >= n || cum[i] >= to;
            if (cum[i] - startAt >= chunk || last) {
                double padLat = 0.003, padLng = 0.003 / Math.max(0.3, Math.cos(Math.toRadians(lat)));
                out.add(new double[]{s - padLat, w - padLng, nn + padLat, e + padLng});
                if (last) break;
                // The next box starts where this one ends.
                s = nn = lat;
                w = e = lng;
                startAt = cum[i];
            }
        }
        return out;
    }

    /**
     * A download of [box] when any of it is not fresh: everything when older than the refresh interval (unless only
     * what comes and goes is wanted, [liveOnly]), else what comes and goes when older than [liveMs]. Only the part not
     * fresh is asked for, in whole cells of the live grid.
     */
    private static void boxJob(List<Job> add, int kind, int prio, double[] box, long liveMs, boolean liveOnly, int maxDepth) {
        long now = System.currentTimeMillis();
        int family = F_ALL;
        double[] stale = liveOnly ? null : staleCells(box, true, TTL, now);
        if (stale == null) {
            if (!LIVE) return;
            family = F_LIVE;
            stale = staleCells(box, false, liveMs, now);
        }
        if (stale == null) return;
        markPending(stale, family, now + 180_000L);
        add.add(new Job(family, prio, kind, stale, maxDepth, -1));
    }

    /** The 2 x 2 squares of [key], everything, unless they are on their way already. */
    private static void tileJob(List<Job> add, long key, int prio) {
        long b = block(key);
        if (!QUEUED_BLOCKS.add(b)) return;
        long ty0 = (b >>> 32) * 2, tx0 = (b & 0xffffffffL) * 2;
        double s = ty0 * TILE - 90, w = tx0 * TILE - 180;
        add.add(new Job(F_ALL, prio, K_TILES, new double[]{s, w, s + 2 * TILE, w + 2 * TILE}, 5, b));
    }

    /** The route's next 16 squares from the one you are in (from its start while you are not on it). */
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

    private static boolean fresh(Map<Long, Long> fetched, long key, long now, long ttl) {
        Long at = fetched.get(key);
        if (at != null && fetched == FETCHED) {
            Long wanted = TILE_WANTED.get(key);
            if (wanted != null && at <= wanted) return false;   // the refresh button: wanted again
        }
        return at != null && now - at < ttl;
    }

    static long tile(double lat, double lng) {
        long ty = (long) Math.floor((lat + 90) / TILE), tx = (long) Math.floor((lng + 180) / TILE);
        return ty << 32 | tx;
    }

    private static long block(long key) {
        return ((key >>> 32) >> 1) << 32 | ((key & 0xffffffffL) >> 1);
    }

    private static long[] blockTiles(long b) {
        long ty0 = (b >>> 32) * 2, tx0 = (b & 0xffffffffL) * 2;
        return new long[]{ty0 << 32 | tx0, ty0 << 32 | (tx0 + 1), (ty0 + 1) << 32 | tx0, (ty0 + 1) << 32 | (tx0 + 1)};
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

    // ---- the live grid: how fresh each cell is ------------------------------------------------------

    /**
     * Per cell: {everything answered at, what comes and goes answered at, everything on its way until, the rest on
     * its way until, what comes and goes wanted again from (a tap on the button)}.
     */
    private static final Map<Long, long[]> CELLS = new ConcurrentHashMap<>();
    /**
     * Per cell: when everything there, and what comes and goes, was last downloaded whole -- by a download that covered
     * the cell entirely and got every point of it (Blitzer.de grouped none it could not open up). The card's freshness
     * line goes by these alone.
     */
    private static final Map<Long, Long> WHOLE_ALL = new ConcurrentHashMap<>(), WHOLE_LIVE = new ConcurrentHashMap<>();
    /**
     * Per cell: when it was last answered with Blitzer.de's groups still in it (a very busy spot, at the deepest level
     * asked). Newer than its whole download, the cell was refreshed all the same: the freshness line goes by this time
     * then (counted as "in groups") -- not by a whole download of half an hour ago, as if the refresh had not happened.
     */
    private static final Map<Long, Long> PART_ALL = new ConcurrentHashMap<>(), PART_LIVE = new ConcurrentHashMap<>();
    /**
     * Per cell / per square: everything there wanted again from this time on (the refresh button): until answered
     * after it, the cell is not fresh -- not even by its square's download, which may be minutes old.
     */
    private static final Map<Long, Long> ALL_WANTED = new ConcurrentHashMap<>(), TILE_WANTED = new ConcurrentHashMap<>();

    /** A download done ([j] answered in full): its cells marked whole, but those an answer left groups in. */
    private static void markWhole(Job j) {
        if ((j.family != F_ALL && j.family != F_LIVE) || j.collect != null || j.firstAnswerAt == 0) return;
        double[] r = j.box;
        long y0 = (long) Math.floor((r[0] + 90) / CELL + 1e-9), y1 = (long) Math.floor((r[2] + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((r[1] + 180) / CELL + 1e-9), x1 = (long) Math.floor((r[3] + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 20_000) return;
        if (WHOLE_ALL.size() + WHOLE_LIVE.size() + PART_ALL.size() + PART_LIVE.size() > 200_000) {
            WHOLE_ALL.clear();
            WHOLE_LIVE.clear();
            PART_ALL.clear();
            PART_LIVE.clear();
        }
        long at = j.firstAnswerAt;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                // Only cells the download covered entirely.
                double s = y * CELL - 90, w = x * CELL - 180;
                if (s < r[0] - 1e-9 || w < r[1] - 1e-9 || s + CELL > r[2] + 1e-9 || w + CELL > r[3] + 1e-9) continue;
                long key = cellKey(y, x);
                if (j.partCells.contains(key)) {
                    PART_LIVE.merge(key, at, Math::max);
                    if (j.family == F_ALL) PART_ALL.merge(key, at, Math::max);
                    continue;
                }
                WHOLE_LIVE.merge(key, at, Math::max);
                if (j.family == F_ALL) WHOLE_ALL.merge(key, at, Math::max);
            }
        }
    }

    /** The cells [r] (an answer's box with groups left in it) touches: not whole in this download. */
    private static void markPart(Job j, double[] r) {
        long y0 = (long) Math.floor((r[0] + 90) / CELL), y1 = (long) Math.floor((r[2] + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((r[1] + 180) / CELL), x1 = (long) Math.floor((r[3] + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 20_000) return;
        for (long y = y0; y <= y1; y++) for (long x = x0; x <= x1; x++) j.partCells.add(cellKey(y, x));
    }

    private static long cellKey(long cy, long cx) {
        return cy << 32 | (cx & 0xffffffffL);
    }

    /** Whether a cell is fresh: everything within [ms] ([all]), else what comes and goes within [ms]; or on its way. */
    private static boolean cellFresh(long cy, long cx, boolean all, long ms, long now) {
        long[] c = CELLS.get(cellKey(cy, cx));
        Long tileAt = FETCHED.get((cy >> 4) << 32 | (cx >> 4));   // its square downloaded whole
        Long allWanted = ALL_WANTED.get(cellKey(cy, cx));
        long wantedAll = allWanted == null ? 0 : allWanted;
        long wanted = Math.max(wantedAll, c == null || all ? 0 : c[4]);
        if (tileAt != null && now - tileAt < ms && tileAt > wanted) return true;
        if (c == null) return false;
        if (all) return (now - c[0] < ms && c[0] > wantedAll) || c[2] > now;
        long at = Math.max(c[0], c[1]);
        return (now - at < ms && at > wanted) || c[2] > now || c[3] > now;
    }

    /** The cells [box] touches that are not fresh, as one box of whole cells; null when all are fresh. */
    private static double[] staleCells(double[] box, boolean all, long ms, long now) {
        long y0 = (long) Math.floor((box[0] + 90) / CELL), y1 = (long) Math.floor((box[2] + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((box[1] + 180) / CELL), x1 = (long) Math.floor((box[3] + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 6_000) return null;
        long sy = Long.MAX_VALUE, ny = Long.MIN_VALUE, wx = Long.MAX_VALUE, ex = Long.MIN_VALUE;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                if (cellFresh(y, x, all, ms, now)) continue;
                sy = Math.min(sy, y); ny = Math.max(ny, y);
                wx = Math.min(wx, x); ex = Math.max(ex, x);
            }
        }
        if (sy > ny) return null;
        return new double[]{sy * CELL - 90, wx * CELL - 180, (ny + 1) * CELL - 90, (ex + 1) * CELL - 180};
    }

    /** The cells whose middle lies in [r]: answered now ([family] F_ALL: everything). */
    private static void markCells(double[] r, int family, long now) {
        long y0 = (long) Math.ceil((r[0] + 90) / CELL - 0.5), y1 = (long) Math.floor((r[2] + 90) / CELL - 0.5);
        long x0 = (long) Math.ceil((r[1] + 180) / CELL - 0.5), x1 = (long) Math.floor((r[3] + 180) / CELL - 0.5);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 20_000) return;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                long[] c = CELLS.get(cellKey(y, x));
                if (c == null) CELLS.put(cellKey(y, x), c = new long[5]);
                c[1] = now;
                c[3] = 0;
                if (family == F_ALL) {
                    c[0] = now;
                    c[2] = 0;
                }
            }
        }
    }

    /** The cells of [box] (whole cells) on their way until [until] (0: no longer). */
    private static void markPending(double[] box, int family, long until) {
        long y0 = (long) Math.floor((box[0] + 90) / CELL + 1e-9), y1 = (long) Math.floor((box[2] + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((box[1] + 180) / CELL + 1e-9), x1 = (long) Math.floor((box[3] + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 20_000) return;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                long[] c = CELLS.get(cellKey(y, x));
                if (c == null) {
                    if (until == 0) continue;
                    CELLS.put(cellKey(y, x), c = new long[5]);
                }
                c[family == F_ALL ? 2 : 3] = until;
            }
        }
    }

    /** When the cells of [box] were last answered whole (the oldest of them); 0 when one never was. */
    private static long freshAt(double[] box) {
        long y0 = (long) Math.floor((box[0] + 90) / CELL), y1 = (long) Math.floor((box[2] + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((box[1] + 180) / CELL), x1 = (long) Math.floor((box[3] + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 6_000) return 0;
        long oldest = Long.MAX_VALUE;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                long[] c = CELLS.get(cellKey(y, x));
                Long tileAt = FETCHED.get((y >> 4) << 32 | (x >> 4));
                long at = Math.max(c == null ? 0 : Math.max(c[0], c[1]), tileAt == null ? 0 : tileAt);
                oldest = Math.min(oldest, at);
            }
        }
        return oldest == Long.MAX_VALUE ? 0 : oldest;
    }

    // ---- downloading: one queue, the most urgent first ---------------------------------------------

    /** What a download is for, and how urgent it is (lower first). */
    private static final int K_VIEW = 0, K_GPS = 1, K_AHEAD = 2, K_STEER = 3, K_ROUTE = 4, K_TILES = 5, K_OFFLINE = 6;
    private static final int P_VIEW = 0, P_GPS = 1, P_AHEAD = 2, P_STEER = 2, P_ROUTE = 3, P_TILES = 4, P_ROUTE_TILES = 5, P_OFFLINE = 9;

    /** One download: a box and what of it; done when every grouped quarter it led to is answered too. */
    private static final class Job {
        final int family, prio, kind, maxDepth;
        final double[] box;
        /** Its 2 x 2 squares (K_TILES, K_STEER), marked downloaded whole when done; -1 for none. */
        final long block;
        /** Boxes asked or to ask, not answered yet (QUEUE's lock). */
        int open;
        boolean dropped;
        /** The offline download: the points collected, stored when done; null: merged as they come. */
        List<Cam> collect;
        long offlineBox;
        java.util.concurrent.CountDownLatch latch;
        /** The cells an answer of it left with groups in (not whole), and when it was first answered. */
        final Set<Long> partCells = Collections.synchronizedSet(new HashSet<>());
        volatile long firstAnswerAt;

        Job(int family, int prio, int kind, double[] box, int maxDepth, long block) {
            this.family = family; this.prio = prio; this.kind = kind; this.box = box; this.maxDepth = maxDepth; this.block = block;
        }
    }

    private static final class Work {
        final Job job;
        final double s, w, n, e;
        final int depth;
        final long seq;

        Work(Job job, double s, double w, double n, double e, int depth) {
            this.job = job; this.s = s; this.w = w; this.n = n; this.e = e; this.depth = depth;
            this.seq = SEQ.incrementAndGet();
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong SEQ = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.PriorityQueue<Work> QUEUE = new java.util.PriorityQueue<>(64,
            (a, b) -> a.job.prio != b.job.prio ? Integer.compare(a.job.prio, b.job.prio) : Long.compare(a.seq, b.seq));
    /** The jobs not done yet (QUEUE's lock). */
    private static final List<Job> JOBS = new ArrayList<>();
    /** Blocks of squares queued (K_TILES). */
    private static final Set<Long> QUEUED_BLOCKS = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static boolean draining;   // QUEUE's lock

    private static void enqueue(List<Job> add) {
        if (add.isEmpty()) return;
        synchronized (QUEUE) {
            for (Job j : add) {
                j.open = 1;
                JOBS.add(j);
                QUEUE.add(new Work(j, j.box[0], j.box[1], j.box[2], j.box[3], 0));
            }
        }
        BlitzerBanner.dataChanged();   // "lädt …"
    }

    /** Boxes of the map's view no longer in view are not asked for any more (the squares around come later anyway). */
    private static void dropViews(double[] viewBox) {
        List<Job> gone = new ArrayList<>();
        synchronized (QUEUE) {
            for (Job j : JOBS) {
                if (j.kind == K_VIEW && (j.box[2] < viewBox[0] || j.box[0] > viewBox[2] || j.box[3] < viewBox[1] || j.box[1] > viewBox[3])) gone.add(j);
            }
            for (Job j : gone) dropLocked(j);
        }
        for (Job j : gone) finish(j, false);
    }

    /** Squares no longer wanted (the map moved on) are not asked for any more. */
    private static void dropTiles(Set<Long> wantedBlocks) {
        List<Job> gone = new ArrayList<>();
        synchronized (QUEUE) {
            for (Job j : JOBS) if (j.kind == K_TILES && !wantedBlocks.contains(j.block)) gone.add(j);
            for (Job j : gone) dropLocked(j);
        }
        for (Job j : gone) finish(j, false);
    }

    private static void dropLocked(Job j) {
        if (j.dropped) return;
        j.dropped = true;
        JOBS.remove(j);
        QUEUE.removeIf(wk -> wk.job == j);
    }

    /** Everything queued goes (the server did not answer): it is worked out again once it does. */
    private static void dropAll() {
        List<Job> gone;
        synchronized (QUEUE) {
            gone = new ArrayList<>(JOBS);
            for (Job j : gone) dropLocked(j);
            QUEUE.clear();
        }
        for (Job j : gone) finish(j, false);
    }

    private static boolean idleQueue() {
        synchronized (QUEUE) {
            return JOBS.isEmpty();
        }
    }

    /** Downloads waiting for the map's view, around you or the route just ahead: "lädt …" on the button. */
    static boolean loadingNear() {
        synchronized (QUEUE) {
            for (Job j : JOBS) if (j.kind <= K_AHEAD) return true;
        }
        return false;
    }

    /** Whether a download of what is near (the view, around you, ahead) touching [r] is on its way. */
    private static boolean loadingIn(double[] r) {
        synchronized (QUEUE) {
            for (Job j : JOBS) {
                if (j.kind > K_AHEAD || j.dropped || j.box == null) continue;
                double[] b = j.box;
                if (b[0] < r[2] && b[2] > r[0] && b[1] < r[3] && b[3] > r[1]) return true;
            }
        }
        return false;
    }

    static int queued() {
        synchronized (QUEUE) {
            return QUEUE.size();
        }
    }

    /** Starts the network thread on the queue, unless it runs or has to wait. */
    private static void kick() {
        synchronized (QUEUE) {
            if (draining || !workWaiting()) return;
            draining = true;
        }
        NET.execute(BlitzerDe::drain);
    }

    /**
     * Whether the network thread has something to do now (QUEUE's lock): squares to look for on the phone, or a
     * request that may go -- not during a pause, and the offline download not before its time (it is last in the
     * queue, so nothing else waits behind it).
     */
    private static boolean workWaiting() {
        if (!RESTORE.isEmpty() && App.context() != null) return true;
        Work head = QUEUE.peek();
        return head != null && System.currentTimeMillis() >= retryAt && !held(head.job);
    }

    /** Whole squares and the offline download, held back while the budget is kept for what is near. */
    private static volatile long tilesNotBefore, routeNotBefore;

    private static boolean held(Job j) {
        long now = System.currentTimeMillis();
        if (j.family == F_FIXED) return now < offlineNotBefore;
        if (j.prio == P_ROUTE) return now < routeNotBefore;
        return j.prio >= P_TILES && now < tilesNotBefore;
    }

    /**
     * The network thread: what the phone kept first, then the queue, one request at a time, at least 1.5 s apart
     * and at most 160 in 5 minutes (40 of them kept for the live data while the offline download runs). Each answer
     * goes on the map at once.
     */
    private static void drain() {
        Context c = App.context();
        int answered = 0;
        try {
            restorePending(c);
            while (ON && System.currentTimeMillis() >= retryAt) {
                Work wk;
                synchronized (QUEUE) {
                    wk = QUEUE.poll();
                }
                if (wk == null) break;
                if (wk.job.dropped) continue;
                if (held(wk.job)) {
                    // Only held-back work is left (the queue is in order of urgency).
                    synchronized (QUEUE) {
                        QUEUE.add(wk);
                    }
                    break;
                }
                long wait = budgetWait(wk.job);
                if (wait > 0) {
                    synchronized (QUEUE) {
                        QUEUE.add(wk);
                    }
                    if (wk.job.family == F_FIXED) {
                        offlineNotBefore = System.currentTimeMillis() + wait;
                    } else if (wk.job.prio >= P_TILES) {
                        tilesNotBefore = System.currentTimeMillis() + wait;   // what is near may still ask
                    } else if (wk.job.prio == P_ROUTE) {
                        routeNotBefore = System.currentTimeMillis() + wait;   // the stretch ahead may still ask
                    } else {
                        budgetPause = true;
                        retryAt = System.currentTimeMillis() + wait;
                        log("pausing for the request limit, " + wait / 1000 + " s");
                    }
                    MAIN.postDelayed(BlitzerDe::pump, wait + 1000);
                    break;
                }
                Set<Long> touched = new HashSet<>();
                try {
                    asking = wk.job.family == F_FIXED ? "www.blitzer.de (offline)" : "www.blitzer.de";
                    answer(wk, touched);
                    lastSuccess = System.currentTimeMillis();
                    failures = 0;
                    lastError = null;
                    budgetPause = false;
                } catch (Wait w) {
                    synchronized (QUEUE) {
                        QUEUE.add(wk);
                    }
                    budgetPause = w.ours;
                    if (!w.ours) lastError = "HTTP 429, " + t("zu viele Anfragen", "too many requests");
                    retryAt = System.currentTimeMillis() + w.waitMs;
                    log((w.ours ? "pausing for the request limit, " : "HTTP 429, waiting ") + w.waitMs / 1000 + " s");
                    MAIN.postDelayed(BlitzerDe::pump, w.waitMs + 1000);
                    break;
                } catch (Throwable t) {
                    // Each request was tried three times already (answer): the network is gone for a moment (a tunnel,
                    // a dead spot). Soon again -- 5 s, 10, 20, 40, 1 min, 2, 3, at most 5 -- and at once when Android
                    // says the network is back (watchNetwork). The box asked comes first again; only after three
                    // failures in a row is the queue worked out anew.
                    failures = Math.min(failures + 1, BACKOFF_S.length);
                    long backoff = BACKOFF_S[failures - 1] * 1000L;
                    String why = t.getClass().getSimpleName() + ": " + t.getMessage();
                    lastError = why.length() > 200 ? why.substring(0, 200) + "..." : why;
                    log("failed: " + why + ", again in " + backoff / 1000 + " s");
                    retryAt = System.currentTimeMillis() + backoff;
                    if (failures >= 3) {
                        dropAll();
                        redraw();
                    } else {
                        synchronized (QUEUE) {
                            QUEUE.add(wk);
                        }
                        BlitzerBanner.dataChanged();
                    }
                    MAIN.postDelayed(BlitzerDe::pump, backoff + 500);
                    break;
                } finally {
                    asking = null;
                }
                answered++;
                long now = System.currentTimeMillis();
                if (answered == 1 || now - lastLoadedLog > 30_000L) {
                    lastLoadedLog = now;
                    log("loaded: " + storedCount() + " items kept, " + answered + " answers in this round");
                }
                done(wk.job);
                if (!touched.isEmpty()) {
                    rematchRoute(touched);
                    dataRedraw();
                } else {
                    BlitzerBanner.dataChanged();
                }
                if (answered % 20 == 0 && c != null) flushSaves(c);
            }
        } catch (Throwable t) {
            log("download: " + t);
        } finally {
            if (c != null) flushSaves(c);
            if (answered > 0) evict();
            boolean again;
            synchronized (QUEUE) {
                draining = false;
                again = workWaiting();
            }
            BlitzerBanner.dataChanged();
            if (again) kick();
            else MAIN.postDelayed(BlitzerDe::pump, 500);   // more may be wanted now (the offline download, say)
        }
    }

    /** A box answered (network thread): its job is done once every box it led to is. */
    private static void done(Job j) {
        boolean finished;
        synchronized (QUEUE) {
            if (j.dropped) return;
            finished = --j.open <= 0;
            if (finished) JOBS.remove(j);
        }
        if (finished) finish(j, true);
    }

    private static void finish(Job j, boolean answered) {
        try {
            if (answered) markWhole(j);
            if (j.block >= 0) {
                if (answered) {
                    long now = System.currentTimeMillis();
                    for (long key : blockTiles(j.block)) FETCHED.put(key, now);
                }
                if (j.kind == K_TILES) QUEUED_BLOCKS.remove(j.block);
            }
            if (!answered && j.kind != K_TILES && j.kind != K_STEER && j.kind != K_OFFLINE) markPending(j.box, j.family, 0);
            if (answered && j.collect != null) storeOffline(j);
        } catch (Throwable t) {
            log("job: " + t);
        } finally {
            if (j.latch != null) j.latch.countDown();
        }
    }

    private static void push(Job j, double[] q, int depth) {
        synchronized (QUEUE) {
            if (j.dropped) return;
            j.open++;
            QUEUE.add(new Work(j, q[0], q[1], q[2], q[3], depth));
        }
    }

    /** How long to wait before a request of [j] stays within its share of the budget; 0: none. */
    private static long budgetWait(Job j) {
        long now = System.currentTimeMillis();
        while (!SENT.isEmpty() && now - SENT.peekFirst() > BUDGET_WINDOW) SENT.pollFirst();
        int cap = j.family == F_FIXED ? BUDGET - OFFLINE_HEADROOM : j.prio >= P_TILES ? BUDGET - TILES_HEADROOM
                : j.prio == P_ROUTE ? BUDGET - ROUTE_HEADROOM : BUDGET;
        if (SENT.size() < cap) return 0;
        // Until enough of the window's requests are older than 5 minutes.
        Long[] sent = SENT.toArray(new Long[0]);
        return sent[SENT.size() - cap] + BUDGET_WINDOW - now + 1000;
    }

    /** For Steer, on its own thread: [jobs] downloaded before anything else, waiting up to [ms]. */
    private static void loadNow(List<Job> jobs, long ms) {
        if (jobs.isEmpty() || System.currentTimeMillis() < retryAt) return;
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(jobs.size());
        for (Job j : jobs) j.latch = latch;
        enqueue(jobs);
        kick();
        try {
            latch.await(ms, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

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

    /**
     * One box of a job (network thread): one request. Blitzer.de answers at most a few dozen points a box: where more
     * lie close together it sends one grouped point instead (type 1000, "counter" points; once "cluster"). Whatever part
     * of the box held no grouped point is answered whole and stored at once ([store]); the quarters with grouped points
     * are asked for again, at most [Job.maxDepth] levels down. A grouped point near the middle lines counts for the
     * quarters on both sides (its points may lie on either). Squares that changed go into [touched].
     */
    private static void answer(Work wk, Set<Long> touched) throws Exception {
        Job j = wk.job;
        double s = wk.s, w = wk.w, n = wk.n, e = wk.e, mLat = (s + n) / 2, mLng = (w + e) / 2;
        double[][] quarters = {{s, w, mLat, mLng}, {s, mLng, mLat, e}, {mLat, w, n, mLng}, {mLat, mLng, n, e}};
        String busyKey = j.family + ":" + String.format(Locale.ROOT, "%.5f,%.5f,%.5f,%.5f", s, w, n, e);
        Long busy = BUSY.get(busyKey);
        if (busy != null && wk.depth < j.maxDepth && System.currentTimeMillis() - busy < BUSY_KEEP) {
            // Every quarter held grouped points last time: asking the whole box again would only say so.
            for (double[] q : quarters) push(j, q, wk.depth + 1);
            return;
        }
        String url = API + "?type=" + types(j.family) + "&z=18&box=" + String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f", s, w, n, e);
        // Up to three tries, 1 s and 3 s apart: a dropped connection, a timeout, a server hiccup or a broken answer
        // on the way is common in a car; only what fails three times counts as failed.
        String body = null;
        JSONObject root = null;
        for (int attempt = 1; ; attempt++) {
            long gap = (attempt > 1 ? (attempt == 2 ? 1000 : 3000) : j.family == F_FIXED ? 2 * GAP_MS : GAP_MS) - (SystemClock.uptimeMillis() - lastSent);
            if (gap > 0) Thread.sleep(gap);
            lastSent = SystemClock.uptimeMillis();
            SENT.addLast(System.currentTimeMillis());
            try {
                body = get(url).trim();
                if (!body.startsWith("{")) throw new IOException("not JSON: " + snippet(body));
                root = new JSONObject(body);
                // An empty box answers "pois": null.
                if (root.optJSONArray("pois") == null && !body.contains("\"pois\"")) throw new IOException("no pois in answer: " + snippet(body));
                break;
            } catch (Wait wait) {
                throw wait;
            } catch (Exception x) {
                String m = String.valueOf(x.getMessage());
                boolean refused = m.startsWith("HTTP 4") && !m.startsWith("HTTP 408");
                if (refused || attempt >= 3 || !ON) throw x;
                log("try " + attempt + " failed (" + x.getClass().getSimpleName() + ": " + snippet(m) + "), again");
            }
        }
        JSONArray pois = root.optJSONArray("pois");
        // An empty answer for a box that held points of these kinds is believed only when a second one says so too
        // (a few minutes later): until then they stay -- a server hiccup does not wipe the pins.
        boolean keepOld = false;
        String emptyKey = j.family + ":" + cellKey((long) Math.floor((mLat + 90) / CELL), (long) Math.floor((mLng + 180) / CELL));
        if (pois == null || pois.length() == 0) {
            int had = storedIn(new double[]{s, w, n, e}, types(j.family));
            if (had >= 3) {
                Long seen = EMPTY_SEEN.get(emptyKey);
                long now = System.currentTimeMillis();
                if (seen == null || now - seen > 30 * 60_000L) {
                    if (EMPTY_SEEN.size() > 5_000) EMPTY_SEEN.clear();
                    EMPTY_SEEN.put(emptyKey, now);
                    keepOld = true;
                    log("empty answer where " + had + " points were: kept until a second answer says so");
                } else {
                    EMPTY_SEEN.remove(emptyKey);
                }
            }
        } else {
            EMPTY_SEEN.remove(emptyKey);
        }
        List<Cam> got = new ArrayList<>();
        boolean[] grouped = new boolean[4];
        int groupedCount = 0;
        if (pois != null) {
            parse(pois, j.family, got);
            double nearLat = (n - s) * 0.12, nearLng = (e - w) * 0.12;
            for (int i = 0; i < pois.length(); i++) {
                JSONObject p = pois.optJSONObject(i);
                if (p == null || !isGroup(p.optString("type", "").trim())) continue;
                groupedCount += Math.max(1, p.optInt("counter", 1));
                double lat, lng;
                try {
                    lat = Double.parseDouble(p.optString("lat"));
                    lng = Double.parseDouble(p.optString("lng"));
                } catch (NumberFormatException x) {
                    java.util.Arrays.fill(grouped, true);
                    continue;
                }
                boolean north = lat >= mLat, east = lng >= mLng;
                boolean nearH = Math.abs(lat - mLat) < nearLat, nearV = Math.abs(lng - mLng) < nearLng;
                for (int q = 0; q < 4; q++) {
                    boolean qNorth = q >= 2, qEast = (q & 1) == 1;
                    if ((qNorth == north || nearH) && (qEast == east || nearV)) grouped[q] = true;
                }
            }
        }
        boolean deepest = wk.depth >= j.maxDepth;
        if (grouped[0] && grouped[1] && grouped[2] && grouped[3] && !deepest) {
            if (BUSY.size() > 20_000) BUSY.clear();
            BUSY.put(busyKey, System.currentTimeMillis());
        } else {
            BUSY.remove(busyKey);
        }
        List<double[]> whole = new ArrayList<>(), part = new ArrayList<>();
        if (groupedCount == 0) {
            whole.add(new double[]{s, w, n, e});
        } else {
            for (int q = 0; q < 4; q++) {
                if (!grouped[q]) whole.add(quarters[q]);
                else if (deepest) part.add(quarters[q]);   // nothing deeper to ask: its single points, added
            }
            if (deepest) GROUPED_LEFT.addAndGet(groupedCount);
        }
        store(j, whole, part, got, touched, keepOld);
        if (groupedCount > 0 && !deepest) for (int q = 0; q < 4; q++) if (grouped[q]) push(j, quarters[q], wk.depth + 1);
    }

    /** The codes asked for by [family]: the cameras, and the hazards shown (what comes and goes: all but long-term roadworks). */
    private static String types(int family) {
        if (family == F_FIXED) return FIXED_TYPES;
        StringBuilder b = new StringBuilder(family == F_LIVE ? MOBILE_TYPES : CAMERA_TYPES);
        for (int i = 0; i < HAZARD_CODES.length; i++) {
            if ((HAZARDS & (1 << i)) == 0) continue;
            if (family == F_LIVE && "26".equals(HAZARD_CODES[i])) continue;
            b.append(',').append(HAZARD_CODES[i]);
        }
        return b.toString();
    }

    /** Boxes answered empty once where points were (EMPTY_SEEN), by family and middle cell, with when. */
    private static final Map<String, Long> EMPTY_SEEN = new ConcurrentHashMap<>();

    /** How many stored points of [types] (comma separated codes) lie in [r]. */
    private static int storedIn(double[] r, String types) {
        Set<String> codes = new HashSet<>(java.util.Arrays.asList(types.split(",")));
        long a = tile(r[0], r[1]), b = tile(r[2] - 1e-9, r[3] - 1e-9);
        if (((b >>> 32) - (a >>> 32) + 1) * ((b & 0xffffffffL) - (a & 0xffffffffL) + 1) > 64) return 0;
        int n = 0;
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                long key = y << 32 | x;
                List<Cam> cams = TILES.containsKey(key) ? TILES.get(key) : FTILES.get(key);
                for (List<Cam> list : java.util.Arrays.asList(cams, HTILES.get(key))) {
                    if (list == null) continue;
                    for (Cam cam : list) if (codes.contains(cam.code) && inside(r, cam.lat, cam.lng)) n++;
                }
            }
        }
        return n;
    }

    /** An answer stored: [whole] boxes replace what was there ([keepOld]: only add, an empty answer not believed yet), [part] boxes only add. */
    private static void store(Job j, List<double[]> whole, List<double[]> part, List<Cam> got, Set<Long> touched, boolean keepOld) {
        if (j.collect != null) {
            for (Cam cam : got) if (insideAny(whole, cam) || insideAny(part, cam)) j.collect.add(cam);
            return;
        }
        Set<String> codes = new HashSet<>(java.util.Arrays.asList(types(j.family).split(",")));
        for (double[] r : whole) replace(r, codes, got, !keepOld, touched);
        for (double[] r : part) replace(r, codes, got, false, touched);
        long now = System.currentTimeMillis();
        if (j.kind != K_TILES && j.kind != K_STEER) {
            for (double[] r : whole) markCells(r, j.family, now);
            for (double[] r : part) markCells(r, j.family, now);
        }
        // For the card's freshness line: when the download first answered, and where groups were left.
        if (j.firstAnswerAt == 0) j.firstAnswerAt = now;
        for (double[] r : part) markPart(j, r);
    }

    private static boolean insideAny(List<double[]> rects, Cam cam) {
        for (double[] r : rects) if (inside(r, cam.lat, cam.lng)) return true;
        return false;
    }

    private static boolean inside(double[] r, double lat, double lng) {
        return lat >= r[0] - 1e-7 && lat <= r[2] + 1e-7 && lng >= r[1] - 1e-7 && lng <= r[3] + 1e-7;
    }

    /**
     * The answer for box [r]: the stored points of [codes] in it become [got]'s there -- gone ones go, new ones come,
     * moved ones move ([replaceOld] false, where Blitzer.de still grouped some: [got]'s are only added). Points that
     * did not change keep their objects, so their pins stay as they are. Squares that changed go into [touched].
     */
    private static void replace(double[] r, Set<String> codes, List<Cam> got, boolean replaceOld, Set<Long> touched) {
        long a = tile(r[0], r[1]), b = tile(r[2] - 1e-9, r[3] - 1e-9);
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                long key = y << 32 | x;
                boolean changed = replaceIn(key, CAMS, r, codes, got, replaceOld);
                changed |= replaceIn(key, HAZ, r, codes, got, replaceOld);
                if (changed) touched.add(key);
            }
        }
    }

    private static boolean replaceIn(long key, int kind, double[] r, Set<String> codes, List<Cam> got, boolean replaceOld) {
        Map<Long, List<Cam>> store = kind == HAZ ? HTILES : TILES;
        List<Cam> old = store.get(key);
        // A square's first live answer starts from what the offline store has of it.
        List<Cam> base = old != null ? old : kind == CAMS && FTILES.containsKey(key) ? FTILES.get(key) : Collections.emptyList();
        Map<Long, Cam> fresh = new java.util.LinkedHashMap<>();
        for (Cam cam : got) {
            if (cam.hazard() == (kind == HAZ) && tile(cam.lat, cam.lng) == key && inside(r, cam.lat, cam.lng)) fresh.put(cam.id, cam);
        }
        if (old == null && fresh.isEmpty() && (!replaceOld || base.isEmpty())) return false;
        List<Cam> out = new ArrayList<>(base.size() + fresh.size());
        Map<Long, Cam> before = new HashMap<>();
        boolean changed = false;
        for (Cam cam : base) {
            if (fresh.containsKey(cam.id)) {
                before.put(cam.id, cam);
            } else if (replaceOld && codes.contains(cam.code) && inside(r, cam.lat, cam.lng)) {
                changed = true;   // gone
            } else {
                out.add(cam);
            }
        }
        for (Cam cam : fresh.values()) {
            Cam was = before.get(cam.id);
            if (was != null && same(was, cam)) {
                out.add(was);
            } else {
                out.add(cam);
                changed = true;
            }
        }
        if (!changed && old != null) return false;
        store.put(key, Collections.unmodifiableList(out));
        DIRTY.add((long) kind << 60 | key);
        return changed;
    }

    /** Whether a point answered again is the same as before (the age Blitzer.de gives in minutes moves on by itself). */
    private static boolean same(Cam a, Cam b) {
        return a.lat == b.lat && a.lng == b.lng && a.code.equals(b.code) && a.vmax == b.vmax && a.confirmed == b.confirmed
                && Math.abs(a.reported - b.reported) < 3 * 60_000L && a.note.equals(b.note) && a.line.equals(b.line)
                && a.where.equals(b.where) && a.delay == b.delay && a.km == b.km && a.from == b.from && a.until == b.until
                && a.confirmedAt == b.confirmedAt && a.confirmations == b.confirmations && a.desc.equals(b.desc);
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
            // Short: a request that hangs in a dead spot is tried again (answer), not waited for half a minute.
            http.setConnectTimeout(8000);
            http.setReadTimeout(15000);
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
            for (int n; (n = is.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                // A broken or hijacked answer (a hotel's login page streaming on) must not fill Maps' memory.
                if (out.size() > (16 << 20)) throw new IOException("answer too big");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String snippet(String body) {
        String one = body.replaceAll("\\s+", " ");
        return one.length() > 80 ? one.substring(0, 80) + "..." : one;
    }

    /** Type codes blitzer.de sent that are not known here, with how often. */
    static final Map<String, Integer> UNKNOWN_CODES = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Blitzer.de's points: id, lat, lng, type, vmax, info {confirmed, delay, length, desc, reason}, address,
     * create_date or age_minutes, confirm_date, counter; a closure's polyline and dates.
     */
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
                if (!code.startsWith("2")) UNKNOWN_CODES.merge(code, 1, Integer::sum);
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
            if ("closure".equals(code)) {
                cam.line = p.optString("polyline", "").trim();
                JSONObject closure = p.optJSONObject("closure");
                if (closure != null) {
                    cam.from = BlitzerText.date(closure.optString("since", ""), false);
                    cam.until = BlitzerText.date(closure.optString("until", ""), true);
                }
            }
            if ("vwd".equals(code)) times(cam, BlitzerText.validity(cam.note));
            if (info != null) {
                cam.delay = Math.max(0, info.optInt("delay", 0));
                double km = info.optDouble("length", 0);
                cam.km = Double.isNaN(km) || km < 0 || km > 500 ? 0 : km;
                cam.desc = info.optString("desc", "").trim();
                if (cam.desc.length() > 200) cam.desc = cam.desc.substring(0, 197).trim() + "…";
            }
            cam.confirmedAt = when(p.optString("confirm_date", ""), now);
            cam.confirmations = Math.max(0, p.optInt("counter", 0));
            out.add(cam);
        }
    }

    private static void times(Cam cam, long[] v) {
        cam.from = v[0];
        cam.until = v[1];
        cam.dayFrom = v[2];
        cam.dayUntil = v[3];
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

    /** The kind of [code] in a download of [family] (or a file of kind CAMS, HAZ, FIXED); -1 when it does not belong there. */
    private static int groupFor(String code, int family) {
        for (int i = 0; i < HAZARD_CODES.length; i++) {
            if (HAZARD_CODES[i].equals(code)) return family == HAZ || family == F_ALL || family == F_LIVE ? 100 + i : -1;
        }
        if (family == HAZ) return -1;
        int g = groupOf(code);
        if ((family == FIXED || family == F_FIXED) && !(code.length() == 3 && code.startsWith("1"))) return -1;
        return g;
    }

    /** When a point was reported: from age_minutes, or create_date ("14:10" today, or a full date). */
    private static long reported(JSONObject p, long now) {
        String age = p.optString("age_minutes", "").trim();
        if (age.matches("\\d{1,6}")) return now - Long.parseLong(age) * 60_000L;
        return when(p.optString("create_date", ""), now);
    }

    /** One of Blitzer.de's times ("14:10" today, "2026-11-30 06:42:24"), Berlin time, as ms; 0 when there is none. */
    private static long when(String created, long now) {
        created = created == null ? "" : created.trim();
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

    private static File dir(Context c, int kind) {
        File d = new File(c.getFilesDir(), kind == HAZ ? "blitzer_de_hazards" : kind == FIXED ? "blitzer_de_fixed" : "blitzer_de");
        d.mkdirs();
        return d;
    }

    private static File file(File dir, long key) {
        return new File(dir, (key >>> 32) + "_" + (key & 0xffffffffL) + ".json");
    }

    /** The live squares' files older than a week (nothing in them is shown any more): deleted, once per start. */
    private static void sweep(Context c) {
        long now = System.currentTimeMillis();
        int gone = 0;
        for (int kind : new int[]{CAMS, HAZ}) {
            File[] files = dir(c, kind).listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (now - f.lastModified() > 7 * 24 * 3600_000L && f.delete()) gone++;
                else if (f.getName().endsWith(".tmp") && now - f.lastModified() > 3600_000L && f.delete()) gone++;
            }
        }
        if (gone > 0) log("kept squares: " + gone + " old files deleted");
    }

    private static void save(File dir, long key, List<Cam> cams) {
        try {
            JSONArray a = new JSONArray();
            for (Cam cam : cams) {
                a.put(new JSONArray().put(cam.id).put(cam.lat).put(cam.lng).put(cam.code).put(cam.vmax)
                        .put(cam.reported).put(cam.confirmed ? 1 : 0).put(cam.where).put(cam.note).put(cam.line)
                        .put(cam.delay).put(cam.km).put(cam.from).put(cam.until).put(cam.dayFrom).put(cam.dayUntil)
                        .put(cam.confirmedAt).put(cam.confirmations).put(cam.desc));
            }
            // Written aside and then put in place: killed half way, the old file stays whole.
            File target = file(dir, key), tmp = new File(dir, target.getName() + ".tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(target)) {
                target.delete();
                if (!tmp.renameTo(target)) tmp.delete();
            }
        } catch (Throwable t) {
            log("save: " + t);
        }
    }

    /** A square's file of [kind]; [age]: how old the file is, what comes and goes only while it may still be there. */
    private static List<Cam> read(File f, int kind, long age) throws Exception {
        JSONArray a = new JSONArray(text(new FileInputStream(f)));
        List<Cam> cams = new ArrayList<>(a.length());
        for (int i = 0; i < a.length(); i++) {
            JSONArray x = a.getJSONArray(i);
            String code = x.getString(3);
            int group = groupFor(code, kind);
            if (group < 0 || age > keptFor(code)) continue;
            Cam cam = new Cam(x.getLong(0), x.getDouble(1), x.getDouble(2), code, x.optInt(4),
                    x.optLong(5), x.optInt(6) == 1, x.optString(7, ""), group, x.optString(8, ""));
            cam.line = x.optString(9, "");
            cam.delay = x.optInt(10, 0);
            cam.km = x.optDouble(11, 0);
            if (Double.isNaN(cam.km)) cam.km = 0;
            cam.from = x.optLong(12, 0);
            cam.until = x.optLong(13, 0);
            cam.dayFrom = x.optLong(14, -1);
            cam.dayUntil = x.optLong(15, -1);
            cam.confirmedAt = x.optLong(16, 0);
            cam.confirmations = x.optInt(17, 0);
            cam.desc = x.optString(18, "");
            if ("vwd".equals(code) && x.length() <= 12) times(cam, BlitzerText.validity(cam.note));   // kept before 1.13
            cams.add(cam);
        }
        return Collections.unmodifiableList(cams);
    }

    /**
     * How long what the phone kept of a point may show until the server answers: jams and accidents minutes,
     * mobile cameras hours, the day's roadworks half a day; fixed cameras, long-term roadworks, closures and traffic
     * messages (they say until when) a week.
     */
    private static long keptFor(String code) {
        switch (code) {
            case "20": case "21": case "23": case "24": case "25": case "29": return 20 * 60_000L;
            case "22": return 12 * 3600_000L;
            case "26": case "closure": case "vwd": return 7 * 24 * 3600_000L;
            default: return code.length() == 3 && code.charAt(0) == '1' ? 7 * 24 * 3600_000L : 3 * 3600_000L;
        }
    }

    /** The squares to look for on the phone (network thread): what it kept shows at once, until the server answers. */
    private static void restorePending(Context c) {
        if (RESTORE.isEmpty()) return;
        if (c == null) {
            RESTORE.clear();   // no files without the app: asked for again by the next pump
            return;
        }
        Set<Long> touched = new HashSet<>();
        for (Long key : new ArrayList<>(RESTORE)) {
            RESTORE.remove(key);
            if (RESTORED.add(key) && restore(c, key)) touched.add(key);
        }
        if (!touched.isEmpty()) {
            rematchRoute(touched);
            redraw();
        }
    }

    /** A square from the phone: the offline store's fixed cameras, and what the live downloads left (whether any came). */
    private static boolean restore(Context c, long key) {
        long now = System.currentTimeMillis();
        boolean any = false;
        File f = file(dir(c, FIXED), key);
        if (!FTILES.containsKey(key) && f.isFile()) {
            if (now - f.lastModified() > FIXED_KEEP) {
                f.delete();
            } else {
                try {
                    FTILES.put(key, read(f, FIXED, 0));
                    any = true;
                } catch (Throwable t) {
                    f.delete();
                }
            }
        }
        for (int kind : new int[]{CAMS, HAZ}) {
            Map<Long, List<Cam>> store = kind == HAZ ? HTILES : TILES;
            File live = file(dir(c, kind), key);
            if (store.containsKey(key) || !live.isFile()) continue;
            long age = now - live.lastModified();
            if (age > 7 * 24 * 3600_000L) {
                live.delete();
                continue;
            }
            try {
                List<Cam> kept = read(live, kind, age);
                List<Cam> offline = kind == CAMS ? FTILES.get(key) : null;
                if (offline != null && !offline.isEmpty()) {
                    // The offline store's fixed cameras the file does not have (it may hold part of the square only).
                    Set<Long> ids = new HashSet<>();
                    for (Cam cam : kept) ids.add(cam.id);
                    List<Cam> both = new ArrayList<>(kept);
                    for (Cam cam : offline) if (!ids.contains(cam.id)) both.add(cam);
                    kept = Collections.unmodifiableList(both);
                }
                if (store.putIfAbsent(key, kept) == null && !kept.isEmpty()) any = true;
            } catch (Throwable t) {
                live.delete();
            }
        }
        return any;
    }

    /** Writes the squares whose downloads changed (network thread). */
    private static void flushSaves(Context c) {
        if (DIRTY.isEmpty()) return;
        for (Long d : new ArrayList<>(DIRTY)) {
            DIRTY.remove(d);
            int kind = (int) (d >>> 60);
            long key = d & ((1L << 60) - 1);
            List<Cam> cams = (kind == HAZ ? HTILES : TILES).get(key);
            if (cams != null) save(dir(c, kind), key, cams);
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

    /** Too many squares in memory: the ones furthest from where the map looks go; old cells of the live grid too. */
    private static void evict() {
        long now = System.currentTimeMillis();
        if (CELLS.size() > 20_000) {
            CELLS.values().removeIf(c -> now - Math.max(c[0], c[1]) > 2 * 3600_000L && c[2] < now && c[3] < now);
        }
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
            FTILES.remove(k);
            RESTORED.remove(k);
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
        RESTORED.clear();
        prefs(c).edit().remove("blitzer_offline_at").remove("blitzer_offline_done_name").apply();
        redraw();
    }

    private static Long nextOfflineBox() {
        synchronized (OFFLINE) {
            return OFFLINE.peekFirst();
        }
    }

    /** The next box of the offline download, last in the queue (its fixed cameras, kept for 30 days). */
    private static void offlineJob() {
        Long b = nextOfflineBox();
        if (b == null) return;
        int lat0 = (int) (b >>> 16) - 90, lng0 = (int) (b & 0xffff) - 180;
        Job j = new Job(F_FIXED, P_OFFLINE, K_OFFLINE, new double[]{lat0, lng0, lat0 + 1, lng0 + 1}, 6, -1);
        j.collect = Collections.synchronizedList(new ArrayList<>());
        j.offlineBox = b;
        enqueue(Collections.singletonList(j));
    }

    /** A box of the offline download done (network thread): its squares stored. */
    private static void storeOffline(Job j) {
        Context c = App.context();
        if (c == null) return;
        long b = j.offlineBox;
        int lat0 = (int) (b >>> 16) - 90, lng0 = (int) (b & 0xffff) - 180;
        Map<Long, List<Cam>> split = new HashMap<>();
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) split.put(tile(lat0 + (y + 0.5) * TILE, lng0 + (x + 0.5) * TILE), new ArrayList<>());
        Set<Long> seen = new HashSet<>();
        synchronized (j.collect) {
            for (Cam cam : j.collect) {
                if (!seen.add(cam.id)) continue;
                List<Cam> t = split.get(tile(cam.lat, cam.lng));
                if (t != null) t.add(cam);
            }
        }
        File d = dir(c, FIXED);
        for (Map.Entry<Long, List<Cam>> t : split.entrySet()) {
            save(d, t.getKey(), t.getValue());
            FTILES.put(t.getKey(), Collections.unmodifiableList(t.getValue()));
        }
        synchronized (OFFLINE) {
            OFFLINE.remove(b);
        }
        offlineDone++;
        log("offline: " + seen.size() + " fixed cameras in a box, " + offlineDone + " / " + offlineTotal);
        if (nextOfflineBox() == null && offlineTotal > 0) {
            prefs(c).edit().putLong("blitzer_offline_at", System.currentTimeMillis()).putString("blitzer_offline_done_name", offlineName).apply();
            log("offline: done, " + offlineName);
            offlineTotal = 0;
        }
        saveOffline(c);
        redraw();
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

    private static void rematchRoute() {
        rematchRoute(null);
    }

    /**
     * Which loaded cameras and hazards lie on each route offered, how far along it, and how many each has (network
     * thread); [touched]: only these squares changed (the rest is kept from last time), null: all of them.
     */
    private static synchronized void rematchRoute(Set<Long> touched) {
        double[] line = routeLine;
        if (line == null || line.length < 4 || System.currentTimeMillis() - routeAt > ROUTE_KEEP) {
            ROUTE = null;
            ROUTES = Collections.emptyList();
            onRoute = Collections.emptySet();
            return;
        }
        List<double[]> lines = new ArrayList<>();
        lines.add(line);
        for (double[] alt : alternatives) if (alt != line && lines.size() < 4) lines.add(alt);
        Set<Long> routeSet = new HashSet<>(routeTiles);
        List<Route> olds = ROUTES, made = new ArrayList<>(lines.size());
        for (double[] l : lines) {
            Route old = null;
            for (Route o : olds) if (o.line == l) old = o;
            made.add(match(l, old, touched, routeSet));
        }
        ROUTE = made.get(0);
        ROUTES = Collections.unmodifiableList(made);
        onRoute = Collections.unmodifiableSet(new HashSet<>(made.get(0).along.keySet()));
        long up = SystemClock.uptimeMillis();
        if (touched == null || up - countedAt > 5_000) {
            countedAt = up;
            countAlternatives();
        }
        closuresCheck();
    }

    private static long countedAt;

    /** The cameras and hazards on [line]: [old]'s kept where its squares did not change ([touched]; null: none kept). */
    private static Route match(double[] line, Route old, Set<Long> touched, Set<Long> routeSet) {
        double[] cum = old != null ? old.cum : cumOf(line);
        Map<Long, List<Integer>> index = old != null ? old.segments : segmentIndex(line);
        Map<Long, Double> along = new HashMap<>();
        Map<Long, Cam> cams = new HashMap<>();
        Set<Long> scan;
        if (old != null && touched != null) {
            for (Map.Entry<Long, Cam> e : old.cams.entrySet()) {
                Cam cam = e.getValue();
                if (touched.contains(tile(cam.lat, cam.lng))) continue;
                cams.put(e.getKey(), cam);
                along.put(e.getKey(), old.along.get(e.getKey()));
            }
            scan = touched;
        } else {
            scan = routeSet;
        }
        for (long key : scan) {
            if (!routeSet.contains(key)) continue;
            List<Integer> near = index.get(key);
            if (near == null) continue;
            List<Cam> here = new ArrayList<>(camsOf(key));
            here.addAll(hazardsOf(key));
            for (Cam cam : here) {
                double[] best = null;
                List<double[]> close = new ArrayList<>(2);
                for (int i : near) {
                    double[] p = onSegment(cam.lat, cam.lng, line, cum, i);
                    if (best == null || p[0] < best[0]) best = p;
                    if (p[0] <= ROUTE_MATCH_M) close.add(p);
                }
                if (best == null || best[0] > ROUTE_MATCH_M) continue;
                // A route passing it twice (out and back past the same spot): the first pass, where it comes first --
                // not the later one only because it is a few metres nearer.
                for (double[] p : close) if (p[0] <= best[0] + 15 && p[1] < best[1] - 200) best = p;
                // A closure counts only where the route drives along it, its way -- not one on a road across.
                if ("closure".equals(cam.code) && !closedOn(cam, line)) continue;
                along.put(cam.id, best[1]);
                cams.put(cam.id, cam);
            }
        }
        return new Route(line, cum, index, along, cams);
    }

    /**
     * The drive mode's way ahead (Drive) as a route: the cameras and hazards loaded along it, matched as on Maps' routes
     * (within 50 m; a closure only where the way drives along it, its way). Any thread.
     */
    static Route lineRoute(double[] line) {
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        corridor(keys, line, 64);
        return match(line, null, null, keys);
    }

    /** Whether [line] drives along the closed stretch of [cam] its way (25 m, or 40 % of a short one); without a stretch, by its spot. */
    private static boolean closedOn(Cam cam, double[] line) {
        double[] stretch = cam.line.isEmpty() ? null : decodePolyline(cam.line);
        if (stretch == null || stretch.length < 4) return Steer.distanceToLine(cam.lat, cam.lng, line) <= 25;
        return closedAlong(line, stretch) >= Math.min(25, 0.4 * length(stretch));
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
        List<Route> routes = ROUTES;
        if (!ALTERNATIVES || routes.size() < 2) {
            alternativeCounts = null;
            return;
        }
        int[] counts = new int[routes.size()];
        for (int r = 0; r < routes.size(); r++) {
            for (Cam cam : routes.get(r).cams.values()) if (!cam.hazard() && shown(cam)) counts[r]++;
        }
        alternativeCounts = counts;
        double[] main = routeLine;
        List<Set<Long>> tiles = alternativeTiles;
        // The card shows each route and how it compares already: the note only when the card's line is off.
        if (main != null && main != alternativesTold && !Gps.navigatingNow() && !CHIP) {
            boolean complete = true;
            long now = System.currentTimeMillis();
            for (Set<Long> t : tiles) for (long k : t) if (!fresh(FETCHED, k, now, ROUTE_REFETCH)) complete = false;
            if (!complete) return;
            alternativesTold = main;
            StringBuilder b = new StringBuilder(t("Blitzer auf den Routen: ", "Cameras on the routes: "));
            for (int i = 0; i < counts.length; i++) b.append(i == 0 ? "" : " · ").append(i + 1).append(") ").append(counts[i]);
            String text = b.toString();
            log(text);
            MAIN.post(() -> {
                Context c = App.context();
                if (c != null) android.widget.Toast.makeText(c, text, android.widget.Toast.LENGTH_LONG).show();
            });
        }
    }

    /**
     * A short note -- only while one of Maps' screens is in front, never over another app you are in (navigating in
     * the background, music, messages): then it goes into the log only. Any thread.
     */
    static void toastInMaps(String text, boolean longer) {
        MAIN.post(() -> {
            Context c = App.context();
            if (c == null) return;
            if (Gps.resumedCount() == 0) {
                log("note (Maps not in front): " + text);
                return;
            }
            android.widget.Toast.makeText(c, text, longer ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT).show();
        });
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
     * For Steer, on its own thread: the squares of the route's corridor [keys] not downloaded whole lately, and what
     * comes and goes along all of [line] (mobile cameras, jams, closures), before anything else -- waiting up to [ms].
     */
    private static void loadRoute(double[] line, Set<Long> keys, long ms) {
        loadRoute(line, keys, ms, LIVE);
    }

    /** As above; [keys] null: the corridor's squares are not waited for; [live]: what comes and goes, whatever the setting. */
    private static void loadRoute(double[] line, Set<Long> keys, long ms, boolean live) {
        long now = System.currentTimeMillis();
        List<Job> jobs = new ArrayList<>();
        Set<Long> blocks = new HashSet<>();
        if (keys != null) for (long key : keys) {
            long b = block(key);
            if (fresh(FETCHED, key, now, TTL) || !blocks.add(b)) continue;
            long ty0 = (b >>> 32) * 2, tx0 = (b & 0xffffffffL) * 2;
            double s = ty0 * TILE - 90, w = tx0 * TILE - 180;
            jobs.add(new Job(F_ALL, P_STEER, K_STEER, new double[]{s, w, s + 2 * TILE, w + 2 * TILE}, 5, b));
        }
        if (live) {
            for (double[] box : routeBoxes(line, cumulative(line), 0, Double.MAX_VALUE, 5_000)) {
                double[] stale = staleCells(box, false, 5 * 60_000L, now);
                if (stale == null) continue;
                markPending(stale, F_LIVE, now + 180_000L);
                jobs.add(new Job(F_LIVE, P_STEER, K_AHEAD, stale, 3, -1));
            }
        }
        if (jobs.isEmpty()) return;
        log("route: " + jobs.size() + " downloads first");
        loadNow(jobs, ms);
    }

    /**
     * For Steer, on its own thread: the cameras to steer around on [line] -- mobile traps, trailers and police
     * checks, or every camera -- downloading the route's squares first (up to 90 seconds). Null when off.
     */
    static List<Camera> avoidAlong(double[] line) {
        if (!ON || !AVOID || line == null || line.length < 4) return null;
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        corridor(keys, line, 600);
        loadRoute(line, keys, 90_000);
        double[] cum = new double[line.length / 2];
        Map<Long, List<Integer>> index = segmentIndex(line);
        List<Camera> out = new ArrayList<>();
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
                        out.add(new Camera(cam.id, cam.lat, cam.lng, cam.kind, cam.vmax > 0 ? cam.vmax + " km/h" : ""));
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
        if (cam.hazard()) return (HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam) && applies(cam);
        return (SHOW & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed) && young(cam);
    }

    /** In the card when it is ahead -- silently, unless warnable too (muted cameras aside, see BlitzerWarn). */
    static boolean carded(Cam cam) {
        if (cam.hazard()) return (CARD_HAZARDS & HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam) && applies(cam);
        return (CARD_KINDS & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed) && young(cam);
    }

    /**
     * A kind the card shows ("Im Kästchen"), whenever it applies: for the card's lists of what lies ahead, which ask
     * whether it applies once you get there themselves.
     */
    static boolean cardKind(Cam cam) {
        if (cam.hazard()) return (CARD_HAZARDS & HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam);
        return (CARD_KINDS & SHOW & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed) && young(cam);
    }

    /** What the card shows of [list] ({cam, metres}): its own kinds, not the cameras never to warn about nor those dismissed. */
    static List<Object[]> cardOnly(List<Object[]> list) {
        List<Object[]> out = new ArrayList<>(list.size());
        for (Object[] o : list) {
            Cam cam = (Cam) o[0];
            if (cardKind(cam) && !BlitzerWarn.muted(cam) && !BlitzerWarn.dismissed(cam)) out.add(o);
        }
        return out;
    }

    /** Warned about: chime, voice, flashing, vibration, notification (muted cameras aside, see BlitzerWarn). Implies carded. */
    static boolean warnable(Cam cam) {
        if (cam.hazard()) return (WARN_HAZARDS & CARD_HAZARDS & HAZARDS & (1 << (cam.group - 100))) != 0 && young(cam) && applies(cam);
        return (WARN_KINDS & CARD_KINDS & (1 << cam.group)) != 0 && (!CONFIRMED_ONLY || cam.confirmed) && young(cam);
    }

    /**
     * A traffic message or a closure that applies now (or within half an hour): announced roadworks for tomorrow do
     * not show yet, as in Blitzer.de's app. What does not say when, always.
     */
    static boolean applies(Cam cam) {
        return BlitzerText.applies(cam.from, cam.until, cam.dayFrom, cam.dayUntil, System.currentTimeMillis());
    }

    /**
     * Traffic messages come once per closed lane, all at the same spot: the first one stands for the others there
     * ([seen]: the spots so far). True for one of those others.
     */
    private static boolean repeated(Cam cam, Set<Long> seen) {
        if (!"vwd".equals(cam.code)) return false;
        long spot = Math.round(cam.lat * 2e4) << 32 | (Math.round(cam.lng * 2e4) & 0xffffffffL);
        return !seen.add(spot);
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

    /** The map's camera as last seen, whether or not the cameras follow the map (NavPins: what is near). */
    static View viewNow() {
        View v = view;
        return v != null && SystemClock.uptimeMillis() - v.at < VIEW_KEEP ? v : null;
    }

    /** The cameras and hazards the map shows now: along the route, then the nearest (NavPins draws them). */
    static List<Cam> mapCams() {
        if (!MAP) return Collections.emptyList();
        List<Cam> picked = pick();
        List<Cam> out = new ArrayList<>(picked.size());
        int hazards = 0;
        for (Cam cam : picked) if (!cam.hazard() || ++hazards <= MAX_HAZARD_PINS) out.add(cam);
        return out;
    }

    /** The ring colour of a pin NavPins draws: closures dark red, other hazards amber, fixed cameras red, mobile orange. */
    static int pinColor(Cam cam) {
        if (cam.hazard()) {
            boolean closure = "closure".equals(cam.code) || "22".equals(cam.code) || "26".equals(cam.code);
            return closure ? 0xFFB3261E : 0xFFF29900;
        }
        return fixed(cam) ? 0xFFD93025 : 0xFFE8710A;
    }

    static View currentView() {
        View v = view;
        return FOLLOW && v != null && SystemClock.uptimeMillis() - v.at < VIEW_KEEP ? v : null;
    }

    /** Where the map looked last, however long ago (Report: a first guess for the point under a finger). */
    static View lastView() {
        return view;
    }

    /** For the map button: {in view (-1 when the view is unknown), around you, on the route}. */
    /** Cameras in view (-1: view unknown), around you, on the route; then the fixed ones in view and around you. */
    static int[] counts() {
        return counts(false);
    }

    /** As above; [card]: only the kinds the card shows ("Im Kästchen"), as the card counts them. */
    static int[] counts(boolean card) {
        View v = currentView();
        int inView = v == null ? -1 : 0, mine = 0, fixedInView = 0, fixedMine = 0, hazardsNear = 0;
        double[] g = gpsPosition();
        double radius = (Math.max(1, Gps.RING) + 1) * TILE;
        Set<Long> spots = new HashSet<>();
        for (long key : loadedKeys()) {
            for (Cam cam : merged(key)) {
                if (!shown(cam) || (card && !cardKind(cam))) continue;
                if (cam.hazard()) {
                    // Closures count on a route only (the card names them there), not around you.
                    if ("closure".equals(cam.code) || repeated(cam, spots)) continue;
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
        int route = routeLive() ? routeCount() : 0;
        return new int[]{inView, mine, route, fixedInView, fixedMine, hazardsNear};
    }

    private static int routeCount() {
        Route r = route();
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

    /** A closed stretch this close to the route (metres), going its way, has the route on it. */
    private static final double CLOSURE_ON_ROUTE_M = 20;
    /** Closures the route was last told about (Steer re-plans when one more turns up on it). */
    private static volatile Set<Long> closuresTold = Collections.emptySet();

    /**
     * For Steer, on its own thread: the closures the route [line] (lat/lng pairs) drives into in their closed
     * direction (Blitzer.de sends each closed direction on its own) -- along 25 m of it at least, or 40 % of a short
     * one -- as points along each closed stretch, 20 m apart and clear of its ends (where the crossing roads stay
     * open): BRouter keeps out of a small circle around each, and Google is asked for a route around them. What
     * comes and goes along the route is downloaded first (up to 25 s). Null when closures are not avoided.
     */
    static List<Camera> closuresAlong(double[] line) {
        return closuresAlong(line, false);
    }

    /** [forced]: for the card's button (closures steered around even with "Sperrungen von selbst umfahren" off). */
    static List<Camera> closuresAlong(double[] line, boolean forced) {
        if (!ON || !(AVOID_CLOSURES || forced) || line == null || line.length < 4) return null;
        loadRoute(line, null, 25_000, true);
        double s = 90, w = 180, n = -90, e = -180;
        for (int i = 0; i + 1 < line.length; i += 2) {
            s = Math.min(s, line[i]); n = Math.max(n, line[i]);
            w = Math.min(w, line[i + 1]); e = Math.max(e, line[i + 1]);
        }
        double pad = 0.003;
        s -= pad; w -= pad; n += pad; e += pad;
        List<Camera> out = new ArrayList<>();
        long a = tile(s, w), b = tile(n, e);
        if (((b >>> 32) - (a >>> 32) + 1) * ((b & 0xffffffffL) - (a & 0xffffffffL) + 1) > 20_000) return out;
        Set<Long> told = new HashSet<>();
        for (long y = a >>> 32; y <= b >>> 32; y++) {
            for (long x = a & 0xffffffffL; x <= (b & 0xffffffffL); x++) {
                for (Cam cam : hazardsOf(y << 32 | x)) {
                    if (!"closure".equals(cam.code) || cam.line.isEmpty() || !applies(cam)) continue;
                    if (cam.lat < s || cam.lat > n || cam.lng < w || cam.lng > e) continue;
                    double[] stretch = decodePolyline(cam.line);
                    if (stretch.length < 4) continue;
                    double length = length(stretch), along = closedAlong(line, stretch);
                    if (along < Math.min(25, 0.4 * length)) continue;
                    told.add(cam.id);
                    int k = 0;
                    for (double[] p : pointsAlong(stretch, length)) {
                        out.add(new Camera(cam.id ^ (++k), p[0], p[1], -1, ""));
                    }
                    log("avoid closure: " + nameOf(cam) + (cam.note.isEmpty() ? "" : " (" + cam.note + ")")
                            + ", " + Math.round(along) + " of " + Math.round(length) + " m on the route");
                }
            }
        }
        closuresTold = told;
        return out;
    }

    /**
     * For the card's button: the closures on [line] as steering finds them (closuresAlong), and every other closure
     * the card shows on the route (it shows the button for them), as points along its stretch -- or its spot when it
     * has none -- of kind -2 (Steer counts them on the route a little farther off, and blocks a little more around them).
     */
    static List<Camera> closuresForButton(double[] line) {
        List<Camera> out = closuresAlong(line, true);
        if (out == null) out = new ArrayList<>();
        Set<Long> found = closuresTold;
        for (Object[] o : routeList()) {
            Cam cam = (Cam) o[0];
            if (!"closure".equals(cam.code) || found.contains(cam.id)) continue;   // routeList: applying when you get there
            double[] stretch = cam.line.isEmpty() ? null : decodePolyline(cam.line);
            if (stretch == null || stretch.length < 4) {
                out.add(new Camera(cam.id, cam.lat, cam.lng, -2, ""));
            } else {
                int k = 0;
                for (double[] p : pointsAlong(stretch, length(stretch))) out.add(new Camera(cam.id ^ (++k), p[0], p[1], -2, ""));
            }
            log("avoid closure (as the card shows it): " + nameOf(cam) + ", " + Math.round((Double) o[1]) + " m ahead");
        }
        return out;
    }

    /** For the card's button: how many closures lie on the chosen route (ahead of you while navigating). */
    static int closuresOnRoute() {
        int n = 0;
        try {
            for (Object[] o : routeList()) {
                Cam cam = (Cam) o[0];
                if ("closure".equals(cam.code)) n++;   // routeList: applying when you get there
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    /** The chosen route to steer around its closures: all of it, or the rest of it while navigating; null without one. */
    static double[] routeForAvoiding() {
        Route r = route();
        if (r == null || r.line == null || System.currentTimeMillis() - routeAt > ROUTE_KEEP) return null;
        return Gps.navigatingNow() ? ahead(r) : r.line;
    }

    /** The rest of route [r] from where you are on it (all of it while that is not known). */
    private static double[] ahead(Route r) {
        double at = BlitzerWarn.progressOn(r);
        if (at <= 0 || !Gps.navigatingNow()) return r.line;
        int i = 0;
        while (i + 1 < r.cum.length && r.cum[i + 1] < at) i++;
        double[] p = r.line;
        if (p.length - 2 * i < 4) return p;
        return java.util.Arrays.copyOfRange(p, 2 * i, p.length);
    }

    /** The length of a polyline (lat/lng pairs) in metres. */
    static double length(double[] p) {
        double out = 0;
        for (int i = 0; i + 3 < p.length; i += 2) out += metres(p[i], p[i + 1], p[i + 2], p[i + 3]);
        return out;
    }

    /** Points along [stretch] every 20 m, from 25 m after its start to 25 m before its end (its middle when shorter). */
    private static List<double[]> pointsAlong(double[] stretch, double length) {
        List<double[]> out = new ArrayList<>();
        if (length < 50) {
            out.add(pointAt(stretch, length / 2));
            return out;
        }
        for (double d = 25; d <= length - 25 + 1e-6; d += 20) out.add(pointAt(stretch, d));
        return out;
    }

    /** The point [d] metres along a polyline. */
    private static double[] pointAt(double[] p, double d) {
        double run = 0;
        for (int i = 0; i + 3 < p.length; i += 2) {
            double seg = metres(p[i], p[i + 1], p[i + 2], p[i + 3]);
            if (run + seg >= d && seg > 0) {
                double f = (d - run) / seg;
                return new double[]{p[i] + (p[i + 2] - p[i]) * f, p[i + 1] + (p[i + 3] - p[i + 1]) * f};
            }
            run += seg;
        }
        return new double[]{p[p.length - 2], p[p.length - 1]};
    }

    /**
     * How many metres of [route] run along [closed] (lat/lng pairs, its closed direction) its way: the route sampled
     * every 10 m near the closed stretch, each sample within 20 m of it and heading within 60 degrees of it. Robust
     * where the two lines follow a bend with points of their own, or lie a few metres apart (other maps).
     */
    static double closedAlong(double[] route, double[] closed) {
        double s = 90, w = 180, n = -90, e = -180;
        for (int i = 0; i + 1 < closed.length; i += 2) {
            s = Math.min(s, closed[i]); n = Math.max(n, closed[i]);
            w = Math.min(w, closed[i + 1]); e = Math.max(e, closed[i + 1]);
        }
        double k = Math.cos(Math.toRadians((s + n) / 2));
        double padLat = 30 / 110_540.0, padLng = 30 / (111_320.0 * Math.max(0.2, k));
        s -= padLat; n += padLat; w -= padLng; e += padLng;
        double along = 0;
        for (int j = 0; j + 3 < route.length; j += 2) {
            double pLat = route[j], pLng = route[j + 1], qLat = route[j + 2], qLng = route[j + 3];
            // Segments nowhere near the closed stretch's box are skipped.
            if (Math.max(pLat, qLat) < s || Math.min(pLat, qLat) > n || Math.max(pLng, qLng) < w || Math.min(pLng, qLng) > e) continue;
            double seg = metres(pLat, pLng, qLat, qLng);
            if (seg < 0.5) continue;
            double ux = (qLng - pLng) * k, uy = qLat - pLat;
            int samples = (int) Math.max(1, Math.ceil(seg / 10));
            double piece = seg / samples;
            for (int t = 0; t < samples; t++) {
                double f = (t + 0.5) / samples;
                double mLat = pLat + (qLat - pLat) * f, mLng = pLng + (qLng - pLng) * f;
                if (mLat < s || mLat > n || mLng < w || mLng > e) continue;
                // The nearest piece of the closed stretch, and its direction.
                double best = Double.MAX_VALUE, cdx = 0, cdy = 0;
                for (int i = 0; i + 3 < closed.length; i += 2) {
                    double aLat = closed[i], aLng = closed[i + 1], bLat = closed[i + 2], bLng = closed[i + 3];
                    double vx = (bLng - aLng) * k, vy = bLat - aLat, len2 = vx * vx + vy * vy;
                    if (len2 == 0) continue;
                    double tt = Math.max(0, Math.min(1, (((mLng - aLng) * k) * vx + (mLat - aLat) * vy) / len2));
                    double dx = (aLng - mLng) * k + tt * vx, dy = (aLat - mLat) + tt * vy;
                    double d = Math.hypot(dx, dy) * 111_000;
                    if (d < best) {
                        best = d;
                        cdx = vx;
                        cdy = vy;
                    }
                }
                if (best > CLOSURE_ON_ROUTE_M) continue;
                double cos = (ux * cdx + uy * cdy) / (Math.hypot(ux, uy) * Math.hypot(cdx, cdy));
                if (cos > 0.5) along += piece;
            }
        }
        return along;
    }

    /**
     * After the data changed (network thread): a closure on the route that Steer was not told about makes it plan
     * the route again -- the directions screen's, or the one navigated.
     */
    private static void closuresCheck() {
        if (!AVOID_CLOSURES) return;
        Route r = route();
        if (r == null) return;
        Set<Long> told = closuresTold;
        for (Cam cam : r.cams.values()) {
            // On the route at all (rematchRoute checked it drives along it); new since Steer planned.
            if ("closure".equals(cam.code) && applies(cam) && !told.contains(cam.id)) {
                Set<Long> now = new HashSet<>(told);
                now.add(cam.id);
                closuresTold = now;
                log("closure on the route: " + nameOf(cam) + ", planning again");
                Steer.closuresChanged(ahead(r));
                return;
            }
        }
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
        Route r = route();
        if (r == null || !routeLive()) return new ArrayList<>();
        return listOn(r, BlitzerWarn.progressOn(r));
    }

    /**
     * For the log, when the card calls the route clear: what lies on it ahead all the same, and why the card leaves each
     * out -- not a kind for the card, the other carriageway, muted, dismissed, or not applying then. "" for nothing.
     */
    static String clearWhy() {
        Route r = route();
        if (r == null) return "no route";
        double from = Math.max(0, BlitzerWarn.progressOn(r));
        int all = 0, kind = 0, side = 0, quiet = 0, gone = 0, later = 0;
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            Cam cam = r.cams.get(e.getKey());
            if (cam == null) continue;
            double d = e.getValue() - from;
            if (d < 0) continue;
            all++;
            if (cam.hazard() ? !shownKind(cam) || !appliesWhenThere(cam, d) : !shown(cam)) later++;
            else if (Direction.active() && d < 8000 && Direction.otherSide(cam, BlitzerWarn.bearingAt(r, e.getValue()))) side++;
            else if (!cardKind(cam)) kind++;
            else if (BlitzerWarn.muted(cam)) quiet++;
            else if (BlitzerWarn.dismissed(cam)) gone++;
        }
        if (all == 0) return "";
        int i = ROUTES.indexOf(r);
        return all + " ahead on route " + (i + 1) + "/" + ROUTES.size() + " from " + Math.round(from) + " m: not shown or not then " + later
                + ", other side " + side + ", not a card kind " + kind + ", muted " + quiet + ", dismissed " + gone;
    }

    /** The drive mode's way ahead (Drive): what lies on it ahead of you, nearest first ({cam, metres}). */
    static List<Object[]> driveList() {
        Route r = Drive.route();
        if (r == null) return new ArrayList<>();
        return listOn(r, Drive.hereOn(r));
    }

    private static List<Object[]> listOn(Route r, double from) {
        List<Object[]> out = new ArrayList<>();
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            Cam cam = r.cams.get(e.getKey());
            if (cam == null) continue;
            double d = e.getValue() - Math.max(0, from);
            if (d < 0) continue;
            // A closure or roadworks that applies only at times: whether it does once you are there.
            if (cam.hazard() ? !shownKind(cam) || !appliesWhenThere(cam, d) : !shown(cam)) continue;
            // On the other carriageway (Direction): not on your way, also not in the card's list.
            if (Direction.active() && d < 8000 && Direction.otherSide(cam, BlitzerWarn.bearingAt(r, e.getValue()))) continue;
            out.add(new Object[]{cam, d});
        }
        Collections.sort(out, (x, y) -> Double.compare((Double) x[1], (Double) y[1]));
        return out;
    }

    /**
     * What lies on [r] ahead of [from] metres along it: {cameras, closures, roadworks, other hazards, delay in seconds}
     * -- the kinds shown on the map; closures, roadworks and jams only where they apply once you get there.
     */
    static int[] routeSummary(Route r, double from) {
        return routeSummary(r, from, false);
    }

    /** As above; [card]: only the kinds the card shows ("Im Kästchen"), as the card counts them. [5]: the fixed cameras of [0]. */
    static int[] routeSummary(Route r, double from, boolean card) {
        int[] n = new int[6];
        if (r == null) return n;
        Set<Long> spots = new HashSet<>();
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            Cam cam = r.cams.get(e.getKey());
            if (cam == null) continue;
            double d = e.getValue() - Math.max(0, from);
            if (d < 0) continue;
            // The other carriageway (Direction) as in the list: the count and the list agree.
            if (Direction.active() && d < 8000 && Direction.otherSide(cam, BlitzerWarn.bearingAt(r, e.getValue()))) continue;
            if (card && (!cardKind(cam) || BlitzerWarn.muted(cam))) continue;
            if (!cam.hazard()) {
                if (shown(cam)) {
                    n[0]++;
                    if (fixed(cam)) n[5]++;
                }
                continue;
            }
            if (!shownKind(cam) || !appliesWhenThere(cam, d) || repeated(cam, spots)) continue;
            if ("closure".equals(cam.code)) n[1]++;
            else if ("22".equals(cam.code) || "26".equals(cam.code)) n[2]++;
            else n[3]++;
            n[4] += Math.max(0, cam.delay);
        }
        return n;
    }

    /**
     * Everything on the map in view (around you while the view is not known): {cam, metres from you -- or from the
     * view's middle without a fix}, nearest first, at most 200.
     */
    static List<Object[]> inViewList() {
        View v = currentView();
        double[] g = gpsPosition();
        List<Object[]> out = new ArrayList<>();
        if (v == null && g == null) return out;
        double fromLat = g != null ? g[0] : v.lat, fromLng = g != null ? g[1] : v.lng;
        double radius = (Math.max(1, Gps.RING) + 1) * TILE;
        Set<Long> spots = new HashSet<>(), ids = new HashSet<>();
        for (long key : loadedKeys()) {
            for (Cam cam : merged(key)) {
                if (!shown(cam) || !ids.add(cam.id) || repeated(cam, spots)) continue;
                boolean in = v != null ? Math.abs(cam.lat - v.lat) <= v.latSpan / 2 && Math.abs(cam.lng - v.lng) <= v.lngSpan / 2
                        : Math.abs(cam.lat - g[0]) <= radius && Math.abs(cam.lng - g[1]) * Math.cos(Math.toRadians(g[0])) <= radius;
                if (in) out.add(new Object[]{cam, metres(fromLat, fromLng, cam.lat, cam.lng)});
            }
        }
        Collections.sort(out, (x, y) -> Double.compare((Double) x[1], (Double) y[1]));
        return out.size() > 200 ? new ArrayList<>(out.subList(0, 200)) : out;
    }

    /**
     * How sure a report is, from when it was reported and last confirmed and how often: 3 sure, 2 likely, 1 unsure; 0
     * where that is not the question (fixed cameras, closures, roadworks, official traffic messages).
     */
    static int trust(Cam cam, long now) {
        if (fixed(cam) || "vwd".equals(cam.code) || "closure".equals(cam.code) || "22".equals(cam.code) || "26".equals(cam.code)) return 0;
        long seen = Math.max(cam.reported, cam.confirmedAt);
        if (seen <= 0) return cam.confirmed ? 2 : 0;
        long age = Math.max(0, now - seen);
        if ((cam.confirmations >= 2 && age < 30 * 60_000L) || (cam.confirmedAt > 0 && age < 15 * 60_000L)) return 3;
        if (age < 60 * 60_000L || (cam.confirmations >= 1 && age < 2 * 3600_000L)) return 2;
        return 1;
    }

    /** "✓✓ sicher", "✓ wahrscheinlich", "? unsicher", or "" (trust). */
    static String trustLabel(Cam cam) {
        switch (trust(cam, System.currentTimeMillis())) {
            case 3: return t("✓✓ sicher", "✓✓ sure");
            case 2: return t("✓ wahrscheinlich", "✓ likely");
            case 1: return t("? unsicher", "? unsure");
            default: return "";
        }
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
        long minute = pinMinute();
        List<WazeAlerts.Alert> waze = true && WazeAlerts.MAP ? WazeAlerts.current() : Collections.emptyList();
        Map<String, Object> lists = new HashMap<>();
        Map<Long, Object[]> was = ITEMS, keep = new HashMap<>();
        Set<Object> keys = Collections.newSetFromMap(new IdentityHashMap<>());
        int n = 0, hazards = 0;
        // Höchstleistung: far out (the whole region in view) the hundreds of hazards' pins stay off -- Maps draws
        // every one of them on each frame; cameras and police stay, and so does every pin on the route.
        View pv = currentView();
        boolean light = PERF && pv != null && pv.zoom < 10.5f && !Gps.navigatingNow();
        for (Cam cam : picked) {
            if (cam.hazard() && (++hazards > MAX_HAZARD_PINS || (light && !onRoute.contains(cam.id)))) continue;
            int key = listKey(cam);
            String emoji = pinSymbol(cam);
            boolean both = !waze.isEmpty() && wazeHas(cam, waze);
            // What the pin shows: its list and symbol, the language, the "new" mark, a reported camera's age, Waze too.
            String look = key + "|" + emoji + "|" + GERMAN + "|" + Fr.ON + "|" + NEW + (fixed(cam) ? "" : "|" + minute) + (both ? "|w" : "");
            Object[] made = was.get(cam.id);
            Object item;
            if (made != null && ((Cam) made[0]).id == cam.id && look.equals(made[1])) {
                item = made[2];
            } else {
                String listId = "tro123n:blitzer:" + key + ":" + Integer.toHexString(emoji.hashCode());
                Object list = lists.get(listId);
                if (list == null && !lists.containsKey(listId)) {
                    // The symbol is part of the id: a new symbol is a new list, never one Maps kept with the old one.
                    list = Pins.listInfo(listId, "CUSTOM", "Blitzer.de · " + listName(cam), emoji);
                    lists.put(listId, list);
                }
                String title = pinTitle(cam), more = details(cam);
                if (both) {
                    title += " · + Waze";
                    more += t(" · auch bei Waze gemeldet", " · reported on Waze too");
                }
                item = Pins.item(0, 0, cam.lat, cam.lng, title, more, 0, list, false);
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
        Set<Long> ids = new HashSet<>(), spots = new HashSet<>();
        if (routeLive()) {
            // While navigating the route you are on; before, every route offered.
            List<Route> routes = new ArrayList<>();
            Route mine = route();
            if (mine != null) routes.add(mine);
            if (!Gps.navigatingNow()) for (Route o : ROUTES) if (o != mine) routes.add(o);
            for (Route r : routes) {
                for (Cam cam : r.cams.values()) {
                    if (picked.size() >= MAX_ROUTE_PINS) break;
                    if (shown(cam) && !repeated(cam, spots) && ids.add(cam.id)) picked.add(cam);
                }
            }
        }
        View v = currentView();
        if (!Double.isNaN(placeLat) && System.currentTimeMillis() - placeAt < PLACE_KEEP) nearest(picked, ids, spots, placeLat, placeLng, 0.4, 300);
        if (v != null) {
            double r = Math.max(0.15, Math.min(2.0, Math.max(v.latSpan, v.lngSpan))), step = r / 4;
            nearest(picked, ids, spots, Math.round(v.lat / step) * step, Math.round(v.lng / step) * step, r, MAX_PINS);
        }
        if (!Double.isNaN(gpsLat)) {
            double r = (Math.max(1, Gps.RING) + 1) * TILE, step = 0.02;
            nearest(picked, ids, spots, Math.round(gpsLat / step) * step, Math.round(gpsLng / step) * step, r, MAX_PINS);
        }
        return picked;
    }

    /** Which cameras, in which order: what decides whether the pins need drawing again (not the objects: new data
     * brings new objects for the same cameras). */
    private static long signature(List<Cam> picked) {
        long h = 1125899906842597L ^ picked.size() ^ (pinMinute() * 0x632BE59BD9B4E019L);
        for (Cam cam : picked) h = h * 31 + cam.id * 0x9E3779B97F4A7C15L + pinSymbol(cam).hashCode();
        return h;
    }

    /**
     * At most this many pins: while navigating Maps redraws its map every frame (tilted, turning), and labelling
     * two thousand pins there made it stutter -- the route's own and the nearest 600 then.
     */
    private static int pinCap() {
        return Gps.navigatingNow() ? MAX_ROUTE_PINS + 600 : MAX_PINS;
    }

    /** At least this long between two pin lists: longer while navigating, when Maps is busiest. */
    private static long pinGap() {
        return Gps.navigatingNow() ? 10_000L : 1500L;
    }

    /** The minute a reported camera's age on its pin counts in: every 5 minutes while navigating. */
    private static long pinMinute() {
        long m = System.currentTimeMillis() / 60_000L;
        return Gps.navigatingNow() ? m / 5 * 5 : m;
    }

    /** The pins made last, by camera: kept while the camera and its look stay (fewer objects, no stutter). */
    private static volatile Map<Long, Object[]> ITEMS = new HashMap<>();

    /** How many pins Maps got in its last draw. */
    static int pinnedCount() {
        return ITEMS.size();
    }

    /** The cameras and hazards handed to Maps as pins in its last draw (PinTaps finds a tapped one among them). */
    static List<Cam> pinnedCams() {
        List<Cam> out = new ArrayList<>();
        for (Object[] o : ITEMS.values()) out.add((Cam) o[0]);
        return out;
    }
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
        Hooks.used(Hooks.ZOOM);
        if (item == null) return zoom;
        Object key = pinKeyOf(item);
        if (key == null || !pinKeys.contains(key)) return zoom;
        labelled++;
        return PIN_ZOOMS[Math.max(0, Math.min(PIN_ZOOMS.length - 1, PIN_ZOOM))];
    }

    /** Whether Maps' place [item] (or its copy) is one of the pins handed to Maps. */
    static boolean isPin(Object item) {
        if (item == null) return false;
        Object key = pinKeyOf(item);
        return key != null && pinKeys.contains(key);
    }

    /** How often Maps' own label builder took up one of our pins (racy, for the log and the tests). */
    private static volatile int labelled;

    static int drawnNow() {
        return drawn;
    }

    static int labelled() {
        return labelled;
    }

    /**
     * From the patched personal place labels: Maps' cap on labels per square of the map, raised by the number of
     * our pins -- zoomed out, a square holds many of them; Maps' own places keep their share.
     */
    public static int labelCap(int cap) {
        Hooks.used(Hooks.ZOOM);
        return cap <= 0 || !MAP ? cap : cap + Math.max(0, drawn);
    }

    /** Adds to [picked] up to [quota] shown cameras and hazards within [radius] degrees of [lat],[lng], nearest first. */
    private static void nearest(List<Cam> picked, Set<Long> ids, Set<Long> spots, double lat, double lng, double radius, int quota) {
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
            if (added >= quota || picked.size() >= pinCap()) break;
            if (ids.contains(cam.id) || repeated(cam, spots)) continue;
            ids.add(cam.id);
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

    /**
     * New data: the button and the route's cameras again, the pins only if other cameras (or other looks) belong on
     * them now -- every new list has Maps label every pin anew, and while navigating that makes the map stutter.
     */
    static void dataRedraw() {
        DATA++;
        BlitzerBanner.dataChanged();
        schedulePins();
    }

    /** The settings changed: the button, the route's cameras and the pins, again. */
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
            MAIN.postDelayed(PINS, Math.max(150, pinGap() - (queuedAt - lastRedraw)));
        });
    }

    /**
     * Has Maps draw the pins again -- at most every 1.5 s, not while the map is moving (Maps makes every pin label
     * anew then, and the map would stutter), and only when something on them changed.
     */
    private static final Runnable PINS = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            if (!pinsForced && now - lastRedraw < pinGap()) {
                MAIN.postDelayed(this, pinGap() - (now - lastRedraw));
                return;
            }
            if (now - mapMovedAt() < 400 && now - queuedAt < 4000) {
                MAIN.postDelayed(this, 250);
                return;
            }
            pinsQueued = false;
            boolean forced = pinsForced;
            pinsForced = false;
            BlitzerLines.update();
            // While NavPins draws the pins over the navigation map, Maps holds none of them: having Maps lay out all its
            // places again would change nothing but cost it a stutter, every few seconds of the drive. (NavPins has Maps
            // draw them again itself as it starts and stops.)
            if (!forced && NavPins.drawing()) return;
            try {
                if (!forced && MAP && lastPins != 0 && signature(pick()) == lastPins) return;
            } catch (Throwable t) {
                log("pins: " + t);
            }
            lastRedraw = now;
            Pins.refresh();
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
            case G_MOBILE: return Camera.MOBILE;
            case G_TRAILER: return Camera.SEMI;
            case G_RED: return Camera.RED_LIGHT;
            case G_SECTION: return Camera.AVERAGE;
            case G_POLICE: return Camera.CHECK;
            default: return Camera.SPEED;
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
        if ("vwd".equals(cam.code)) {
            // A traffic message: the symbol of what it is about (roadworks, an accident, a closure ...).
            String symbol = cam.symbol;
            if (symbol == null) cam.symbol = symbol = BlitzerText.trafficSymbol(cam.note);
            return symbol;
        }
        if (cam.hazard()) return HAZARD_EMOJI[cam.group - 100];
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

    // ---- Waze besides -------------------------------------------------------------------------------

    /** Whether a Waze alert of [wazeKind] (WazeAlerts' kinds) is the same as Blitzer.de's [cam]: police, a camera, a jam ... */
    static boolean sameAsWaze(Cam cam, int wazeKind) {
        switch (wazeKind) {
            case WazeAlerts.POLICE: return !cam.hazard() && !fixed(cam);
            case WazeAlerts.CAMERA: return !cam.hazard();
            case WazeAlerts.JAM: return "20".equals(cam.code);
            case WazeAlerts.CRASH: return "21".equals(cam.code);
            case WazeAlerts.HAZARD: return "23".equals(cam.code) || "24".equals(cam.code) || "25".equals(cam.code) || "29".equals(cam.code);
            case WazeAlerts.CLOSURE: return "closure".equals(cam.code) || "22".equals(cam.code) || "26".equals(cam.code) || "vwd".equals(cam.code);
            default: return false;
        }
    }

    /** How far apart Waze's and Blitzer.de's report of the same thing may be: a jam's end moves, a closure is long. */
    private static double sameWithin(int wazeKind) {
        return wazeKind == WazeAlerts.JAM ? 400 : wazeKind == WazeAlerts.CLOSURE ? 250 : 150;
    }

    /** Blitzer.de's report of what a Waze alert of [wazeKind] at [lat],[lng] says, shown on the map; null when it has none. */
    static Cam blitzerFor(double lat, double lng, int wazeKind) {
        if (!ON) return null;
        double within = sameWithin(wazeKind);
        Set<Long> keys = new LinkedHashSet<>();
        ring(keys, lat, lng, 1);
        for (long key : keys) {
            for (Cam cam : merged(key)) {
                if (Math.abs(cam.lat - lat) > 0.005 || !sameAsWaze(cam, wazeKind) || !shown(cam)) continue;
                if (metres(lat, lng, cam.lat, cam.lng) <= within) return cam;
            }
        }
        return null;
    }

    /** Whether Waze reports [cam] too (its pin then says so, and Waze's own pin is left out). */
    private static boolean wazeHas(Cam cam, List<WazeAlerts.Alert> waze) {
        for (WazeAlerts.Alert a : waze) {
            if (Math.abs(a.lat - cam.lat) > 0.005 || !sameAsWaze(cam, a.kind)) continue;
            if (metres(a.lat, a.lng, cam.lat, cam.lng) <= sameWithin(a.kind)) return true;
        }
        return false;
    }

    /** "Mobiler Blitzer · 50 km/h", "Stauende", "Stau · +12 Min." (as Blitzer.de's app: the delay). */
    static String title(Cam cam) {
        if ("20".equals(cam.code) && cam.delay >= 60) return t("Stau · ", "Jam · ") + BlitzerText.delay(cam.delay, GERMAN);
        return cam.vmax > 0 && !cam.hazard() ? nameOf(cam) + " · " + cam.vmax + " km/h" : nameOf(cam);
    }

    static String pinTitle(Cam cam) {
        return NEW && isNew(cam) ? "🆕 " + title(cam) : title(cam);
    }

    /**
     * What a tapped pin says under its name: "Blitzer.de · gemeldet 06:25 (vor 17 Min.) · bestätigt 06:42 ·
     * Franz-Lenze-Straße, Duisburg"; a closure "gesperrt seit 26.10.2026 · Vollgesperrt · bis 20.12.2026"; a fixed
     * camera "fest · Ecke August-Thyssen-Straße, PoliScan, 6-22 Uhr 50 km/h ...".
     */
    static String details(Cam cam) {
        StringBuilder b = new StringBuilder("Blitzer.de");
        String when = times(cam);
        if (!when.isEmpty()) b.append(" · ").append(when);
        else if (fixed(cam)) b.append(" · ").append(t("fest", "fixed"));
        if (cam.confirmed && !fixed(cam) && !cam.hazard() && cam.confirmedAt == 0) b.append(" · ").append(t("bestätigt", "confirmed"));
        if (cam.km > 0) b.append(" · ").append(distance(cam.km * 1000)).append(t(" Stau", " jam"));
        if (!cam.desc.isEmpty()) b.append(" · ").append(cam.desc);
        if (!cam.note.isEmpty()) b.append(" · ").append(cam.note);
        else if (!cam.where.isEmpty()) b.append(" · ").append(cam.where);
        return b.toString();
    }

    /**
     * When it was added and last confirmed: "gemeldet 06:25 (vor 17 Min.) · bestätigt 06:42"; a closure "gesperrt
     * seit 26.10.2026"; "" for what Blitzer.de gives no times for (fixed cameras).
     */
    static String times(Cam cam) {
        StringBuilder b = new StringBuilder();
        if ("closure".equals(cam.code) && cam.from > 0) {
            b.append(t("gesperrt seit ", "closed since ")).append(calendarDate("d.M.yyyy", cam.from));
        } else if (cam.reported > 0 && !fixed(cam)) {
            b.append(t("gemeldet ", "reported ")).append(stamp(cam.reported)).append(since(cam.reported));
        }
        if (cam.confirmedAt > 0 && !fixed(cam) && cam.confirmedAt - cam.reported > 60_000L) {
            if (b.length() > 0) b.append(" · ");
            b.append(t("bestätigt ", "confirmed ")).append(stamp(cam.confirmedAt));
        }
        return b.toString();
    }

    /**
     * A closure's day ("2026-10-26" from Blitzer.de, read as midnight in Germany) as it was given: in German time, so
     * it is the same day on a phone set to another zone.
     */
    static String calendarDate(String pattern, long at) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ROOT);
        f.setTimeZone(BlitzerText.BERLIN);
        return f.format(new Date(at));
    }

    /** "gemeldet 06:25" for the warning's short line; "seit 26.10." for a closure; "" without a time. */
    static String shortTime(Cam cam) {
        if ("closure".equals(cam.code) && cam.from > 0) return t("seit ", "since ") + calendarDate("d.M.", cam.from);
        if (cam.reported <= 0 || fixed(cam)) return "";
        long last = Math.max(cam.reported, cam.confirmedAt);
        return (last > cam.reported + 60_000L ? t("bestätigt ", "confirmed ") : t("gemeldet ", "reported ")) + stamp(last) + since(last);
    }

    /** " (vor 17 Min.)", " (vor 3 Std.)"; "" for a day or more (the date says it). */
    private static String since(long at) {
        return System.currentTimeMillis() - at < 24 * 3600_000L ? " (" + ago(at) + ")" : "";
    }

    /** A time of day for today, "gestern 22:10", else "28.11. 14:10". */
    static String stamp(long at) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(at);
        String clock = String.format(Locale.ROOT, "%02d:%02d", then.get(Calendar.HOUR_OF_DAY), then.get(Calendar.MINUTE));
        // Days between the two dates by their midnights (a leap year's 366th day, a summer-time night of 23 hours).
        Calendar a = (Calendar) now.clone(), b = (Calendar) then.clone();
        for (Calendar k : new Calendar[]{a, b}) {
            k.set(Calendar.HOUR_OF_DAY, 0);
            k.set(Calendar.MINUTE, 0);
            k.set(Calendar.SECOND, 0);
            k.set(Calendar.MILLISECOND, 0);
        }
        int days = (int) Math.round((a.getTimeInMillis() - b.getTimeInMillis()) / 86_400_000.0);
        if (days == 0) return clock;
        if (days == 1) return t("gestern ", "yesterday ") + clock;
        return then.get(Calendar.DAY_OF_MONTH) + "." + (then.get(Calendar.MONTH) + 1) + ". " + clock;
    }

    static String ago(long at) {
        long min = Math.max(0, (System.currentTimeMillis() - at) / 60_000L);
        if (min < 1) return t("gerade eben", "just now");
        if (min < 60) return f("vor %s Min.", "%s min ago", min);
        if (min < 24 * 60) return f("vor %s Std.", "%s h ago", min / 60);
        return new SimpleDateFormat("d.M.", Locale.ROOT).format(new Date(at));
    }

    /** "350 m", "1,2 km" (German) or "1.2 km". */
    static String distance(double metres) {
        String d = distanceText(metres);
        return GERMAN ? d.replace('.', ',') : d;
    }

    /** "450 m", "1.2 km": rounded to 10 m below a kilometre, at least 10 m. */
    static String distanceText(double m) {
        if (m < 1000) return Math.max(10, Math.round(m / 10) * 10) + " m";
        return String.format(Locale.US, "%.1f km", m / 1000);
    }

    static String clock(long at) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(at);
        return String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }

    // ---- Maps open or not --------------------------------------------------------------------------

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!ON || !Gps.foreground()) return;
            pump();
            MAIN.postDelayed(this, LIVE ? 10_000L : 30_000L);
        }
    };

    private static final Runnable VIEW_POLL = new Runnable() {
        @Override public void run() {
            if (!ON || !FOLLOW || !Gps.foreground()) return;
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
            if (!ON || !Gps.foreground()) return;
            MAIN.post(TICK);
            if (FOLLOW) MAIN.postDelayed(VIEW_POLL, 500L);
        });
    }

    /** From SpeedCameras' lifecycle (main thread): the screen the cards go on; background warnings when the last one goes. */
    static void activity(Activity a, boolean resumed) {
        BlitzerBanner.activity(a, resumed);
        if (resumed) watchNetwork(a);
        if (resumed) {
            // The screen-off guard starts while Maps is in front (Android allows it from here, location included).
            if (Pocket.on()) Pocket.mapsInFront(a);
            else BlitzerService.stop(a);
        } else if (Gps.resumedCount() == 0) {
            if (BlitzerService.running && BlitzerService.guard) Pocket.mapsLeft();
            // The drive mode warns on in the background like a navigation (until 20 minutes without moving) -- when
            // there is anything to warn about: with the notes on the way off, no GPS in the background for nothing.
            else if ((SERVICE || (Drive.on() && ALERT && !BlitzerWarn.countryMuted())) && !Gps.navigatingNow()) BlitzerService.start(a, false);
        }
        if (resumed) Drive.resumed();
    }

    /** Seconds to wait after the 1st, 2nd, ... failed request in a row. */
    private static final long[] BACKOFF_S = {5, 10, 20, 40, 60, 120, 180, 300};
    private static boolean netWatched;

    /** Android's network back (out of a tunnel, wifi to mobile): what failed is asked again at once, not after its wait. */
    static void watchNetwork(Context c) {
        if (netWatched || android.os.Build.VERSION.SDK_INT < 24) return;
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            cm.registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) {
                    MAIN.postDelayed(BlitzerDe::networkBack, 1500);
                }
            });
            netWatched = true;
        } catch (Throwable t) {
            log("network watch: " + t);
        }
    }

    private static void networkBack() {
        if (!ON || retryAt <= System.currentTimeMillis() || budgetPause || (lastError != null && lastError.startsWith("HTTP 429"))) return;
        log("network back: asking again now");
        retryNow();
    }

    /** Tapped on the page: ask again now. */
    static void retryNow() {
        // The request limit is blitzer.de's: never past it -- neither ours nor its own "too many requests" (429), which
        // a tap again and again would only make longer.
        boolean told = lastError != null && lastError.startsWith("HTTP 429");
        if (!budgetPause && !told) retryAt = 0;
        failures = 0;
        lastPump = 0;
        pump();
    }

    /**
     * The Blitzer button tapped: what the map shows and what is around you, everything, again now (within the
     * request limit), and the route ahead.
     */
    static void refreshNow() {
        if (!ON) return;
        View v = currentView();
        List<double[]> boxes = new ArrayList<>();
        if (v != null) {
            // What the screen shows, at any zoom (far out: the middle of it, up to about 90 km across).
            double hs = Math.min(0.4, v.latSpan * 0.6), hw = Math.min(0.6, v.lngSpan * 0.6);
            boxes.add(new double[]{v.lat - hs, v.lng - hw, v.lat + hs, v.lng + hw});
            searchLat = v.lat;
            searchLng = v.lng;
            searchRing = (int) Math.max(1, Math.min(3, Math.ceil(Math.max(v.latSpan, v.lngSpan) / 2 / TILE)));
            searchAt = System.currentTimeMillis();
        }
        refreshAt = System.currentTimeMillis();
        if (!Double.isNaN(gpsLat)) {
            double dLat = 0.02, dLng = 0.02 / Math.max(0.3, Math.cos(Math.toRadians(gpsLat)));
            boxes.add(new double[]{gpsLat - dLat, gpsLng - dLng, gpsLat + dLat, gpsLng + dLng});
        }
        // With a route, its next 15 km as well: what the card's dot and its "Route frei" go by then.
        Route r = routeLive() ? route() : null;
        List<double[]> ahead = new ArrayList<>();
        if (r != null) {
            double at = Math.max(0, BlitzerWarn.progressOn(r));
            ahead = routeBoxes(r.line, r.cum, at, at + NEAR_M, 3_000);
        }
        for (double[] b : boxes) expire(b);
        for (double[] b : ahead) expire(b);
        if (!ahead.isEmpty()) lastPump = 0;
        // Farther out than a city the view is not asked for by itself (only its whole squares, slowly): the tap asks
        // for what comes and goes in it now, two levels of quarters deep (Blitzer.de's groups left beyond that are added
        // as they come) -- quick enough to be done in half a minute, and what the check below waits for.
        if (v != null && v.zoom < LIVE_ZOOM && !boxes.isEmpty()) {
            expireSquares(boxes.get(0));   // what the freshness line goes by out there
            long now = System.currentTimeMillis();
            double[] cells = staleCells(boxes.get(0), false, 1, now);
            if (cells != null) {
                int family = LIVE ? F_LIVE : F_ALL;
                markPending(cells, family, now + 180_000L);
                List<Job> add = new ArrayList<>();
                add.add(new Job(family, P_VIEW, K_VIEW, cells, 2, -1));
                enqueue(add);
            }
        }
        log("refresh now");
        retryNow();
    }

    /** When the last request was answered (System.currentTimeMillis(), 0: none yet): the card's refresh sees progress. */
    static long lastAnswerAt() {
        return lastSuccess;
    }

    /** What comes and goes in the cells of [box] is wanted again: asked for at the next pump. */
    private static void expire(double[] box) {
        long y0 = (long) Math.floor((box[0] + 90) / CELL), y1 = (long) Math.floor((box[2] + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((box[1] + 180) / CELL), x1 = (long) Math.floor((box[3] + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 20_000) return;
        long now = System.currentTimeMillis();
        if (ALL_WANTED.size() > 50_000) ALL_WANTED.clear();
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                long[] c = CELLS.get(cellKey(y, x));
                if (c == null) CELLS.put(cellKey(y, x), c = new long[5]);
                c[2] = 0;
                c[3] = 0;
                c[4] = now;
                // Everything, not only what comes and goes: fixed cameras and roadworks too, so the time the card
                // shows afterwards is the tap's -- not a whole download of half an hour ago.
                ALL_WANTED.put(cellKey(y, x), now);
            }
        }
    }

    /** Far out (the map goes by whole squares there): the squares of [box] wanted again, everything (the refresh button). */
    private static void expireSquares(double[] box) {
        long a = tile(box[0], box[1]), b = tile(box[2] - 1e-9, box[3] - 1e-9);
        long ty0 = a >>> 32, ty1 = b >>> 32, tx0 = a & 0xffffffffL, tx1 = b & 0xffffffffL;
        if ((ty1 - ty0 + 1) * (tx1 - tx0 + 1) > 64) return;
        long now = System.currentTimeMillis();
        if (TILE_WANTED.size() > 5_000) TILE_WANTED.clear();
        for (long y = ty0; y <= ty1; y++) for (long x = tx0; x <= tx1; x++) TILE_WANTED.put(y << 32 | x, now);
    }

    /**
     * One short line for the Blitzer button, what is going on: "⟳ lädt …" while the map's view, your surroundings or
     * the route just ahead are being downloaded, "✓ aktuell" when they were within two minutes (else the time of their
     * last download), "⏸ Limit, weiter in 40 s" during blitzer.de's request limit, "⚠️ offline, neu in 30 s".
     */
    /** When the card's refresh button was last tapped (System.currentTimeMillis()). */
    static volatile long refreshAt;

    /** For the card's refresh button: whether what it asked for is still being downloaded. */
    static boolean refreshing() {
        int q;
        synchronized (QUEUE) {
            q = QUEUE.size();
        }
        return ON && (q > 0 || asking != null || loadingNear()) && retryAt <= System.currentTimeMillis();
    }

    /** Whether what the screen shows (else around you) was all downloaded at or after [at]. */
    static boolean refreshedSince(long at) {
        if (!ON) return true;
        if (retryAt > System.currentTimeMillis()) return false;   // offline or at the limit: not refreshed (the card says why)
        double[] near = nearBox();
        View v = currentView();
        if (v != null) {
            // The part of the view the tap asked for (refreshNow: at most about 90 km across).
            double hs = Math.min(0.4, v.latSpan * 0.5), hw = Math.min(0.6, v.lngSpan * 0.5);
            near = new double[]{v.lat - hs, v.lng - hw, v.lat + hs, v.lng + hw};
        }
        return near == null || freshAt(near) >= at;
    }

    /** What the card's freshness line can say, truthfully (freshness). */
    static final int FRESH_NONE = 0, FRESH_OFFLINE = 1, FRESH_LIMIT = 2, FRESH_LOADING = 3, FRESH_NOW = 4, FRESH_OLDER = 5,
            FRESH_PARTLY = 6, FRESH_FAR = 7;
    /** "aktuell": every part of it downloaded within this long. */
    static final long FRESH_MS = 2 * 60_000L;

    /**
     * How fresh what the card shows is: {FRESH_*, a time}. It is about the map's view (from a city's zoom in; farther
     * out its squares, never "aktuell"), else about your surroundings. FRESH_NOW only when every cell of it was answered
     * whole within two minutes -- what comes and goes, and everything else within its own interval too -- and no error
     * since (a refresh on its way changes nothing about that); FRESH_OLDER with the oldest answer's time; FRESH_PARTLY where
     * Blitzer.de still grouped points (or a part was never answered); FRESH_OFFLINE / FRESH_LIMIT with the next try.
     */
    static long[] freshness() {
        return freshnessOf(false, false);
    }

    /**
     * As freshness(); [anyway]: what is loaded is looked at also while a retry waits (offline, the limit) -- for the
     * card, which tells "aktuell" truthfully then too: nothing missing for what you see, the limit does not matter.
     * [aroundYou]: what is around you rather than what the map shows (navigating: the map may be moved elsewhere).
     */
    private static long[] freshnessOf(boolean anyway, boolean aroundYou) {
        if (!ON) return new long[]{FRESH_NONE, 0};
        long now = System.currentTimeMillis();
        if (retryAt > now && !anyway) {
            boolean limit = budgetPause || (lastError != null && lastError.startsWith("HTTP 429"));
            return new long[]{limit ? FRESH_LIMIT : FRESH_OFFLINE, retryAt};
        }
        View v = aroundYou && !Double.isNaN(gpsLat) ? null : currentView();
        double[] box;
        boolean cells;
        if (v != null) {
            if (v.zoom < MIN_LOAD_ZOOM) return new long[]{FRESH_FAR, 0};
            double hs = v.latSpan * 0.5, hw = v.lngSpan * 0.5;
            box = new double[]{v.lat - hs, v.lng - hw, v.lat + hs, v.lng + hw};
            cells = v.zoom >= LIVE_ZOOM;
        } else if (!Double.isNaN(gpsLat)) {
            double dLat = 0.02, dLng = 0.02 / Math.max(0.3, Math.cos(Math.toRadians(gpsLat)));
            box = new double[]{gpsLat - dLat, gpsLng - dLng, gpsLat + dLat, gpsLng + dLng};
            cells = true;
        } else {
            return new long[]{lastSuccess == 0 ? FRESH_LOADING : FRESH_NONE, 0};
        }
        boolean loading = loadingIn(box);
        CellCount n = new CellCount();
        boolean never = false, onItsWay = false;
        if (cells) {
            long y0 = (long) Math.floor((box[0] + 90) / CELL), y1 = (long) Math.floor((box[2] + 90) / CELL - 1e-9);
            long x0 = (long) Math.floor((box[1] + 180) / CELL), x1 = (long) Math.floor((box[3] + 180) / CELL - 1e-9);
            if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 6_000) {
                cells = false;
            } else {
                for (long y = y0; y <= y1; y++) {
                    for (long x = x0; x <= x1; x++) countCell(n, y, x, now);
                }
            }
        }
        long oldest = n.oldest;
        if (!cells) {
            // Far out: its whole squares (never "aktuell": what comes and goes is not asked for there).
            long a = tile(box[0], box[1]), b = tile(box[2] - 1e-9, box[3] - 1e-9);
            long ty0 = a >>> 32, ty1 = b >>> 32, tx0 = a & 0xffffffffL, tx1 = b & 0xffffffffL;
            if ((ty1 - ty0 + 1) * (tx1 - tx0 + 1) > 400) return new long[]{FRESH_FAR, 0};
            for (long y = ty0; y <= ty1; y++) {
                for (long x = tx0; x <= tx1; x++) {
                    Long at = FETCHED.get(y << 32 | x);
                    if (at == null) {
                        never = true;
                        if (QUEUED_BLOCKS.contains(block(y << 32 | x))) onItsWay = true;
                    } else {
                        oldest = Math.min(oldest, at);
                    }
                }
            }
            if (never) return new long[]{loading || onItsWay ? FRESH_LOADING : FRESH_PARTLY, 0};
            return new long[]{loading ? FRESH_LOADING : FRESH_OLDER, oldest};
        }
        freshCells = n.nCells;
        freshNever = n.nNever;
        freshPartly = n.nPartly;
        freshPending = n.nPending;
        return judge(n, loading, v != null && SystemClock.uptimeMillis() - v.at < 2000, now);
    }

    /**
     * What a set of the live grid's cells comes to ({FRESH_*, time}). Every cell downloaded whole within two minutes:
     * "aktuell", true even while the next refresh runs. A few cells (a tenth at most) where Blitzer.de still grouped
     * points at the deepest level asked do not make it "partly": everything else is there, and those groups are not
     * wrong, only not opened up. [justMoved]: a part never asked for yet is about to be (the map just moved there).
     */
    private static long[] judge(CellCount n, boolean loading, boolean justMoved, long now) {
        boolean fewGroups = n.partly && n.nPartly * 10 <= n.nCells;
        boolean complete = !n.never && (!n.partly || fewGroups) && !n.onItsWay && n.oldest != Long.MAX_VALUE;
        if (complete && now - n.oldest < FRESH_MS) return new long[]{FRESH_NOW, n.oldest};
        if (loading || n.onItsWay) return new long[]{FRESH_LOADING, 0};
        if (n.never && !n.partly && justMoved) return new long[]{FRESH_LOADING, 0};
        if (n.never || (n.partly && !fewGroups)) return new long[]{FRESH_PARTLY, n.oldest == Long.MAX_VALUE ? 0 : n.oldest};
        return new long[]{FRESH_OLDER, n.oldest};
    }

    /** What the live grid's cells looked at say: never downloaded whole, only in groups, on their way, the oldest answer. */
    private static final class CellCount {
        long oldest = Long.MAX_VALUE;
        boolean never, partly, onItsWay;
        int nCells, nNever, nPartly, nPending;
    }

    /** Cell [y], [x] of the live grid counted into [n]. */
    private static void countCell(CellCount n, long y, long x, long now) {
        long key = cellKey(y, x);
        long[] c = CELLS.get(key);
        Long wa = WHOLE_ALL.get(key), wl = WHOLE_LIVE.get(key), pa = PART_ALL.get(key), pl = PART_LIVE.get(key);
        long whole = wa == null ? 0 : wa, part = pa == null ? 0 : pa;
        long all = Math.max(whole, part);
        long any = Math.max(all, Math.max(wl == null ? 0 : wl, pl == null ? 0 : pl));
        if (part > whole) {
            // Refreshed, only with groups left at a very busy spot: as fresh as that answer, counted as such.
            n.partly = true;
            n.nPartly++;
        }
        boolean pending = c != null && (c[2] > now || c[3] > now);
        n.nCells++;
        if (all <= 0) {
            // Never downloaded whole: on its way, answered with groups left, or not at all.
            boolean answered = any > 0 || (c != null && (c[0] > 0 || c[1] > 0)) || FETCHED.containsKey((y >> 4) << 32 | (x >> 4));
            if (pending) {
                n.onItsWay = true;
                n.nPending++;
            } else if (answered) {
                n.partly = true;
                n.nPartly++;
            } else {
                n.never = true;
                n.nNever++;
            }
            return;
        }
        // What comes and goes counts as fresh only while everything else is not overdue either.
        long at = now - all <= TTL + 60_000L ? any : all;
        n.oldest = Math.min(n.oldest, at);
    }

    /** Up to this old, what the card shows counts as fresh: its dot is green ("aktuell", "Stand 22:51"). */
    static final long GREEN_MS = 5 * 60_000L;

    /** The next stretch of the route (metres) looked at by the live grid's cells: what the warnings come from. */
    static final double NEAR_M = 15_000;

    /**
     * For the card, truthfully: how fresh what matters now is -- {FRESH_*, time}. On the map, what you see (or around
     * you). Choosing a route ([choosing]): the route -- its first 15 km cell by cell, all of it square by square.
     * Navigating ([driving]): the next 15 km of the route and what is around you. Offline or at the limit, that is said
     * only when it leaves something of it missing or old (the time of the next try then); all of it there and fresh,
     * it is "aktuell" -- the limit holds back nothing that matters.
     */
    static long[] cardFreshness(boolean choosing, boolean driving) {
        if (!ON) return new long[]{FRESH_NONE, 0};
        long now = System.currentTimeMillis();
        long[] f;
        List<Route> offered = ROUTES;
        // Choosing: the route tapped (first in the list); else the one you are on.
        Route r = !routeLive() ? null : choosing && !offered.isEmpty() ? offered.get(0) : route();
        if (choosing && r != null) {
            f = routeFreshness(r, 0, true);
        } else if (driving && r != null) {
            long[] around = freshnessOf(true, true);
            long[] ahead = routeFreshness(r, Math.max(0, BlitzerWarn.progressOn(r)), false);
            f = around[0] == FRESH_FAR || around[0] == FRESH_NONE ? ahead : worse(around, ahead);
        } else {
            f = freshnessOf(true, false);
        }
        if (retryAt > now && !green(f, now)) {
            boolean limit = budgetPause || (lastError != null && lastError.startsWith("HTTP 429"));
            return new long[]{limit ? FRESH_LIMIT : FRESH_OFFLINE, retryAt};
        }
        return f;
    }

    /** Whether [f] (cardFreshness) is fresh enough for a green dot: all of it there, at most GREEN_MS old. */
    static boolean green(long[] f, long now) {
        return f[0] == FRESH_NOW || (f[0] == FRESH_OLDER && now - f[1] < GREEN_MS);
    }

    /** The worse of two freshnesses: loading or missing parts over old ones, the older time of two. */
    private static long[] worse(long[] a, long[] b) {
        int ra = rank(a[0]), rb = rank(b[0]);
        if (ra != rb) return ra > rb ? a : b;
        if (a[0] == FRESH_OLDER || a[0] == FRESH_NOW) return a[1] <= b[1] ? a : b;
        return a;
    }

    private static int rank(long state) {
        if (state == FRESH_NOW) return 0;
        if (state == FRESH_OLDER) return 1;
        if (state == FRESH_LOADING) return 2;
        if (state == FRESH_PARTLY) return 3;
        if (state == FRESH_FAR) return 4;
        return 5;
    }

    /**
     * How fresh route [r] is from [from] metres along it: its next 15 km by the live grid's cells (as the view is
     * judged), and -- [whole] -- every square of the rest downloaded within the route's refresh too. {FRESH_*, time}.
     */
    static long[] routeFreshness(Route r, double from, boolean whole) {
        long now = System.currentTimeMillis();
        if (r == null) return new long[]{FRESH_NONE, 0};
        double[] line = r.line, cum = r.cum;
        int n = Math.min(line.length / 2, cum.length);
        if (n < 2) return new long[]{FRESH_NONE, 0};
        double start = Math.max(0, from), near = start + NEAR_M;
        CellCount cells = new CellCount();
        Set<Long> seenCells = new HashSet<>(), seenTiles = new HashSet<>();
        boolean missing = false, queued = false;
        long tilesOldest = Long.MAX_VALUE;
        int i = 0;
        while (i + 1 < n && cum[i + 1] < start) i++;
        for (; i + 1 < n; i++) {
            double a = cum[i], b = cum[i + 1];
            if (a > near && !whole) break;
            int steps = Math.max(1, (int) Math.ceil((b - a) / 400));
            for (int k = 0; k <= steps; k++) {
                double f = (double) k / steps, along = a + (b - a) * f;
                if (along < start - 1) continue;
                double lat = line[2 * i] + (line[2 * i + 2] - line[2 * i]) * f, lng = line[2 * i + 1] + (line[2 * i + 3] - line[2 * i + 1]) * f;
                if (along <= near) {
                    long cy = (long) Math.floor((lat + 90) / CELL), cx = (long) Math.floor((lng + 180) / CELL);
                    if (seenCells.add(cellKey(cy, cx))) countCell(cells, cy, cx, now);
                }
                if (whole) {
                    long t = tile(lat, lng);
                    if (seenTiles.add(t)) {
                        Long at = FETCHED.get(t);
                        if (at == null || now - at >= ROUTE_REFETCH) {
                            missing = true;
                            if (QUEUED_BLOCKS.contains(block(t))) queued = true;
                        } else {
                            tilesOldest = Math.min(tilesOldest, at);
                        }
                    }
                }
            }
        }
        if (cells.nCells == 0 && !whole) return new long[]{FRESH_NONE, 0};
        boolean loading = false;
        if (cells.nCells > 0 && (cells.never || cells.onItsWay)) {
            double[] box = routeBox(line, cum, start, near);
            loading = box != null && loadingIn(box);
        }
        long[] f = cells.nCells > 0 ? judge(cells, loading, false, now) : new long[]{FRESH_NOW, now};
        if (missing) return worse(f, new long[]{queued ? FRESH_LOADING : FRESH_PARTLY, 0});
        return f;
    }

    /** The box (s, w, n, e) round the stretch of [line] from [from] to [to] metres along it; null when there is none. */
    private static double[] routeBox(double[] line, double[] cum, double from, double to) {
        int n = Math.min(line.length / 2, cum.length);
        double s = 90, w = 180, nn = -90, e = -180;
        boolean any = false;
        for (int i = 0; i < n; i++) {
            if (cum[i] < from - 500 || cum[i] > to + 500) continue;
            any = true;
            s = Math.min(s, line[2 * i]);
            nn = Math.max(nn, line[2 * i]);
            w = Math.min(w, line[2 * i + 1]);
            e = Math.max(e, line[2 * i + 1]);
        }
        return any ? new double[]{s, w, nn, e} : null;
    }

    /**
     * How far ahead of [from] metres route [r] is known whole (every square along it downloaded within the route's
     * refresh): the card says "Route frei" only for all of it, "Frei für 12 km" for a part. Infinity: to its end.
     */
    static double routeChecked(Route r, double from) {
        if (r == null) return 0;
        long now = System.currentTimeMillis();
        double[] line = r.line, cum = r.cum;
        int n = Math.min(line.length / 2, cum.length);
        double start = Math.max(0, from);
        int i = 0;
        while (i + 1 < n && cum[i + 1] < start) i++;
        Map<Long, Boolean> known = new HashMap<>();
        for (; i + 1 < n; i++) {
            double a = cum[i], b = cum[i + 1];
            int steps = Math.max(1, (int) Math.ceil((b - a) / 1000));
            for (int k = 0; k <= steps; k++) {
                double f = (double) k / steps, along = a + (b - a) * f;
                if (along < start - 1) continue;
                double lat = line[2 * i] + (line[2 * i + 2] - line[2 * i]) * f, lng = line[2 * i + 1] + (line[2 * i + 3] - line[2 * i + 1]) * f;
                long t = tile(lat, lng);
                Boolean ok = known.get(t);
                if (ok == null) {
                    Long at = FETCHED.get(t);
                    ok = at != null && now - at < ROUTE_REFETCH;
                    known.put(t, ok);
                }
                if (!ok) return Math.max(0, along - start);
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** The last freshness's parts of the view: all, never downloaded, only in groups, on their way (the card explains). */
    private static volatile int freshCells, freshNever, freshPartly, freshPending;

    /** Why the dot has its colour, in words (the card's status line, tapped). */
    static String freshnessWhy() {
        return why(freshness(), null);
    }

    /**
     * Why the card's dot has its colour (cardFreshness): choosing a route, about the route; navigating, about its next
     * 15 km and around you; else about what you see.
     */
    static String cardFreshnessWhy(boolean choosing, boolean driving) {
        boolean route = (choosing || driving) && routeLive();
        String what = !route ? null : choosing ? t("die ganze Route", "the whole route")
                : t("die nächsten 15 km der Route und um dich herum", "the route's next 15 km and around you");
        return why(cardFreshness(choosing, driving), what);
    }

    /** [f] (a freshness) in words; [what]: what it is about (null: what you see). */
    private static String why(long[] f, String what) {
        long now = System.currentTimeMillis();
        switch ((int) f[0]) {
            case FRESH_NOW:
            case FRESH_OLDER:
                if (green(f, now)) {
                    String w = what != null ? what : t("alles, was du siehst", "all you see");
                    return t("Grün: ", "Green: ") + w + t(" ist vollständig geladen; der älteste Teil ist ", " is loaded whole; the oldest part is ")
                            + span(now - f[1]) + t(" alt.", " old.")
                            + (retryAt > now ? t(" Blitzer.de bremst gerade die Anfragen, davon fehlt aber nichts.",
                            " Blitzer.de is slowing the requests down just now, but none of it is missing.") : "");
                }
                return t("Gelb: der älteste Teil ist von ", "Yellow: the oldest part is from ") + clock(f[1]) + " (" + span(now - f[1])
                        + t("). Mobile Blitzer, Kontrollen und Gefahren kommen jede Minute neu, feste Blitzer alle ",
                        "). Mobile cameras, checks and hazards come every minute, fixed cameras every ") + TTL / 60_000L
                        + t(" Min. – ⟳ lädt sofort.", " min -- ⟳ loads now.");
            case FRESH_LOADING:
                return t("Blau: lädt gerade", "Blue: loading") + (what == null && freshPending > 0 ? " " + freshPending + t(" Teile", " parts") : "") + " …";
            case FRESH_PARTLY: {
                if (what != null) {
                    return t("Gelb: ein Teil davon ist noch nicht geladen (", "Yellow: part of it is not loaded yet (") + what
                            + t("); er lädt, sobald Blitzer.de es zulässt – ⟳ fragt sofort.", "); it loads as soon as Blitzer.de allows -- ⟳ asks now.");
                }
                StringBuilder b = new StringBuilder(t("Gelb: nicht alles geladen – ", "Yellow: not all loaded -- "));
                if (freshPartly > 0) b.append(freshPartly).append(t(" von ", " of ")).append(freshCells)
                        .append(t(" Teilen gab Blitzer.de nur als Gruppe (zu weit herausgezoomt)", " parts Blitzer.de gave only as groups (zoomed out too far)"));
                if (freshNever > 0) b.append(freshPartly > 0 ? "; " : "").append(freshNever).append(t(" Teile noch gar nicht", " parts not yet at all"));
                return b.append(t(". Näher heranzoomen lädt sie einzeln.", ". Zoom in to load them one by one.")).toString();
            }
            case FRESH_FAR:
                return t("Grau: so weit herausgezoomt lädt Blitzer.de nichts. Näher heranzoomen oder 🔍 „In diesem Gebiet suchen“.",
                        "Grey: Blitzer.de loads nothing this far out. Zoom in, or 🔍 \"Search this area\".");
            case FRESH_LIMIT:
                return t("Gelb: Blitzer.de erlaubt nur eine bestimmte Zahl Anfragen in 5 Minuten; weiter in ",
                        "Yellow: Blitzer.de allows only so many requests in 5 minutes; again in ") + Math.max(1, (f[1] - now + 999) / 1000) + " s"
                        + (what != null ? t(". Noch nicht alles geladen: ", ". Not all loaded yet: ") + what : "") + ".";
            case FRESH_OFFLINE: {
                String e = lastError;
                return t("Rot: keine Antwort von blitzer.de", "Red: no answer from blitzer.de") + (e != null && !e.isEmpty() ? " (" + e + ")" : "")
                        + t("; neuer Versuch in ", "; again in ") + Math.max(1, (f[1] - now + 999) / 1000) + " s"
                        + (lastSuccess > 0 ? t(". Zuletzt geladen ", ". Last loaded ") + clock(lastSuccess) : "") + ".";
            }
            default:
                return "";
        }
    }

    /** "2 Min.", "45 s", "1 Std. 5 Min." -- how long [ms] is. */
    static String span(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + " s";
        long m = s / 60;
        if (m < 60) return m + t(" Min.", " min");
        return m / 60 + t(" Std. ", " h ") + (m % 60) + t(" Min.", " min");
    }

    /** The same in a line, for the Blitzer.de page. */
    static String loadLine() {
        long[] f = freshness();
        long now = System.currentTimeMillis();
        switch ((int) f[0]) {
            case FRESH_OFFLINE:
            case FRESH_LIMIT: {
                long sec = Math.max(1, (f[1] - now + 999) / 1000);
                String in = sec < 60 ? sec + " s" : (sec + 59) / 60 + " min";
                return f[0] == FRESH_LIMIT ? "⏸ " + t("Limit, weiter in ", "limit, again in ") + in : "⚠️ " + t("offline, neu in ", "offline, again in ") + in;
            }
            case FRESH_LOADING: return "⟳ " + t("lädt …", "loading …");
            case FRESH_NOW: return "✓ " + t("aktuell", "up to date");
            case FRESH_OLDER: return "✓ " + clock(f[1]);
            case FRESH_PARTLY: return "◐ " + t("nicht alles geladen", "not all loaded");
            case FRESH_FAR: return "◌ " + t("zu weit herausgezoomt", "zoomed out too far");
            default: return null;
        }
    }

    /** What the button's line is about: the map's view from a city's zoom in, else around you; null when neither is known. */
    private static double[] nearBox() {
        View v = currentView();
        if (v != null && v.zoom >= LIVE_ZOOM) {
            double hs = v.latSpan * 0.5, hw = v.lngSpan * 0.5;
            return new double[]{v.lat - hs, v.lng - hw, v.lat + hs, v.lng + hw};
        }
        if (!Double.isNaN(gpsLat)) {
            double dLat = 0.02, dLng = 0.02 / Math.max(0.3, Math.cos(Math.toRadians(gpsLat)));
            return new double[]{gpsLat - dLat, gpsLng - dLng, gpsLat + dLat, gpsLng + dLng};
        }
        return null;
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
                .append(t(" mobil)", " mobile)")).append(hazards > 0 ? f(", %s Gefahren", ", %s hazards", hazards) : "")
                .append(t(" geladen", " loaded"));
        if (lastSuccess > 0) b.append(" · ").append(t("aktualisiert ", "updated ")).append(clock(lastSuccess));
        int grouped = GROUPED_LEFT.get();
        if (grouped > 0) b.append(" · ").append(grouped).append(t(" an sehr dichten Stellen noch zusammengefasst", " still grouped at very busy spots"));
        if (asking != null) b.append(" · ").append(t("lädt von ", "downloading from ")).append(asking);
        int waiting = queued();
        if (waiting > 0) b.append(" · ").append(waiting).append(t(" Anfragen in der Warteschlange", " requests queued"));
        String line = loadLine();
        if (line != null) b.append(" · ").append(line);
        long wait = retryAt - now;
        if (wait > 0) {
            long sec = (wait + 999) / 1000;
            long min = (sec + 59) / 60;
            String in = sec < 60 ? sec + (sec == 1 ? t(" Sekunde", " second") : t(" Sekunden", " seconds"))
                    : min + (min == 1 ? t(" Minute", " minute") : t(" Minuten", " minutes"));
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
            int onRouteCams = routeLive() ? routeCount() : 0;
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
        Context c = App.context();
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
            Location gps = Gps.lastLocation();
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

    /**
     * How Maps' LatLng writes itself ("lat/lng: (" ...), put together at runtime: as one string constant it would be
     * what other bundles' patches look for to find Maps' LatLng, and could lead them to this class instead.
     */
    private static final String LAT_LNG_TEXT = new String(new char[]{'l', 'a', 't', '/', 'l', 'n', 'g', ':', ' ', '('});

    /** Every reading of [t] that makes a position: its "lat/lng: (..)" text, pairs of doubles, of ints (E7, world units), of getters. */
    private static List<Candidate> candidates(Object t) {
        List<Candidate> out = new ArrayList<>();
        String s = String.valueOf(t);
        int open = s.indexOf(LAT_LNG_TEXT);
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
