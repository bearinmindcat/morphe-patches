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

    /**
     * Called right before every super.attachBaseContext(context) in Gmail's AppCompatActivity base --
     * AFTER AppCompatActivity's own attachBaseContext has already picked day or night (by mutating a
     * ContextThemeWrapper's override via applyOverrideConfiguration, or by hand-building one of its own
     * when the incoming context is not one) and set {@code base}'s uiMode accordingly. That mechanism
     * exists precisely because a plain nested createConfigurationContext call does not reliably compose
     * with a context's own already-applied override on every OS version -- AppCompat's own code works
     * around it by explicitly recomputing every field of its delta, uiMode included, rather than trusting
     * it to carry over from the context it wraps. Our second createConfigurationContext (for mnc) is
     * exactly the kind of extra nesting that trick exists for, so the same rule applies here: uiMode must
     * be copied explicitly, not left at Configuration's default (ConfigurationImpl.UNDEFINED, 0), or it is
     * not guaranteed to survive -- which is how "Light" theme resolved the drawer's -night colours instead
     * (issue #347). Locale is still carried for the same reason as before.
     */
    public static Context wrap(Context base) {
        try {
            if (!enabled(base)) return base;
            Configuration current = base.getResources().getConfiguration();
            Configuration override = new Configuration();
            override.setLocales(current.getLocales());
            override.uiMode = current.uiMode;
            override.mnc = MNC_COMPACT;
            return base.createConfigurationContext(override);
        } catch (Throwable t) {
            return base;
        }
    }
}
