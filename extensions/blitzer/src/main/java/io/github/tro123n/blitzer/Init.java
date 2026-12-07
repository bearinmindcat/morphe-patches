package io.github.tro123n.blitzer;

import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;

/**
 * How Blitzer.de starts and opens its screen, on every way Maps can be installed.
 *
 * Declared in Maps' manifest by the patch, Android makes this provider as Maps' process starts, which starts
 * Blitzer.de (App.start) without touching Maps' own code. Root "mount" installs keep the stock manifest, though, so
 * there nothing declared by the patch exists: Maps' Application.onCreate (application(), the patch's start hook)
 * starts it there, and the settings open inside a screen stock Maps declares (HOST), whose class Maps' component
 * factory swaps for ours (activityFor(), the patch's screen hook).
 */
public final class Init extends ContentProvider {
    /** Stock Maps' open-source licences screen: declared, private, plain -- the settings open in its place. */
    static final String HOST = "com.google.android.libraries.social.licenses.LicenseActivity";
    static final String ACTION_SETTINGS = "io.github.tro123n.blitzer.SETTINGS";

    @Override
    public boolean onCreate() {
        application(getContext());
        return true;
    }

    /**
     * From Maps' Application.onCreate (the patch's start hook), or the provider above. Only in Maps' main process:
     * the Application is made in each of its processes, and the others have no screens to warn on.
     */
    public static void application(Context c) {
        try {
            if (c == null) return;
            String process = android.os.Build.VERSION.SDK_INT >= 28 ? android.app.Application.getProcessName() : processName();
            if (process != null && !process.equals(c.getPackageName())) return;
            App.start(c);
        } catch (Throwable t) {
            android.util.Log.e(App.TAG, "not started", t);
        }
    }

    /**
     * This process's name before Android 9 (which says it in one call): from /proc -- Maps runs a few processes of its
     * own (":learning_bg", ":primes_lifeboat" ...), none of them with a screen to warn on. Null when unknown.
     */
    private static String processName() {
        try (java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/cmdline")) {
            byte[] b = new byte[256];
            int n = in.read(b), end = 0;
            while (end < Math.max(0, n) && b[end] != 0) end++;
            String name = new String(b, 0, end, java.nio.charset.StandardCharsets.UTF_8).trim();
            return name.isEmpty() ? null : name;
        } catch (Throwable t) {
            return null;
        }
    }

    /** From Maps' component factory, as it makes an Activity: the settings in the licences screen's place. */
    public static String activityFor(String className, Intent intent) {
        try {
            if (intent != null && ACTION_SETTINGS.equals(intent.getAction()) && HOST.equals(className)) {
                return BlitzerSettings.class.getName();
            }
        } catch (Throwable ignored) {
        }
        return className;
    }

    /** Whether the patch's manifest entries are there (not on a root mount install). */
    static boolean declared(Context c) {
        try {
            c.getPackageManager().getActivityInfo(new ComponentName(c, BlitzerSettings.class), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable t) {
            return true;
        }
    }

    /** The intent that opens the settings: straight, or in the licences screen's place where ours is not declared. */
    static Intent settingsIntent(Context c) {
        if (declared(c)) return new Intent(c, BlitzerSettings.class);
        return new Intent(ACTION_SETTINGS).setClassName(c, HOST);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
