package org.ungoogled.translate;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * Which microG-RE is installed, for microG Translate. MicroG-RE 8.0.0-dev.1 renamed its basePackageName from
 * "app.revanced" to "app.morphe" (issue #324); both ship and are in real use (7.6.x still ships as
 * app.revanced), so the vendor is picked at runtime -- app.morphe preferred -- instead of one baked in at
 * patch time.
 */
public final class MicrogVendor {
    /** basePackageName values microG-RE has shipped under, preferred (newest) first. */
    private static final String[] VENDORS = {"app.morphe", "app.revanced"};
    private static volatile String vendor;   // decided once a Context exists

    private MicrogVendor() {}

    /** Translate's Application, for code called with no Context of its own. */
    private static Context appContext() {
        try {
            return (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** As {@link #vendor()}, from a caller that already has a Context (Push.prepare, BackgroundSync: both
     * run early, before the reflection fallback can be relied on to find one). */
    static String vendor(Context c) {
        String v = vendor;
        if (v != null) return v;
        if (c == null) c = appContext();
        if (c == null) return VENDORS[0];
        PackageManager pm = c.getPackageManager();
        for (String candidate : VENDORS) {
            try {
                if (pm.getApplicationInfo(candidate + ".android.gms", 0).enabled) {
                    vendor = candidate;
                    return candidate;
                }
            } catch (Throwable ignored) {}
        }
        return VENDORS[0];
    }

    /**
     * The installed microG-RE's basePackageName: whichever of [VENDORS] is installed and enabled, app.morphe
     * preferred; the preferred one if neither is (nothing to pick between then). Not cached until a Context
     * exists to check with -- microG can be installed, swapped or updated while Translate runs.
     */
    static String vendor() {
        return vendor(null);
    }

    /** The installed microG-RE's package: app.morphe.android.gms or app.revanced.android.gms. */
    public static String packageName() {
        return vendor() + ".android.gms";
    }

    /** As {@link #packageName()}, from a caller that already has a Context. */
    public static String packageName(Context c) {
        return vendor(c) + ".android.gms";
    }

    /** microG-RE's account type (its own account authenticator, Google accounts among them). */
    public static String accountType() {
        return vendor();
    }

    /**
     * microG-RE's name for a whole Play services string in Translate's code -- the account type, its package,
     * providers, permissions, content URIs and push actions -- mirrors MicrogRe.kt's compile-time tables,
     * resolved to whichever vendor is installed (issue #324) instead of one baked in at patch time. [google]
     * unchanged if it is not one of those names (the finalize patch only calls this when it is).
     */
    public static String playServicesName(String google) {
        String v = vendor();
        String pkg = v + ".android.gms";
        switch (google) {
            case "com.google": return v;
            case "subscribedfeeds": return v + ".subscribedfeeds";
            case "com.google.android.gms": return pkg;
            case "com.google.android.gms.auth.accounts": return pkg + ".auth.accounts";
            case "com.google.android.gms.chimera": return pkg + ".chimera";
            case "com.google.android.gms.fonts": return pkg + ".fonts";
            case "com.google.android.gms.phenotype": return pkg + ".phenotype";
            case "com.google.android.c2dm.permission.RECEIVE": return v + ".android.c2dm.permission.RECEIVE";
            case "com.google.android.c2dm.permission.SEND": return v + ".android.c2dm.permission.SEND";
            case "com.google.android.providers.gsf.permission.READ_GSERVICES": return v + ".android.providers.gsf.permission.READ_GSERVICES";
            case "com.google.android.gms.permission.CAR_SPEED": return pkg + ".permission.CAR_SPEED";
            case "com.google.android.c2dm.intent.REGISTER": return v + ".android.c2dm.intent.REGISTER";
            case "com.google.android.c2dm.intent.REGISTRATION": return v + ".android.c2dm.intent.REGISTRATION";
            case "com.google.android.c2dm.intent.UNREGISTER": return v + ".android.c2dm.intent.UNREGISTER";
            case "com.google.android.c2dm.intent.RECEIVE": return v + ".android.c2dm.intent.RECEIVE";
            case "com.google.android.gcm.intent.SEND": return v + ".android.gcm.intent.SEND";
            case "com.google.iid.TOKEN_REQUEST": return v + ".iid.TOKEN_REQUEST";
            default:
                if (google.startsWith("content://com.google.android.gms.phenotype")) {
                    return "content://" + pkg + ".phenotype" + google.substring("content://com.google.android.gms.phenotype".length());
                }
                if (google.startsWith("content://com.google.android.gsf.gservices")) {
                    return "content://" + v + ".android.gsf.gservices" + google.substring("content://com.google.android.gsf.gservices".length());
                }
                if (google.startsWith("content://com.google.settings")) {
                    return "content://" + v + ".settings" + google.substring("content://com.google.settings".length());
                }
                if (google.startsWith("content://subscribedfeeds")) {
                    return "content://" + v + ".subscribedfeeds" + google.substring("content://subscribedfeeds".length());
                }
                return google;
        }
    }
}
