package org.ungoogled.waze;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Customization row at the bottom of Waze's side menu, under Shut off, and the screen it opens:
 * a switch for each patched feature that can be turned on and off in the app.
 *
 * Most of the features are Waze configuration values the patches keep (Hide ads, Alert distances, ...).
 * Waze's server pushes those values; the patches set and lock them after every sync, through
 * keep*() from ConfigManager.uaOverrides. A feature switched off here is left to Waze instead: its
 * values are unlocked and put back to Waze's own default, and the server's value returns at the next
 * sync. Switching takes effect at once, on Waze's native thread, as Waze's own settings do.
 *
 * The numbers and choices those features keep (alert distances, navigation distances, minutes in the
 * background, the sign style) are listed under their switch and can be changed here: a changed one is
 * kept instead of the patch's, and Reset puts the patch's back -- no patching again (issue #50).
 */
public final class Customization {
    private Customization() {}

    private static final String PREFS = "ungoogled_waze";

    /** Feature key -> {title, summary}, in the order the screen lists them. */
    private static final Map<String, String[]> LABELS = new LinkedHashMap<>();

    static {
        LABELS.put("hideAds", new String[]{"Hide ads",
                "No sponsored pins, stop ads or ad tracking"});
        LABELS.put("noAssistant", new String[]{"No Google Assistant",
                "Removes the Assistant button and prompts"});
        LABELS.put("noAiReporting", new String[]{"No AI reporting",
                "Turns off Gemini voice reports"});
        LABELS.put("allMoods", new String[]{"All moods",
                "Unlocks every mood, beta ones too"});
        LABELS.put("reportSpeedLimit", new String[]{"Report speed limit",
                "Fix speed limits from the speedometer"});
        LABELS.put("camerasEverywhere", new String[]{"Speed cameras everywhere",
                "Camera and police alerts in every country"});
        LABELS.put("cameraSoundAnySpeed", new String[]{"Speed camera sound at any speed",
                "Camera sound even when not speeding"});
        LABELS.put("alertDistances", new String[]{"Alert distances",
                "How early each alert is announced"});
        LABELS.put("navigationDistances", new String[]{"Navigation distances",
                "Android Auto heads-up and traffic bar"});
        LABELS.put("biggerSpeedometer", new String[]{"Bigger speedometer",
                "Larger speed and limit digits"});
        LABELS.put("repeatOverspeedBeep", new String[]{"Beep every time over the limit",
                "No 3-minute cooldown after the first beep on a limit"});
        LABELS.put("mapSkin", new String[]{"Map skin",
                "Bigger labels, wider arrow, warm day map"});
        LABELS.put("blackNightMap", new String[]{"Black night map",
                "Pure black night map"});
        LABELS.put("mapTheme", new String[]{"Map theme",
                "Dark map by day or night, menus unchanged"});
        LABELS.put("hideWork", new String[]{"Hide Work shortcut",
                "No Work button when choosing a destination"});
        LABELS.put("speedLimitSign", new String[]{"Speed limit sign",
                "One sign style in every country"});
        LABELS.put("shareAlerts", new String[]{"Share alerts with Maps",
                "Shows Waze alerts in Ungoogled Maps"});
        LABELS.put("stayAwake", new String[]{"Stay awake in the background",
                "Keeps Waze running for Maps"});
        LABELS.put("biggerPins", new String[]{"Bigger alert pins",
                "Larger alert pins on the map"});
        LABELS.put("noLocationGate", new String[]{"Open without device location",
                "Opens with location off"});
        LABELS.put("zoneBar", new String[]{"Average speed zone bar",
                "Progress and your average speed in a zone"});
        LABELS.put("flockCameras", new String[]{"Flock cameras",
                "Chime when a plate reader is ahead. Uses OpenStreetMap"});
        LABELS.put("speedCameras", new String[]{"Speed camera alerts",
                "Chime when a speed camera is ahead. Uses OpenStreetMap"});
        LABELS.put("removeTelemetry", new String[]{"Remove telemetry",
                "No crash reports or usage stats"});
        LABELS.put("removeSignInPrompts", new String[]{"Remove sign-in prompts",
                "No reminder to register your account"});
        LABELS.put("patchedYouTubeMusic", new String[]{"Patched YouTube Music",
                "YouTube Music from Morphe or ReVanced"});
        LABELS.put("anyMediaApp", new String[]{"Any media app",
                "Music apps that work with Android Auto, and Spotify"});
        LABELS.put("hideShareButton", new String[]{"Hide share button",
                "Removes the Share button from the map's button column"});
    }

    /** How an adjustable value is shown: its title, its unit, the Waze units per shown unit, its choices. */
    private static final class Label {
        final String title, unit;
        final int scale, max;
        final String[] choices, choiceNames;
        /** Waze's own value, for values that are not Waze configuration (speedometer, map skin). */
        final Object stock;
        /** A number kept in tenths and shown with one decimal (the arrow head). */
        boolean tenths;
        /** A number kept in hundredths and shown with two decimals (the alert distance multiplier). */
        boolean hundredths;
        /** Six hex digits, a colour (the day background). */
        boolean hex;

        Label(String title, String unit, int scale, int max) {
            this(title, unit, scale, max, null);
        }

        Label(String title, String unit, int scale, int max, Object stock) {
            this.title = title; this.unit = unit; this.scale = scale; this.max = max; this.stock = stock;
            this.choices = null; this.choiceNames = null;
        }

        Label(String title, String[] choices, String[] choiceNames) {
            this.title = title; this.unit = ""; this.scale = 1; this.max = 0; this.stock = null;
            this.choices = choices; this.choiceNames = choiceNames;
        }

        static Label tenths(String title, String unit, int maxTenths, int stockTenths) {
            Label l = new Label(title, unit, 1, maxTenths, stockTenths);
            l.tenths = true;
            return l;
        }

        /** No Waze default: these are patch-only numbers (the alert distance multiplier), not a Waze config. */
        static Label hundredths(String title, String unit, int maxHundredths) {
            Label l = new Label(title, unit, 1, maxHundredths);
            l.hundredths = true;
            return l;
        }

        static Label hex(String title, String stock) {
            Label l = new Label(title, "", 1, 0, stock);
            l.hex = true;
            return l;
        }
    }

    /** Bigger speedometer's sizes: not Waze configuration, read by the speedometer as it draws. */
    private static final String SPEED = "SPEEDOMETER_SPEED", SPEED_THREE = "SPEEDOMETER_SPEED_THREE",
            UNITS = "SPEEDOMETER_UNITS", LIMIT = "SPEEDOMETER_LIMIT", LIMIT_THREE = "SPEEDOMETER_LIMIT_THREE";
    /** Map skin's values: label sizes, the arrow head in tenths, the day background as six hex digits. */
    private static final String FONT_HUGE = "SKIN_FONT_HUGE", FONT_BIG = "SKIN_FONT_BIG", FONT_MEDIUM = "SKIN_FONT_MEDIUM",
            FONT_SMALL = "SKIN_FONT_SMALL", ARROW_HEAD = "SKIN_ARROW_HEAD", DAY_BACKGROUND = "SKIN_DAY_BACKGROUND";
    private static final String PIN_SIZE = "PIN_SIZE";
    /** Map theme's choices for the day and the night map (issue #126): stock, black or grey. */
    private static final String MAP_THEME_DAY = "MAP_THEME_DAY", MAP_THEME_NIGHT = "MAP_THEME_NIGHT";
    private static final String[] MAP_THEMES = {"stock", "black", "grey"};
    private static final String[] MAP_THEME_NAMES = {"Stock", "Black", "Dark grey"};
    /** Average speed zone bar's tolerance: a percentage of the limit, and at least this many km/h or mph. */
    static final String ZONE_TOLERANCE_PERCENT = "ZONE_TOLERANCE_PERCENT", ZONE_TOLERANCE_MIN = "ZONE_TOLERANCE_MIN";
    /** Where the zone bar goes on the phone's screen (issue #91). */
    static final String ZONE_POSITION = "ZONE_POSITION";
    /** How loud the camera chime is (issue #87), for Speed camera alerts and Flock cameras alike. */
    static final String CAMERA_CHIME = "CAMERA_CHIME";
    /**
     * Alert distances' mode (issue #305): "fixed" keeps the numbers below as absolute metres (unchanged
     * behaviour); "multiplier" scales Waze's own distance for each alert by ALERT_DISTANCE_MULTIPLIER instead.
     */
    static final String ALERT_DISTANCE_MODE = "ALERT_DISTANCE_MODE", ALERT_DISTANCE_MULTIPLIER = "ALERT_DISTANCE_MULTIPLIER";
    private static final String[] DISTANCE_MODES = {"fixed", "multiplier"};
    private static final String[] DISTANCE_MODE_NAMES = {"Fixed distance", "Multiplier"};

    /** ConfigValues name -> how it is shown. Only these are offered for changing. */
    private static final Map<String, Label> VALUE_LABELS = new LinkedHashMap<>();

    static {
        VALUE_LABELS.put(ALERT_DISTANCE_MODE, new Label("Distance mode", DISTANCE_MODES, DISTANCE_MODE_NAMES));
        VALUE_LABELS.put(ALERT_DISTANCE_MULTIPLIER, Label.hundredths("Multiplier", "x", 1000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_POLICE_ALERT_DISTANCE_METERS", new Label("Police", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_ALERTER_ALERT_DISTANCE", new Label("Speed cameras", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_HAZARD_ALERT_DISTANCE_METERS", new Label("Hazards", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_ACCIDENT_ALERT_DISTANCE_METERS", new Label("Crashes", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_HEAVY_TRAFFIC_ALERT_DISTANCE_METERS", new Label("Traffic jams", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_ENFORCEMENT_ALERTS_DISTANCE_STREETS", new Label("Enforcement zones on streets", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_ENFORCEMENT_ALERTS_DISTANCE_HIGHWAY", new Label("Enforcement zones on highways", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_ENFORCEMENT_ALERTS_DISTANCE_FREEWAY", new Label("Enforcement zones on freeways", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_BLOCKED_LANE_ALERT_DISTANCE", new Label("Blocked lanes", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_DISTANCE_BETWEEN_ALERTS", new Label("Least distance between two alerts", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ALERTS_SPEED_LIMIT_DECREASE_ALERT_DISTANCE_METERS", new Label("Reduced speed ahead", "m", 1, 20000));
        // Issue #339: was CONFIG_VALUE_INSIGHTS_INFRA_ENFORCEMENT_ZONE_APPROACH_DISTANCE, which nothing reads --
        // the real gate is SEGMENT_APPROACHING_DISTANCE_METERS (com.waze.ao.b.n.i(), com.waze.main_screen.j.b.a()).
        VALUE_LABELS.put("CONFIG_VALUE_INSIGHTS_INFRA_SEGMENT_APPROACHING_DISTANCE_METERS", new Label("Average speed zones", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ANDROID_AUTO_HEADS_UP_DISTANCE_NORMAL", new Label("Android Auto heads-up, normal roads", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_ANDROID_AUTO_HEADS_UP_DISTANCE_FREEWAY", new Label("Android Auto heads-up, freeways", "m", 1, 20000));
        VALUE_LABELS.put("CONFIG_VALUE_TRAFFIC_BAR_MIN_TIME_IN_TRAFFIC_SECONDS", new Label("Traffic bar: time in traffic", "s", 1, 3600));
        VALUE_LABELS.put("CONFIG_VALUE_POWER_BACKGROUND_TIMEOUT_MS", new Label("Minutes in the background", "min", 60_000, 1440));
        VALUE_LABELS.put(SPEED, new Label("Speed digits", "dp", 1, 80, 26));
        VALUE_LABELS.put(SPEED_THREE, new Label("Speed digits, 100 and over", "dp", 1, 80, 26));
        VALUE_LABELS.put(UNITS, new Label("Unit label", "dp", 1, 40, 12));
        VALUE_LABELS.put(LIMIT, new Label("Speed limit sign digits", "sp", 1, 60, 20));
        VALUE_LABELS.put(LIMIT_THREE, new Label("Speed limit sign digits, 100 and over", "sp", 1, 60, 13));
        VALUE_LABELS.put(FONT_HUGE, new Label("Map labels: huge", "", 1, 60, 14));
        VALUE_LABELS.put(FONT_BIG, new Label("Map labels: big", "", 1, 60, 12));
        VALUE_LABELS.put(FONT_MEDIUM, new Label("Map labels: medium", "", 1, 60, 10));
        VALUE_LABELS.put(FONT_SMALL, new Label("Map labels: small", "", 1, 60, 8));
        VALUE_LABELS.put(ARROW_HEAD, Label.tenths("Navigation arrow head width", "x the tail", 300, 30));
        VALUE_LABELS.put(DAY_BACKGROUND, Label.hex("Day map background", "FAFCFA"));
        VALUE_LABELS.put(PIN_SIZE, new Label("Alert pin size", "%", 1, 300, 100));
        VALUE_LABELS.put(MAP_THEME_DAY, new Label("Day map", MAP_THEMES, MAP_THEME_NAMES));
        VALUE_LABELS.put(MAP_THEME_NIGHT, new Label("Night map", MAP_THEMES, MAP_THEME_NAMES));
        VALUE_LABELS.put(ZONE_TOLERANCE_PERCENT, new Label("Tolerance above the limit", "%", 1, 50));
        VALUE_LABELS.put(ZONE_TOLERANCE_MIN, new Label("Tolerance, at least", "km/h or mph", 1, 50));
        VALUE_LABELS.put(ZONE_POSITION, new Label("Position",
                new String[]{ZoneBar.LEFT, ZoneBar.ABOVE_SPEED_LIMIT, ZoneBar.RIGHT},
                new String[]{"Left edge", "Above the speed limit", "Right edge"}));
        VALUE_LABELS.put(CAMERA_CHIME, new Label("Chime",
                new String[]{Chime.NORMAL, Chime.LOUD, Chime.ALARM},
                new String[]{"Normal", "Loud", "Loud, at alarm volume"}));
        VALUE_LABELS.put("CONFIG_VALUE_MAP_SPEEDOMETER_STYLE", new Label("Sign style",
                new String[]{"us", "world"}, new String[]{"US (white rectangle)", "World (red circle)"}));
    }

    /** A value the patches keep: its feature, its name and the value the patch was given. */
    private static final class Value {
        final String feature, name;
        final Object patched;   // Integer or String

        Value(String feature, String name, Object patched) {
            this.feature = feature; this.name = name; this.patched = patched;
        }
    }

    /** The values the patches keep, as declared by uaDeclared(), in the patches' order. */
    private static final Map<String, Value> values = new LinkedHashMap<>();

    /** The features the patches applied, as declared by the patch-generated uaDeclared(). */
    private static final Set<String> declared = new LinkedHashSet<>();
    private static boolean declaredLoaded;

    /** One kept configuration value. */
    private static final class Kept {
        final String name;
        final int id;
        final Object value;   // Boolean, Integer or String

        Kept(String name, int id, Object value) {
            this.name = name; this.id = id; this.value = value;
        }
    }

    private static volatile Context app;
    private static WeakReference<Activity> resumed = new WeakReference<>(null);

    // ---- start-up -------------------------------------------------------------------------

    /** From WazeMobileApplication.onCreate. */
    public static void init(Application a) {
        app = a;
        // Before Waze's map engine reads its skin copy, which it does after this.
        applySkin();
        applyPins();
        try {
            if (Log.isLoggable("UA", Log.DEBUG)) {
                android.content.IntentFilter f = new android.content.IntentFilter(SpeedometerTest.ACTION);
                if (android.os.Build.VERSION.SDK_INT >= 33) a.registerReceiver(new SpeedometerTest(), f, Context.RECEIVER_EXPORTED);
                else a.registerReceiver(new SpeedometerTest(), f);
                Log.d("UA", "Waze customization: speedometer self-test receiver on, " + SpeedometerTest.ACTION);
            }
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: speedometer self-test", t);
        }
        try {
            a.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityResumed(Activity x) { resumed = new WeakReference<>(x); }
                @Override public void onActivityPaused(Activity x) {}
                @Override public void onActivityCreated(Activity x, Bundle b) {}
                @Override public void onActivityStarted(Activity x) {}
                @Override public void onActivityStopped(Activity x) {}
                @Override public void onActivitySaveInstanceState(Activity x, Bundle b) {}
                @Override public void onActivityDestroyed(Activity x) {}
            });
        } catch (Throwable t) {
            Log.w("UA", "Waze customization", t);
        }
    }

    private static Context context() {
        Context c = app;
        if (c != null) return c;
        try {
            c = (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (Throwable t) {
            return null;
        }
        app = c;
        return c;
    }

    /** Called by the patch-generated uaDeclared(), once per applied feature. */
    public static void feature(String key) {
        synchronized (declared) {
            declared.add(key);
        }
    }

    /** Called by uaDeclared() for each number a patch keeps. */
    public static void valueInt(String feature, String name, int patched) {
        synchronized (declared) {
            values.put(name, new Value(feature, name, patched));
        }
    }

    /** Called by uaDeclared() for each string a patch keeps. */
    public static void valueString(String feature, String name, String patched) {
        synchronized (declared) {
            values.put(name, new Value(feature, name, patched));
        }
    }

    /** The adjustable values of [feature], in the patches' order. */
    private static List<Value> valuesOf(String feature) {
        features();
        List<Value> out = new ArrayList<>();
        synchronized (declared) {
            for (Value v : values.values()) if (v.feature.equals(feature) && VALUE_LABELS.containsKey(v.name)) out.add(v);
        }
        return out;
    }

    private static List<String> features() {
        synchronized (declared) {
            if (!declaredLoaded) {
                declaredLoaded = true;
                try {
                    Method m = Customization.class.getDeclaredMethod("uaDeclared");
                    m.setAccessible(true);
                    m.invoke(null);
                } catch (Throwable t) {
                    Log.w("UA", "Waze customization: no features declared", t);
                }
            }
            List<String> out = new ArrayList<>();
            for (String k : LABELS.keySet()) if (declared.contains(k)) out.add(k);
            for (String k : declared) if (!out.contains(k)) out.add(k);
            return out;
        }
    }

    // ---- settings ---------------------------------------------------------------------------

    private static SharedPreferences prefs() {
        Context c = context();
        return c == null ? null : c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Features that go online or draw over Waze: off until switched on. */
    private static final Set<String> STARTS_OFF = new java.util.HashSet<>(java.util.Arrays.asList("zoneBar", "flockCameras", "speedCameras"));

    /** Whether [feature] is switched on; every patched feature starts on, but those in STARTS_OFF. */
    public static boolean on(String feature) {
        boolean start = !STARTS_OFF.contains(feature);
        SharedPreferences p = prefs();
        return p == null ? start : p.getBoolean(feature, start);
    }

    /** Whether [feature]'s patch was applied (it declared its switch). */
    static boolean patched(String feature) {
        return features().contains(feature);
    }

    /** For the self-tests: switches [feature]. */
    static void setForTest(String feature, boolean on) {
        set(feature, on);
    }

    /** A number of [feature]'s: the one changed on this screen, else the patch's, else [fallback]. */
    static int number(String name, int fallback) {
        Object v = current(name, patched(name, fallback));
        return v instanceof Integer ? (Integer) v : fallback;
    }

    /** A string of [feature]'s: the one chosen on this screen, else the patch's, else [fallback]. */
    static String string(String name, String fallback) {
        Object patched;
        synchronized (declared) {
            features();
            Value v = values.get(name);
            patched = v != null ? v.patched : fallback;
        }
        Object now = current(name, patched);
        return now instanceof String ? (String) now : fallback;
    }

    /** The Waze screen in front, if any. */
    static Activity activity() {
        return resumed.get();
    }

    static Context appContext() {
        return context();
    }

    private static void set(String feature, boolean on) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean(feature, on).commit();
        if (feature.equals("mapSkin") || feature.equals("blackNightMap") || feature.equals("mapTheme")) applySkin();
        if (feature.equals("biggerPins")) applyPins();
        if (feature.equals("zoneBar")) ZoneBar.switched(on);
        if (feature.equals("flockCameras")) Flock.switched(on);
        if (feature.equals("speedCameras")) SpeedCameras.switched(on);
        if (feature.equals(MusicApps.FEATURE) || feature.equals(MusicApps.MEDIA_FEATURE)) MusicApps.refresh();
        reapply(feature + (on ? " on" : " off"));
        restartNote(feature);
    }

    /**
     * Waze reads its alert distances once, when it first needs one after starting, and keeps them until it is
     * closed (issue #157): a change there is used after Shut off and reopening Waze. The overspeed beep's
     * cooldown is the same kind of value (issue #348): read once, by the alert player's own constructor, the
     * first time it is built.
     */
    private static void restartNote(String feature) {
        String message;
        if ("alertDistances".equals(feature)) message = "Shut off and reopen Waze to use the new distances";
        else if ("repeatOverspeedBeep".equals(feature)) message = "Shut off and reopen Waze to use the new beep setting";
        else return;
        try {
            Context c = context();
            if (c != null) android.widget.Toast.makeText(c, message, android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: note", t);
        }
    }

    /** The key a changed value is kept under. */
    private static String valueKey(String name) {
        return "value:" + name;
    }

    /** The value kept for [name] now: the one changed here, else the patch's [patched]. */
    private static Object current(String name, Object patched) {
        SharedPreferences p = prefs();
        if (p == null || !p.contains(valueKey(name))) return patched;
        try {
            if (patched instanceof Integer) return p.getInt(valueKey(name), (Integer) patched);
            if (patched instanceof String) return p.getString(valueKey(name), (String) patched);
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: " + name, t);
        }
        return patched;
    }

    /** Keeps [value] for [name] instead of the patch's; null puts the patch's back. */
    private static void change(String name, Object value) {
        SharedPreferences p = prefs();
        if (p == null) return;
        SharedPreferences.Editor e = p.edit();
        if (value == null) e.remove(valueKey(name));
        else if (value instanceof Integer) e.putInt(valueKey(name), (Integer) value);
        else e.putString(valueKey(name), String.valueOf(value));
        e.commit();
        if (name.startsWith("SKIN_") || name.startsWith("MAP_THEME_")) applySkin();
        if (name.equals(PIN_SIZE)) applyPins();
        if (name.equals(ZONE_POSITION)) ZoneBar.moved();
        if (name.equals(CAMERA_CHIME)) Chime.camera();   // what it sounds like now
        reapply(name + " = " + (value == null ? "the patch's" : value));
        Value kept = values.get(name);
        if (kept != null) restartNote(kept.feature);
    }

    /**
     * Every kept value again, each by its feature's switch: ConfigManager.uaOverrides, the patch's
     * method, on Waze's native thread -- where Waze's own settings run their native half too.
     */
    private static void reapply(String why) {
        Runnable apply = () -> {
            try {
                Class.forName("com.waze.ConfigManager").getMethod("uaOverrides").invoke(null);
                Log.i("UA", "Waze customization: " + why);
            } catch (Throwable t) {
                Log.w("UA", "Waze customization: uaOverrides", t);
            }
        };
        try {
            Method post = Class.forName("com.waze.NativeManager").getMethod("Post", Runnable.class);
            post.invoke(null, apply);
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: NativeManager.Post", t);
        }
    }

    // ---- the configuration values -------------------------------------------------------------

    /** From ConfigManager.uaOverrides, after every sync: keep [value] for [feature] when it is on. */
    public static void keepBool(String feature, String name, int id, boolean value) { keep(feature, name, id, value); }
    public static void keepInt(String feature, String name, int id, int value) { keep(feature, name, id, value); }
    public static void keepString(String feature, String name, int id, String value) { keep(feature, name, id, value); }

    private static void keep(String feature, String name, int id, Object value) {
        try {
            apply(feature, new Kept(name, id, effectiveValue(feature, name, value)));
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: " + name, t);
        }
    }

    /**
     * The value actually kept for [name]: ordinarily the one changed on the Customization screen, else the
     * patch's [value] (as before). Issue #305: while Alert distances' Distance mode is "multiplier", every
     * number it keeps scales Waze's OWN distance (its compile-time default, wazeDefault -- the same number
     * already shown as "Waze X" in the edit dialog and given back by the "off" path below) by
     * ALERT_DISTANCE_MULTIPLIER, instead of [value]'s fixed metres -- so a 1.0x multiplier behaves like stock
     * Waze, and whatever made Waze itself vary 400-900 m by situation varies the same way, scaled.
     */
    private static Object effectiveValue(String feature, String name, Object value) {
        if ("alertDistances".equals(feature) && value instanceof Integer
                && "multiplier".equals(string(ALERT_DISTANCE_MODE, "fixed"))) {
            Object stock = wazeDefault(name);
            if (stock instanceof Number) {
                int hundredths = number(ALERT_DISTANCE_MULTIPLIER, 150);
                return Math.round(((Number) stock).floatValue() * hundredths / 100f);
            }
        }
        return current(name, value);
    }

    private static void apply(String feature, Kept k) throws Exception {
        Object cm = Class.forName("com.waze.ConfigManager").getMethod("getInstance").invoke(null);
        Class<?> c = cm.getClass();
        Method lock = c.getMethod("setConfigValueLockedNTV", int.class, boolean.class);
        if (on(feature)) {
            Object before = Log.isLoggable("UA", Log.DEBUG) ? read(cm, k) : null;
            // Unlocked, set, locked again: Waze's native config refuses a server update to a locked value.
            lock.invoke(cm, k.id, false);
            write(cm, k.id, k.value);
            lock.invoke(cm, k.id, true);
            if (before != null) Log.d("UA", "Waze customization: " + k.name + " " + before + " -> " + read(cm, k));
        } else {
            boolean locked = (Boolean) c.getMethod("isConfigValueLockedNTV", int.class).invoke(cm, k.id);
            if (!locked) {
                Log.d("UA", "Waze customization: " + k.name + " already Waze's own: " + read(cm, k));
                return;
            }
            lock.invoke(cm, k.id, false);
            Object stock = wazeDefault(k.name);
            if (stock != null) write(cm, k.id, convert(stock, k.value));
            Log.d("UA", "Waze customization: " + k.name + " given back, default " + stock + ", now " + read(cm, k));
        }
    }

    /** The value Waze's native config holds now for [k]. */
    private static Object read(Object cm, Kept k) {
        try {
            Class<?> c = cm.getClass();
            if (k.value instanceof Boolean) return c.getMethod("getConfigValueBoolNTV", int.class).invoke(cm, k.id);
            if (k.value instanceof Integer) return c.getMethod("getConfigValueIntNTV", int.class).invoke(cm, k.id);
            return c.getMethod("getConfigValueStringNTV", int.class).invoke(cm, k.id);
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void write(Object cm, int id, Object value) throws Exception {
        Class<?> c = cm.getClass();
        if (value instanceof Boolean) c.getMethod("setConfigValueBoolNTV", int.class, boolean.class).invoke(cm, id, value);
        else if (value instanceof Integer) c.getMethod("setConfigValueIntNTV", int.class, int.class).invoke(cm, id, value);
        else c.getMethod("setConfigValueStringNTV", int.class, String.class).invoke(cm, id, String.valueOf(value));
    }

    /** [stock] in the kind of [kept]: Waze's defaults come as Boolean, Long or String. */
    private static Object convert(Object stock, Object kept) {
        if (kept instanceof Integer && stock instanceof Number) return ((Number) stock).intValue();
        if (kept instanceof Boolean && stock instanceof Boolean) return stock;
        return kept instanceof String ? String.valueOf(stock) : stock;
    }

    /**
     * Waze's compile-time default for ConfigValues.[name], which is what Waze itself falls back to:
     * each value object keeps a supplier for it in a field whose type is a one-method interface
     * (com.waze.config.e, a()). The other interface-typed field is a Kotlin Lazy, with two methods.
     */
    private static Object wazeDefault(String name) {
        if (!name.startsWith("CONFIG_VALUE_")) return null;
        try {
            Object config = Class.forName("com.waze.config.ConfigValues").getField(name).get(null);
            for (Class<?> c = config.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    Class<?> type = f.getType();
                    if (!type.isInterface()) continue;
                    Method[] methods = type.getDeclaredMethods();
                    if (methods.length != 1 || methods[0].getParameterTypes().length != 0) continue;
                    f.setAccessible(true);
                    Object supplier = f.get(config);
                    if (supplier == null) continue;
                    methods[0].setAccessible(true);
                    return methods[0].invoke(supplier);
                }
            }
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: default of " + name, t);
        }
        return null;
    }

    // ---- features that are code, not configuration --------------------------------------------

    /**
     * Hide Work shortcut (issue #130): whether the Work button is left out now. Only the shortcut goes: the saved
     * Work place stays, in Favorites and wherever Waze lists places.
     */
    public static boolean hideWork() {
        return features().contains("hideWork") && on("hideWork");
    }

    /** The search screen's list getting its Work row (set or not): left out while Hide Work shortcut is on. */
    public static boolean addWorkCell(List<Object> list, Object cell) {
        return hideWork() ? false : list.add(cell);
    }

    /** AdvilRequest.getPageUrl: no page for Waze's ad server while Hide ads is on. */
    public static String pageUrl(String url) {
        return on("hideAds") ? "" : url;
    }

    /**
     * Hide share button (issue #353): whether the Share button is left out of the map's drive-time button
     * column now. The audio player and sound buttons are untouched -- each button is one element of the
     * column's own list, so leaving Share's element out also closes the gap it would otherwise leave.
     */
    public static boolean hideShareButton() {
        return features().contains("hideShareButton") && on("hideShareButton");
    }

    /** The button column's list, with any element of [shareType] (the Share button's own) removed while on. */
    public static List<Object> filterButtonPack(List<Object> buttons, Class<?> shareType) {
        if (!hideShareButton()) return buttons;
        List<Object> out = new ArrayList<>();
        for (Object b : buttons) if (!shareType.isInstance(b)) out.add(b);
        return out;
    }

    // ---- Map skin and Black night map: Waze's own copy of its skin ------------------------------

    /*
     * Waze copies res/skins/default/ out of its APK into <data>/waze/skins/default/ on its first start and
     * its map engine reads that copy from then on; it does not copy again. So these features rewrite the
     * copy, from the APK's untouched originals, as Waze starts and whenever they change here -- the APK's
     * assets are never edited (Morphe Manager 1.35 crashes Waze when they are). Off writes the originals.
     *
     * Only the map's skin is touched: Waze's menus, sheets and buttons are app resources, which Full black
     * changes and Map theme leaves alone. Who decides each map, first match wins:
     *   day map:   Map theme's day choice when not Stock (Waze's night colours on black or dark grey), else Map
     *              skin's day background, else Waze's own;
     *   night map: Map theme's night choice when not Stock, else Full black's Black night map, else Waze's own.
     */
    private static final String SKIN_ASSETS = "res/skins/default/";
    private static final String[] SKIN_STRUCTURES = {"skin_structure.main.lua", "experiment/skin_structure.main.lua"};
    private static final String[] SKIN_DAY = {"skin_values.day.lua", "skin_values.editor.day.lua",
            "experiment/skin_values.day.lua", "experiment/skin_values.editor.day.lua"};
    private static final String[] SKIN_NIGHT = {"skin_values.night.lua", "skin_values.editor.night.lua",
            "experiment/skin_values.night.lua", "experiment/skin_values.editor.night.lua"};
    private static final String BLACK = "000000", DARK_GREY = "202124";
    private static boolean waitingForSkins;

    /** A Map theme choice's background, or null for Stock (or Map theme switched off or not patched). */
    private static String themeBackground(String name) {
        if (!features().contains("mapTheme") || !on("mapTheme")) return null;
        String v = string(name, "stock");
        return "black".equals(v) ? BLACK : "grey".equals(v) ? DARK_GREY : null;
    }

    /** Rewrites Waze's skin copy for Map skin, Map theme and Black night map as they are set now. */
    static synchronized void applySkin() {
        try {
            Context c = context();
            if (c == null) return;
            List<String> list = features();
            boolean skinPatched = list.contains("mapSkin"), nightPatched = list.contains("blackNightMap"),
                    themePatched = list.contains("mapTheme");
            if (!skinPatched && !nightPatched && !themePatched) return;
            File dir = new File(c.getApplicationInfo().dataDir, "waze/skins/default");
            if (!new File(dir, SKIN_STRUCTURES[0]).isFile()) {
                waitForSkins();   // Waze's first start: its copy is made after this
                return;
            }
            boolean skin = skinPatched && on("mapSkin");
            String day = themeBackground(MAP_THEME_DAY), night = themeBackground(MAP_THEME_NIGHT);
            if (night == null && nightPatched && on("blackNightMap")) night = BLACK;
            int written = 0;
            if (skinPatched) for (String f : SKIN_STRUCTURES) written += rewrite(c, dir, f, f, skin ? 1 : 0, null);
            if (skinPatched || themePatched) {
                for (int i = 0; i < SKIN_DAY.length; i++) {
                    // A dark day map is Waze's night skin on the chosen background, in the day files.
                    if (day != null) written += rewrite(c, dir, SKIN_DAY[i], SKIN_NIGHT[i], 3, day);
                    else written += rewrite(c, dir, SKIN_DAY[i], SKIN_DAY[i], skin ? 2 : 0, null);
                }
            }
            if (nightPatched || themePatched) {
                for (String f : SKIN_NIGHT) written += rewrite(c, dir, f, f, night != null ? 3 : 0, night);
            }
            Log.i("UA", "Waze customization: map skin " + (skinPatched ? (skin ? "on" : "off") : "-") + ", day map "
                    + (day != null ? day : skin ? "map skin" : "stock") + ", night map " + (night != null ? night : "stock")
                    + ", " + written + " skin files written");
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: map skin", t);
        }
    }

    // ---- Bigger alert pins ----------------------------------------------------------------------

    /**
     * Waze draws its realtime alert pins with Godot's 2D renderer, from three scenes in
     * res/godot/waze_map_scenes.pck (GodotPins.SCENES), which it copies once to <data>/waze/godot/ and loads from
     * there. Waze sets only each scene root's scale as the map zooms; the pin's own size is the scale its
     * AnimationPlayer gives the root's children, and those keys are multiplied in place in the copy, from the
     * APK's original values -- 1 writes them back as they were. The same bytes stay the same length, so nothing
     * else in the pack moves. All alert kinds share the scenes, so all of them grow.
     */
    private static final String PCK_ASSET = "res/godot/waze_map_scenes.pck";
    private static boolean waitingForPins;

    /** Rewrites the alert pin sizes in Waze's copy of its Godot pack for Bigger alert pins as it is set now. */
    static synchronized void applyPins() {
        try {
            Context c = context();
            if (c == null || !features().contains("biggerPins")) return;
            File copy = new File(c.getApplicationInfo().dataDir, "waze/godot/waze_map_scenes.pck");
            if (!copy.isFile()) {
                waitForPins(copy);
                return;
            }
            boolean big = on("biggerPins");
            Object v = current(PIN_SIZE, patched(PIN_SIZE, 150));
            float factor = big ? Math.max(50, Math.min(300, v instanceof Integer ? (Integer) v : 150)) / 100f : 1f;
            java.util.Map<String, GodotPins.Entry> original, inCopy;
            try (InputStream in = new java.io.BufferedInputStream(new FileInputStream(copy))) {
                inCopy = GodotPins.find(in, GodotPins.SCENES);
            }
            // The originals, read from the APK in one pass, in the order they sit in the pack.
            java.util.Map<String, byte[]> scenes = new java.util.HashMap<>();
            try (InputStream in = new java.io.BufferedInputStream(c.getAssets().open(PCK_ASSET))) {
                original = GodotPins.find(in, GodotPins.SCENES);
            }
            if (original.size() != GodotPins.SCENES.length || !original.equals(inCopy)) {
                Log.w("UA", "Waze customization: bigger alert pins: Waze's copy of its pack is not the APK's "
                        + "or has no alert scenes (" + original.size() + "), left alone");
                return;
            }
            List<String> order = new ArrayList<>(original.keySet());
            java.util.Collections.sort(order, (a, b) -> Long.compare(original.get(a).offset, original.get(b).offset));
            try (InputStream in = new java.io.BufferedInputStream(c.getAssets().open(PCK_ASSET))) {
                long at = 0;
                for (String s : order) {
                    GodotPins.Entry e = original.get(s);
                    GodotPins.skipFully(in, e.offset - at);
                    scenes.put(s, GodotPins.read(in, e.size));
                    at = e.offset + e.size;
                }
            }
            int keys = 0, written = 0;
            try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(copy, "rw")) {
                byte[] magic = new byte[4], have = new byte[8];
                for (String s : order) {
                    GodotPins.Entry e = original.get(s);
                    f.seek(e.offset);
                    f.readFully(magic);
                    if (magic[0] != 'R' || magic[1] != 'S' || magic[2] != 'R' || magic[3] != 'C') {
                        Log.w("UA", "Waze customization: bigger alert pins: the copy's " + s + " is not where it should be");
                        continue;
                    }
                    for (GodotPins.Key k : GodotPins.keys(scenes.get(s))) {
                        keys++;
                        byte[] want = GodotPins.scaled(k, factor);
                        f.seek(e.offset + k.at);
                        f.readFully(have);
                        if (java.util.Arrays.equals(have, want)) continue;
                        f.seek(e.offset + k.at);
                        f.write(want);
                        written++;
                    }
                }
            }
            Log.i("UA", "Waze customization: bigger alert pins " + (big ? Math.round(factor * 100) + "%" : "off") + ", "
                    + keys + " pin sizes, " + written + " written");
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: bigger alert pins", t);
        }
    }

    /** First start: once Waze has copied its pack, rewrite it, for the start after this one. */
    private static void waitForPins(File copy) {
        if (waitingForPins) return;
        waitingForPins = true;
        Thread t = new Thread(() -> {
            for (int i = 0; i < 90; i++) {
                if (copy.isFile()) {
                    try {
                        Thread.sleep(5000);   // let the copy finish
                    } catch (InterruptedException ignored) {
                    }
                    applyPins();
                    return;
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "ua-pins");
        t.setDaemon(true);
        t.start();
    }

    /** First start: once Waze has copied its skin, rewrite it, for the start after this one. */
    private static void waitForSkins() {
        if (waitingForSkins) return;
        waitingForSkins = true;
        Thread t = new Thread(() -> {
            Context c = context();
            File first = c == null ? null : new File(c.getApplicationInfo().dataDir, "waze/skins/default/" + SKIN_STRUCTURES[0]);
            for (int i = 0; i < 90 && first != null; i++) {
                if (first.isFile()) {
                    try {
                        Thread.sleep(5000);   // let the whole copy finish
                    } catch (InterruptedException ignored) {
                    }
                    applySkin();
                    return;
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "ua-skin");
        t.setDaemon(true);
        t.start();
    }

    /**
     * [file] of the copy rewritten from the APK's original [from]: [how] 0 = as it is, 1 = Map skin's label sizes
     * and arrow head, 2 = Map skin's day background, 3 = the background [hex]. 1 when it was written.
     */
    private static int rewrite(Context c, File dir, String file, String from, int how, String hex) {
        try {
            String original;
            try (InputStream in = c.getAssets().open(SKIN_ASSETS + from)) {
                original = text(in);
            }
            String text = original;
            if (how == 1) text = structure(original);
            else if (how == 2) text = background(original, skinString(DAY_BACKGROUND, "EBE7DD"));
            else if (how == 3) text = background(original, hex);
            File out = new File(dir, file);
            if (out.isFile()) {
                try (InputStream in = new FileInputStream(out)) {
                    if (text.equals(text(in))) return 0;
                }
            }
            File tmp = new File(dir, file + ".ua-tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write(text.getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(out)) {
                tmp.delete();
                return 0;
            }
            return 1;
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: skin " + file, t);
            return 0;
        }
    }

    /** The label sizes in FontSizes (the same names in ShieldScaleFactors stay) and the arrow head factor. */
    private static String structure(String lua) {
        Matcher table = Pattern.compile("FontSizes\\s*=\\s*\\{[^}]*\\}").matcher(lua);
        if (!table.find()) return lua;
        String sizes = table.group();
        String[][] fonts = {{"huge", FONT_HUGE, "18"}, {"big", FONT_BIG, "14"}, {"medium", FONT_MEDIUM, "12"}, {"small", FONT_SMALL, "10"}};
        for (String[] f : fonts) {
            int size = skinInt(f[1], Integer.parseInt(f[2]));
            sizes = sizes.replaceAll("\\b" + f[0] + "\\s*=\\s*\\d+", f[0] + " = " + size);
        }
        String out = lua.substring(0, table.start()) + sizes + lua.substring(table.end());
        String head = String.format(Locale.ROOT, "%.1f", skinInt(ARROW_HEAD, 100) / 10.0);
        return out.replaceAll("(\\bnav_arrow_head_width_factor\\s*=\\s*)[0-9.]+", "$1" + head);
    }

    /** The map background and the not-yet-loaded areas in [hex]. */
    private static String background(String lua, String hex) {
        return lua.replaceAll("(\\bmap_background\\s*=\\s*rgb\\()0x[0-9a-fA-F]{6}", "$10x" + hex)
                .replaceAll("(\\bmap_missing\\s*=\\s*rgb\\()0x[0-9a-fA-F]{6}", "$10x" + hex);
    }

    private static int skinInt(String name, int fallback) {
        Object v = current(name, patched(name, fallback));
        return v instanceof Integer ? (Integer) v : fallback;
    }

    private static String skinString(String name, String fallback) {
        features();
        Object patched;
        synchronized (declared) {
            Value v = values.get(name);
            patched = v != null ? v.patched : fallback;
        }
        Object v = current(name, patched);
        return String.valueOf(v).toUpperCase(Locale.ROOT);
    }

    private static String text(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    // ---- Bigger speedometer, read as the speedometer draws ------------------------------------

    private static int speedTextId, speedUnitsId;

    /**
     * speedText views already carrying the 3-digit auto-shrink watcher below (issue #334): the dial is a
     * fixed 110dip circle, so a size chosen for two digits can run the third one past its edge once the
     * speed reaches 100 -- sized by SPEED_THREE instead, same idea as the speed limit sign's two sizes.
     */
    private static final java.util.Set<TextView> speedTextWatched =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<TextView, Boolean>());

    /** A speedometer size now: the one changed here, else the patch's; Waze's own while switched off. */
    private static int size(String name, int patched) {
        Label label = VALUE_LABELS.get(name);
        if (!on("biggerSpeedometer")) return (Integer) label.stock;
        Object v = current(name, patched);
        return v instanceof Integer ? (Integer) v : patched;
    }

    /** The patch's value for [name], as declared by uaDeclared(); [fallback] when not declared. */
    private static int patched(String name, int fallback) {
        features();
        synchronized (declared) {
            Value v = values.get(name);
            return v != null && v.patched instanceof Integer ? (Integer) v.patched : fallback;
        }
    }

    /** The speed limit sign's digits under 100: the patch passes its own size, [patched]. */
    public static int limitSize(int patched) {
        try {
            return size(LIMIT, patched);
        } catch (Throwable t) {
            return patched;
        }
    }

    /** The speed limit sign's digits from 100. */
    public static int limitThreeSize(int patched) {
        try {
            return size(LIMIT_THREE, patched);
        } catch (Throwable t) {
            return patched;
        }
    }

    /**
     * From the start of the speedometer's bind, [view] being the speedometer: the speed and its unit at
     * the sizes chosen here. The layout holds the patch's sizes; TextView ignores a size it already has.
     * Called before Waze sets the new speed into speedText, so a watcher (attached once) re-applies the
     * size once that happens, picking SPEED or SPEED_THREE by how many digits it just got (issue #334).
     */
    public static void speedometer(Object view) {
        try {
            if (!(view instanceof View)) return;
            View v = (View) view;
            if (speedTextId == 0) {
                speedTextId = v.getResources().getIdentifier("speedText", "id", v.getContext().getPackageName());
                speedUnitsId = v.getResources().getIdentifier("speedUnits", "id", v.getContext().getPackageName());
            }
            if (Log.isLoggable("UA", Log.DEBUG)) {
                Log.d("UA", "Waze customization: speedometer " + v.getClass().getName() + " ids " + speedTextId + "/" + speedUnitsId
                        + " sizes " + size(SPEED, patched(SPEED, 26)) + "/" + size(SPEED_THREE, patched(SPEED_THREE, 24))
                        + "/" + size(UNITS, patched(UNITS, 12)));
            }
            View speedView = speedTextId != 0 ? v.findViewById(speedTextId) : null;
            if (speedView instanceof TextView) {
                final TextView speed = (TextView) speedView;
                applySpeedSize(speed);
                if (speedTextWatched.add(speed)) {
                    speed.addTextChangedListener(new android.text.TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                        @Override public void afterTextChanged(android.text.Editable s) { applySpeedSize(speed); }
                    });
                }
            }
            View units = speedUnitsId != 0 ? v.findViewById(speedUnitsId) : null;
            if (units instanceof TextView) ((TextView) units).setTextSize(TypedValue.COMPLEX_UNIT_DIP, size(UNITS, patched(UNITS, 12)));
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: speedometer", t);
        }
    }

    /** [speed]'s size for whatever digits it holds right now: SPEED under 100, SPEED_THREE from 100. */
    private static void applySpeedSize(TextView speed) {
        try {
            CharSequence t = speed.getText();
            boolean threeDigits = t != null && t.length() >= 3;
            float dp = threeDigits ? size(SPEED_THREE, patched(SPEED_THREE, 24)) : size(SPEED, patched(SPEED, 26));
            speed.setTextSize(TypedValue.COMPLEX_UNIT_DIP, dp);
        } catch (Throwable t) {
            Log.w("UA", "Waze customization: speedometer size", t);
        }
    }

    /**
     * Called from the overspeed beep's own constructor, right before it stores [original] (Waze's own
     * 180000 ms / 3 minutes, the cooldown before it will re-beep on the SAME speed limit; a much shorter
     * one already applies when the limit just changed, and is untouched). With "repeatOverspeedBeep" on,
     * there is no cooldown here at all -- the beep's own re-arm (it requires the speed to drop back to or
     * under the limit first) is then the only gate, so it sounds every time, not just once per limit
     * (issue #348).
     */
    public static long overspeedBeepInterval(long original) {
        long result = on("repeatOverspeedBeep") ? 0L : original;
        if (Log.isLoggable("UA", Log.DEBUG)) {
            Log.d("UA", "Waze customization: overspeed beep same-road interval " + original + " -> " + result);
        }
        return result;
    }

    // ---- the self-test (debug only) ------------------------------------------------------------

    private static View speedometerTestRoot;

    /**
     * Drops Waze's real speedometer layout on whatever screen is in front and sets a speed on it, so the digit
     * sizes can be checked without signing in or driving (issue #334): `adb shell setprop log.tag.UA DEBUG`
     * before Waze starts (or restart Waze after), then `am broadcast -a org.ungoogled.waze.SPEEDOMETER_TEST
     * --ei speed 120` (km/h by default; `--es units mph`; `--ez clear true` removes it). Goes through the same
     * speedometer(view) hook and TextView as a real bind, just with a made-up speed.
     */
    public static final class SpeedometerTest extends android.content.BroadcastReceiver {
        static final String ACTION = "org.ungoogled.waze.SPEEDOMETER_TEST";

        @Override public void onReceive(Context ctx, android.content.Intent intent) {
            try {
                Activity a = activity();
                if (a == null) return;
                if (intent.getBooleanExtra("clear", false)) {
                    if (speedometerTestRoot != null && speedometerTestRoot.getParent() instanceof ViewGroup) {
                        ((ViewGroup) speedometerTestRoot.getParent()).removeView(speedometerTestRoot);
                    }
                    speedometerTestRoot = null;
                    return;
                }
                if (speedometerTestRoot == null) {
                    int layoutId = a.getResources().getIdentifier("speedometer", "layout", a.getPackageName());
                    if (layoutId == 0) {
                        Log.w("UA", "speedometer self-test: layout/speedometer not found");
                        return;
                    }
                    ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
                    View root = android.view.LayoutInflater.from(a).inflate(layoutId, decor, false);
                    android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.gravity = Gravity.CENTER;
                    root.setBackgroundColor(0xFF424242);
                    decor.addView(root, lp);
                    speedometerTestRoot = root;
                }
                speedometer(speedometerTestRoot);   // sizes + attaches the auto-shrink watcher, as a real bind does
                int textId = speedometerTestRoot.getResources().getIdentifier("speedText", "id", a.getPackageName());
                int unitsId = speedometerTestRoot.getResources().getIdentifier("speedUnits", "id", a.getPackageName());
                View speedView = speedometerTestRoot.findViewById(textId);
                int speedValue = intent.getIntExtra("speed", 80);
                if (speedView instanceof TextView) ((TextView) speedView).setText(String.valueOf(speedValue));
                View unitsView = speedometerTestRoot.findViewById(unitsId);
                String units = intent.getStringExtra("units");
                if (unitsView instanceof TextView) ((TextView) unitsView).setText(units != null ? units : "km/h");
                Log.i("UA", "speedometer self-test: speed " + speedValue);
            } catch (Throwable t) {
                Log.w("UA", "speedometer self-test", t);
            }
        }
    }

    // ---- the menu row and the screen ----------------------------------------------------------

    /** The row's icon: Waze's pencil, else Android's. */
    public static int iconRes() {
        Context c = context();
        if (c != null) {
            int id = c.getResources().getIdentifier("ic_outline_edit_24px", "drawable", c.getPackageName());
            if (id != 0) return id;
        }
        return android.R.drawable.ic_menu_edit;
    }

    /**
     * The row's click handler. The patch makes it implement Waze's copy of Kotlin's Function0
     * (h.g.a.a), whose one method is invoke().
     */
    public static final class Open {
        public Object invoke() {
            Activity a = resumed.get();
            if (a != null && !a.isFinishing()) {
                try {
                    show(a);
                } catch (Throwable t) {
                    Log.w("UA", "Waze customization: screen", t);
                }
            }
            return null;
        }
    }

    private static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    /** A full-screen panel over Waze, in its day or night colours. */
    static void show(Activity a) {
        boolean night = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int bg = night ? Color.BLACK : Color.WHITE;
        int text = night ? 0xFFE8EAED : 0xFF202124;
        int sub = night ? 0xFF9AA0A6 : 0xFF5F6368;

        Dialog d = new Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 8), dp(a, 8), dp(a, 20), dp(a, 8));
        ImageButton back = new ImageButton(a);
        back.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        back.setColorFilter(text);
        back.setBackground(null);
        back.setContentDescription("Close");
        back.setOnClickListener(v -> d.dismiss());
        bar.addView(back, new LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)));
        TextView title = new TextView(a);
        title.setText("Customization");
        title.setTextColor(text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(a, 8), 0, 0, 0);
        bar.addView(title);
        root.addView(bar);

        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        List<String> list = features();
        if (list.isEmpty()) {
            body.addView(row(a, "Nothing to switch", "No patch with a switch was applied to this Waze.", null, text, sub));
        }
        for (String key : list) {
            String[] label = LABELS.get(key);
            Switch s = new Switch(a);
            s.setChecked(on(key));
            s.setOnCheckedChangeListener((CompoundButton b, boolean isOn) -> set(key, isOn));
            body.addView(row(a, label != null ? label[0] : key, label != null ? label[1] : null, s, text, sub));
            for (Value v : valuesOf(key)) body.addView(valueRow(a, v, night, text, sub));
        }
        TextView note = new TextView(a);
        note.setText("Tap a value to change it. Some changes show after Shut off and reopening Waze.");
        note.setTextColor(sub);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        note.setPadding(dp(a, 20), dp(a, 16), dp(a, 20), dp(a, 24));
        body.addView(note);

        ScrollView scroll = new ScrollView(a);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(bg));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setStatusBarColor(bg);
            w.setNavigationBarColor(bg);
            if (!night) {
                w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        }
        d.show();
    }

    /** "1,000 m", "180 min", "US (white rectangle)": [value] as shown for [label]. */
    private static String shown(Label label, Object value) {
        if (value == null) return "?";
        if (label.choices != null) {
            for (int i = 0; i < label.choices.length; i++) if (label.choices[i].equalsIgnoreCase(String.valueOf(value))) return label.choiceNames[i];
            return String.valueOf(value);
        }
        if (label.hex) return "#" + String.valueOf(value).toUpperCase(Locale.ROOT);
        if (label.tenths && value instanceof Number) {
            return String.format(Locale.getDefault(), "%.1f", ((Number) value).intValue() / 10.0) + (label.unit.isEmpty() ? "" : " " + label.unit);
        }
        if (label.hundredths && value instanceof Number) {
            return String.format(Locale.getDefault(), "%.2f", ((Number) value).intValue() / 100.0) + (label.unit.isEmpty() ? "" : " " + label.unit);
        }
        if (value instanceof Number) {
            long n = ((Number) value).longValue() / label.scale;
            return NumberFormat.getIntegerInstance().format(n) + (label.unit.isEmpty() ? "" : " " + label.unit);
        }
        return String.valueOf(value);
    }

    /** A value under its feature's switch: its title and what it is now; a tap changes it. */
    private static View valueRow(Activity a, Value v, boolean night, int text, int sub) {
        Label label = VALUE_LABELS.get(v.name);
        View r = row(a, label.title, null, null, text, sub);
        r.setPadding(dp(a, 44), dp(a, 4), dp(a, 20), dp(a, 4));
        r.setMinimumHeight(dp(a, 52));
        LinearLayout col = (LinearLayout) ((LinearLayout) r).getChildAt(0);
        TextView title = (TextView) col.getChildAt(0);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        TextView now = new TextView(a);
        now.setTextColor(sub);
        now.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        col.addView(now);
        Runnable refresh = () -> {
            Object value = effectiveValue(v.feature, v.name, v.patched);
            boolean changed = !value.equals(v.patched);
            now.setText(shown(label, value) + (changed ? "  ·  patch " + shown(label, v.patched) : ""));
        };
        refresh.run();
        r.setOnClickListener(x -> edit(a, v, label, night, refresh));
        return r;
    }

    /** The change dialog: a number (or a choice), with the patch's value and Waze's own shown, and Reset. */
    private static void edit(Activity a, Value v, Label label, boolean night, Runnable refresh) {
        int theme = night ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        Object stock = label.stock != null ? label.stock : wazeDefault(v.name);
        String info = "Patch " + shown(label, v.patched) + (stock != null ? "  ·  Waze " + shown(label, stock) : "");
        Object value = current(v.name, v.patched);
        AlertDialog.Builder b = new AlertDialog.Builder(a, theme).setTitle(label.title);
        if (label.choices != null) {
            int at = 0;
            for (int i = 0; i < label.choices.length; i++) if (label.choices[i].equalsIgnoreCase(String.valueOf(value))) at = i;
            b.setSingleChoiceItems(label.choiceNames, at, (d, which) -> {
                change(v.name, label.choices[which].equals(v.patched) ? null : label.choices[which]);
                refresh.run();
                d.dismiss();
            });
        } else {
            EditText input = new EditText(a);
            if (label.hex) {
                input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
                input.setText(String.valueOf(value).toUpperCase(Locale.ROOT));
            } else if (label.tenths) {
                input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                input.setText(String.format(Locale.ROOT, "%.1f", ((Number) value).intValue() / 10.0));
            } else if (label.hundredths) {
                input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                input.setText(String.format(Locale.ROOT, "%.2f", ((Number) value).intValue() / 100.0));
            } else {
                input.setInputType(InputType.TYPE_CLASS_NUMBER);
                input.setText(String.valueOf(((Number) value).longValue() / label.scale));
            }
            input.setSelectAllOnFocus(true);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(a, 24), dp(a, 8), dp(a, 24), 0);
            TextView unit = new TextView(a);
            unit.setTextColor(night ? 0xFF9AA0A6 : 0xFF5F6368);
            String range = label.hex ? "Six hex digits, like EBE7DD"
                    : label.tenths ? String.format(Locale.ROOT, "0–%.1f", label.max / 10.0)
                    : label.hundredths ? String.format(Locale.ROOT, "0–%.2f", label.max / 100.0)
                    : "0–" + label.max + (label.unit.isEmpty() ? "" : " " + label.unit);
            unit.setText(info + "  ·  " + range);
            box.addView(input);
            box.addView(unit);
            b.setView(box);
            b.setPositiveButton("Save", (d, w) -> {
                String typed = input.getText().toString().trim();
                try {
                    if (label.hex) {
                        String hex = typed.replaceFirst("^(#|0[xX])", "").toUpperCase(Locale.ROOT);
                        if (!hex.matches("[0-9A-F]{6}")) throw new NumberFormatException();
                        change(v.name, hex.equalsIgnoreCase(String.valueOf(v.patched)) ? null : hex);
                    } else if (label.tenths) {
                        int kept = Math.round(Float.parseFloat(typed.replace(',', '.')) * 10);
                        if (kept < 0 || kept > label.max) throw new NumberFormatException();
                        change(v.name, v.patched instanceof Integer && kept == (Integer) v.patched ? null : kept);
                    } else if (label.hundredths) {
                        int kept = Math.round(Float.parseFloat(typed.replace(',', '.')) * 100);
                        if (kept < 0 || kept > label.max) throw new NumberFormatException();
                        change(v.name, v.patched instanceof Integer && kept == (Integer) v.patched ? null : kept);
                    } else {
                        long n = Long.parseLong(typed);
                        if (n < 0 || n > label.max) throw new NumberFormatException();
                        int kept = (int) (n * label.scale);
                        change(v.name, v.patched instanceof Integer && kept == (Integer) v.patched ? null : kept);
                    }
                    refresh.run();
                } catch (NumberFormatException e) {
                    android.widget.Toast.makeText(a, label.hex ? "Enter six hex digits, like EBE7DD"
                            : label.tenths ? String.format(Locale.ROOT, "Enter a number from 0 to %.1f", label.max / 10.0)
                            : label.hundredths ? String.format(Locale.ROOT, "Enter a number from 0 to %.2f", label.max / 100.0)
                            : "Enter a number from 0 to " + label.max, android.widget.Toast.LENGTH_LONG).show();
                }
            });
            b.setNegativeButton("Cancel", null);
        }
        if (label.choices != null) b.setMessage(null);
        b.setNeutralButton("Reset", (d, w) -> {
            change(v.name, null);
            refresh.run();
        });
        AlertDialog dialog = b.create();
        dialog.show();
        // Waze's theme leaves dialog buttons white on white: Google's blue, as Waze's own dialogs use.
        int accent = night ? 0xFF8AB4F8 : 0xFF1A73E8;
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            android.widget.Button button = dialog.getButton(which);
            if (button != null) button.setTextColor(accent);
        }
    }

    private static View row(Context c, String title, String summary, Switch s, int text, int sub) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(c, 20), dp(c, 12), dp(c, 20), dp(c, 12));
        r.setMinimumHeight(dp(c, 64));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextColor(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        col.addView(t);
        if (summary != null) {
            TextView st = new TextView(c);
            st.setText(summary);
            st.setTextColor(sub);
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            col.addView(st);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (s != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(c, 12));
            r.addView(s, lp);
            r.setOnClickListener(v -> s.toggle());
        }
        return r;
    }
}
