package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Blitzer.de on bearinmind's "Waze & external data source" page (when Maps is patched with both bundles): a row that
 * opens Blitzer.de's settings, and a switch that leaves Waze's alerts to Blitzer.de -- bearinmind's own Waze pins and
 * Waze chime go off then (and come back as they were when it is switched off again), so each alert is drawn and
 * warned about once, blue, by Blitzer.de. bearinmind's Waze connection itself (its switch, Start Waze with Maps) stays
 * as it is: both read the same broadcasts from Waze.
 */
public final class WazeHost {
    private WazeHost() {}

    /** bearinmind's settings and its Waze keys (org.ungoogled.ui.WazeAlerts). */
    private static final String THEIR_PREFS = "ungoogled_ui";
    private static final String THEIR_ON = "waze_alerts", THEIR_MAP = "waze_alerts_map", THEIR_CHIME = "waze_alerts_chime",
            THEIR_START = "waze_alerts_start";
    /** Ours: whether bearinmind's Waze is off for Blitzer.de's, and what its four switches were before. */
    static final String KEY_ONLY = "waze_only_blitzer";
    private static final String KEY_WAS_ON = "waze_their_on_was", KEY_WAS_MAP = "waze_their_map_was", KEY_WAS_CHIME = "waze_their_chime_was",
            KEY_WAS_START = "waze_their_start_was";

