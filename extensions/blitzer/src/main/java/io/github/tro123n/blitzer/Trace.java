package io.github.tro123n.blitzer;

import android.os.SystemClock;
import android.view.Choreographer;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * A recording for troubleshooting, started and shared from the settings' Diagnose: while it runs, every second what
 * Maps' camera does (zoom, tilt, navigating), what Blitzer.de hands Maps (pins, how many Maps labelled), the card, and
 * every frame the screen took too long for (a stutter), with what happened just before. Recorded alongside a screen
 * video, the times show what went wrong when. Stops by itself after 15 minutes.
 */
public final class Trace {
    private Trace() {}

    private static volatile boolean on;
    private static long startedAt;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final int MAX = 20000;
    private static final long LIMIT_MS = 15 * 60_000L;
    private static int lastLabelled, lastKept, stutters;

    static boolean on() {
        return on;
    }

    /** The recording's head (versions, settings): kept apart, never pushed out by a long recording. */
    private static final java.util.List<String> HEAD = new java.util.ArrayList<>();
    private static boolean inHead;
    /** One formatter for the clock of each line (under LINES' lock). */
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);

    static void start() {
        synchronized (LINES) {
            LINES.clear();
            HEAD.clear();
            inHead = true;
        }
        startedAt = SystemClock.uptimeMillis();
        stutters = 0;
        lastLabelled = BlitzerDe.labelled();
        on = true;
        add("Aufnahme gestartet · " + new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(new Date())
                + " · Hooks: " + Hooks.applied() + " · " + Hooks.patched());
        try {
            String crash = App.context() == null ? null : App.context().getSharedPreferences(App.PREFS, 0).getString(App.KEY_CRASH, null);
            if (crash != null) add("letzter Absturz: " + crash);
        } catch (Throwable ignored) {
        }
        try {
            android.content.Context c = App.context();
            if (c != null) {
                add("Waze: Blitzer.de " + (WazeAlerts.enabled(c) ? "an" : "aus") + ", Karte " + (WazeAlerts.onMap(c) ? "an" : "aus")
                        + ", Arten " + Integer.toBinaryString(WazeAlerts.kinds(c)) + ", nur über Blitzer.de " + (WazeHost.only(c) ? "an" : "aus")
                        + (WazeHost.theirsPresent() ? ", bearinminds Waze-Pins " + (WazeHost.theirMap(c) ? "an" : "aus") : ", ohne bearinminds Waze")
                        + " · " + WazeAlerts.traceState());
            }
        } catch (Throwable ignored) {
        }
        add("Kästchen: Zeile " + onOff(BlitzerDe.CHIP) + ", Warnung " + onOff(BlitzerDe.CARD) + ", Vorschau " + onOff(BlitzerDe.BADGE)
                + " (ab " + (BlitzerDe.LEAD <= 0 ? "Tempo" : BlitzerDe.LEAD_METRES[Math.min(BlitzerDe.LEAD, BlitzerDe.LEAD_METRES.length - 1)] + " m")
                + ", Warnung " + (BlitzerDe.WARN <= 0 ? "nach Tempo" : BlitzerDe.WARN_METRES[Math.min(BlitzerDe.WARN, BlitzerDe.WARN_METRES.length - 1)] + " m")
                + "), Streifen " + onOff(BlitzerDe.CARD_BAND) + ", ruhig " + onOff(BlitzerDe.CARD_QUIET)
                + ", kurz breit " + onOff(BlitzerDe.CARD_BURST) + ", Umfahren-Knopf " + onOff(BlitzerDe.AVOID_BUTTON)
                + ", Pin-Infos " + onOff(BlitzerDe.PIN_DETAILS) + ", halten zum Melden " + onOff(BlitzerDe.REPORT_HOLD)
                + ", Melden über " + new String[]{"fragen", "WhatsApp", "Telegram"}[Math.max(0, Math.min(2, BlitzerDe.REPORT_CHANNEL))]
                + ", Wächter " + onOff(BlitzerDe.POCKET) + " (Muster " + BlitzerDe.POCKET_PATTERN + ", " + (BlitzerDe.POCKET_WHEN == 0 ? "nur Bildschirm aus" : "immer")
                + ", läuft " + (BlitzerService.running ? (BlitzerService.guard ? "als Wächter" : "im Hintergrund") : "nicht") + ")"
                + ", Aussehen " + new String[]{"automatisch", "dunkel", "hell"}[Math.max(0, Math.min(2, BlitzerDe.CARD_LOOK))]
                + ", Größe " + BlitzerDe.CARD_SIZE + ", Deckkraft " + BlitzerDe.CARD_ALPHA
                + (BlitzerDe.CHIP_X >= 0 ? String.format(Locale.ROOT, ", verschoben (%.2f, %.2f)", BlitzerDe.CHIP_X, BlitzerDe.CHIP_Y) : ""));
        try {
            android.content.Context c = App.context();
            if (c != null) {
                String drive = FrameRate.lastDrive();
                add("Bildrate: " + FrameRate.line(c) + (drive == null ? "" : " · letzte Navigation: " + drive)
                        + " · Android " + android.os.Build.VERSION.SDK_INT + " · " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
            }
        } catch (Throwable ignored) {
        }
        try {
            add("Fahrmodus: " + new String[]{"aus", "per Knopf", "automatisch ab 20 km/h"}[Drive.ENABLED ? (Drive.AUTO ? 2 : 1) : 0]
                    + ", Knopf " + (Drive.BUTTON_MAP ? "Karte " : "") + (Drive.BUTTON_CARD ? "Kästchen" : "") + ", Linie " + onOff(Drive.LINE)
                    + ", Karte folgt " + onOff(Drive.FOLLOW) + ", Bildschirm an " + onOff(Drive.AWAKE) + ", jetzt " + Drive.stateText()
                    + " · Gegenrichtung " + onOff(Direction.ENABLED) + " (" + Direction.dropped() + " weggelassen)"
                    + " · Straßen " + Drive.roadsText()
                    + " · Sprache " + (Fr.ON ? "Französisch" : BlitzerDe.GERMAN ? "Deutsch" : "Englisch"));
        } catch (Throwable ignored) {
        }
        synchronized (LINES) {
            inHead = false;
        }
        BlitzerDe.MAIN.post(Trace::frames);
        BlitzerDe.MAIN.postDelayed(TICK, 1000);
    }

    private static String onOff(boolean on) {
        return on ? "an" : "aus";
    }

    static void stop() {
        if (!on) return;
        add("Aufnahme beendet · " + stutters + " Ruckler");
        on = false;
        BlitzerDe.MAIN.removeCallbacks(TICK);
    }

    static boolean hasRecording() {
        synchronized (LINES) {
            return !LINES.isEmpty();
        }
    }

    static String text() {
        StringBuilder b = new StringBuilder();
        synchronized (LINES) {
            for (String l : HEAD) b.append(l).append('\n');
            for (String l : LINES) b.append(l).append('\n');
        }
        b.append("\n---- Protokoll ----\n").append(BlitzerDe.logText());
        return b.toString();
    }

    /** One event, with the time since the start ("+12.345 s") and the clock. */
    static void event(String what) {
        if (on) add(what);
    }

    /**
     * [what], begun at [startNs] (System.nanoTime), took long on Maps' main thread -- 4 ms or more, a frame or more
     * on a fast screen, felt as a stutter: written down while recording (nothing otherwise).
     */
    static void slow(String what, long startNs) {
        if (!on) return;
        long ms = (System.nanoTime() - startNs) / 1_000_000L;
        if (ms >= 4) add("LANGSAM: " + what + " " + ms + " ms");
    }

    private static void add(String what) {
        long ms = SystemClock.uptimeMillis() - startedAt;
        synchronized (LINES) {
            CLOCK.setTimeZone(java.util.TimeZone.getDefault());
            String line = String.format(Locale.ROOT, "+%7.3f %s %s", ms / 1000.0, CLOCK.format(new Date()), what);
            if (inHead) {
                HEAD.add(line);
                return;
            }
            LINES.addLast(line);
            while (LINES.size() > MAX) LINES.pollFirst();
        }
    }

    /** Every second: the camera, navigation, the pins and the card. */
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!on) return;
            if (SystemClock.uptimeMillis() - startedAt > LIMIT_MS) {
                stop();
                return;
            }
            try {
                BlitzerDe.View v = BlitzerDe.currentView();
                int labelled = BlitzerDe.labelled();
                add(String.format(Locale.ROOT, "tick nav=%s drive=%s dir=%s zoom=%s tilt=%s bearing=%s pins=%d mapsLabelled+%d filterKept+%d generator=%s route=%s card=%s navPins=%s lines=%s waze=%s fps=%s",
                        Gps.navigatingNow(), Drive.state(), Direction.active(), v == null ? "?" : String.format(Locale.ROOT, "%.2f", v.zoom),
                        v == null ? "?" : String.format(Locale.ROOT, "%.0f", v.tilt),
                        v == null ? "?" : String.format(Locale.ROOT, "%.0f", v.bearing),
                        Pins.drawn(), labelled - lastLabelled, Pins.keptFromFilter - lastKept, Pins.seen() ? "ja" : "nein",
                        BlitzerDe.routeLive() ? "live" : "keine", BlitzerBanner.state(), NavPins.state(), BlitzerLines.state(), WazeAlerts.traceState(),
                        FrameRate.compact()));
                lastLabelled = labelled;
                lastKept = Pins.keptFromFilter;
            } catch (Throwable t) {
                add("tick: " + t);
            }
            BlitzerDe.MAIN.postDelayed(this, 1000);
        }
    };

    private static long lastFrame;

    /** Every frame of the main thread: one that took more than 50 ms (three frames or more) is a stutter. */
    private static void frames() {
        lastFrame = 0;
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long nanos) {
                if (!on) return;
                if (lastFrame != 0) {
                    long gap = (nanos - lastFrame) / 1_000_000L;
                    if (gap > 50) {
                        stutters++;
                        add("RUCKLER " + gap + " ms");
                    }
                }
                lastFrame = nanos;
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }
}
