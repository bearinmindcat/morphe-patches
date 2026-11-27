package org.ungoogled.kayak;

/**
 * Stays show the total price with taxes and fees until the user picks another price display in the app's
 * settings. In many countries KAYAK's default is the nightly base price, without taxes and fees.
 */
public final class Prices {
    private Prices() {
    }

    /** The stays price option to use: the user's own, or the total with taxes and fees. */
    public static String stays(String picked) {
        return picked != null ? picked : "TOTAL_TAXES";
    }
}
