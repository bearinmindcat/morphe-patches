package org.ungoogled.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * "Customization" screen, reached from the account sheet. Laid out like Maps'
 * own Settings screen (account sheet -> Settings): a 22 sp left-aligned title
 * with Maps' own close icon (gs_close_vd_theme_24) on the right, then plain
 * rows -- 16 sp title, 14 sp summary, 60 dp tall, no icons, no cards -- with
 * sizes measured pixel-for-pixel against that screen. Each toggle is shown
 * only when the patch it controls was included when Maps was patched.
 */
public final class CustomizationActivity extends Activity {
    // Maps' own palette: light = white / grey900 text / grey700 summary; dark = Material 3
    // neutral6 surface (#131314) / neutral90 text; Black theme = pure black surface.
    private static final int BG = 0xFFFFFFFF, TEXT = 0xFF1B1B1F, SUMMARY = 0xFF5F6368;
    private static final int BG_D = 0xFF131314, TEXT_D = 0xFFE3E3E3, SUMMARY_D = 0xFFC4C7C5;
    /**
     * Which page of this same screen: the main list; one of its sections (UI, Hide Telemetry,
     * Misc Features); or a page with its own account sheet row (Power Saving Options, Waze & external data source).
     */
    static final String EXTRA_PAGE = "org.ungoogled.ui.page";
    static final String PAGE_POWER = "power", PAGE_WAZE = "waze", PAGE_UI = "ui", PAGE_HIDE = "hide", PAGE_MISC = "misc", PAGE_BLITZER = "blitzer";

    private static String title(String page) {
        if (PAGE_POWER.equals(page)) return "Power Saving Options";
        if (PAGE_WAZE.equals(page)) return "Waze & external data source";
        if (page != null && page.startsWith(PAGE_BLITZER)) return blitzerTitle(page);
        if (PAGE_UI.equals(page)) return "UI";
        if (PAGE_HIDE.equals(page)) return "Hide Telemetry";
        if (PAGE_MISC.equals(page)) return "Misc Features";
        return "Customization";
    }
    private boolean dark, black;
    private TextView proxySub;
    private TextView playingMediaSub;

    private String proxySummary() {
        String effective = Shapes.proxy(this);
        return effective.isEmpty() ? "Off" : effective;
    }

    @Override protected void onResume() {
        super.onResume();
        if (proxySub != null) proxySub.setText(proxySummary());
        if (playingMediaSub != null) playingMediaSub.setText(playingMediaSummary(Screens.declared(this, MediaListener.class)));
    }

    private int bg() { return black ? 0xFF000000 : dark ? BG_D : BG; }
    private int text() { return dark ? TEXT_D : TEXT; }
    private int summary() { return dark ? SUMMARY_D : SUMMARY; }

