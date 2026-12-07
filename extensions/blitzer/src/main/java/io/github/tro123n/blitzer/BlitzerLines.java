package io.github.tro123n.blitzer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Blitzer.de's closures as lines on Maps' map: each closed stretch (Blitzer.de sends one per closed direction, with
 * its polyline) drawn by Maps' own simple-line helper -- the one Maps draws its plain coloured lines with -- and
 * taken off again when it leaves the map or the data changes.
 *
 * The patch finds that helper by its shape (an abstract class turning a number into a line style, with a method
 * drawing a polyline in it; two of its kinds take the number as the colour), has its constructor hand [made] what
 * Maps makes such helpers of, and writes the stubs: a helper of our own of the colour kind, a point, a line, drawing
 * and removing.
 *
 * Safety: a line is drawn by Maps' native map engine. Should Maps ever go down while lines are being drawn, a mark
 * left on disk turns the lines off at the next start (and says so), so Maps cannot be caught in a crash loop.
 */
public final class BlitzerLines {
    private BlitzerLines() {}

    /** Our closure colour: a clear red (the closed stretch, between its two ⛔). */
    static final int COLOUR = 0xFFE53935;
    /** At most this many lines at once (the closures nearest the view). */
    private static final int MAX_LINES = 150;
    /** The crash mark stays this long after lines were drawn: the engine draws them a little later. */
    private static final long GUARD_MS = 5_000;

    // ---- stubs, rewritten by the patch ----

    /** Whether the patch found Maps' line helper. */
    static boolean hooked() { return false; }

    /** A line helper of the colour kind, made of [a] and [b] (what Maps makes its helpers of). */
    static Object newHelper(Object a, Object b) { return null; }

    /** Maps' point at [lat],[lng]. */
    static Object point(double lat, double lng) { return null; }

    /** Maps' polyline through [points]. */
    static Object line(List<Object> points) { return null; }

    /** [helper] draws [line] in [colour]: the drawn line's handle. */
    static Object draw(Object helper, Object line, int colour) { return null; }

    /** Takes a drawn line off the map and lets it go. */
    static void erase(Object handle) {}

    // ---- the lines in the map itself (no helper of Maps' needed), rewritten by the patch ----

    /** Whether the patch found what drawing the lines in the map itself needs. */
    static boolean onMap() { return false; }

    /** A line helper of ours without a map: only its style cache (all its line maker needs). */
    static Object newOwnHelper() { return null; }

    /**
     * Maps' line style of three strokes, bottom to top: [outer] in [wOuter], [fill] in [wFill], [center] in [wCenter]
     * (widths for the zooms [zooms] on).
     */
    static Object style(int outer, int fill, int center, int[] wOuter, int[] wFill, int[] wCenter, int[] zooms) { return null; }

    /** Puts [style] into [helper]'s style cache under [key]: its line maker then draws lines of [key] in it. */
    static void putStyle(Object helper, int key, Object style) {}

    /** A new line group of Maps' label manager [labels], with the options Maps gives its own line groups. */
    static Object group(Object labels) { return null; }

    /** [helper]'s line maker puts [line] into [group], in the style of [key]. */
    static void add(Object helper, Object group, Object line, int key) {}

    /** Ends [group] and shows it: the drawn lines' handle. */
    static Object finish(Object group) { return null; }

    private static volatile WeakReference<Object> labels = new WeakReference<>(null);
    private static volatile boolean labelsSeen;

    /** From Maps' label manager (any thread, often): the manager of the map's labels -- the lines go there too. */
    public static void labels(Object manager) {
        if (manager == null || labels.get() == manager) return;
        labels = new WeakReference<>(manager);
        if (!labelsSeen) {
            labelsSeen = true;
            update();
        }
    }

    /** Whether the lines can be drawn in the map itself now (NavPins draws them over the map otherwise). */
    static boolean onMapReady() {
        return onMap() && !broken && labels.get() != null;
    }

    /**
     * The same for the drive mode's line: only a crash while drawing stops it (crashed) -- not a closure line that
     * failed once (broken), which used to take the blue line with it for the rest of the run.
     */
    private static boolean driveMapReady() {
        return onMap() && !crashed && labels.get() != null;
    }

