package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Blitzer.de's settings, a screen of its own in Maps: opened from the card's long press (Einstellungen), a long press
 * on the Quick Settings tile, or "Blitzer.de" on Maps' icon. Laid out like Maps' own Settings: a 22 sp title with
 * a close button, plain rows of 16 sp titles and 14 sp summaries, in Maps' light or dark colours.
 */
public final class BlitzerSettings extends Activity {
    private static final int BG = 0xFFFFFFFF, TEXT = 0xFF1B1B1F, SUMMARY = 0xFF5F6368;
    private static final int BG_D = 0xFF131314, TEXT_D = 0xFFE3E3E3, SUMMARY_D = 0xFFC4C7C5;
    static final String EXTRA_PAGE = "io.github.tro123n.blitzer.page";
    static final String PAGE_BLITZER = "blitzer";

    private boolean dark;

    /** Opens the settings at [page] (null: the first page). */
    static void open(Context c, String page) {
        Intent i = Init.settingsIntent(c);
        if (page != null) i.putExtra(EXTRA_PAGE, page);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    private int bg() { return dark ? BG_D : BG; }
    private int text() { return dark ? TEXT_D : TEXT; }
    private int summary() { return dark ? SUMMARY_D : SUMMARY; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.start(this);
        // Maps' own theme setting (settings_preference/dark_mode: ON, OFF or FOLLOW_SYSTEM), else the system's.
        String darkMode = getSharedPreferences("settings_preference", MODE_PRIVATE).getString("dark_mode", "FOLLOW_SYSTEM");
        boolean systemNight = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        dark = "ON".equals(darkMode) || (!"OFF".equals(darkMode) && systemNight);
        String page = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_PAGE);
        if (page == null) page = PAGE_BLITZER;
        String pageTitle = blitzerTitle(page);
        setTitle(pageTitle);
        if (getActionBar() != null) getActionBar().hide();
        getWindow().getDecorView().setBackgroundColor(bg());
        getWindow().setStatusBarColor(bg());
        getWindow().setNavigationBarColor(bg());
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg());
        root.setFitsSystemWindows(true);

