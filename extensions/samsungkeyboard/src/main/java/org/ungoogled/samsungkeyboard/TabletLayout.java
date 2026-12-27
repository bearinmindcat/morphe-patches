package org.ungoogled.samsungkeyboard;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/**
 * Issue #333: the keyboard decides phone vs tablet layout only by
 * {@code hasSystemFeature("com.samsung.feature.device_category_tablet")}, which no non-Galaxy device declares -- so
 * a non-Galaxy tablet always gets the phone layout and its narrower size range. In 5.9.40.75 that check sits in three
 * places (a7.f, Tt.a, CategoryLayout); the names move every build (5.9.40.48 has the same two checks as p459q7.f and
 * Mt.a), so the patch finds every call site by the feature string instead and redirects it here through
 * {@link #isTablet}. A Galaxy device answers exactly as it always did (the real hasSystemFeature short-circuits
 * first); off Galaxy, "Auto" goes by the screen's smallestScreenWidthDp, and the keyboard's own "Layout" setting
 * (added by the same patch, {@link TabletLayoutActivity}) can force Tablet or Phone for a small tablet that falls
 * under the threshold either way.
 */
public final class TabletLayout {
    private static final String FEATURE = "com.samsung.feature.device_category_tablet";
    private static final String PREFS = "org.ungoogled.samsungkeyboard";
    private static final String MODE_KEY = "tabletLayoutMode";
    private static final int TABLET_MIN_WIDTH_DP = 600;

    public static final String AUTO = "auto";
    public static final String TABLET = "tablet";
    public static final String PHONE = "phone";

    private TabletLayout() {
    }

    private static Context app() {
        try {
            return (Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static SharedPreferences prefs() {
        Context app = app();
        return app != null ? app.getSharedPreferences(PREFS, Context.MODE_PRIVATE) : null;
    }

    /** The user's "Layout" choice: "auto" (default), "tablet" or "phone". */
    public static String mode() {
        SharedPreferences prefs = prefs();
        String mode = prefs != null ? prefs.getString(MODE_KEY, AUTO) : AUTO;
        return AUTO.equals(mode) || TABLET.equals(mode) || PHONE.equals(mode) ? mode : AUTO;
    }

    /** From the Layout setting's picker: stores the choice. Takes effect once the keyboard restarts. */
    public static void setMode(String mode) {
        SharedPreferences prefs = prefs();
        if (prefs != null) prefs.edit().putString(MODE_KEY, mode).apply();
    }

    /**
     * Redirect target for every {@code hasSystemFeature(FEATURE)} call site the patch found by string. Passes any
     * other feature straight through, so a method that also checks an unrelated feature is unaffected.
     */
    public static boolean isTablet(PackageManager pm, String feature) {
        if (!FEATURE.equals(feature)) return pm.hasSystemFeature(feature);
        if (pm.hasSystemFeature(feature)) return true;
        String mode = mode();
        if (TABLET.equals(mode)) return true;
        if (PHONE.equals(mode)) return false;
        Context app = app();
        return app != null && app.getResources().getConfiguration().smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP;
    }
}
