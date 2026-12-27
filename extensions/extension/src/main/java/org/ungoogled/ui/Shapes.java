package org.ungoogled.ui;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.widget.TextView;

/**
 * Runtime half of the Ungoogled Maps UI patches, merged into Maps as a patch
 * extension. Ported from the ungoogled-maps build tooling's classes11.dex.
 *
 * "Rectangle shapes" uses two mechanisms, both keyed off one preference:
 *
 * 1. Resources. The patch ships a sharp-cornered copy of every corner-bearing
 *    XML resource under the -mnc9999 qualifier. When the toggle is on, every
 *    Activity's base Context is replaced with one whose override Configuration
 *    sets mnc=9999 (the patch hooks the app's common Activity base class), so
 *    XML shapes and styles resolve to the sharp variants. Nothing else in the
 *    app reads mnc. 9999 because Morphe reserves mobile codes 1000..9999 for
 *    configurations that patches add.
 *
 * 2. Code. Most of Maps' UI is built by its own Java view DSL, which computes
 *    corner radii from dp literals in code and hands them straight to the
 *    framework (GradientDrawable.setCornerRadius, Path.addRoundRect,
 *    Canvas.drawRoundRect, Outline.setRoundRect, OvalShape, ...). Resources
 *    never see those, so the patch rewrites every such call site into the
 *    static shims below (same registers, invoke-virtual -> invoke-static with
 *    the receiver as first argument). They clamp the radius to RADIUS_DP --
 *    and turn circles and ovals into small-radius rectangles -- while the
 *    toggle is on, and pass through untouched otherwise. The shims have no
 *    Context, so the toggle state is cached in RECT by wrap(), which runs
 *    before any Activity inflates anything.
 *
 * "Black theme" rides the same two rails: mcc=9999 (independent of mnc)
 * selects the -mcc9999[-night] colour variants, and color() -- reached from
 * Maps' literal-colour leaves and from the setColor-family shims below --
 * maps dark neutral greys to black.
 *
 * Every feature flag is also gated on a "patched" marker: a method returning
 * false that the corresponding patch rewrites to return true. Only included
 * patches can ever turn on (the shared shims serve both Rectangle shapes and
 * Black theme, so a build with one must never behave like the other), and
 * the Customization screen shows a toggle only for patches that are present.
 * Once present, a feature is on unless the user turns it off there.
 *
 * Takes effect on the next Activity creation, so the toggles restart the app.
 */
public final class Shapes {
    public static final String PREFS = "ungoogled_ui";
    public static final String KEY_RECT = "rect_shapes";
    public static final String KEY_BLACK = "black_theme";
    public static final String KEY_HIDE_ADS = "hide_ads";
    private static final int MNC_RECT = 9999;
    private static final int MCC_BLACK = 9999;
    public static final float RADIUS_DP = 8f;

    // ---- which patches are present ------------------------------------------
    // Each returns false here and is rewritten to return true by its patch.

    public static boolean rectShapesPatched() { return false; }
    public static boolean blackThemePatched() { return false; }
    public static boolean navZoomPatched() { return false; }
    public static boolean hideAdsPatched() { return false; }
    public static boolean hideExplorePatched() { return false; }
    public static boolean hideTabsPatched() { return false; }
    public static boolean locationSourcePatched() { return false; }
    public static boolean proxyPatched() { return false; }
    public static boolean betterOfflinePatched() { return false; }
    public static boolean powerSavingPatched() { return false; }
    public static boolean hideDirectoryPatched() { return false; }
    public static boolean hideAiPatched() { return false; }
    public static boolean whatsAppButtonPatched() { return false; }
    public static boolean driveWithWazePatched() { return false; }
    public static boolean hideReviewsPatched() { return false; }
    public static boolean screenshotSharePatched() { return false; }
    public static boolean highRefreshPatched() { return false; }
    public static boolean timelinePatched() { return false; }
    public static boolean speedingChimePatched() { return false; }
    public static boolean speedCamerasPatched() { return false; }
    public static boolean flockCamerasPatched() { return false; }
    public static boolean flockAvoidPatched() { return false; }
    public static boolean wazeAlertsPatched() { return false; }
    public static boolean playingMediaPatched() { return false; }
    public static boolean anyMediaPatched() { return false; }
    public static boolean lightMapPatched() { return false; }
    public static boolean mapRegionPatched() { return false; }
    /** Offline saved places, saving to the phone (not microG Maps', which saves to the account). */
    public static boolean localSavedPatched() { return false; }
    /** Issue #228: the "You" tab opens Local saved instead of Maps' sign-in dialog. */
    public static boolean youTabOpensSavedPatched() { return false; }
    /** Add microG support: microG Maps, which signs in through microG. */
    public static boolean microgPatched() { return false; }
    /** Don't duck media for voice guidance: navigation's spoken prompts request no audio focus. */
    public static boolean navVoiceFocusPatched() { return false; }
    /** Swipe to switch media app: a horizontal swipe on navigation's media controls. */
    public static boolean mediaSwipePatched() { return false; }
    public static boolean localityPatched() { return false; }

    /**
     * Change package name: in place of the app's package name where Maps looks itself up in its
     * table of Google's own builds (Location sharing's client number, keyed by package). A new
     * package name is not in it, the lookup came back empty, and opening Location sharing crashed
     * Maps (issue #30). To that table the app is stock Maps, unless it is one of the builds the
     * table names: a custom name merely starting like Google's (com.google.android.apps.maps.morphe)
     * is not in it either (issue #194).
     */
    public static String mapsPackage(String actual) {
        if (actual == null) return "com.google.android.apps.maps";
        switch (actual) {
            case "com.google.android.apps.gmm":            // the table's keys: Google's internal builds
            case "com.google.android.apps.gmm.dev":
            case "com.google.android.apps.gmm.fishfood":
            case "com.google.android.apps.gmm.qp":
                return actual;
            default:
                return "com.google.android.apps.maps";
        }
    }
    /** Location provider toggle's option: rewritten to return true when it defaults to Play services. */
    public static boolean playLocationByDefault() { return false; }

    /** Cached toggle state; refreshed by wrap() at every Activity attach. */
    public static volatile boolean RECT = rectShapesPatched();
    public static volatile boolean BLACK = blackThemePatched();
    /** Read from patched Maps code as plain static fields. */
    public static volatile boolean HIDE_ADS = hideAdsPatched();
    public static volatile boolean HIDE_EXPLORE = hideExplorePatched();
    public static volatile boolean HIDE_TABS = hideTabsPatched();
    /** Off by default, unlike HIDE_TABS: issue #316's narrower option. */
    public static volatile boolean HIDE_CONTRIBUTE = false;
    public static volatile boolean HIDE_DIRECTORY = hideDirectoryPatched();
    public static volatile boolean HIDE_AI = hideAiPatched();
    public static volatile boolean WHATSAPP_BUTTON = whatsAppButtonPatched();
    public static volatile boolean DRIVE_WITH_WAZE = driveWithWazePatched();
    public static volatile boolean HIDE_REVIEWS = hideReviewsPatched();
    public static volatile boolean HIDE_SCREENSHOT_SHARE = screenshotSharePatched();
    /** Off by default, unlike the others: it costs battery. */
    public static volatile boolean HIGH_REFRESH = false;
    /** Issue #318: with 120 Hz on, no faster than 60 Hz while navigating. Off by default. */
    public static volatile boolean HIGH_REFRESH_NAV = false;
    public static volatile boolean BETTER_OFFLINE = betterOfflinePatched();
    /** When the speeding chime sounds, one of SpeedAlerts' choices. */
    public static volatile int SPEEDING_CHIME = speedingChimePatched() ? SpeedAlerts.RED : SpeedAlerts.OFF;
    /** Off by default, unlike most of the others: keeps Maps' own stock ducking/pausing behaviour. */
    public static volatile boolean NAV_VOICE_NO_DUCK = false;
    public static volatile boolean MEDIA_SWIPE = mediaSwipePatched();

    /** Set right before an account-sheet row opens something of ours, so the sheet's tap
     *  dispatcher returns NO_DISMISS once instead of closing the sheet behind it. */
    public static volatile boolean SKIP_DISMISS;

    /** The OneGoogle account-menu shower -- stashed every time the menu is shown -- and the
     *  "reopen the menu when this page closes" flag set by the account sheet's Settings row.
     *  The Settings pages' onDestroy reports to fragmentDestroyed(); when the page goes away, the
     *  menu comes back. */
    public static volatile Object MENU;
    public static volatile boolean REOPEN_MENU;

    /** The shower's show method; set at patch time by Keep account sheet open. */
    static String menuShowMethod() { return ""; }

    public static void fragmentDestroyed(Object fragment) {
        if (!REOPEN_MENU || fragment == null) return;
        REOPEN_MENU = false;
        reopenAccountMenu();
    }

    public static void reopenAccountMenu() {
        final Object menu = MENU;
        if (menu == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new ReopenMenu(menu), 250);
    }

    static final class ReopenMenu implements Runnable {
        private final Object menu;
        ReopenMenu(Object menu) { this.menu = menu; }
        @Override public void run() {
            try { menu.getClass().getMethod(menuShowMethod()).invoke(menu); } catch (Throwable ignored) {}
        }
    }

    private static float radiusPx = -1f;

