package io.github.tro123n.blitzer;

import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.ArrayList;
import java.util.List;

/**
 * The screen-off guard: Maps open, the screen switched off (the phone in a pocket or a holder), and a camera or a police
 * check ahead -- the phone vibrates in a pattern of its own, unlike a call or a notification. Only cameras of any kind
 * and police checks: never closures, jams or roadworks. A second, shorter pattern comes 200 m before it.
 *
 * What makes it reliable: the background service (BlitzerService, as "Blitzer-Wächter") runs from the moment Maps is
 * on the screen -- started while Maps is in front, Android allows it, location included -- and goes on when the screen
 * goes off, keeping GPS and the downloads around you going and the phone awake while you drive. The vibration is an
 * alarm's, which Android plays for an app in the background, in battery saver and with the ringer off. Standing still
 * for 10 minutes GPS slows down (back at full pace with the first fix that moves); after 3 hours it pauses until Maps
 * is opened again.
 */
final class Pocket {
    private Pocket() {}

    /** How close the second, shorter pattern comes (unless the second warning is set to come earlier). */
    static final int NEAR_METRES = 200;
    /** Standing still this long: GPS slower and the phone may sleep; this long: the guard pauses. */
    static final long SLOW_AFTER_MS = 10 * 60_000L, PAUSE_AFTER_MS = 3 * 3600_000L;

    /** Whether the guard is wanted: Blitzer.de on, warnings on, the switch on. */
    static boolean on() {
        return BlitzerDe.ON && BlitzerDe.ALERT && BlitzerDe.POCKET;
    }

    static String[] patternLabels() {
        return new String[]{BlitzerDe.t("Klopfen + Welle", "Knock + wave"), BlitzerDe.t("Herzschlag", "Heartbeat"),
                BlitzerDe.t("Sirene", "Siren")};
    }

    static String[] whenLabels() {
        return new String[]{BlitzerDe.t("Nur bei Bildschirm aus oder gesperrt", "Only with the screen off or locked"),
                BlitzerDe.t("Immer (auch bei Bildschirm an)", "Always (with the screen on too)")};
    }

    // ---- the warning --------------------------------------------------------------------------

    /**
     * From BlitzerWarn as a warning starts ([near]: 200 m before it): the guard's pattern for a camera or a police check,
     * when the screen is off or locked (or always, as chosen). True when it vibrated (the plain buzz is then left out).
     */
    static boolean warn(BlitzerDe.Cam cam, boolean near) {
        if (cam == null || cam.hazard() || !on()) return false;
        Context c = App.context();
        if (c == null) return false;
        if (BlitzerDe.POCKET_WHEN == 0 && !screenAway(c)) return false;
        boolean done = vibrate(c, BlitzerDe.POCKET_PATTERN, near);
        BlitzerDe.log("guard: " + (near ? "close to " : "") + BlitzerDe.title(cam) + (done ? ", vibrated" : ", no vibration motor"));
        Trace.event("guard: vibration " + (near ? "near " : "") + BlitzerDe.title(cam) + (done ? "" : " (failed)"));
        lastWarnAt = System.currentTimeMillis();
        return done;
    }

    /** When the guard last vibrated for a warning (ms, 0: not yet). */
    static volatile long lastWarnAt;

