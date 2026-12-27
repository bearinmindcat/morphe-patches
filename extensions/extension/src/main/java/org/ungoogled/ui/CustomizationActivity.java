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
    static final String PAGE_POWER = "power", PAGE_WAZE = "waze", PAGE_UI = "ui", PAGE_HIDE = "hide", PAGE_MISC = "misc";

    private static String title(String page) {
        if (PAGE_POWER.equals(page)) return "Power Saving Options";
        if (PAGE_WAZE.equals(page)) return "Waze & external data source";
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
                Shapes.hideReviewsPatched(), "Reviews",
                Shapes.screenshotSharePatched(), "Screenshot sharing"));
        section(body, PAGE_MISC, names(
                Shapes.navZoomPatched(), "Zoom controls in navigation",
                Shapes.betterOfflinePatched(), "Better offline maps",
                Shapes.locationSourcePatched(), "Location source",
                Shapes.mapRegionPatched(), "Map region",
                Shapes.proxyPatched(), "Proxy",
                Shapes.playingMediaPatched(), "Follow playing media",
                Shapes.anyMediaPatched(), "Media apps in navigation",
                Shapes.navVoiceFocusPatched(), "Don't duck media for voice guidance",
                Shapes.mediaSwipePatched(), "Swipe to switch media app",
                Shapes.whatsAppButtonPatched(), "WhatsApp button",
                Shapes.localityPatched(), "Current locality",
                Shapes.homeChipPatched(), "Home chip",
                Shapes.youTabOpensSavedPatched(), "You tab opens Local saved"));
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

            Switch navHz = new Switch(this);
            navHz.setChecked(Shapes.highRefreshNavEnabled(this));
            body.addView(toggleRow("60 Hz while navigating", "A lower-battery middle ground than power saving mode", navHz));
            navHz.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setHighRefreshNavEnabled(this, on);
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

            Switch contribute = new Switch(this);
            contribute.setChecked(Shapes.hideContributeEnabled(this));
            body.addView(toggleRow("Hide Contribute tab", "Keeps Explore and You", contribute));
            contribute.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
                Shapes.setHideContributeEnabled(this, on);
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

        if (Shapes.hideReviewsPatched()) {
            Switch reviews = new Switch(this);
            reviews.setChecked(Shapes.hideReviewsEnabled(this));
            body.addView(toggleRow("Hide reviews", "Removes the Reviews tab and review quotes from place sheets", reviews));
            // read each time a place sheet opens, so no restart
            reviews.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setHideReviewsEnabled(this, on));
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
            // Google's or original microG; microG-RE is app.morphe.android.gms or app.revanced.android.gms,
            // whichever is installed (issue #76, #324).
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

        if (Shapes.navVoiceFocusPatched()) {
            Switch noDuck = new Switch(this);
            noDuck.setChecked(Shapes.navVoiceNoDuckEnabled(this));
            body.addView(toggleRow("Don't duck media for voice guidance", "Music keeps its volume while Maps speaks; off is Maps' own behavior", noDuck));
            // read right before each spoken prompt, so no restart
            noDuck.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setNavVoiceNoDuckEnabled(this, on));
        }

        if (Shapes.mediaSwipePatched()) {
            Switch swipe = new Switch(this);
            swipe.setChecked(Shapes.mediaSwipeEnabled(this));
            body.addView(toggleRow("Swipe to switch media app", "Swipe left/right on the media controls to switch apps", swipe));
            // read on each touch, so no restart
            swipe.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setMediaSwipeEnabled(this, on));
        }

        if (Shapes.whatsAppButtonPatched()) {
            Switch whatsapp = new Switch(this);
            whatsapp.setChecked(Shapes.whatsAppButtonEnabled(this));
            body.addView(toggleRow("WhatsApp button", "Call button on a business's place sheet gets a WhatsApp sibling, shown only if it is installed", whatsapp));
            // read each time a place sheet opens, so no restart
            whatsapp.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setWhatsAppButtonEnabled(this, on));
        }

        if (Shapes.localityPatched()) {
            Switch locality = new Switch(this);
            locality.setChecked(Locality.enabled(this));
            body.addView(toggleRow("Current locality", "City, county & state near the speedometer while navigating, from GPS", locality));
            // the navigation ticker starts or stops it live, so no restart
            locality.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Locality.setEnabled(this, on));
        }

        if (Shapes.homeChipPatched()) {
            Switch homeChip = new Switch(this);
            homeChip.setChecked(Shapes.homeChipEnabled(this));
            body.addView(toggleRow("Home chip", "\"Home\" / \"Work\" under the search bar, for Local saved's Home and Work", homeChip));
            // read when the home screen next resumes, so no restart
            homeChip.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setHomeChipEnabled(this, on));
        }

        if (Shapes.youTabOpensSavedPatched()) {
            Switch youTab = new Switch(this);
            youTab.setChecked(Shapes.youTabOpensSavedEnabled(this));
            body.addView(toggleRow("You tab opens Local saved", "Signed out, the You tab only asks to sign in", youTab));
            // read live by the hook itself, so no restart
            youTab.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setYouTabOpensSavedEnabled(this, on));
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
        if (Shapes.driveWithWazePatched()) {
            Switch drive = new Switch(this);
            drive.setChecked(Shapes.driveWithWazeEnabled(this));
            body.addView(toggleRow("Drive with Waze", "A Drive with Waze action next to Directions on a place sheet, "
                    + "shown only when Waze is installed", drive));
            // read every time a place sheet opens, so no restart
            drive.setOnCheckedChangeListener((CompoundButton b, boolean on) -> Shapes.setDriveWithWazeEnabled(this, on));
        }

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
        return out;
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

        Switch traffic = new Switch(this);
        traffic.setChecked(PowerSaving.keepTraffic(this));
        body.addView(toggleRow("Keep traffic", "The power saving screen's map stays normal, with live traffic and place names, instead of turning black", traffic));
        // the map picks its style when it is built
        traffic.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            PowerSaving.setKeepTraffic(this, on);
            restartSoon(b);
        });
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