        FrameLayout header = new FrameLayout(this);
        header.setPadding(dp(20), dp(20), dp(20), dp(12));
        TextView title = new TextView(this);
        title.setText(pageTitle);
        title.setTextColor(text());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        header.addView(title, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        ImageView close = new ImageView(this);
        int closeRes = getResources().getIdentifier("gs_close_vd_theme_24", "drawable", getPackageName());
        close.setImageResource(closeRes != 0 ? closeRes : android.R.drawable.ic_menu_close_clear_cancel);
        close.setColorFilter(text());
        close.setContentDescription(BlitzerDe.t("Schließen", "Close"));
        close.setOnClickListener(v -> finish());
        header.addView(close, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(4), 0, dp(24));
        try {
            buildBlitzerPage(body, page);
        } catch (Throwable t) {
            BlitzerDe.log("settings: " + t);
            body.addView(rowBase(BlitzerDe.t("Fehler", "Error"), String.valueOf(t)));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        BlitzerDe.log("settings: page " + page);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Gps.relisten();
        recreate();
    }

    private boolean locationAllowed() {
        return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** One line for the Diagnose row: whether everything this Maps version offers is in. */
    private String diagnoseSummary() {
        String applied = Hooks.applied();
        int in = 0, all = 0;
        for (String part : applied.split(" ")) {
            if (part.isEmpty()) continue;
            all++;
            if (part.endsWith("+")) in++;
        }
        if (all == 0) return BlitzerDe.t("Patch-Info fehlt", "No patch info");
        return BlitzerDe.t(in + " von " + all + " Verbindungen zu Maps aktiv", in + " of " + all + " links into Maps active");
    }

    /** What works in this Maps version, and what was not found when it was patched. */
    private void buildDiagnose(LinearLayout body) {
        heading(body, BlitzerDe.t("Patch", "Patch"));
        body.addView(rowBase(BlitzerDe.t("Gepatcht", "Patched"), Hooks.patched().isEmpty() ? "?" : Hooks.patched()));
        String[][] names = {
                {"pins", BlitzerDe.t("Pins auf der Karte", "Pins on the map")},
                {"zoom", BlitzerDe.t("Pins weit rausgezoomt", "Pins far out")},
                {"camera", BlitzerDe.t("Der Karte folgen", "Following the map")},
                {"directions", BlitzerDe.t("Routen (Warnen auf der Route, Umfahren)", "Routes (warnings on the route, avoiding)")},
                {"navigation", BlitzerDe.t("Navigation erkennen", "Knowing navigation")},
                {"mute", BlitzerDe.t("Stumm wie die Navigation", "Muted with navigation")},
                {"route", BlitzerDe.t("Route einfärben", "Route colour")},
                {"lines", BlitzerDe.t("Sperrungen als Linie", "Closures as lines")},
        };
        for (String[] n : names) {
            boolean on = Hooks.has(n[0]);
            boolean used = Hooks.used(n[0]);
            String why = Hooks.problem(n[0]);
            // Found when patched and gone through since Maps started; found, not yet used; or not found.
            body.addView(rowBase((!on ? "❌ " : used ? "✅ " : "⏳ ") + n[1], !on
                    ? BlitzerDe.t("Nicht gefunden", "Not found") + (why.isEmpty() ? "" : ": " + why)
                    : used ? BlitzerDe.t("Aktiv und benutzt", "Active and in use")
                    : BlitzerDe.t("Eingebaut, seit dem Start von Maps noch nicht benutzt", "Built in, not used since Maps started")
                    + whenUsed(n[0])));
        }
        heading(body, BlitzerDe.t("Jetzt", "Now"));
        LinearLayout now = rowBase(BlitzerDe.t("Zustand", "State"), state());
        TextView nowSub = (TextView) ((LinearLayout) now.getChildAt(0)).getChildAt(1);
        body.addView(now);
        live(() -> nowSub.setText(state()));
        blitzerAction(body, BlitzerDe.t("Protokoll teilen", "Share the log"), BlitzerDe.t("Für die Fehlersuche", "For troubleshooting"), () -> {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "Hooks: " + Hooks.applied() + "\n" + Hooks.problems() + "\n" + Hooks.patched() + "\n\n" + BlitzerDe.logText());
            startActivity(Intent.createChooser(send, BlitzerDe.t("Protokoll teilen", "Share the log")));
        });
    }

    /** When Maps' code goes through the hook named [name] the first time. */
    private static String whenUsed(String name) {
        switch (name) {
            case "pins": case "zoom": return BlitzerDe.t(" (sobald die Karte zu sehen ist)", " (once the map shows)");
            case "camera": return BlitzerDe.t(" (sobald die Karte sich bewegt)", " (once the map moves)");
            case "directions": return BlitzerDe.t(" (mit der ersten Route)", " (with the first route)");
            case "navigation": case "mute": return BlitzerDe.t(" (mit der ersten Navigation)", " (with the first navigation)");
            case "route": return BlitzerDe.t(" (sobald eine Route auf der Karte ist)", " (once a route is on the map)");
            case "lines": return BlitzerDe.t(" (sobald Linien auf der Karte sind)", " (once lines are on the map)");
            default: return "";
        }
    }

    private String state() {
        android.location.Location l = Gps.lastLocation();
        return BlitzerDe.t("Standort: ", "Location: ") + (locationAllowed() ? (l == null ? BlitzerDe.t("noch keiner", "none yet")
                : l.getProvider() + String.format(java.util.Locale.ROOT, " %.4f, %.4f", l.getLatitude(), l.getLongitude()))
                : BlitzerDe.t("nicht erlaubt", "not allowed"))
                + "\n" + BlitzerDe.t("Navigation: ", "Navigation: ") + (Gps.navigatingNow() ? BlitzerDe.t("läuft", "running") : BlitzerDe.t("aus", "off"))
                + (Pins.seen() ? "" : "\n" + BlitzerDe.t("Pins: Maps' Kartenebene noch nicht gesehen", "Pins: Maps' map layer not seen yet"))
                + "\n" + BlitzerDe.status();
    }

    /** A heading between the groups of the Blitzer.de page. */
    private void heading(LinearLayout body, String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextColor(dark ? 0xFF8AB4F8 : 0xFF1A73E8);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(dp(20), dp(22), dp(20), dp(4));
        body.addView(h);
    }

    /** The patch's hook each of these settings works through (Hooks): without it, the setting says so. */
    private static final java.util.Map<String, String> HOOK_OF = new java.util.HashMap<>();

    static {
        HOOK_OF.put(BlitzerDe.KEY_MAP, "pins");
        HOOK_OF.put(BlitzerDe.KEY_FOLLOW, "camera");
        HOOK_OF.put(BlitzerDe.KEY_SEARCH_BUTTON, "camera");
        HOOK_OF.put(BlitzerDe.KEY_AVOID_CLOSURES, "directions");
        HOOK_OF.put(BlitzerDe.KEY_AVOID, "directions");
        HOOK_OF.put(BlitzerDe.KEY_AVOID_ALL, "directions");
        HOOK_OF.put(BlitzerDe.KEY_ALTERNATIVES, "directions");
    }

    /** " · Not available in this Maps version" when [key]'s hook did not find its place there. */
    private static String availability(String key) {
        String hook = HOOK_OF.get(key);
        if (hook == null || Hooks.applied().isEmpty() || Hooks.has(hook)) return "";
        return BlitzerDe.t("In dieser Maps-Version nicht verfügbar (Diagnose)", "Not available in this Maps version (Diagnostics)");
    }

    private Switch blitzerSwitch(LinearLayout body, String key, String label, String sub) {
        Switch sw = new Switch(this);
        sw.setChecked(BlitzerDe.KEY_ON.equals(key) ? BlitzerDe.enabled(this) : BlitzerDe.pref(this, key));
        String missing = availability(key);
        if (!missing.isEmpty()) sub = sub == null ? missing : sub + " · " + missing;
        body.addView(toggleRow(label, sub, sw));
        sw.setOnCheckedChangeListener((CompoundButton b, boolean on) -> BlitzerDe.set(this, key, on));
        return sw;
    }

    private void blitzerChoice(LinearLayout body, String key, String label, String[] labels, int fallback) {
        LinearLayout row = rowBase(label, labels[BlitzerDe.choice(this, key, labels.length, fallback)]);
        TextView sub = (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
        row.setOnClickListener(v -> choose(label, labels, BlitzerDe.choice(this, key, labels.length, fallback), which -> {
            BlitzerDe.setChoice(this, key, which);
            sub.setText(labels[which]);
        }));
        body.addView(row);
    }

    private void blitzerMask(LinearLayout body, String key, String label, String[] labels, int all, int fallback) {
        LinearLayout row = rowBase(label, BlitzerDe.summary(BlitzerDe.mask(this, key, all, fallback), labels));
        TextView sub = (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
        row.setOnClickListener(v -> chooseMany(label, labels, BlitzerDe.mask(this, key, all, fallback), mask -> {
            BlitzerDe.setChoice(this, key, mask);
            sub.setText(BlitzerDe.summary(mask, labels));
        }));
        body.addView(row);
    }

    /** A position choice; choosing one forgets where the view was moved to ([keyX], [keyY]). */
    private void positionChoice(LinearLayout body, String key, String label, String[] labels, int fallback, String keyX, String keyY) {
        boolean moved = BlitzerDe.prefs(this).getFloat(keyX, -1) >= 0;
        LinearLayout row = rowBase(label, moved ? BlitzerDe.t("Selbst verschoben", "Moved by you") : labels[BlitzerDe.choice(this, key, labels.length, fallback)]);
        TextView sub = (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
        row.setOnClickListener(v -> choose(label, labels, BlitzerDe.choice(this, key, labels.length, fallback), which -> {
            BlitzerDe.prefs(this).edit().remove(keyX).remove(keyY).commit();
            BlitzerDe.setChoice(this, key, which);
            sub.setText(labels[which]);
        }));
        body.addView(row);
    }

    private TextView blitzerAction(LinearLayout body, String label, String sub, Runnable action) {
        LinearLayout row = rowBase(label, sub);
        row.setOnClickListener(v -> action.run());
        body.addView(row);
        return sub == null ? null : (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
    }

    private void confirm(String title, String message, Runnable yes) {
        new AlertDialog.Builder(this, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", (d, w) -> yes.run())
                .setNegativeButton(BlitzerDe.t("Abbrechen", "Cancel"), null)
                .show();
    }

    static final String PAGE_BLITZER_MAP = "blitzer_map", PAGE_BLITZER_WARN = "blitzer_warn", PAGE_BLITZER_DRIVE = "blitzer_drive",
            PAGE_BLITZER_HAZARDS = "blitzer_hazards", PAGE_BLITZER_ROUTE = "blitzer_route", PAGE_BLITZER_OFFLINE = "blitzer_offline",
            PAGE_BLITZER_MORE = "blitzer_more", PAGE_BLITZER_DIAG = "blitzer_diag";

    /** The titles of Blitzer.de's pages. */
    static String blitzerTitle(String page) {
        switch (page) {
            case PAGE_BLITZER_MAP: return BlitzerDe.t("Was auf der Karte erscheint", "What the map shows");
            case PAGE_BLITZER_WARN: return BlitzerDe.t("Warnungen im Detail", "Warnings in detail");
            case PAGE_BLITZER_DRIVE: return BlitzerDe.t("Karte oben rechts und Route einfärben", "Card at the top right and route colour");
            case PAGE_BLITZER_HAZARDS: return BlitzerDe.t("Gefahren", "Hazards");
            case PAGE_BLITZER_ROUTE: return BlitzerDe.t("Route und Umfahren", "Route and avoiding");
            case PAGE_BLITZER_OFFLINE: return "Offline";
            case PAGE_BLITZER_MORE: return BlitzerDe.t("Daten, Sprache und Hilfe", "Data, language and help");
            case PAGE_BLITZER_DIAG: return BlitzerDe.t("Diagnose", "Diagnostics");
            default: return "Blitzer.de";
        }
    }

    /** A row opening one of Blitzer.de's pages. */
    private void blitzerPageRow(LinearLayout body, String page, String sub) {
        LinearLayout row = rowBase(blitzerTitle(page), sub);
        row.setOnClickListener(v -> open(this, page));
        body.addView(row);
    }

    /**
     * Blitzer.de, opened from its own account sheet row (or the Waze page): on and the status, then what most want
     * to change at a glance -- on the map, warning, route -- and the rest on a page per group. All read live.
     */
    private void buildBlitzerPage(LinearLayout body, String page) {
        if (!PAGE_BLITZER.equals(page) && !BlitzerDe.enabled(this)) page = PAGE_BLITZER;
        switch (page) {
            case PAGE_BLITZER_MAP: buildBlitzerMap(body); return;
            case PAGE_BLITZER_WARN: buildBlitzerWarn(body); return;
            case PAGE_BLITZER_DRIVE: buildBlitzerDrive(body); return;
            case PAGE_BLITZER_HAZARDS: buildBlitzerMap(body); return;
            case PAGE_BLITZER_ROUTE: buildBlitzerRoute(body); return;
            case PAGE_BLITZER_OFFLINE: buildBlitzerOffline(body); return;
            case PAGE_BLITZER_MORE: buildBlitzerMore(body); return;
            case PAGE_BLITZER_DIAG: buildDiagnose(body); return;
            default: break;
        }
        Switch on = new Switch(this);
        on.setChecked(BlitzerDe.enabled(this));
        body.addView(toggleRow("Blitzer.de", BlitzerDe.t("Live-Blitzer, Staus, Baustellen und Sperrungen von blitzer.de, auf der Karte und als Warnung",
                "Live cameras, jams, roadworks and closures from blitzer.de, on the map and as warnings"), on));
        on.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            BlitzerDe.set(this, BlitzerDe.KEY_ON, checked);
            recreate();
        });
        if (!BlitzerDe.enabled(this)) return;
        if (!locationAllowed()) {
            blitzerAction(body, BlitzerDe.t("⚠️ Standort erlauben", "⚠️ Allow location"),
                    BlitzerDe.t("Ohne Standort lädt und warnt Blitzer.de nicht um dich herum. Tippen zum Erlauben",
                            "Without location Blitzer.de neither loads nor warns around you. Tap to allow"),
                    () -> requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_COARSE_LOCATION}, 1));
        }
        LinearLayout statusRow = rowBase(BlitzerDe.t("Status (tippen: neu laden)", "Status (tap to reload)"), BlitzerDe.status());
        TextView statusSub = (TextView) ((LinearLayout) statusRow.getChildAt(0)).getChildAt(1);
        statusRow.setOnClickListener(v -> {
            BlitzerDe.retryNow();
            statusSub.setText(BlitzerDe.status());
        });
        body.addView(statusRow);
        live(() -> statusSub.setText(BlitzerDe.status()));

        heading(body, BlitzerDe.t("Auf der Karte", "On the map"));
        blitzerSwitch(body, BlitzerDe.KEY_MAP, BlitzerDe.t("Blitzer auf der Karte", "Cameras on the map"),
                BlitzerDe.t("Auch in der Navigation und bei der Suche, auch weit rausgezoomt", "Also while navigating and searching, far out too"));
        blitzerMask(body, BlitzerDe.KEY_HAZARDS, BlitzerDe.t("Gefahren auf der Karte", "Hazards on the map"), BlitzerDe.hazardLabels(), BlitzerDe.H_ALL, BlitzerDe.H_DEFAULT);
        if (true) {
            Switch waze = new Switch(this);
            waze.setChecked(WazeAlerts.enabled(this) && WazeAlerts.onMap(this));
            body.addView(toggleRow(BlitzerDe.t("Waze-Meldungen dazu, blau markiert 🔵", "Waze's alerts besides, marked blue 🔵"),
                    BlitzerDe.t("Mit 🔵 vor dem Symbol und „Waze ·“ im Namen. Meldet Blitzer.de dasselbe, gibt es nur den Blitzer.de-Pin, mit „+ Waze“, und nur eine Warnung. Braucht Waze mit „Meldungen mit Maps teilen“, offen (auch im Hintergrund)",
                            "With 🔵 before the symbol and \"Waze ·\" in the name. Where Blitzer.de has the same, only its pin shows, with \"+ Waze\", and one warning. Needs Waze with Share alerts with Maps, open (the background is enough)"), waze));
            waze.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
                WazeAlerts.setEnabled(this, checked);
                if (checked) WazeAlerts.setOnMap(this, true);
                // Without Blitzer.de's Waze, bearinmind's own Waze display comes back.
                if (!checked && WazeHost.only(this)) WazeHost.setOnly(this, false);
            });
            wazeOnlyRow(body);
        }
        blitzerSwitch(body, BlitzerDe.KEY_CHIP, BlitzerDe.t("Karte oben rechts: Zähler und Status", "Card at the top right: counts and status"),
                BlitzerDe.t("Blitzer und Gefahren in Sicht, „lädt …“ oder „aktuell“; bei einer Warnung klappt sie auf. Antippen: neu laden",
                        "Cameras and hazards in view, loading or up to date; a warning opens it. Tap: reload"));

        heading(body, BlitzerDe.t("Warnen", "Warning"));
        blitzerSwitch(body, BlitzerDe.KEY_ALERT, BlitzerDe.t("Warnen", "Warn"),
                BlitzerDe.t("Vor Blitzern und Gefahren auf deiner Route (ohne Route: auf der Straße, auf der du fährst)",
                        "About cameras and hazards on your route (without one: on the road you drive)"));
        blitzerChoice(body, BlitzerDe.KEY_WARN, BlitzerDe.t("Warnabstand", "Warning distance"), BlitzerDe.warnLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_CHIME, BlitzerDe.t("Ton", "Chime"), null);
        blitzerSwitch(body, BlitzerDe.KEY_VOICE, BlitzerDe.t("Sprachansage", "Voice"),
                BlitzerDe.t("„Mobiler Blitzer in 400 Metern, Tempo 50“; Musik wird leiser, still, wenn die Navigation stumm ist",
                        "\"Mobile speed trap in 400 metres, limit 50\"; music ducks, silent while navigation is muted"));
        blitzerSwitch(body, BlitzerDe.KEY_VIBRATE, BlitzerDe.t("Vibration", "Vibration"), BlitzerDe.t("Zum Beispiel für Motorradfahrer", "For riders, say"));

        heading(body, BlitzerDe.t("Route", "Route"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID_CLOSURES, BlitzerDe.t("Sperrungen umfahren", "Steer around closures"),
                BlitzerDe.t("Vor jeder Route werden die Sperrungen geladen; Google plant drumherum, auch wenn eine später dazukommt",
                        "Before each route the closures are loaded; Google plans around them, also when one turns up later"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID, BlitzerDe.t("Mobile Blitzer umfahren", "Steer around mobile traps"),
                BlitzerDe.t("Wenn es höchstens die Hälfte länger dauert", "When it takes at most half again as long"));

        heading(body, BlitzerDe.t("Mehr", "More"));
        blitzerPageRow(body, PAGE_BLITZER_MAP, BlitzerDe.t("Arten, Symbole, ab welchem Zoom, alte Meldungen, Sperrungen als Linie, Waze",
                "Kinds, symbols, from which zoom, old reports, closures as lines, Waze"));
        blitzerPageRow(body, PAGE_BLITZER_WARN, BlitzerDe.t("Wovor, nur bei zu schnellem Fahren, zweite Warnung, Lautstärke, Rand blinken, Hintergrund, stumm, Länder",
                "About what, only when speeding, second warning, volume, flashing edges, background, mute, countries"));
        blitzerPageRow(body, PAGE_BLITZER_DRIVE, BlitzerDe.t("Position, Größe, Vorschau bis 5 km, letzte Meter in Farbe, Route einfärben, Rand leuchtet",
                "Position, size, preview up to 5 km, last metres in colour, route colour, glowing edges"));
        blitzerPageRow(body, PAGE_BLITZER_ROUTE, BlitzerDe.t("Liste der Route, Alternativrouten, feste Blitzer umfahren", "The route's list, alternative routes, fixed cameras too"));
        blitzerPageRow(body, PAGE_BLITZER_OFFLINE, BlitzerDe.offlineStatus(this));
        blitzerPageRow(body, PAGE_BLITZER_MORE, BlitzerDe.t("Live-Abgleich, Neuladen, Datensparen, Sprache, melden, Statistik, Protokoll",
                "Live comparing, reloading, data saver, language, report, statistics, log"));
        blitzerPageRow(body, PAGE_BLITZER_DIAG, diagnoseSummary());
        TextView note = new TextView(this);
        note.setText(BlitzerDe.t("Hinweis: In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).",
                "Note: in Germany, drivers may not use speed camera warnings while driving (§ 23 (1c) StVO)."));
        note.setTextColor(summary());
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setPadding(dp(20), dp(16), dp(20), dp(8));
        body.addView(note);
    }

    /** What the map shows: which kinds and hazards, how they look, from which zoom, where else data comes from. */
    private void buildBlitzerMap(LinearLayout body) {
        heading(body, BlitzerDe.t("Was", "What"));
        blitzerMask(body, BlitzerDe.KEY_SHOW, BlitzerDe.t("Blitzer-Arten", "Camera kinds"), BlitzerDe.kindLabels(), BlitzerDe.SHOW_ALL, BlitzerDe.SHOW_ALL);
        blitzerMask(body, BlitzerDe.KEY_HAZARDS, BlitzerDe.t("Gefahren", "Hazards"), BlitzerDe.hazardLabels(), BlitzerDe.H_ALL, BlitzerDe.H_DEFAULT);
        blitzerChoice(body, BlitzerDe.KEY_MAX_AGE, BlitzerDe.t("Alte Meldungen", "Old reports"), BlitzerDe.maxAgeLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_CONFIRMED, BlitzerDe.t("Nur bestätigte Meldungen", "Only confirmed reports"),
                BlitzerDe.t("Blendet mobile Blitzer aus, die noch niemand bestätigt hat", "Hides mobile traps nobody has confirmed yet"));

        heading(body, BlitzerDe.t("Wie", "How"));
        String[] modes = BlitzerDe.symbolModeLabels();
        int mode = BlitzerDe.choice(this, BlitzerDe.KEY_SYMBOLS, modes.length, 2);
        LinearLayout symbols = rowBase(BlitzerDe.t("Symbole", "Symbols"), modes[mode]);
        symbols.setOnClickListener(v -> choose(BlitzerDe.t("Symbole", "Symbols"), modes, mode, which -> {
            BlitzerDe.setChoice(this, BlitzerDe.KEY_SYMBOLS, which);
            recreate();
        }));
        body.addView(symbols);
        blitzerAction(body, BlitzerDe.t("Symbole ändern", "Change the symbols"),
                BlitzerDe.t("Ein eigenes Emoji je Symbol", "Your own emoji for each"), this::chooseSymbol);
        blitzerSwitch(body, BlitzerDe.KEY_NEW, BlitzerDe.t("Neue Meldungen markieren", "Mark new reports"),
                BlitzerDe.t("🆕 vor Meldungen der letzten 30 Minuten", "🆕 before reports of the last 30 minutes"));
        String linesProblem = BlitzerLines.problem();
        blitzerSwitch(body, BlitzerDe.KEY_CLOSURE_LINES, BlitzerDe.t("Sperrungen als Linie", "Closures as lines"),
                linesProblem.isEmpty()
                        ? BlitzerDe.t("Die gesperrte Strecke als rote Linie zwischen den beiden ⛔, wie bei Blitzer.de",
                                "The closed stretch as a red line between its two ⛔, as on Blitzer.de")
                        : BlitzerDe.t("Gerade nicht: ", "Not now: ") + linesProblem);
        if (BlitzerDe.pinZoomHooked()) {
            blitzerChoice(body, BlitzerDe.KEY_PIN_ZOOM, BlitzerDe.t("Blitzer sichtbar ab", "Cameras visible from"), BlitzerDe.pinZoomLabels(), 3);
        }
        blitzerSwitch(body, BlitzerDe.KEY_FOLLOW, BlitzerDe.t("Der Karte folgen", "Follow the map"),
                BlitzerDe.t("Lädt die Blitzer dort, wo du hinschaust, zuerst genau deinen Ausschnitt", "Loads the cameras where you look, your view first"));
        blitzerSwitch(body, BlitzerDe.KEY_SEARCH_BUTTON, BlitzerDe.t("Knopf „In diesem Gebiet suchen“", "Search this area button"),
                BlitzerDe.t("Eigener Knopf oben in der Mitte, sobald du die Karte in ein Gebiet ohne geladene Blitzer schiebst; verschiebbar",
                        "Its own button at the top middle once you move the map somewhere not loaded; can be moved"));

        heading(body, BlitzerDe.t("Andere Quellen", "Other sources"));
        if (true) {
            Switch waze = new Switch(this);
            waze.setChecked(WazeAlerts.enabled(this) && WazeAlerts.onMap(this));
            body.addView(toggleRow(BlitzerDe.t("Waze-Meldungen dazu, blau markiert 🔵", "Waze's alerts besides, marked blue 🔵"),
                    BlitzerDe.t("Mit 🔵 vor dem Symbol und „Waze ·“ im Namen. Meldet Blitzer.de dasselbe, gibt es nur den Blitzer.de-Pin, mit „+ Waze“, und nur eine Warnung. Braucht Waze mit „Meldungen mit Maps teilen“, offen (auch im Hintergrund)",
                            "With 🔵 before the symbol and \"Waze ·\" in the name. Where Blitzer.de has the same, only its pin shows, with \"+ Waze\", and one warning. Needs Waze with Share alerts with Maps, open (the background is enough)"), waze));
            waze.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
                WazeAlerts.setEnabled(this, checked);
                if (checked) WazeAlerts.setOnMap(this, true);
                // Without Blitzer.de's Waze, bearinmind's own Waze display comes back.
                if (!checked && WazeHost.only(this)) WazeHost.setOnly(this, false);
            });
            wazeOnlyRow(body);
        }
    }