    /** Whether the screen is off or locked: the phone is away (or the user cannot see Maps). Unsure: yes. */
    static boolean screenAway(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return true;
            KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable t) {
            return true;
        }
    }

    /** The settings' test: the pattern now, the near one 3.5 s later. */
    static void test(Context c) {
        if (!vibrate(c, BlitzerDe.POCKET_PATTERN, false)) {
            android.widget.Toast.makeText(c, BlitzerDe.t("Dieses Handy kann nicht vibrieren", "This phone cannot vibrate"), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        BlitzerDe.MAIN.postDelayed(() -> vibrate(c, BlitzerDe.POCKET_PATTERN, true), 3500);
    }

    /** [pattern] ([near]: the short one) as an alarm's vibration; false without a vibration motor. */
    static boolean vibrate(Context c, int pattern, boolean near) {
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return false;
            Wave w = wave(pattern, near);
            VibrationEffect e = v.hasAmplitudeControl() ? VibrationEffect.createWaveform(w.timings(), w.amplitudes(), -1)
                    : VibrationEffect.createWaveform(w.onOff(), -1);
            // An alarm's: Android plays it for an app in the background, with the screen off, in battery saver and
            // with the ringer silent -- where a plain vibration is dropped.
            AudioAttributes alarm = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            v.vibrate(e, alarm);
            return true;
        } catch (Throwable t) {
            BlitzerDe.log("guard vibration: " + t);
            return false;
        }
    }

    /**
     * The patterns, unlike a call's long even buzz and a notification's one or two: 0 three hard knocks, a swelling
     * wave, three knocks; 1 a strong heartbeat, four times; 2 a siren rising and falling. The near one is shorter.
     */
    static Wave wave(int pattern, boolean near) {
        Wave w = new Wave();
        switch (pattern) {
            case 1:
                for (int i = 0, n = near ? 2 : 4; i < n; i++) {
                    if (i > 0) w.off(near ? 300 : 480);
                    w.on(130, 255).off(90).on(90, 160);
                }
                return w;
            case 2:
                for (int i = 0, n = near ? 2 : 4; i < n; i++) w.ramp(220, 60, 255).ramp(220, 255, 60);
                return w;
            default:
                knocks(w);
                if (near) {
                    w.off(220);
                    knocks(w);
                    return w;
                }
                w.off(240).ramp(450, 40, 255).on(200, 255).off(300);
                knocks(w);
                return w;
        }
    }

    private static void knocks(Wave w) {
        w.on(90, 255).off(80).on(90, 255).off(80).on(90, 255);
    }

    /** A vibration as pieces: how long each, how strong (0: still, up to 255). */
    static final class Wave {
        private final List<long[]> parts = new ArrayList<>();

        Wave on(long ms, int strength) {
            parts.add(new long[]{ms, Math.max(1, Math.min(255, strength))});
            return this;
        }

        Wave off(long ms) {
            parts.add(new long[]{ms, 0});
            return this;
        }

        /** From [from] to [to] in steps of 25 ms. */
        Wave ramp(long ms, int from, int to) {
            int steps = (int) Math.max(1, ms / 25);
            for (int i = 0; i < steps; i++) {
                long len = i == steps - 1 ? ms - 25L * (steps - 1) : 25;
                on(len, Math.round(from + (to - from) * (i + 1f) / steps));
            }
            return this;
        }

        long[] timings() {
            long[] t = new long[parts.size()];
            for (int i = 0; i < t.length; i++) t[i] = parts.get(i)[0];
            return t;
        }

        int[] amplitudes() {
            int[] a = new int[parts.size()];
            for (int i = 0; i < a.length; i++) a[i] = (int) parts.get(i)[1];
            return a;
        }

        /**
         * For a motor without strength: still, on, still, on, ... -- the strong parts on, the weak ones still, so a
         * wave or a siren stays a rhythm (never one long buzz, like a call's).
         */
        long[] onOff() {
            List<Long> out = new ArrayList<>();
            out.add(0L);
            boolean on = false;
            for (long[] p : parts) {
                boolean partOn = p[1] >= 128;
                if (partOn == on) {
                    out.set(out.size() - 1, out.get(out.size() - 1) + p[0]);
                } else {
                    out.add(p[0]);
                    on = partOn;
                }
            }
            long[] r = new long[out.size()];
            for (int i = 0; i < r.length; i++) r[i] = out.get(i);
            return r;
        }

        long total() {
            long s = 0;
            for (long[] p : parts) s += p[0];
            return s;
        }
    }

    // ---- keeping it running -----------------------------------------------------------------

    /** From the lifecycle: one of Maps' screens is in front -- the guard starts now (Android allows it from here). */
    static void mapsInFront(Context c) {
        BlitzerDe.MAIN.removeCallbacks(CHECK_LEFT);
        if (on()) BlitzerService.start(c, true);
    }

    /** From the lifecycle: none of Maps' screens is in front any more. A moment later: the screen off, or Maps left? */
    static void mapsLeft() {
        BlitzerDe.MAIN.removeCallbacks(CHECK_LEFT);
        BlitzerDe.MAIN.postDelayed(CHECK_LEFT, 2500);
    }

    /** The screen went off: whatever was about to stop the guard, it stays (the phone went into a pocket). */
    static void screenOff() {
        BlitzerDe.MAIN.removeCallbacks(CHECK_LEFT);
    }

    /**
     * Maps left with the screen on and unlocked (another app, the home screen): the guard ends -- unless navigation goes
     * on, or warnings in the background are wanted (then it goes on as that). With the screen off or locked: it stays.
     */
    private static final Runnable CHECK_LEFT = () -> {
        Context c = App.context();
        if (c == null || !BlitzerService.running || !BlitzerService.guard || Gps.resumedCount() > 0) return;
        if (screenAway(c) || Gps.navigatingNow()) return;
        if (BlitzerDe.SERVICE && on()) return;
        if (BlitzerDe.SERVICE) {
            BlitzerService.start(c, false);   // running already: only its notification changes
            return;
        }
        BlitzerDe.log("guard: Maps left with the screen on, stopping");
        BlitzerService.stop(c);
    };

    /** After a change on the settings page: the guard on or off as now chosen. */
    static void settingsChanged(Context c) {
        if (c == null) return;
        if (on()) {
            if (Gps.resumedCount() > 0) BlitzerService.start(c, true);
        } else if (BlitzerService.running && BlitzerService.guard) {
            if (Gps.resumedCount() == 0 && BlitzerDe.SERVICE) BlitzerService.start(c, false);
            else BlitzerService.stop(c);
        }
    }

    /** Navigation ended (Gps): with Maps not in front, whether the guard still has a reason to run. */
    static void navigationEnded() {
        if (Gps.resumedCount() == 0) mapsLeft();
    }

    /** The guard's line in its notification: whether GPS comes, what is loaded around you. */
    static String statusLine() {
        android.location.Location l = Gps.lastLocation();
        boolean gps = l != null && android.location.LocationManager.GPS_PROVIDER.equals(l.getProvider())
                && SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() < 30_000_000_000L;
        StringBuilder s = new StringBuilder(gps ? "GPS ✓" : BlitzerDe.t("⚠ noch kein GPS", "⚠ no GPS yet"));
        try {
            int[] n = BlitzerDe.counts();
            s.append(" · ").append(Math.max(0, n[1])).append(BlitzerDe.t(" Blitzer in der Nähe geladen", " cameras loaded nearby"));
        } catch (Throwable ignored) {
            // Counted next time.
        }
        if (Gps.slowNow()) s.append(BlitzerDe.t(" · Stillstand: GPS spart Akku", " · standing: GPS saves battery"));
        // Muted for a while: it does not vibrate until then -- said where it says it vibrates.
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            s.append(" · 🔇 ").append(BlitzerDe.t("stumm bis ", "muted until ")).append(BlitzerDe.clock(BlitzerDe.MUTED_UNTIL));
        }
        return s.toString();
    }

    // ---- is it ready? -------------------------------------------------------------------------

    /** What stands in the guard's way on this phone, a line each; empty when ready. */
    static List<String> problems(Context c) {
        List<String> out = new ArrayList<>();
        if (!BlitzerDe.ALERT) out.add(BlitzerDe.t("Die Warnungen sind aus (📷 Blitzer → Warnen)", "Warnings are off (📷 Cameras → Warn)"));
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) out.add(BlitzerDe.t("Dieses Handy hat keinen Vibrationsmotor", "This phone has no vibration motor"));
        } catch (Throwable ignored) {
        }
        if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            out.add(BlitzerDe.t("Maps darf den genauen Standort nicht nutzen", "Maps may not use the precise location"));
        }
        try {
            android.location.LocationManager lm = (android.location.LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            // Android 9 says it in one call; before, GPS being off says it.
            boolean enabled = lm == null || (android.os.Build.VERSION.SDK_INT >= 28 ? lm.isLocationEnabled()
                    : lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER));
            if (!enabled) {
                out.add(BlitzerDe.t("Der Standort ist am Handy ausgeschaltet (Schnelleinstellungen)", "Location is switched off on the phone (quick settings)"));
            }
        } catch (Throwable ignored) {
        }
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(c.getPackageName())) {
                out.add(BlitzerDe.t("Akku-Optimierung ist für Maps an: das Handy darf den Wächter beenden. Tippen → Akku → „Nicht einschränken“ bzw. „Uneingeschränkt“",
                        "Battery optimisation is on for Maps: the phone may stop the guard. Tap → Battery → \"Unrestricted\""));
            }
        } catch (Throwable ignored) {
        }
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && !nm.areNotificationsEnabled()) {
                out.add(BlitzerDe.t("Benachrichtigungen für Maps sind aus: der Wächter läuft unsichtbar und Android beendet ihn eher",
                        "Notifications for Maps are off: the guard runs unseen and Android stops it sooner"));
            }
            if (nm != null && nm.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_NONE) {
                out.add(BlitzerDe.t("„Nicht stören“ steht auf völliger Ruhe: dann vibriert nichts", "Do not disturb is on total silence: nothing vibrates then"));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** The app's own settings page (battery, permissions): where the problems above are fixed. */
    static void openAppSettings(Context c) {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable t) {
            BlitzerDe.log("guard settings: " + t);
        }
    }
}
