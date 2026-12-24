package org.ungoogled.gmail;

import android.content.Context;
import android.content.res.Configuration;

/**
 * Runtime half of "Extra compact list" (issue #297). The Settings switch (off by default) does
 * nothing by itself; when it is on, every Activity's base Context gets an override Configuration
 * that selects the -mnc9999 resource variants GmailExtraCompactListPatch's resource half emits
 * (the two conversation-row layouts, one overridden dimen) -- the same "idle resource variant +
 * override Configuration" mechanism as Maps' Rectangle shapes / Black theme. Picked after a
 * runtime ViewHolder-constructor hook (the first attempt) measured no row-height change at all on
 * device and crashed on a stub class, android.support.constraint.ConstraintLayout, that only ever
 * existed at compile time. 9999 because Morphe reserves mobile codes 1000..9999 for configurations
 * patches add.
 */
public final class ExtraCompactList {
    private ExtraCompactList() {
    }

    private static final String PREFS = "UnifiedEmail";
    private static final String KEY = "ungoogled-extra-compact-list";
    private static final int MNC_COMPACT = 9999;

    public static boolean enabled(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, 0).getBoolean(KEY, false);
    }

    /** Called right before every super.attachBaseContext(context) in Gmail's AppCompatActivity base. */
    public static Context wrap(Context base) {
        try {
            if (!enabled(base)) return base;
            // All undefined except mnc and the current locale: createConfigurationContext does not
            // merge nested overrides, and losing the app's own locale choice would be a regression.
            Configuration current = base.getResources().getConfiguration();
            Configuration override = new Configuration();
            override.setLocales(current.getLocales());
            override.mnc = MNC_COMPACT;
            return base.createConfigurationContext(override);
        } catch (Throwable t) {
            return base;
        }
    }
}
