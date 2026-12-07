package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * A newer release of this patch on GitHub: looked for at most twice a day while Maps is open, shown once per version
 * on the map and as a row on the settings' main page. Only GitHub's public list of releases is asked; nothing is sent.
 */
final class Update {
    private Update() {}

    static final String KEY_CHECK = "blitzer_update_check", KEY_LATEST = "blitzer_update_latest", KEY_TOLD = "blitzer_update_told",
            KEY_LOOKED = "blitzer_update_looked_at";
    static final String RELEASES = "https://github.com/tro123N/morphe-patches/releases/latest";
    private static final String API = "https://api.github.com/repos/tro123N/morphe-patches/releases/latest";
    private static volatile boolean running;

    /** Rewritten by the patch: the version patched in ("2.24.0"); "" in the tests. */
    static String installed() {
        return "";
    }

    /** The newer version known, or null. */
    static String newer(Context c) {
        String latest = BlitzerDe.prefs(c).getString(KEY_LATEST, "");
        return !latest.isEmpty() && compare(latest, installed()) > 0 ? latest : null;
    }

    /** Whether to look: the switch (on unless switched off). */
    static boolean enabled(Context c) {
        return BlitzerDe.prefs(c).getBoolean(KEY_CHECK, true);
    }

    /** Maps' screen shown: looked for when due; a newer one told once on the map. */
    static void check(Activity a) {
        if (a == null || installed().isEmpty() || !enabled(a)) return;
        tell(a);
        long now = System.currentTimeMillis();
        if (running || now - BlitzerDe.prefs(a).getLong(KEY_LOOKED, 0) < 12 * 3600_000L) return;
        running = true;
        Context app = a.getApplicationContext();
        new Thread(() -> {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
                h.setConnectTimeout(10_000);
                h.setReadTimeout(10_000);
                h.setRequestProperty("Accept", "application/vnd.github+json");
                h.setRequestProperty("User-Agent", "tro123n-blitzer");
                if (h.getResponseCode() == 200) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    try (InputStream in = h.getInputStream()) {
                        byte[] b = new byte[8192];
                        for (int n; (n = in.read(b)) > 0 && out.size() < (1 << 20); ) out.write(b, 0, n);
                    }
                    String tag = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8)).optString("tag_name", "");
                    if (tag.startsWith("v")) tag = tag.substring(1);
                    BlitzerDe.prefs(app).edit().putString(KEY_LATEST, tag).putLong(KEY_LOOKED, System.currentTimeMillis()).apply();
                    BlitzerDe.log("update: newest " + tag + ", here " + installed());
                    BlitzerDe.MAIN.post(() -> {
                        Activity m = BlitzerBanner.mapsNow();
                        if (m != null) tell(m);
                    });
                } else {
                    // GitHub said no (its limit of 60 an hour, say): asked again in an hour, not at every screen.
                    BlitzerDe.log("update: GitHub answered " + h.getResponseCode());
                    retryInAnHour(app);
                }
                h.disconnect();
            } catch (Throwable t) {
                BlitzerDe.log("update: " + t);
                retryInAnHour(app);
            } finally {
                running = false;
            }
        }, "blitzer-update").start();
    }

    /** Looked for without an answer: the next look in an hour (the 12 hours' wait, 11 of them gone). */
    private static void retryInAnHour(Context app) {
        try {
            BlitzerDe.prefs(app).edit().putLong(KEY_LOOKED, System.currentTimeMillis() - 11 * 3600_000L).apply();
        } catch (Throwable ignored) {
        }
    }

    /** A newer version not told yet: a note on the map, once. */
    private static void tell(Activity a) {
        String v = newer(a);
        if (v == null || v.equals(BlitzerDe.prefs(a).getString(KEY_TOLD, ""))) return;
        // Not while driving: told the next time Maps shows its map standing.
        if (Gps.navigatingNow() || BlitzerWarn.speed() > 15) return;
        BlitzerDe.prefs(a).edit().putString(KEY_TOLD, v).apply();
        android.widget.Toast.makeText(a, BlitzerDe.f("🆕 Blitzer.de-Patch %s ist da – Einstellungen → Blitzer.de", "🆕 Blitzer.de patch %s is out -- Settings → Blitzer.de", v),
                android.widget.Toast.LENGTH_LONG).show();
    }

    static void open(Context c) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            BlitzerDe.log("update: " + t);
        }
    }

    /** "2.24.0" against "2.23.1": by number, part by part; >0 when [a] is newer. */
    static int compare(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (Throwable t) {
            return 0;
        }
    }
}
