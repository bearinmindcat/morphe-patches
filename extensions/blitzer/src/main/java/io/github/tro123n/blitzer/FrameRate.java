package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;

/**
 * How smoothly Maps draws the navigation, and what holds it back -- read only, unless "Höchstleistung" is on
 * (performance(): bearinmind's 120 Hz kept on, the window at the screen's fastest mode).
 *
 *  - Maps itself (26.44): navigating, the map is drawn at 30 frames a second; with the phone's battery saver on only at
 *    10 (NavigationFragment, PowerManager.isPowerSaveMode());
 *  - bearinmind's "120 refresh rate" (its Customization screen) lifts the 30 to the screen's fastest rate, but leaves
 *    Maps' own low rates -- the battery saver's 10 -- as they are;
 *  - Android lowers the screen's rate by itself when the phone is hot.
 *
 * This patch draws no frame rate of its own: its card and lines take no part in Android's choice of the screen's rate
 * (neutral()), and NavPins measures what the map and the screen do (mapFps(), screenHz()).
 */
final class FrameRate {
    private FrameRate() {}

    static final int BEARINMIND_MISSING = -2, BEARINMIND_NOT_PATCHED = -1, BEARINMIND_OFF = 0, BEARINMIND_ON = 1;

    /** bearinmind's "120 refresh rate": on, off, not patched in, or none of bearinmind's patches in this Maps. */
    static int bearinmind() {
        try {
            Class<?> s = Class.forName("org.ungoogled.ui.Shapes");
            Object patched = s.getMethod("highRefreshPatched").invoke(null);
            if (!Boolean.TRUE.equals(patched)) return BEARINMIND_NOT_PATCHED;
            return s.getField("HIGH_REFRESH").getBoolean(null) ? BEARINMIND_ON : BEARINMIND_OFF;
        } catch (ClassNotFoundException e) {
            return BEARINMIND_MISSING;
        } catch (Throwable t) {
            return BEARINMIND_NOT_PATCHED;
        }
    }

    /** Whether the phone's battery saver is on: Maps then draws the navigation at 10 frames a second. */
    static boolean batterySaver(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Android's heat level (PowerManager.THERMAL_STATUS_*: 0 none to 6 shutdown), -1 unknown. */
    static int heat(Context c) {
        if (Build.VERSION.SDK_INT < 29) return -1;
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm == null ? -1 : pm.getCurrentThermalStatus();
        } catch (Throwable t) {
            return -1;
        }
    }

    static String heatText(int h) {
        if (h < 0) return "?";
        if (h == 0) return BlitzerDe.t("normal", "normal");
        if (h <= 2) return BlitzerDe.t("warm", "warm");
        return BlitzerDe.t("heiß – Android senkt die Bildrate", "hot – Android lowers the frame rate");
    }

    // ---- measured (NavPins' thread, while it draws over the navigation map) ---------------------

    private static volatile float mapFps = -1, screenHz = -1;
    private static volatile long measuredAt;
    /** The last navigation's seconds with the map moving: their average and best frame rate, the screen's, and when. */
    private static volatile float navMapAvg = -1, navMapBest = -1, navScreen = -1;
    private static volatile long navAt;
    private static int navSeconds;

    /** From NavPins, once a second: how often the map's picture changed and how often the screen asked for a frame. */
    static void measured(float map, float screen) {
        mapFps = map;
        screenHz = screen;
        measuredAt = SystemClock.uptimeMillis();
        // Kept for the diagnosis, which is read with the map no longer on the screen: only seconds the map moved in.
        if (!Gps.navigatingNow() || map < 3) return;
        if (SystemClock.uptimeMillis() - navAt > 10 * 60_000L) navSeconds = 0;   // a new drive
        navSeconds++;
        navMapAvg = navSeconds == 1 ? map : navMapAvg + (map - navMapAvg) / Math.min(navSeconds, 30);
        navMapBest = navSeconds == 1 ? map : Math.max(navMapBest, map);
        if (screen > 0) navScreen = screen;
        navAt = SystemClock.uptimeMillis();
    }

