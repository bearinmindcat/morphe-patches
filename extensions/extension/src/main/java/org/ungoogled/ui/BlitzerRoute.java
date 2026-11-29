package org.ungoogled.ui;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The last metres before a camera, coloured on Maps' own route line. Maps draws its route from a renderable
 * polyline whose road stretches carry the traffic colours (slower traffic orange, jams red), each a start and a
 * length in metres along the line. The patch hands every such polyline to [stretches] as it is built; for a
 * driving route this adds a stretch of the colour chosen over the 100 to 300 m before each camera on it --
 * drawn by Maps itself, so it lies on the road in every view. Maps' own traffic stays as it is: where it
 * already colours the line, nothing is added.
 *
 * The polyline is built when Maps gets a route or new traffic for it; cameras loaded later show on the next
 * build.
 */
public final class BlitzerRoute {
    private BlitzerRoute() {}

    /** Marks the stretches we add (a bit Maps' message does not use), so a rebuilt line drops them first. */
    static final int MARK = 1 << 29;
    /** How far from the line a camera may be and still count as on it. */
    private static final double MATCH_M = 40;
    /** Shorter pieces are left out. */
    private static final int MIN_PIECE_M = 10;
    private static final double CELL = 0.002, PAD = 0.0006;
    /** Maps measures its line with this earth radius, in metres (and rounds the running sums). */
    private static final double EARTH = 6_367_000.0;

    // ---- rewritten by the patch ---------------------------------------------------------------

    /** Whether the route line hook is in. */
    static boolean hooked() { return false; }

    /** The polyline's road stretches (a List). */
    static Object list(Object renderable) { return null; }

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

    // ---- the hook --------------------------------------------------------------------------------

    /**
     * From the patched polyline constructor, on any thread: its road stretches with ours, or null to keep
     * Maps' own as they are.
     */
    public static List<Object> stretches(Object renderable) {
        try {
            return compute(renderable);
        } catch (Throwable t) {
            BlitzerDe.log("route colour: " + t);
            return null;
        }
    }

    private static final List<String> DRIVING = Arrays.asList("DRIVE", "TWO_WHEELER");
    private static int lastAdded = -1;

    private static synchronized List<Object> compute(Object renderable) {
        Object raw = list(renderable);
        if (!(raw instanceof List)) return null;
        List<?> in = (List<?>) raw;
        List<Object> theirs = new ArrayList<>(in.size());
        for (Object s : in) if (s == null || (bits(s) & MARK) == 0) theirs.add(s);
        boolean hadOurs = theirs.size() != in.size();
        List<Object> keep = hadOurs ? Collections.unmodifiableList(theirs) : null;
        int length = BlitzerDe.STRETCH_METRES[BlitzerDe.STRETCH];
        if (BlitzerDe.ROUTE_COLOUR == 0 || length <= 0 || !active()) return keep;
        Object mode = mode(renderable);
        if (!(mode instanceof Enum) || !DRIVING.contains(((Enum<?>) mode).name())) return keep;
        Line line = lineOf(line(renderable));
        if (line == null || line.cams.length == 0) return keep;
        // [camera - length, camera] for each camera on the line, merged where they meet.
        List<int[]> ranges = new ArrayList<>();
        for (int at : line.cams) {
            int from = Math.max(0, at - length), to = Math.min(line.total, at);
            if (to - from < MIN_PIECE_M) continue;
            int[] last = ranges.isEmpty() ? null : ranges.get(ranges.size() - 1);
            if (last != null && from <= last[1]) last[1] = Math.max(last[1], to);
            else ranges.add(new int[]{from, to});
        }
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
        int style = BlitzerDe.ROUTE_COLOUR == 2 ? jam() : slower();
        List<Object> out = new ArrayList<>(theirs);
        int added = 0;
        for (int[] r : ranges) {
            Object s = stretch(style, r[0], r[1] - r[0]);
            if (s == null) break;
            out.add(s);
            added++;
        }
        if (added != lastAdded) {
            lastAdded = added;
            BlitzerDe.log("route colour: " + added + " stretches, " + line.cams.length + " cameras on " + (line.total / 1000) + " km");
        }
        return added == 0 ? keep : Collections.unmodifiableList(out);
    }

    /** As for the badge: warnings on, not muted, not in a country chosen to stay silent. */
    private static boolean active() {
        return BlitzerDe.ON && BlitzerDe.ALERT && BlitzerDe.MUTED_UNTIL <= System.currentTimeMillis() && !BlitzerWarn.countryMuted();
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
            line = new Line(p, offsets(p));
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
