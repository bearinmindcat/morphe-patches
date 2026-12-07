package io.github.tro123n.blitzer;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The last metres before a camera, coloured on Maps' own route line. Maps draws its route from a renderable
 * polyline: road stretches carry the traffic colours (slower traffic orange, jams red) and styled segments a
 * style of their own, each from a start for a length in metres along the line. The patch hands each polyline,
 * as it is built, to [stretches] and [segments]; for a driving route they add the 100 to 300 m before every
 * camera on it -- drawn by Maps itself, so it lies on the road in every view:
 *
 *  - in orange or red as a road stretch of slower traffic or a jam (where Maps shows traffic itself, its own
 *    colour stays);
 *  - in any other colour (purple by default) as a styled segment of our own style id ([styleId]). Maps' route
 *    style lookup turns each piece's style id into a style; for ours, [resolve] gives a style of that colour,
 *    made the way Maps makes the coloured lines of transit routes: carrying its whole description when Maps'
 *    drawing engine draws the route (the engine knows only the style ids of Maps' server: a style id of ours
 *    drew as a gap), made by the style table when Maps' own code does.
 *
 * The polyline is built when Maps gets a route or new traffic for it; cameras loaded later show on the next
 * build.
 */
public final class BlitzerRoute {
    private BlitzerRoute() {}

    /** Marks the road stretches we add (a bit Maps' message does not use), so a rebuilt line drops them first. */
    static final int MARK = 1 << 29;
    /** Our style id: the styled segments we add carry it, and Maps' style table answers it with [paint]. */
    static final int MARKER = 1_999_999_001;
    /** How far from the line a camera may be and still count as on it. */
    private static final double MATCH_M = 40;
    /** Shorter pieces are left out. */
    private static final int MIN_PIECE_M = 10;
    private static final double CELL = 0.002, PAD = 0.0006;
    /** Maps measures its line with this earth radius, in metres (and rounds the running sums). */
    private static final double EARTH = 6_367_000.0;

    /** The colours of [BlitzerDe.ROUTE_COLOUR] (index 1 on); 0 for the traffic colours. */
    static final int[] COLOURS = {0, 0xFF9C27B0, 0xFFE91E63, 0xFF00BCD4, 0xFFFFC107, 0, 0};
    static final int ORANGE = 5, RED = 6;
    /** The line's width by zoom (as Maps' transit lines are made), times the width chosen. */
    private static final int[] ZOOMS = {0, 4, 8, 16};
    private static final int[] FILL = {4, 6, 9, 14}, EDGE = {6, 8, 12, 18};
    static final float[] WIDTHS = {0.7f, 1f, 1.4f};

    // ---- rewritten by the patch ---------------------------------------------------------------

    /** Whether the route line hook is in. */
    static boolean hooked() { return false; }

    /** Whether our own colours (styled segments, style id, style table) are in too. */
    static boolean paintable() { return false; }

    /** Why the route line hook is not in (or our own colours), as the patch found it; null when it is. */
    static String problem() { return null; }

    static String paintProblem() { return null; }

    /** The polyline's line. */
    static Object line(Object renderable) { return null; }

    /** The polyline's travel mode (an enum: DRIVE, TWO_WHEELER, WALK ...). */
    static Object mode(Object renderable) { return null; }

    /** The line's points as lat,lng pairs. */
    static double[] points(Object line) { return null; }

    /** A new road stretch from [start] for [meters] in traffic style [style], marked as ours. */
    static Object stretch(int style, int start, int meters) { return null; }

    static int start(Object stretch) { return 0; }

    static int meters(Object stretch) { return 0; }

    static int style(Object stretch) { return 0; }

    static int bits(Object stretch) { return 0; }

    /** The traffic styles' numbers: slower traffic (orange), jam (red). */
    static int slower() { return 1; }

    static int jam() { return 2; }

    /** A new styled segment from [start] for [length] metres in style [style]. */
    static Object segment(int start, int length, int style) { return null; }

    /** A styled segment's style, or -1. */
    static int segmentStyle(Object segment) { return -1; }

    /** A new style id of Maps' kind, numbered [number]. */
    static Object newMarker(int number) { return null; }