    /** The last navigation, measured: "Karte Ø 31 Bilder/s (bis 33) · Bildschirm 120 Hz · vor 4 Min.", or null. */
    static String lastDrive() {
        if (navAt == 0) return null;
        long ago = (SystemClock.uptimeMillis() - navAt) / 60_000L;
        return BlitzerDe.t("Karte Ø ", "Map avg ") + Math.round(navMapAvg) + BlitzerDe.t(" Bilder/s (bis ", " fps (up to ") + Math.round(navMapBest) + ")"
                + (navScreen > 0 ? BlitzerDe.t(" · Bildschirm ", " · screen ") + Math.round(navScreen) + " Hz" : "")
                + " · " + (ago < 1 ? BlitzerDe.t("gerade eben", "just now") : BlitzerDe.t("vor ", "") + ago + BlitzerDe.t(" Min.", " min ago"));
    }

    private static boolean fresh() {
        return SystemClock.uptimeMillis() - measuredAt < 3000;
    }

    /** Frames a second the map's picture changed (while it moved), -1 unknown. */
    static float mapFps() {
        return fresh() ? mapFps : -1;
    }

    /** Frames a second the screen asked for, -1 unknown. */
    static float screenHz() {
        return fresh() ? screenHz : -1;
    }

    // ---- told ---------------------------------------------------------------------------------

    /** For the recording, every second: "31/120" (the map's frames a second / the screen's Hz), "?" unknown. */
    static String compact() {
        float map = mapFps(), hz = screenHz();
        return (map < 0 ? "?" : String.valueOf(Math.round(map))) + "/" + (hz < 0 ? "?" : String.valueOf(Math.round(hz)));
    }

    /** One line: what the map and the screen do, and what decides it. */
    static String line(Context c) {
        StringBuilder s = new StringBuilder();
        float map = mapFps(), hz = screenHz();
        s.append(BlitzerDe.t("Karte ", "Map ")).append(map < 0 ? "?" : String.valueOf(Math.round(map)))
                .append(BlitzerDe.t(" Bilder/s · Bildschirm ", " fps · screen ")).append(hz < 0 ? "?" : String.valueOf(Math.round(hz))).append(" Hz");
        int b = bearinmind();
        s.append(" · 120 Hz (bearinmind) ").append(b == BEARINMIND_ON ? BlitzerDe.t("an", "on") : b == BEARINMIND_OFF ? BlitzerDe.t("aus", "off")
                : b == BEARINMIND_NOT_PATCHED ? BlitzerDe.t("nicht gepatcht", "not patched") : BlitzerDe.t("fehlt", "missing"));
        s.append(BlitzerDe.t(" · Energiesparmodus ", " · battery saver ")).append(batterySaver(c) ? BlitzerDe.t("AN", "ON") : BlitzerDe.t("aus", "off"));
        s.append(BlitzerDe.t(" · Temperatur ", " · temperature ")).append(heatText(heat(c)));
        return s.toString();
    }

    static final int LIMIT_NONE = 0, LIMIT_SAVER = 1, LIMIT_120_OFF = 2, LIMIT_HOT = 3;

    /** What holds Maps' navigation picture back: the battery saver, bearinmind's 120 Hz switched off, heat, or nothing. */
    static int limit(Context c) {
        if (batterySaver(c) && !(BlitzerDe.PERF && Hooks.has("powersave"))) return LIMIT_SAVER;
        if (bearinmind() == BEARINMIND_OFF) return LIMIT_120_OFF;
        if (heat(c) >= 3) return LIMIT_HOT;
        return LIMIT_NONE;
    }

    /** [limit] as a short sentence for the card and the diagnosis; null for none. */
    static String limitText(int limit) {
        switch (limit) {
            case LIMIT_SAVER:
                return BlitzerDe.t("Energiesparmodus ist an: Maps zeichnet die Navigation dann nur mit 10 Bildern pro Sekunde",
                        "Battery saver is on: Maps then draws the navigation at 10 frames a second only");
            case LIMIT_120_OFF:
                return BlitzerDe.t("„120 refresh rate“ (bearinmind) ist aus: die Navigation läuft mit 30 Bildern pro Sekunde",
                        "\"120 refresh rate\" (bearinmind) is off: navigation runs at 30 frames a second");
            case LIMIT_HOT:
                return BlitzerDe.t("Das Handy ist heiß: Android senkt die Bildrate", "The phone is hot: Android lowers the frame rate");
            default:
                return null;
        }
    }