    private static SharedPreferences ours(Context c) {
        return c.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE);
    }

    private static SharedPreferences theirs(Context c) {
        return c.getSharedPreferences(THEIR_PREFS, Context.MODE_PRIVATE);
    }

    /** Whether bearinmind's Waze is switched off, Blitzer.de showing Waze's alerts alone. */
    static boolean only(Context c) {
        return ours(c).getBoolean(KEY_ONLY, false);
    }

    /** Whether bearinmind's Waze display is in this Maps at all. */
    static boolean theirsPresent() {
        try {
            Class.forName("org.ungoogled.ui.WazeAlerts");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * bearinmind's Waze completely off ([on]) -- its alerts, pins, chime and its starting Waze --, Blitzer.de's Waze
     * display on, so each alert shows and warns once, blue; off again, bearinmind's four switches come back as they
     * were. Blitzer.de reads Waze's broadcasts itself (and starts Waze itself if asked), so it needs nothing of theirs.
     */
    static void setOnly(Context c, boolean on) {
        boolean start = theirsOff(c, on);
        if (on) {
            ours(c).edit().putBoolean(WazeAlerts.KEY_ON, true).putBoolean(WazeAlerts.KEY_MAP, true).commit();
            // Their "Start Waze with Maps" was on: Blitzer.de's does it now.
            if (start) ours(c).edit().putBoolean(WazeAlerts.KEY_START, true).commit();
        }
        after(c, "bearinmind's Waze " + (on ? "off, Blitzer.de's on" : "back"));
    }

    /** Every Waze thing off: Blitzer.de's Waze display and bearinmind's (its switches come back with setOnly(false)). */
    static void allOff(Context c) {
        theirsOff(c, true);
        ours(c).edit().putBoolean(WazeAlerts.KEY_ON, false).putBoolean(WazeAlerts.KEY_START, false).commit();
        after(c, "all of Waze off");
    }

    private static void after(Context c, String what) {
        BlitzerDe.log("waze: " + what + " (bearinmind's alerts " + theirs(c).getBoolean(THEIR_ON, false) + ", pins " + theirMap(c) + ")");
        try {
            WazeAlerts.refresh(c);
            Pins.refresh();
        } catch (Throwable ignored) {
        }
    }

    /** bearinmind's four Waze switches off (remembered first) or back; returns whether its Waze start was on. */
    private static boolean theirsOff(Context c, boolean off) {
        SharedPreferences t = theirs(c), mine = ours(c);
        boolean start = t.getBoolean(THEIR_START, false);
        SharedPreferences.Editor e = mine.edit().putBoolean(KEY_ONLY, off);
        if (off) {
            if (!mine.contains(KEY_WAS_ON)) e.putBoolean(KEY_WAS_ON, t.getBoolean(THEIR_ON, false)).putBoolean(KEY_WAS_START, start);
            if (!mine.contains(KEY_WAS_MAP)) e.putBoolean(KEY_WAS_MAP, t.getBoolean(THEIR_MAP, true)).putBoolean(KEY_WAS_CHIME, t.getBoolean(THEIR_CHIME, true));
            e.commit();
            theirSwitches(c, false, false, false, false);
        } else {
            boolean was = mine.getBoolean(KEY_WAS_ON, t.getBoolean(THEIR_ON, false)), map = mine.getBoolean(KEY_WAS_MAP, true),
                    chime = mine.getBoolean(KEY_WAS_CHIME, true), back = mine.getBoolean(KEY_WAS_START, start);
            e.remove(KEY_WAS_ON).remove(KEY_WAS_MAP).remove(KEY_WAS_CHIME).remove(KEY_WAS_START).commit();
            theirSwitches(c, was, map, chime, back);
        }
        return start || mine.getBoolean(KEY_WAS_START, false);
    }

    /** As Maps starts: with bearinmind's Waze off, all four of its switches stay off (2.4.1 turned off two of them). */
    static void apply(Context c) {
        try {
            if (!only(c) || !theirsPresent()) return;
            SharedPreferences t = theirs(c);
            if (t.getBoolean(THEIR_ON, false) || t.getBoolean(THEIR_MAP, true) || t.getBoolean(THEIR_CHIME, true) || t.getBoolean(THEIR_START, false)) {
                theirsOff(c, true);
            }
        } catch (Throwable ignored) {
        }
    }

    /** bearinmind's "Waze alerts on the map" now (for the log). */
    static boolean theirMap(Context c) {
        return theirs(c).getBoolean(THEIR_MAP, true);
    }

    /**
     * bearinmind's Waze switches -- alerts on, on the map, chime, start Waze --: written into its settings, then its own
     * setters (they read the settings again, connect or let go of Waze and draw its pins again); without them its
     * settings refresh and its pins are drawn again (SavedOnMap.refresh), so the change shows at once.
     */
    private static void theirSwitches(Context c, boolean on, boolean map, boolean chime, boolean start) {
        theirs(c).edit().putBoolean(THEIR_ON, on).putBoolean(THEIR_MAP, map).putBoolean(THEIR_CHIME, chime).putBoolean(THEIR_START, start).commit();
        try {
            Class<?> w = Class.forName("org.ungoogled.ui.WazeAlerts");
            boolean all = true;
            all &= call(w, "setStartWaze", c, start);
            all &= call(w, "setChime", c, chime);
            all &= call(w, "setOnMap", c, map);
            all &= call(w, "setEnabled", c, on);
            if (all) return;
            java.lang.reflect.Method refresh = w.getDeclaredMethod("refresh", Context.class);
            refresh.setAccessible(true);
            refresh.invoke(null, c);
            Class<?> s = Class.forName("org.ungoogled.ui.SavedOnMap");
            java.lang.reflect.Method redraw = s.getDeclaredMethod("refresh");
            redraw.setAccessible(true);
            redraw.invoke(null);
        } catch (Throwable t) {
            BlitzerDe.log("waze: bearinmind's switches: " + t);
        }
    }

    private static boolean call(Class<?> w, String name, Context c, boolean value) {
        try {
            w.getMethod(name, Context.class, boolean.class).invoke(null, c, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static java.lang.reflect.Field theirPinsField;
    private static boolean theirPinsLooked;

    /**
     * bearinmind's own pins in Maps' place list now (its SavedOnMap keeps them in a set), or null without it. On a
     * route Maps' own places go and the pins stay: theirs stay too, as theirs would without Blitzer.de.
     */
    static java.util.Set<?> theirPins() {
        try {
            if (!theirPinsLooked) {
                theirPinsLooked = true;
                java.lang.reflect.Field f = Class.forName("org.ungoogled.ui.SavedOnMap").getDeclaredField("ours");
                f.setAccessible(true);
                theirPinsField = f;
            }
            return theirPinsField == null ? null : (java.util.Set<?>) theirPinsField.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** From the patch: bearinmind's Customization screen, at its top -- Blitzer.de's settings, card on or off. */
    public static void mainPage(Activity a, LinearLayout body) {
        try {
            boolean dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            LinearLayout open = row(a, dark, "📷 Blitzer.de", BlitzerDe.t(
                    "Blitzer, Polizei, Gefahren, Warnungen, Kästchen, Fahrmodus, Höchstleistung – alle Einstellungen",
                    "Cameras, police, hazards, warnings, card, drive mode, top performance -- all settings"));
            open.setOnClickListener(v -> BlitzerSettings.open(a, null));
            body.addView(open);
        } catch (Throwable t) {
            BlitzerDe.log("customization page: " + t);
        }
    }

    /** Called by the patch as bearinmind's Waze page builds its rows: ours first, in its look. */
    public static void page(Activity a, LinearLayout body) {
        try {
            boolean dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            LinearLayout open = row(a, dark, "Blitzer.de", BlitzerDe.t(
                    "Blitzer, Kontrollen, Staus, Baustellen, Sperrungen und Waze-Meldungen (blau): alle Einstellungen",
                    "Cameras, checks, jams, roadworks, closures and Waze's alerts (blue): all settings"));
            open.setOnClickListener(v -> BlitzerSettings.open(a, null));
            body.addView(open);
            Switch sw = new Switch(a);
            sw.setChecked(only(a));
            LinearLayout r = row(a, dark, BlitzerDe.t("Waze nur über Blitzer.de (hier alles aus)", "Waze only through Blitzer.de (all off here)"),
                    BlitzerDe.t("Blitzer.de zeigt die Meldungen blau und warnt davor; alle Waze-Einstellungen hier unten "
                            + "(Meldungen, Pins, Ton, Waze-Start) bleiben dann aus, damit nichts doppelt kommt",
                            "Blitzer.de shows the alerts blue and warns about them; all Waze settings below (alerts, pins, chime, "
                            + "starting Waze) stay off, so nothing comes twice"));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(dp(a, 12));
            r.addView(sw, lp);
            r.setOnClickListener(v -> sw.toggle());
            sw.setOnCheckedChangeListener((b, on) -> {
                if (on == only(a)) return;
                setOnly(a, on);
                // bearinmind's switches below show what they are now.
                a.recreate();
            });
            body.addView(r);
        } catch (Throwable t) {
            BlitzerDe.log("waze page: " + t);
        }
    }

    private static LinearLayout row(Context c, boolean dark, String label, String sub) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 10));
        r.setMinimumHeight(dp(c, 60));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(c);
        tv.setText(label);
        tv.setTextColor(dark ? 0xFFE3E3E3 : 0xFF1B1B1F);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        col.addView(tv);
        TextView s = new TextView(c);
        s.setText(sub);
        s.setTextColor(dark ? 0xFFC4C7C5 : 0xFF5F6368);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        col.addView(s);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setClickable(true);
        r.setFocusable(true);
        TypedValue ripple = new TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            r.setBackgroundResource(ripple.resourceId);
        }
        return r;
    }

    private static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }
}
