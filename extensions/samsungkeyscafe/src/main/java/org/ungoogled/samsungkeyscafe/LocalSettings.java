package org.ungoogled.samsungkeyscafe;

import android.content.ContentResolver;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

/**
 * Every Settings.Global call Keys Cafe makes goes through here (see misc/LocalSettingsPatch.kt). Keys Cafe keeps
 * several of its own switches there -- the "Make your own keyboard" master switch ("keys_cafe_layout_setting") and
 * its key-colour theme ("keys_cafe_theme_setting") -- written with no try/catch at all: on a real Samsung phone
 * Keys Cafe shares the system keyboard's user id and the write succeeds; on an ordinary install Android refuses it
 * (WRITE_SECURE_SETTINGS, a system/adb-only permission no install of this app can ever be granted) and flipping the
 * switch crashed the app outright. A refused write is kept instead in a small properties file under this app's own
 * directory (deliberately not SharedPreferences -- see below), and a later read of that same key answers from
 * there; a write Android does accept drops any kept value, so a genuinely privileged install keeps using Android's
 * own table exactly as before, untouched.
 *
 * It is a plain file, not SharedPreferences, because the Samsung Keyboard port needs to see the SAME value from
 * its own, separate process (to actually use the chosen layout, not just show the switch as on): once the
 * keyboard's opt-in "Keys Cafe support" claims this app's own user id (see EnableNonOneUiPatch /
 * KeysCafeSupportPatch), both processes run as the same Linux owner and can open a file under this app's own
 * directory directly -- exactly how the keyboard's loaded Keys Cafe plugin code already reaches this app's own
 * SQLite databases for its settings. SystemAccess in the keyboard's own extension reads the identical path and
 * format (kept in sync by hand, since the two apps are patched separately).
 */
public final class LocalSettings {
    private static final String TAG = "UA";
    static final File STORE =
            new File("/data/data/com.samsung.android.keyscafe/files/ungoogled_global_settings.properties");

    private LocalSettings() {
    }

    private static synchronized Properties load() {
        Properties p = new Properties();
        if (STORE.exists()) {
            try (FileInputStream in = new FileInputStream(STORE)) {
                p.load(in);
            } catch (IOException e) {
                Log.w(TAG, "keys cafe shared settings unreadable", e);
            }
        }
        return p;
    }

    private static synchronized String kept(String name) {
        return load().getProperty(name);
    }

    private static synchronized void keep(String name, String value) {
        Properties p = load();
        p.setProperty(name, value);
        save(p);
    }

    private static synchronized void drop(String name) {
        Properties p = load();
        if (p.remove(name) == null) return;
        save(p);
    }

    private static void save(Properties p) {
        try {
            File dir = STORE.getParentFile();
            if (dir != null) dir.mkdirs();
            try (FileOutputStream out = new FileOutputStream(STORE)) {
                p.store(out, null);
            }
        } catch (IOException e) {
            Log.w(TAG, "keys cafe shared settings not saved", e);
        }
    }

    private static int parseInt(String v, int def) {
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long parseLong(String v, long def) {
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float parseFloat(String v, float def) {
        try {
            return Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static String globalGetString(ContentResolver r, String name) {
        String kept = kept(name);
        if (kept != null) return kept;
        try {
            return Settings.Global.getString(r, name);
        } catch (SecurityException e) {
            return null;
        }
    }

    public static int globalGetInt(ContentResolver r, String name, int def) {
        String kept = kept(name);
        if (kept != null) return parseInt(kept, def);
        try {
            return Settings.Global.getInt(r, name, def);
        } catch (SecurityException | IllegalArgumentException e) {
            return def;
        }
    }

    public static int globalGetInt(ContentResolver r, String name) throws Settings.SettingNotFoundException {
        String kept = kept(name);
        if (kept != null) return parseInt(kept, 0);
        try {
            return Settings.Global.getInt(r, name);
        } catch (SecurityException e) {
            throw new Settings.SettingNotFoundException(name);
        }
    }

    public static long globalGetLong(ContentResolver r, String name, long def) {
        String kept = kept(name);
        if (kept != null) return parseLong(kept, def);
        try {
            return Settings.Global.getLong(r, name, def);
        } catch (SecurityException | IllegalArgumentException e) {
            return def;
        }
    }

    public static float globalGetFloat(ContentResolver r, String name, float def) {
        String kept = kept(name);
        if (kept != null) return parseFloat(kept, def);
        try {
            return Settings.Global.getFloat(r, name, def);
        } catch (SecurityException | IllegalArgumentException e) {
            return def;
        }
    }

    public static boolean globalPutString(ContentResolver r, String name, String value) {
        try {
            if (Settings.Global.putString(r, name, value)) {
                drop(name);
                return true;
            }
        } catch (SecurityException e) {
            // Refused: kept below instead.
        }
        keep(name, value);
        return true;
    }

    public static boolean globalPutInt(ContentResolver r, String name, int value) {
        try {
            if (Settings.Global.putInt(r, name, value)) {
                drop(name);
                return true;
            }
        } catch (SecurityException e) {
            // Refused: kept below instead.
        }
        keep(name, Integer.toString(value));
        return true;
    }

    public static boolean globalPutLong(ContentResolver r, String name, long value) {
        try {
            if (Settings.Global.putLong(r, name, value)) {
                drop(name);
                return true;
            }
        } catch (SecurityException e) {
            // Refused: kept below instead.
        }
        keep(name, Long.toString(value));
        return true;
    }

    public static boolean globalPutFloat(ContentResolver r, String name, float value) {
        try {
            if (Settings.Global.putFloat(r, name, value)) {
                drop(name);
                return true;
            }
        } catch (SecurityException e) {
            // Refused: kept below instead.
        }
        keep(name, Float.toString(value));
        return true;
    }
}