    /** Opens where the limit is lifted: the battery saver's settings, or bearinmind's Customization screen. */
    static boolean openFix(Activity a) {
        try {
            if (batterySaver(a)) {
                a.startActivity(new Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS));
                return true;
            }
            if (bearinmind() == BEARINMIND_OFF) {
                Class<?> screen = Class.forName("org.ungoogled.ui.CustomizationActivity");
                Intent i = null;
                try {
                    // bearinmind's own way in (also where a root install declares none of its screens).
                    Method m = Class.forName("org.ungoogled.ui.Screens").getDeclaredMethod("intent", Context.class, Class.class);
                    m.setAccessible(true);
                    i = (Intent) m.invoke(null, a, screen);
                } catch (Throwable ignored) {
                    // Opened directly below.
                }
                if (i == null) i = new Intent().setClassName(a.getPackageName(), screen.getName());
                a.startActivity(i);
                return true;
            }
        } catch (Throwable t) {
            BlitzerDe.log("frame rate fix: " + t);
        }
        return false;
    }

    // ---- Höchstleistung ------------------------------------------------------------------------

    /** The display mode this patch asked Maps' window for (Höchstleistung), 0: none asked. */
    private static int askedMode;

    /**
     * Höchstleistung on Maps' screen [a]: bearinmind's "120 refresh rate" switched on and kept on (it lifts Maps' own
     * 30/60 limits on the map and the window), and the window asking for the screen's fastest mode at its resolution --
     * so the phone does not drop to 60 Hz while the map is still. Off: the window's mode given back. Main thread.
     * Returns true when bearinmind's switch was just turned on (it takes effect after Maps restarts).
     */
    static boolean performance(Activity a) {
        boolean switched = false;
        try {
            Perf.check(a);   // the threads, the CPU hint (or given back)
        } catch (Throwable t) {
            BlitzerDe.log("performance: " + t);
        }
        try {
            android.view.Window w = a.getWindow();
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            if (!BlitzerDe.PERF) {
                if (askedMode != 0 && lp.preferredDisplayModeId == askedMode) {
                    lp.preferredDisplayModeId = 0;
                    w.setAttributes(lp);
                }
                askedMode = 0;
                return false;
            }
            if (bearinmind() == BEARINMIND_OFF) {
                Class.forName("org.ungoogled.ui.Shapes").getMethod("setHighRefreshEnabled", Context.class, boolean.class).invoke(null, a, true);
                BlitzerDe.log("performance: bearinmind's 120 Hz switched on");
                switched = true;
            }
            android.view.Display d = a.getWindowManager().getDefaultDisplay();
            if (d == null) return switched;
            android.view.Display.Mode cur = d.getMode(), best = cur;
            for (android.view.Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() == cur.getPhysicalWidth() && m.getPhysicalHeight() == cur.getPhysicalHeight()
                        && m.getRefreshRate() > best.getRefreshRate() + 0.5f) best = m;
            }
            if (lp.preferredDisplayModeId != best.getModeId()) {
                lp.preferredDisplayModeId = best.getModeId();
                w.setAttributes(lp);
                BlitzerDe.log("performance: window asks for " + Math.round(best.getRefreshRate()) + " Hz");
            }
            askedMode = best.getModeId();
        } catch (Throwable t) {
            BlitzerDe.log("performance: " + t);
        }
        return switched;
    }

    /** The screen's fastest rate at its resolution, for the setting's text; 0 unknown. */
    static int fastestHz(Activity a) {
        try {
            android.view.Display d = a.getWindowManager().getDefaultDisplay();
            float best = 0;
            for (android.view.Display.Mode m : d.getSupportedModes()) best = Math.max(best, m.getRefreshRate());
            return Math.round(best);
        } catch (Throwable t) {
            return 0;
        }
    }

    // ---- this patch's own views ---------------------------------------------------------------

    private static Method setRate;
    private static float noPreference = Float.NaN;
    private static boolean unavailable;

    /**
     * [v] and everything in it take no part in Android's choice of the screen's rate (Android 15 on, "adaptive refresh
     * rate"): a small view drawn anew votes for a low rate there, and the card's lines change now and then while the
     * map runs at full speed. Main thread.
     */
    static void neutral(View v) {
        if (v == null || unavailable || Build.VERSION.SDK_INT < 35) return;
        try {
            if (setRate == null) {
                noPreference = View.class.getField("REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE").getFloat(null);
                setRate = View.class.getMethod("setRequestedFrameRate", float.class);
            }
            setRate.invoke(v, noPreference);
        } catch (Throwable t) {
            unavailable = true;
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) neutral(g.getChildAt(i));
        }
    }
}