    /** Same override configuration every Maps Activity gets from the patched base class. */
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(Shapes.wrap(base));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        Screens.prepare(this);
        super.onCreate(savedInstanceState);
        // Follow Maps' theme, not the system's: Maps decides dark/light from its own
        // settings_preference/dark_mode (ON | OFF | FOLLOW_SYSTEM), see Shapes.enforceDark.
        black = Shapes.BLACK;
        String darkMode = getSharedPreferences("settings_preference", MODE_PRIVATE).getString("dark_mode", "FOLLOW_SYSTEM");
        boolean systemNight = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        dark = black || "ON".equals(darkMode) || (!"OFF".equals(darkMode) && systemNight);
        String page = getIntent().getStringExtra(EXTRA_PAGE);
        String pageTitle = title(page);
        setTitle(pageTitle);
        if (getActionBar() != null) getActionBar().hide();
        getWindow().getDecorView().setBackgroundColor(bg());
        getWindow().setStatusBarColor(bg());
        getWindow().setNavigationBarColor(bg());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg());
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int[] sb = Shapes.barInsets(insets, false);
            v.setPadding(sb[0], sb[1], sb[2], sb[3]);
            return insets;
        });

        // header, as on Settings: 22 sp left-aligned title, Maps' close icon on the right
        android.widget.FrameLayout header = new android.widget.FrameLayout(this);
        header.setPadding(dp(20), dp(20), dp(20), dp(12));
        TextView title = new TextView(this);
        title.setText(pageTitle);
        title.setTextColor(text());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        header.addView(title, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        ImageView close = new ImageView(this);
        int closeRes = getResources().getIdentifier("gs_close_vd_theme_24", "drawable", getPackageName());
        close.setImageResource(closeRes != 0 ? closeRes : android.R.drawable.ic_menu_close_clear_cancel);
        close.setColorFilter(text());
        close.setContentDescription("Close");
        close.setOnClickListener(v -> finish());
        header.addView(close, new android.widget.FrameLayout.LayoutParams(dp(24), dp(24), Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(4), 0, dp(24));

        if (PAGE_POWER.equals(page)) buildPowerPage(body);
        else if (PAGE_WAZE.equals(page)) buildWazePage(body);
        else if (page != null && page.startsWith(PAGE_BLITZER)) buildBlitzerPage(body, page);
        else if (PAGE_UI.equals(page)) buildUiPage(body);
        else if (PAGE_HIDE.equals(page)) buildHidePage(body);
        else if (PAGE_MISC.equals(page)) buildMiscPage(body);
        else buildMainPage(body);

        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    /** The main list: one row a section, each opening its own page, shown when any of its patches is present. */
    private void buildMainPage(LinearLayout body) {
        section(body, PAGE_UI, names(
                Shapes.rectShapesPatched(), "Rectangle Shapes",
                Shapes.blackThemePatched(), "Black theme",
                Shapes.lightMapPatched(), "Light map",
                Shapes.highRefreshPatched(), "120 refresh rate"));
        section(body, PAGE_HIDE, names(
                Shapes.hideAdsPatched(), "Sponsored content",
                Shapes.hideExplorePatched(), "Explore sheet",
                Shapes.hideTabsPatched(), "Bottom tabs",
                Shapes.hideDirectoryPatched(), "Suggestions",
                Shapes.hideAiPatched(), "AI",
                Shapes.screenshotSharePatched(), "Screenshot sharing"));
        section(body, PAGE_MISC, names(
                Shapes.navZoomPatched(), "Zoom controls in navigation",
                Shapes.betterOfflinePatched(), "Better offline maps",
                Shapes.locationSourcePatched(), "Location source",
                Shapes.mapRegionPatched(), "Map region",
                Shapes.proxyPatched(), "Proxy",
                Shapes.playingMediaPatched(), "Follow playing media",
                Shapes.anyMediaPatched(), "Media apps in navigation"));
    }

    /** A section's row: its title, what it holds, and its page when tapped. Left out when it holds nothing. */
    private void section(LinearLayout body, String page, String holds) {
        if (holds == null) return;
        LinearLayout r = rowBase(title(page), holds);
        r.setOnClickListener(v -> startActivity(Screens.intent(this, CustomizationActivity.class).putExtra(EXTRA_PAGE, page)));
        body.addView(r);
    }

    /** "A, B & C" of the names whose patch is present, from (present, name) pairs; null when none is. */
    private static String names(Object... pairs) {
        java.util.List<String> present = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) if ((Boolean) pairs[i]) present.add((String) pairs[i + 1]);
        if (present.isEmpty()) return null;
        if (present.size() == 1) return present.get(0);
        return String.join(", ", present.subList(0, present.size() - 1)) + " & " + present.get(present.size() - 1);
    }

    /** UI: how Maps looks. */
    private void buildUiPage(LinearLayout body) {
        if (Shapes.rectShapesPatched()) {
            Switch rect = new Switch(this);
            rect.setChecked(Shapes.enabled(this));
            body.addView(toggleRow("Rectangle Shapes", "Changes circle & oval icons to squares & rectangles", rect));
            rect.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setEnabled(this, on);
                restartSoon(b);
            });
        }

        if (Shapes.blackThemePatched()) {
            Switch black = new Switch(this);
            black.setChecked(Shapes.blackEnabled(this));
            body.addView(toggleRow("Black theme", "Choosing a theme in Maps settings turns this off", black));
            black.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setBlackEnabled(this, on);
                restartSoon(b);
            });
        }

        if (Shapes.lightMapPatched()) {
            Switch light = new Switch(this);
            light.setChecked(Shapes.lightMapEnabled(this));
            body.addView(toggleRow("Light map", "Keeps the map light when menus are dark", light));
            light.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setLightMapEnabled(this, on);
                // the map picks its style when it is created
                restartSoon(b);
            });
        }

        if (Shapes.highRefreshPatched()) {
            Switch hz = new Switch(this);
            hz.setChecked(Shapes.highRefreshEnabled(this));
            body.addView(toggleRow("120 refresh rate", null, hz));
            hz.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setHighRefreshEnabled(this, on);
                // the window's rate is set when Maps starts
                restartSoon(b);
            });
        }
    }

    /** Hide Telemetry: what Maps shows that it should not. */
    private void buildHidePage(LinearLayout body) {
        if (Shapes.hideAdsPatched()) {
            Switch ads = new Switch(this);
            ads.setChecked(Shapes.hideAdsEnabled(this));
            body.addView(toggleRow("Hide sponsored content", "Removes promoted pins & sponsored search results", ads));
            ads.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setHideAdsEnabled(this, on);
                restartSoon(b);
            });
        }

        if (Shapes.hideExplorePatched()) {
            Switch explore = new Switch(this);
            explore.setChecked(Shapes.hideExploreEnabled(this));
            body.addView(toggleRow("Hide explore sheet", null, explore));
            explore.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setHideExploreEnabled(this, on);
                restartSoon(b);
            });
        }

        if (Shapes.hideTabsPatched()) {
            Switch tabs = new Switch(this);
            tabs.setChecked(Shapes.hideTabsEnabled(this));
            body.addView(toggleRow("Hide bottom tabs", null, tabs));
            tabs.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setHideTabsEnabled(this, on);
                restartSoon(b);
            });
        }

        if (Shapes.hideDirectoryPatched()) {
            Switch directory = new Switch(this);
            directory.setChecked(Shapes.hideDirectoryEnabled(this));
            body.addView(toggleRow("Hide suggestions", null, directory));
            // read each time a place sheet opens, so no restart
            directory.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setHideDirectoryEnabled(this, on));
        }

        if (Shapes.hideAiPatched()) {
            Switch ai = new Switch(this);
            ai.setChecked(Shapes.hideAiEnabled(this));
            body.addView(toggleRow("Hide AI", null, ai));
            // read each time a place sheet opens, so no restart
            ai.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setHideAiEnabled(this, on));
        }

        if (Shapes.screenshotSharePatched()) {
            Switch shots = new Switch(this);
            shots.setChecked(Shapes.hideScreenshotShareEnabled(this));
            body.addView(toggleRow("Hide screenshot sharing", "Maps no longer reacts to screenshots", shots));
            // read when a Maps screen starts, so no restart
            shots.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setHideScreenshotShareEnabled(this, on));
        }
    }

    /** Misc Features. */
    private void buildMiscPage(LinearLayout body) {
        if (Shapes.navZoomPatched()) {
            Switch navz = new Switch(this);
            navz.setChecked(Shapes.navZoomEnabled(this));
            body.addView(toggleRow("Zoom controls in navigation", null, navz));
            navz.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setNavZoomEnabled(this, on);
                // no restart: the navigation ticker adds and removes the tiles live
            });
        }

        if (Shapes.betterOfflinePatched()) {
            Switch offline = new Switch(this);
            offline.setChecked(Shapes.betterOfflineEnabled(this));
            body.addView(toggleRow("Better offline maps", null, offline));
            // read live by the picker, so no restart
            offline.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setBetterOfflineEnabled(this, on));
        }

        if (Shapes.locationSourcePatched()) {
            // OsmAnd-style single choice. Every source is always listed; the two Play services ones
            // are greyed out and unselectable while they cannot answer. com.google.android.gms is
            // Google's or original microG; app.revanced.android.gms is microG-RE (issue #76).
            final String[] sources = {Shapes.SOURCE_ANDROID, Shapes.SOURCE_GOOGLE, Shapes.SOURCE_MICROG};
            final String[] options = {"Android location API", "Google Play Services or microG", "microG-RE"};
            final boolean[] usable = new boolean[sources.length];
            for (int i = 0; i < sources.length; i++) usable[i] = Shapes.locationSourceUsable(this, sources[i]);
            final int inUse = java.util.Arrays.asList(sources).indexOf(Shapes.locationSourceInUse(this));
            View locRow = row("Location source", options[inUse]);
            locRow.setOnClickListener(v -> {
                ChoiceAdapter adapter = new ChoiceAdapter(this, options, usable, text(), dark ? 0xFF6B6B6B : 0xFFB0B0B0);
                new AlertDialog.Builder(this, dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                        .setTitle("Location source")
                        .setSingleChoiceItems(adapter, inUse, (d, which) -> {
                            d.dismiss();
                            if (which == inUse) return;
                            Shapes.setLocationSource(this, sources[which]);
                            restartSoon(v);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
            body.addView(locRow);
        }

        if (Shapes.mapRegionPatched()) {
            // Every country with a name in the phone's language, "Automatic" (Maps' own) first.
            String[] codes = java.util.Locale.getISOCountries();
            String[][] byName = new String[codes.length][];
            for (int i = 0; i < codes.length; i++) byName[i] = new String[] {new java.util.Locale("", codes[i]).getDisplayCountry(), codes[i]};
            java.util.Arrays.sort(byName, (x, y) -> java.text.Collator.getInstance().compare(x[0], y[0]));
            final String[] regions = new String[codes.length + 1], labels = new String[codes.length + 1];
            regions[0] = "";
            labels[0] = "Automatic";
            for (int i = 0; i < byName.length; i++) { labels[i + 1] = byName[i][0]; regions[i + 1] = byName[i][1]; }
            final int current = Math.max(0, java.util.Arrays.asList(regions).indexOf(Shapes.mapRegion(this)));
            View regionRow = row("Map region", current == 0 ? "Automatic (your SIM's country)" : labels[current]);
            regionRow.setOnClickListener(v -> choose("Map region", labels, current, which -> {
                if (which == current) return;
                Shapes.setMapRegion(this, regions[which]);
                // read when the map asks for tiles; a restart drops the ones already drawn
                restartSoon(v);
            }));
            body.addView(regionRow);
        }

        if (Shapes.proxyPatched()) {
            // its own screen (Enable / Host / Port), like OsmAnd's
            LinearLayout proxyRow = rowBase("Proxy", proxySummary());
            proxySub = (TextView) ((LinearLayout) proxyRow.getChildAt(0)).getChildAt(1);
            proxyRow.setOnClickListener(v -> startActivity(Screens.intent(this, ProxyActivity.class)));
            body.addView(proxyRow);
        }

        if (Shapes.playingMediaPatched()) {
            // Notification access is granted in Android's settings; the row says whether it is.
            boolean declared = Screens.declared(this, MediaListener.class);
            LinearLayout mediaRow = rowBase("Follow playing media", playingMediaSummary(declared));
            playingMediaSub = (TextView) ((LinearLayout) mediaRow.getChildAt(0)).getChildAt(1);
            if (declared) mediaRow.setOnClickListener(v -> PlayingMedia.requestAccess(this,
                    dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert));
            body.addView(mediaRow);
        }

        if (Shapes.anyMediaPatched()) {
            // The row of other apps in navigation's media panel shows about five (issue #78).
            LinearLayout appsRow = rowBase("Media apps in navigation", mediaAppsSummary());
            TextView appsSub = (TextView) ((LinearLayout) appsRow.getChildAt(0)).getChildAt(1);
            appsRow.setOnClickListener(v -> {
                java.util.List<String> all = MediaApps.candidates(this);
                java.util.List<String> chosen = MediaApps.chosen(this);
                for (String p : chosen) if (!all.contains(p)) all.add(p);     // chosen but not offered right now
                if (all.size() > 31) all = all.subList(0, 31);
                final java.util.List<String> apps = all;
                String[] labels = new String[apps.size()];
                int mask = 0;
                for (int i = 0; i < apps.size(); i++) {
                    labels[i] = MediaApps.label(this, apps.get(i));
                    if (chosen.contains(apps.get(i))) mask |= 1 << i;
                }
                chooseMany("Media apps in navigation", labels, mask, out -> {
                    java.util.List<String> picked = new java.util.ArrayList<>();
                    for (int i = 0; i < apps.size(); i++) if ((out & (1 << i)) != 0) picked.add(apps.get(i));
                    // read when navigation starts, so no restart -- unless an app newly picked is one Maps lists
                    // only when picked (no Android Auto support): Maps collects its media apps once, at start
                    MediaApps.setChosen(this, picked);
                    appsSub.setText(mediaAppsSummary());
                    for (String p : picked) {
                        if (!chosen.contains(p) && !MediaApps.listedAnyway(this, p)) {
                            restartSoon(v);
                            break;
                        }
                    }
                });
            });
            body.addView(appsRow);
        }
    }

    private String mediaAppsSummary() {
        java.util.List<String> chosen = MediaApps.chosen(this);
        if (chosen.isEmpty()) return "All, the one playing first";
        java.util.List<String> names = new java.util.ArrayList<>();
        for (String p : chosen) names.add(MediaApps.label(this, p));
        if (names.size() <= 3) return String.join(", ", names);
        return String.join(", ", names.subList(0, 2)) + " & " + (names.size() - 2) + " more";
    }

    /** Waze & external data source, opened from its own account sheet row: the speeding chime, speed cameras and Waze's alerts. */
    private void buildWazePage(LinearLayout body) {
        if (Shapes.speedingChimePatched()) {
            LinearLayout chimeRow = rowBase("Speeding chime", CHIME_LABELS[Shapes.speedingChime(this)]);
            TextView chimeSub = (TextView) ((LinearLayout) chimeRow.getChildAt(0)).getChildAt(1);
            chimeRow.setOnClickListener(v -> choose("Speeding chime", CHIME_LABELS, Shapes.speedingChime(this), which -> {
                // read on every speedometer change, so no restart
                Shapes.setSpeedingChime(this, which);
                chimeSub.setText(CHIME_LABELS[which]);
            }));
            body.addView(chimeRow);
        }

        if (Shapes.speedCamerasPatched()) {
            Switch cams = new Switch(this);
            cams.setChecked(SpeedCameras.enabled(this));
            body.addView(toggleRow("Speed cameras", "Alerts for cameras ahead. Downloads the cameras near you from OpenStreetMap", cams));
            Switch camsMap = new Switch(this);
            camsMap.setChecked(SpeedCameras.onMap(this));
            camsMap.setEnabled(cams.isChecked());
            body.addView(toggleRow("Speed cameras on the map", null, camsMap));
            if (Shapes.flockCamerasPatched()) {
                Switch flock = new Switch(this);
                flock.setChecked(SpeedCameras.flockEnabled(this));
                body.addView(toggleRow("Flock cameras", "Flock and other license plate readers, as DeFlock maps them. "
                        + "Downloads the ones near you from OpenStreetMap", flock));
                Switch flockMap = new Switch(this);
                flockMap.setChecked(SpeedCameras.flockOnMap(this));
                flockMap.setEnabled(flock.isChecked());
                body.addView(toggleRow("Flock cameras on the map", null, flockMap));
                Switch flockAlert = new Switch(this);
                flockAlert.setChecked(SpeedCameras.flockAlert(this));
                flockAlert.setEnabled(flock.isChecked());
                body.addView(toggleRow("Chime for a Flock camera ahead", null, flockAlert));
                // all read live, so no restart
                flock.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                    SpeedCameras.setFlockEnabled(this, on);
                    flockMap.setEnabled(on);
                    flockAlert.setEnabled(on);
                });
                if (Shapes.flockAvoidPatched()) {
                    Switch avoid = new Switch(this);
                    avoid.setChecked(SpeedCameras.flockAvoid(this));
                    avoid.setEnabled(flock.isChecked());
                    body.addView(toggleRow("Avoid Flock cameras", "Steers driving directions around them. The way around "
                            + "is worked out with BRouter, which gets your route's start and end", avoid));
                    flock.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                        SpeedCameras.setFlockEnabled(this, on);
                        flockMap.setEnabled(on);
                        flockAlert.setEnabled(on);
                        avoid.setEnabled(on);
                    });
                    // read live, so no restart
                    avoid.setOnCheckedChangeListener((CompoundButton b, boolean on) -> SpeedCameras.setFlockAvoid(this, on));
                }
                flockMap.setOnCheckedChangeListener((CompoundButton b, boolean on) -> SpeedCameras.setFlockOnMap(this, on));
                flockAlert.setOnCheckedChangeListener((CompoundButton b, boolean on) -> SpeedCameras.setFlockAlert(this, on));
            }
            if (Shapes.blitzerCamerasPatched()) {
                View blitzerRow = row("Blitzer.de", BlitzerDe.t("Blitzer, Gefahren, Warnungen und mehr", "Cameras, hazards, warnings and more"));
                blitzerRow.setOnClickListener(v -> startActivity(Screens.intent(this, CustomizationActivity.class).putExtra(EXTRA_PAGE, PAGE_BLITZER)));
                body.addView(blitzerRow);
            }
            // How much of the map around you is downloaded and drawn; read live, so no restart.
            LinearLayout areaRow = rowBase("Camera download area", SpeedCameras.AREA_LABELS[SpeedCameras.area(this)]);
            TextView areaSub = (TextView) ((LinearLayout) areaRow.getChildAt(0)).getChildAt(1);
            areaRow.setOnClickListener(v -> choose("Camera download area", SpeedCameras.AREA_LABELS, SpeedCameras.area(this), which -> {
                SpeedCameras.setArea(this, which);
                areaSub.setText(SpeedCameras.AREA_LABELS[which]);
            }));
            body.addView(areaRow);
            // What the downloads are doing now -- how many cameras, or what they wait for; tap to try again.
            LinearLayout camsNow = rowBase("Cameras now", cameraStatus());
            TextView camsNowSub = (TextView) ((LinearLayout) camsNow.getChildAt(0)).getChildAt(1);
            camsNow.setOnClickListener(v -> {
                SpeedCameras.retryNow();
                camsNowSub.setText(cameraStatus());
            });
            body.addView(camsNow);
            live(() -> camsNowSub.setText(cameraStatus()));
            // both read live, so no restart
            cams.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                SpeedCameras.setEnabled(this, on);
                camsMap.setEnabled(on);
            });
            camsMap.setOnCheckedChangeListener((CompoundButton b, boolean on) -> SpeedCameras.setOnMap(this, on));
        }

        if (Shapes.wazeAlertsPatched()) {
            Switch waze = new Switch(this);
            waze.setChecked(WazeAlerts.enabled(this));
            body.addView(toggleRow("Alerts from Waze", "Police and other reports from Waze on this phone -- patched with "
                    + "Share alerts with Maps, signed in and open, in the background is enough", waze));
            LinearLayout kindsRow = rowBase("Waze alert types", WazeAlerts.kindsSummary(this));
            TextView kindsSub = (TextView) ((LinearLayout) kindsRow.getChildAt(0)).getChildAt(1);
            kindsRow.setOnClickListener(v -> chooseMany("Waze alert types", WazeAlerts.KIND_LABELS, WazeAlerts.kinds(this), mask -> {
                // read live, so no restart
                WazeAlerts.setKinds(this, mask);
                kindsSub.setText(WazeAlerts.kindsSummary(this));
            }));
            body.addView(kindsRow);
            Switch wazeMap = new Switch(this);
            wazeMap.setChecked(WazeAlerts.onMap(this));
            wazeMap.setEnabled(waze.isChecked());
            body.addView(toggleRow("Waze alerts on the map", null, wazeMap));
            Switch wazeChime = new Switch(this);
            wazeChime.setChecked(WazeAlerts.chime(this));
            wazeChime.setEnabled(waze.isChecked());
            body.addView(toggleRow("Chime for a Waze alert ahead", null, wazeChime));
            LinearLayout startRow = startWazeRow(body);
            // all read live, so no restart
            waze.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                WazeAlerts.setEnabled(this, on);
                wazeMap.setEnabled(on);
                wazeChime.setEnabled(on);
                updateStartWaze(startRow);
            });
            wazeMap.setOnCheckedChangeListener((CompoundButton b, boolean on) -> WazeAlerts.setOnMap(this, on));
            wazeChime.setOnCheckedChangeListener((CompoundButton b, boolean on) -> WazeAlerts.setChime(this, on));
            // The last word from Waze; tap to ask it for its list again.
            LinearLayout wazeNow = rowBase("Waze now", WazeAlerts.status());
            TextView wazeNowSub = (TextView) ((LinearLayout) wazeNow.getChildAt(0)).getChildAt(1);
            wazeNow.setOnClickListener(v -> WazeAlerts.ask());
            body.addView(wazeNow);
            live(() -> wazeNowSub.setText(WazeAlerts.status()));
        } else {
            // Always on this page, greyed with the reason when it can't be used (issue #207).
            startWazeRow(body);
        }
    }

    /** Start Waze with Maps: a switch, or the reason it can't be used yet (Waze not found, alerts off). */
    private LinearLayout startWazeRow(LinearLayout body) {
        Switch sw = new Switch(this);
        sw.setChecked(Shapes.wazeAlertsPatched() && WazeAlerts.startWaze(this));
        View row = toggleRow("Start Waze with Maps", "Runs Waze in the background while Maps is open", sw);
        body.addView(row);
        LinearLayout holder = new LinearLayout(this);
        holder.setTag(new Object[] {row, sw});
        sw.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            if (Shapes.wazeAlertsPatched()) WazeAlerts.setStartWaze(this, on);
        });
        updateStartWaze(holder);
        return holder;
    }

    private void updateStartWaze(LinearLayout holder) {
        Object[] parts = (Object[]) holder.getTag();
        View row = (View) parts[0];
        Switch sw = (Switch) parts[1];
        String why = WazeAlerts.startUnusable(this);
        sw.setEnabled(why == null);
        row.setAlpha(why == null ? 1f : 0.5f);
        TextView sub = subtitleOf(row);
        if (sub != null) sub.setText(why == null ? "Runs Waze in the background while Maps is open" : why);
    }

    /** The second line of a row made by toggleRow / rowBase, or null. */
    private static TextView subtitleOf(View row) {
        if (!(row instanceof ViewGroup)) return null;
        View first = ((ViewGroup) row).getChildAt(0);
        if (first instanceof LinearLayout && ((LinearLayout) first).getChildCount() > 1
                && ((LinearLayout) first).getChildAt(1) instanceof TextView) {
            return (TextView) ((LinearLayout) first).getChildAt(1);
        }
        return null;
    }

    /** "Speed cameras: 42 cameras around you", and Flock cameras' line below it when that patch is in. */
    private String cameraStatus() {
        String out = "Speed cameras: " + SpeedCameras.status(false);
        if (Shapes.flockCamerasPatched()) out += "\nFlock cameras: " + SpeedCameras.status(true);
        if (Shapes.blitzerCamerasPatched()) out += "\nBlitzer.de: " + BlitzerDe.status();
        return out;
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

    private Switch blitzerSwitch(LinearLayout body, String key, String label, String sub) {
        Switch sw = new Switch(this);
        sw.setChecked(BlitzerDe.KEY_ON.equals(key) ? BlitzerDe.enabled(this) : BlitzerDe.pref(this, key));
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
            PAGE_BLITZER_MORE = "blitzer_more";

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
            default: return "Blitzer.de";
        }
    }

    /** A row opening one of Blitzer.de's pages. */
    private void blitzerPageRow(LinearLayout body, String page, String sub) {
        LinearLayout row = rowBase(blitzerTitle(page), sub);
        row.setOnClickListener(v -> startActivity(Screens.intent(this, CustomizationActivity.class).putExtra(EXTRA_PAGE, page)));
        body.addView(row);
    }

    /**
     * Blitzer.de, opened from its own account sheet row (or the Waze page): on and the status, then what most want
     * to change at a glance -- on the map, warning, route -- and the rest on a page per group. All read live.
     */
    private void buildBlitzerPage(LinearLayout body, String page) {
        if (!Shapes.blitzerCamerasPatched()) return;
        if (!PAGE_BLITZER.equals(page) && !BlitzerDe.enabled(this)) page = PAGE_BLITZER;
        switch (page) {
            case PAGE_BLITZER_MAP: buildBlitzerMap(body); return;
            case PAGE_BLITZER_WARN: buildBlitzerWarn(body); return;
            case PAGE_BLITZER_DRIVE: buildBlitzerDrive(body); return;
            case PAGE_BLITZER_HAZARDS: buildBlitzerMap(body); return;
            case PAGE_BLITZER_ROUTE: buildBlitzerRoute(body); return;
            case PAGE_BLITZER_OFFLINE: buildBlitzerOffline(body); return;
            case PAGE_BLITZER_MORE: buildBlitzerMore(body); return;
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
        LinearLayout statusRow = rowBase(BlitzerDe.t("Status (tippen: neu laden)", "Status (tap to reload)"), BlitzerDe.status());
        TextView statusSub = (TextView) ((LinearLayout) statusRow.getChildAt(0)).getChildAt(1);
        statusRow.setOnClickListener(v -> {
            SpeedCameras.retryNow();
            statusSub.setText(BlitzerDe.status());
        });
        body.addView(statusRow);
        live(() -> statusSub.setText(BlitzerDe.status()));

        heading(body, BlitzerDe.t("Auf der Karte", "On the map"));
        blitzerSwitch(body, BlitzerDe.KEY_MAP, BlitzerDe.t("Blitzer auf der Karte", "Cameras on the map"),
                BlitzerDe.t("Auch in der Navigation und bei der Suche, auch weit rausgezoomt", "Also while navigating and searching, far out too"));
        blitzerMask(body, BlitzerDe.KEY_HAZARDS, BlitzerDe.t("Gefahren auf der Karte", "Hazards on the map"), BlitzerDe.hazardLabels(), BlitzerDe.H_ALL, BlitzerDe.H_DEFAULT);
        if (Shapes.wazeAlertsPatched()) {
            Switch waze = new Switch(this);
            waze.setChecked(WazeAlerts.enabled(this) && WazeAlerts.onMap(this));
            body.addView(toggleRow(BlitzerDe.t("Waze-Meldungen dazu, blau markiert 🔵", "Waze's alerts besides, marked blue 🔵"),
                    BlitzerDe.t("Mit 🔵 vor dem Symbol und „Waze ·“ im Namen. Meldet Blitzer.de dasselbe, gibt es nur den Blitzer.de-Pin, mit „+ Waze“, und nur eine Warnung. Braucht Waze mit „Meldungen mit Maps teilen“, offen (auch im Hintergrund)",
                            "With 🔵 before the symbol and \"Waze ·\" in the name. Where Blitzer.de has the same, only its pin shows, with \"+ Waze\", and one warning. Needs Waze with Share alerts with Maps, open (the background is enough)"), waze));
            waze.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
                WazeAlerts.setEnabled(this, checked);
                if (checked) WazeAlerts.setOnMap(this, true);
            });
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
        blitzerPageRow(body, PAGE_BLITZER_MAP, BlitzerDe.t("Arten, Symbole, ab welchem Zoom, alte Meldungen, Sperrungen als Linie, Waze, OpenStreetMap",
                "Kinds, symbols, from which zoom, old reports, closures as lines, Waze, OpenStreetMap"));
        blitzerPageRow(body, PAGE_BLITZER_WARN, BlitzerDe.t("Wovor, nur bei zu schnellem Fahren, zweite Warnung, Lautstärke, Rand blinken, Hintergrund, stumm, Länder",
                "About what, only when speeding, second warning, volume, flashing edges, background, mute, countries"));
        blitzerPageRow(body, PAGE_BLITZER_DRIVE, BlitzerDe.t("Position, Größe, Vorschau bis 5 km, letzte Meter in Farbe, Route einfärben, Rand leuchtet",
                "Position, size, preview up to 5 km, last metres in colour, route colour, glowing edges"));
        blitzerPageRow(body, PAGE_BLITZER_ROUTE, BlitzerDe.t("Liste der Route, Alternativrouten, feste Blitzer umfahren", "The route's list, alternative routes, fixed cameras too"));
        blitzerPageRow(body, PAGE_BLITZER_OFFLINE, BlitzerDe.offlineStatus(this));
        blitzerPageRow(body, PAGE_BLITZER_MORE, BlitzerDe.t("Live-Abgleich, Neuladen, Datensparen, Sprache, melden, Statistik, Protokoll",
                "Live comparing, reloading, data saver, language, report, statistics, log"));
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
        if (Shapes.wazeAlertsPatched()) {
            Switch waze = new Switch(this);
            waze.setChecked(WazeAlerts.enabled(this) && WazeAlerts.onMap(this));
            body.addView(toggleRow(BlitzerDe.t("Waze-Meldungen dazu, blau markiert 🔵", "Waze's alerts besides, marked blue 🔵"),
                    BlitzerDe.t("Mit 🔵 vor dem Symbol und „Waze ·“ im Namen. Meldet Blitzer.de dasselbe, gibt es nur den Blitzer.de-Pin, mit „+ Waze“, und nur eine Warnung. Braucht Waze mit „Meldungen mit Maps teilen“, offen (auch im Hintergrund)",
                            "With 🔵 before the symbol and \"Waze ·\" in the name. Where Blitzer.de has the same, only its pin shows, with \"+ Waze\", and one warning. Needs Waze with Share alerts with Maps, open (the background is enough)"), waze));
            waze.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
                WazeAlerts.setEnabled(this, checked);
                if (checked) WazeAlerts.setOnMap(this, true);
            });
        }
        blitzerSwitch(body, BlitzerDe.KEY_ONLY, BlitzerDe.t("Keine Blitzer aus OpenStreetMap", "No cameras from OpenStreetMap"),
                BlitzerDe.t("Nur die Blitzer von Blitzer.de, solange Blitzer.de an ist (Waze-Meldungen: der Schalter darunter)",
                        "Only Blitzer.de's cameras while Blitzer.de is on (Waze's alerts: the switch below)"));
        blitzerSwitch(body, BlitzerDe.KEY_MERGE, BlitzerDe.t("Doppelte Blitzer zusammenführen", "Merge duplicate cameras"),
                BlitzerDe.t("Ein OpenStreetMap-Blitzer an derselben Stelle wie einer von Blitzer.de erscheint und warnt nur einmal",
                        "An OpenStreetMap camera at the same spot as a Blitzer.de one shows and warns only once"));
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
                            : BlitzerDe.t("Maps neu patchen (Blitzer.de cameras)", "patch Maps again (Blitzer.de cameras)"))));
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
                    android.util.Log.w("UA", "customization status", t);
                }
                h.postDelayed(this, 1000L);
            }
        }, 1000L);
    }

    /** SpeedAlerts' choices, in order. */
    private static final String[] CHIME_LABELS = {"Off", "Past the speed limit", "When the speedometer turns red", "10 mph or 20 km/h over the limit"};
    private static final String[] IDLE_LABELS = {"Off", "After 15 seconds", "After 30 seconds", "After 1 minute", "After 2 minutes"};
    private static final String[] LOW_FPS_LABELS = {"Off", "While navigating", "Everywhere"};

    private static String idleSummary(int seconds) {
        for (int i = 0; i < PowerSaving.IDLE_CHOICES.length; i++) {
            if (PowerSaving.IDLE_CHOICES[i] == seconds) return IDLE_LABELS[i];
        }
        return seconds > 0 ? "After " + seconds + " seconds" : "Off";
    }

    private static final String[] WAKE_LABELS = {"Off", "Back after 30 seconds", "Back after 1 minute", "Back after 2 minutes", "Back after 5 minutes"};

    private static String wakeSummary(int seconds) {
        for (int i = 1; i < PowerSaving.WAKE_CHOICES.length; i++) {
            if (PowerSaving.WAKE_CHOICES[i] == seconds) return PowerSaving.WAKE_METERS + " m before a turn, " + WAKE_LABELS[i].toLowerCase(java.util.Locale.ROOT);
        }
        return seconds > 0 ? PowerSaving.WAKE_METERS + " m before a turn, back after " + seconds + " seconds" : "Off";
    }

    private static String lowFpsSummary(int mode) {
        if (mode <= 0 || mode >= LOW_FPS_LABELS.length) return "Off";
        return LOW_FPS_LABELS[mode] + ": 15 fps and 30 Hz, as on the power saving screen";
    }

    /** Power Saving Options: Power saving mode itself, then the options around it. */
    private void buildPowerPage(LinearLayout body) {
        Switch power = new Switch(this);
        power.setChecked(PowerSaving.allPhones(this));
        body.addView(toggleRow("Power saving mode", "Enables the power saving mode from pixels for all devices", power));
        power.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            PowerSaving.setAllPhones(this, on);
            // Maps asks whether to offer the feature when it starts
            restartSoon(b);
        });

        Switch unlocked = new Switch(this);
        unlocked.setChecked(PowerSaving.unlocked(this));
        body.addView(toggleRow("Open without locking", "A button in navigation opens the power saving screen", unlocked));
        // no restart: the navigation ticker adds and removes the button live
        unlocked.setOnCheckedChangeListener((CompoundButton b, boolean on) -> PowerSaving.setUnlocked(this, on));

        LinearLayout idleRow = rowBase("Auto-switch when idle", idleSummary(PowerSaving.idleSeconds(this)));
        TextView idleSub = (TextView) ((LinearLayout) idleRow.getChildAt(0)).getChildAt(1);
        idleRow.setOnClickListener(v -> {
            int current = 0;
            for (int i = 0; i < PowerSaving.IDLE_CHOICES.length; i++) {
                if (PowerSaving.IDLE_CHOICES[i] == PowerSaving.idleSeconds(this)) current = i;
            }
            choose("Auto-switch when idle", IDLE_LABELS, current, which -> {
                // read on every navigation tick, so no restart
                PowerSaving.setIdleSeconds(this, PowerSaving.IDLE_CHOICES[which]);
                idleSub.setText(IDLE_LABELS[which]);
            });
        });
        body.addView(idleRow);

        LinearLayout wakeRow = rowBase("Normal screen near turns", wakeSummary(PowerSaving.wakeSeconds(this)));
        TextView wakeSub = (TextView) ((LinearLayout) wakeRow.getChildAt(0)).getChildAt(1);
        wakeRow.setOnClickListener(v -> {
            int current = 0;
            for (int i = 0; i < PowerSaving.WAKE_CHOICES.length; i++) {
                if (PowerSaving.WAKE_CHOICES[i] == PowerSaving.wakeSeconds(this)) current = i;
            }
            choose("Normal screen near turns", WAKE_LABELS, current, which -> {
                // read for every navigation update, so no restart
                PowerSaving.setWakeSeconds(this, PowerSaving.WAKE_CHOICES[which]);
                wakeSub.setText(wakeSummary(PowerSaving.WAKE_CHOICES[which]));
            });
        });
        body.addView(wakeRow);

        Switch speedo = new Switch(this);
        speedo.setChecked(PowerSaving.speedometer(this));
        body.addView(toggleRow("Speedometer", "Your speed and the speed limit on the power saving screen", speedo));
        // read each time the power saving screen opens, so no restart
        speedo.setOnCheckedChangeListener((CompoundButton b, boolean on) -> PowerSaving.setSpeedometer(this, on));

        LinearLayout fpsRow = rowBase("Lower frame rate", lowFpsSummary(PowerSaving.lowFps(this)));
        fpsRow.setOnClickListener(v -> choose("Lower frame rate", LOW_FPS_LABELS, PowerSaving.lowFps(this), which -> {
            if (which == PowerSaving.lowFps(this)) return;
            PowerSaving.setLowFps(this, which);
            // the window's rate is set when Maps starts
            restartSoon(v);
        }));
        body.addView(fpsRow);

        LinearLayout themeRow = rowBase("Power saving theme", themeSummary(PowerSaving.theme(this)));
        themeRow.setOnClickListener(v -> choose("Power saving theme", THEME_LABELS, PowerSaving.theme(this), which -> {
            if (which == PowerSaving.theme(this)) return;
            PowerSaving.setTheme(this, which);
            // the map picks its style when it is built
            restartSoon(v);
        }));
        body.addView(themeRow);
    }

    private static final String[] THEME_LABELS = {"Off", "While navigating", "Everywhere"};

    private static String themeSummary(int mode) {
        if (mode == PowerSaving.THEME_NAV) return "While navigating: the power saving screen's black map";
        if (mode == PowerSaving.THEME_ALL) return "Everywhere: the power saving screen's black map, roads only, no place names";
        return "Off";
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
                .setNegativeButton("Cancel", null)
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
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Single-choice list whose unavailable entries (a location source that cannot answer) are
     *  greyed out and unselectable. */
    private static final class ChoiceAdapter extends android.widget.ArrayAdapter<String> {
        private final boolean[] available; private final int on, off;
        ChoiceAdapter(android.content.Context c, String[] items, boolean[] available, int on, int off) {
            super(c, android.R.layout.simple_list_item_single_choice, items);
            this.available = available; this.on = on; this.off = off;
        }
        @Override public boolean isEnabled(int position) { return available[position]; }
        @Override public boolean areAllItemsEnabled() {
            for (boolean a : available) if (!a) return false;
            return true;
        }
        @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
            View row = super.getView(position, convertView, parent);
            boolean enabled = isEnabled(position);
            row.setEnabled(enabled);
            if (row instanceof TextView) ((TextView) row).setTextColor(enabled ? on : off);
            return row;
        }
    }

    private void restartSoon(View v) {
        Toast.makeText(this, "Restarting Maps to apply", Toast.LENGTH_SHORT).show();
        v.postDelayed(() -> Shapes.restart(this), 600);
    }

    /** [title 16 sp / summary 14 sp] -- the Settings row, text only. */
    private String playingMediaSummary(boolean declared) {
        if (!declared) return "Not on a root mount install";
        return PlayingMedia.allowed(this) ? "On" : "Needs notification access";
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

    /**
     * The account sheet's "Customization" row: opens this screen and leaves the sheet open
     * behind it (when Keep account sheet open is applied; otherwise the flag is unread).
     * The row builder hands over its Activity, because the sheet calls row listeners with
     * a null View.
     */
    public static final class Open implements View.OnClickListener {
        private final android.content.Context context;

        public Open(android.content.Context context) { this.context = context; }

        @Override
        public void onClick(View v) {
            Shapes.SKIP_DISMISS = true;
            context.startActivity(Screens.intent(context, CustomizationActivity.class));
        }
    }

    /** The Power Saving Options row on the account sheet: this screen's power page, the sheet left open behind it. */
    public static final class OpenPower implements View.OnClickListener {
        private final android.content.Context context;

        public OpenPower(android.content.Context context) { this.context = context; }

        @Override
        public void onClick(View v) {
            Shapes.SKIP_DISMISS = true;
            context.startActivity(Screens.intent(context, CustomizationActivity.class).putExtra(EXTRA_PAGE, PAGE_POWER));
        }
    }

    /** The Waze & external data source row on the account sheet: this screen's Waze page, the sheet left open behind it. */
    /** The Blitzer.de row on the account sheet: this screen's Blitzer.de page, the sheet left open behind it. */
    public static final class OpenBlitzer implements View.OnClickListener {
        private final android.content.Context context;

        public OpenBlitzer(android.content.Context context) { this.context = context; }

        @Override
        public void onClick(View v) {
            Shapes.SKIP_DISMISS = true;
            context.startActivity(Screens.intent(context, CustomizationActivity.class).putExtra(EXTRA_PAGE, PAGE_BLITZER));
        }
    }

    public static final class OpenWaze implements View.OnClickListener {
        private final android.content.Context context;

        public OpenWaze(android.content.Context context) { this.context = context; }

        @Override
        public void onClick(View v) {
            Shapes.SKIP_DISMISS = true;
            context.startActivity(Screens.intent(context, CustomizationActivity.class).putExtra(EXTRA_PAGE, PAGE_WAZE));
        }
    }

    /**
     * The Power Saving Options row's icon: Android's battery saver, a battery outline with a
     * plus, cut out of Maps' own solid battery (gs_battery_full_fill1) so it is tinted like the
     * sheet's other icons, in every theme.
     */
    public static android.graphics.drawable.Drawable powerRowIcon(android.graphics.drawable.Drawable battery) {
        return battery == null ? null : new BatterySaverIcon(battery);
    }

    /** [battery] seen through a stencil on Maps' 24 x 24 icon grid: its walls, and a plus inside. */
    static final class BatterySaverIcon extends android.graphics.drawable.DrawableWrapper {
        private final android.graphics.Path stencil = new android.graphics.Path(), scaled = new android.graphics.Path();
        private final android.graphics.Matrix matrix = new android.graphics.Matrix();

        BatterySaverIcon(android.graphics.drawable.Drawable battery) {
            super(battery);
            stencil.setFillType(android.graphics.Path.FillType.EVEN_ODD);
            stencil.addRect(-1, -1, 25, 25, android.graphics.Path.Direction.CW);
            // The battery's inside, as Maps' empty battery (gs_battery_0_bar) has it ...
            stencil.addRect(9, 6, 15, 20, android.graphics.Path.Direction.CW);
            // ... with a plus in its middle, clear of the walls.
            float cx = 12, cy = 13, a = 2.2f, t = 0.9f;
            stencil.moveTo(cx - t, cy - a);
            stencil.lineTo(cx + t, cy - a);
            stencil.lineTo(cx + t, cy - t);
            stencil.lineTo(cx + a, cy - t);
            stencil.lineTo(cx + a, cy + t);
            stencil.lineTo(cx + t, cy + t);
            stencil.lineTo(cx + t, cy + a);
            stencil.lineTo(cx - t, cy + a);
            stencil.lineTo(cx - t, cy + t);
            stencil.lineTo(cx - a, cy + t);
            stencil.lineTo(cx - a, cy - t);
            stencil.lineTo(cx - t, cy - t);
            stencil.close();
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            if (b.isEmpty()) return;
            matrix.setScale(b.width() / 24f, b.height() / 24f);
            matrix.postTranslate(b.left, b.top);
            stencil.transform(matrix, scaled);
            int saved = c.save();
            c.clipPath(scaled);
            super.draw(c);
            c.restoreToCount(saved);
        }
    }
}