    /** A style id's number (Maps' "unknown" id throws). */
    static int idNumber(Object id) { return -1; }

    /** A route style description of Maps' kind: lines of [fill] edged in [edge], [fillWidths] and [edgeWidths] by [zooms]. */
    static Object build(int edge, int fill, int[] fillWidths, int[] edgeWidths, int[] zooms) { return null; }

    /** Maps' style table [table] makes a style of the description [proto] (for Maps' own drawing code). */
    static Object register(Object table, Object proto) { return null; }

    /** A style carrying the description [proto] whole, from Maps' default style maker (for Maps' drawing engine). */
    static Object inline(Object proto) { return null; }

    // ---- the hooks -------------------------------------------------------------------------------

    /**
     * From the patched polyline constructor, on any thread: its road stretches [list] with ours (orange or
     * red), or [list] as it is.
     */
    public static List<Object> stretches(List<Object> list, Object renderable) {
        try {
            List<Object> out = addStretches(list, renderable);
            return out != null ? out : list;
        } catch (Throwable t) {
            BlitzerDe.log("route colour: " + t);
            return list;
        }
    }

    /** From the patched polyline constructor: its styled segments [list] with ours (own colours), or [list]. */
    public static List<Object> segments(List<Object> list, Object renderable) {
        try {
            List<Object> out = addSegments(list, renderable);
            return out != null ? out : list;
        } catch (Throwable t) {
            BlitzerDe.log("route colour: " + t);
            return list;
        }
    }

    private static volatile Object marker;
    private static volatile boolean broken;

    /** From the patched segment-to-style-id lookup: our style id for our segments, else null (Maps' own). */
    public static Object styleId(Object segment) {
        Hooks.used(Hooks.ROUTE);
        try {
            if (segment == null || segmentStyle(segment) != MARKER || !painting()) return null;
            Object m = marker;
            if (m == null) marker = m = newMarker(MARKER);
            return m;
        } catch (Throwable t) {
            BlitzerDe.log("route colour id: " + t);
            return null;
        }
    }

    /** From the patched route style lookup, with a piece's style id: whether it is ours. */
    public static boolean ours(Object id) {
        try {
            Object m = marker;   // none made: no pieces of ours
            return m != null && id != null && (id == m || idNumber(id) == MARKER);
        } catch (Throwable t) {
            return false;   // Maps' "unknown" id has no number
        }
    }

    private static volatile int lastWay = -1;

    /**
     * From the patched route style lookup, for a piece of ours: its style. Maps draws a route one of two ways
     * ([way]): through its drawing engine (0), which knows only the style ids of Maps' server and styles that
     * carry their whole description -- ours then carries it, as Maps' transit lines do; or through its own code,
     * which asks the style table [table] -- ours made there. Null when no style can be made.
     */
    public static Object resolve(int way, Object table) {
        Hooks.used(Hooks.ROUTE);
        Object style = way == 0 ? engineStyle() : table == null ? null : paint(table);
        if (style == null) {
            // A piece without a style draws as a gap: no pieces of ours from the next build on.
            broken = true;
        } else if (way != lastWay) {
            lastWay = way;
            BlitzerDe.log("route colour: drawn by " + (way == 0 ? "the engine" : "Maps' code"));
        }
        return style;
    }

    private static final Map<Object, Map<Integer, Object>> PAINTS = new WeakHashMap<>();
    private static final Map<Integer, Object> ENGINE = new HashMap<>();

    /** Our style for Maps' drawing engine, in the colour and width chosen: carrying its description, made once. */
    private static Object engineStyle() {
        synchronized (PAINTS) {
            try {
                int key = styleKey();
                Object style = ENGINE.get(key);
                if (style != null) return style;
                Object proto = description();
                style = proto == null ? null : inline(proto);
                if (style == null) throw new IllegalStateException("no style");
                ENGINE.put(key, style);
                BlitzerDe.log("route colour: engine style " + Integer.toHexString(chosen()) + " made");
                return style;
            } catch (Throwable t) {
                BlitzerDe.log("route colour engine style: " + t);
                return null;
            }
        }
    }

