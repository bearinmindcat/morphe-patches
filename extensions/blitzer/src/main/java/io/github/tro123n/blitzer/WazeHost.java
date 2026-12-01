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
    private static final String THEIR_MAP = "waze_alerts_map", THEIR_CHIME = "waze_alerts_chime";
    /** Ours: whether Blitzer.de takes Waze's alerts over, and what bearinmind's two switches were before. */
    static final String KEY_ONLY = "waze_only_blitzer";
    private static final String KEY_WAS_MAP = "waze_their_map_was", KEY_WAS_CHIME = "waze_their_chime_was";

    private static SharedPreferences ours(Context c) {
        return c.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE);
    }

    private static SharedPreferences theirs(Context c) {
        return c.getSharedPreferences(THEIR_PREFS, Context.MODE_PRIVATE);
    }

    /** Whether Blitzer.de takes Waze's alerts over from bearinmind's Waze display. */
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
     * Switches the take-over on or off, with bearinmind's two switches and Blitzer.de's own Waze display: on, Blitzer.de
     * shows Waze's alerts (blue) and warns about them, bearinmind's pins and chime go off; off, theirs come back as
     * they were.
     */
    static void setOnly(Context c, boolean on) {
        SharedPreferences t = theirs(c);
        SharedPreferences.Editor mine = ours(c).edit().putBoolean(KEY_ONLY, on);
        if (on) {
            if (!ours(c).contains(KEY_WAS_MAP)) {
                mine.putBoolean(KEY_WAS_MAP, t.getBoolean(THEIR_MAP, true)).putBoolean(KEY_WAS_CHIME, t.getBoolean(THEIR_CHIME, true));
            }
            // Blitzer.de's Waze display on, on the map too: the alerts must show somewhere.
            mine.putBoolean(WazeAlerts.KEY_ON, true).putBoolean(WazeAlerts.KEY_MAP, true);
            mine.commit();
            theirSwitches(c, false, false);
        } else {
            boolean map = ours(c).getBoolean(KEY_WAS_MAP, true), chime = ours(c).getBoolean(KEY_WAS_CHIME, true);
            mine.remove(KEY_WAS_MAP).remove(KEY_WAS_CHIME).commit();
            theirSwitches(c, map, chime);
        }
        BlitzerDe.log("waze: only through Blitzer.de " + (on ? "on" : "off") + ", bearinmind's pins " + theirMap(c));
        try {
            WazeAlerts.refresh(c);
            Pins.refresh();
        } catch (Throwable ignored) {
        }
    }

    /** bearinmind's "Waze alerts on the map" now (for the log). */
    static boolean theirMap(Context c) {
        return theirs(c).getBoolean(THEIR_MAP, true);
    }

    /** As Maps starts: with the take-over on, bearinmind's Waze pins and chime stay off. */
    static void apply(Context c) {
        try {
            if (!only(c) || !theirsPresent()) return;
            SharedPreferences t = theirs(c);
            if (t.getBoolean(THEIR_MAP, true) || t.getBoolean(THEIR_CHIME, true)) theirSwitches(c, false, false);
        } catch (Throwable ignored) {
        }
    }

    /**
     * bearinmind's "Waze alerts on the map" and "Chime for a Waze alert ahead": written into its settings, then its
     * own setters (they read the settings again and draw its pins again); without them its settings refresh, then its
     * pins are drawn again (SavedOnMap.refresh), so the change shows at once.
     */
    private static void theirSwitches(Context c, boolean map, boolean chime) {
        theirs(c).edit().putBoolean(THEIR_MAP, map).putBoolean(THEIR_CHIME, chime).commit();
        try {
            Class<?> w = Class.forName("org.ungoogled.ui.WazeAlerts");
            try {
                w.getMethod("setOnMap", Context.class, boolean.class).invoke(null, c, map);
                w.getMethod("setChime", Context.class, boolean.class).invoke(null, c, chime);
                return;
            } catch (Throwable ignored) {
                // Older or newer: their settings are written; their refresh reads them.
            }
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
            LinearLayout r = row(a, dark, BlitzerDe.t("Waze-Meldungen nur über Blitzer.de", "Waze's alerts only through Blitzer.de"),
                    BlitzerDe.t("Blitzer.de zeigt sie blau und warnt davor; die Waze-Pins und der Waze-Ton hier unten "
                            + "bleiben dann aus, damit nichts doppelt kommt",
                            "Blitzer.de shows them blue and warns about them; the Waze pins and chime below stay off, "
                            + "so nothing comes twice"));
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
