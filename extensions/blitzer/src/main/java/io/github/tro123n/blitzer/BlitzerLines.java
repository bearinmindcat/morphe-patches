package io.github.tro123n.blitzer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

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
    private static final long GUARD_MS = 20_000;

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

    // ---- state ----

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile WeakReference<Object> argA = new WeakReference<>(null), argB = new WeakReference<>(null);
    private static Object helper;
    private static Object helperA, helperB;
    /** Closure id -> drawn line. Main thread only. */
    private static final Map<Long, Object> DRAWN = new HashMap<>();
    private static volatile boolean broken, guardChecked;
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
        if (!on || NavPins.linesDrawing()) {
            // Drawn over the map by NavPins (with Maps' own projection): not twice.
            clear();
            if (NavPins.linesDrawing()) problem = "";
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
        if (c != null) setGuard(c, true);
        for (BlitzerDe.Cam cam : fresh) {
            double[] p = BlitzerDe.decodePolyline(cam.line);
            if (p.length < 4) continue;
            List<Object> points = new ArrayList<>();
            for (int i = 0; i + 1 < p.length; i += 2) points.add(point(p[i], p[i + 1]));
            Object handle = draw(helper, line(points), COLOUR);
            if (handle != null) DRAWN.put(cam.id, handle);
        }
        problem = "";
        if (c != null) MAIN.postDelayed(() -> setGuard(c, false), GUARD_MS);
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

    private static void setGuard(Context c, boolean on) {
        try {
            File f = guard(c);
            if (on) f.createNewFile();
            else f.delete();
        } catch (Throwable ignored) {
        }
    }

    /** Once a process: a mark still there means Maps went down while drawing lines -- lines off then. */
    private static void checkGuard(Context c) {
        guardChecked = true;
        File f = guard(c);
        if (!f.exists()) return;
        f.delete();
        // Maps' own line helper rests for this run; the setting stays (NavPins draws the lines over the map anyway).
        broken = true;
        problem = BlitzerDe.t("Maps' Linien nach einem Absturz für diesmal aus", "Maps' lines off for this run after a crash");
        BlitzerDe.log("closure lines: Maps' helper off for this run after Maps went down while drawing");
    }
}