    /** Our style from Maps' style table [table], in the colour and width chosen: made once a table. */
    public static Object paint(Object table) {
        // Its own lock: Maps' style table calls in here, the polyline builds take the class's.
        synchronized (PAINTS) {
            try {
                int key = styleKey();
                Map<Integer, Object> made = PAINTS.get(table);
                if (made == null) PAINTS.put(table, made = new HashMap<>());
                Object style = made.get(key);
                if (style != null) return style;
                Object proto = description();
                style = proto == null ? null : register(table, proto);
                if (style == null) throw new IllegalStateException("no style");
                made.put(key, style);
                BlitzerDe.log("route colour: style " + Integer.toHexString(chosen()) + " made");
                return style;
            } catch (Throwable t) {
                BlitzerDe.log("route colour style: " + t);
                return null;
            }
        }
    }

    /** The colour drawn: the own colour chosen (purple when the choice is orange, red or off). */
    private static int chosen() {
        int colour = colour();
        return colour != 0 ? colour : COLOURS[1];
    }

    private static int styleKey() {
        return chosen() * 31 + BlitzerDe.ROUTE_WIDTH;
    }

    /** Our line's description: the colour chosen, edged a little darker, as wide as chosen. */
    private static Object description() {
        int colour = chosen();
        float k = WIDTHS[Math.max(0, Math.min(WIDTHS.length - 1, BlitzerDe.ROUTE_WIDTH))];
        int[] fill = new int[FILL.length], edge = new int[EDGE.length];
        for (int i = 0; i < fill.length; i++) {
            fill[i] = Math.max(1, Math.round(FILL[i] * k));
            edge[i] = Math.max(fill[i] + 1, Math.round(EDGE[i] * k));
        }
        return build(darker(colour), colour, fill, edge, ZOOMS.clone());
    }

    private static int darker(int colour) {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(colour, hsv);
        hsv[2] *= 0.62f;
        return android.graphics.Color.HSVToColor(0xFF, hsv);
    }

    /** The own colour chosen, or 0 for the traffic colours (orange, red) and off. */
    private static int colour() {
        int c = BlitzerDe.ROUTE_COLOUR;
        return c > 0 && c < COLOURS.length ? COLOURS[c] : 0;
    }

    /** Whether our own colour is drawn now: chosen, the hooks in, nothing broken. */
    private static boolean painting() {
        return colour() != 0 && paintable() && !broken;
    }

    // ---- what to add ---------------------------------------------------------------------------

    private static final List<String> DRIVING = Arrays.asList("DRIVE", "TWO_WHEELER");
    private static int lastAdded = -1;

    private static synchronized List<Object> addStretches(List<Object> in, Object renderable) {
        if (in == null) return null;
        List<Object> theirs = new ArrayList<>(in.size());
        for (Object s : in) if (s == null || (bits(s) & MARK) == 0) theirs.add(s);
        boolean hadOurs = theirs.size() != in.size();
        List<Object> keep = hadOurs ? Collections.unmodifiableList(theirs) : null;
        // Orange or red; an own colour that cannot be drawn falls back to orange.
        int choice = BlitzerDe.ROUTE_COLOUR;
        if (choice == 0 || (choice != ORANGE && choice != RED && painting())) return keep;
        List<int[]> ranges = ranges(renderable);
        if (ranges == null) return keep;
        // Maps' own traffic wins: only where the line is not coloured already (stretches never overlap).
        for (Object s : theirs) {
            if (s == null || style(s) == 0) continue;
            int a = start(s), b = a + meters(s);
            List<int[]> cut = new ArrayList<>(ranges.size() + 1);
            for (int[] r : ranges) {
                if (b <= r[0] || a >= r[1]) {
                    cut.add(r);
                    continue;
                }
                if (a - r[0] >= MIN_PIECE_M) cut.add(new int[]{r[0], a});
                if (r[1] - b >= MIN_PIECE_M) cut.add(new int[]{b, r[1]});
            }
            ranges = cut;
        }
        int style = choice == RED ? jam() : slower();
        List<Object> out = new ArrayList<>(theirs);
        int added = 0;
        for (int[] r : ranges) {
            Object s = stretch(style, r[0], r[1] - r[0]);
            if (s == null) break;
            out.add(s);
            added++;
        }
        logAdded(added, "stretches");
        return added == 0 ? keep : Collections.unmodifiableList(out);
    }

