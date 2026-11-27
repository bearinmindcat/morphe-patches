package org.ungoogled.kayak;

import java.util.concurrent.ConcurrentHashMap;

/**
 * KAYAK's feature switches (the app's AppConfig, filled from KAYAK's server) with some answered here
 * instead. The app's switch reader asks {@link #override} first; null leaves the switch to the app.
 *
 * The patches add calls to the groups below to this class's static initializer, one per patch, so
 * only the switches of the patches that are on are touched.
 */
public final class Features {
    private static final ConcurrentHashMap<String, Object> OVERRIDES = new ConcurrentHashMap<>();

    private Features() {
    }

    /** The value for the switch named {@code name} (its overrideName), or null to let the app decide. */
    public static Object override(String name) {
        return name == null ? null : OVERRIDES.get(name);
    }

    private static void set(String name, boolean value) {
        OVERRIDES.put(name, value);
    }

    /** KAYAK's own analytics (Vestigo), screen snapshots, journey logging, booking-page scraping. */
    public static void noTracking() {
        set("feature.android-vestigo-tracking", false);
        set("feature.android-vestigo-no-batch", false);
        set("feature.android-vestigo-debug-data", false);
        set("feature.vestigo-snapshots-flights", false);
        set("feature.vestigo-snapshots-stays", false);
        set("feature.vestigo-snapshots-cars", false);
        set("feature.mob-flight-details-tracking", false);
        set("feature.apps-user-journey-logging", false);
        set("feature.remote-perf", false);
        set("feature.web-view-scraping", false);
        set("feature.deeplink-extra-logging", false);
        set("feature.adjust-deferred-deep-links", false);
    }

    /** Google Play's in-app review card and in-app update prompts. */
    public static void noNags() {
        set("feature.google-in-app-review-api", false);
        set("feature.android-inapp-update", false);
        set("feature.mob-feature-intro", false);
    }

    /** Partner sites open in a Custom Tab (the browser) instead of the in-app web view. */
    public static void browserTabs() {
        set("feature.android-custom-tab-clickout", true);
    }

    /** Stays and cars show the other price (per night / per day) under the total. */
    public static void dualPrices() {
        set("feature.stays-dual-pricing", true);
        set("feature.apps-cars-dual-pricing", true);
    }
}