    /** Blitzer.de's look: red edges, a light red middle, a thin red line in the middle; widths in dp by zoom. */
    private static final int OUTER = 0xFFE91D40, FILL = 0xFFFF9DA4, CENTER = 0xFFD7193D;
    private static final int[] ZOOMS = {0, 11, 14, 16, 18};
    private static final int[] W_OUTER = {3, 5, 7, 9, 12}, W_FILL = {1, 3, 5, 7, 9}, W_CENTER = {0, 1, 1, 1, 2};
    private static final int KEY = 0x7B1172;
    private static Object ownHelper;
    private static Object ownFor;

    // ---- state ----

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile WeakReference<Object> argA = new WeakReference<>(null), argB = new WeakReference<>(null);
    private static Object helper;
    private static Object helperA, helperB;
    /** Closure id -> drawn line. Main thread only. */
    private static final Map<Long, Object> DRAWN = new HashMap<>();
    private static volatile boolean broken, guardChecked;
    /** Maps went down while lines were being drawn (the guard): no lines at all this run. */
    private static volatile boolean crashed;
    /** Lines drawn this run with the guard set: only the first few -- a drawing that crashes Maps does so at once. */
    private static int guardedDraws;
    private static String problem = "";

    /** From the patched helper constructor (any kind): what Maps makes its line helpers of -- the latest wins. */
    public static void made(Object a, Object b) {
        Hooks.used(Hooks.LINES);
        if (a == null || b == null) return;
        argA = new WeakReference<>(a);
        argB = new WeakReference<>(b);
    }

    /** For the settings: why there are no lines, "" when there is no reason. */
    static String problem() {
        if (!hooked()) return BlitzerDe.t("Maps' Linien wurden in dieser Version nicht gefunden", "Maps' lines were not found in this version");
        return problem;
    }