    private static synchronized List<Object> addSegments(List<Object> in, Object renderable) {
        if (in == null) return null;
        List<Object> theirs = new ArrayList<>(in.size());
        for (Object s : in) if (s == null || segmentStyle(s) != MARKER) theirs.add(s);
        boolean hadOurs = theirs.size() != in.size();
        List<Object> keep = hadOurs ? Collections.unmodifiableList(theirs) : null;
        if (!painting()) return keep;
        List<int[]> ranges = ranges(renderable);
        if (ranges == null) return keep;
        // Our colour wins here: the last metres before a camera are what this is for.
        List<Object> out = new ArrayList<>(theirs);
        int added = 0;
        for (int[] r : ranges) {
            Object s = segment(r[0], r[1] - r[0], MARKER);
            if (s == null) break;
            out.add(s);
            added++;
        }
        logAdded(added, "segments");
        return added == 0 ? keep : Collections.unmodifiableList(out);
    }

    private static void logAdded(int added, String what) {
        if (added == lastAdded) return;
        lastAdded = added;
        BlitzerDe.log("route colour: " + added + " " + what);
    }

    /** [camera - length, camera] for each camera on a driving route's line, merged where they meet; or null. */
    private static List<int[]> ranges(Object renderable) {
        int length = BlitzerDe.STRETCH_METRES[BlitzerDe.STRETCH];
        if (length <= 0 || !active()) return null;
        Object mode = mode(renderable);
        if (!(mode instanceof Enum) || !DRIVING.contains(((Enum<?>) mode).name())) return null;
        Line line = lineOf(line(renderable));
        if (line == null || line.cams.length == 0) return null;
        List<int[]> ranges = new ArrayList<>();
        for (int at : line.cams) {
            int from = Math.max(0, at - length), to = Math.min(line.total, at);
            if (to - from < MIN_PIECE_M) continue;
            int[] last = ranges.isEmpty() ? null : ranges.get(ranges.size() - 1);
            if (last != null && from <= last[1]) last[1] = Math.max(last[1], to);
            else ranges.add(new int[]{from, to});
        }
        return ranges.isEmpty() ? null : ranges;
    }

    /**
     * As for the badge: warnings on, not in a country chosen to stay silent. Muted for a while it stays: muting
     * silences, what is shown stays (the badge colours the last metres then too).
     */
    private static boolean active() {
        return BlitzerDe.ON && BlitzerDe.ALERT && !BlitzerWarn.countryMuted();
    }

    // ---- the line and its cameras ------------------------------------------------------------

    /** A line: its points, Maps' offsets along it (metres), and where its cameras are on it. */
    private static final class Line {
        final double[] points;
        final int[] offsets;
        final int total;
        int[] cams = new int[0];
        int data = -1;

        Line(double[] points, int[] offsets) {
            this.points = points;
            this.offsets = offsets;
            this.total = offsets[offsets.length - 1];
        }
    }

    private static WeakReference<Object> cachedFor = new WeakReference<>(null);
    private static Line cached;

    /** The line of [polyline]: worked out once per line, its cameras again when the data changes. */
    private static Line lineOf(Object polyline) {
        if (polyline == null) return null;
        Line line = cachedFor.get() == polyline ? cached : null;
        if (line == null) {
            double[] p = points(polyline);
            if (p == null || p.length < 4 || p.length > 2 * 60_000) return null;
            Line was = cached;
            // The same line in a new polyline (a rebuild for traffic, say): its offsets and cameras stay.
            line = was != null && Arrays.equals(was.points, p) ? was : new Line(p, offsets(p));
            cachedFor = new WeakReference<>(polyline);
            cached = line;
        }
        int data = BlitzerDe.DATA;
        if (line.data != data) {
            line.cams = cameras(line);
            line.data = data;
        }
        return line;
    }

