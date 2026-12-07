package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The start of everything: Android makes Init (a content provider of ours in Maps' manifest) as Maps' process
 * starts, before any of its screens, and Init hands its context here. No hook in Maps' own code is needed for
 * this, so it works on every Maps version.
 */
final class App {
    private App() {}

    /** Blitzer.de's own settings, apart from anything else in Maps. */
    static final String PREFS = "blitzer_de";
    static final String TAG = "Blitzer";
    /** The settings of the bundle this patch came from (before it stood on its own), copied over once. */
    private static final String OLD_PREFS = "ungoogled_ui";
    private static final String KEY_MIGRATED = "blitzer_migrated";
    private static final String SHORTCUT_ID = "tro123n_blitzer_settings";

    private static volatile Context app;
    private static boolean started;

    static Context context() {
        return app;
    }

    static synchronized void start(Context c) {
        if (started || c == null) return;
        Context a = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        app = a;
        started = true;
        try {
            migrate(a);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "settings not copied", t);
        }
        try {
            Gps.refresh(a);
            WazeHost.apply(a);
            Preset.leftOpen(a);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "start", t);
        }
        crashes(a);
        android.util.Log.i(TAG, "started in " + a.getPackageName() + ", hooks: " + Hooks.applied() + ", " + Hooks.patched());
        new Handler(Looper.getMainLooper()).postDelayed(() -> shortcut(a), 8000L);
    }

    static final String KEY_CRASH = "blitzer_last_crash";

    /**
     * Maps crashing: what and where is kept (the next start puts it into the log and the recording), then Maps'
     * own handler goes on as before -- nothing is swallowed.
     */
    private static void crashes(Context a) {
        try {
            SharedPreferences prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String last = prefs.getString(KEY_CRASH, null);
            // Kept 3 days: a crash long fixed is no news in every recording after it.
            if (last != null && System.currentTimeMillis() - prefs.getLong(KEY_CRASH + "_at", 0) > 3 * 86_400_000L) {
                prefs.edit().remove(KEY_CRASH).remove(KEY_CRASH + "_at").apply();
                last = null;
            }
            if (last != null) BlitzerDe.log("last crash: " + last);
            Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
                try {
                    java.io.StringWriter w = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(w));
                    String s = w.toString();
                    String ours = s.contains("io.github.tro123n.blitzer") ? "Blitzer.de im Spiel" : "ohne Blitzer.de im Stack";
                    String text = new java.text.SimpleDateFormat("dd.MM. HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date())
                            + " [" + thread.getName() + ", " + ours + "] " + (s.length() > 3000 ? s.substring(0, 3000) : s);
                    a.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CRASH, text)
                            .putLong(KEY_CRASH + "_at", System.currentTimeMillis()).commit();
                    Trace.event("ABSTURZ " + text);
                } catch (Throwable ignored) {
                }
                if (before != null) before.uncaughtException(thread, e);
            });
        } catch (Throwable t) {
            android.util.Log.w(TAG, "crash handler", t);
        }
    }

    /**
     * The first start after updating from the bundle this patch came from: its Blitzer.de and Waze settings move
     * over, so nothing has to be set again.
     */
    private static void migrate(Context c) {
        SharedPreferences mine = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (mine.getBoolean(KEY_MIGRATED, false)) return;
        SharedPreferences.Editor e = mine.edit();
        int copied = 0;
        if (mine.getAll().isEmpty()) {
            for (Map.Entry<String, ?> entry : c.getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE).getAll().entrySet()) {
                String k = entry.getKey();
                if (!k.startsWith("blitzer_") && !k.startsWith("waze_alerts")) continue;
                Object v = entry.getValue();
                if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) e.putInt(k, (Integer) v);
                else if (v instanceof Long) e.putLong(k, (Long) v);
                else if (v instanceof Float) e.putFloat(k, (Float) v);
                else if (v instanceof String) e.putString(k, (String) v);
                else if (v instanceof java.util.Set) {
                    java.util.Set<String> set = new java.util.HashSet<>();
                    for (Object o : (java.util.Set<?>) v) set.add(String.valueOf(o));
                    e.putStringSet(k, set);
                } else continue;
                copied++;
            }
        }
        e.putBoolean(KEY_MIGRATED, true).apply();
        if (copied > 0) android.util.Log.i(TAG, copied + " settings copied over");
    }

    /** "Blitzer.de" on Maps' icon (long press): straight to the settings. Maps may drop it; every start puts it back. */
    private static void shortcut(Context c) {
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            String label = BlitzerDe.t("Blitzer.de-Einstellungen", "Blitzer.de settings");
            for (ShortcutInfo s : sm.getDynamicShortcuts()) {
                if (!SHORTCUT_ID.equals(s.getId())) continue;
                // There: only its words, when another language was chosen meanwhile.
                if (s.getLongLabel() == null || !label.contentEquals(s.getLongLabel())) {
                    List<ShortcutInfo> renamed = new ArrayList<>();
                    renamed.add(new ShortcutInfo.Builder(c, SHORTCUT_ID).setShortLabel("Blitzer.de").setLongLabel(label).build());
                    sm.updateShortcuts(renamed);
                }
                return;
            }
            Intent open = Init.settingsIntent(c);
            if (open.getAction() == null) open.setAction(Intent.ACTION_MAIN);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            ShortcutInfo info = new ShortcutInfo.Builder(c, SHORTCUT_ID)
                    .setShortLabel("Blitzer.de")
                    .setLongLabel(label)
                    .setIcon(Icon.createWithAdaptiveBitmap(icon()))
                    .setIntent(open)
                    .setRank(3)
                    .build();
            List<ShortcutInfo> list = new ArrayList<>();
            list.add(info);
            if (sm.getDynamicShortcuts().size() < sm.getMaxShortcutCountPerActivity()) sm.addDynamicShortcuts(list);
        } catch (Throwable t) {
            BlitzerDe.log("shortcut: " + t);
        }
    }

    /** The shortcut's picture: a camera on dark blue, drawn here (no image files are added to Maps). */
    private static Bitmap icon() {
        int size = 216;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.drawColor(0xFF1A3A6B);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size * 0.36f);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        Paint.FontMetrics fm = p.getFontMetrics();
        canvas.drawText("📸", size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
        return b;
    }
}