    /** Draws the closures near the view, takes off the others. Main thread; cheap when nothing changed. */
    static void update() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(BlitzerLines::update);
            return;
        }
        try {
            updateNow();
        } catch (Throwable t) {
            broken = true;
            problem = String.valueOf(t);
            BlitzerDe.log("closure lines: " + t);
            clear();
        }
    }

    private static void updateNow() {
        Context c = App.context();
        if (!guardChecked && c != null) checkGuard(c);
        boolean on = hooked() && !broken && BlitzerDe.ON && BlitzerDe.MAP && BlitzerDe.CLOSURE_LINES && (BlitzerDe.HAZARDS & closureBit()) != 0;
        if (!on) {
            clear();
            return;
        }
        if (onMapReady()) {
            drawOnMap(c);
            return;
        }
        if (NavPins.linesDrawing()) {
            // Drawn over the map by NavPins (with Maps' own projection): not twice.
            clear();
            problem = "";
            return;
        }
        Object a = argA.get(), b = argB.get();
        if (a == null || b == null) {
            problem = BlitzerDe.t("wartet auf Maps' Karte", "waiting for Maps' map");
            return;
        }
        if (helper == null || helperA != a || helperB != b) {
            // A new map (or the first): the lines of the old one are gone with it.
            DRAWN.clear();
            helper = newHelper(a, b);
            helperA = a;
            helperB = b;
            if (helper == null) throw new IllegalStateException("no line helper");
        }
        Map<Long, BlitzerDe.Cam> want = new HashMap<>();
        for (BlitzerDe.Cam cam : BlitzerDe.closuresNear(MAX_LINES)) want.put(cam.id, cam);
        // Off the map now: taken off.
        for (Iterator<Map.Entry<Long, Object>> it = DRAWN.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Object> e = it.next();
            if (want.containsKey(e.getKey())) continue;
            erase(e.getValue());
            it.remove();
        }
        List<BlitzerDe.Cam> fresh = new ArrayList<>();
        for (BlitzerDe.Cam cam : want.values()) if (!DRAWN.containsKey(cam.id)) fresh.add(cam);
        if (fresh.isEmpty()) return;
        boolean guarded1 = guardOn(c);
        for (BlitzerDe.Cam cam : fresh) {
            double[] p = BlitzerDe.decodePolyline(cam.line);
            if (p.length < 4) continue;
            List<Object> points = new ArrayList<>();
            for (int i = 0; i + 1 < p.length; i += 2) points.add(point(p[i], p[i + 1]));
            Object handle = draw(helper, line(points), COLOUR);
            if (handle != null) DRAWN.put(cam.id, handle);
        }
        problem = "";
        if (guarded1) MAIN.postDelayed(() -> setGuard(c, false), GUARD_MS);
    }

    /** The closures near the view drawn by Maps' map engine itself, one line group each, in Blitzer.de's look. */
    private static void drawOnMap(Context c) {
        Object manager = labels.get();
        if (manager != ownFor) {
            // Another map (or the first): the lines of the old one went with it.
            DRAWN.clear();
            ownFor = manager;
        }
        ensureOwnHelper();
        Map<Long, BlitzerDe.Cam> want = new HashMap<>();
        for (BlitzerDe.Cam cam : BlitzerDe.closuresNear(MAX_LINES)) want.put(cam.id, cam);
        for (Iterator<Map.Entry<Long, Object>> it = DRAWN.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Object> e = it.next();
            if (want.containsKey(e.getKey())) continue;
            erase(e.getValue());
            it.remove();
        }
        int made = 0;
        boolean tried = false, guarded = false;
        for (BlitzerDe.Cam cam : want.values()) {
            if (DRAWN.containsKey(cam.id)) continue;
            if (!tried) {
                tried = true;
                guarded = guardOn(c);
            }
            double[] p = BlitzerDe.decodePolyline(cam.line);
            if (p.length < 4) continue;
            List<Object> points = new ArrayList<>();
            for (int i = 0; i + 1 < p.length; i += 2) points.add(point(p[i], p[i + 1]));
            Object group = group(manager);
            add(ownHelper, group, line(points), KEY);
            Object handle = finish(group);
            if (handle != null) {
                DRAWN.put(cam.id, handle);
                made++;
            }
        }
        problem = "";
        if (guarded) MAIN.postDelayed(() -> setGuard(c, false), GUARD_MS);
        if (made > 0) {
            if (Trace.on()) Trace.event("closure lines: " + made + " drawn in the map (" + DRAWN.size() + " in all)");
            BlitzerDe.log("closure lines: " + DRAWN.size() + " in the map");
        }
    }

    /** Our own line helper (made once), with the closures' style. */
    private static void ensureOwnHelper() {
        if (ownHelper != null) return;
        Object helper = newOwnHelper();
        Object style = style(OUTER, FILL, CENTER, W_OUTER, W_FILL, W_CENTER, ZOOMS);
        if (helper == null || style == null) throw new IllegalStateException("no line style");
        putStyle(helper, KEY, style);
        ownHelper = helper;
    }

    // ---- the drive mode's way ahead ----

    /** The way ahead (Drive): a calm blue, a little see-through, narrower than a route. */
    private static final int DRIVE_OUTER = 0xCC1967D2, DRIVE_FILL = 0xCC8AB4F8, DRIVE_COLOUR = 0xFF1A73E8;
    private static final int[] DW_OUTER = {2, 3, 5, 7, 9}, DW_FILL = {1, 2, 3, 5, 7}, DW_CENTER = {0, 0, 0, 0, 0};
    private static final int DRIVE_KEY = 0x7B1173;
    /** The last metres before a camera on the way, as on a route (BlitzerRoute): style keys from here, by colour and width. */
    private static final int STRETCH_KEY = 0x7B1180;
    /** BlitzerRoute.COLOURS' orange and red: Maps' colours for slower traffic and a jam. */
    private static final int SLOWER = 0xFFF29900, JAM = 0xFFE53935;
    private static final int[] SW_OUTER = {3, 4, 6, 9, 12}, SW_FILL = {2, 3, 4, 7, 9};
    private static final List<Object> driveHandles = new ArrayList<>();
    private static Object driveOwner;
    private static double[] driveDrawn;
    private static String driveKey = "";
    private static final java.util.Set<Integer> driveStyled = new java.util.HashSet<>();
    /**
     * Failed drawings of the drive mode's line in a row, and when the last was: tried again after a pause (a map just
     * being made anew, say) -- no longer off for the rest of the run after one error.
     */
    private static int driveFails;
    private static long driveFailAt;

    /** Draws the drive mode's way ahead anew when it changed, takes it off when there is none. Main thread. */
    static void updateDrive() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(BlitzerLines::updateDrive);
            return;
        }
        // After a failure: again after 2, 4, 8 ... up to 60 s (each fix asks; a new line need not wait for that).
        if (driveFails > 0 && SystemClock.uptimeMillis() - driveFailAt < Math.min(60_000L, 2000L << Math.min(5, driveFails - 1))) return;
        try {
            updateDriveNow();
        } catch (Throwable t) {
            driveFails++;
            driveFailAt = SystemClock.uptimeMillis();
            BlitzerDe.log("drive line: " + t + " (" + driveFails + " in a row, tried again soon)");
            try {
                eraseDrive();
            } catch (Throwable ignored) {
            }
        }
    }

    /** The colour of the last metres before a camera, as the route's (Route colour), or 0: none. */
    static int stretchColour() {
        int c = BlitzerDe.ROUTE_COLOUR;
        if (c <= 0 || c >= BlitzerRoute.COLOURS.length) return 0;
        if (c == BlitzerRoute.ORANGE) return SLOWER;
        if (c == BlitzerRoute.RED) return JAM;
        return BlitzerRoute.COLOURS[c];
    }

    /**
     * The pieces of the way [r] to colour: the last metres (the setting) before each camera warned about on it,
     * merged where they meet, as {from, to} metres along it. Empty when the colour or the warnings are off.
     */
    static List<double[]> stretches(BlitzerDe.Route r) {
        List<double[]> out = new ArrayList<>();
        int length = BlitzerDe.STRETCH_METRES[BlitzerDe.STRETCH];
        // Muted for a while: shown still (muting silences, it does not hide).
        if (r == null || length <= 0 || stretchColour() == 0 || !BlitzerDe.ON || !BlitzerDe.ALERT || BlitzerWarn.countryMuted()) return out;
        List<Double> at = new ArrayList<>();
        for (Map.Entry<Long, Double> e : r.along.entrySet()) {
            BlitzerDe.Cam cam = r.cams.get(e.getKey());
            if (cam == null || cam.hazard() || !BlitzerDe.warnable(cam) || BlitzerWarn.muted(cam) || BlitzerWarn.dismissed(cam)) continue;
            // A camera of the other carriageway (Direction): not warned about, so no colour before it either.
            if (Direction.active() && Direction.otherSide(cam, BlitzerWarn.bearingAt(r, e.getValue()))) continue;
            at.add(e.getValue());
        }
        java.util.Collections.sort(at);
        double total = r.cum[r.cum.length - 1];
        for (double a : at) {
            double from = Math.max(0, a - length), to = Math.min(total, a);
            if (to - from < 10) continue;
            double[] last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && from <= last[1]) last[1] = Math.max(last[1], to);
            else out.add(new double[]{from, to});
        }
        return out;
    }

    /** The part of [line] (with its running metres [cum]) from [from] to [to] metres, cut where those fall. */
    static double[] piece(double[] line, double[] cum, double from, double to) {
        List<Double> p = new ArrayList<>();
        int n = Math.min(cum.length, line.length / 2);
        for (int i = 0; i + 1 < n; i++) {
            double a = cum[i], b = cum[i + 1];
            if (b < from || a > to || b <= a) continue;
            if (p.isEmpty()) {
                double f = Math.max(0, (from - a) / (b - a));
                p.add(line[2 * i] + (line[2 * i + 2] - line[2 * i]) * f);
                p.add(line[2 * i + 1] + (line[2 * i + 3] - line[2 * i + 1]) * f);
            }
            double f = Math.min(1, (to - a) / (b - a));
            p.add(line[2 * i] + (line[2 * i + 2] - line[2 * i]) * f);
            p.add(line[2 * i + 1] + (line[2 * i + 3] - line[2 * i + 1]) * f);
            if (b >= to) break;
        }
        double[] out = new double[p.size()];
        for (int i = 0; i < out.length; i++) out[i] = p.get(i);
        return out;
    }

    private static void updateDriveNow() {
        double[] line = hooked() && !crashed && Drive.LINE && BlitzerDe.ON ? Drive.line() : null;
        if (line == null || line.length < 4) {
            eraseDrive();
            return;
        }
        // The pieces before the cameras: on the way the warnings use (it runs along the same roads as the line).
        BlitzerDe.Route r = Drive.route();
        List<double[]> pieces = new ArrayList<>();
        int colour = stretchColour(), width = BlitzerDe.ROUTE_WIDTH;
        StringBuilder key = new StringBuilder().append(colour).append('|').append(width);
        if (r != null) {
            double here = Drive.hereOn(r);
            for (double[] s : stretches(r)) {
                if (s[1] < here) continue;   // passed
                double[] p = piece(r.line, r.cum, s[0], s[1]);
                if (p.length < 4) continue;
                pieces.add(p);
                // Where the piece lies (about 10 m), not its metres on this fix's way: drawn again only when it moved.
                key.append(String.format(java.util.Locale.ROOT, "|%.4f,%.4f-%.4f,%.4f", p[0], p[1], p[p.length - 2], p[p.length - 1]));
            }
        }
        // The same line on the same map: nothing to do (a new map took the old line with it).
        boolean sameMap = driveMapReady() ? driveOwner == labels.get() : driveOwner == helper && helperA == argA.get() && helperB == argB.get();
        if (line == driveDrawn && key.toString().equals(driveKey) && sameMap) return;
        Context c = App.context();
        if (!guardChecked && c != null) checkGuard(c);
        if (crashed) {
            eraseDrive();
            return;
        }
        boolean guarded = false;
        List<Object> handles = new ArrayList<>();
        Object owner;
        if (driveMapReady()) {
            Object manager = labels.get();
            ensureOwnHelper();
            if (driveStyled.add(DRIVE_KEY)) {
                Object style = style(DRIVE_OUTER, DRIVE_FILL, DRIVE_FILL, DW_OUTER, DW_FILL, DW_CENTER, ZOOMS);
                if (style == null) {
                    driveStyled.remove(DRIVE_KEY);
                    throw new IllegalStateException("no line style");
                }
                putStyle(ownHelper, DRIVE_KEY, style);
            }
            int sKey = STRETCH_KEY + Math.max(0, BlitzerDe.ROUTE_COLOUR) * 4 + width;
            if (!pieces.isEmpty() && !driveStyled.contains(sKey)) {
                float f = BlitzerRoute.WIDTHS[Math.max(0, Math.min(BlitzerRoute.WIDTHS.length - 1, width))];
                int[] wo = new int[SW_OUTER.length], wf = new int[SW_FILL.length];
                for (int i = 0; i < wo.length; i++) {
                    wo[i] = Math.max(1, Math.round(SW_OUTER[i] * f));
                    wf[i] = Math.max(1, Math.round(SW_FILL[i] * f));
                }
                Object style = style(colour, colour, colour, wo, wf, DW_CENTER, ZOOMS);
                if (style != null) {
                    putStyle(ownHelper, sKey, style);
                    driveStyled.add(sKey);
                }
            }
            if (guardOn(c)) guarded = true;
            Object group = group(manager);
            add(ownHelper, group, line(points(line)), DRIVE_KEY);
            // Over the blue line: the last metres before each camera in the route's colour.
            if (driveStyled.contains(sKey)) for (double[] p : pieces) add(ownHelper, group, line(points(p)), sKey);
            handles.add(finish(group));
            owner = manager;
        } else {
            Object a = argA.get(), b = argB.get();
            if (a == null || b == null) return;
            if (helper == null || helperA != a || helperB != b) {
                DRAWN.clear();
                helper = newHelper(a, b);
                helperA = a;
                helperB = b;
                if (helper == null) throw new IllegalStateException("no line helper");
            }
            if (guardOn(c)) guarded = true;
            handles.add(draw(helper, line(points(line)), DRIVE_COLOUR));
            for (double[] p : pieces) handles.add(draw(helper, line(points(p)), colour));
            owner = helper;
        }
        // The new line first, then the old one off: no moment without one.
        eraseDrive();
        driveHandles.addAll(handles);
        driveOwner = owner;
        driveDrawn = line;
        driveKey = key.toString();
        driveFails = 0;
        if (guarded) MAIN.postDelayed(() -> setGuard(c, false), GUARD_MS);
    }

    private static List<Object> points(double[] line) {
        List<Object> points = new ArrayList<>(line.length / 2);
        for (int i = 0; i + 1 < line.length; i += 2) points.add(point(line[i], line[i + 1]));
        return points;
    }

    /** Takes the drive mode's line off (when its map is still the one it was drawn on). */
    private static void eraseDrive() {
        List<Object> hs = new ArrayList<>(driveHandles);
        driveHandles.clear();
        driveDrawn = null;
        driveKey = "";
        if (hs.isEmpty()) return;
        Object owner = driveOwner;
        driveOwner = null;
        if (owner != labels.get() && owner != helper) return;   // its map is gone, and the line with it
        for (Object h : hs) {
            if (h == null) continue;
            try {
                erase(h);
            } catch (Throwable ignored) {
            }
        }
    }

    /** For the diagnosis: how the drive mode's blue line stands. */
    static String driveState() {
        if (!hooked()) return BlitzerDe.t("Maps' Linien nicht gefunden", "Maps' lines not found");
        if (crashed) return BlitzerDe.t("aus (Absturz beim Zeichnen)", "off (a crash while drawing)");
        if (driveFails > 0) return BlitzerDe.f("Fehler (%s×), neuer Versuch", "error (%s×), trying again", driveFails);
        if (!driveHandles.isEmpty()) return BlitzerDe.t("gezeichnet", "drawn");
        if (!driveMapReady() && (argA.get() == null || argB.get() == null)) return BlitzerDe.t("wartet auf Maps' Karte", "waiting for Maps' map");
        return BlitzerDe.t("keine (kein Weg)", "none (no way)");
    }

    /** For the recording: how the lines are drawn. */
    static String state() {
        if (!hooked()) return "nicht gefunden";
        if (broken) return "aus: " + problem;
        if (onMapReady()) return "in der Karte: " + DRAWN.size();
        return NavPins.linesDrawing() ? "über der Karte" : problem.isEmpty() ? "Maps-Helfer: " + DRAWN.size() : problem;
    }

    /** Takes every line off (lines off, or a new map). */
    static void clear() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(BlitzerLines::clear);
            return;
        }
        for (Object handle : DRAWN.values()) {
            try {
                erase(handle);
            } catch (Throwable ignored) {
            }
        }
        DRAWN.clear();
    }

    static int closureBit() {
        int i = java.util.Arrays.asList(BlitzerDe.HAZARD_CODES).indexOf("closure");
        return i < 0 ? 0 : 1 << i;
    }

    // ---- the crash guard ----

    private static File guard(Context c) {
        return new File(c.getFilesDir(), "blitzer_lines_drawing");
    }

    /**
     * The guard set for a drawing about to happen: only for the first few of a run and only with Maps on the screen.
     * Set for every redraw of the drive mode's line (every few hundred metres), Maps closed or killed in the background
     * while driving looked like a crash -- and the next run drew no lines, the blue one included.
     */
    private static boolean guardOn(Context c) {
        if (c == null || guardedDraws >= 3 || Gps.resumedCount() == 0) return false;
        guardedDraws++;
        setGuard(c, true);
        return true;
    }

    private static void setGuard(Context c, boolean on) {
        try {
            File f = guard(c);
            if (on) {
                f.createNewFile();
            } else if (f.delete()) {
                // Drawn and Maps still up: the count of runs that went down while drawing starts again.
                BlitzerDe.prefs(c).edit().remove(KEY_GUARD_HITS).apply();
            }
        } catch (Throwable ignored) {
        }
    }

    private static final String KEY_GUARD_HITS = "blitzer_lines_guard_hits";

    /** Once a process: a mark still there means Maps went down while drawing lines -- lines off then. */
    private static void checkGuard(Context c) {
        guardChecked = true;
        File f = guard(c);
        if (!f.exists()) return;
        f.delete();
        // Maps went down within 5 s of drawing lines (a crash -- or just closed): this run without lines; three runs
        // in a row like that, and the lines stay off until switched on again.
        int hits = BlitzerDe.prefs(c).getInt(KEY_GUARD_HITS, 0) + 1;
        BlitzerDe.prefs(c).edit().putInt(KEY_GUARD_HITS, hits).apply();
        broken = true;
        crashed = true;
        if (hits >= 3) {
            BlitzerDe.prefs(c).edit().remove(KEY_GUARD_HITS).apply();
            BlitzerDe.setPref(c, BlitzerDe.KEY_CLOSURE_LINES, false);
            BlitzerDe.CLOSURE_LINES = false;
            problem = BlitzerDe.t("nach drei Abstürzen beim Zeichnen ausgeschaltet", "turned off after three crashes while drawing");
        } else {
            problem = BlitzerDe.t("nach einem Absturz für diesmal aus", "off for this run after a crash");
        }
        BlitzerDe.log("closure lines: off for this run, Maps went down while drawing (" + hits + " in a row)");
    }
}
