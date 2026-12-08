package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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
 * Blitzer.de's settings, a screen of its own in Maps: opened from the card's actions (Einstellungen), a long press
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
    /** This page is in front (its live lines update only then). */
    private boolean front;

    @Override
    protected void onResume() {
        super.onResume();
        front = true;
    }

    /** On the setup page, and whether it was gone through to its end ("Los geht's"). */
    private boolean onSetup, setupFinished;

    /**
     * Leaving the setup before its end -- "Überspringen", the ✕, the back gesture: the preset wherever nothing was
     * chosen yet (Preset); what was chosen on the pages gone through stays.
     */
    @Override
    public void finish() {
        if (onSetup) {
            boolean skipped = !setupFinished;
            onSetup = false;
            Preset.closed(this);
            if (skipped) {
                try {
                    Preset.skipped(this);
                } catch (Throwable t) {
                    BlitzerDe.log("preset: " + t);
                }
            }
        }
        super.finish();
    }

    @Override
    protected void onPause() {
        super.onPause();
        front = false;
        // Back to Maps: the card and the buttons are written anew (a language or setting may have changed).
        BlitzerBanner.settingsChanged();
    }

    private int text() { return dark ? TEXT_D : TEXT; }
    private int summary() { return dark ? SUMMARY_D : SUMMARY; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.start(this);
        Fr.ON = BlitzerDe.pref(this, BlitzerDe.KEY_MENU_FR);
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
        headerTitle = title;
        // The setup comes once: shown is enough (skipped or finished); it can be started again on the main page.
        if (PAGE_BLITZER_SETUP.equals(page)) BlitzerDe.prefs(this).edit().putBoolean(KEY_SETUP_DONE, true).apply();
        onSetup = PAGE_BLITZER_SETUP.equals(page);
        // Left open and never closed (Maps ended meanwhile): the next start counts it as skipped (Preset.leftOpen).
        if (onSetup) Preset.opened(this);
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
        if (setupBody != null) setupGo(setupBody, setupStep);   // the setup stays on its step
        else recreate();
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
        return BlitzerDe.f("%1$s von %2$s Verbindungen zu Maps aktiv", "%1$s of %2$s links into Maps active", in, all);
    }

    /** What works in this Maps version, and what was not found when it was patched. */
    private void buildDiagnose(LinearLayout body) {
        heading(body, BlitzerDe.t("Aufnahme für die Fehlersuche", "Recording for troubleshooting"));
        boolean rec = Trace.on();
        blitzerAction(body, rec ? BlitzerDe.t("⏹️ Aufnahme beenden und teilen", "⏹️ Stop the recording and share it")
                        : BlitzerDe.t("🔴 Aufnahme starten", "🔴 Start a recording"),
                rec ? BlitzerDe.t("Läuft: zurück zu Maps, das Problem nachstellen, dann hier beenden und die Datei schicken",
                        "Running: back to Maps, make the problem happen, then stop here and send the file")
                        : BlitzerDe.t("Starten, dann in Maps das Problem nachstellen und dabei ein Bildschirmvideo aufnehmen. Die Aufnahme hält Zoom, Navigation, Pins, das Kästchen und jedes Ruckeln mit Uhrzeit fest. Endet nach 15 Minuten von selbst",
                        "Start it, then make the problem happen in Maps while recording a screen video. It keeps zoom, navigation, pins, the card and every stutter with the time. Ends by itself after 15 minutes"),
                () -> {
                    if (Trace.on()) {
                        Trace.stop();
                        shareRecording();
                        recreate();
                    } else {
                        Trace.start();
                        android.widget.Toast.makeText(this, BlitzerDe.t("Aufnahme läuft – jetzt in Maps nachstellen", "Recording – now make it happen in Maps"), android.widget.Toast.LENGTH_LONG).show();
                        finish();
                    }
                });
        if (!rec && Trace.hasRecording()) {
            blitzerAction(body, BlitzerDe.t("Letzte Aufnahme teilen", "Share the last recording"), null, this::shareRecording);
        }
        heading(body, BlitzerDe.t("Patch", "Patch"));
        body.addView(rowBase(BlitzerDe.t("Gepatcht", "Patched"), Hooks.patched().isEmpty() ? "?" : Hooks.patched()));
        String[][] names = {
                {"pins", BlitzerDe.t("Pins auf der Karte", "Pins on the map")},
                {"zoom", BlitzerDe.t("Pins weit rausgezoomt", "Pins far out")},
                {"camera", BlitzerDe.t("Der Karte folgen", "Following the map")},
                {"directions", BlitzerDe.t("Routen (Warnen auf der Route, Umfahren)", "Routes (warnings on the route, avoiding)")},
                {"navigation", BlitzerDe.t("Navigation erkennen", "Knowing navigation")},
                {"mute", BlitzerDe.t("Stumm wie die Navigation", "Muted with navigation")},
                {"follow", BlitzerDe.t("Karte folgt im Fahrmodus", "Map follows in the drive mode")},
                {"trip", BlitzerDe.t("Angetippte Route erkennen", "Knowing the route you tapped")},
                {"powersave", BlitzerDe.t("Höchstleistung trotz Energiesparmodus", "Top performance despite battery saver")},
                {"limits", BlitzerDe.t("Tempolimit von Maps (Diagnose)", "Maps' speed limit (diagnosis)")},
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
        buildFrameRate(body);
        blitzerAction(body, "🚦 " + BlitzerDe.t("Tempolimit-Zustand ins Protokoll", "Speed limit state into the log"),
                BlitzerDe.t("Was Maps gerade über sein Tempolimit-Schild weiß – während einer Navigation antippen, dann das Protokoll teilen",
                        "What Maps knows about its speed limit sign now -- tap during a navigation, then share the log"), () -> {
                    BlitzerDe.log("speed limit: " + Limits.dump());
                    android.widget.Toast.makeText(this, BlitzerDe.t("Im Protokoll", "In the log"), android.widget.Toast.LENGTH_SHORT).show();
                });
        blitzerAction(body, BlitzerDe.t("Protokoll teilen", "Share the log"), BlitzerDe.t("Für die Fehlersuche", "For troubleshooting"), () -> {
            try {
                Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Hooks: " + Hooks.applied() + "\n" + Hooks.problems() + "\n" + Hooks.patched() + "\n\n" + BlitzerDe.logText());
                startActivity(Intent.createChooser(send, BlitzerDe.t("Protokoll teilen", "Share the log")));
            } catch (Throwable t) {
                android.widget.Toast.makeText(this, String.valueOf(t), android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    /**
     * How smoothly the navigation is drawn: what the last navigation measured, what decides it (Maps' 30, its 10 in the
     * battery saver, bearinmind's 120 Hz, heat), and the way to lift what holds it back.
     */
    private void buildFrameRate(LinearLayout body) {
        heading(body, BlitzerDe.t("Bildrate in der Navigation", "Frame rate in navigation"));
        String drive = FrameRate.lastDrive();
        body.addView(rowBase(BlitzerDe.t("Zuletzt gemessen", "Last measured"), drive != null ? drive
                : BlitzerDe.t("Noch nichts – gemessen wird beim Fahren, solange Blitzer über die Navigationskarte gezeichnet werden",
                "Nothing yet – measured while driving, as long as cameras are drawn over the navigation map")));
        body.addView(rowBase("⚡ " + BlitzerDe.t("Höchstleistung", "Top performance"), Perf.state()));
        LinearLayout now = rowBase(BlitzerDe.t("Jetzt", "Now"), FrameRate.line(this));
        TextView nowSub = (TextView) ((LinearLayout) now.getChildAt(0)).getChildAt(1);
        body.addView(now);
        live(() -> nowSub.setText(FrameRate.line(this)));
        body.addView(rowBase(BlitzerDe.t("Wer sie bestimmt", "What decides it"), BlitzerDe.t(
                "Maps zeichnet die Navigation mit 30 Bildern pro Sekunde, im Energiesparmodus des Handys nur mit 10. "
                        + "bearinmind „120 refresh rate“ (Konto → Customization) hebt die 30 auf die volle Rate des Bildschirms – die 10 nicht. "
                        + "Ist das Handy heiß, senkt Android die Rate selbst. Dieser Patch legt keine Bildrate fest; seine Anzeigen nehmen an Androids Wahl nicht teil.",
                "Maps draws the navigation at 30 frames a second, in the phone's battery saver at 10 only. "
                        + "bearinmind's \"120 refresh rate\" (account → Customization) lifts the 30 to the screen's full rate – not the 10. "
                        + "When the phone is hot, Android lowers the rate itself. This patch sets no frame rate; its views take no part in Android's choice.")));
        int limit = FrameRate.limit(this);
        if (limit == FrameRate.LIMIT_SAVER || limit == FrameRate.LIMIT_120_OFF) {
            blitzerAction(body, limit == FrameRate.LIMIT_SAVER ? BlitzerDe.t("🔋 Energiesparmodus ausschalten", "🔋 Switch the battery saver off")
                            : BlitzerDe.t("⚡ „120 refresh rate“ einschalten", "⚡ Switch on \"120 refresh rate\""),
                    FrameRate.limitText(limit), () -> {
                        if (!FrameRate.openFix(this)) {
                            android.widget.Toast.makeText(this, limit == FrameRate.LIMIT_SAVER
                                    ? BlitzerDe.t("Einstellungen → Akku → Energiesparmodus", "Settings → Battery → Battery saver")
                                    : BlitzerDe.t("In Maps: Konto → Customization → „120 refresh rate“", "In Maps: account → Customization → \"120 refresh rate\""),
                                    android.widget.Toast.LENGTH_LONG).show();
                        }
                    });
        } else if (limit == FrameRate.LIMIT_HOT) {
            body.addView(rowBase("🌡️ " + BlitzerDe.t("Heiß", "Hot"), FrameRate.limitText(limit)));
        }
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
            case "follow": return BlitzerDe.t(" (sobald die Karte erscheint)", " (once the map shows)");
            case "trip": return BlitzerDe.t(" (mit der ersten Routenwahl)", " (with the first route choice)");
            case "limits": return BlitzerDe.t(" (sobald Maps navigiert)", " (once Maps navigates)");
            case "powersave": return BlitzerDe.t(" (sobald Maps nach dem Energiesparmodus fragt)", " (once Maps asks about the battery saver)");
            default: return "";
        }
    }

    private String state() {
        android.location.Location l = Gps.lastLocation();
        boolean phoneOff = false;
        try {
            android.location.LocationManager lm = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            phoneOff = lm != null && !(android.os.Build.VERSION.SDK_INT >= 28 ? lm.isLocationEnabled()
                    : lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER));
        } catch (Throwable ignored) {
        }
        // How old the fix is, too: a fix of an hour ago is no position now.
        long age = l == null ? 0 : (android.os.SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000_000L;
        return BlitzerDe.t("Standort: ", "Location: ") + (locationAllowed() ? (l == null ? BlitzerDe.t("noch keiner", "none yet")
                : l.getProvider() + String.format(java.util.Locale.ROOT, " %.4f, %.4f", l.getLatitude(), l.getLongitude())
                        + BlitzerDe.f(" · vor %s s", " · %s s ago", age))
                : BlitzerDe.t("nicht erlaubt", "not allowed"))
                + (phoneOff ? " · " + BlitzerDe.t("am Handy ausgeschaltet", "switched off on the phone") : "")
                + "\n" + BlitzerDe.t("Navigation: ", "Navigation: ") + (Gps.navigatingNow() ? BlitzerDe.t("läuft", "running") : BlitzerDe.t("aus", "off"))
                + (Pins.seen() ? "" : "\n" + BlitzerDe.t("Pins: Maps' Kartenebene noch nicht gesehen", "Pins: Maps' map layer not seen yet"))
                + "\n" + BlitzerDe.t("Fahrmodus: ", "Drive mode: ") + Drive.stateText()
                + (Drive.ENABLED ? " · " + BlitzerDe.t("Mitführen: ", "following: ") + (Follow.ready() ? (Follow.modeNow() == null ? "?" : Follow.modeNow())
                        + (Follow.buttonWay() ? BlitzerDe.t(" (wie der Standort-Knopf)", " (as the location button)") : "")
                        : BlitzerDe.t("nicht verfügbar", "not available")) : "")
                + (Drive.ENABLED ? " · " + BlitzerDe.t("Linie: ", "line: ") + BlitzerLines.driveState() : "")
                + "\n" + BlitzerDe.t("Gegenrichtung: ", "Other direction: ") + (Direction.ENABLED ? (Direction.active() ? BlitzerDe.t("aktiv", "active")
                        : BlitzerDe.t("wartet auf 20 km/h", "waiting for 20 km/h")) + " · " + Direction.dropped() + BlitzerDe.t(" weggelassen", " left out")
                        : BlitzerDe.t("aus", "off"))
                + "\n" + BlitzerDe.status();
    }

    /** The recording as a text file, to any app (mail, messenger, drive). */
    private void shareRecording() {
        try {
            java.io.File dir = new java.io.File(getCacheDir(), "blitzer");
            dir.mkdirs();
            String text = Trace.text();
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Blitzer.de Aufnahme")
                    .putExtra(Intent.EXTRA_TEXT, text.length() > 90_000
                            // Too long to send whole: its head (versions and settings) and its end (what happened last).
                            ? text.substring(0, 6_000) + "\n[…]\n" + text.substring(text.length() - 84_000) : text);
            startActivity(Intent.createChooser(send, BlitzerDe.t("Aufnahme teilen", "Share the recording")));
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, String.valueOf(t), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** Marks headings (a search leaves them out). */
    private static final Object HEADING = new Object();

    /** A heading between the groups of the Blitzer.de page. */
    private void heading(LinearLayout body, String text) {
        TextView h = new TextView(this);
        h.setTag(HEADING);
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
            SharedPreferences.Editor e = BlitzerDe.prefs(this).edit().remove(keyX).remove(keyY);
            // The card's own place while navigating (moved there apart) goes too: the place chosen counts everywhere.
            if (BlitzerDe.KEY_CHIP_X.equals(keyX)) e.remove(BlitzerDe.KEY_CHIP_NAV_X).remove(BlitzerDe.KEY_CHIP_NAV_Y);
            e.apply();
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

    static final String PAGE_BLITZER_CAMS = "blitzer_cams", PAGE_BLITZER_CLOSURES = "blitzer_closures",
            PAGE_BLITZER_HAZARDS = "blitzer_hazards", PAGE_BLITZER_WARN = "blitzer_warn", PAGE_BLITZER_CARD = "blitzer_card",
            PAGE_BLITZER_ROUTE = "blitzer_route", PAGE_BLITZER_WAZE = "blitzer_waze", PAGE_BLITZER_DATA = "blitzer_data",
            PAGE_BLITZER_DIAG = "blitzer_diag", PAGE_BLITZER_FREE = "blitzer_free", PAGE_BLITZER_DISTANCE = "blitzer_distance",
            // Pages of earlier versions, still opened by old shortcuts and links.
            PAGE_BLITZER_MAP = "blitzer_map", PAGE_BLITZER_DRIVE = "blitzer_drive", PAGE_BLITZER_OFFLINE = "blitzer_offline",
            PAGE_BLITZER_MORE = "blitzer_more", PAGE_BLITZER_SETUP = "blitzer_setup";
    /** Every page, in the order of the main page (and of a search's results). */
    private static final String[] PAGES = {PAGE_BLITZER_CAMS, PAGE_BLITZER_HAZARDS, PAGE_BLITZER_WARN, PAGE_BLITZER_DISTANCE,
            PAGE_BLITZER_CARD, PAGE_BLITZER_ROUTE, PAGE_BLITZER_FREE, PAGE_BLITZER_WAZE, PAGE_BLITZER_DATA, PAGE_BLITZER_DIAG};

    /** The titles of Blitzer.de's pages. */
    static String blitzerTitle(String page) {
        switch (page) {
            case PAGE_BLITZER_CAMS: return BlitzerDe.t("📷 Blitzer und Polizei", "📷 Cameras and police");
            case PAGE_BLITZER_CLOSURES: case PAGE_BLITZER_HAZARDS: return BlitzerDe.t("⚠️ Gefahren: Staus, Unfälle, Baustellen, Sperrungen", "⚠️ Hazards: jams, accidents, roadworks, closures");
            case PAGE_BLITZER_WARN: return BlitzerDe.t("🔔 Wie gewarnt wird", "🔔 How warnings come");
            case PAGE_BLITZER_DISTANCE: return BlitzerDe.t("📏 Abstände: wann was erscheint", "📏 Distances: when what comes");
            case PAGE_BLITZER_CARD: return BlitzerDe.t("🗂️ Kästchen oben rechts", "🗂️ Card at the top right");
            case PAGE_BLITZER_ROUTE: return BlitzerDe.t("🛣️ Route", "🛣️ Route");
            case PAGE_BLITZER_FREE: return BlitzerDe.t("🚗 Fahrmodus (ohne Route)", "🚗 Drive mode (no route)");
            case PAGE_BLITZER_WAZE: return BlitzerDe.t("🔵 Waze", "🔵 Waze");
            case PAGE_BLITZER_DATA: return BlitzerDe.t("🔄 Laden, offline und Sprache", "🔄 Loading, offline and language");
            case PAGE_BLITZER_DIAG: return BlitzerDe.t("🩺 Diagnose und Hilfe", "🩺 Diagnostics and help");
            case PAGE_BLITZER_SETUP: return BlitzerDe.t("🧭 Einrichtung", "🧭 Setup");
            default: return "Blitzer.de";
        }
    }

    /** What each page holds, under its title on the main page. */
    private static String blitzerSub(String page) {
        switch (page) {
            case PAGE_BLITZER_CAMS: return BlitzerDe.t("Was wo erscheint (Karte, Kästchen, Warnung), Symbole, Zoom, umfahren, stumme Blitzer",
                    "What shows where (map, card, warning), symbols, zoom, avoiding, muted cameras");
            case PAGE_BLITZER_CLOSURES: case PAGE_BLITZER_HAZARDS: return BlitzerDe.t("Was wo erscheint (Karte, Kästchen, Warnung), rote Linie, Sperrungen umfahren",
                    "What shows where (map, card, warning), red line, avoiding closures");
            case PAGE_BLITZER_DISTANCE: return BlitzerDe.t("Vorschau und Streifen, Warnung, zweite Warnung, letzte Meter in Farbe, Gefahren – automatisch nach Tempo oder fest",
                    "Preview and strip, warning, second warning, last metres in colour, hazards -- by speed or fixed");
            case PAGE_BLITZER_WARN: return BlitzerDe.t("Unterwegs an/aus, Ton, Ansage, Lautstärke, Vibration, Rand blinken, Gegenrichtung, Bildschirm aus, Hintergrund, stumm, Länder",
                    "On the way on/off, chime, voice, volume, vibration, flashing edges, other direction, screen off, background, mute, countries");
            case PAGE_BLITZER_CARD: return BlitzerDe.t("Zeile, Streifen, Abschnittskontrolle, Position, Größe, Aussehen",
                    "Line, strip, section control, position, size, look");
            case PAGE_BLITZER_ROUTE: return BlitzerDe.t("Liste der Route, Alternativrouten, Route einfärben", "The route's list, alternatives, route colour");
            case PAGE_BLITZER_FREE: return BlitzerDe.t("Knopf auf der Karte: warnt auf deinem Weg wie auf einer Route, Linie, Karte folgt, Bildschirm an",
                    "A button on the map: warns on your way as on a route, line, map follows, screen on");
            case PAGE_BLITZER_WAZE: return BlitzerDe.t("Waze-Meldungen blau dazu, nur hier", "Waze's alerts in blue, only here");
            case PAGE_BLITZER_DATA: return BlitzerDe.t("Automatisch neu laden (alle … Minuten), der Karte folgen, Suchknopf, Datensparen, offline, Sprache",
                    "Reload by itself (every … minutes), follow the map, search button, data saver, offline, language");
            case PAGE_BLITZER_DIAG: return BlitzerDe.t("Was in deiner Maps-Version läuft, melden, Statistik, Protokoll",
                    "What runs in your Maps version, report, statistics, log");
            default: return null;
        }
    }

    /** A row opening one of Blitzer.de's pages. */
    private void blitzerPageRow(LinearLayout body, String page, String sub) {
        LinearLayout row = rowBase(blitzerTitle(page), sub);
        row.setOnClickListener(v -> open(this, page));
        body.addView(row);
    }

    /**
     * Blitzer.de: on, the status and a search over every setting; then a page per feature, each with everything
     * that belongs to it (on the map, warning, distance, avoiding). All read live.
     */
    private void buildBlitzerPage(LinearLayout body, String page) {
        if (!PAGE_BLITZER.equals(page) && !PAGE_BLITZER_SETUP.equals(page) && !BlitzerDe.enabled(this)) page = PAGE_BLITZER;
        switch (page) {
            case PAGE_BLITZER_MAP: case PAGE_BLITZER_CAMS: buildCams(body); return;
            case PAGE_BLITZER_CLOSURES: case PAGE_BLITZER_HAZARDS: buildHazards(body); return;
            case PAGE_BLITZER_WARN: buildWarn(body); return;
            case PAGE_BLITZER_DISTANCE: buildDistances(body); return;
            case PAGE_BLITZER_DRIVE: case PAGE_BLITZER_CARD: buildCard(body); return;
            case PAGE_BLITZER_ROUTE: buildRoute(body); return;
            case PAGE_BLITZER_FREE: buildDrive(body); return;
            case PAGE_BLITZER_WAZE: buildWaze(body); return;
            case PAGE_BLITZER_OFFLINE: case PAGE_BLITZER_MORE: case PAGE_BLITZER_DATA: buildData(body); return;
            case PAGE_BLITZER_DIAG: buildDiagnose(body); buildHelp(body); return;
            case PAGE_BLITZER_SETUP: buildSetup(body); return;
            default: break;
        }
        Switch on = new Switch(this);
        on.setChecked(BlitzerDe.enabled(this));
        body.addView(toggleRow("Blitzer.de", BlitzerDe.t("Live-Blitzer, Staus, Baustellen und Sperrungen von blitzer.de, auf der Karte und als Warnung",
                "Live cameras, jams, roadworks and closures from blitzer.de, on the map and as warnings"), on));
        on.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            BlitzerDe.setNow(this, BlitzerDe.KEY_ON, checked);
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
        String newer = Update.newer(this);
        if (newer != null) {
            blitzerAction(body, "🆕 " + BlitzerDe.f("Neue Version %s", "New version %s", newer),
                    BlitzerDe.f("Installiert: %s · tippen: auf GitHub herunterladen und Maps neu patchen", "Installed: %s · tap: download on GitHub and patch Maps again",
                            Update.installed()), () -> Update.open(this));
        }
        blitzerAction(body, BlitzerDe.t("🧭 Einrichtung", "🧭 Setup"),
                BlitzerDe.t("Die wichtigsten Einstellungen Schritt für Schritt: wovor warnen, wie, Fahrmodus, Hintergrund",
                        "The main settings step by step: what to warn about, how, drive mode, background"), () -> open(this, PAGE_BLITZER_SETUP));
        live(() -> statusSub.setText(BlitzerDe.status()));


        // Search: every setting of every page whose name or text has the words typed.
        android.widget.EditText search = new android.widget.EditText(this);
        search.setHint(BlitzerDe.t("🔍 Einstellung suchen, z. B. Sperrung, Ton, Zoom", "🔍 Search a setting, e.g. closure, chime, zoom"));
        search.setSingleLine(true);
        search.setTextColor(text());
        search.setHintTextColor(summary());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.setMargins(dp(16), dp(8), dp(16), dp(8));
        body.addView(search, sl);
        LinearLayout pages = new LinearLayout(this);
        pages.setOrientation(LinearLayout.VERTICAL);
        body.addView(pages);
        Runnable list = () -> {
            pages.removeAllViews();
            heading(pages, BlitzerDe.t("Funktionen", "Features"));
            for (String pg : PAGES) blitzerPageRow(pages, pg, pg.equals(PAGE_BLITZER_DIAG) ? diagnoseSummary() : blitzerSub(pg));
        TextView note = new TextView(this);
        note.setText(BlitzerDe.t("Hinweis: In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO).",
                "Note: in Germany, drivers may not use speed camera warnings while driving (§ 23 (1c) StVO)."));
        note.setTextColor(summary());
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setPadding(dp(20), dp(16), dp(20), dp(8));
        pages.addView(note);
        };
        list.run();
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                String q = s.toString().trim().toLowerCase(java.util.Locale.GERMAN);
                if (q.isEmpty()) {
                    list.run();
                    return;
                }
                pages.removeAllViews();
                syncers.clear();
                int found = 0;
                for (String pg : PAGES) found += searchPage(pages, pg, q);
                if (found == 0) pages.addView(rowBase(BlitzerDe.t("Nichts gefunden", "Nothing found"), null));
            }
        });
    }

    /** The rows of [page] matching [q], under the page's title (which opens it): how many. */
    private int searchPage(LinearLayout into, String page, String q) {
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        searching++;
        try {
            buildBlitzerPage(all, page);
        } catch (Throwable t) {
            return 0;
        } finally {
            searching--;
        }
        java.util.List<View> hits = new java.util.ArrayList<>();
        for (int i = 0; i < all.getChildCount(); i++) {
            View row = all.getChildAt(i);
            if (row instanceof TextView && !(row instanceof android.widget.EditText) && row.getTag() == HEADING) continue;
            if (words(row).toLowerCase(java.util.Locale.GERMAN).contains(q)) hits.add(row);
        }
        if (hits.isEmpty()) return 0;
        blitzerPageRow(into, page, BlitzerDe.t("Alles dazu öffnen", "Open all of it"));
        for (View row : hits) {
            all.removeView(row);
            into.addView(row);
        }
        return hits.size();
    }

    /** Every text in [v] and below. */
    private static String words(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() + " ";
        if (!(v instanceof android.view.ViewGroup)) return "";
        StringBuilder b = new StringBuilder();
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) b.append(words(g.getChildAt(i)));
        return b.toString();
    }

    /** Rows that show what another row changes (the three levels, the preview): brought up to date after each change. */
    private final java.util.List<Runnable> syncers = new java.util.ArrayList<>();

    private void sync() {
        for (Runnable r : new java.util.ArrayList<>(syncers)) {
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
    }

    /** A small grey explanation under the rows before it. */
    private void note(LinearLayout body, String text) {
        TextView n = new TextView(this);
        n.setText(text);
        n.setTextColor(summary());
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        n.setPadding(dp(20), dp(2), dp(20), dp(10));
        body.addView(n);
    }

    /**
     * What shows where, for cameras and police ([hazards] false) or the hazards: on the map, in the card (silently),
     * warned about. Map ⊇ card ⊇ warning, kept so by BlitzerDe.setLevel -- each row shows what a change did to the others.
     */
    private void levelRows(LinearLayout body, boolean hazards) {
        String[] labels = hazards ? BlitzerDe.hazardLabels() : BlitzerDe.kindLabels();
        String[] titles = {BlitzerDe.t("🗺️ Auf der Karte", "🗺️ On the map"), BlitzerDe.t("🗂️ Im Kästchen (still)", "🗂️ In the card (silent)"),
                BlitzerDe.t("🔔 Warnen", "🔔 Warn")};
        String[] explain = {
                BlitzerDe.t("Als Pin, auch auf der Route und in der Navigation", "As a pin, also on the route and while navigating"),
                BlitzerDe.t("Erscheint oben im Kästchen, wenn es vor dir liegt – ohne Ton", "Shows in the card when it is ahead of you -- without a sound"),
                BlitzerDe.t("Zusätzlich Ton, Ansage, Blinken, Vibration und Benachrichtigung (wie unter 🔔 Wie gewarnt wird eingestellt)",
                        "Plus chime, voice, flashing, vibration and notification (as set under 🔔 How warnings come)")};
        heading(body, BlitzerDe.t("Was wo erscheint", "What shows where"));
        TextView[] subs = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int level = i;
            LinearLayout row = rowBase(titles[i], BlitzerDe.summary(BlitzerDe.levels(this, hazards)[i], labels));
            LinearLayout col = (LinearLayout) row.getChildAt(0);
            subs[i] = (TextView) col.getChildAt(1);
            TextView ex = new TextView(this);
            ex.setText(explain[i]);
            ex.setTextColor(summary());
            ex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            col.addView(ex);
            row.setOnClickListener(v -> chooseMany(titles[level], labels, BlitzerDe.levels(this, hazards)[level], mask -> {
                BlitzerDe.setLevel(this, hazards, level, mask);
                sync();
            }));
            body.addView(row);
        }
        syncers.add(() -> {
            int[] m = BlitzerDe.levels(this, hazards);
            for (int i = 0; i < 3; i++) subs[i].setText(BlitzerDe.summary(m[i], labels));
        });
        note(body, BlitzerDe.t("Immer gilt: Wovor gewarnt wird, steht auch im Kästchen und auf der Karte. Nimmst du etwas von der Karte, verschwindet es auch aus Kästchen und Warnung – die Zeilen passen sich gegenseitig an.",
                "Always: what you are warned about is also in the card and on the map. Take something off the map and it leaves the card and the warning too -- the rows follow each other."));
        blitzerAction(body, BlitzerDe.t("Empfohlen einstellen", "Recommended settings"),
                BlitzerDe.t("Blitzer und Polizei: Karte, Kästchen und Warnung · Gefahren: Karte und Kästchen, ohne Warnung",
                        "Cameras and police: map, card and warning · Hazards: map and card, no warning"), () -> {
                    for (boolean h : new boolean[]{false, true}) {
                        int[] d = BlitzerDe.levelDefaults(h);
                        BlitzerDe.setLevel(this, h, 0, d[0]);
                        BlitzerDe.setLevel(this, h, 1, d[1]);
                        BlitzerDe.setLevel(this, h, 2, d[2]);
                    }
                    sync();
                    android.widget.Toast.makeText(this, BlitzerDe.t("Empfohlene Auswahl gesetzt", "Recommended choice set"), android.widget.Toast.LENGTH_SHORT).show();
                });
    }

    // ---- the first-start setup ---------------------------------------------------------------------------

    private static final int REQ_EXPORT = 41, REQ_IMPORT = 42;

    @Override
    protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        try {
            if (request == REQ_EXPORT) {
                try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    out.write(Backup.export(this).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                android.widget.Toast.makeText(this, BlitzerDe.t("Einstellungen gesichert", "Settings backed up"), android.widget.Toast.LENGTH_SHORT).show();
            } else if (request == REQ_IMPORT) {
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    byte[] b = new byte[8192];
                    for (int n; (n = in.read(b)) > 0 && buf.size() < (1 << 20); ) buf.write(b, 0, n);
                }
                int n = Backup.restore(this, new String(buf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
                android.widget.Toast.makeText(this, BlitzerDe.f("%s Einstellungen eingelesen", "%s settings restored", n), android.widget.Toast.LENGTH_SHORT).show();
                recreate();
            }
        } catch (Throwable t) {
            BlitzerDe.log("backup: " + t);
            android.widget.Toast.makeText(this, BlitzerDe.t("Das ging nicht: ", "That did not work: ") + t.getMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** Kept once the setup was shown (it comes once, the first time Maps opens with the patch). */
    static final String KEY_SETUP_DONE = "blitzer_setup_done";
    private static boolean setupAskedThisRun;
    private int setupStep;
    private LinearLayout setupBody;
    private TextView headerTitle;
    private static final int SETUP_STEPS = 7;

    /** From the card being put on Maps: the setup, once, a moment after Maps first shows its map with the patch. */
    static void maybeSetup(Activity a) {
        if (setupAskedThisRun || a == null) return;
        setupAskedThisRun = true;
        if (BlitzerDe.prefs(a).getBoolean(KEY_SETUP_DONE, false)) return;
        BlitzerDe.MAIN.postDelayed(() -> {
            // Not over a navigation or while driving (Maps opened on the way, a link to a place): next time Maps shows.
            if (a.isFinishing() || a.isDestroyed() || Gps.resumedCount() == 0 || Gps.navigatingNow() || BlitzerWarn.speed() > 15) {
                setupAskedThisRun = false;   // next time Maps shows
                return;
            }
            try {
                open(a, PAGE_BLITZER_SETUP);
            } catch (Throwable t) {
                BlitzerDe.log("setup: " + t);
            }
        }, 1500);
    }

    private int accent() { return dark ? 0xFF8AB4F8 : 0xFF1A73E8; }

    /** The setup's current step drawn anew into [body], scrolled to its top. */
    private void setupGo(LinearLayout body, int step) {
        setupStep = Math.max(0, Math.min(SETUP_STEPS - 1, step));
        body.removeAllViews();
        buildSetup(body);
        if (headerTitle != null) headerTitle.setText(blitzerTitle(PAGE_BLITZER_SETUP));
        if (body.getParent() instanceof ScrollView) ((ScrollView) body.getParent()).scrollTo(0, 0);
    }

    private TextView setupText(String s, int sp, boolean bold, int colour) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(24), dp(6), dp(24), dp(6));
        return t;
    }

    /** A choice as a large card: [selected] outlined in blue. */
    private View setupCard(String title, String sub, boolean selected, Runnable onTap) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(14), dp(18), dp(14));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(selected ? 2 : 1), selected ? accent() : (dark ? 0xFF444746 : 0xFFDADCE0));
        bg.setColor(selected ? (dark ? 0x338AB4F8 : 0x141A73E8) : 0);
        c.setBackground(bg);
        TextView t = new TextView(this);
        t.setText((selected ? "✓ " : "") + title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTextColor(text());
        t.setTypeface(Typeface.DEFAULT_BOLD);
        c.addView(t);
        if (sub != null) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            s.setTextColor(summary());
            s.setPadding(0, dp(4), 0, 0);
            c.addView(s);
        }
        c.setOnClickListener(v -> onTap.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(20), dp(6), dp(20), dp(6));
        c.setLayoutParams(lp);
        return c;
    }

    /** The three levels of cameras or hazards set at once (consistent, see BlitzerDe.norm). */
    private void setLevels(boolean hazards, int map, int card, int warn) {
        BlitzerDe.setLevel(this, hazards, 0, map);
        BlitzerDe.setLevel(this, hazards, 1, card);
        BlitzerDe.setLevel(this, hazards, 2, warn);
    }

    private boolean levelsAre(boolean hazards, int map, int card, int warn) {
        int[] m = BlitzerDe.levels(this, hazards), n = BlitzerDe.norm(new int[]{map, card, warn});
        return java.util.Arrays.equals(m, n);
    }

    /**
     * The setup, a step a page, as apps do on their first start: language, what to be warned about, the hazards, how,
     * the drive mode, in the background, done. Each choice counts at once; everything stays changeable in the settings.
     */
    private void buildSetup(LinearLayout body) {
        setupBody = body;
        int step = setupStep;
        // Progress: a bar of steps.
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(24), dp(4), dp(24), dp(10));
        for (int i = 0; i < SETUP_STEPS; i++) {
            View seg = new View(this);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(dp(2));
            g.setColor(i <= step ? accent() : (dark ? 0xFF444746 : 0xFFDADCE0));
            seg.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(4), 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            bar.addView(seg, lp);
        }
        body.addView(bar);
        body.addView(setupText(BlitzerDe.f("Schritt %1$s von %2$s", "Step %1$s of %2$s", step + 1, SETUP_STEPS), 13, false, summary()));
        int pick = dark ? 0xFF8AB4F8 : 0xFF1A73E8;
        int H = BlitzerDe.H_DEFAULT, C = BlitzerDe.SHOW_ALL, POLICE = 1 << BlitzerDe.G_POLICE;
        switch (step) {
            case 0: {
                body.addView(setupText("👋 " + BlitzerDe.t("Willkommen bei Blitzer.de in Maps", "Welcome to Blitzer.de in Maps"), 24, true, text()));
                body.addView(setupText(BlitzerDe.t("Blitzer, Polizeikontrollen, Staus, Baustellen und Sperrungen direkt auf Maps' Karte – mit Warnungen auf deiner Route oder im Fahrmodus. Ein paar kurze Fragen, dann geht's los.",
                        "Cameras, police checks, jams, roadworks and closures right on Maps' map -- with warnings on your route or in the drive mode. A few quick questions, then off you go."), 15, false, summary()));
                body.addView(setupText("Sprache · Language · Langue", 16, true, text()));
                int language = !BlitzerDe.pref(this, BlitzerDe.KEY_GERMAN) ? 1 : BlitzerDe.pref(this, BlitzerDe.KEY_MENU_FR) ? 2 : 0;
                String[] names = {"🇩🇪 Deutsch", "🇬🇧 English", "🇫🇷 Français"};
                for (int i = 0; i < 3; i++) {
                    final int which = i;
                    body.addView(setupCard(names[i], null, language == i, () -> {
                        BlitzerDe.prefs(this).edit().putBoolean(BlitzerDe.KEY_MENU_FR, which == 2).commit();
                        Fr.ON = which == 2;
                        BlitzerDe.setNow(this, BlitzerDe.KEY_GERMAN, which != 1);
                        try {
                            BlitzerVoice.channels(this);
                        } catch (Throwable ignored) {
                        }
                        setupGo(body, 0);
                    }));
                }
                break;
            }
            case 1: {
                body.addView(setupText("📷 " + BlitzerDe.t("Wovor möchtest du gewarnt werden?", "What do you want to be warned about?"), 22, true, text()));
                body.addView(setupText(BlitzerDe.t("Gewarnt heißt: Ton, Ansage, Blinken und Vibration. Auf der Karte siehst du immer alle Blitzer.",
                        "Warned means: chime, voice, flashing and vibration. The map always shows every camera."), 15, false, summary()));
                body.addView(setupCard(BlitzerDe.t("Blitzer aller Art und Polizei", "Cameras of all kinds and police") + BlitzerDe.t(" (empfohlen)", " (recommended)"),
                        BlitzerDe.t("Mobile und feste Blitzer, Rotlicht, Abschnittskontrollen, Polizei- und Alkoholkontrollen",
                                "Mobile and fixed cameras, red light, section controls, police and alcohol checks"),
                        levelsAre(false, C, C, C), () -> { setLevels(false, C, C, C); setupGo(body, 1); }));
                body.addView(setupCard(BlitzerDe.t("Nur Blitzer, keine Polizei", "Cameras only, no police"),
                        BlitzerDe.t("Polizeikontrollen erscheinen still im Kästchen", "Police checks show silently in the card"),
                        levelsAre(false, C, C, C & ~POLICE), () -> { setLevels(false, C, C, C & ~POLICE); setupGo(body, 1); }));
                body.addView(setupCard(BlitzerDe.t("Nicht warnen – nur anzeigen", "No warnings -- just show them"),
                        BlitzerDe.t("Was vor dir liegt, steht still im Kästchen; kein Ton, keine Ansage", "What lies ahead shows silently in the card; no chime, no voice"),
                        levelsAre(false, C, C, 0), () -> { setLevels(false, C, C, 0); setupGo(body, 1); }));
                break;
            }
            case 2: {
                body.addView(setupText("⚠️ " + BlitzerDe.t("Und Staus, Unfälle, Baustellen, Sperrungen?", "And jams, accidents, roadworks, closures?"), 22, true, text()));
                body.addView(setupText(BlitzerDe.t("Diese Gefahren kommen auch von Blitzer.de.", "These hazards come from Blitzer.de too."), 15, false, summary()));
                body.addView(setupCard(BlitzerDe.t("Still im Kästchen zeigen", "Show silently in the card") + BlitzerDe.t(" (empfohlen)", " (recommended)"),
                        BlitzerDe.t("Auf der Karte und im Kästchen, wenn sie vor dir liegen – ohne Warnung", "On the map and in the card when ahead of you -- without a warning"),
                        levelsAre(true, H, H, 0), () -> { setLevels(true, H, H, 0); setupGo(body, 2); }));
                body.addView(setupCard(BlitzerDe.t("Auch davor warnen", "Warn about them too"),
                        BlitzerDe.t("Mit Ton und Ansage, wie bei Blitzern", "With chime and voice, like cameras"),
                        levelsAre(true, H, H, H), () -> { setLevels(true, H, H, H); setupGo(body, 2); }));
                body.addView(setupCard(BlitzerDe.t("Nur auf der Karte", "Only on the map"), BlitzerDe.t("Nicht im Kästchen, keine Warnung", "Not in the card, no warning"),
                        levelsAre(true, H, 0, 0), () -> { setLevels(true, H, 0, 0); setupGo(body, 2); }));
                body.addView(setupCard(BlitzerDe.t("Gar nicht", "Not at all"), BlitzerDe.t("Keine Gefahren auf der Karte", "No hazards on the map"),
                        levelsAre(true, 0, 0, 0), () -> { setLevels(true, 0, 0, 0); setupGo(body, 2); }));
                break;
            }
            case 3: {
                body.addView(setupText("🔔 " + BlitzerDe.t("Wie soll gewarnt werden?", "How should it warn you?"), 22, true, text()));
                body.addView(setupText(BlitzerDe.t("Tippe an, was du möchtest – mehreres geht.", "Tap what you want -- several are fine."), 15, false, summary()));
                String[][] ways = {
                        {BlitzerDe.KEY_CHIME, "🔔 " + BlitzerDe.t("Ton", "Chime"), BlitzerDe.t("Ein kurzer Warnton", "A short warning sound")},
                        {BlitzerDe.KEY_VOICE, "🗣️ " + BlitzerDe.t("Sprachansage", "Voice"), BlitzerDe.t("„Mobiler Blitzer in 500 Metern, 50“", "\"Mobile camera in 500 metres, 50\"")},
                        {BlitzerDe.KEY_VIBRATE, "📳 " + BlitzerDe.t("Vibration", "Vibration"), BlitzerDe.t("Auch wenn der Ton aus ist", "Also with the sound off")},
                        {BlitzerDe.KEY_FLASH, "✨ " + BlitzerDe.t("Bildschirmrand blinken", "Flash the screen edges"), BlitzerDe.t("Ein farbiger Rahmen blinkt kurz", "A coloured frame blinks briefly")},
                };
                for (String[] w : ways) {
                    boolean on = BlitzerDe.pref(this, w[0]);
                    body.addView(setupCard(w[1], w[2], on, () -> { BlitzerDe.setNow(this, w[0], !on); setupGo(body, 3); }));
                }
                break;
            }
            case 4: {
                body.addView(setupText("🚗 " + BlitzerDe.t("Warnen ohne Route?", "Warnings without a route?"), 22, true, text()));
                body.addView(setupText(BlitzerDe.t("Mit Route warnt Blitzer.de immer. Der Fahrmodus warnt auch ohne Route – auf dem Weg, den du wahrscheinlich fährst, mit blauer Linie, und die Karte folgt dir.",
                        "With a route Blitzer.de always warns. The drive mode warns without one too -- on the way you most likely drive, with a blue line, the map following you."), 15, false, summary()));
                int how = BlitzerDe.choice(this, BlitzerDe.KEY_DRIVE_HOW, 3, 0);
                String[] subs = {BlitzerDe.t("Ohne Route nur Warnungen auf der Straße, auf der du gerade fährst", "Without a route only warnings on the road you are on"),
                        BlitzerDe.t("Du startest ihn mit „🚗 Fahrmodus“ im Kästchen oder auf der Karte", "You start it with \"🚗 Drive mode\" on the card or the map"),
                        BlitzerDe.t("Startet von selbst, sobald du schneller als 20 km/h fährst", "Starts by itself once you drive faster than 20 km/h")};
                String[] labels = BlitzerDe.driveHowLabels();
                for (int i = 0; i < 3; i++) {
                    final int which = i;
                    body.addView(setupCard(labels[i], subs[i], how == i, () -> {
                        BlitzerDe.prefs(this).edit().putInt(BlitzerDe.KEY_DRIVE_HOW, which).commit();
                        BlitzerDe.settingsChanged(this);
                        setupGo(body, 4);
                    }));
                }
                break;
            }
            case 5: {
                body.addView(setupText("📱 " + BlitzerDe.t("Auch warnen, wenn Maps nicht zu sehen ist?", "Warn when Maps is not on the screen?"), 22, true, text()));
                boolean bg = BlitzerDe.pref(this, BlitzerDe.KEY_BACKGROUND), svc = BlitzerDe.pref(this, BlitzerDe.KEY_SERVICE);
                body.addView(setupCard(BlitzerDe.t("Nur solange Maps offen ist", "Only while Maps is open"), BlitzerDe.t("Spart Akku", "Saves battery"),
                        !bg && !svc, () -> { setBackground(false, false); setupGo(body, 5); }));
                body.addView(setupCard(BlitzerDe.t("In der Navigation auch im Hintergrund", "While navigating, in the background too") + BlitzerDe.t(" (empfohlen)", " (recommended)"),
                        BlitzerDe.t("Öffnest du unterwegs eine andere App, kommt die Warnung als Benachrichtigung", "Open another app on the way and the warning comes as a notification"),
                        bg && !svc, () -> { setBackground(true, false); setupGo(body, 5); }));
                body.addView(setupCard(BlitzerDe.t("Immer im Hintergrund weiter warnen", "Always keep warning in the background"),
                        BlitzerDe.t("Auch ohne Navigation, nachdem du Maps verlassen hast. Braucht mehr Akku", "Also without navigation, after leaving Maps. Uses more battery"),
                        bg && svc, () -> { setBackground(true, true); setupGo(body, 5); }));
                break;
            }
            default: {
                body.addView(setupText("✅ " + BlitzerDe.t("Fertig!", "All set!"), 24, true, text()));
                body.addView(setupText(BlitzerDe.t("Alles lässt sich jederzeit ändern: Maps → Einstellungen → Blitzer.de, oder im Kästchen auf der Karte antippen.",
                        "Everything can be changed any time: Maps → Settings → Blitzer.de, or tap the card on the map."), 15, false, summary()));
                body.addView(setupText(levelOverview(false), 14, false, text()));
                body.addView(setupText(levelOverview(true), 14, false, text()));
                if (!locationAllowed()) {
                    body.addView(setupCard("📍 " + BlitzerDe.t("Standort erlauben", "Allow location"),
                            BlitzerDe.t("Ohne Standort kann Blitzer.de nicht warnen", "Without location Blitzer.de cannot warn"), false,
                            () -> requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, 1)));
                }
                if (BlitzerDe.pref(this, BlitzerDe.KEY_MENU_FR) || !BlitzerDe.pref(this, BlitzerDe.KEY_GERMAN)) {
                    body.addView(setupText(BlitzerDe.t("Die Sprache gilt überall, sobald Maps einmal ganz geschlossen und neu geöffnet wurde.",
                            "The language applies everywhere once Maps was closed completely and opened again."), 13, false, summary()));
                }
                body.addView(setupText("⚖️ " + BlitzerDe.t("In Deutschland dürfen Fahrer Blitzer-Warner während der Fahrt nicht benutzen (§ 23 Abs. 1c StVO). Die Nutzung liegt in deiner Verantwortung.",
                        "In Germany drivers may not use camera warners while driving (§ 23 (1c) StVO). Using it is your own responsibility."), 13, false, summary()));
                break;
            }
        }
        // Back and next.
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(dp(20), dp(18), dp(20), dp(8));
        TextView back = new TextView(this);
        back.setText(step == 0 ? BlitzerDe.t("Überspringen", "Skip") : BlitzerDe.t("Zurück", "Back"));
        back.setTextColor(pick);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        back.setPadding(dp(8), dp(12), dp(8), dp(12));
        back.setOnClickListener(v -> {
            if (step == 0) finish();   // skipped: the preset (see finish)
            else setupGo(body, step - 1);
        });
        nav.addView(back, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView next = new TextView(this);
        boolean last = step == SETUP_STEPS - 1;
        next.setText(last ? BlitzerDe.t("Los geht's", "Let's go") : BlitzerDe.t("Weiter", "Next"));
        next.setTextColor(dark ? 0xFF062E6F : 0xFFFFFFFF);
        next.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        next.setTypeface(Typeface.DEFAULT_BOLD);
        next.setPadding(dp(28), dp(12), dp(28), dp(12));
        android.graphics.drawable.GradientDrawable nb = new android.graphics.drawable.GradientDrawable();
        nb.setCornerRadius(dp(24));
        nb.setColor(pick);
        next.setBackground(nb);
        next.setOnClickListener(v -> {
            if (last) {
                setupFinished = true;
                finish();
            } else {
                setupGo(body, step + 1);
            }
        });
        nav.addView(next);
        body.addView(nav);
    }

    /** In the background: the notification while navigating ([notify]), warnings after leaving Maps too ([keep]). */
    private void setBackground(boolean notify, boolean keep) {
        BlitzerDe.prefs(this).edit().putBoolean(BlitzerDe.KEY_BACKGROUND, notify).putBoolean(BlitzerDe.KEY_SERVICE, keep).commit();
        BlitzerDe.settingsChanged(this);
        if (notify && android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        }
    }

    /** Cameras and police: what shows where; on the map; the warning's distance and when; steering around; muted ones. */
    private void buildCams(LinearLayout body) {
        levelRows(body, false);

        heading(body, BlitzerDe.t("Auf der Karte", "On the map"));
        blitzerSwitch(body, BlitzerDe.KEY_MAP, BlitzerDe.t("Pins von Blitzer.de auf der Karte", "Blitzer.de's pins on the map"),
                BlitzerDe.t("Hauptschalter für alle Pins (Blitzer und Gefahren), auch im Kästchen schaltbar (antippen). Aus: keine Pins – Kästchen und Warnungen bleiben",
                        "Main switch for all pins (cameras and hazards), also on the card (tap it). Off: no pins -- card and warnings stay"));
        blitzerSwitch(body, BlitzerDe.KEY_NAV_PINS, BlitzerDe.t("In der Navigation immer sichtbar", "Always visible while navigating"),
                BlitzerDe.t("Zeichnet die Blitzer während der Navigation selbst über die Karte – so bleiben sie auch weit herausgezoomt sichtbar",
                        "Draws the cameras over the map while navigating, so they stay visible when zoomed far out"));
        blitzerChoice(body, BlitzerDe.KEY_NAV_PIN_LOOK, BlitzerDe.t("Pins in der Navigation", "Pins while navigating"), BlitzerDe.navPinLookLabels(), 0);
        if (BlitzerDe.pinZoomHooked()) {
            blitzerChoice(body, BlitzerDe.KEY_PIN_ZOOM, BlitzerDe.t("Blitzer sichtbar ab", "Cameras visible from"), BlitzerDe.pinZoomLabels(), 4);
        }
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
        blitzerChoice(body, BlitzerDe.KEY_MAX_AGE, BlitzerDe.t("Alte Meldungen", "Old reports"), BlitzerDe.maxAgeLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_CONFIRMED, BlitzerDe.t("Nur bestätigte Meldungen", "Only confirmed reports"),
                BlitzerDe.t("Mobile Blitzer, die noch niemand bestätigt hat, weder auf der Karte noch im Kästchen noch als Warnung",
                        "Mobile traps nobody has confirmed yet: not on the map, in the card or warned about"));
        blitzerSwitch(body, BlitzerDe.KEY_PIN_DETAILS, BlitzerDe.t("Pin antippen zeigt die Infos", "Tapping a pin shows its details"),
                BlitzerDe.t("Wie bei Blitzer.de: gemeldet, bestätigt, Tempo, Beschreibung – für jeden Blitzer, jede Gefahr und Waze-Meldung auf der Karte, auch in der Navigation",
                        "As in Blitzer.de: reported, confirmed, limit, description -- for every camera, hazard and Waze alert on the map, also while navigating"));
        blitzerSwitch(body, BlitzerDe.KEY_REPORT_HOLD, BlitzerDe.t("Gedrückt halten: „Hier melden“", "Long press: \"Report here\""),
                BlitzerDe.t("Hältst du irgendwo auf der Karte gedrückt, erscheint dort „📣 Hier melden“: Blitzer, Polizei oder Gefahr wählen, "
                                + "und ein Blitzer geht mit einem Link zur Stelle an die Verkehrsredaktion von Blitzer.de – per WhatsApp oder Telegram, "
                                + "wie auf blitzer.de/melden beschrieben; abschicken tippst du selbst. Gefahren nimmt die Redaktion nicht an: die meldest du "
                                + "in der Blitzer.de-App oder in der Navigation über Maps' Melden-Knopf. "
                                + "Wo du gerade bist: im Kästchen „📣 Melden“",
                        "Hold the map anywhere and \"📣 Report here\" comes up: pick a camera, police or a hazard, and the report goes with a "
                                + "link to the spot to Blitzer.de's traffic desk -- by WhatsApp or Telegram, as blitzer.de/melden describes; you send it "
                                + "yourself. The desk takes no hazards: report those in the Blitzer.de app or, navigating, with Maps' report button. "
                                + "Where you are: \"📣 Report\" on the card"));
        blitzerChoice(body, BlitzerDe.KEY_REPORT_CHANNEL, BlitzerDe.t("Melden über", "Report via"), BlitzerDe.reportChannelLabels(), 0);

        heading(body, BlitzerDe.t("Abstand und wann", "Distance and when"));
        distancesLink(body);

        heading(body, BlitzerDe.t("Umfahren", "Avoiding"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID, BlitzerDe.t("Mobile Blitzer umfahren", "Steer around mobile traps"),
                BlitzerDe.t("Google plant die Route an mobilen Blitzern, Anhängern und Kontrollen vorbei, wenn es höchstens die Hälfte länger dauert. Aus: kein Umfahren und keine Meldung dazu",
                        "Google routes around mobile traps, trailers and checks when it takes at most half again as long. Off: no avoiding and no note about it"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID_ALL, BlitzerDe.t("Auch feste Blitzer umfahren", "Fixed cameras too"),
                BlitzerDe.t("Nur zusammen mit „Mobile Blitzer umfahren“", "Only together with \"Steer around mobile traps\""));

        heading(body, BlitzerDe.t("Stumm", "Muted"));
        int mutedCount = BlitzerDe.stringSet(this, BlitzerDe.KEY_MUTED).size();
        blitzerAction(body, BlitzerDe.t("Stummgeschaltete Blitzer", "Muted cameras"),
                mutedCount + BlitzerDe.t(" (im Kästchen antippen → „Vor diesem Blitzer nie mehr warnen“; hier tippen: alle wieder an)",
                        " (tap the card → \"Never warn about this camera\"; tap here: all on again)"), () -> {
                    if (mutedCount == 0) return;
                    confirm(BlitzerDe.t("Stummgeschaltete Blitzer", "Muted cameras"), BlitzerDe.t("Alle wieder warnen lassen?", "Warn about all of them again?"), () -> {
                        BlitzerDe.setStringSet(this, BlitzerDe.KEY_MUTED, new java.util.HashSet<>());
                        recreate();
                    });
                });
    }

    /**
     * Hazards of every kind on one page -- jams, accidents, roadworks, closures: what shows where (one setting for
     * all of them), how far ahead, the closures' red line and steering around them.
     */
    private void buildHazards(LinearLayout body) {
        levelRows(body, true);

        heading(body, BlitzerDe.t("Abstand", "Distance"));
        distancesLink(body);

        heading(body, BlitzerDe.t("Sperrungen", "Closures"));
        String linesProblem = BlitzerLines.problem();
        blitzerSwitch(body, BlitzerDe.KEY_CLOSURE_LINES, BlitzerDe.t("Sperrungen als rote Linie", "Closures as a red line"),
                linesProblem.isEmpty()
                        ? BlitzerDe.t("Die gesperrte Strecke als rote Linie zwischen den beiden ⛔, wie bei Blitzer.de. Nur mit „Sperrung“ auf der Karte",
                                "The closed stretch as a red line between its two ⛔, as on Blitzer.de. Only with \"Closure\" on the map")
                        : BlitzerDe.t("Gerade nicht: ", "Not now: ") + linesProblem);
        blitzerSwitch(body, BlitzerDe.KEY_AVOID_BUTTON, BlitzerDe.t("Knopf „Sperrung umfahren“ im Kästchen", "\"Avoid the closure\" button on the card"),
                BlitzerDe.t("Liegt auf der gewählten Route eine Sperrung, zeigt das Kästchen einen Knopf: ein Tipp, und Google plant die Route drumherum (in der Navigation startet sie dafür kurz neu). Nur mit gewählter Route, nur auf Tipp, und nur, wenn Sperrungen oben unter „Im Kästchen“ gewählt sind",
                        "When a closure lies on the chosen route, the card shows a button: one tap and Google plans the route around it (while navigating, it starts again for that). Only with a route chosen, only when tapped, and only with closures ticked under \"In the card\" above"));
        blitzerSwitch(body, BlitzerDe.KEY_AVOID_CLOSURES, BlitzerDe.t("Sperrungen von selbst umfahren (ohne Knopf)", "Steer around closures by itself (no button)"),
                BlitzerDe.t("Aus: nur der Knopf im Kästchen umfährt. An: fährt Googles Route durch eine Sperrung (in gesperrter Richtung), plant Google sie von selbst drumherum, wenn es höchstens die Hälfte länger dauert. Für den Umweg gehen Start, Ziel und die Sperrung an brouter.de",
                        "Off: only the card's button steers around. On: when Google's route runs through a closure (the closed way), Google plans around it by itself if it takes at most half again as long. For the detour, start, end and the closure go to brouter.de"));
    }

    /** How warnings come: chime, voice, vibration, edges, in the background, muting, countries. */
    private void buildWarn(LinearLayout body) {
        heading(body, BlitzerDe.t("Unterwegs", "On the way"));
        blitzerSwitch(body, BlitzerDe.KEY_ALERT, BlitzerDe.t("Hinweise und Warnungen unterwegs", "Notes and warnings on the way"),
                BlitzerDe.t("Hauptschalter: was vor dir liegt im Kästchen, Warnungen mit Ton und Ansage – auf der Route, im Fahrmodus und auf der Straße, auf der du fährst. Aus: nichts davon, die Karte zeigt weiter alles. Was genau wo erscheint, stellst du je Art unter 📷 Blitzer und Polizei bzw. ⚠️ Gefahren ein",
                        "Main switch: what lies ahead in the card, warnings with chime and voice -- on the route, in the drive mode and on the road you drive. Off: none of it, the map still shows everything. What exactly shows where is set per kind under 📷 Cameras and police and ⚠️ Hazards"));
        blitzerAction(body, BlitzerDe.t("Was wo erscheint: ", "What shows where: ") + BlitzerDe.t("Blitzer und Polizei", "Cameras and police"),
                levelOverview(false), () -> open(this, PAGE_BLITZER_CAMS));
        blitzerAction(body, BlitzerDe.t("Was wo erscheint: ", "What shows where: ") + BlitzerDe.t("Gefahren", "Hazards"),
                levelOverview(true), () -> open(this, PAGE_BLITZER_HAZARDS));

        heading(body, BlitzerDe.t("Ton und Ansage", "Chime and voice"));
        blitzerAction(body, "▶️ " + BlitzerDe.t("Probewarnung abspielen", "Play a test warning"),
                BlitzerDe.t("Spielt eine Warnung ab, wie sie unterwegs käme – mit Ton, Ansage und Vibration, so wie unten eingestellt. Zum Einstellen von Lautstärke und Stimme, ohne loszufahren",
                        "Plays a warning as it would come on the way -- chime, voice and vibration as set below. To set volume and voice without driving"),
                () -> android.widget.Toast.makeText(this, BlitzerWarn.sample(), android.widget.Toast.LENGTH_SHORT).show());
        blitzerSwitch(body, BlitzerDe.KEY_CHIME, BlitzerDe.t("Ton", "Chime"), null);
        blitzerSwitch(body, BlitzerDe.KEY_VOICE, BlitzerDe.t("Sprachansage", "Voice"),
                BlitzerDe.t("„Mobiler Blitzer in 400 Metern, Tempo 50“; Musik wird leiser, still, wenn die Navigation stumm ist",
                        "\"Mobile speed trap in 400 metres, limit 50\"; music ducks, silent while navigation is muted"));
        blitzerChoice(body, BlitzerDe.KEY_VOLUME, BlitzerDe.t("Lautstärke der Ansage", "Voice volume"), BlitzerDe.volumeLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_VIBRATE, BlitzerDe.t("Vibration", "Vibration"), BlitzerDe.t("Bei Blitzern und Polizei, die gewarnt werden – nie bei Staus, Baustellen oder Sperrungen; auch im Hintergrund", "For cameras and police warned about -- never for jams, roadworks or closures; in the background too"));
        blitzerSwitch(body, BlitzerDe.KEY_FLASH, BlitzerDe.t("Bildschirmrand blinken", "Flash the screen edges"),
                BlitzerDe.t("Ein farbiger Rahmen blinkt dreimal; die Route in der Mitte bleibt frei", "A coloured frame blinks three times; the route in the middle stays clear"));
        heading(body, "🚦 " + BlitzerDe.t("Tempolimit", "Speed limit"));
        blitzerSwitch(body, SpeedLimit.KEY_SHOW, BlitzerDe.t("Zusätzliches Schild aus OpenStreetMap", "Extra sign from OpenStreetMap"),
                BlitzerDe.f("Für Straßen, auf denen Maps kein Tempolimit zeigt: ein rundes Schild links mit dem Limit der Straße, auf der du fährst, aus OpenStreetMap – rot, wenn du schneller bist. Verschieben: Schild halten und ziehen. Gerade: %s",
                        "For roads where Maps shows no speed limit: a round sign on the left with the limit of the road you drive, from OpenStreetMap -- red when you are faster. Move it: hold and drag the sign. Now: %s",
                        SpeedLimit.state()));
        blitzerChoice(body, SpeedLimit.KEY_TONE, BlitzerDe.t("Ton bei zu schnell", "Chime when too fast"), SpeedLimit.toneLabels(), 2);
        heading(body, BlitzerDe.t("Fahrtrichtung", "Direction of travel"));
        blitzerSwitch(body, BlitzerDe.KEY_DIRECTION, BlitzerDe.t("Blitzer der Gegenrichtung weglassen", "Leave out cameras for the other direction"),
                BlitzerDe.t("Ab 20 km/h, mit und ohne Route: Blitzer.de erkennt anhand der Straßen von OpenStreetMap, auf welcher Fahrbahn du fährst, und warnt nicht vor Blitzern und Gefahren auf der Gegenfahrbahn (Autobahn, Straßen mit getrennten Fahrbahnen). Auf normalen Straßen bleibt jeder Blitzer – Blitzer.de sagt nicht, in welche Richtung er misst. Beim ersten Mal in einer Gegend braucht es kurz Internet",
                        "From 20 km/h, with or without a route: Blitzer.de tells from OpenStreetMap's roads which carriageway you are on and does not warn about cameras and hazards on the other one (motorways, dual carriageways). On ordinary roads every camera stays -- Blitzer.de does not say which way it measures. The first time in an area it briefly needs internet"));
        blitzerSwitch(body, BlitzerDe.KEY_DIRECTION_OSM, BlitzerDe.t("Blickrichtung fester Blitzer aus OpenStreetMap", "Direction of fixed cameras from OpenStreetMap"),
                BlitzerDe.t("Auch auf normalen Straßen: wo ein fester Blitzer in OpenStreetMap mit seiner Blickrichtung eingetragen ist, wird nur in der Richtung gewarnt, die er misst (er blitzt den entgegenkommenden Verkehr von vorn). Selten falsch eingetragen – dann hier ausschalten",
                        "On ordinary roads too: where a fixed camera is mapped in OpenStreetMap with the direction it faces, you are warned only in the direction it measures (it takes oncoming traffic from the front). Rarely mapped wrong -- then switch this off"));
        if (Direction.dropped() > 0) {
            TextView seen = new TextView(this);
            seen.setText(BlitzerDe.f("Seit dem Start %s Mal eine Warnung der Gegenrichtung weggelassen", "Left out a warning for the other direction %s times since the start", Direction.dropped()));
            seen.setTextColor(summary());
            seen.setTextSize(13);
            seen.setPadding(dp(20), 0, dp(20), dp(8));
            body.addView(seen);
        }
        buildGuard(body);
        heading(body, BlitzerDe.t("Im Hintergrund", "In the background"));
        // Android 13 on: without the notification permission for Maps, warnings in the background are never seen.
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && !nm.areNotificationsEnabled()) {
                blitzerAction(body, "⚠️ " + BlitzerDe.t("Benachrichtigungen für Maps sind aus", "Notifications for Maps are off"),
                        BlitzerDe.t("Warnungen im Hintergrund und der Wächter bleiben unsichtbar – tippen: Android-Einstellungen",
                                "Warnings in the background and the guard stay invisible – tap: Android settings"), () -> {
                            try {
                                startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
                            } catch (Throwable t) {
                                android.widget.Toast.makeText(this, t.toString(), android.widget.Toast.LENGTH_SHORT).show();
                            }
                        });
            }
        } catch (Throwable ignored) {
        }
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
        if (mutedCount > 0) {
            blitzerAction(body, BlitzerDe.t("Stummgeschaltete Blitzer", "Muted cameras"),
                    mutedCount + BlitzerDe.t(" – verwalten unter 📷 Blitzer und Polizei", " -- managed under 📷 Cameras and police"), () -> open(this, PAGE_BLITZER_CAMS));
        }
        String[] codes = BlitzerDe.COUNTRY_CODES, names = BlitzerDe.countryLabels();
        java.util.Set<String> chosen = BlitzerDe.stringSet(this, BlitzerDe.KEY_COUNTRIES);
        int countryMask = 0;
        for (int i = 0; i < codes.length; i++) if (chosen.contains(codes[i])) countryMask |= 1 << i;
        // The choice as it is now: a second time in the dialog shows what was picked the first time (not the page's start).
        int[] nowMask = {countryMask};
        LinearLayout countries = rowBase(BlitzerDe.t("Keine Warnungen in", "No warnings in"), countryMask == 0 ? BlitzerDe.t("Keinem Land", "No country") : BlitzerDe.summary(countryMask, names));
        TextView countriesSub = (TextView) ((LinearLayout) countries.getChildAt(0)).getChildAt(1);
        countries.setOnClickListener(v -> chooseMany(BlitzerDe.t("Keine Warnungen in", "No warnings in"), names, nowMask[0], mask -> {
            nowMask[0] = mask;
            java.util.Set<String> set = new java.util.HashSet<>();
            // Countries not offered here (kept from a backup, say) stay as they were.
            for (String kept : BlitzerDe.stringSet(this, BlitzerDe.KEY_COUNTRIES)) if (!java.util.Arrays.asList(codes).contains(kept)) set.add(kept);
            for (int i = 0; i < codes.length; i++) if ((mask & (1 << i)) != 0) set.add(codes[i]);
            BlitzerDe.setStringSet(this, BlitzerDe.KEY_COUNTRIES, set);
            countriesSub.setText(mask == 0 ? BlitzerDe.t("Keinem Land", "No country") : BlitzerDe.summary(mask, names));
        }));
        body.addView(countries);

    }

    /** The screen-off guard: on, its pattern, when, a test, and what stands in its way on this phone. */
    private void buildGuard(LinearLayout body) {
        heading(body, BlitzerDe.t("📳 Bildschirm aus: Vibrationswarnung", "📳 Screen off: vibration warning"));
        blitzerSwitch(body, BlitzerDe.KEY_POCKET, BlitzerDe.t("Vibrationswarnung bei Bildschirm aus", "Vibration warning with the screen off"),
                BlitzerDe.t("Maps öffnen, Bildschirm ausschalten: Vor Blitzern und Polizeikontrollen vibriert das Handy in einem eigenen Muster – "
                                + "nicht bei Sperrungen, Staus oder Baustellen. 200 m davor kommt ein zweites, kürzeres. Läuft als Benachrichtigung "
                                + "„Blitzer-Wächter“, sobald Maps offen ist, und hält GPS und Daten wach; nach 10 Min. Stillstand spart es Akku, "
                                + "nach 3 Std. pausiert es. Maps mit eingeschaltetem Bildschirm verlassen beendet es",
                        "Open Maps, switch the screen off: for cameras and police checks ahead the phone vibrates in a pattern of its own -- "
                                + "not for closures, jams or roadworks. A second, shorter one comes 200 m before. Runs as the notification "
                                + "\"camera guard\" once Maps is open and keeps GPS and the data going; after 10 min standing still it saves "
                                + "battery, after 3 h it pauses. Leaving Maps with the screen on ends it"));
        blitzerChoice(body, BlitzerDe.KEY_POCKET_PATTERN, BlitzerDe.t("Muster", "Pattern"), Pocket.patternLabels(), 0);
        blitzerChoice(body, BlitzerDe.KEY_POCKET_WHEN, BlitzerDe.t("Wann vibrieren", "When to vibrate"), Pocket.whenLabels(), 0);
        blitzerAction(body, BlitzerDe.t("Muster testen", "Test the pattern"),
                BlitzerDe.t("Erst die Warnung, nach 3 Sekunden das kürzere „kurz davor“", "First the warning, after 3 seconds the shorter \"close to it\""),
                () -> Pocket.test(this));
        java.util.List<String> problems = Pocket.problems(this);
        blitzerAction(body, problems.isEmpty() ? BlitzerDe.t("✓ Bereit", "✓ Ready") : BlitzerDe.t("⚠ Noch nicht ganz bereit", "⚠ Not quite ready"),
                problems.isEmpty() ? BlitzerDe.t("Akku-Optimierung aus, Standort und Vibration da. Tippen: App-Einstellungen von Maps",
                        "Battery optimisation off, location and vibration there. Tap: Maps' app settings")
                        : android.text.TextUtils.join("\n", problems), () -> Pocket.openAppSettings(this));
    }

    /** The card at the top right: counts, warning, preview, where, how big, the last metres and their colour. */
    private void buildCard(LinearLayout body) {
        heading(body, BlitzerDe.t("Was es zeigt", "What it shows"));
        blitzerSwitch(body, BlitzerDe.KEY_CHIP, BlitzerDe.t("Zeile mit dem Wichtigsten", "Line with what matters"),
                BlitzerDe.t("Gezählt wird für eine Route: bei der Routenwahl, was auf der angetippten Route liegt (Blitzer nach Art, die Gefahren aus „Im Kästchen“, Stau-Verzögerung) – tippst du eine andere an, zählt es sofort für sie; „✓ Route frei“ erst, wenn sie ganz geladen ist. In der Navigation: was als Nächstes kommt, darunter die nächsten zwei, Gefahren dicht hintereinander zusammengefasst, und die Abschnittskontrolle. Daneben ein Punkt, wie aktuell die Daten sind: grün aktuell, blau lädt, gelb mit Sekunden: Limit von Blitzer.de, rot: offline (antippen: warum; stumm: wieder Ton); links Neuladen. Antippen: Schnellschalter (Pins, stumm, Ton, Ansage, Wächter), Infos zur Warnung, ausblenden, Liste der Route, suchen, melden, Einstellungen. Eine der kleinen Zeilen antippen: Details dazu. Lange drücken: 1 Stunde stumm (noch mal: wieder Ton)",
                        "It counts for a route: choosing one, what lies on the route tapped (cameras by kind, the hazards from \"In the card\", the jams' delay) -- tap another and it counts for that one at once; \"✓ Route clear\" only once all of it is loaded. Navigating: what comes next, the next two below it, hazards close together in one line, and section control. Beside it a dot for how fresh the data is: green up to date, blue loading, amber with seconds: Blitzer.de's limit, red: offline (tap: why; muted: sound again); on the left, refresh. Tap: quick switches (pins, mute, chime, voice, guard), the warning's details, dismiss, the route's list, search, report, settings. Tap one of the small lines: its details. Long press: muted for 1 hour (again: sound back)"));
        blitzerSwitch(body, BlitzerDe.KEY_CARD_STATUS_TEXT, BlitzerDe.t("Aktualität in Worten", "Freshness in words"),
                BlitzerDe.t("Wie bisher eine Zeile unter der ersten: „aktuell“, „Stand 22:51“, „Limit, weiter in 4 min · 12 auf der Route gespeichert“. Aus: nur der Punkt, bei Wartezeit mit kleinen Sekunden",
                        "As before, a line under the first: \"up to date\", \"as of 22:51\", \"limit, again in 4 min · 12 on the route, kept\". Off: the dot alone, with small seconds while it waits"));
        blitzerSwitch(body, BlitzerDe.KEY_CARD_IN_VIEW, BlitzerDe.t("Ohne Route: Blitzer im Bild zählen", "Without a route: count the cameras in view"),
                BlitzerDe.t("Wie bisher: auf der Karte die Blitzer und Gefahren in Sicht. Aus: ohne Route nur der kleine Knopf mit dem Punkt – gezählt wird für eine Route",
                        "As before: on the map, the cameras and hazards in view. Off: without a route just the small button with the dot -- counting is for a route"));
        blitzerSwitch(body, BlitzerDe.KEY_CARD_MINI, BlitzerDe.t("Klein, wenn nichts ansteht", "Small while there is nothing to tell"),
                BlitzerDe.t("Ein Knopf so groß wie die von Maps rechts: ohne Route, auf einer Route ohne Blitzer (✓, sobald sie ganz geladen ist) und in der Navigation, solange in Reichweite der Vorschau nichts kommt. Darauf der Punkt, bei Wartezeit die Sekunden. Was kommt, macht es von selbst groß; antippen öffnet es mit den Schnellschaltern",
                        "A button as big as Maps' own on the right: without a route, on a route without cameras (✓ once it is all loaded) and navigating while nothing comes within the preview's reach. On it the dot, while waiting the seconds. Whatever comes makes it big by itself; a tap opens it with the quick switches"));
        note(body, BlitzerDe.t("Was im Kästchen erscheint, wenn es vor dir liegt, stellst du je Art ein: unter 📷 Blitzer und Polizei bzw. ⚠️ Gefahren → „🗂️ Im Kästchen“.",
                "What shows in the card when it lies ahead is set per kind: under 📷 Cameras and police or ⚠️ Hazards → \"🗂️ In the card\"."));
        blitzerSwitch(body, BlitzerDe.KEY_CARD_BAND, BlitzerDe.t("Streifen bis zum Nächsten", "Strip up to what is next"),
                BlitzerDe.t("In der Navigation: der Weg vor dir als Streifen, so weit die Vorschau reicht (📏 Abstände) – jeder Blitzer und jede Gefahr als Symbol an seiner Stelle, und während du näher kommst, wandert es zu dir (der Pfeil links bist du). Das, wovor das Kästchen gerade warnt, ist größer und umrandet; dicht beieinander als eins mit Zahl",
                        "Navigating: the way ahead as a strip, as far as the preview reaches (📏 Distances) -- each camera and hazard as a symbol in its place, moving to you as you get closer (the arrow on the left is you). The one the card warns about is larger and ringed; close ones as one with a number"));
        blitzerSwitch(body, BlitzerDe.KEY_CARD_QUIET, BlitzerDe.t("Ruhig, wenn nichts kommt", "Quiet while nothing comes"),
                BlitzerDe.t("In der Navigation: solange nichts in Reichweite der Vorschau liegt, nur eine Zeile („Frei für 12 km“) oder der kleine Knopf; mit der Vorschau wird das Kästchen einmal groß, mit allem",
                        "Navigating: while nothing lies within the preview's reach, just one line (\"Clear for 12 km\") or the small button; with the preview the card grows once, with everything"));
        blitzerSwitch(body, BlitzerDe.KEY_CARD_BURST, BlitzerDe.t("Neue Warnung kurz breit", "New warning wide for a moment"),
                BlitzerDe.t("Eine neue Warnung zieht das Kästchen zusätzlich 5 Sekunden über die Bildschirmbreite. Aus (Standard): die Warnung erscheint einmal – im Kästchen, das schon mit der Vorschau gewachsen ist",
                        "A new warning also spreads the card over the screen for 5 seconds. Off (default): the warning comes once -- in the card, which grew with the preview already"));
        blitzerSwitch(body, BlitzerDe.KEY_SPEED_CARD, BlitzerDe.t("Dein Tempo in der Warnung", "Your speed in the warning"),
                BlitzerDe.t("Rot über dem Limit", "Red above the limit"));
        blitzerSwitch(body, Notices.KEY_NO_LEZ, BlitzerDe.t("Hinweis „Route geht durch Umweltzone“ ausblenden", "Hide the notice \"Route goes through a low emission zone\""),
                BlitzerDe.t("Maps' Hinweis beim Start der Navigation erscheint gar nicht erst; die Navigation geht direkt weiter",
                        "Maps' notice at the start of navigation never shows; the navigation simply goes on"));
        blitzerSwitch(body, BlitzerDe.KEY_SECTION, BlitzerDe.t("Abschnittskontrolle: Durchschnitt", "Section control: average"),
                BlitzerDe.t("Zeigt dein Durchschnittstempo bis zum Ende der Strecke", "Shows your average speed until the end of the section"));
        blitzerSwitch(body, BlitzerDe.KEY_BADGE_LIMIT, BlitzerDe.t("Tempolimit als Schild", "Limit as a sign"),
                BlitzerDe.t("Als rundes Schild neben den Metern", "As a round sign beside the metres"));

        heading(body, BlitzerDe.t("Wann es erscheint", "When it comes"));
        distancesLink(body);

        heading(body, BlitzerDe.t("Wo und wie groß", "Where and how big"));
        positionChoice(body, BlitzerDe.KEY_BADGE_POS, BlitzerDe.t("Position des Kästchens", "Card position"), BlitzerDe.badgePositionLabels(), 0,
                BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
        blitzerChoice(body, BlitzerDe.KEY_CHIP_VERTICAL, BlitzerDe.t("Zeile", "Line"), BlitzerDe.orientationLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_DRAG, BlitzerDe.t("Kästchen verschieben", "Move the card"),
                BlitzerDe.t("Mit dem Finger an eine andere Stelle ziehen; die Stelle bleibt gespeichert – für die Karte und für die Navigation je eine. Liegen Knöpfe von Maps darunter, weicht es von selbst aus",
                        "Drag it elsewhere with a finger; the place is kept -- one for the map, one for navigation. With Maps' buttons under it, it moves out of their way by itself"));
        blitzerChoice(body, BlitzerDe.KEY_CARD_SIZE, BlitzerDe.t("Größe des Kästchens", "Size of the card"), BlitzerDe.sizeLabels(), 1);
        blitzerChoice(body, BlitzerDe.KEY_NAV_CAM_SIZE, BlitzerDe.t("Blitzer-Pins in der Navigation", "Camera pins while navigating"), BlitzerDe.navCamSizeLabels(), 1);
        blitzerChoice(body, BlitzerDe.KEY_CARD_ALPHA, BlitzerDe.t("Deckkraft des Kästchens", "Card opacity"), BlitzerDe.alphaLabels(), 0);
        blitzerChoice(body, BlitzerDe.KEY_CARD_LOOK, BlitzerDe.t("Aussehen des Kästchens", "Look of the card"), BlitzerDe.cardLookLabels(), 0);
        blitzerAction(body, BlitzerDe.t("Positionen zurücksetzen", "Reset the positions"),
                BlitzerDe.t("Kästchen und Knöpfe wieder an ihre Standardstelle", "Card and buttons back where they start"), () -> {
                    BlitzerDe.prefs(this).edit().remove(BlitzerDe.KEY_CHIP_X).remove(BlitzerDe.KEY_CHIP_Y)
                            .remove(BlitzerDe.KEY_CHIP_NAV_X).remove(BlitzerDe.KEY_CHIP_NAV_Y)
                            .remove(BlitzerDe.KEY_BADGE_X).remove(BlitzerDe.KEY_BADGE_Y)
                            .remove(BlitzerDe.KEY_SEARCH_X).remove(BlitzerDe.KEY_SEARCH_Y)
                            .remove(BlitzerDe.KEY_DRIVE_X).remove(BlitzerDe.KEY_DRIVE_Y)
                            .remove(SpeedLimit.KEY_X).remove(SpeedLimit.KEY_Y).apply();
                    SpeedLimit.forget();   // the speed limit sign too (it can be dragged as well)
                    BlitzerDe.settingsChanged(this);
                    android.widget.Toast.makeText(this, BlitzerDe.t("Zurückgesetzt", "Reset"), android.widget.Toast.LENGTH_SHORT).show();
                });

    }

    /** A row opening the distances' page, its sub what they are now ("Vorschau automatisch · Warnung bei 500 m"). */
    private void distancesLink(LinearLayout body) {
        LinearLayout row = rowBase(blitzerTitle(PAGE_BLITZER_DISTANCE), distancesNow());
        row.setOnClickListener(v -> open(this, PAGE_BLITZER_DISTANCE));
        body.addView(row);
    }

    /** The distances in a line: the preview's, the warning's, the second warning, the last metres. */
    private String distancesNow() {
        int lead = BlitzerDe.choice(this, BlitzerDe.KEY_LEAD, BlitzerDe.LEAD_METRES.length, 0);
        int warn = BlitzerDe.choice(this, BlitzerDe.KEY_WARN, BlitzerDe.WARN_METRES.length, 0);
        int second = BlitzerDe.SECOND_METRES[BlitzerDe.choice(this, BlitzerDe.KEY_SECOND, BlitzerDe.SECOND_METRES.length, 0)];
        int stretch = BlitzerDe.STRETCH_METRES[BlitzerDe.choice(this, BlitzerDe.KEY_STRETCH, BlitzerDe.STRETCH_METRES.length, 2)];
        java.util.List<String> parts = new java.util.ArrayList<>();
        parts.add(!BlitzerDe.pref(this, BlitzerDe.KEY_BADGE) ? BlitzerDe.t("Vorschau aus", "Preview off")
                : lead == 0 ? BlitzerDe.t("Vorschau automatisch", "Preview by speed")
                : BlitzerDe.f("Vorschau ab %s", "Preview from %s", CardBrain.spanLabel(BlitzerDe.LEAD_METRES[lead])));
        parts.add(warn == 0 ? BlitzerDe.t("Warnung automatisch", "Warning by speed")
                : BlitzerDe.f("Warnung bei %s", "Warning at %s", metresLabel(BlitzerDe.WARN_METRES[warn])));
        if (second > 0) parts.add(BlitzerDe.f("zweite bei %s", "second at %s", second + " m"));
        if (stretch > 0) parts.add(BlitzerDe.f("letzte %s in Farbe", "last %s in colour", stretch + " m"));
        return android.text.TextUtils.join(" · ", parts);
    }

    /** "350 m", "1 km", "1,2 km". */
    private static String metresLabel(int metres) {
        return metres < 1000 ? metres + " m" : CardBrain.spanLabel(metres);
    }

    /**
     * When what comes, on one page: how far ahead the preview (with the card's strip) and the warning reach -- by the
     * speed, or fixed --, the second warning, the last metres in colour, the hazards' own distances; at its top what
     * that means at 50, 100 and 130 km/h, worked out from the settings as they are (and again after each change).
     */
    private void buildDistances(LinearLayout body) {
        heading(body, BlitzerDe.t("So kommt es", "How it comes"));
        TextView plan = new TextView(this);
        plan.setTextColor(dark ? 0xFFE8EAED : 0xFF202124);
        plan.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        plan.setLineSpacing(0, 1.25f);
        plan.setPadding(dp(20), dp(4), dp(20), dp(6));
        plan.setText(planText());
        body.addView(plan);
        syncers.add(() -> plan.setText(planText()));
        note(body, BlitzerDe.t("Alles erscheint einmal: im Kästchen, zusammen mit dem Streifen, auf dem es zu dir wandert. Dort wächst es zur Warnung (mit Ton, Ansage oder Vibration, wie unter 🔔 eingestellt) und färbt sich auf den letzten Metern – Route und Pins zeigen es auf der Karte. „Automatisch“ richtet sich nach deinem Tempo der letzten Minute: bremst du, bleibt, was schon da ist, bis du vorbei bist.",
                "Everything comes once: in the card, together with the strip on which it moves to you. There it grows into the warning (with chime, voice or vibration, as set under 🔔) and takes its colour over the last metres -- the route and the pins show it on the map. \"By speed\" goes by your speed of the last minute: braking, what is there stays until you are past."));

        heading(body, BlitzerDe.t("Blitzer und Polizei", "Cameras and police"));
        leadRow(body);
        distanceChoice(body, BlitzerDe.KEY_WARN, BlitzerDe.t("Warnung: Ton, Ansage, Vibration", "Warning: chime, voice, vibration"),
                BlitzerDe.warnLabels(), 0, BlitzerDe.t("Ab hier zeigt das Kästchen alles dazu (was es ist, seit wann, dein Tempo) und es kommt die Warnung, so wie unter 🔔 eingestellt – einmal",
                        "From here the card shows all about it (what it is, since when, your speed) and the warning comes, as set under 🔔 -- once"));
        distanceChoice(body, BlitzerDe.KEY_SECOND, BlitzerDe.t("Zweite Warnung kurz davor", "Second warning close to it"), BlitzerDe.secondLabels(), 0,
                BlitzerDe.t("Noch einmal Ton, Ansage oder Vibration – nicht, wenn die erste schon so nah kam, und nicht, wenn du inzwischen langsam genug bist",
                        "Chime, voice or vibration once more -- not when the first came that close already, nor when you are slow enough by then"));
        distanceChoice(body, BlitzerDe.KEY_SPEEDING, BlitzerDe.t("Nur bei zu schnellem Fahren", "Only when speeding"), BlitzerDe.speedingLabels(), 0,
                BlitzerDe.t("Darunter bleibt es bei der Vorschau. Kam die Warnung und du bremst, bleibt sie bis zum Blitzer stehen (dein Tempo dann grün)",
                        "Below, it stays the preview. Once the warning came and you brake, it stays until the camera (your speed green then)"));

        heading(body, BlitzerDe.t("Letzte Meter", "Last metres"));
        distanceChoice(body, BlitzerDe.KEY_STRETCH, BlitzerDe.t("Letzte Meter in Farbe", "Last metres in colour"), BlitzerDe.stretchLabels(), 2,
                BlitzerDe.t("Die Route davor und – mit Vorschau – das Kästchen nehmen diese Farbe an, bis du vorbei bist",
                        "The route before it and -- with the preview -- the card take this colour until you are past"));
        blitzerChoice(body, BlitzerDe.KEY_STRETCH_COLOR, BlitzerDe.t("Farbe", "Colour"), BlitzerDe.stretchColorLabels(), 0);
        blitzerSwitch(body, BlitzerDe.KEY_GLOW, BlitzerDe.t("Bildschirmrand leuchtet", "Screen edges glow"),
                BlitzerDe.t("Auf den letzten Metern leuchtet zusätzlich der Rand in dieser Farbe, bis du vorbei bist; die Route in der Mitte bleibt frei",
                        "Over the last metres the edges glow in this colour too, until you pass; the route in the middle stays clear"));

        heading(body, BlitzerDe.t("Gefahren", "Hazards"));
        distanceChoice(body, BlitzerDe.KEY_CLOSURE_REACH, BlitzerDe.t("Sperrungen, Baustellen und Verkehrsmeldungen", "Closures, roadworks and traffic reports"),
                BlitzerDe.hazardWarnLabels(true), 0, null);
        distanceChoice(body, BlitzerDe.KEY_HAZARD_REACH, BlitzerDe.t("Staus, Unfälle, Glätte und andere", "Jams, accidents, slippery roads and others"),
                BlitzerDe.hazardWarnLabels(false), 0, BlitzerDe.t("Ab hier erscheint die Gefahr im Kästchen – gewarnt wird nur, wo unter ⚠️ Gefahren „🔔 Warnen“ gewählt ist",
                        "From here the hazard shows in the card -- warned about only where \"🔔 Warn\" is ticked under ⚠️ Hazards"));

        heading(body, BlitzerDe.t("Ohne Route", "Without a route"));
        blitzerSwitch(body, BlitzerDe.KEY_BADGE_FREE, BlitzerDe.t("Vorschau auch ohne Route", "Preview without a route too"),
                BlitzerDe.t("Auch ohne Navigation, auf der Straße, auf der du fährst (dort ab dem Warnabstand, weiter voraus ist der Weg nicht sicher)",
                        "Also without navigation, on the road you drive (there from the warning distance: further ahead the way is not certain)"));
    }

    /** What the distances set mean at 50, 100 and 130 km/h, a line each, from the settings as they are. */
    private String planText() {
        int lead = BlitzerDe.choice(this, BlitzerDe.KEY_LEAD, BlitzerDe.LEAD_METRES.length, 0);
        int warn = BlitzerDe.choice(this, BlitzerDe.KEY_WARN, BlitzerDe.WARN_METRES.length, 0);
        boolean preview = BlitzerDe.pref(this, BlitzerDe.KEY_BADGE);
        int second = BlitzerDe.SECOND_METRES[BlitzerDe.choice(this, BlitzerDe.KEY_SECOND, BlitzerDe.SECOND_METRES.length, 0)];
        int stretch = BlitzerDe.STRETCH_METRES[BlitzerDe.choice(this, BlitzerDe.KEY_STRETCH, BlitzerDe.STRETCH_METRES.length, 2)];
        StringBuilder b = new StringBuilder();
        for (int kmh : new int[]{50, 100, 130}) {
            double mps = kmh / 3.6;
            int w = BlitzerDe.warnMetres(warn, mps);
            java.util.List<String> parts = new java.util.ArrayList<>();
            if (preview) parts.add(BlitzerDe.f("im Kästchen ab %s", "in the card from %s", CardBrain.spanLabel(BlitzerDe.leadMetres(lead, warn, mps))));
            parts.add(BlitzerDe.f("Warnung bei %s", "warning at %s", metresLabel(w)));
            if (second > 0) parts.add(BlitzerDe.f("noch mal bei %s", "again at %s", second + " m"));
            if (stretch > 0) parts.add(BlitzerDe.f("letzte %s in Farbe", "last %s in colour", stretch + " m"));
            if (b.length() > 0) b.append('\n');
            b.append(kmh).append(" km/h: ").append(android.text.TextUtils.join(" · ", parts));
        }
        return b.toString();
    }

    /**
     * The preview and the strip, one row: off, by the speed, or from 1, 2, 3 or 5 km -- once a switch and a distance
     * that could say different things (a distance chosen while it was off).
     */
    private void leadRow(LinearLayout body) {
        String[] leads = BlitzerDe.leadLabels();
        String[] labels = new String[leads.length + 1];
        labels[0] = BlitzerDe.t("Aus", "Off");
        System.arraycopy(leads, 0, labels, 1, leads.length);
        java.util.function.IntSupplier now = () -> BlitzerDe.pref(this, BlitzerDe.KEY_BADGE)
                ? 1 + BlitzerDe.choice(this, BlitzerDe.KEY_LEAD, leads.length, 0) : 0;
        String title = BlitzerDe.t("Vorschau und Streifen: ab wann", "Preview and strip: from when");
        LinearLayout row = rowBase(title, labels[now.getAsInt()]);
        TextView sub = (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
        TextView ex = new TextView(this);
        ex.setText(BlitzerDe.t("Ab hier erscheint es im Kästchen – Symbol, Meter, Tempolimit – und auf dem Streifen, auf dem es zu dir wandert. In der Navigation wird das Kästchen erst dann groß",
                "From here it shows in the card -- symbol, metres, limit -- and on the strip, moving to you. Navigating, the card grows only then"));
        ex.setTextColor(summary());
        ex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ((LinearLayout) row.getChildAt(0)).addView(ex);
        row.setOnClickListener(v -> choose(title, labels, now.getAsInt(), which -> {
            android.content.SharedPreferences.Editor e = BlitzerDe.prefs(this).edit().putBoolean(BlitzerDe.KEY_BADGE, which > 0);
            if (which > 0) e.putInt(BlitzerDe.KEY_LEAD, which - 1);
            e.commit();
            BlitzerDe.settingsChanged(this);
            sub.setText(labels[which]);
            sync();
        }));
        body.addView(row);
    }

    /** A choice of the distances' page: its explanation under it ([explain], or none), the plan at the top brought up to date. */
    private void distanceChoice(LinearLayout body, String key, String label, String[] labels, int fallback, String explain) {
        LinearLayout row = rowBase(label, labels[BlitzerDe.choice(this, key, labels.length, fallback)]);
        LinearLayout col = (LinearLayout) row.getChildAt(0);
        TextView sub = (TextView) col.getChildAt(1);
        if (explain != null) {
            TextView ex = new TextView(this);
            ex.setText(explain);
            ex.setTextColor(summary());
            ex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            col.addView(ex);
        }
        row.setOnClickListener(v -> choose(label, labels, BlitzerDe.choice(this, key, labels.length, fallback), which -> {
            BlitzerDe.setChoice(this, key, which);
            sub.setText(labels[which]);
            sync();
        }));
        body.addView(row);
    }

    /** One line for what shows where of cameras and police, or of the hazards. */
    private String levelOverview(boolean hazards) {
        int[] m = BlitzerDe.levels(this, hazards);
        String[] labels = hazards ? BlitzerDe.hazardLabels() : BlitzerDe.kindLabels();
        return BlitzerDe.t("🔔 Warnen: ", "🔔 Warn: ") + BlitzerDe.summary(m[2], labels)
                + BlitzerDe.t(" · 🗂️ Kästchen: ", " · 🗂️ Card: ") + BlitzerDe.summary(m[1], labels)
                + BlitzerDe.t(" · 🗺️ Karte: ", " · 🗺️ Map: ") + BlitzerDe.summary(m[0], labels);
    }

    /**
     * The drive mode (Drive): offered or not (its button), on now, its parts (the line, the map following, the screen
     * on), how it finds the way, and the roads kept on the phone.
     */
    private void buildDrive(LinearLayout body) {
        heading(body, BlitzerDe.t("Fahrmodus", "Drive mode"));
        String[] hows = BlitzerDe.driveHowLabels();
        int howNow = Drive.ENABLED ? (Drive.AUTO ? 2 : 1) : 0;
        LinearLayout howRow = rowBase(BlitzerDe.t("Fahrmodus greift ein", "The drive mode steps in"), hows[howNow]);
        howRow.setOnClickListener(v -> choose(BlitzerDe.t("Fahrmodus greift ein", "The drive mode steps in"), hows, howNow, which -> {
            BlitzerDe.prefs(this).edit().putInt(BlitzerDe.KEY_DRIVE_HOW, which).commit();
            BlitzerDe.settingsChanged(this);
            recreate();
        }));
        body.addView(howRow);
        body.addView(rowBase(BlitzerDe.t("So geht es", "How it works"), BlitzerDe.t(
                "Ohne Route warnt Blitzer.de auf dem Weg, den du wahrscheinlich fährst – wie auf einer Route, mit Vorschau, eingefärbter Linie vor dem Blitzer und Karte, die dir folgt. „Per Knopf“: nur wenn du „🚗 Fahrmodus“ antippst. „Automatisch“: an, sobald du schneller als 20 km/h fährst; schaltest du ihn per Knopf aus, bleibt er bis zur nächsten Fahrt aus. Er geht nach 20 Minuten ohne Bewegung von selbst aus und ruht, solange Maps navigiert.",
                "Without a route Blitzer.de warns on the way you most likely drive – as on a route, with the preview, the coloured line before a camera and the map following you. \"By the button\": only when you tap \"🚗 Drive mode\". \"By itself\": on as soon as you drive faster than 20 km/h; switched off by the button, it stays off until the next drive. It goes off by itself after 20 minutes without moving and rests while Maps navigates.")));
        if (howNow == 0) return;
        blitzerChoice(body, BlitzerDe.KEY_DRIVE_BUTTON_AT, BlitzerDe.t("Knopf", "Button"), BlitzerDe.driveButtonLabels(), 3);
        LinearLayout now = rowBase(BlitzerDe.t("Jetzt", "Now"), Drive.stateText());
        TextView nowSub = (TextView) ((LinearLayout) now.getChildAt(0)).getChildAt(1);
        body.addView(now);
        live(() -> nowSub.setText(Drive.stateText()));
        blitzerAction(body, Drive.on() ? BlitzerDe.t("Fahrmodus ausschalten", "Switch the drive mode off")
                        : BlitzerDe.t("Fahrmodus jetzt einschalten", "Switch the drive mode on now"),
                Drive.on() ? null : !Drive.BUTTON_MAP && !Drive.BUTTON_CARD ? BlitzerDe.t("Oder im Kästchen: Aktionen → 🚗 Fahrmodus", "Or on the card: actions → 🚗 Drive mode")
                        : BlitzerDe.t("Oder auf der Karte „🚗 Fahrmodus“ antippen", "Or tap \"🚗 Drive mode\" on the map"), () -> {
                    if (Drive.on()) {
                        Drive.stop(null, "settings");
                        recreate();
                    } else {
                        Drive.start(this);
                        if (Drive.on()) finish();   // back to the map
                    }
                });

        heading(body, BlitzerDe.t("Unterwegs", "On the way"));
        blitzerChoice(body, BlitzerDe.KEY_DRIVE_STYLE, BlitzerDe.t("Darstellung", "Shown as"), new String[]{
                BlitzerDe.t("Auf der Karte", "On the map"), BlitzerDe.t("Als Navigation ohne Ziel", "As a navigation without a destination")}, 0);
        body.addView(rowBase(BlitzerDe.t("Als Navigation ohne Ziel", "As a navigation without a destination"), BlitzerDe.t(
                "Maps navigiert – mit schräger Ansicht, grünem Banner und Abbiegehinweisen – bis zum Ende des Wegs, den der Fahrmodus vorhersagt (3–10 km). Vor dem Ziel oder wenn du abbiegst, wandert das Ziel auf den neuen Weg weiter (höchstens einmal pro Minute; Maps sagt die neue Route an). Mit ✕ beendet: keine neue bis zum nächsten Einschalten. Gerade: ",
                "Maps navigates – tilted view, green banner, turn hints – to the end of the way the drive mode foresees (3–10 km). Before you get there, or when you turn off, the destination moves on to the new way (at most once a minute; Maps announces the new route). Ended with ✕: none again until it is switched on anew. Now: ")
                + DriveNav.state()));
        blitzerSwitch(body, BlitzerDe.KEY_DRIVE_LINE, BlitzerDe.t("Weg als blaue Linie", "The way as a blue line"),
                BlitzerDe.t("Zeigt auf der Karte, welchen Weg der Fahrmodus erwartet", "Shows on the map which way the drive mode expects"));
        blitzerSwitch(body, BlitzerDe.KEY_DRIVE_FOLLOW, BlitzerDe.t("Karte folgt dir", "The map follows you"),
                BlitzerDe.t("Schaltet Maps' eigenes Mitführen der Karte ein – beim Einschalten, und beim Fahren wieder 10 s nachdem du die Karte verschoben hast. Kein Knopf wird gedrückt",
                        "Switches on Maps' own map following – when switched on, and while driving again 10 s after you moved the map. No button is pressed"));
        blitzerSwitch(body, BlitzerDe.KEY_DRIVE_AWAKE, BlitzerDe.t("Bildschirm bleibt an", "The screen stays on"),
                BlitzerDe.t("Solange der Fahrmodus läuft und Maps zu sehen ist", "While the drive mode runs and Maps is on the screen"));

        heading(body, BlitzerDe.t("So findet er den Weg", "How it finds the way"));
        body.addView(rowBase(BlitzerDe.t("Der Weg voraus", "The way ahead"), BlitzerDe.t(
                "Aus den Straßen von OpenStreetMap: die Straße, auf der du fährst, und wie es weitergeht – an Kreuzungen dieselbe Straßennummer (A 7, B 27) oder derselbe Straßenname, sonst die geradeste und größte Straße; eine Ausfahrt erst, wenn du sie nimmst; im Kreisverkehr die Ausfahrt, die am ehesten geradeaus führt. 3 bis 10 km weit, je nach Tempo. Biegst du ab, wird er sofort neu berechnet. Blitzer auf der Gegenfahrbahn zählen nicht.",
                "From OpenStreetMap's roads: the road you drive on and where it goes on – at junctions the same road number (A 7, B 27) or street name, else the straightest and biggest road; an exit only once you take it; in a roundabout the exit that goes on most nearly straight. 3 to 10 km ahead, by your speed. When you turn off, it is worked out anew at once. Cameras on the other carriageway do not count.")));
        body.addView(rowBase(BlitzerDe.t("Ohne Straßendaten", "Without road data"), BlitzerDe.t(
                "Bis die Straßen geladen sind (oder abseits davon) warnt Blitzer.de wie ohne Fahrmodus: geradeaus in Fahrtrichtung.",
                "Until the roads are loaded (or off them) Blitzer.de warns as without the drive mode: straight ahead.")));
        LinearLayout roads = rowBase(BlitzerDe.t("Straßendaten", "Road data"), roadsLine());
        TextView roadsSub = (TextView) ((LinearLayout) roads.getChildAt(0)).getChildAt(1);
        body.addView(roads);
        live(() -> roadsSub.setText(roadsLine()));
        blitzerAction(body, BlitzerDe.t("Gespeicherte Straßen löschen", "Delete the kept roads"),
                BlitzerDe.t("Werden beim nächsten Fahren neu geladen", "Loaded again on the next drive"), () -> {
                    int n = Roads.deleteKept(this);
                    android.widget.Toast.makeText(this, BlitzerDe.f("%s Gebiete gelöscht", "%s areas deleted", n), android.widget.Toast.LENGTH_SHORT).show();
                    recreate();
                });
        TextView credit = new TextView(this);
        credit.setText(BlitzerDe.t("Straßendaten © OpenStreetMap-Mitwirkende (ODbL), über Overpass. Pro Gebiet einmal geladen und 30 Tage auf dem Handy gespeichert.",
                "Road data © OpenStreetMap contributors (ODbL), via Overpass. Loaded once per area and kept on the phone for 30 days."));
        credit.setTextColor(summary());
        credit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        credit.setPadding(dp(20), dp(12), dp(20), dp(8));
        body.addView(credit);
    }

    /** "12 Gebiete im Speicher · 4,2 MB auf dem Handy" and what went wrong last. */
    private String roadsLine() {
        long bytes = Roads.keptBytes(this);
        String mb = String.format(java.util.Locale.GERMANY, "%.1f", bytes / 1048576.0);
        String p = Roads.problem();
        return Roads.stats() + " · " + BlitzerDe.f("%s MB auf dem Handy", "%s MB on the phone", mb) + (p.isEmpty() ? "" : "\n" + p);
    }

    /** The route: its list, the alternatives, its colour before cameras. */
    private void buildRoute(LinearLayout body) {
        blitzerAction(body, BlitzerDe.t("Blitzer auf der aktuellen Route", "Cameras on the current route"),
                BlitzerDe.t("Liste mit Entfernung; antippen zeigt den Blitzer auf der Karte", "A list with distances; tap one to see it on the map"),
                () -> BlitzerBanner.routeList(this));
        blitzerSwitch(body, BlitzerDe.KEY_ALTERNATIVES, BlitzerDe.t("Alternativrouten mitladen", "Load the alternative routes too"),
                BlitzerDe.t("Bei der Routenplanung auch die anderen Routen laden: tippst du eine an, zählt das Kästchen sofort für sie, und ihre Pins sind schon da (ohne Zeile im Kästchen: Anzahl je Route als Hinweis)",
                        "When planning, load the other routes too: tap one and the card counts for it at once, its pins already there (without the card's line: each route's count in a note)"));
        heading(body, BlitzerDe.t("Route einfärben", "Route colour"));
        if (BlitzerRoute.hooked()) {
            boolean own = BlitzerRoute.paintable();
            blitzerChoice(body, BlitzerDe.KEY_ROUTE_COLOUR, BlitzerDe.t("Route einfärben", "Colour the route"), BlitzerDe.routeColourLabels(), 1);
            if (own) blitzerChoice(body, BlitzerDe.KEY_ROUTE_WIDTH, BlitzerDe.t("Breite der Farbe", "Width of the colour"), BlitzerDe.routeWidthLabels(), 1);
            TextView routeNote = new TextView(this);
            String why = BlitzerRoute.paintProblem();
            routeNote.setText(BlitzerDe.t("Maps färbt seine Route auf den letzten Metern vor jedem Blitzer ein. ",
                    "Maps colours its route over the last metres before each camera. ")
                    + (own ? BlitzerDe.t("Orange und Rot sind Maps' Verkehrsfarben und lassen echten Verkehr stehen. Lila, Pink, Türkis und Gelb gehen über Maps' Verkehr. Fehlt die Route vor einem Blitzer, bitte Orange wählen und Protokoll schicken. ",
                    "Purple, pink, turquoise and yellow go over Maps' traffic; orange and red are Maps' traffic colours and leave real traffic as it is. ")
                    : BlitzerDe.f("Eigene Farben gehen in dieser Version nicht%s, dafür Orange. ", "Own colours do not work in this version%s, orange instead. ",
                    why != null ? " (" + why + ")" : ""))
                    + BlitzerDe.t("Später geladene Blitzer erscheinen, sobald Maps die Route neu zeichnet (neue Route oder neue Verkehrsdaten).",
                    "Cameras loaded later show once Maps draws the route again (a new route or new traffic)."));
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
        TextView avoid = new TextView(this);
        avoid.setText(BlitzerDe.t("Umfahren: bei 📷 Blitzer und bei ⛔ Sperrungen.", "Avoiding: under 📷 Cameras and ⛔ Closures."));
        avoid.setTextColor(summary());
        avoid.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        avoid.setPadding(dp(20), dp(8), dp(20), dp(8));
        body.addView(avoid);
    }

    /** Waze's alerts beside Blitzer.de's: on or off, which kinds, the chime, what came from Waze, bearinmind's display. */
    private void buildWaze(LinearLayout body) {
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
            recreate();
        });
        if (WazeAlerts.enabled(this)) {
            blitzerMask(body, WazeAlerts.KEY_SHOWN, BlitzerDe.t("Welche Waze-Meldungen", "Which Waze alerts"), WazeAlerts.kindLabels(),
                    WazeAlerts.ALL_KINDS, WazeAlerts.SHOWN_DEFAULT);
            Switch chime = new Switch(this);
            chime.setChecked(WazeAlerts.chime(this));
            body.addView(toggleRow(BlitzerDe.t("Ton und Hinweis bei Waze-Meldung voraus", "Chime and note for a Waze alert ahead"),
                    BlitzerDe.t("Einmal je Meldung, wenn sie auf deiner Strecke vor dir liegt; der Hinweis steht 20 Sekunden blau im Kästchen. Wie bei Blitzer.de unter „Was wo erscheint“: nur Arten, die im Kästchen stehen, Ton nur, wo „Warnen“ an ist",
                            "Once for each, when it lies ahead on your way; the note shows blue on the card for 20 seconds. As Blitzer.de's under \"What shows where\": only kinds in the card, a chime only where \"Warn\" is on"), chime));
            chime.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> WazeAlerts.setChime(this, checked));
            Switch start = new Switch(this);
            start.setChecked(WazeAlerts.startWaze(this));
            body.addView(toggleRow(BlitzerDe.t("Waze mit Maps starten", "Start Waze with Maps"),
                    BlitzerDe.t("Startet Waze im Hintergrund, solange Maps offen ist oder navigiert", "Starts Waze in the background while Maps is open or navigating"), start));
            start.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> WazeAlerts.setStartWaze(this, checked));
            LinearLayout state = rowBase(BlitzerDe.t("Von Waze", "From Waze"), WazeAlerts.statusText());
            TextView stateSub = (TextView) ((LinearLayout) state.getChildAt(0)).getChildAt(1);
            state.setOnClickListener(v -> WazeAlerts.ask());
            body.addView(state);
            live(() -> stateSub.setText(WazeAlerts.statusText()));
        }
        wazeOnlyRow(body);
    }

    /**
     * With bearinmind's Waze in this Maps too: all of its Waze settings off, Blitzer.de showing Waze alone (nothing twice),
     * or both; and one action turning every Waze thing off.
     */
    private void wazeOnlyRow(LinearLayout body) {
        if (WazeHost.theirsPresent()) {
            Switch only = new Switch(this);
            only.setChecked(WazeHost.only(this));
            body.addView(toggleRow(BlitzerDe.t("bearinminds Waze komplett aus", "bearinmind's Waze completely off"),
                    BlitzerDe.t("Schaltet alle Waze-Einstellungen unter „Waze & external data source“ aus – Meldungen, Pins, Ton und Waze-Start. "
                            + "Blitzer.de zeigt Waze dann allein (blau), nichts kommt doppelt. Wieder aus: bearinminds Einstellungen kommen zurück, wie sie waren",
                            "Turns off every Waze setting under Waze & external data source -- alerts, pins, chime and starting Waze. Blitzer.de then "
                            + "shows Waze alone (blue), nothing comes twice. Off again: bearinmind's settings come back as they were"), only));
            only.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
                WazeHost.setOnly(this, checked);
                recreate();
            });
        }
        blitzerAction(body, BlitzerDe.t("Waze ganz ausschalten", "Turn Waze off completely"),
                WazeHost.theirsPresent() ? BlitzerDe.t("Blitzer.de und bearinmind: keine Waze-Meldungen, kein Ton, Waze wird nicht gestartet",
                        "Blitzer.de and bearinmind: no Waze alerts, no chime, Waze is not started")
                        : BlitzerDe.t("Keine Waze-Meldungen, kein Ton, Waze wird nicht gestartet", "No Waze alerts, no chime, Waze is not started"),
                () -> confirm(BlitzerDe.t("Waze ganz aus", "Waze off"), BlitzerDe.t("Alle Waze-Funktionen ausschalten?", "Turn off everything Waze?"), () -> {
                    WazeHost.allOff(this);
                    recreate();
                }));
    }

    /** Loading: following the map, the search button, live, reloading, data saver; offline; language. */
    private void buildData(LinearLayout body) {
        heading(body, "⚡ " + BlitzerDe.t("Leistung", "Performance"));
        int hz = FrameRate.fastestHz(this);
        Switch perf = blitzerSwitch(body, BlitzerDe.KEY_PERF, BlitzerDe.t("Höchstleistung: Maps so flüssig wie möglich", "Top performance: Maps as smooth as possible"),
                BlitzerDe.f("Alles, was eine App darf: bearinminds „120 refresh rate“ immer an (Karte und Navigation mit voller Bildrate statt 30/60), Bildschirm durchgehend mit %s Hz, Maps ignoriert den Energiesparmodus (sonst nur 10 Bilder/s), Maps' meistbeschäftigte Threads (Karten-Renderer, Oberfläche) mit der Priorität der Bildschirm-Threads, ab Android 12 ein Leistungshinweis an die CPU, der bei verspäteten Bildern hochtaktet, und weit herausgezoomt keine Hunderte Gefahren-Pins (Blitzer, Polizei und alles auf der Route bleiben). Braucht deutlich mehr Akku und wird wärmer. Nur Android selbst bremst noch: bei Hitze",
                        "Everything an app may do: bearinmind's \"120 refresh rate\" always on (map and navigation at the full frame rate instead of 30/60), the screen at %s Hz throughout, Maps ignores the battery saver (else 10 fps only), Maps' busiest threads (map renderer, UI) at the display threads' priority, from Android 12 a performance hint that clocks the CPU up when frames come late, and no hundreds of hazard pins when zoomed far out (cameras, police and everything on the route stay). Uses clearly more battery and runs warmer. Only Android itself still holds back: when hot",
                        hz > 0 ? hz : 120));
        perf.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            BlitzerDe.set(this, BlitzerDe.KEY_PERF, on);
            Activity maps = BlitzerBanner.mapsNow();
            boolean restart = maps != null && FrameRate.performance(maps);
            if (on) android.widget.Toast.makeText(this, restart || FrameRate.bearinmind() == FrameRate.BEARINMIND_ON
                    ? BlitzerDe.t("Ganz wirksam nach einem Neustart von Maps", "Fully in effect after Maps restarts")
                    : FrameRate.bearinmind() == FrameRate.BEARINMIND_MISSING || FrameRate.bearinmind() == FrameRate.BEARINMIND_NOT_PATCHED
                    ? BlitzerDe.t("bearinminds „120 refresh rate“ ist in diesem Maps nicht gepatcht – nur Bildschirm und Pins", "bearinmind's \"120 refresh rate\" is not patched into this Maps -- screen and pins only")
                    : BlitzerDe.t("An", "On"), android.widget.Toast.LENGTH_LONG).show();
        });
        if (BlitzerDe.PERF) body.addView(rowBase(BlitzerDe.t("Jetzt", "Now"), Perf.state()));
        heading(body, "🆕 " + BlitzerDe.t("Updates", "Updates"));
        Switch upd = new Switch(this);
        upd.setChecked(Update.enabled(this));
        body.addView(toggleRow(BlitzerDe.t("Nach neuen Versionen sehen", "Look for new versions"),
                BlitzerDe.f("Zweimal am Tag fragt die App GitHub nach der neuesten Version dieses Patches (es wird nichts gesendet) und sagt Bescheid. Installiert: %s",
                        "Twice a day the app asks GitHub for this patch's newest version (nothing is sent) and tells you. Installed: %s",
                        Update.installed().isEmpty() ? "?" : Update.installed()), upd));
        upd.setOnCheckedChangeListener((CompoundButton b, boolean on) -> BlitzerDe.prefs(this).edit().putBoolean(Update.KEY_CHECK, on).apply());

        heading(body, "💾 " + BlitzerDe.t("Sichern", "Backup"));
        blitzerAction(body, BlitzerDe.t("Einstellungen sichern", "Back up the settings"),
                BlitzerDe.t("Alle Blitzer.de-Einstellungen als Datei, z. B. in Downloads – nach dem Neupatchen oder auf einem neuen Handy wieder einlesen",
                        "All Blitzer.de settings as a file, e.g. in Downloads -- read back in after patching anew or on a new phone"), () -> {
                    try {
                        startActivityForResult(new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("application/json")
                                .putExtra(android.content.Intent.EXTRA_TITLE, "blitzer-einstellungen.json"), REQ_EXPORT);
                    } catch (Throwable t) {
                        android.widget.Toast.makeText(this, String.valueOf(t), android.widget.Toast.LENGTH_LONG).show();
                    }
                });
        blitzerAction(body, BlitzerDe.t("Einstellungen einlesen", "Restore the settings"),
                BlitzerDe.t("Eine gesicherte Datei wählen: alles wird wie damals eingestellt", "Pick a backup file: everything is set as it was"), () -> {
                    try {
                        startActivityForResult(new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_IMPORT);
                    } catch (Throwable t) {
                        android.widget.Toast.makeText(this, String.valueOf(t), android.widget.Toast.LENGTH_LONG).show();
                    }
                });

        heading(body, BlitzerDe.t("Automatisch neu laden", "Reload by itself"));
        blitzerChoice(body, BlitzerDe.KEY_INTERVAL, BlitzerDe.t("Alles neu laden (auch feste Blitzer und Baustellen)", "Reload everything (fixed cameras and roadworks too)"),
                BlitzerDe.intervalLabels(), 2);
        blitzerSwitch(body, BlitzerDe.KEY_LIVE, BlitzerDe.t("Mobile Blitzer, Kontrollen und Gefahren jede Minute", "Mobile cameras, checks and hazards every minute"),
                BlitzerDe.t("Was du auf der Karte siehst, um dich und die Strecke voraus wird zusätzlich jede Minute mit Blitzer.de abgeglichen – Neues erscheint, Weggefallenes verschwindet. Vor jeder Route wird die ganze Strecke geprüft. Aus: nur im Abstand darüber",
                        "What the map shows, around you and the road ahead is also compared with Blitzer.de every minute -- new ones show, gone ones go. Before each route, all of it is checked. Off: only at the interval above"));
        note(body, BlitzerDe.t("Läuft, solange Maps offen ist (oder im Hintergrund warnt) – auch ohne dass du die Karte bewegst. ⟳ im Kästchen lädt sofort alles neu. Der Punkt im Kästchen zeigt, wie aktuell es ist (antippen: warum).",
                "Runs while Maps is open (or warns in the background) -- also without moving the map. ⟳ on the card reloads everything at once. The dot on the card shows how fresh it is (tap: why)."));

        heading(body, BlitzerDe.t("Laden", "Loading"));
        blitzerSwitch(body, BlitzerDe.KEY_FOLLOW, BlitzerDe.t("Der Karte folgen", "Follow the map"),
                BlitzerDe.t("Lädt die Blitzer dort, wo du hinschaust, zuerst genau deinen Ausschnitt", "Loads the cameras where you look, your view first"));
        blitzerSwitch(body, BlitzerDe.KEY_SEARCH_BUTTON, BlitzerDe.t("Knopf „In diesem Gebiet suchen“", "Search this area button"),
                BlitzerDe.t("Eigener Knopf oben in der Mitte, sobald du die Karte in ein Gebiet ohne geladene Blitzer schiebst; verschiebbar",
                        "Its own button at the top middle once you move the map somewhere not loaded; can be moved"));

        blitzerSwitch(body, BlitzerDe.KEY_SAVER, BlitzerDe.t("Datensparmodus", "Data saver"),
                BlitzerDe.t("Im Stand wird um dich nichts neu geladen; Karte, Suche und Route laden weiter",
                        "Standing still, nothing around you is reloaded; the map, searches and routes still load"));

        heading(body, BlitzerDe.t("Offline", "Offline"));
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


        heading(body, BlitzerDe.t("Sprache", "Language"));
        // Deutsch (default), English, Français: French is everywhere -- menu, card, buttons, warnings and voice.
        String[] languages = {"Deutsch (Standard)", "English", "Français"};
        int language = !BlitzerDe.pref(this, BlitzerDe.KEY_GERMAN) ? 1 : BlitzerDe.pref(this, BlitzerDe.KEY_MENU_FR) ? 2 : 0;
        String languageTitle = "Sprache · Language · Langue";
        LinearLayout languageRow = rowBase(languageTitle, languages[language]);
        languageRow.setOnClickListener(v -> choose(languageTitle, languages, language, which -> {
            if (which == language) return;
            BlitzerDe.prefs(this).edit().putBoolean(BlitzerDe.KEY_MENU_FR, which == 2).apply();
            Fr.ON = which == 2;
            BlitzerDe.setNow(this, BlitzerDe.KEY_GERMAN, which != 1);
            // The notification channels' names (Android's app settings) follow at once.
            try {
                BlitzerVoice.channels(this);
            } catch (Throwable ignored) {
            }
            // Pins, the card and the voice take the language when Maps starts anew; say so at the bottom, in the language chosen.
            android.widget.Toast.makeText(this, which == 2 ? "Langue modifiée – fermez complètement Maps puis rouvrez-le pour que tout soit en français."
                    : which == 1 ? "Language changed – close Maps completely and open it again so everything follows."
                    : "Sprache geändert – Maps ganz schließen und neu öffnen, damit überall die neue Sprache gilt.",
                    android.widget.Toast.LENGTH_LONG).show();
            recreate();
        }));
        body.addView(languageRow);
        if (language == 2) {
            TextView note = new TextView(this);
            note.setText("Tout est en français : menu, encadré, boutons, avertissements et annonce vocale (la voix française doit être installée sur le téléphone). Les descriptions des radars viennent de Blitzer.de, en allemand.");
            note.setTextColor(summary());
            note.setTextSize(13);
            note.setPadding(dp(20), 0, dp(20), dp(8));
            body.addView(note);
        }


    }

    /** Report, statistics, the log. */
    private void buildHelp(LinearLayout body) {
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
            // A symbol, not a sentence: longer text would stand in every pin and the card (an emoji with its joiners fits).
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16)});
            new AlertDialog.Builder(this, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                    .setTitle(names[which])
                    .setMessage(BlitzerDe.t("Ein Emoji eingeben; leer = Standard", "Type an emoji; empty = default"))
                    .setView(input)
                    .setPositiveButton("OK", (d, w) -> {
                        String e = input.getText().toString().trim();
                        if (e.codePointCount(0, e.length()) > 8) e = e.substring(0, e.offsetByCodePoints(0, 8));
                        BlitzerDe.prefs(this).edit().putString(key, e.isEmpty() ? null : e).apply();
                        BlitzerDe.settingsChanged(this);
                        recreate();
                    })
                    .setNegativeButton(BlitzerDe.t("Abbrechen", "Cancel"), null)
                    .show();
        });
    }

    /** Pages built only to be searched (each letter typed builds them all again): their rows are not kept up to date. */
    private int searching;

    /** Runs [update] every second while this screen is open. */
    private void live(Runnable update) {
        // Built for the search: a loop each would run on for every letter typed, writing to rows thrown away.
        if (searching > 0) return;
        Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                if (!front) {   // in the background: nothing to show, checked again in a second
                    h.postDelayed(this, 1000L);
                    return;
                }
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