    /** With bearinmind's Waze display in this Maps too: Waze's alerts only through Blitzer.de (theirs off), or both. */
    private void wazeOnlyRow(LinearLayout body) {
        if (!WazeHost.theirsPresent()) return;
        Switch only = new Switch(this);
        only.setChecked(WazeHost.only(this));
        body.addView(toggleRow(BlitzerDe.t("Waze nur hier, bearinminds Waze-Anzeige aus", "Waze only here, bearinmind's Waze display off"),
                BlitzerDe.t("Die Waze-Pins und der Waze-Ton unter „Waze & external data source“ bleiben aus, damit nichts doppelt kommt; "
                        + "die Verbindung zu Waze dort bleibt", "The Waze pins and chime under Waze & external data source stay off, "
                        + "so nothing comes twice; the connection to Waze there stays"), only));
        only.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            WazeHost.setOnly(this, checked);
            recreate();
        });
    }

    /** Warnings in detail: about what, when, how loud, in the background, muting. */
    private void buildBlitzerWarn(LinearLayout body) {
        heading(body, BlitzerDe.t("Wovor und wann", "About what, and when"));
        blitzerMask(body, BlitzerDe.KEY_WARN_KINDS, BlitzerDe.t("Warnen vor", "Warn about"), BlitzerDe.kindLabels(), BlitzerDe.SHOW_ALL, BlitzerDe.SHOW_ALL);
        blitzerSwitch(body, BlitzerDe.KEY_HAZARD_WARN, BlitzerDe.t("Vor Gefahren warnen", "Warn about hazards"),
                BlitzerDe.t("Vor den gezeigten Gefahren; ein Stauende schon ab 1,5 km", "About the hazards shown; a tailback end from 1.5 km"));
        blitzerChoice(body, BlitzerDe.KEY_SPEEDING, BlitzerDe.t("Nur bei zu schnellem Fahren", "Only when speeding"), BlitzerDe.speedingLabels(), 0);
        blitzerChoice(body, BlitzerDe.KEY_SECOND, BlitzerDe.t("Zweite Warnung kurz davor", "Second warning close to it"), BlitzerDe.secondLabels(), 0);

        heading(body, BlitzerDe.t("Wie", "How"));
        blitzerSwitch(body, BlitzerDe.KEY_CARD, BlitzerDe.t("Warnung auf der Karte oben rechts", "Warning on the card at the top right"),
                BlitzerDe.t("Die Karte klappt auf: Symbol, Meter (zählen live herunter), was es ist, seit wann, dein Tempo. Aus: nur Vorschau, Ton und Ansage",
                        "The card opens: symbol, metres (counting down live), what it is, since when, your speed. Off: only the preview, chime and voice"));
        blitzerSwitch(body, BlitzerDe.KEY_SPEED_CARD, BlitzerDe.t("Dein Tempo in der Warnung", "Your speed in the warning"),
                BlitzerDe.t("Rot über dem Limit", "Red above the limit"));
        blitzerSwitch(body, BlitzerDe.KEY_SECTION, BlitzerDe.t("Abschnittskontrolle: Durchschnitt", "Section control: average"),
                BlitzerDe.t("Zeigt dein Durchschnittstempo bis zum Ende der Strecke", "Shows your average speed until the end of the section"));
        blitzerChoice(body, BlitzerDe.KEY_VOLUME, BlitzerDe.t("Lautstärke der Ansage", "Voice volume"), BlitzerDe.volumeLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_FLASH, BlitzerDe.t("Bildschirmrand blinken", "Flash the screen edges"),
                BlitzerDe.t("Ein farbiger Rahmen blinkt dreimal; die Route in der Mitte bleibt frei", "A coloured frame blinks three times; the route in the middle stays clear"));

        heading(body, BlitzerDe.t("Im Hintergrund", "In the background"));
        blitzerSwitch(body, BlitzerDe.KEY_BACKGROUND, BlitzerDe.t("Benachrichtigung im Hintergrund", "Notification in the background"),
                BlitzerDe.t("Wenn du in der Navigation eine andere App öffnest", "When you open another app while navigating"));
        blitzerSwitch(body, BlitzerDe.KEY_SERVICE, BlitzerDe.t("Im Hintergrund weiter warnen", "Keep warning in the background"),
                BlitzerDe.t("Auch ohne Navigation, wenn du Maps verlässt. Braucht mehr Akku; endet nach 20 Minuten Stillstand",
                        "Also without navigation, after leaving Maps. Uses more battery; stops after 20 minutes standing still"));

        heading(body, BlitzerDe.t("Stumm", "Muted"));
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        blitzerAction(body, muted ? BlitzerDe.t("Warnungen wieder an", "Warnings on again") : BlitzerDe.t("Warnungen 1 Stunde stumm", "Mute warnings for an hour"),
                muted ? BlitzerDe.t("Stumm bis ", "Muted until ") + BlitzerDe.clock(BlitzerDe.MUTED_UNTIL) : null, () -> {
                    BlitzerWarn.muteAll(this, muted ? 0 : 60);
                    recreate();
                });
        int mutedCount = BlitzerDe.stringSet(this, BlitzerDe.KEY_MUTED).size();
        blitzerAction(body, BlitzerDe.t("Stummgeschaltete Blitzer", "Muted cameras"),
                mutedCount + BlitzerDe.t(" (lange auf die Karte oben rechts drücken zum Stummschalten; tippen: alle wieder an)",
                        " (long-press the card at the top right to mute one; tap: all on again)"), () -> {
                    if (mutedCount == 0) return;
                    confirm(BlitzerDe.t("Stummgeschaltete Blitzer", "Muted cameras"), BlitzerDe.t("Alle wieder warnen lassen?", "Warn about all of them again?"), () -> {
                        BlitzerDe.setStringSet(this, BlitzerDe.KEY_MUTED, new java.util.HashSet<>());
                        recreate();
                    });
                });
        String[] codes = BlitzerDe.COUNTRY_CODES, names = BlitzerDe.countryLabels();
        java.util.Set<String> chosen = BlitzerDe.stringSet(this, BlitzerDe.KEY_COUNTRIES);
        int countryMask = 0;
        for (int i = 0; i < codes.length; i++) if (chosen.contains(codes[i])) countryMask |= 1 << i;
        int startMask = countryMask;
        LinearLayout countries = rowBase(BlitzerDe.t("Keine Warnungen in", "No warnings in"), countryMask == 0 ? BlitzerDe.t("Keinem Land", "No country") : BlitzerDe.summary(countryMask, names));
        TextView countriesSub = (TextView) ((LinearLayout) countries.getChildAt(0)).getChildAt(1);
        countries.setOnClickListener(v -> chooseMany(BlitzerDe.t("Keine Warnungen in", "No warnings in"), names, startMask, mask -> {
            java.util.Set<String> set = new java.util.HashSet<>();
            for (int i = 0; i < codes.length; i++) if ((mask & (1 << i)) != 0) set.add(codes[i]);
            BlitzerDe.setStringSet(this, BlitzerDe.KEY_COUNTRIES, set);
            countriesSub.setText(mask == 0 ? BlitzerDe.t("Keinem Land", "No country") : BlitzerDe.summary(mask, names));
        }));
        body.addView(countries);

    }

    /** The card at the top right (where, how big, the preview, the last metres) and the route's colour. */
    private void buildBlitzerDrive(LinearLayout body) {
        heading(body, BlitzerDe.t("Karte oben rechts", "Card at the top right"));
        blitzerSwitch(body, BlitzerDe.KEY_CHIP, BlitzerDe.t("Zähler und Status", "Counts and status"),
                BlitzerDe.t("Eine Karte oben rechts, auch in der Navigation: Blitzer und Gefahren in Sicht, was gerade passiert; bei einer Warnung klappt sie auf. Antippen: neu laden, lange drücken: stumm, Liste, Karte, melden, Einstellungen",
                        "One card at the top right, also while navigating: cameras and hazards in view, what is going on; a warning opens it. Tap: reload, long press: mute, list, map, report, settings"));
        positionChoice(body, BlitzerDe.KEY_BADGE_POS, BlitzerDe.t("Position der Karte", "Card position"), BlitzerDe.badgePositionLabels(), 0,
                BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
        blitzerChoice(body, BlitzerDe.KEY_CHIP_VERTICAL, BlitzerDe.t("Zähler", "Counts"), BlitzerDe.orientationLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_DRAG, BlitzerDe.t("Karte verschieben", "Move the card"),
                BlitzerDe.t("Mit dem Finger an eine andere Stelle ziehen; die Stelle bleibt gespeichert", "Drag it elsewhere with a finger; the place is kept"));
        blitzerChoice(body, BlitzerDe.KEY_CARD_SIZE, BlitzerDe.t("Größe der Warnung", "Size of the warning"), BlitzerDe.sizeLabels(), 1);
        blitzerChoice(body, BlitzerDe.KEY_CARD_ALPHA, BlitzerDe.t("Deckkraft der Karte", "Card opacity"), BlitzerDe.alphaLabels(), 1);
        blitzerAction(body, BlitzerDe.t("Positionen zurücksetzen", "Reset the positions"),
                BlitzerDe.t("Karte und Suchknopf wieder an ihre Standardstelle", "Card and search button back where they start"), () -> {
                    BlitzerDe.prefs(this).edit().remove(BlitzerDe.KEY_CHIP_X).remove(BlitzerDe.KEY_CHIP_Y)
                            .remove(BlitzerDe.KEY_BADGE_X).remove(BlitzerDe.KEY_BADGE_Y)
                            .remove(BlitzerDe.KEY_SEARCH_X).remove(BlitzerDe.KEY_SEARCH_Y).commit();
                    BlitzerDe.settingsChanged(this);
                    android.widget.Toast.makeText(this, BlitzerDe.t("Zurückgesetzt", "Reset"), android.widget.Toast.LENGTH_SHORT).show();
                });
        heading(body, BlitzerDe.t("Vorschau", "Preview"));
        blitzerSwitch(body, BlitzerDe.KEY_BADGE, BlitzerDe.t("Vorschau auf das Nächste", "Preview of what is next"),
                BlitzerDe.t("Schon vor dem Warnabstand klappt die Karte oben rechts auf: Symbol und Meter bis zum nächsten Blitzer auf der Route. Braucht „Warnen“",
                        "Before the warning distance the card at the top right opens: symbol and metres to the next camera on the route. Needs Warn"));
        blitzerChoice(body, BlitzerDe.KEY_BADGE_RANGE, BlitzerDe.t("Vorschau ab", "Preview from"), BlitzerDe.badgeRangeLabels(), 1);
        blitzerSwitch(body, BlitzerDe.KEY_BADGE_LIMIT, BlitzerDe.t("Tempolimit als Schild", "Limit as a sign"),
                BlitzerDe.t("Als rundes Schild neben den Metern", "As a round sign beside the metres"));
        heading(body, BlitzerDe.t("Letzte Meter vor dem Blitzer", "Last metres before a camera"));
        blitzerChoice(body, BlitzerDe.KEY_STRETCH, BlitzerDe.t("Letzte Meter vor dem Blitzer", "Last metres before a camera"), BlitzerDe.stretchLabels(), 2);
        if (BlitzerRoute.hooked()) {
            boolean own = BlitzerRoute.paintable();
            blitzerChoice(body, BlitzerDe.KEY_ROUTE_COLOUR, BlitzerDe.t("Route einfärben", "Colour the route"), BlitzerDe.routeColourLabels(), 1);
            if (own) blitzerChoice(body, BlitzerDe.KEY_ROUTE_WIDTH, BlitzerDe.t("Breite der Farbe", "Width of the colour"), BlitzerDe.routeWidthLabels(), 1);
            TextView routeNote = new TextView(this);
            String why = BlitzerRoute.paintProblem();
            routeNote.setText(BlitzerDe.t("Maps färbt seine Route auf den letzten Metern vor jedem Blitzer ein. "
                            + (own ? "Orange und Rot sind Maps' Verkehrsfarben und lassen echten Verkehr stehen. Lila, Pink, Türkis und Gelb gehen über Maps' Verkehr. Fehlt die Route vor einem Blitzer, bitte Orange wählen und Protokoll schicken. "
                            : "Eigene Farben gehen in dieser Version nicht" + (why != null ? " (" + why + ")" : "") + ", dafür Orange. ")
                            + "Später geladene Blitzer erscheinen, sobald Maps die Route neu zeichnet (neue Route oder neue Verkehrsdaten).",
                    "Maps colours its route over the last metres before each camera. "
                            + (own ? "Purple, pink, turquoise and yellow go over Maps' traffic; orange and red are Maps' traffic colours and leave real traffic as it is. "
                            : "Own colours do not work in this version" + (why != null ? " (" + why + ")" : "") + ", orange instead. ")
                            + "Cameras loaded later show once Maps draws the route again (a new route or new traffic)."));
            routeNote.setTextColor(summary());
            routeNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            routeNote.setPadding(dp(20), 0, dp(20), dp(8));
            body.addView(routeNote);
        } else {
            String why = BlitzerRoute.problem();
            body.addView(rowBase(BlitzerDe.t("Route einfärben", "Colour the route"),
                    BlitzerDe.t("Nicht verfügbar: ", "Not available: ") + (why != null ? why
                            : BlitzerDe.t("Maps neu patchen (Blitzer.de Morphe patch)", "patch Maps again (Blitzer.de Morphe patch)"))));
        }
        blitzerChoice(body, BlitzerDe.KEY_STRETCH_COLOR, BlitzerDe.t("Farbe von Karte und Rand", "Colour of the card and the edges"), BlitzerDe.stretchColorLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_GLOW, BlitzerDe.t("Bildschirmrand leuchtet", "Screen edges glow"),
                BlitzerDe.t("Auf den letzten Metern leuchtet der Rand in dieser Farbe, bis du vorbei bist; die Route in der Mitte bleibt frei",
                        "Over the last metres the edges glow in this colour until you pass; the route in the middle stays clear"));
        blitzerSwitch(body, BlitzerDe.KEY_BADGE_FREE, BlitzerDe.t("Auch ohne Route", "Without a route too"),
                BlitzerDe.t("Vorschau und Leuchten auch ohne Navigation, auf der Straße, auf der du fährst (ab dem Warnabstand)",
                        "Preview and glow without navigation too, on the road you drive (from the warning distance)"));

    }

    private void buildBlitzerRoute(LinearLayout body) {
        blitzerAction(body, BlitzerDe.t("Blitzer auf der aktuellen Route", "Cameras on the current route"),
                BlitzerDe.t("Liste mit Entfernung; antippen zeigt den Blitzer auf der Karte", "A list with distances; tap one to see it on the map"),
                () -> BlitzerBanner.routeList(this));
        blitzerSwitch(body, BlitzerDe.KEY_ALTERNATIVES, BlitzerDe.t("Blitzer pro Alternativroute", "Cameras per alternative route"),
                BlitzerDe.t("Bei der Routenplanung: Anzahl je Route als Hinweis und auf dem Blitzer-Knopf", "When planning: the count of each route in a note and on the button"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID_CLOSURES, BlitzerDe.t("Sperrungen umfahren", "Steer around closures"),
                BlitzerDe.t("Vor jeder Route werden die Sperrungen entlang der Strecke geladen. Fährt Googles Route durch eine (in gesperrter Richtung), plant Google sie drumherum, wenn es höchstens die Hälfte länger dauert. Kommt eine Sperrung später dazu, auch während der Navigation, wird neu geplant. Für den Umweg gehen Start, Ziel und die Sperrung an brouter.de",
                        "Before each route, the closures along it are loaded. When Google's route runs through one (the closed way), Google plans around it if it takes at most half again as long. A closure that turns up later, while navigating too, makes it plan again. For the detour, start, end and the closure go to brouter.de"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID, BlitzerDe.t("Mobile Blitzer umfahren", "Steer around mobile traps"),
                BlitzerDe.t("Google plant die Route an mobilen Blitzern, Anhängern und Kontrollen vorbei, wenn es höchstens die Hälfte länger dauert",
                        "Google routes around mobile traps, trailers and checks when it takes at most half again as long"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID_ALL, BlitzerDe.t("Auch feste Blitzer umfahren", "Fixed cameras too"), null);

    }

    private void buildBlitzerOffline(LinearLayout body) {
        LinearLayout offline = rowBase(BlitzerDe.t("Feste Blitzer offline", "Fixed cameras offline"), BlitzerDe.offlineStatus(this));
        TextView offlineSub = (TextView) ((LinearLayout) offline.getChildAt(0)).getChildAt(1);
        body.addView(offline);
        live(() -> offlineSub.setText(BlitzerDe.offlineStatus(this)));
        blitzerAction(body, BlitzerDe.t("Region um mich speichern", "Keep the region around me"), BlitzerDe.t("Etwa 300 × 200 km", "About 300 × 200 km"), () -> {
            if (!BlitzerDe.startOffline(this, false)) android.widget.Toast.makeText(this, BlitzerDe.t("Dein Standort ist noch nicht bekannt", "Your location is not known yet"), android.widget.Toast.LENGTH_SHORT).show();
        });
        blitzerAction(body, BlitzerDe.t("Ganz Deutschland speichern", "Keep all of Germany"),
                BlitzerDe.t("Dauert etwa eine Stunde, während Maps offen ist (Anfrage-Limit von blitzer.de)", "Takes about an hour while Maps is open (blitzer.de's request limit)"),
                () -> BlitzerDe.startOffline(this, true));
        blitzerAction(body, BlitzerDe.t("Download anhalten", "Stop the download"), null, () -> BlitzerDe.stopOffline(this));
        blitzerAction(body, BlitzerDe.t("Gespeicherte Blitzer löschen", "Delete the kept cameras"), null,
                () -> confirm(BlitzerDe.t("Offline-Blitzer", "Offline cameras"), BlitzerDe.t("Alle gespeicherten festen Blitzer löschen?", "Delete all kept fixed cameras?"),
                        () -> BlitzerDe.deleteOffline(this)));

    }

    private void buildBlitzerMore(LinearLayout body) {
        heading(body, BlitzerDe.t("Daten und Sprache", "Data and language"));
        blitzerChoice(body, BlitzerDe.KEY_INTERVAL, BlitzerDe.t("Feste Blitzer und Dauerbaustellen neu laden", "Reload fixed cameras and long-term roadworks"),
                BlitzerDe.intervalLabels(), 2);
        blitzerSwitch(body, BlitzerDe.KEY_LIVE, BlitzerDe.t("Live: jede Minute abgleichen", "Live: compare every minute"),
                BlitzerDe.t("Was du auf der Karte siehst, um dich und die Strecke voraus: mobile Blitzer, Staus, Sperrungen und Meldungen jede Minute mit Blitzer.de abgeglichen – Neues erscheint, Weggefallenes verschwindet. Vor jeder Route wird die ganze Strecke geprüft.",
                        "What the map shows, around you and the road ahead: mobile cameras, jams, closures and reports compared with Blitzer.de every minute -- new ones show, gone ones go. Before each route, all of it is checked."));
        blitzerSwitch(body, BlitzerDe.KEY_SAVER, BlitzerDe.t("Datensparmodus", "Data saver"),
                BlitzerDe.t("Im Stand wird um dich nichts neu geladen; Karte, Suche und Route laden weiter",
                        "Standing still, nothing around you is reloaded; the map, searches and routes still load"));
        Switch german = new Switch(this);
        german.setChecked(BlitzerDe.pref(this, BlitzerDe.KEY_GERMAN));
        body.addView(toggleRow("Deutsche Texte", "German texts for Blitzer.de (off: English)", german));
        german.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            BlitzerDe.set(this, BlitzerDe.KEY_GERMAN, checked);
            recreate();
        });


        heading(body, BlitzerDe.t("Melden und Hilfe", "Report and help"));
        blitzerAction(body, BlitzerDe.t("Blitzer melden oder bestätigen", "Report or confirm a camera"),
                BlitzerDe.t("Öffnet die Blitzer.de-App (oder blitzer.de): Meldungen nimmt der Server nur von dort an",
                        "Opens the Blitzer.de app (or blitzer.de): the server takes reports only from there"),
                () -> BlitzerBanner.report(this));
        TextView statsSub = blitzerAction(body, BlitzerDe.t("Statistik (tippen: zurücksetzen)", "Statistics (tap to reset)"), BlitzerWarn.stats(this), null);
        View statsRow = (View) statsSub.getParent().getParent();
        statsRow.setOnClickListener(v -> confirm(BlitzerDe.t("Statistik", "Statistics"), BlitzerDe.t("Zurücksetzen?", "Reset?"), () -> {
            BlitzerWarn.resetStats(this);
            statsSub.setText(BlitzerWarn.stats(this));
        }));
        blitzerAction(body, BlitzerDe.t("Protokoll teilen", "Share the log"), BlitzerDe.t("Für die Fehlersuche", "For troubleshooting"), () -> {
            android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, BlitzerDe.logText());
            startActivity(android.content.Intent.createChooser(send, BlitzerDe.t("Protokoll teilen", "Share the log")));
        });
    }

    /** Symbols: one of the unified pair (or a kind), then its emoji (empty: the default). */
    private void chooseSymbol() {
        boolean byKind = BlitzerDe.BY_KIND;
        String[] names = byKind ? BlitzerDe.kindLabels() : BlitzerDe.familyLabels();
        String[] now = byKind ? BlitzerDe.EMOJI.clone() : new String[]{BlitzerDe.EMOJI_FIXED, BlitzerDe.EMOJI_MOBILE};
        String[] items = new String[names.length];
        for (int i = 0; i < names.length; i++) items[i] = now[i] + "  " + names[i];
        choose(BlitzerDe.t("Symbol für …", "Symbol for …"), items, -1, which -> {
            String key = BlitzerDe.KEY_EMOJI + (byKind ? String.valueOf(which) : which == 0 ? "fixed" : "mobile");
            android.widget.EditText input = new android.widget.EditText(this);
            input.setText(now[which]);
            input.setSingleLine(true);
            new AlertDialog.Builder(this, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                    .setTitle(names[which])
                    .setMessage(BlitzerDe.t("Ein Emoji eingeben; leer = Standard", "Type an emoji; empty = default"))
                    .setView(input)
                    .setPositiveButton("OK", (d, w) -> {
                        String e = input.getText().toString().trim();
                        BlitzerDe.prefs(this).edit().putString(key, e.isEmpty() ? null : e).commit();
                        BlitzerDe.settingsChanged(this);
                        recreate();
                    })
                    .setNegativeButton(BlitzerDe.t("Abbrechen", "Cancel"), null)
                    .show();
        });
    }

    /** Runs [update] every second while this screen is open. */
    private void live(Runnable update) {
        Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                try {
                    update.run();
                } catch (Throwable t) {
                    android.util.Log.w(App.TAG, "settings status", t);
                }
                h.postDelayed(this, 1000L);
            }
        }, 1000L);
    }


    private interface Choice { void chosen(int which); }

    /** A single-choice dialog in Maps' theme, as the Location source row uses. */
    private void choose(String title, String[] labels, int checked, Choice then) {
        new AlertDialog.Builder(this, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    then.chosen(which);
                })
                .setNegativeButton(BlitzerDe.t("Abbrechen", "Cancel"), null)
                .show();
    }

    private interface Mask { void chosen(int mask); }

    /** A tick-list dialog in Maps' theme: bit i of [mask] is [labels][i]; OK hands the new mask on. */
    private void chooseMany(String title, String[] labels, int mask, Mask then) {
        boolean[] checked = new boolean[labels.length];
        for (int i = 0; i < labels.length; i++) checked[i] = (mask & (1 << i)) != 0;
        new AlertDialog.Builder(this, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(title)
                .setMultiChoiceItems(labels, checked, (d, which, on) -> checked[which] = on)
                .setPositiveButton("OK", (d, w) -> {
                    int out = 0;
                    for (int i = 0; i < checked.length; i++) if (checked[i]) out |= 1 << i;
                    then.chosen(out);
                })
                .setNegativeButton(BlitzerDe.t("Abbrechen", "Cancel"), null)
                .show();
    }


    private LinearLayout rowBase(String label, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(20), dp(10), dp(20), dp(10));
        r.setMinimumHeight(dp(60));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(text());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        col.addView(tv);
        if (sub != null) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(summary());
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    private View row(String label, String sub) { return rowBase(label, sub); }

    private View toggleRow(String label, String sub, Switch sw) {
        LinearLayout r = rowBase(label, sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(12));
        r.addView(sw, lp);
        r.setOnClickListener(v -> { if (sw.isEnabled()) sw.toggle(); });
        return r;
    }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
}