    private Shapes() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return rectShapesPatched() && prefs(c).getBoolean(KEY_RECT, true);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_RECT, on).commit();
        RECT = on && rectShapesPatched();
    }

    public static boolean blackEnabled(Context c) {
        return blackThemePatched() && prefs(c).getBoolean(KEY_BLACK, true);
    }

    public static boolean hideAdsEnabled(Context c) {
        return hideAdsPatched() && prefs(c).getBoolean(KEY_HIDE_ADS, true);
    }

    public static void setHideAdsEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_ADS, on).commit();
        HIDE_ADS = on && hideAdsPatched();
    }

    /**
     * Called first thing when any of the app's processes starts (the Application's
     * attachBaseContext), before its content providers, services or Activities exist.
     * Settings that must cover a whole process go here, not in wrap(): a process
     * started for a background job never creates an Activity, and a network stack
     * set up before the proxy properties exist would bypass the proxy for the rest
     * of the process's life.
     */
    public static void processStart(Context c) {
        try {
            if (microgPatched()) MicroG.processStart(c);
            AppLanguage.processStart(c);
            refreshLightMap(c);
            refreshMapRegion(c);
            dropStaleTiles(c);
            refreshPlayLocation(c);
            applyProxy(c);
        } catch (Throwable ignored) {}
    }

    // ---- Hide explore sheet / Hide bottom tabs ------------------------------
    // Read by the home screen when it is built, so a change needs a restart.

    public static final String KEY_HIDE_EXPLORE = "hide_explore";
    public static final String KEY_HIDE_TABS = "hide_tabs";

    public static boolean hideExploreEnabled(Context c) {
        return hideExplorePatched() && prefs(c).getBoolean(KEY_HIDE_EXPLORE, true);
    }

    public static void setHideExploreEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_EXPLORE, on).commit();
        HIDE_EXPLORE = on && hideExplorePatched();
    }

    public static boolean hideTabsEnabled(Context c) {
        // Shown by default in microG Maps: the You and Contribute tabs hold the account's
        // saved lists and contributions.
        return hideTabsPatched() && prefs(c).getBoolean(KEY_HIDE_TABS, !microgPatched());
    }

    public static void setHideTabsEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_TABS, on).commit();
        HIDE_TABS = on && hideTabsPatched();
    }

    // Hide only the Contribute tab (issue #316), keeping Explore and You: a narrower option
    // next to "Hide bottom tabs" above, gated on the same patch.
    public static final String KEY_HIDE_CONTRIBUTE = "hide_contribute_tab";

    public static boolean hideContributeEnabled(Context c) {
        return hideTabsPatched() && prefs(c).getBoolean(KEY_HIDE_CONTRIBUTE, false);
    }

    public static void setHideContributeEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_CONTRIBUTE, on).commit();
        HIDE_CONTRIBUTE = on && hideTabsPatched();
    }

    /**
     * Hides the Explore/Contribute/You strip's Contribute tab alone (issue #316), leaving the
     * others shown. The strip's root view (the same one "Hide bottom tabs" hides wholesale) is
     * NOT a flat row of three tabs -- it is a single FrameLayout wrapping one unnamed ViewGroup,
     * which in turn holds the three tab buttons as its own children
     * (*_tab_strip_button, each self-labeled via its OWN contentDescription: "Explore" / "You" /
     * "Contribute"). So the match has to be the most specific (innermost) view that is itself
     * labeled, not the first ancestor whose subtree merely contains the label somewhere --
     * hiding an ancestor took the whole strip with it (found on-device, issue #316 round 2). The
     * label is read from Maps' own string so it matches whatever language the tab is showing.
     *
     * A single setVisibility(GONE) right here does not stick: Material's BottomNavigationMenuView
     * rebuilds its item views (tearing down and recreating the tab buttons) on its own, after this
     * hook runs, same class of problem as the nav zoom override and the Black theme popups
     * elsewhere in this file ("re-binds faster than a one-time sweep can hold"). So this re-asserts
     * GONE on every global layout of the strip for as long as HIDE_CONTRIBUTE stays on, instead of
     * hiding once.
     */
    public static void hideContributeTab(View root, int labelRes) {
        if (root == null) return;
        try {
            final String label = root.getContext().getString(labelRes);
            final View strip = root;
            strip.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    try {
                        if (!HIDE_CONTRIBUTE) return;
                        View tab = findLabeled(strip, label);
                        if (tab != null && tab.getVisibility() != View.GONE) tab.setVisibility(View.GONE);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    private static View findLabeled(View v, String label) {
        CharSequence cd = v.getContentDescription();
        if (cd != null && label.contentEquals(cd)) return v;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && label.contentEquals(t)) return v;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findLabeled(g.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    // ---- Hide suggestions (the directory carousel) ---------------------------
    // The row of businesses at an address, on its place sheet. Read every time a
    // place sheet is bound, so a change needs no restart.

    public static final String KEY_HIDE_DIRECTORY = "hide_directory";

    public static boolean hideDirectoryEnabled(Context c) {
        return hideDirectoryPatched() && prefs(c).getBoolean(KEY_HIDE_DIRECTORY, true);
    }

    public static void setHideDirectoryEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_DIRECTORY, on).commit();
        HIDE_DIRECTORY = on && hideDirectoryPatched();
    }

    // ---- Hide AI ---------------------------------------------------------------
    // Gemini's "Know before you go" card on place sheets and the review summary
    // ("Summarized with Gemini") on the Reviews tab. Read every time a place sheet
    // is bound, so a change needs no restart.

    public static final String KEY_HIDE_AI = "hide_ai";

    public static boolean hideAiEnabled(Context c) {
        return hideAiPatched() && prefs(c).getBoolean(KEY_HIDE_AI, true);
    }

    public static void setHideAiEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_AI, on).commit();
        HIDE_AI = on && hideAiPatched();
    }

    // ---- WhatsApp button ---------------------------------------------------------
    // A WhatsApp action next to Call on a business's place sheet (issue #300), shown only
    // when WhatsApp or WhatsApp Business is installed. On by default. Read every time a
    // place sheet is bound, so a change needs no restart.

    public static final String KEY_WHATSAPP_BUTTON = "whatsapp_button";

    public static boolean whatsAppButtonEnabled(Context c) {
        return whatsAppButtonPatched() && prefs(c).getBoolean(KEY_WHATSAPP_BUTTON, true);
    }

    public static void setWhatsAppButtonEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_WHATSAPP_BUTTON, on).commit();
        WHATSAPP_BUTTON = on && whatsAppButtonPatched();
    }

    // ---- Drive with Waze --------------------------------------------------------
    // A Drive with Waze action next to Directions on a place sheet (issue #59), shown only
    // when Waze is installed. On by default. Read every time a place sheet is bound, so a
    // change needs no restart.

    public static final String KEY_DRIVE_WITH_WAZE = "drive_with_waze";

    public static boolean driveWithWazeEnabled(Context c) {
        return driveWithWazePatched() && prefs(c).getBoolean(KEY_DRIVE_WITH_WAZE, true);
    }

    public static void setDriveWithWazeEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_DRIVE_WITH_WAZE, on).commit();
        DRIVE_WITH_WAZE = on && driveWithWazePatched();
    }

    // ---- Home chip (issue #307) -------------------------------------------------
    // A small "Home" / "Work" button under the search bar, on Ungoogled Maps' own home screen,
    // for Local saved's Home and Work -- the explore screen's own shortcut row (next to
    // "Restaurants", "Hotels"...) is server-driven and stays empty signed out. Off by default:
    // unlike #252's alias card (restoring a signed-out Maps feature), nothing like it is ever
    // in stock Maps' explore screen once Home is set, so this is new, not restored, UI.

    public static boolean homeChipPatched() { return false; }
    public static volatile boolean HOME_CHIP = homeChipPatched();
    public static final String KEY_HOME_CHIP = "home_chip";

    public static boolean homeChipEnabled(Context c) {
        return homeChipPatched() && prefs(c).getBoolean(KEY_HOME_CHIP, false);
    }

    public static void setHomeChipEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HOME_CHIP, on).commit();
        HOME_CHIP = on && homeChipPatched();
    }

    // ---- You tab opens Local saved (issue #228) --------------------------------
    // Signed out, Maps' own "You" tab is just a sign-in dialog with nothing behind it (no
    // account, no content) -- this makes it open Local saved instead. On by default: unlike
    // Home chip above, this replaces a dead end, not something stock Maps already shows.

    public static volatile boolean YOU_TAB_OPENS_SAVED = youTabOpensSavedPatched();
    public static final String KEY_YOU_TAB_OPENS_SAVED = "you_tab_opens_saved";

    public static boolean youTabOpensSavedEnabled(Context c) {
        return youTabOpensSavedPatched() && prefs(c).getBoolean(KEY_YOU_TAB_OPENS_SAVED, true);
    }

    public static void setYouTabOpensSavedEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_YOU_TAB_OPENS_SAVED, on).commit();
        YOU_TAB_OPENS_SAVED = on && youTabOpensSavedPatched();
    }

    // ---- Hide reviews ----------------------------------------------------------
    // The Reviews tab and the "Related to your search" review quote on place sheets (issue
    // #302). Off by default. Read every time a place sheet is bound, so a change needs no restart.

    public static final String KEY_HIDE_REVIEWS = "hide_reviews";

    public static boolean hideReviewsEnabled(Context c) {
        return hideReviewsPatched() && prefs(c).getBoolean(KEY_HIDE_REVIEWS, false);
    }

    public static void setHideReviewsEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_REVIEWS, on).commit();
        HIDE_REVIEWS = on && hideReviewsPatched();
    }

    // ---- Hide screenshot sharing -------------------------------------------------
    // Maps' share sheet that pops up as soon as a screenshot is taken (issue #229). Read
    // when a screen starts (ScreenCapture), so a change needs no restart.

    public static final String KEY_HIDE_SCREENSHOT_SHARE = "hide_screenshot_share";

    public static boolean hideScreenshotShareEnabled(Context c) {
        return screenshotSharePatched() && prefs(c).getBoolean(KEY_HIDE_SCREENSHOT_SHARE, true);
    }

    public static void setHideScreenshotShareEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIDE_SCREENSHOT_SHARE, on).commit();
        HIDE_SCREENSHOT_SHARE = on && screenshotSharePatched();
    }

    // ---- Don't duck media for voice guidance --------------------------------------
    // Navigation's one audio-focus request point (issue #308). Off by default, so Maps'
    // own behaviour (duck or pause other audio) is unchanged unless switched on. Read
    // every time a prompt is about to play, so a change needs no restart.

    public static final String KEY_NAV_VOICE_NO_DUCK = "nav_voice_no_duck";

    public static boolean navVoiceNoDuckEnabled(Context c) {
        return navVoiceFocusPatched() && prefs(c).getBoolean(KEY_NAV_VOICE_NO_DUCK, false);
    }

    public static void setNavVoiceNoDuckEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_NAV_VOICE_NO_DUCK, on).commit();
        NAV_VOICE_NO_DUCK = on && navVoiceFocusPatched();
    }

    // ---- Swipe to switch media app -------------------------------------------------
    // A horizontal swipe on navigation's media controls card switches to the next/previous
    // app in its row of other apps, the same way tapping that row's icon would (issue #330).
    // On by default. Read by the card's touch handling, so a change needs no restart.

    public static final String KEY_MEDIA_SWIPE = "media_swipe";

    public static boolean mediaSwipeEnabled(Context c) {
        return mediaSwipePatched() && prefs(c).getBoolean(KEY_MEDIA_SWIPE, true);
    }

    public static void setMediaSwipeEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_MEDIA_SWIPE, on).commit();
        MEDIA_SWIPE = on && mediaSwipePatched();
    }

    // ---- Speeding chime ----------------------------------------------------------
    // SpeedAlerts does the work. Read on every speedometer change, so a change
    // needs no restart.

    public static final String KEY_SPEEDING_CHIME = "speeding_chime";

    public static int speedingChime(Context c) {
        return speedingChimePatched() ? prefs(c).getInt(KEY_SPEEDING_CHIME, SpeedAlerts.RED) : SpeedAlerts.OFF;
    }

    public static void setSpeedingChime(Context c, int mode) {
        prefs(c).edit().putInt(KEY_SPEEDING_CHIME, mode).commit();
        SPEEDING_CHIME = speedingChimePatched() ? mode : SpeedAlerts.OFF;
    }

    // ---- 120 refresh rate ------------------------------------------------------
    // RefreshRate does the work. Off until switched on. The window's rate is set
    // when Maps starts, so a change needs a restart.

    public static final String KEY_HIGH_REFRESH = "high_refresh";

    public static boolean highRefreshEnabled(Context c) {
        return highRefreshPatched() && prefs(c).getBoolean(KEY_HIGH_REFRESH, false);
    }

    public static void setHighRefreshEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIGH_REFRESH, on).commit();
        HIGH_REFRESH = on && highRefreshPatched();
    }

    // 60 Hz while navigating (issue #318): a middle ground between the full 120 Hz and Power
    // Saving Options' own, far lower, navigation frame rate.
    public static final String KEY_HIGH_REFRESH_NAV = "high_refresh_nav";

    public static boolean highRefreshNavEnabled(Context c) {
        return highRefreshPatched() && prefs(c).getBoolean(KEY_HIGH_REFRESH_NAV, false);
    }

    public static void setHighRefreshNavEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_HIGH_REFRESH_NAV, on).commit();
        HIGH_REFRESH_NAV = on && highRefreshPatched();
    }

    // ---- Better offline maps -------------------------------------------------
    // The offline picker's own logic is in OfflinePicker; this is only its switch.
    // Read live by the picker, so it needs no restart.

    public static final String KEY_BETTER_OFFLINE = "better_offline";

    public static boolean betterOfflineEnabled(Context c) {
        return betterOfflinePatched() && prefs(c).getBoolean(KEY_BETTER_OFFLINE, true);
    }

    public static void setBetterOfflineEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BETTER_OFFLINE, on).commit();
        BETTER_OFFLINE = on && betterOfflinePatched();
    }

    // ---- Location source -----------------------------------------------------
    //
    // Maps has two location-provider strategies and takes the first that says it
    // is available: Play services' fused provider, then Android's own
    // LocationManager. The patched fused-provider check ANDs its own answer with
    // playLocation(), and while that is false every Play services location
    // connection is pointed at a package that does not exist -- so "Android"
    // means Play services is never asked for a location at all.
    //
    // The fused provider can come from Google's Play services or from microG, in
    // either app (issue #34): Maps' location service connection is sent to the
    // chosen one's package, under the name it answers. A source that is missing,
    // disabled or (ReVanced GmsCore) has no location service is never used. Bypass
    // Play Services checks makes the availability check succeed regardless, so Maps
    // would otherwise pick the fused provider with nothing behind it and never get
    // a fix -- the blue dot greys out and routing from your location hangs.

    public static final String KEY_PLAY_LOCATION = "play_location";
    public static final String KEY_LOCATION_SOURCE = "location_source";
    public static final String SOURCE_ANDROID = "android", SOURCE_MICROG = "microg", SOURCE_GOOGLE = "google";
    static final String PLAY_SERVICES = "com.google.android.gms";
    private static final String GOOGLE_LOCATION_SERVICE = "com.google.android.location.internal.GoogleLocationManagerService.START";
    private static volatile String SOURCE = null;   // the source in use; null = not read yet

    /** The user's choice, whether or not it can be honoured right now. */
    public static String locationSource(Context c) {
        SharedPreferences p = prefs(c);
        String source = p.getString(KEY_LOCATION_SOURCE, null);
        if (SOURCE_ANDROID.equals(source) || SOURCE_MICROG.equals(source) || SOURCE_GOOGLE.equals(source)) return source;
        // Before there were three: on meant the app's own fused provider -- microG's in microG Maps.
        if (!p.getBoolean(KEY_PLAY_LOCATION, playLocationByDefault())) return SOURCE_ANDROID;
        return microgPatched() ? SOURCE_MICROG : SOURCE_GOOGLE;
    }

    public static void setLocationSource(Context c, String source) {
        prefs(c).edit().putString(KEY_LOCATION_SOURCE, source)
                .putBoolean(KEY_PLAY_LOCATION, !SOURCE_ANDROID.equals(source)).commit();
        refreshPlayLocation(c);
    }

    /** [source] can give Maps a location: Android always; Google's Play services or microG when installed and enabled. */
    public static boolean locationSourceUsable(Context c, String source) {
        if (SOURCE_MICROG.equals(source)) return MicroG.locationService(c);
        if (!SOURCE_GOOGLE.equals(source)) return true;
        try {
            return c.getPackageManager().getApplicationInfo(PLAY_SERVICES, 0).enabled;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The source Maps uses: the chosen one, or Android's own while the chosen one cannot answer. */
    public static String locationSourceInUse(Context c) {
        String source = locationSource(c);
        return locationSourceUsable(c, source) ? source : SOURCE_ANDROID;
    }

    static void refreshPlayLocation(Context c) {
        if (!locationSourcePatched()) return;
        SOURCE = locationSourceInUse(c);
    }

    private static String sourceInUse() {
        String v = SOURCE;
        if (v == null) {
            Context app = application();
            if (app == null) return SOURCE_ANDROID;   // not known yet: Android's own providers always work
            refreshPlayLocation(app);
            v = SOURCE;
        }
        return v == null ? SOURCE_ANDROID : v;
    }

    /** Called from the fused-provider availability check, possibly before any Activity exists. */
    public static boolean playLocation() {
        return !SOURCE_ANDROID.equals(sourceInUse());
    }

    /** Called where Maps' location controller picks its fused strategy: none unless the source is a fused one. */
    public static Object fusedStrategy(Object strategy) {
        return playLocation() ? strategy : null;
    }

    /**
     * Called from Maps' choice of heading source (issue #41): Play services' fused orientation only while
     * the location source is Google's Play services; Maps' own fusion of the phone's sensors otherwise.
     * With Android its requests went to the package that does not exist, so the blue dot never showed a
     * heading and the compass calibration prompt never cleared.
     */
    public static boolean playOrientation() {
        return SOURCE_GOOGLE.equals(sourceInUse());
    }

    /**
     * Called from Maps' location-settings check, the one a tap on the my-location button waits for (issue #40).
     * While the source is Android, Play services is never asked -- the check's connection goes to the package
     * that does not exist -- and after Maps had been in the background that check was never answered, so the
     * button did nothing until Maps was restarted. Answered here from Android's own location switch instead:
     * on means OPTIMIZED, off opens Android's location settings. null: ask Play services or microG as usual.
     * [results] is Maps' enum of answers, looked up by its constants' names.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object locationSettingsAnswer(Context c, Class<?> results) {
        if (!locationSourcePatched() || playLocation()) return null;
        try {
            android.location.LocationManager lm = (android.location.LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            boolean on = lm != null && lm.isLocationEnabled();
            if (!on) {
                Intent settings = new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                if (!(c instanceof android.app.Activity)) settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(settings);
            }
            return Enum.valueOf((Class) results, on ? "OPTIMIZED" : "NOT_OPTIMIZED_OR_DISABLED");
        } catch (Throwable t) {
            android.util.Log.w("UA", "location settings answer", t);
            return null;
        }
    }

    private static boolean locationService(String action) {
        return MicroG.isLocationAction(action);
    }

    /** Called with the package and service action of every Play services connection Maps opens. */
    public static String locationPackage(String pkg, String action) {
        // MicroG-RE answers the location service under its own name (MicroG.locationAction), whichever
        // vendor it is (issue #324).
        if (!MicroG.isLocationActionPrefix(action)) return pkg;
        if (!playLocation()) return "org.ungoogled.no.play.location";
        if (!locationService(action)) return pkg;
        return SOURCE_MICROG.equals(sourceInUse()) ? MicroG.packageName() : PLAY_SERVICES;
    }

    /** Called just before locationPackage: the location service's name, as the chosen source answers it. */
    public static String locationAction(String pkg, String action) {
        if (!locationService(action) || !playLocation()) return action;
        return SOURCE_MICROG.equals(sourceInUse()) ? MicroG.locationAction() : GOOGLE_LOCATION_SERVICE;
    }

    private static Context application() {
        try {
            return (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The Application, for code called from Maps without a Context of its own. */
    static Context appContext() {
        return application();
    }

    // ---- Proxy ---------------------------------------------------------------
    //
    // An HTTP proxy for all of Maps' own traffic -- point it at Orbot's HTTP port
    // (127.0.0.1:8118) to route Maps over Tor. Play services runs in its own
    // process and is not covered. Stored OsmAnd-style as three parts (on, host,
    // port), folded into one effective "host:port" setting ("" = off).
    //
    // Two stacks carry Maps' traffic, and each needs its own mechanism. Plain
    // Java HTTP calls follow the JVM proxy properties set here. Cronet -- tiles,
    // search, place data, photos -- does not keep to those (it follows the
    // system proxy and uses QUIC), so CronetProxy hands every engine the proxy
    // explicitly, with no direct fallback. Both are applied when a process
    // starts, before anything opens a connection (processStart). A change made
    // while Maps runs cannot reach engines that already exist, so the Proxy
    // screen restarts Maps whenever it leaves the setting changed.

    public static final String KEY_PROXY = "proxy";
    public static final String KEY_PROXY_ON = "proxy_on", KEY_PROXY_HOST = "proxy_host", KEY_PROXY_PORT = "proxy_port";

    /** The effective setting: "host:port", or "" when off. */
    public static String proxy(Context c) {
        return prefs(c).getString(KEY_PROXY, "");
    }

    public static boolean proxyOn(Context c) {
        return prefs(c).getBoolean(KEY_PROXY_ON, false);
    }

    public static String proxyHost(Context c) {
        return prefs(c).getString(KEY_PROXY_HOST, "");
    }

    public static int proxyPort(Context c) {
        return prefs(c).getInt(KEY_PROXY_PORT, 0);
    }

    /** Stores the parts and folds them into the effective setting. */
    public static void setProxyParts(Context c, boolean on, String host, int port) {
        host = host == null ? "" : host.trim();
        String effective = on && !host.isEmpty() && port > 0 && port < 65536 ? host + ":" + port : "";
        prefs(c).edit()
                .putBoolean(KEY_PROXY_ON, on).putString(KEY_PROXY_HOST, host).putInt(KEY_PROXY_PORT, port)
                .putString(KEY_PROXY, effective).commit();
        applyProxy(c);
    }

    private static String PROXY_PROBED = "";
    private static volatile String PROXY_EFFECTIVE = "";
    private static volatile Context PROXY_CONTEXT;

    /** The proxy in force in this process, "host:port" or "" -- read by CronetProxy, which has no Context. */
    public static String proxyEffective() {
        return PROXY_EFFECTIVE;
    }

    /**
     * host:port -> the four JVM proxy properties, which Maps' plain Java HTTP calls
     * follow, and the value CronetProxy gives every Cronet engine; empty clears them.
     */
    static void applyProxy(Context c) {
        if (!proxyPatched()) return;
        String hp = "";
        try { hp = proxy(c); } catch (Throwable ignored) {}
        try {
            Context app = c.getApplicationContext();
            PROXY_CONTEXT = app != null ? app : c;   // no application context yet at process start
            int colon = hp.lastIndexOf(':');
            if (colon <= 0 || colon == hp.length() - 1) {
                System.clearProperty("http.proxyHost"); System.clearProperty("http.proxyPort");
                System.clearProperty("https.proxyHost"); System.clearProperty("https.proxyPort");
                PROXY_EFFECTIVE = "";
                PROXY_PROBED = "";
                return;
            }
            String host = hp.substring(0, colon).trim(), port = hp.substring(colon + 1).trim();
            int p = Integer.parseInt(port);
            System.setProperty("http.proxyHost", host);   System.setProperty("http.proxyPort", port);
            System.setProperty("https.proxyHost", host);  System.setProperty("https.proxyPort", port);
            PROXY_EFFECTIVE = host + ":" + p;
            // A typo or a stopped Orbot would otherwise show only as a map that no
            // longer loads (Cronet may not go direct), or -- for the plain Java calls,
            // which fall back to a direct connection -- as nothing at all. Probe it
            // once per value and say so out loud.
            if (!hp.equals(PROXY_PROBED)) {
                PROXY_PROBED = hp;
                new Thread(new ProxyProbe(host, p, hp)).start();
            }
        } catch (Throwable ignored) {}
    }

    private static final java.util.Set<String> WARNED = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** A long Toast, once per message per process. */
    static void warnProxy(String message) {
        if (!WARNED.add(message)) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new ProxyWarn(message));
    }

    static final class ProxyProbe implements Runnable {
        private final String host; private final int port; private final String hp;
        ProxyProbe(String host, int port, String hp) {
            this.host = host; this.port = port; this.hp = hp;
        }
        @Override public void run() {
            boolean ok = false;
            java.net.Socket s = null;
            try {
                s = new java.net.Socket();
                s.connect(new java.net.InetSocketAddress(host, port), 2500);
                ok = true;
            } catch (Throwable ignored) {
            } finally {
                try { if (s != null) s.close(); } catch (Throwable ignored) {}
            }
            if (!ok) warnProxy("Proxy " + hp + " is unreachable");
        }
    }

    static final class ProxyWarn implements Runnable {
        private final String message;
        ProxyWarn(String message) { this.message = message; }
        @Override public void run() {
            try {
                android.widget.Toast.makeText(PROXY_CONTEXT, message, android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {}
        }
    }

    /** Maps' navigation has its OWN colour scheme, independent of dark_mode: Settings ->
     *  Navigation -> "Color scheme" = Automatic | Day | Night. Automatic (the default) means
     *  DAY in daylight, so turn-by-turn went white in the middle of the black theme. The
     *  preference WIDGET's key is "color_scheme" but the stored setting is
     *  "force_night_mode_2", holding the enum name AUTO | FORCE_DAY | FORCE_NIGHT. */
    public static final String KEY_NAV_SCHEME = "force_night_mode_2";
    /** Maps' own theme + nav-scheme settings as they were BEFORE Black theme first
     *  overrode them, so switching Black off can put them back exactly. A key that
     *  did not exist at all is remembered as ABSENT and removed again on restore,
     *  which leaves Maps on its own default rather than one we invented. */
    public static final String KEY_PREV_DARK = "prev_dark_mode", KEY_PREV_NAV = "prev_nav_scheme";
    private static final String ABSENT = "\u0000absent";

    /** Capture once, and only once -- enforceDark runs on every Activity attach, so a
     *  second capture would record the values Black theme itself just wrote. */
    private static void saveTheme(Context c) {
        try {
            SharedPreferences ours = prefs(c);
            if (ours.contains(KEY_PREV_DARK)) return;
            SharedPreferences sp = c.getSharedPreferences("settings_preference", Context.MODE_PRIVATE);
            ours.edit().putString(KEY_PREV_DARK, sp.getString("dark_mode", ABSENT))
                       .putString(KEY_PREV_NAV, sp.getString(KEY_NAV_SCHEME, ABSENT)).commit();
        } catch (Throwable ignored) {}
    }

    private static void restoreTheme(Context c) {
        restoreTheme(c, true, true);
    }

    /** Puts back the captured value of each setting asked for, then forgets the capture. */
    private static void restoreTheme(Context c, boolean dark, boolean nav) {
        try {
            SharedPreferences ours = prefs(c);
            String d = ours.getString(KEY_PREV_DARK, null), n = ours.getString(KEY_PREV_NAV, null);
            SharedPreferences.Editor e = c.getSharedPreferences("settings_preference", Context.MODE_PRIVATE).edit();
            if (dark) { if (d == null || ABSENT.equals(d)) e.remove("dark_mode"); else e.putString("dark_mode", d); }
            if (nav) { if (n == null || ABSENT.equals(n)) e.remove(KEY_NAV_SCHEME); else e.putString(KEY_NAV_SCHEME, n); }
            e.commit();
            ours.edit().remove(KEY_PREV_DARK).remove(KEY_PREV_NAV).commit();
        } catch (Throwable ignored) {}
    }

    /**
     * Black theme only ever writes dark_mode=ON and the navigation scheme FORCE_NIGHT, so
     * once it has taken them over, anything else there was picked by the user in Maps' own
     * Settings. Re-pinning dark at the next Activity made "Always in light theme" come back
     * dark after every restart, so Black theme steps aside instead: it switches itself off,
     * keeps what they picked, and puts the other setting back the way it was before.
     */
    private static boolean themePickedInMaps(Context c) {
        try {
            SharedPreferences ours = prefs(c);
            if (!ours.contains(KEY_PREV_DARK)) return false;   // not taken over yet
            SharedPreferences sp = c.getSharedPreferences("settings_preference", Context.MODE_PRIVATE);
            boolean dark = !"ON".equals(sp.getString("dark_mode", null));
            boolean nav = !"FORCE_NIGHT".equals(sp.getString(KEY_NAV_SCHEME, null));
            if (!dark && !nav) return false;
            ours.edit().putBoolean(KEY_BLACK, false).commit();
            restoreTheme(c, !dark, !nav);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void enforceDark(Context c) {
        try {
            saveTheme(c);                       // always capture BEFORE the first overwrite
            SharedPreferences sp = c.getSharedPreferences("settings_preference", Context.MODE_PRIVATE);
            SharedPreferences.Editor e = null;
            if (!"ON".equals(sp.getString("dark_mode", null))) {
                e = sp.edit(); e.putString("dark_mode", "ON");
            }
            if (!"FORCE_NIGHT".equals(sp.getString(KEY_NAV_SCHEME, null))) {
                if (e == null) e = sp.edit();
                e.putString(KEY_NAV_SCHEME, "FORCE_NIGHT");
            }
            if (e != null) e.commit();
        } catch (Throwable ignored) {}
    }

    /**
     * Also flips Maps' OWN theme setting: its dark-mode controller reads
     * SharedPreferences "settings_preference" / "dark_mode" as the enum name
     * FOLLOW_SYSTEM | ON | OFF and ignores the Activity Configuration's uiMode
     * entirely. Black needs the dark palette underneath, so ON pins
     * dark_mode=ON and the navigation scheme to FORCE_NIGHT. Switching Black
     * OFF puts back whatever the user had before, captured by saveTheme() on
     * the way in. Picking a theme in Maps' own Settings also switches it off,
     * see themePickedInMaps().
     */
    public static void setBlackEnabled(Context c, boolean on) {
        if (on) saveTheme(c);                   // capture the user's Light/Dark/System choice first
        prefs(c).edit().putBoolean(KEY_BLACK, on).commit();
        BLACK = on && blackThemePatched();
        if (on) enforceDark(c); else restoreTheme(c);
    }

    // ---- Light map ----------------------------------------------------------------
    // Maps draws its map in the night style whenever its own theme is dark (Settings ->
    // Theme, or Black theme). With Light map on, the map keeps its day style while the
    // menus stay dark. Navigation has its own colour scheme (Automatic | Day | Night),
    // which Black theme pins to Night so the navigation panels stay black: there the map
    // follows the scheme the user had before Black theme took it over.

    public static final String KEY_LIGHT_MAP = "light_map";
    public static volatile boolean LIGHT_MAP = false;
    /** The navigation colour scheme Black theme captured (AUTO | FORCE_DAY | FORCE_NIGHT). */
    private static volatile String NAV_SCHEME_OWN;
    /** The navigation map's own night state while Black theme pins the scheme, null until known. */
    private static volatile Boolean NAV_MAP_NIGHT;
    private static volatile java.lang.ref.WeakReference<Object> navMap;
    private static volatile String navMapMethod;
    private static volatile boolean navMapRaw;
    private static volatile java.lang.reflect.Field[] navFields;

    public static boolean lightMapEnabled(Context c) {
        return lightMapPatched() && prefs(c).getBoolean(KEY_LIGHT_MAP, false);
    }

    public static void setLightMapEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_LIGHT_MAP, on).commit();
        refreshLightMap(c);
    }

    static void refreshLightMap(Context c) {
        try {
            LIGHT_MAP = lightMapEnabled(c);
            String own = prefs(c).getString(KEY_PREV_NAV, null);
            NAV_SCHEME_OWN = own == null || ABSENT.equals(own) ? "AUTO" : own;
            if (LIGHT_MAP && !lightMapBars) {
                Context app = c.getApplicationContext();
                if (app instanceof android.app.Application) {
                    lightMapBars = true;
                    ((android.app.Application) app).registerActivityLifecycleCallbacks(new LightMapBars());
                }
            }
        } catch (Throwable ignored) {}
    }

    private static boolean lightMapBars;

    /**
     * Maps colours the status bar's icons from its theme, so with dark menus they are white,
     * and over the light map they all but vanished. A soft dark shade under the status bar
     * on the map screen keeps them readable; over Maps' own dark surfaces it does not show.
     */
    static final class LightMapBars implements android.app.Application.ActivityLifecycleCallbacks {
        /** The shade, drawn in the screen's overlay: above everything, never in the way of a tap. */
        private static final java.util.WeakHashMap<android.view.View, android.graphics.drawable.GradientDrawable> SHADES = new java.util.WeakHashMap<>();

        @Override public void onActivityResumed(android.app.Activity a) {
            try {
                if (!a.getClass().getName().equals("com.google.android.maps.MapsActivity")) return;
                final android.view.View decor = a.getWindow().getDecorView();
                boolean dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                android.graphics.drawable.GradientDrawable shade = SHADES.get(decor);
                if (!LIGHT_MAP || !dark) {
                    if (shade != null) { decor.getOverlay().remove(shade); SHADES.remove(decor); }
                    return;
                }
                if (shade != null) return;
                int id = a.getResources().getIdentifier("status_bar_height", "dimen", "android");
                final int height = (id != 0 ? a.getResources().getDimensionPixelSize(id) : (int) (24 * a.getResources().getDisplayMetrics().density)) * 3 / 2;
                final android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {0x8C000000, 0x59000000, 0x00000000});
                g.setBounds(0, 0, Math.max(decor.getWidth(), a.getResources().getDisplayMetrics().widthPixels), height);
                decor.getOverlay().add(g);
                SHADES.put(decor, g);
                decor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> g.setBounds(0, 0, r - l, height));
            } catch (Throwable ignored) {}
        }
        @Override public void onActivityCreated(android.app.Activity a, android.os.Bundle b) {}
        @Override public void onActivityStarted(android.app.Activity a) {}
        @Override public void onActivityPaused(android.app.Activity a) {}
        @Override public void onActivityStopped(android.app.Activity a) {}
        @Override public void onActivitySaveInstanceState(android.app.Activity a, android.os.Bundle b) {}
        @Override public void onActivityDestroyed(android.app.Activity a) {}
    }

    /** The map's day/night style (each map type's day or night variant, and the dark terrain layer). */
    public static boolean mapNight(boolean night) {
        return night && !LIGHT_MAP;
    }

    /**
     * Navigation's night mode as the map takes it (the map-side setter; [method] is its name).
     * Without Black theme the scheme is the user's own and the map follows it unchanged.
     */
    public static boolean navMapNight(Object map, boolean night, String method) {
        if (!LIGHT_MAP) return night;
        navMap = new java.lang.ref.WeakReference<>(map);
        navMapMethod = method;
        navMapRaw = night;
        if (!BLACK) return night;
        Boolean own = NAV_MAP_NIGHT;
        return own != null ? own : night;
    }

    /**
     * Called at the start of every update of navigation's night-mode controller with its
     * fields' names: created count, night allowed, night time, in a tunnel, forced by the car.
     * Works out the map's state for the scheme Black theme captured, as the controller would
     * for that scheme, and hands it to the map when it changed (the pinned scheme never does).
     */
    public static void navNightInputs(Object controller, String names) {
        try {
            if (!(LIGHT_MAP && BLACK)) { NAV_MAP_NIGHT = null; return; }
            java.lang.reflect.Field[] f = navFields;
            if (f == null) {
                String[] n = names.split(",");
                f = new java.lang.reflect.Field[n.length];
                for (int i = 0; i < n.length; i++) {
                    f[i] = controller.getClass().getDeclaredField(n[i]);
                    f[i].setAccessible(true);
                }
                navFields = f;
            }
            if (f[0].getInt(controller) == 0) return;
            boolean auto = f[2].getBoolean(controller) || f[3].getBoolean(controller) || f[4].getBoolean(controller);
            String scheme = NAV_SCHEME_OWN;
            boolean night = f[1].getBoolean(controller)
                    && ("FORCE_NIGHT".equals(scheme) || (!"FORCE_DAY".equals(scheme) && auto));
            Boolean old = NAV_MAP_NIGHT;
            NAV_MAP_NIGHT = night;
            if (old != null && old == night) return;
            java.lang.ref.WeakReference<Object> ref = navMap;
            String method = navMapMethod;
            if (ref != null && method != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new NavMapUpdate(ref, method));
            }
        } catch (Throwable ignored) {}
    }

    static final class NavMapUpdate implements Runnable {
        private final java.lang.ref.WeakReference<Object> map;
        private final String method;
        NavMapUpdate(java.lang.ref.WeakReference<Object> map, String method) { this.map = map; this.method = method; }
        @Override public void run() {
            try {
                Object m = map.get();
                if (m != null) m.getClass().getMethod(method, boolean.class).invoke(m, navMapRaw);
            } catch (Throwable ignored) {}
        }
    }

    // ---- Map region -----------------------------------------------------------------
    // Every batch of map tiles is asked for in a language and for a region, the country
    // whose names and borders the server draws (like hl and gl on the web). Maps takes the
    // region from the SIM or the network; a region picked here goes into the tile requests
    // instead. Nothing else Maps sends changes.

    public static final String KEY_MAP_REGION = "map_region";
    public static volatile String MAP_REGION = "";

    /** The picked region (an ISO country code), "" for Maps' own. */
    public static String mapRegion(Context c) {
        return mapRegionPatched() ? prefs(c).getString(KEY_MAP_REGION, "") : "";
    }

    /** Set with a new region: the tiles on disk were drawn for the old one. */
    private static final String KEY_MAP_REGION_STALE = "map_region_stale";

    public static void setMapRegion(Context c, String region) {
        prefs(c).edit().putString(KEY_MAP_REGION, region == null ? "" : region)
                .putBoolean(KEY_MAP_REGION_STALE, true).commit();
        refreshMapRegion(c);
    }

    static void refreshMapRegion(Context c) {
        try { MAP_REGION = mapRegion(c); } catch (Throwable ignored) {}
    }

    /**
     * From processStart, before the map opens its tile cache: after a region change, the
     * cache (map_cache.db in diskcache/ next to each external files dir, or in the cache
     * dir) goes, as Maps' own wipe does it, so no tile drawn for the old region comes back.
     */
    static void dropStaleTiles(Context c) {
        try {
            if (!prefs(c).getBoolean(KEY_MAP_REGION_STALE, false)) return;
            java.util.List<java.io.File> dirs = new java.util.ArrayList<>();
            try {
                for (java.io.File f : c.getExternalFilesDirs(null)) {
                    if (f != null && f.getParentFile() != null) dirs.add(new java.io.File(new java.io.File(f.getParentFile(), "cache"), "diskcache"));
                }
            } catch (Throwable ignored) {}
            dirs.add(new java.io.File(c.getCacheDir(), "diskcache"));
            for (java.io.File d : dirs) {
                for (String n : new String[] {"map_cache.db", "map_cache.db-shm", "map_cache.db-wal"}) new java.io.File(d, n).delete();
            }
            prefs(c).edit().remove(KEY_MAP_REGION_STALE).commit();
        } catch (Throwable ignored) {}
    }

    /** The region a tile batch is asked for. */
    public static String tileRegion(String detected) {
        String r = MAP_REGION;
        return r == null || r.isEmpty() ? detected : r;
    }

    /**
     * Called from the Activity base class right before its super.attachBaseContext
     * (after the app's own locale wrapping). The override holds only what is ours --
     * mnc/mcc and Maps' own day/night -- plus the app's locale, which has to be carried
     * over because createConfigurationContext does NOT merge nested overrides. It used to
     * be a full copy of the configuration, which froze the orientation and screen size
     * at the moment the screen opened: Maps' main screen handles rotation itself
     * (configChanges) instead of being recreated, so a navigation started in portrait
     * and turned to landscape kept the portrait layout stretched across the screen
     * (issue #48).
     */
    /** Phases already logged once this process (see [step]), so a per-Activity-attach failure never repeats-spams. */
    private static final java.util.Set<String> WRAP_LOGGED = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * Runs one phase of [wrap], catching anything it throws so it can never take the rest of the
     * chain down with it. Before this, the whole chain shared ONE try/catch around all of it,
     * including [SavedPlaces#track] (which every Local-saved-gated feature, incl. the Home chip,
     * depends on being registered) -- so a throw anywhere earlier (Black theme, Rectangle shapes,
     * Power Saving, microG, ...) silently skipped track() too, for the rest of the process, with
     * no log at all. Logged once per phase per process (not per call -- wrap() runs on every
     * Activity attach) so a real failure is never silent again without spamming logcat.
     */
    private static void step(String phase, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            if (WRAP_LOGGED.add(phase)) android.util.Log.w("UA", "wrap() " + phase + " failed", t);
        }
    }

    public static Context wrap(Context base) {
        step("rect/black", () -> {
            RECT = enabled(base);
            BLACK = blackEnabled(base) && !themePickedInMaps(base);
        });
        step("light map", () -> refreshLightMap(base));
        step("map region", () -> refreshMapRegion(base));
        step("hide toggles", () -> {
            HIDE_ADS = hideAdsEnabled(base);
            HIDE_EXPLORE = hideExploreEnabled(base);
            HIDE_TABS = hideTabsEnabled(base);
            HIDE_CONTRIBUTE = hideContributeEnabled(base);
            HIDE_DIRECTORY = hideDirectoryEnabled(base);
            HIDE_AI = hideAiEnabled(base);
            WHATSAPP_BUTTON = whatsAppButtonEnabled(base);
            DRIVE_WITH_WAZE = driveWithWazeEnabled(base);
            HOME_CHIP = homeChipEnabled(base);
            YOU_TAB_OPENS_SAVED = youTabOpensSavedEnabled(base);
            HIDE_REVIEWS = hideReviewsEnabled(base);
            HIDE_SCREENSHOT_SHARE = hideScreenshotShareEnabled(base);
            NAV_VOICE_NO_DUCK = navVoiceNoDuckEnabled(base);
            MEDIA_SWIPE = mediaSwipeEnabled(base);
            SPEEDING_CHIME = speedingChime(base);
        });
        step("speed cameras", () -> { if (speedCamerasPatched()) SpeedCameras.refresh(base); });
        step("waze alerts", () -> { if (wazeAlertsPatched()) WazeAlerts.refresh(base); });
        step("refresh rate", () -> {
            HIGH_REFRESH = highRefreshEnabled(base);
            HIGH_REFRESH_NAV = highRefreshNavEnabled(base);
        });
        step("power saving", () -> PowerSaving.refresh(base));
        step("microG track", () -> { if (microgPatched()) MicroG.track(base); });
        // Local saved / Home chip / etc. depend on this having run: its own phase, isolated from
        // everything above and below so nothing else can take it down with it.
        step("saved places track", () -> SavedPlaces.track(base));
        step("offline/nav zoom", () -> {
            BETTER_OFFLINE = betterOfflineEnabled(base);
            NAV_ZOOM_BUTTONS = navZoomEnabled(base);
        });
        step("play location", () -> refreshPlayLocation(base));
        step("proxy", () -> applyProxy(base));
        step("placement", () -> { if (lastBottom <= 0) loadPlacement(base); });
        step("popup ticker", Shapes::startPopupTicker);

        try {
            // Maps' own theme (Light / Dark) reaches its screens through this override too: Maps no longer sets
            // Android's per-app night mode (issue #198, see AppLanguage).
            int night = mapsNightMode(base);
            if (!RECT && !BLACK && (night == 0 || !AppLanguage.patched())) return base;
            Configuration current = base.getResources().getConfiguration();
            Configuration c = new Configuration();   // all undefined: the rest follows the screen
            c.setLocales(current.getLocales());
            if (RECT) c.mnc = MNC_RECT;
            if (BLACK) {
                c.mcc = MCC_BLACK;   // night itself comes from Maps' own dark_mode setting, see setBlackEnabled
                enforceDark(base);   // ...pinned again at every Activity, unless the user changed it (themePickedInMaps)
                night = mapsNightMode(base);
            }
            // Maps applies its own theme setting to its AppCompat screens (Settings and its
            // pages) by updating each Activity's configuration after it is attached, and a
            // configuration context made here never takes that update: those screens kept the
            // system's day/night, so with Maps dark on a light system they drew dark labels on a
            // dark page (Settings -> Navigation). Carry Maps' own choice over instead.
            if (night != 0) c.uiMode = (current.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
            return base.createConfigurationContext(c);
        } catch (Throwable t) {
            if (WRAP_LOGGED.add("context")) android.util.Log.w("UA", "wrap() context build failed", t);
            return base;
        }
    }

    /** The night bits for Maps' own theme setting (Settings -> Theme), or 0 when it follows the system. */
    static int mapsNightMode(Context c) {
        String mode = c.getSharedPreferences("settings_preference", Context.MODE_PRIVATE).getString("dark_mode", "FOLLOW_SYSTEM");
        if ("ON".equals(mode)) return Configuration.UI_MODE_NIGHT_YES;
        if ("OFF".equals(mode)) return Configuration.UI_MODE_NIGHT_NO;
        return 0;
    }

    /**
     * {left, top, right, bottom} of the system bars, plus the keyboard when ime is set.
     * WindowInsets.Type is Android 11+, and people also patch a 26.36.04 build that runs
     * on Android 10 (issue #8), where it crashed every screen of ours; there the older
     * system-window insets carry the same sizes.
     */
    static int[] barInsets(android.view.WindowInsets in, boolean ime) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            int types = android.view.WindowInsets.Type.systemBars();
            if (ime) types |= android.view.WindowInsets.Type.ime();
            android.graphics.Insets i = in.getInsets(types);
            return new int[] {i.left, i.top, i.right, i.bottom};
        }
        return new int[] {in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom()};
    }

    /** Relaunch the app so every Activity is recreated with the new resources. */
    public static void restart(Context c) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        c.startActivity(i);
        Runtime.getRuntime().exit(0);
    }

    // ---- clamping ---------------------------------------------------------

    public static float r() {
        if (radiusPx < 0f) radiusPx = RADIUS_DP * Resources.getSystem().getDisplayMetrics().density;
        return radiusPx;
    }

    /** Non-zero radii are clamped down to r(); 0 (a square corner) stays 0. */
    public static float clamp(float v) {
        if (!RECT) return v;
        float r = r();
        return v > r ? r : v;
    }

    public static float[] clamp(float[] a) {
        if (!RECT || a == null) return a;
        float[] b = a.clone();
        for (int i = 0; i < b.length; i++) b[i] = clamp(b[i]);
        return b;
    }

    // ---- GradientDrawable -------------------------------------------------

    public static void setCornerRadius(GradientDrawable g, float radius) { g.setCornerRadius(clamp(radius)); }
    public static void setCornerRadii(GradientDrawable g, float[] radii) { g.setCornerRadii(clamp(radii)); }
    public static void setShape(GradientDrawable g, int shape) {
        if (RECT && shape == GradientDrawable.OVAL) {
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(r());
        } else {
            g.setShape(shape);
        }
    }

    // ---- Path -------------------------------------------------------------

    public static void addRoundRect(Path p, RectF rect, float rx, float ry, Path.Direction d) { p.addRoundRect(rect, clamp(rx), clamp(ry), d); }
    public static void addRoundRect(Path p, RectF rect, float[] radii, Path.Direction d) { p.addRoundRect(rect, clamp(radii), d); }
    public static void addRoundRect(Path p, float l, float t, float rt, float b, float rx, float ry, Path.Direction d) { p.addRoundRect(l, t, rt, b, clamp(rx), clamp(ry), d); }
    public static void addRoundRect(Path p, float l, float t, float rt, float b, float[] radii, Path.Direction d) { p.addRoundRect(l, t, rt, b, clamp(radii), d); }
    public static void addOval(Path p, RectF rect, Path.Direction d) {
        if (RECT) p.addRoundRect(rect, r(), r(), d); else p.addOval(rect, d);
    }
    public static void addOval(Path p, float l, float t, float rt, float b, Path.Direction d) {
        if (RECT) p.addRoundRect(l, t, rt, b, r(), r(), d); else p.addOval(l, t, rt, b, d);
    }
    public static void addCircle(Path p, float x, float y, float radius, Path.Direction d) {
        if (RECT) p.addRoundRect(x - radius, y - radius, x + radius, y + radius, r(), r(), d); else p.addCircle(x, y, radius, d);
    }

    // ---- Canvas -----------------------------------------------------------

    /**
     * Draw-time colour remap (Black theme). Colours that never pass through a
     * setColor/spec we intercept -- Material's elevation overlay for the map
     * FABs is computed inside the Material library and painted directly -- are
     * caught here, on the Paint, right before the framework fills a shape with
     * it. Text isn't drawn through these calls, vectors render natively, so
     * only fills change.
     */
    public static Paint paint(Paint p) {
        if (BLACK && p != null && p.getShader() == null) {
            int c = p.getColor(), m = color(c);
            if (m != c) p.setColor(m);
        }
        return p;
    }

    public static void drawRoundRect(Canvas c, RectF rect, float rx, float ry, Paint p) { c.drawRoundRect(rect, clamp(rx), clamp(ry), paint(p)); }
    public static void drawRoundRect(Canvas c, float l, float t, float rt, float b, float rx, float ry, Paint p) { c.drawRoundRect(l, t, rt, b, clamp(rx), clamp(ry), paint(p)); }
    public static void drawCircle(Canvas c, float x, float y, float radius, Paint p) {
        if (RECT) c.drawRoundRect(x - radius, y - radius, x + radius, y + radius, r(), r(), paint(p)); else c.drawCircle(x, y, radius, paint(p));
    }
    public static void drawOval(Canvas c, RectF rect, Paint p) {
        if (RECT) c.drawRoundRect(rect, r(), r(), paint(p)); else c.drawOval(rect, paint(p));
    }
    public static void drawOval(Canvas c, float l, float t, float rt, float b, Paint p) {
        if (RECT) c.drawRoundRect(l, t, rt, b, r(), r(), paint(p)); else c.drawOval(l, t, rt, b, paint(p));
    }
    public static void drawPath(Canvas c, Path path, Paint p) { c.drawPath(path, paint(p)); }
    /** The two round navigation controls (en-route Search and route options) are squared by
     *  the patch at BUILD time, not here: their face is a baked PNG alpha mask
     *  (ic_qu_fab_circle / ic_qu_fab_shadow), redrawn as a rounded square into -mnc9999
     *  variants. Maps' view DSL re-binds those views faster than any runtime sweep can hold
     *  them, so do not add one here. */
    public static void drawRect(Canvas c, RectF rect, Paint p) { c.drawRect(rect, paint(p)); }
    public static void drawRect(Canvas c, Rect rect, Paint p) { c.drawRect(rect, paint(p)); }
    public static void drawRect(Canvas c, float l, float t, float rt, float b, Paint p) { c.drawRect(l, t, rt, b, paint(p)); }

    // ---- Black theme: colour remap ------------------------------------------

    /**
     * Dark neutral greys -> black, alpha kept, everything else untouched
     * (max(R,G,B) < 0x4c and max-min < 0x0c, so tinted dark containers keep
     * their tint). The Black theme patch's resource pass uses the same table.
     *
     * Measured off the account sheet on device, Maps' own dark theme paints:
     *
     *   row / card CONTAINER  #0e0e0e   mx 0x0e   <- DARKER than the ground
     *   page / sheet GROUND   #1e1f20   mx 0x20
     *   dark SURFACES         #121212 .. #171717  search bar, buttons, sheets
     *   ELEVATED surfaces     0x27 and up, from Material's elevation overlay
     *
     * Under an AMOLED-black ground a container cannot be distinguished by going
     * darker, so that one level is lifted to a visible grey and EVERYTHING else
     * goes to pure black.
     *
     * THE TABLE MUST BE IDEMPOTENT -- color(color(x)) == color(x). The resource
     * pass rewrites the colour RESOURCES and this runs again at draw time, so a
     * surface routinely arrives here already remapped. Both outputs are fixed
     * points: 0x00 falls in the first band, and the lifted value is a MARKER
     * passed straight through.
     */
    private static final int CONTAINER = 0x2a;   // #2a2a2a: the lifted container, and a pass-through marker

    public static Object NAV_CAM;

    /** Called from Lblyt;->k() (updateSharedCameraMode) while guidance is live.
     *  Runs often, so the common path is a reference compare. It must NOT latch
     *  once per process: a second navigation session in the same process gets a
     *  NEW controller, and a cached one from the first session is detached --
     *  setOverrides on it returns Optional.empty() and the zoom silently stops
     *  working. Every test up to this point happened to start a fresh process,
     *  which is exactly why that would not have shown up. */
    /** Set every time blyt.k() runs, i.e. continuously while guidance is live.
     *  This is the name-free signal that navigation is up. */
    static volatile long navCamAt;

    public static void navCam(Object controller) {
        if (controller == null) return;
        navCamAt = android.os.SystemClock.uptimeMillis();
        if (speedCamerasPatched()) SpeedCameras.navigating(true);
        if (wazeAlertsPatched()) WazeAlerts.navigating(true);
        if (localityPatched()) Locality.navigating(true);
        if (controller != NAV_CAM) {
            NAV_CAM = controller;
            if (NAV_TRACE) android.util.Log.w("UA", "NAVCAM controller published: " + controller.getClass().getName());
            // Attach on THIS frame rather than waiting for the next tick: the
            // tiles were visibly appearing after the rest of the nav chrome.
            // The one ticker, brought forward -- not a new one: each new controller
            // used to start another ticker that never stopped, and they piled up
            // (13 found queued in one process, each walking every window).
            try { MAIN.removeCallbacks(TICKER); MAIN.post(TICKER); }
            catch (Throwable t) { }
        }
        startNavTicker();
    }

    /** The navigation ticker, and the one Handler that schedules it, so it can be rescheduled in place. */
    static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    static final NavTicker TICKER = new NavTicker();

    // ---- nav zoom: hold an override on the navigation camera --------------
    //
    // slot1 of SharedCameraControllerImpl.setOverrides is a ZOOM LEVEL: swept on
    // device, 11 shows a whole metro-area route and 21 is hard street level.
    // It must be HELD, because a single write is superseded by the navigation
    // camera's own recomputation within about a second. Holding it keeps the
    // camera FOLLOWING, which is the entire point: a pinch drives the generic
    // map camera and drops you out of follow, this does not.
    //
    // NAV_Z_DEFAULT is only a FALLBACK for the first press, used when the live
    // camera cannot be read. Maps' navigation zoom is speed-dependent, so there
    // is no single default to match -- 17 is simply what navLiveZoom() actually
    // reported in follow mode (16.99). An earlier guess of 19.5 made the opening
    // press jump about 11x inward, which is how the guess got caught.
    // NAV_Z_MAX is bjow's own ceiling (its constructor clamps zoom to [2, 21]).
    static final float NAV_Z_DEFAULT = 17f, NAV_Z_MIN = 11f, NAV_Z_MAX = 21f;
    static volatile Float navZoom;              // null = no override, Maps decides
    private static boolean navHolding;

    /** blyt.d -> provider.a() -> Lblyz; (SharedCameraControllerImpl), resolved
     *  FRESH every call. Caching it is what breaks the second navigation session
     *  in a process; at 4 Hz the reflection costs nothing worth saving. */
    static Object navShared() {
        Object nav = NAV_CAM;
        if (nav == null) return null;
        try {
            java.lang.reflect.Field f = nav.getClass().getDeclaredField("d");
            f.setAccessible(true);
            Object provider = f.get(nav);
            if (provider == null) return null;
            java.lang.reflect.Method a = provider.getClass().getMethod("a");
            a.setAccessible(true);
            return a.invoke(provider);
        } catch (Throwable t) { return null; }
    }

    /** Maps' own zoom-override entry point, SharedCameraControllerImpl.setZoomOverride:
     *
     *      Optional i(Float f) { return s(f, <existing slot2>, 5); }
     *
     *  Preferred over calling s() directly for two reasons. It PRESERVES the
     *  slot2 (tilt) override -- s() rebuilds the override proto from scratch, so
     *  passing null for slot2 there wipes any tilt Maps set, 4x a second -- and
     *  it uses Maps' own transition mode 5 rather than 1, which animates the
     *  change instead of snapping it. It is also independent confirmation that
     *  slot1 is the zoom: i() takes a single Float and forwards it as f.
     *
     *  s() returns Optional.empty() when no camera is attached, so isPresent()
     *  is a real success check, not just "did not throw". */
    static boolean navApply(Float zoom) { return navApply(zoom, false); }

    /** @param snap true = transition mode 1 (instant), for correcting drift;
     *              false = Maps' own mode 5, which animates, for a user press. */
    static boolean navApply(Float zoom, boolean snap) {
        Object z = navShared();
        if (z == null) return false;
        if (snap) {
            try {   // s(zoom, <existing tilt>, 1) -- i()'s body, but instant
                java.lang.reflect.Method k = z.getClass().getMethod("k");   // current tilt override
                k.setAccessible(true);
                Object tilt = k.invoke(z);
                java.lang.reflect.Method m = z.getClass().getMethod("s", Float.class, Float.class, int.class);
                m.setAccessible(true);
                Object r = m.invoke(z, zoom, tilt, Integer.valueOf(1));
                return Boolean.TRUE.equals(r.getClass().getMethod("isPresent").invoke(r));
            } catch (Throwable t) { /* fall through to the animated path */ }
        }
        try {
            java.lang.reflect.Method m = z.getClass().getMethod("i", Float.class);
            m.setAccessible(true);
            Object r = m.invoke(z, zoom);
            return Boolean.TRUE.equals(r.getClass().getMethod("isPresent").invoke(r));
        } catch (Throwable t) {
            try {   // fallback: the raw setter, slot2 not preserved
                java.lang.reflect.Method m = z.getClass().getMethod("s", Float.class, Float.class, int.class);
                m.setAccessible(true);
                Object r = m.invoke(z, zoom, null, Integer.valueOf(1));
                return Boolean.TRUE.equals(r.getClass().getMethod("isPresent").invoke(r));
            } catch (Throwable t2) { return false; }
        }
    }

    /** The zoom the navigation camera is actually at right now.
     *
     *  Maps' navigation zoom is DYNAMIC -- it pulls out as you speed up and
     *  pushes in on the approach to a turn -- so there is no single "default"
     *  to hardcode. Seeding the first press from the live value is what makes
     *  that press a nudge rather than a jump.
     *
     *      blyz.x  (blyw, the camera-position reader)
     *        -> blyw.d  (Optional<bjow>, refreshed every frame from
     *                    nativeGetCameraAnimatedPosition)
     *          -> bjow.q  (float zoom, clamped by bjow's ctor to [2, 21])
     *
     *  Null on any miss, and the caller falls back to NAV_Z_DEFAULT. */
    static Float navLiveZoom() {
        try {
            Object z = navShared();
            if (z == null) return null;
            java.lang.reflect.Field fx = z.getClass().getDeclaredField("x");
            fx.setAccessible(true);
            Object w = fx.get(z);
            if (w == null) return null;
            java.lang.reflect.Field fd = w.getClass().getDeclaredField("d");
            fd.setAccessible(true);
            Object opt = fd.get(w);
            if (opt == null || !Boolean.TRUE.equals(opt.getClass().getMethod("isPresent").invoke(opt))) return null;
            Object pos = opt.getClass().getMethod("get").invoke(opt);
            java.lang.reflect.Field fq = pos.getClass().getDeclaredField("q");
            fq.setAccessible(true);
            return Float.valueOf(fq.getFloat(pos));
        } catch (Throwable t) { return null; }
    }

    /** Called from Lblyt;->k() IMMEDIATELY AFTER its
     *  Lblyz;->e(Lcfoq;Lblti;Z) call -- the one line in updateSharedCameraMode
     *  that re-targets the camera.
     *
     *  Measured: k() runs about once a second and every drift event followed one
     *  within 150-270 ms, the camera animating off toward Maps' own zoom (11.6,
     *  13.8, 14.9 ...) while the user had asked for 11. Correcting that from a
     *  frame callback is inherently a frame late, which is what "it keeps trying
     *  to zoom in" looks like -- and worse, a correction issued mid-animation is
     *  reported applied while the live position does not move for ~240 ms.
     *  Re-asserting here instead cancels the re-target in the same call, before
     *  anything is drawn, so no zoom-in is ever rendered. */
    /** Called from Lblyt;->f(), the camera controller's teardown (it clears
     *  blyz.m and calls blyz.m()). Without it, "navigation ended" is only
     *  inferred from the camera hook going 3 s stale, so the tiles lingered for
     *  up to three seconds after the rest of the drive chrome had gone. */
    public static void navEnded() {
        navCamAt = 0L;
        if (speedCamerasPatched()) SpeedCameras.navigating(false);
        if (wazeAlertsPatched()) WazeAlerts.navigating(false);
        if (localityPatched()) Locality.navigating(false);
        try {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) detachTiles();
            else new android.os.Handler(android.os.Looper.getMainLooper()).post(new Detach());
        } catch (Throwable t) { }
    }

    static final class Detach implements Runnable {
        public void run() { detachTiles(); }
    }

    public static void navReassert() {
        Float z = navZoom;
        if (z != null) navApply(z, true);
    }

    /** Reset: drop our override and hand the zoom back to Maps.
     *
     *  Not "set it to 17" -- Maps' navigation zoom is speed-dependent, so the
     *  default is a moving target and pinning any number would be a different
     *  override, not a reset. Clearing the slot lets the nav camera resume its
     *  own automatic zoom, which is what it was doing before the first press.
     *  Cleared with the ANIMATED transition so it eases back rather than jumps,
     *  and navZoom = null also stops the hold loop and makes navReassert() a
     *  no-op, so nothing of ours keeps touching the camera afterwards. */
    public static void navZoomReset() {
        if (navZoom == null) return;          // already Maps' own
        navZoom = null;
        navApply(null, false);
    }

    public static void navZoomStep(float delta) {
        Float cur = navZoom;
        if (cur == null) cur = navLiveZoom();          // first press: nudge from where we are
        float v = (cur == null ? NAV_Z_DEFAULT : cur.floatValue()) + delta;
        if (v < NAV_Z_MIN) v = NAV_Z_MIN;
        if (v > NAV_Z_MAX) v = NAV_Z_MAX;
        navZoom = Float.valueOf(v);
        boolean ok = navApply(navZoom);
        if (NAV_TRACE) android.util.Log.w("UA", "NAVZOOM step " + delta + " -> " + v + " applied=" + ok);
        if (!navHolding) { navHolding = true; new NavHold().run(); }
    }

    /** Maps recomputes its own goal zoom on every guidance update, so a held
     *  override loses ground between re-applies. At 250 ms with Maps' ANIMATED
     *  transition that reads as the camera "creeping back in" and refusing to
     *  stay zoomed out -- reported from a live drive.
     *
     *  So: correct every FRAME rather than 4x a second, only when the live camera
     *  has actually drifted from the target, and SNAP when correcting (mode 1)
     *  instead of starting a fresh animation each time. A user press still
     *  animates; only the maintenance is instant, which is invisible because the
     *  camera is already where we are putting it. */
    /** How far the camera may drift before we correct it, and how often we look.
     *
     *  These were 0.02 and every FRAME, which meant re-writing the camera
     *  override up to 60x a second. Maps itself only ever writes it on a
     *  discrete user action -- every caller of blys.h/z in the app is feature
     *  code, never a loop -- and each write re-targets the camera's transition
     *  with a fresh timestamp. Hammering it fights the follow logic, which shows
     *  up as the camera wandering off after the FIRST zoom press (the press is
     *  what starts the hold). The in-call re-assert from blyt.k() is what
     *  actually stops the drift; this is only a backstop, so it can be slow and
     *  tolerant. */
    static final float NAV_Z_EPS = 0.12f;
    static final long  NAV_HOLD_MS = 400L;
    /** Diagnostic only: logs target vs live zoom while holding, and every
     *  blyt.k() call. Flip to true to re-run the correlation that found the
     *  re-target (tracks.md 6af). */
    static boolean NAV_TRACE = false;

    static final class NavHold implements Runnable, android.view.Choreographer.FrameCallback {
        // NOT an anonymous FrameCallback: d8 NPEs on anonymous classes in this
        // build and silently leaves a STALE classes11.dex (tracks.md 6ab).
        public void doFrame(long frameTimeNanos) { run(); }

        int tick;
        public void run() {
            Float z = navZoom;
            if (z == null) { navHolding = false; return; }   // nothing to hold; navZoomStep restarts us
            try {
                Float live = navLiveZoom();
                boolean drift = live == null || Math.abs(live.floatValue() - z.floatValue()) > NAV_Z_EPS;
                boolean ok = drift ? navApply(z, true) : true;
                if (NAV_TRACE && (++tick % 12) == 0)
                    android.util.Log.w("UA", "NAVHOLD target=" + z + " live=" + live
                            + (drift ? " DRIFT applied=" + ok : " ok"));
            } catch (Throwable t) { }
            try { new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this, NAV_HOLD_MS); }
            catch (Throwable t) { navHolding = false; }
        }
    }

    // ---- navigation zoom tiles ---------------------------------------------
    //
    // Two tiles, plus and minus, sitting above the speed badge and styled like
    // Maps' own navigation buttons. They are added to the DECOR VIEW, not into
    // the navigation layout: Maps' view DSL rebinds its own subtree constantly
    // and silently discards anything injected there, which defeated an earlier
    // attempt on this project. The decor view is the Activity's, so our tile
    // survives. Measured: a test tile added this way rendered and persisted
    // across the whole navigation session.
    public static final String KEY_NAV_ZOOM = "nav_zoom_buttons";
    public static volatile boolean NAV_ZOOM_BUTTONS = navZoomPatched();

    public static boolean navZoomEnabled(Context c) {
        return navZoomPatched() && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NAV_ZOOM, true);
    }

    public static void setNavZoomEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NAV_ZOOM, on).commit();
        NAV_ZOOM_BUTTONS = on && navZoomPatched();
    }

    static java.util.List<android.view.View> rootViews() {
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            Object inst = wmg.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field f = wmg.getDeclaredField("mViews");
            f.setAccessible(true);
            Object res = f.get(inst);
            if (res instanceof java.util.List) return (java.util.List<android.view.View>) res;
        } catch (Throwable t) { }
        return java.util.Collections.emptyList();
    }

    private static int navContainerId;

    /** Resolve "nav_container" to an int ONCE. The first version compared
     *  getResourceEntryName(id) against a string for every view carrying an id,
     *  on every one-second tick -- a resource-table lookup per view per second
     *  across the whole tree. */
    /** Resolve an id by name, trying the qualified spellings too. Returns 0 if
     *  the name cannot be resolved -- which DOES happen: on a Samsung SM-F766U1
     *  running the merged universal APK this returned 0 for "nav_container"
     *  every time, while the same build resolved it fine on the emulator from
     *  split APKs. Nothing downstream may depend on it. */
    static int idOf(android.view.View v, String name) {
        try {
            android.content.res.Resources res = v.getResources();
            String pkg = v.getContext().getPackageName();
            int id = res.getIdentifier(name, "id", pkg);
            if (id == 0) id = res.getIdentifier(pkg + ":id/" + name, null, null);
            if (id == 0) id = res.getIdentifier("com.google.android.apps.maps:id/" + name, null, null);
            return id;
        } catch (Throwable t) { return 0; }
    }

    /** Deliberately takes no name: the resolved id is cached in a single static,
     *  so a second caller with a different name would silently get this one. */
    /** Depth-first search for a shown view with this id. */
    static android.view.View findViewNamed(android.view.View v, int id) {
        if (id == 0) return null;
        try { if (v.getId() == id && v.isShown()) return v; } catch (Throwable t) { }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View r = findViewNamed(g.getChildAt(i), id);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static int navFabId;

    /** One button of Maps' own right-hand nav stack. It is built from the SAME
     *  fab mask as our tiles, so its view box has the same transparent padding
     *  and aligning view-to-view puts our rows exactly on its rows. */
    static android.view.View findNavFab(android.view.View decor) {
        if (navFabId == 0) navFabId = idOf(decor, "nav_search_fab_button");
        return findViewNamed(decor, navFabId);
    }

    static android.view.View findNavContainer(android.view.View v) {
        int want = navContainerId;
        if (want == 0) {
            want = navContainerId = idOf(v, "nav_container");
            if (want == 0) return null;
        }
        try {
            if (v.getId() == want && v.isShown()) return v;
        } catch (Throwable t) { }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View r = findNavContainer(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    /** The speed badge, found by its own unit label, so the tiles sit above whatever
     *  Maps actually drew rather than at a guessed offset. */
    static android.view.View findSpeedBadge(android.view.View v) {
        if (v instanceof android.widget.TextView) {
            CharSequence t = ((android.widget.TextView) v).getText();
            if (t != null) {
                String s2 = t.toString().trim().toLowerCase(java.util.Locale.US);
                // "km/h" but also km/t, km/tim, km/u ... plus mph. Locale-safe enough
                // without carrying a table of every unit string Maps ships.
                if ((s2.startsWith("km/") || "mph".equals(s2)) && v.isShown()) {
                    speedUnit = (android.widget.TextView) v;   // its colour = the live nav scheme
                    return v;                                  // the LABEL; badgeCard() finds the card
                }
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View r = findSpeedBadge(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    /** The window's top on screen: below the status bar when the window is not drawn behind it. */
    static int decorTop(android.view.View decor) {
        int[] o = new int[2];
        decor.getLocationOnScreen(o);
        return o[1];
    }

    /** The badge CARD, found by walking up from the "mph" label to the largest
     *  ancestor that is still badge-sized.
     *
     *  Taking the label's immediate parent is not stable: which view that is
     *  depends on what the badge is currently showing. It already put the column
     *  116px too far right once (fixed by pinning the left to the gutter), and
     *  then put it 200px too LOW -- the tiles landed on top of the speedometer --
     *  because the parent it found that time sat at y=2126 rather than the card's
     *  1926. Walking up to the card itself fixes both axes at the source. */
    static android.view.View badgeCard(android.view.View label, android.view.View decor) {
        android.view.View best = label;
        int maxW = decor.getWidth() / 2, maxH = decor.getHeight() / 4;
        if (maxW <= 0 || maxH <= 0) return best;
        android.view.ViewParent p = label.getParent();
        while (p instanceof android.view.View) {
            android.view.View v = (android.view.View) p;
            if (v == decor || v.getWidth() > maxW || v.getHeight() > maxH) break;
            best = v;
            p = v.getParent();
        }
        return best;
    }

    /** The speed badge's unit label, kept so the tiles can take their colours from
     *  the scheme Maps ACTUALLY drew. Navigation has its own colour scheme,
     *  independent of dark_mode (tracks.md 6aa: Automatic = DAY in daylight), so
     *  keying the tiles off our own BLACK flag gets it wrong whenever the two
     *  disagree -- e.g. Black off, Dark on, driving at noon. */
    static android.widget.TextView speedUnit;

    /** True when the nav screen is on a dark scheme, decided by the brightness of
     *  the text Maps rendered rather than by any preference of ours. */
    static boolean navDarkScheme() {
        android.widget.TextView u = speedUnit;
        if (u == null) return BLACK;
        try {
            int c = u.getCurrentTextColor();
            int lum = (((c >> 16) & 0xff) * 299 + ((c >> 8) & 0xff) * 587 + (c & 0xff) * 114) / 1000;
            return lum > 0x80;                    // light text => dark background
        } catch (Throwable t) { return BLACK; }
    }

    /** Maps' own fab mask pair, so our tiles carry the SAME halo as the
     *  neighbouring nav buttons instead of a Material elevation shadow that only
     *  approximates it. Both are 192x192 pure-black LA PNGs (measured): the
     *  face's alpha is a solid 168px disc with 12px padding, tinted at runtime;
     *  the shadow's alpha is a wider, softer disc peaking at 48% and is already
     *  black, so it is drawn untinted -- tinting would flatten its falloff.
     *
     *  Using the resources also makes the SHAPE follow Rectangle Shapes for
     *  free: the Rectangle shapes patch emits -mnc9999 variants of these same two ids,
     *  and the Activity's override Configuration selects them. */
    // The ids of the two masks for this Maps build, by number rather than
    // getIdentifier(): the MERGED universal APK (APKEditor) keeps the entries and
    // the PNG files but STRIPS their names from the resource table, so
    // getIdentifier() returns 0 on a phone running it. The patches look the names
    // up at patch time instead (Res), as Maps' own code compiles to numbers.
    static final int ID_FAB_FACE = Res.drawable_ic_qu_fab_circle, ID_FAB_SHADOW = Res.drawable_ic_qu_fab_shadow;

    /** The face plus its halo, drawn.
     *
     *  Maps' glow was measured off its own buttons: the map ramps from
     *  (31,60,90) to (133,150,176) over ~18px before the black face -- i.e. a
     *  soft blur reaching about 48% white. The two shipped masks cannot
     *  reproduce that: drawn at matching bounds the face covers all but ~4px of
     *  the shadow's ramp (a hard band), and insetting the face to show more puts
     *  the visible part on the shadow's flat plateau (a grey slab). Elevation
     *  alone is invisible on a dark map. A blurred copy of the face shape is
     *  what actually matches, and it is tunable in one number.
     *
     *  Needs a software layer -- BlurMaskFilter is ignored under hardware
     *  acceleration. */
    static final class FabBg extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float glow, corner, density;
        private final boolean round;
        private final int colour, glowColour, outlineColour;

        FabBg(float density, int colour, boolean dark, boolean round, float cornerPx) {
            this.glow = GLOW_DP * density;
            this.density = density;
            this.colour = colour;
            this.round = round;
            this.corner = cornerPx;
            // ~30%. Measured 4px out from the face edge over the same background:
            // Maps' glow lifts the map by +24, ours lifted it by +46 at 0x8C and
            // +85 at full white. Note their reading VARIES between frames (+24 to
            // +117) because map content sits behind it, so this is matched to the
            // quieter, more representative sample rather than the brightest one.
            this.glowColour = dark ? 0x4DFFFFFF : 0x4D000000;
            this.outlineColour = dark ? 0x80FFFFFF : 0x26000000;
        }

        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            android.graphics.RectF r = new android.graphics.RectF(
                    b.left + glow, b.top + glow, b.right - glow, b.bottom - glow);
            float cr = round ? r.height() / 2f : corner;
            p.setMaskFilter(new android.graphics.BlurMaskFilter(glow, android.graphics.BlurMaskFilter.Blur.NORMAL));
            p.setColor(glowColour);
            c.drawRoundRect(r, cr, cr, p);
            p.setMaskFilter(null);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(colour);
            c.drawRoundRect(r, cr, cr, p);
            // A thin bright rim sits between the glow and the face on Maps' own
            // buttons: sampling across one, the glow tops out at lum 106 and then
            // a single ~2px band reads 145 before the black face at 0. Without it
            // ours steps straight from glow to face and looks flatter.
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(OUTLINE_DP * density);
            p.setColor(outlineColour);
            c.drawRoundRect(r, cr, cr, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
        }

        public void setAlpha(int a) { p.setAlpha(a); }
        public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static android.graphics.drawable.Drawable fabBackground(Context ctx, int colour, boolean dark) {
        try {
            android.content.res.Resources res = ctx.getResources();
            String pkg = ctx.getPackageName();
            maskOk = Boolean.TRUE;
            float d = res.getDisplayMetrics().density;
            return new FabBg(d, colour, dark, !RECT, RECT ? r() : 0f);
        } catch (Throwable t) { maskOk = Boolean.FALSE; return null; }
    }

    /** Null until the first tile is built. */
    static Boolean maskOk;

    /** The view box for one tile. With the mask it is the 64dp canvas, whose
     *  face draws at 56dp; without it our own shape fills the view, so the view
     *  must BE 56dp or the tile comes out a full 8dp larger than Maps' buttons --
     *  which is exactly how it looked on the phone once the mask failed to load. */
    static int tileSide(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        return Math.round((Boolean.FALSE.equals(maskOk) ? FACE_DP : CANVAS_DP) * d);
    }

    static int tilePad(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        return Boolean.FALSE.equals(maskOk) ? 0 : Math.round(PAD_DP * d);
    }

    // Same size as the neighbouring nav buttons, not smaller. Those controls use
    // a 64dp mask canvas (fab-circle-square.py FAB_DP), and the mask's face is
    // 168/192 of its canvas, so the VISIBLE face is 56dp. Sizing our view to the
    // same 64dp canvas therefore gives an identical face, an identical corner
    // radius (it is baked into the same PNG) and an identical halo.
    static final float FACE_DP = 56f;                       // same as Maps' nav buttons
    static final float MASK_DP = FACE_DP * 192f / 168f;     // 64: canvas giving a 56dp face
    /** Unused now that the halo comes from elevation, as Maps' own buttons do.
     *  Kept at 0 so the view box is exactly the mask canvas (face = 56dp). */
    /** Blur radius = the halo's width. MEASURED off Maps' own buttons: their glow
     *  runs x=866..881 before the face at 882, i.e. exactly 16px, which at this
     *  density is 6.1dp. 7dp put ours at ~18px and read as too much bloom. */
    static final float GLOW_DP = 6f;
    /** The thin bright rim at the face's edge -- ~2px on Maps' buttons. */
    static final float OUTLINE_DP = 0.8f;
    static final float RIM_DP = GLOW_DP;
    // FabBg draws the face inset by the glow, so the view box is face + glow on
    // each side -- NOT the mask canvas plus glow, which made the face 64dp
    // instead of 56 and the boxes visibly too big.
    static final float CANVAS_DP = FACE_DP + 2f * GLOW_DP;  // 70dp -> 56dp face
    static final float PAD_DP = (CANVAS_DP - FACE_DP) / 2f;

    /** The reset icon, drawn rather than taken from a font.
     *
     *  U+21BA rendered with the gap off-centre to the right and a thin, spiky
     *  arrowhead pointing up-left, which reads as tilted next to the flat "+"
     *  and "-". Drawing it gives an even stroke that matches their weight, a
     *  gap centred exactly at twelve o'clock, and a solid arrowhead. Bounds are
     *  ignored apart from their centre, so it can be set as a FILL foreground
     *  and still stay the right size.
     *
     *  Named class, not anonymous: d8 NPEs on anonymous classes in this build. */
    static final class ResetIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint stroke =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint fill =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path head = new android.graphics.Path();
        private final float d;

        ResetIcon(float density, int colour) {
            this.d = density;
            stroke.setColor(colour);
            stroke.setStyle(android.graphics.Paint.Style.STROKE);
            stroke.setStrokeWidth(3.4f * density);
            stroke.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            fill.setColor(colour);
            fill.setStyle(android.graphics.Paint.Style.FILL);
        }

        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), r = 10.5f * d;
            // Canvas angles: 0 = 3 o'clock, -90 = 12 o'clock. A 70-degree gap
            // centred on 12 o'clock means the arc runs -55 clockwise by 290.
            android.graphics.RectF oval = new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(oval, -55f, 290f, false, stroke);

            double end = Math.toRadians(-55f + 290f);            // where the stroke stops
            float ex = cx + r * (float) Math.cos(end), ey = cy + r * (float) Math.sin(end);
            float tx = -(float) Math.sin(end), ty = (float) Math.cos(end);   // clockwise tangent
            float nx = -ty, ny = tx;
            float a = 4.6f * d;
            head.reset();
            head.moveTo(ex + tx * a * 1.5f, ey + ty * a * 1.5f);  // tip, pointing into the gap
            head.lineTo(ex + nx * a, ey + ny * a);
            head.lineTo(ex - nx * a, ey - ny * a);
            head.close();
            c.drawPath(head, fill);
        }

        public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
        public void setColorFilter(android.graphics.ColorFilter cf) {
            stroke.setColorFilter(cf); fill.setColorFilter(cf);
        }
        public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** @param glyph the character to draw, or null for the drawn reset icon. */
    static android.view.View tile(Context ctx, String glyph, float dx) {
        int side = tileSide(ctx);
        android.widget.TextView t = new android.widget.TextView(ctx);
        if (glyph != null) t.setText(glyph);
        t.setGravity(android.view.Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 32f);   // scales with the 56dp face
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        boolean dark = navDarkScheme();
        t.setTextColor(dark ? 0xFFFFFFFF : 0xFF1F1F1F);
        // Pure black only where the Black theme has already made the neighbouring
        // nav buttons pure black; Maps' own dark nav scheme uses a grey surface,
        // and matching it is the whole point of sitting in that button column.
        int colour = dark ? (BLACK ? 0xFF000000 : 0xFF202124) : 0xFFFFFFFF;
        android.graphics.drawable.Drawable fab = fabBackground(ctx, colour, dark);
        if (fab != null) {
            t.setBackground(fab);
            // BlurMaskFilter is ignored under hardware acceleration.
            t.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null);
        } else {                           // fallback: our own shape + a Material shadow
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            bg.setColor(colour);
            bg.setCornerRadius(RECT ? r() : side / 2f);
            t.setBackground(bg);
            t.setElevation(6f * ctx.getResources().getDisplayMetrics().density);
        }
        t.setOnClickListener(new ZoomClick(dx));
        if (glyph == null) {
            // FILL gravity is fine: ResetIcon uses only the centre of its bounds.
            t.setForeground(new ResetIcon(ctx.getResources().getDisplayMetrics().density,
                                          dark ? 0xFFFFFFFF : 0xFF1F1F1F));
        }
        t.setContentDescription(dx > 0 ? "Zoom in" : dx < 0 ? "Zoom out" : "Reset zoom");
        return t;
    }

    /** Power Saving Options > Open without locking: a tile like the zoom ones, a battery saver icon on it. */
    static android.view.View powerTile(Context ctx) {
        android.view.View t = tile(ctx, "", 0f);
        t.setOnClickListener(new PowerSaving.OpenClick());
        t.setForeground(new BatteryIcon(ctx.getResources().getDisplayMetrics().density,
                                        navDarkScheme() ? 0xFFFFFFFF : 0xFF1F1F1F));
        t.setContentDescription("Power saving screen");
        return t;
    }

    /**
     * Android's battery saver icon -- a battery outline with a plus -- drawn with the
     * reset icon's stroke so the tiles match. Only the centre of the bounds is used.
     * Named class, not anonymous: d8 NPEs on anonymous classes in this build.
     */
    static final class BatteryIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint stroke =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint fill =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float d;

        BatteryIcon(float density, int colour) {
            this.d = density;
            stroke.setColor(colour);
            stroke.setStyle(android.graphics.Paint.Style.STROKE);
            stroke.setStrokeWidth(2.6f * density);
            stroke.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            fill.setColor(colour);
            fill.setStyle(android.graphics.Paint.Style.FILL);
        }

        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY() + 1.5f * d;
            float w = 14f * d, h = 22f * d;
            android.graphics.RectF body = new android.graphics.RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            c.drawRoundRect(body, 2.5f * d, 2.5f * d, stroke);
            c.drawRoundRect(new android.graphics.RectF(cx - 3.5f * d, body.top - 3.5f * d, cx + 3.5f * d, body.top),
                    1f * d, 1f * d, fill);
            float p = 3.6f * d;
            c.drawLine(cx - p, cy, cx + p, cy, stroke);
            c.drawLine(cx, cy - p, cx, cy + p, stroke);
        }

        public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
        public void setColorFilter(android.graphics.ColorFilter cf) {
            stroke.setColorFilter(cf); fill.setColorFilter(cf);
        }
        public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static final class ZoomClick implements android.view.View.OnClickListener {
        final float dx;                        // 0 = reset to Maps' automatic zoom
        ZoomClick(float dx) { this.dx = dx; }
        public void onClick(android.view.View v) {
            if (dx == 0f) navZoomReset(); else navZoomStep(dx);
        }
    }

    /** LayoutParams with the leading margin that produces our visible gap.
     *  A helper, not an anonymous subclass: d8 NPEs on anonymous classes here. */
    static android.widget.LinearLayout.LayoutParams lmargin(int side, int gap) {
        android.widget.LinearLayout.LayoutParams p =
                new android.widget.LinearLayout.LayoutParams(side, side);
        p.topMargin = gap;
        return p;
    }

    static android.view.View navTiles;
    /** What the column was built with, so a change of either switch rebuilds it. */
    private static boolean navTilesZoom, navTilesPower;

    private static int navAttachTries;
    /** Where the tiles last sat. The speed badge we position against is not in
     *  the view tree until ~3s into guidance -- measured -- so waiting for it
     *  made the tiles appear noticeably after the rest of the nav chrome. With a
     *  remembered position they go up immediately and are corrected in place if
     *  the badge turns out to be somewhere else. */
    private static int lastLeft = -1, lastBottom = -1;

    static final String KEY_TILE_LEFT = "nav_tile_left", KEY_TILE_BOTTOM = "nav_tile_bottom";

    /** Remember it across process restarts too, so the FIRST navigation of a
     *  session is instant rather than the second. Only ever written from a
     *  badge-derived position, never from the cached guess. */
    static void savePlacement(Context c, int left, int bottom) {
        try {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
             .putInt(KEY_TILE_LEFT, left).putInt(KEY_TILE_BOTTOM, bottom).apply();
        } catch (Throwable t) { }
    }

    static void loadPlacement(Context c) {
        try {
            android.content.SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int l = sp.getInt(KEY_TILE_LEFT, -1), b = sp.getInt(KEY_TILE_BOTTOM, -1);
            if (l >= 0 && b > 0) { lastLeft = l; lastBottom = b; }
        } catch (Throwable t) { }
    }
    // Landscape is decided from the DECOR's own width/height, never from
    // Configuration.orientation: wrap() used to give every Activity a full copy of
    // the configuration as its override, which froze that field (issue #48, fixed
    // there). Measured then: after a real rotation the orientation field compared
    // EQUAL and the re-attach never fired. The decor is the screen either way.
    private static boolean navLandscape;

    static void attachTiles(android.view.ViewGroup decor) {
        if (navTiles != null && navTiles.getParent() == decor) { repositionTiles(decor); return; }
        Context ctx = decor.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        // The mask has its own transparent padding, so the VIEW is bigger than the
        // 46dp face it draws. Every margin below is therefore corrected by `pad`,
        // so what lines up on screen is the visible face, not the view box.
        // Same grid as Maps' own nav button column, measured off the screen:
        // faces 146px apart vertically (21dp) and 53px (20dp) in from the screen
        // edge. Ours mirrors that margin on the left, so the two columns sit on
        // the same rhythm instead of ours being tighter and closer to the edge.
        // Probe the mask BEFORE sizing anything: fabBackground() is what
        // discovers whether the mask is loadable on this install, and the view
        // box depends on the answer (64dp canvas with it, 56dp without).
        if (maskOk == null) fabBackground(ctx, 0xFF000000, true);
        int pad    = tilePad(ctx);
        int side   = tileSide(ctx);
        int vgap   = Math.round(21f * d);                      // face-to-face gap, as theirs
        // 16dp, matching the SPEED BADGE directly below us -- not the 20dp the
        // right-hand stack uses. Maps' own layout is not symmetric: measured,
        // the badge's face starts at x=43 (16dp) while that stack sits ~20dp in
        // from the right edge. The badge is the control in OUR column, so it
        // governs x; the stack opposite governs the row rhythm (y) instead.
        int gutter = Math.round(16f * d);
        int gap    = Math.max(0, vgap - 2 * pad);              // margin -> that visible gap
        android.view.View label = findSpeedBadge(decor);   // first: it sets speedUnit, which tile() reads
        android.view.View badge = label == null ? null : badgeCard(label, decor);
        // LANDSCAPE puts the column beside Maps' own buttons down the right-hand
        // side instead: reset level with the compass, + with search, - with
        // sound. On the left there is only ~100dp between the speed badge and
        // the turn card, so a column there drew over the card, and the row that
        // replaced it hung into the display-cutout band (both measured).
        boolean land = decor.getWidth() > decor.getHeight();
        int[] beside = land ? besideStack(decor, side) : null;
        // The badge is what we position against AND what tells us the colour
        // scheme, and it is not necessarily laid out on the tick that first sees
        // nav_container. Give it a few seconds rather than silently settling for
        // the guessed position and the wrong colours -- and in landscape Maps'
        // buttons the same.
        boolean haveCached = lastLeft >= 0 && lastBottom > 0;
        boolean waitBadge = (label == null || decor.getHeight() <= 0) && !haveCached;
        if ((waitBadge || (land && beside == null)) && navAttachTries < 5) {
            navAttachTries++; return;
        }
        ClipColumn col = new ClipColumn(ctx);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        boolean zoom = NAV_ZOOM_BUTTONS, power = PowerSaving.navButton();
        java.util.List<android.view.View> tiles = new java.util.ArrayList<>();
        // Top to bottom reset / + / -: "+" is the one nearer the top, as on Maps' own controls.
        // Power saving (Open without locking) goes on top of them in portrait, and below them
        // in landscape, where the column starts level with Maps' topmost button.
        if (power && !land) tiles.add(powerTile(ctx));
        if (zoom) {
            tiles.add(tile(ctx, null, 0f));                    // null glyph -> the drawn ResetIcon
            tiles.add(tile(ctx, "+", +1f));
            tiles.add(tile(ctx, "\u2212", -1f));
        }
        if (power && land) tiles.add(powerTile(ctx));
        if (tiles.isEmpty()) return;
        for (int i = 0; i < tiles.size(); i++) {
            col.addView(tiles.get(i), i == 0 ? new android.widget.LinearLayout.LayoutParams(side, side) : lmargin(side, gap));
        }
        int rows = tiles.size();

        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        if (land) {
            if (beside == null) beside = besideGuess(decor, side);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
            lp.leftMargin = beside[0]; lp.topMargin = beside[1];
        } else {
            lp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.START;
            // LEFT is a fixed 16dp gutter, NOT taken from the badge. findSpeedBadge
            // returns the parent of the "mph" label, and which view that is depends
            // on what the badge is currently showing -- with the speed-limit sign up
            // it can be an inner container indented well inside the card. Measured:
            // the badge card's own left edge is 16dp, exactly this gutter, so this
            // is both the correct alignment and a stable one. Observed failure: a
            // re-attach mid-navigation landed the column at left=158 instead of 42.
            int left = gutter - pad, bottom = Math.round(150f * d);
            int step = side + gap;                               // one row of the grid
            if (badge != null && decor.getHeight() > 0) {
                int[] at = new int[2]; badge.getLocationOnScreen(at);
                at[1] -= decorTop(decor);                        // the window need not start at the screen's top
                // at[1] is the badge's VIEW top, which carries the same transparent
                // mask padding our own views do -- so the margin between the two
                // VIEW boxes that yields a 21dp visible gap is `gap`, not
                // `vgap - pad`. Getting that wrong sat the column ~14px high and is
                // why its rows did not line up with the stack opposite.
                int b = decor.getHeight() - at[1] + gap;
                int lo = Math.round(80f * d), hi = Math.round(decor.getHeight() * 0.7f);
                if (b >= lo && b <= hi) bottom = b;
            }
            // Phase-lock onto Maps' own button stack so the two columns share rows.
            // Only the phase is taken, not the row index: we do not need to know
            // which button was found, just where its grid falls.
            android.view.View fab = findNavFab(decor);
            if (fab != null && fab.getHeight() > 0 && step > 0) {
                int[] fat = new int[2]; fab.getLocationOnScreen(fat);
                fat[1] -= decorTop(decor);
                int colTop = decor.getHeight() - bottom - (rows * side + (rows - 1) * gap);
                int delta = ((fat[1] - colTop) % step + step) % step;
                if (delta > step / 2) delta -= step;             // nearest row, either way
                if (Math.abs(delta) <= gap) bottom -= delta;     // only a nudge, never a jump
            }
            if (badge == null && haveCached) { left = lastLeft; bottom = lastBottom; }
            if (badge != null && (left != lastLeft || bottom != lastBottom)) savePlacement(ctx, left, bottom);
            lastLeft = left; lastBottom = bottom;
            lp.leftMargin = left; lp.bottomMargin = bottom;
        }
        decor.addView(col, lp);
        navTiles = col;
        navTilesZoom = zoom;
        navTilesPower = power;
        watchCovers(decor);
        navLandscape = land;
        navAttachTries = 0;   // so a LATER attach (rotation -> new decor) waits for the badge too
        if (NAV_TRACE) android.util.Log.w("UA", "NAVZOOM tiles attached at left=" + lp.leftMargin
                + (land ? " top=" + lp.topMargin + " landscape, beside Maps' buttons"
                        : " bottom=" + lp.bottomMargin
                          + (badge == null ? " (no speed badge found, using fallback)" : " (above the speed badge)")));
    }

    /** Landscape: where the column goes -- one column in from Maps' own buttons down the
     *  right-hand side (compass, search, sound), row for row, the faces as far apart across as
     *  they are down (Maps' grid: 56dp faces 21dp apart). {left, top} in the decor, or null
     *  while those buttons are not laid out. */
    static int[] besideStack(android.view.ViewGroup decor, int side) {
        android.graphics.Rect top = findNavStack(decor);
        if (top == null) return null;
        int step = Math.round((FACE_DP + 21f) * decor.getResources().getDisplayMetrics().density);
        int left = top.centerX() - step - side / 2, y = top.centerY() - side / 2;
        return left < 0 || y < 0 ? null : new int[] { left, y };
    }

    /** Those buttons not found: where they would put the column. Maps keeps them ~20dp in from
     *  the right of its content (measured); the height is a guess, which repositionTiles()
     *  corrects as soon as they turn up. */
    static int[] besideGuess(android.view.ViewGroup decor, int side) {
        float d = decor.getResources().getDisplayMetrics().density;
        int right = decor.getWidth(), top = 0;
        try {
            android.view.WindowInsets wi = decor.getRootWindowInsets();
            if (wi != null && android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = wi.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                right -= in.right; top = in.top;
            } else if (wi != null) {
                int[] in = barInsets(wi, false);
                right -= in[2]; top = in[1];
            }
        } catch (Throwable t) { }
        int cx = right - Math.round((20f + FACE_DP / 2f) * d), cy = top + Math.round((24f + FACE_DP / 2f) * d);
        int step = Math.round((FACE_DP + 21f) * d);
        return new int[] { Math.max(0, cx - step - side / 2), Math.max(0, cy - side / 2) };
    }

    /** Maps' buttons down the right-hand side, found by shape: idOf() is 0 for every name on a
     *  merged install (names stripped). The biggest set of squares the size of Maps' nav buttons
     *  sharing one left edge, right of the middle and above the trip sheet; their top one, in the
     *  decor. Null until at least two are laid out. */
    static android.graphics.Rect findNavStack(android.view.ViewGroup decor) {
        java.util.List<android.graphics.Rect> sq = new java.util.ArrayList<>();
        int[] o = new int[2];
        decor.getLocationOnScreen(o);
        int size = Math.round(MASK_DP * decor.getResources().getDisplayMetrics().density);
        collectSquares(decor, size, decor.getWidth(), decor.getHeight(), o, sq);
        android.graphics.Rect best = null;
        int most = 1;
        for (android.graphics.Rect r : sq) {
            int n = 0;
            android.graphics.Rect top = r;
            for (android.graphics.Rect s : sq) {
                if (Math.abs(s.left - r.left) > 4) continue;
                n++;
                if (s.top < top.top) top = s;
            }
            // a button's own inner view makes a second, narrower column: the rightmost wins a tie,
            // and either gives the same centres
            if (n > most || (n == most && best != null && top.left > best.left)) { most = n; best = top; }
        }
        return best;
    }

    private static void collectSquares(android.view.View v, int size, int w, int h, int[] o,
                                       java.util.List<android.graphics.Rect> out) {
        if (v == navTiles || v.getVisibility() != android.view.View.VISIBLE || v.getAlpha() < 0.1f) return;
        int vw = v.getWidth(), vh = v.getHeight();
        if (Math.abs(vw - size) <= size / 6 && Math.abs(vh - vw) <= size / 16) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            int x = at[0] - o[0], y = at[1] - o[1];
            if (x + vw / 2 > w / 2 && y + vh < h * 0.8f) {
                boolean seen = false;          // a button and a view filling it share one box
                for (android.graphics.Rect s : out) seen |= Math.abs(s.left - x) <= 2 && Math.abs(s.top - y) <= 2;
                if (!seen) out.add(new android.graphics.Rect(x, y, x + vw, y + vh));
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectSquares(g.getChildAt(i), size, w, h, o, out);
        }
    }

    /** Remove the tiles but keep navZoom and NAV_CAM, so the held zoom survives. */
    static void hideTiles() {
        unwatchCovers();
        android.view.View t = navTiles;
        navTiles = null;
        if (t == null) return;
        try {
            android.view.ViewParent p = t.getParent();
            if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(t);
        } catch (Throwable th) { }
        speedUnit = null;
        navAttachTries = 0;
    }

    /** Once the speed badge finally appears, move the tiles onto it if the
     *  position we guessed from the cache was wrong. */
    static void repositionTiles(android.view.ViewGroup decor) {
        try {
            if (navLandscape) {            // follow Maps' buttons, e.g. when the turn card grows
                int[] at = besideStack(decor, tileSide(decor.getContext()));
                android.view.ViewGroup.LayoutParams lp0 = navTiles.getLayoutParams();
                if (at == null || !(lp0 instanceof android.widget.FrameLayout.LayoutParams)) return;
                android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) lp0;
                if (Math.abs(lp.leftMargin - at[0]) <= 2 && Math.abs(lp.topMargin - at[1]) <= 2) return;
                lp.leftMargin = at[0]; lp.topMargin = at[1];
                navTiles.setLayoutParams(lp);
                return;
            }
            android.view.View lbl = findSpeedBadge(decor);
            if (lbl == null || decor.getHeight() <= 0) return;
            android.view.View card = badgeCard(lbl, decor);
            float d = decor.getContext().getResources().getDisplayMetrics().density;
            int pad = tilePad(decor.getContext());
            int gap = Math.max(0, Math.round(21f * d) - 2 * pad);
            int[] at = new int[2]; card.getLocationOnScreen(at);
            at[1] -= decorTop(decor);
            int b = decor.getHeight() - at[1] + gap;
            int lo = Math.round(80f * d), hi = Math.round(decor.getHeight() * 0.7f);
            if (b < lo || b > hi) return;
            android.view.ViewGroup.LayoutParams lp0 = navTiles.getLayoutParams();
            if (!(lp0 instanceof android.widget.FrameLayout.LayoutParams)) return;
            android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) lp0;
            if (Math.abs(lp.bottomMargin - b) <= 2) return;      // already right
            lp.bottomMargin = b; lastBottom = b;
            navTiles.setLayoutParams(lp);
        } catch (Throwable t) { }
    }

    static void detachTiles() {
        unwatchCovers();
        android.view.View t = navTiles;
        navTiles = null;
        if (t == null) return;
        try {
            android.view.ViewParent p = t.getParent();
            if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(t);
        } catch (Throwable th) { }
        navZoom = null;
        navApply(null);          // clear the override BEFORE dropping the controller
        speedUnit = null;        // a static View reference would pin the Activity
        navAttachTries = 0;
        NAV_CAM = null;          // blyt.k() republishes on the next session
    }

    // ---- Maps' panels slide over its own controls; ours sit on the window's top layer ----------------
    // Navigation's trip sheet pulled up covers Maps' speedometer and buttons, but left our tiles floating
    // on top of it (reported with the sheet up). The tiles cannot sit inside Maps' layout (its view DSL
    // throws foreign children out), so they act covered instead: frame by frame they are drawn, and take
    // taps, only above the top edge of a panel sliding over them -- the sheet sits over them as it does
    // over Maps' search and compass buttons.
    private static final java.util.List<java.lang.ref.WeakReference<android.view.View>> coverViews = new java.util.ArrayList<>();
    private static java.lang.ref.WeakReference<android.view.ViewGroup> coverDecor = new java.lang.ref.WeakReference<>(null);
    private static android.view.ViewTreeObserver.OnPreDrawListener coverWatch;

    /** The tiles' column: drawn and touchable only above [visible] px from its top (-1 = all of it). */
    static final class ClipColumn extends android.widget.LinearLayout {
        int visible = -1;

        ClipColumn(Context c) { super(c); }

        /** A touch on the covered part belongs to the panel over it, which Android offers it to next. */
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            if (visible >= 0 && e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && e.getY() >= visible) return false;
            return super.dispatchTouchEvent(e);
        }
    }

    private static void watchCovers(android.view.ViewGroup decor) {
        unwatchCovers();
        coverWatch = () -> { coverCheck(); return true; };
        decor.getViewTreeObserver().addOnPreDrawListener(coverWatch);
        coverDecor = new java.lang.ref.WeakReference<>(decor);
        findCovers(decor);
    }

    private static void unwatchCovers() {
        android.view.ViewGroup d = coverDecor.get();
        if (d != null && coverWatch != null) {
            try { d.getViewTreeObserver().removeOnPreDrawListener(coverWatch); } catch (Throwable t) { }
        }
        coverWatch = null;
        coverDecor = new java.lang.ref.WeakReference<>(null);
        coverViews.clear();
    }

    /** From the ticker: the panels that could slide over the tiles -- a painted background, at least a
     *  third of the window wide and a sixth tall, and not the window itself (the map, its frames). */
    static void findCovers(android.view.ViewGroup decor) {
        coverViews.clear();
        int w = decor.getWidth(), h = decor.getHeight();
        if (w <= 0 || h <= 0) return;
        int[] at = new int[2];
        decor.getLocationOnScreen(at);
        collectCovers(decor, w, h, at[1], new int[2]);
    }

    /**
     * @param top the window's own top on screen. Positions are taken relative to it: a
     * window that does not start at the top of the screen (not drawn behind the status
     * bar) otherwise counted ITSELF as a panel over the tiles, and they were clipped away
     * entirely -- seen as zoom tiles that never appeared.
     */
    private static void collectCovers(android.view.View v, int w, int h, int top, int[] at) {
        if (v == navTiles || v.getVisibility() != android.view.View.VISIBLE) return;
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (bg != null && v.getWidth() >= w * 0.3f && v.getHeight() >= h / 6f && painted(bg)) {
            v.getLocationOnScreen(at);
            boolean window = v.getParent() == null || v.getRootView() == v
                    || (at[1] - top <= h * 0.05f && v.getHeight() >= h * 0.9f);
            if (!window) {
                coverViews.add(new java.lang.ref.WeakReference<>(v));
                if (NAV_TRACE) android.util.Log.w("UA", "NAVZOOM cover candidate " + v.getClass().getName()
                        + " at " + at[0] + "," + at[1] + " " + v.getWidth() + "x" + v.getHeight());
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectCovers(g.getChildAt(i), w, h, top, at);
        }
    }

    /** A background that paints something: not a see-through colour, not a bare touch ripple. */
    private static boolean painted(android.graphics.drawable.Drawable bg) {
        if (bg instanceof android.graphics.drawable.ColorDrawable) {
            return android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) >= 128;
        }
        if (bg instanceof android.graphics.drawable.RippleDrawable) {
            android.graphics.drawable.RippleDrawable r = (android.graphics.drawable.RippleDrawable) bg;
            for (int i = 0; i < r.getNumberOfLayers(); i++) if (r.getId(i) != android.R.id.mask) return true;
            return false;
        }
        return bg.getAlpha() > 0;
    }

    /** Every frame: cut the tiles off at the top edge of any of those panels lying over them. */
    private static void coverCheck() {
        if (!(navTiles instanceof ClipColumn)) return;
        ClipColumn tiles = (ClipColumn) navTiles;
        if (tiles.getWidth() == 0) return;
        int[] at = new int[2];
        tiles.getLocationOnScreen(at);
        int left = at[0], top = at[1], right = left + tiles.getWidth(), bottom = top + tiles.getHeight();
        int edge = Integer.MAX_VALUE;
        for (java.lang.ref.WeakReference<android.view.View> r : coverViews) {
            android.view.View v = r.get();
            if (v == null || !v.isShown() || v.getAlpha() < 0.5f) continue;
            v.getLocationOnScreen(at);
            if (at[0] + v.getWidth() <= left || at[0] >= right) continue;   // not across the column
            // Only a panel coming up from underneath counts: one reaching past the column's foot.
            // What the column merely sits on ends above that -- landscape's turn card, under the
            // reset tile as it is under Maps' compass.
            if (at[1] >= bottom || at[1] + v.getHeight() < bottom) continue;
            edge = Math.min(edge, at[1]);
        }
        int visible = edge == Integer.MAX_VALUE ? -1 : Math.max(0, edge - top);
        if (visible == tiles.visible) return;
        tiles.visible = visible;
        tiles.setClipBounds(visible < 0 ? null : new android.graphics.Rect(0, 0, tiles.getWidth(), visible));
        if (NAV_TRACE) android.util.Log.w("UA", "NAVZOOM tiles " + (visible < 0 ? "clear" : "covered below " + visible + "px"));
    }

    /** One second tick: show the tiles only while the navigation screen is up. */
    static final class NavTicker implements Runnable {
        public void run() {
            try {
                // Navigation is live if the camera hook fired recently. That is a
                // far more reliable signal than looking up nav_container by name,
                // which resolves to 0 on some installs (see idOf) and left the
                // tiles permanently un-attached on a real phone.
                java.util.List<android.view.View> roots = rootViews();
                boolean navUp = (android.os.SystemClock.uptimeMillis() - navCamAt) < 3000L;
                android.view.ViewGroup decor = navUp ? pickDecor(roots) : null;
                if (decor == null) navUp = false;
                // One line that answers "why are there no tiles": whether the
                // toggle is on, whether any window was enumerated at all, whether
                // the nav screen was recognised, and how big that window is.
                if (NAV_TRACE && (++navTick % 3) == 0)
                    android.util.Log.w("UA", "NAVZOOM tick enabled=" + NAV_ZOOM_BUTTONS
                            + " roots=" + roots.size() + " navContainerId=" + navContainerId
                            + " navUp=" + navUp + " tiles=" + (navTiles != null)
                            + " tries=" + navAttachTries
                            + (decor != null ? " decor=" + decor.getWidth() + "x" + decor.getHeight() : ""));
                // Power Saving Options: lower frame rate in navigation, auto-switch when idle.
                PowerSaving.navTick(decor, navUp);
                // Current locality: its own small label, stacked above the speed badge (and
                // above these tiles, in portrait) -- attached/detached independently of them.
                if (localityPatched()) Locality.navTick(decor, navUp);
                boolean power = PowerSaving.navButton();
                boolean any = NAV_ZOOM_BUTTONS || power;
                if (!any && navTiles == null) { reschedule(); return; }  // nothing to do
                boolean guidance = (android.os.SystemClock.uptimeMillis() - navCamAt) < 3000L;
                if (navUp && any && decor != null) {
                    // Maps does not recreate the navigation Activity on rotation,
                    // so the DecorView and our margins survive it. Rebuild -- and when
                    // a switch adds or removes tiles.
                    if (navTiles != null && ((decor.getWidth() > 0
                            && (decor.getWidth() > decor.getHeight()) != navLandscape)
                            || navTilesZoom != NAV_ZOOM_BUTTONS || navTilesPower != power)) {
                        android.view.ViewParent p = navTiles.getParent();
                        if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(navTiles);
                        navTiles = null;                    // keep navZoom: the override still stands
                    }
                    attachTiles(decor);
                    if (navTiles != null) findCovers(decor);
                } else if (navTiles != null) {
                    // Guidance still live but no usable window = picture-in-picture:
                    // take the tiles away without dropping the user's zoom, so it
                    // is still there when the full screen comes back.
                    if (guidance && any) hideTiles();
                    else detachTiles();                     // nav ended, or toggle off
                }
            } catch (Throwable t) { if (NAV_TRACE) android.util.Log.w("UA", "NAVZOOM tick " + t); }
            reschedule();
        }
        private void reschedule() {
            // Fast while guidance is live so a retry (badge not laid out yet)
            // costs ~150ms, not a second; slow when idle so it stays cheap.
            long ms = (android.os.SystemClock.uptimeMillis() - navCamAt) < 3000L ? 150L : 1000L;
            try { MAIN.removeCallbacks(this); MAIN.postDelayed(this, ms); } catch (Throwable t) { }
        }
    }

    /** The window to hang the tiles on: prefer one that actually contains the
     *  navigation screen (its speed badge, or nav_container when that id happens
     *  to resolve), else the largest shown window. */
    /** Below this, in dp on the SHORT edge, the window cannot be the navigation
     *  screen. Maps' picture-in-picture window is the case that matters: when you
     *  leave navigation the same Activity window shrinks to a thumbnail, the
     *  camera hook keeps firing, and the tiles were happily drawn inside it at
     *  full size -- a reset button floating over the home screen. Landscape on a
     *  phone is still ~400dp on the short edge; PiP is under 100. */
    static final float MIN_NAV_DP = 200f;

    static android.view.ViewGroup pickDecor(java.util.List<android.view.View> roots) {
        android.view.ViewGroup best = null;
        long bestArea = -1;
        for (android.view.View root : roots) {
            if (!(root instanceof android.view.ViewGroup) || !root.isShown()) continue;
            if (root.getClass().getName().indexOf("Popup") >= 0) continue;
            if (PowerSaving.isMinModeWindow(root)) continue;  // the power saving screen has its own nav_container
            try {
                float d = root.getResources().getDisplayMetrics().density;
                int shortEdge = Math.min(root.getWidth(), root.getHeight());
                if (shortEdge < MIN_NAV_DP * d) continue;      // picture-in-picture
            } catch (Throwable t) { }
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            if (navContainerId != 0 && findNavContainer(g) != null) return g;
            if (findSpeedBadge(g) != null) return g;
            long area = (long) g.getWidth() * g.getHeight();
            if (area > bestArea) { bestArea = area; best = g; }
        }
        return best;
    }

    private static int navTick;
    private static boolean navTickerStarted;
    static void startNavTicker() {
        if (navTickerStarted) return;
        navTickerStarted = true;
        try { MAIN.removeCallbacks(TICKER); MAIN.postDelayed(TICKER, 1500); }
        catch (Throwable t) { navTickerStarted = false; }
    }

    // ---- black theme: popup menus -----------------------------------------
    //
    // The overflow menu on the directions screen (and any other popup built the
    // same way) came up as a solid black rectangle in Black theme: its items are
    // all there in the view tree -- "Edit stops", "Refresh", "About these
    // results" -- but drawn black on black. With Black OFF the same popup is a
    // white sheet with dark text, so the popup follows a LIGHT theme for its
    // text while its background ends up black under our -mcc9999 variants: the
    // background has a black variant, the text colour does not.
    //
    // Fixing it at the resource layer would mean chasing whichever colour each
    // popup resolves its text from. Reading the colour the app actually rendered
    // is both simpler and self-correcting, and is scoped tightly: only windows
    // whose root is a PopupWindow's decor, and only while Black theme is on.
    /** Diagnostic: logs each label it repaints. Flip on to re-check a popup. */
    static boolean POPUP_TRACE = false;
    private static boolean popupTickerStarted;

    static void startPopupTicker() {
        if (popupTickerStarted || !BLACK) return;
        popupTickerStarted = true;
        try { new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(new PopupTicker(), 1200); }
        catch (Throwable t) { popupTickerStarted = false; }
    }

    /** Runs per FRAME, not on a slow timer. At 700 ms the menu visibly drew black
     *  and then flipped to white a moment later -- reported as the options
     *  "rendering intermittently". Checking each frame repaints it on the first
     *  frame it exists, so there is nothing to see.
     *
     *  Cheap enough to do that: when no popup is open the whole tick is iterating
     *  a handful of window roots and one string check; a popup's own tree is a
     *  dozen views. */
    static final class PopupTicker implements Runnable, android.view.Choreographer.FrameCallback {
        public void doFrame(long frameTimeNanos) { run(); }

        public void run() {
            try {
                if (BLACK) {
                    for (android.view.View root : rootViews()) {
                        if (root.getClass().getName().indexOf("Popup") < 0) continue;
                        lightenDarkText(root);
                    }
                }
            } catch (Throwable t) { }
            try { android.view.Choreographer.getInstance().postFrameCallback(this); }
            catch (Throwable t) {
                try { new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this, 50); }
                catch (Throwable t2) { popupTickerStarted = false; }
            }
        }
    }

    /** Repaint text that would be invisible on our blackened popup background.
     *  Idempotent: once a label is light it no longer matches. */
    static void lightenDarkText(android.view.View v) {
        if (v instanceof android.widget.TextView) {
            android.widget.TextView t = (android.widget.TextView) v;
            try {
                int c = t.getCurrentTextColor();
                int a = (c >>> 24) & 0xff;
                int lum = (((c >> 16) & 0xff) * 299 + ((c >> 8) & 0xff) * 587 + (c & 0xff) * 114) / 1000;
                if (a > 0x40 && lum < 0x60) {
                    if (POPUP_TRACE) android.util.Log.w("UA", "POPUP text #"
                            + Integer.toHexString(c) + " lum=" + lum + " -> light : " + t.getText());
                    t.setTextColor(0xFFE8EAED);
                }
            } catch (Throwable th) { }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) lightenDarkText(g.getChildAt(i));
        }
    }

    public static int color(int c) {
        if (!BLACK) return c;
        int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
        int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
        if (mx >= 0x4c || mx - mn >= 0x0c) return c;
        if (r == CONTAINER && g == CONTAINER && b == CONTAINER) return c;   // already ours
        int v;
        if (mx <= 0x06) v = 0x00;            // true blacks stay black
        else if (mx <= 0x10) v = CONTAINER;  // the row/card container -> visible
        else v = 0x00;                       // ground, surfaces, elevated -> black
        return (c & 0xff000000) | (v << 16) | (v << 8) | v;
    }

    /** For `new ColorStateList(states, colors)` / `new ColorDrawable(c)` call sites: the argument is remapped in place. */
    public static int[] colors(int[] a) {
        if (!BLACK || a == null) return a;
        int[] b = a.clone();
        for (int i = 0; i < b.length; i++) b[i] = color(b[i]);
        return b;
    }
    public static void setTint(Drawable d, int c) { d.setTint(color(c)); }
    public static ColorStateList valueOf(int c) { return ColorStateList.valueOf(color(c)); }
    public static void setColor(GradientDrawable g, int c) { g.setColor(color(c)); }
    public static void setColor(ColorDrawable d, int c) { d.setColor(color(c)); }
    public static void setColor(Paint p, int c) { p.setColor(color(c)); }
    public static void setBackgroundColor(View v, int c) { v.setBackgroundColor(color(c)); }
    public static void setTextColor(TextView t, int c) { t.setTextColor(color(c)); }
    public static void drawColor(Canvas cv, int c) { cv.drawColor(color(c)); }
    public static void setStatusBarColor(Window w, int c) { w.setStatusBarColor(color(c)); }
    public static void setNavigationBarColor(Window w, int c) { w.setNavigationBarColor(color(c)); }

    // ---- Outline (clipToOutline / elevation shadows) ----------------------

    public static void setRoundRect(Outline o, int l, int t, int rt, int b, float radius) { o.setRoundRect(l, t, rt, b, clamp(radius)); }
    public static void setRoundRect(Outline o, Rect rect, float radius) { o.setRoundRect(rect, clamp(radius)); }
    public static void setOval(Outline o, int l, int t, int rt, int b) {
        if (RECT) o.setRoundRect(l, t, rt, b, r()); else o.setOval(l, t, rt, b);
    }
    public static void setOval(Outline o, Rect rect) {
        if (RECT) o.setRoundRect(rect, r()); else o.setOval(rect);
    }
}