    /** Maps' own offsets: the running haversine sum to each point, rounded. */
    private static int[] offsets(double[] p) {
        int n = p.length / 2;
        int[] off = new int[n];
        double sum = 0;
        for (int i = 1; i < n; i++) {
            double lat1 = Math.toRadians(p[2 * i - 2]), lat2 = Math.toRadians(p[2 * i]);
            double dLat = lat2 - lat1, dLng = Math.toRadians(p[2 * i + 1] - p[2 * i - 1]);
            double h = Math.sin(dLat * 0.5) * Math.sin(dLat * 0.5) + Math.sin(dLng * 0.5) * Math.sin(dLng * 0.5) * Math.cos(lat1) * Math.cos(lat2);
            sum += 2 * Math.asin(Math.sqrt(Math.min(1.0, h))) * EARTH;
            off[i] = Math.round((float) sum);
        }
        return off;
    }

    private static long cell(double lat, double lng) {
        return ((long) Math.floor(lat / CELL)) << 32 | (((long) Math.floor(lng / CELL)) & 0xffffffffL);
    }

    /** Where the cameras warned about lie on [line], in metres from its start, sorted. */
    private static int[] cameras(Line line) {
        double[] p = line.points;
        int n = p.length / 2;
        double s = 90, w = 180, nn = -90, e = -180;
        for (int i = 0; i < n; i++) {
            s = Math.min(s, p[2 * i]);
            nn = Math.max(nn, p[2 * i]);
            w = Math.min(w, p[2 * i + 1]);
            e = Math.max(e, p[2 * i + 1]);
        }
        List<BlitzerDe.Cam> cams = BlitzerDe.routeCameras(s - PAD, w - PAD, nn + PAD, e + PAD);
        if (cams.isEmpty()) return new int[0];
        // The line's segments by cell, each in every cell its box (plus the match distance) touches.
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (int i = 0; i + 1 < n; i++) {
            double la = Math.min(p[2 * i], p[2 * i + 2]) - PAD, lb = Math.max(p[2 * i], p[2 * i + 2]) + PAD;
            double ga = Math.min(p[2 * i + 1], p[2 * i + 3]) - PAD, gb = Math.max(p[2 * i + 1], p[2 * i + 3]) + PAD;
            long y0 = (long) Math.floor(la / CELL), y1 = (long) Math.floor(lb / CELL);
            long x0 = (long) Math.floor(ga / CELL), x1 = (long) Math.floor(gb / CELL);
            if ((y1 - y0 + 1) * (x1 - x0 + 1) > 4000) continue;   // a jump across the map, not a road
            for (long y = y0; y <= y1; y++) {
                for (long x = x0; x <= x1; x++) {
                    long key = y << 32 | (x & 0xffffffffL);
                    List<Integer> list = grid.get(key);
                    if (list == null) grid.put(key, list = new ArrayList<>(4));
                    list.add(i);
                }
            }
        }
        List<Integer> found = new ArrayList<>();
        for (BlitzerDe.Cam cam : cams) {
            List<Integer> segments = grid.get(cell(cam.lat, cam.lng));
            if (segments == null) continue;
            double kx = Math.cos(Math.toRadians(cam.lat)) * 111_320, ky = 110_540;
            List<Integer> mine = new ArrayList<>(2);
            for (int i : segments) {
                double ax = (p[2 * i + 1] - cam.lng) * kx, ay = (p[2 * i] - cam.lat) * ky;
                double bx = (p[2 * i + 3] - cam.lng) * kx, by = (p[2 * i + 2] - cam.lat) * ky;
                double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
                double t = len <= 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
                double px = ax + t * dx, py = ay + t * dy;
                if (px * px + py * py > MATCH_M * MATCH_M) continue;
                // A camera of the other carriageway (Direction) is not coloured on this route.
                if (Direction.otherSideKnown(cam, Roads.bearing(p[2 * i], p[2 * i + 1], p[2 * i + 2], p[2 * i + 3]))) continue;
                int at = (int) Math.round(line.offsets[i] + t * (line.offsets[i + 1] - line.offsets[i]));
                // Each time the line passes the camera, once (neighbouring segments meet at a point).
                boolean seen = false;
                for (int m : mine) if (Math.abs(m - at) < 60) seen = true;
                if (!seen) mine.add(at);
            }
            found.addAll(mine);
        }
        int[] out = new int[found.size()];
        for (int i = 0; i < out.length; i++) out[i] = found.get(i);
        Arrays.sort(out);
        return out;
    }
}
