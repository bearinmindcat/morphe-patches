package io.github.tro123n.blitzer;

import android.content.Context;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The roads around you from OpenStreetMap (© OpenStreetMap contributors, ODbL), for the drive mode (Drive): where the
 * road you drive on goes. Asked from the public Overpass servers in squares -- the through roads (motorways down to
 * the unclassified roads between villages, with their slip roads) in squares of 0.05 degrees, the streets in squares
 * of 0.02 -- kept on the phone for 30 days (a way driven again costs nothing), and put together into one road graph
 * (Graph) on their own thread. One request at a time, a second apart at least; a server that fails is left for the
 * next one a while.
 */
final class Roads {
    private Roads() {}

    /** The two kinds of squares: the through roads, the streets. */
    static final int MAJOR = 0, MINOR = 1;
    static final double[] SIZE = {0.05, 0.02};
    private static final String[] FILTER = {
            "^(motorway|trunk|primary|secondary|tertiary|unclassified|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$",
            "^(residential|living_street)$"};
    /** Overpass servers, tried in turn: the main one first. */
    private static final String[] SERVERS = {
            "https://overpass-api.de/api/interpreter",
            "https://lz4.overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"};
    private static final long KEEP_MS = 30L * 24 * 3600_000L;
    private static final long DISK_MAX = 80L << 20, DISK_TRIM_TO = 60L << 20;
    /** Squares kept in memory at most (each kind; about 9 around you and a few along the way are wanted): the farthest go first. */
    private static final int MAX_TILES = 24;

    /** Road kinds by importance (1 = motorway ... 8 = living street). */
    private static final String[] KINDS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "living_street"};
    static final int FLAG_LINK = 1, FLAG_ROUND = 2;

    // ---- squares -----------------------------------------------------------------------------------

    static long key(int tier, double lat, double lng) {
        long ty = (long) Math.floor((lat + 90) / SIZE[tier]), tx = (long) Math.floor((lng + 180) / SIZE[tier]);
        return (long) tier << 62 | ty << 31 | tx;
    }

    static int tierOf(long key) {
        return (int) (key >>> 62);
    }

    /** {south, west, north, east} of square [key]. */
    static double[] box(long key) {
        int tier = tierOf(key);
        long ty = (key >>> 31) & 0x7fffffffL, tx = key & 0x7fffffffL;
        double s = ty * SIZE[tier] - 90, w = tx * SIZE[tier] - 180;
        return new double[]{s, w, s + SIZE[tier], w + SIZE[tier]};
    }

    /** One square's roads as Overpass sent them. */
    static final class Tile {
        final long key;
        final long[] wayId;
        final byte[] rank, oneway, flags;
        final String[] name, ref;
        final long[][] nodes;
        final long[] nodeId;
        final double[] lat, lng;
        /** Each way's speed limit along its nodes' order and against it (km/h, unsigned; 0: not tagged, 255: none). */
        byte[] speedF = new byte[0], speedB = new byte[0];
        /** OpenStreetMap's fixed speed cameras with one direction they face: positions and that bearing (degrees). */
        double[] camLat = new double[0], camLng = new double[0], camDir = new double[0];

        Tile(long key, long[] wayId, byte[] rank, byte[] oneway, byte[] flags, String[] name, String[] ref, long[][] nodes,
             long[] nodeId, double[] lat, double[] lng) {
            this.key = key; this.wayId = wayId; this.rank = rank; this.oneway = oneway; this.flags = flags;
            this.name = name; this.ref = ref; this.nodes = nodes; this.nodeId = nodeId; this.lat = lat; this.lng = lng;
        }
    }

    /** Reads Overpass' answer ("out body; >; out skel"): the ways with their tags and nodes, the nodes' positions. */
    static Tile parse(long key, Reader r) throws IOException {
        JsonScan j = new JsonScan(r);
        List<Long> wayIds = new ArrayList<>();
        List<long[]> wayNodes = new ArrayList<>();
        List<String> names = new ArrayList<>(), refs = new ArrayList<>();
        ByteList ranks = new ByteList(), ones = new ByteList(), flags = new ByteList(), speedF = new ByteList(), speedB = new ByteList();
        LongList nodeIds = new LongList();
        DoubleList camLat = new DoubleList(), camLng = new DoubleList(), camDir = new DoubleList();
        DoubleList lats = new DoubleList(), lngs = new DoubleList();
        boolean elements = false;
        String remark = null;
        j.beginObject();
        while (j.hasNext()) {
            String k = j.nextName();
            if ("remark".equals(k)) {
                remark = j.nextText();
            } else if ("elements".equals(k)) {
                elements = true;
                j.beginArray();
                while (j.hasNext()) {
                    String type = null;
                    long id = 0;
                    double lat = Double.NaN, lng = Double.NaN;
                    long[] nodes = null;
                    String highway = null, oneway = null, junction = null, name = "", ref = "", max = null, maxF = null, maxB = null, direction = null;
                    j.beginObject();
                    while (j.hasNext()) {
                        String f = j.nextName();
                        switch (f) {
                            case "type": type = j.nextText(); break;
                            case "id": id = j.nextLong(); break;
                            case "lat": lat = j.nextDouble(); break;
                            case "lon": lng = j.nextDouble(); break;
                            case "nodes": {
                                LongList l = new LongList();
                                j.beginArray();
                                while (j.hasNext()) l.add(j.nextLong());
                                j.endArray();
                                nodes = l.toArray();
                                break;
                            }
                            case "tags": {
                                j.beginObject();
                                while (j.hasNext()) {
                                    String t = j.nextName();
                                    String v = j.nextText();
                                    switch (t) {
                                        case "highway": highway = v; break;
                                        case "oneway": oneway = v; break;
                                        case "junction": junction = v; break;
                                        case "name": name = v; break;
                                        case "ref": ref = v; break;
                                        case "maxspeed": max = v; break;
                                        case "maxspeed:forward": maxF = v; break;
                                        case "maxspeed:backward": maxB = v; break;
                                        case "direction": direction = v; break;
                                        default: break;
                                    }
                                }
                                j.endObject();
                                break;
                            }
                            default: j.skipValue();
                        }
                    }
                    j.endObject();
                    if ("node".equals(type)) {
                        if (!Double.isNaN(lat) && !Double.isNaN(lng)) {
                            nodeIds.add(id);
                            lats.add(lat);
                            lngs.add(lng);
                            double dir = "speed_camera".equals(highway) ? facing(direction) : Double.NaN;
                            if (!Double.isNaN(dir)) {
                                camLat.add(lat);
                                camLng.add(lng);
                                camDir.add(dir);
                            }
                        }
                    } else if ("way".equals(type) && nodes != null && nodes.length >= 2 && highway != null) {
                        boolean link = highway.endsWith("_link");
                        String kind = link ? highway.substring(0, highway.length() - 5) : highway;
                        int rank = Arrays.asList(KINDS).indexOf(kind) + 1;
                        if (rank <= 0) continue;
                        boolean round = "roundabout".equals(junction) || "circular".equals(junction);
                        wayIds.add(id);
                        wayNodes.add(nodes);
                        ranks.add((byte) rank);
                        flags.add((byte) ((link ? FLAG_LINK : 0) | (round ? FLAG_ROUND : 0)));
                        ones.add((byte) oneway(oneway, kind, round));
                        names.add(name);
                        refs.add(ref);
                        int all = speed(max);
                        speedF.add((byte) (maxF != null ? speed(maxF) : all));
                        speedB.add((byte) (maxB != null ? speed(maxB) : all));
                    }
                }
                j.endArray();
            } else {
                j.skipValue();
            }
        }
        j.endObject();
        if (!elements) throw new IOException("Overpass: no elements" + (remark != null ? " (" + remark + ")" : ""));
        // A query that ran out of time or memory answers with what it had and a remark: not kept, asked again later.
        if (remark != null && (remark.contains("error") || remark.contains("Error"))) throw new IOException("Overpass: " + remark);
        int n = wayIds.size();
        long[] ids = new long[n];
        for (int i = 0; i < n; i++) ids[i] = wayIds.get(i);
        Tile t = new Tile(key, ids, ranks.toArray(), ones.toArray(), flags.toArray(), names.toArray(new String[0]),
                refs.toArray(new String[0]), wayNodes.toArray(new long[0][]), nodeIds.toArray(), lats.toArray(), lngs.toArray());
        t.speedF = speedF.toArray();
        t.speedB = speedB.toArray();
        t.camLat = camLat.toArray();
        t.camLng = camLng.toArray();
        t.camDir = camDir.toArray();
        return t;
    }

    private static final String[] CARDINAL = {"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"};

    /** A camera's direction=* as one bearing: "90", "NE"; NaN for none, several ("90;270"), "forward", "both". */
    static double facing(String v) {
        if (v == null) return Double.NaN;
        v = v.trim().toUpperCase(java.util.Locale.ROOT);
        int c = Arrays.asList(CARDINAL).indexOf(v);
        if (c >= 0) return c * 22.5;
        try {
            double d = Double.parseDouble(v);
            return d >= 0 && d <= 360 ? d % 360 : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** No limit (a German motorway without a sign): kept as 255. */
    static final int UNLIMITED = 255;

    /**
     * OpenStreetMap's maxspeed in km/h: "50", "30 mph", "DE:urban", "none" (UNLIMITED); 0 when not tagged or not a
     * number a driver goes by ("signals": a variable sign, "walk"). Several ("50;30"): the lowest.
     */
    static int speed(String v) {
        if (v == null) return 0;
        v = v.trim();
        if (v.isEmpty()) return 0;
        if (v.indexOf(';') >= 0) {
            int low = 0;
            for (String part : v.split(";")) {
                int s = speed(part);
                if (s > 0 && (low == 0 || s < low)) low = s;
            }
            return low;
        }
        if (v.equals("none")) return UNLIMITED;
        int colon = v.indexOf(':');
        // A country's (or region's: "BE-VLG") implicit limit: "DE:urban", "AT:rural", "DE:zone30", "GB:nsl_single".
        if (colon >= 2 && colon <= 6 && Character.isLetter(v.charAt(0)) && Character.isLetter(v.charAt(1))) {
            String region = v.substring(0, colon).toUpperCase(java.util.Locale.ROOT), country = region.substring(0, 2);
            String kind = v.substring(colon + 1).toLowerCase(java.util.Locale.ROOT);
            if (kind.startsWith("zone")) {
                // A zone's number ("zone30", "zone:20"): what the signs say there.
                String digits = kind.replaceAll("[^0-9]", "");
                try {
                    int z = digits.isEmpty() ? 0 : Integer.parseInt(digits);
                    return z > 0 && z < UNLIMITED ? z : 0;
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
            switch (kind) {
                case "urban": return country.equals("RU") ? 60 : country.equals("GB") ? 48 : 50;
                case "rural":
                    if (region.equals("BE-VLG")) return 70;
                    switch (country) {
                        case "DE": case "AT": return 100;
                        case "IT": case "HU": case "PL": case "CZ": case "SK": case "LU": case "BE": case "ES": case "PT":
                        case "SI": case "HR": case "RU": return 90;
                        case "GB": return 96;
                        default: return 80;
                    }
                case "nsl_single": return 96;    // Britain's national limit, 60 mph
                case "nsl_dual": return 112;     // 70 mph
                case "motorway":
                    switch (country) {
                        case "DE": return UNLIMITED;
                        case "CH": case "BE": case "ES": case "PT": return 120;
                        case "GB": return 112;
                        case "PL": case "BG": return 140;
                        case "NL": return 100;
                        case "SE": case "NO": return 110;
                        default: return 130;
                    }
                case "expressway": return country.equals("PL") ? 120 : 0;
                case "trunk": return country.equals("FR") || country.equals("IT") ? 110 : country.equals("DE") ? 0 : 100;
                default: return 0;   // living street, school, bicycle road: not a number to show
            }
        }
        boolean mph = v.endsWith("mph");
        String n = mph ? v.substring(0, v.length() - 3).trim() : v;
        if (n.endsWith("km/h")) n = n.substring(0, n.length() - 4).trim();
        try {
            int s = Integer.parseInt(n);
            if (mph) s = (int) Math.round(s * 1.609344);
            return s > 0 && s < UNLIMITED ? s : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** +1: one way along the nodes' order, -1: against it, 0: both ways. Motorways and roundabouts are one-way unless tagged otherwise. */
    static int oneway(String tag, String kind, boolean round) {
        if (tag != null) {
            switch (tag) {
                case "yes": case "true": case "1": return 1;
                case "-1": case "reverse": return -1;
                case "no": case "false": case "0": return 0;
                default: break;
            }
        }
        return round || "motorway".equals(kind) ? 1 : 0;
    }

    // ---- the graph -----------------------------------------------------------------------------------

    /** The roads of the squares loaded, as one graph: crossings and bends as nodes, each stretch between two as a segment. */
    static final class Graph {
        final int nodes, ways, segs;
        final double[] lat, lng;
        /** Half-edges of each node: first[n] .. first[n + 1] - 1. */
        final int[] first, to, wayOf, segOf;
        /** Whether the half-edge may be driven (one-way streets). */
        final boolean[] ok;
        final byte[] rank, flags;
        final String[] name, ref;
        final long[] wayId;
        final int[] segA, segB, segWay;
        private final Map<Long, int[]> grid;
        final Set<Long> tiles;
        /** Each way's speed limit along and against its nodes' order (see Tile); empty in graphs made without them. */
        byte[] speedF = new byte[0], speedB = new byte[0];
        /** OpenStreetMap's speed cameras with one direction they face (see Tile). */
        double[] camLat = new double[0], camLng = new double[0], camDir = new double[0];
        private final int[] stamp;
        private int stampNow;

        private static final double CELL_LAT = 0.0015, CELL_LNG = 0.0025;

        Graph(int nodes, double[] lat, double[] lng, int[] first, int[] to, int[] wayOf, int[] segOf, boolean[] ok,
              int ways, byte[] rank, byte[] flags, String[] name, String[] ref, long[] wayId, int segs, int[] segA, int[] segB,
              int[] segWay, Set<Long> tiles) {
            this.nodes = nodes; this.lat = lat; this.lng = lng; this.first = first; this.to = to; this.wayOf = wayOf;
            this.segOf = segOf; this.ok = ok; this.ways = ways; this.rank = rank; this.flags = flags; this.name = name;
            this.ref = ref; this.wayId = wayId; this.segs = segs; this.segA = segA; this.segB = segB; this.segWay = segWay;
            this.tiles = tiles;
            this.stamp = new int[segs];
            Map<Long, IntList> cells = new HashMap<>();
            for (int s = 0; s < segs; s++) {
                double aLat = lat[segA[s]], aLng = lng[segA[s]], bLat = lat[segB[s]], bLng = lng[segB[s]];
                int steps = (int) Math.ceil(Math.max(Math.abs(bLat - aLat) / CELL_LAT, Math.abs(bLng - aLng) / CELL_LNG) * 2) + 1;
                long last = Long.MIN_VALUE;
                for (int i = 0; i <= steps; i++) {
                    double f = (double) i / steps;
                    long c = cell(aLat + (bLat - aLat) * f, aLng + (bLng - aLng) * f);
                    if (c == last) continue;
                    last = c;
                    IntList l = cells.get(c);
                    if (l == null) cells.put(c, l = new IntList());
                    if (l.size == 0 || l.get(l.size - 1) != s) l.add(s);
                }
            }
            Map<Long, int[]> g = new HashMap<>(cells.size() * 2);
            for (Map.Entry<Long, IntList> e : cells.entrySet()) g.put(e.getKey(), e.getValue().toArray());
            this.grid = g;
        }

        private static long cell(double lat, double lng) {
            return (long) Math.floor(lat / CELL_LAT) << 32 | ((long) Math.floor(lng / CELL_LNG) & 0xffffffffL);
        }

        /** The segments within about [metres] of [lat],[lng] (a few beyond, never one missing). */
        synchronized int[] near(double lat, double lng, double metres) {
            double dLat = metres / 110540.0, dLng = metres / (111320.0 * Math.max(0.2, Math.cos(Math.toRadians(lat))));
            long a = cell(lat - dLat, lng - dLng), b = cell(lat + dLat, lng + dLng);
            int y0 = (int) (a >> 32), y1 = (int) (b >> 32), x0 = (int) a, x1 = (int) b;
            if (++stampNow == Integer.MAX_VALUE) {
                Arrays.fill(stamp, 0);
                stampNow = 1;
            }
            IntList out = new IntList();
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    int[] l = grid.get((long) y << 32 | (x & 0xffffffffL));
                    if (l == null) continue;
                    for (int s : l) {
                        if (stamp[s] == stampNow) continue;
                        stamp[s] = stampNow;
                        out.add(s);
                    }
                }
            }
            return out.toArray();
        }

        /** {metres from [lat],[lng] to segment [s], where on it (0 at A .. 1 at B), the nearest point's lat, lng}. */
        double[] project(int s, double lat, double lng) {
            double kx = Math.cos(Math.toRadians(lat)) * 111320, ky = 110540;
            double ax = (this.lng[segA[s]] - lng) * kx, ay = (this.lat[segA[s]] - lat) * ky;
            double bx = (this.lng[segB[s]] - lng) * kx, by = (this.lat[segB[s]] - lat) * ky;
            double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            double t = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
            double px = ax + t * dx, py = ay + t * dy;
            return new double[]{Math.sqrt(px * px + py * py), t,
                    this.lat[segA[s]] + (this.lat[segB[s]] - this.lat[segA[s]]) * t,
                    this.lng[segA[s]] + (this.lng[segB[s]] - this.lng[segA[s]]) * t};
        }

        double length(int s) {
            return BlitzerDe.metres(lat[segA[s]], lng[segA[s]], lat[segB[s]], lng[segB[s]]);
        }

        double bearing(int a, int b) {
            return Roads.bearing(lat[a], lng[a], lat[b], lng[b]);
        }

        /** The half-edge from node [from] along segment [s] (to its other end), or -1. */
        int halfEdge(int from, int s) {
            for (int k = first[from]; k < first[from + 1]; k++) if (segOf[k] == s) return k;
            return -1;
        }

        int rankOf(int way) { return rank[way]; }

        /** The direction OpenStreetMap's nearest camera within [metres] of [lat],[lng] faces (degrees), or NaN. */
        double cameraFacing(double lat, double lng, double metres) {
            double best = metres, dir = Double.NaN;
            for (int i = 0; i < camLat.length; i++) {
                if (Math.abs(camLat[i] - lat) > 0.001) continue;
                double d = BlitzerDe.metres(lat, lng, camLat[i], camLng[i]);
                if (d <= best) {
                    best = d;
                    dir = camDir[i];
                }
            }
            return dir;
        }

        /** The speed limit on [way] along its nodes' order ([forward]) or against it: km/h, 0 unknown, UNLIMITED. */
        int speed(int way, boolean forward) {
            byte[] s = forward ? speedF : speedB;
            return s != null && way < s.length ? s[way] & 0xff : 0;
        }
        boolean link(int way) { return (flags[way] & FLAG_LINK) != 0; }
        boolean round(int way) { return (flags[way] & FLAG_ROUND) != 0; }

        /** Whether the roads at [lat],[lng] are loaded: the through roads ([tier] MAJOR) or the streets too (MINOR). */
        boolean covers(double lat, double lng, int tier) {
            return tiles.contains(key(tier, lat, lng));
        }
    }

    static double bearing(double lat1, double lng1, double lat2, double lng2) {
        double dx = (lng2 - lng1) * Math.cos(Math.toRadians((lat1 + lat2) / 2)), dy = lat2 - lat1;
        double b = Math.toDegrees(Math.atan2(dx, dy));
        return b < 0 ? b + 360 : b;
    }

    /** The angle between two bearings, 0 .. 180. */
    static double turn(double a, double b) {
        double d = Math.abs(((b - a) % 360 + 540) % 360 - 180);
        return d;
    }

    /** One graph of [tiles]: each way and node once (squares overlap at their edges). */
    static Graph build(List<Tile> tiles) {
        LongIntMap nodeIndex = new LongIntMap(1 << 12);
        DoubleList lat = new DoubleList(), lng = new DoubleList();
        for (Tile t : tiles) {
            for (int i = 0; i < t.nodeId.length; i++) {
                if (nodeIndex.get(t.nodeId[i]) >= 0) continue;
                nodeIndex.put(t.nodeId[i], lat.size);
                lat.add(t.lat[i]);
                lng.add(t.lng[i]);
            }
        }
        Set<Long> seenWays = new HashSet<>();
        LongList wayIds = new LongList();
        ByteList rank = new ByteList(), flags = new ByteList(), oneway = new ByteList(), speedF = new ByteList(), speedB = new ByteList();
        List<String> names = new ArrayList<>(), refs = new ArrayList<>();
        IntList segA = new IntList(), segB = new IntList(), segWay = new IntList();
        for (Tile t : tiles) {
            for (int w = 0; w < t.wayId.length; w++) {
                if (!seenWays.add(t.wayId[w])) continue;
                int way = wayIds.size;
                wayIds.add(t.wayId[w]);
                rank.add(t.rank[w]);
                flags.add(t.flags[w]);
                oneway.add(t.oneway[w]);
                names.add(t.name[w]);
                refs.add(t.ref[w]);
                speedF.add(w < t.speedF.length ? t.speedF[w] : 0);
                speedB.add(w < t.speedB.length ? t.speedB[w] : 0);
                long[] ns = t.nodes[w];
                int prev = -1;
                for (long id : ns) {
                    int n = nodeIndex.get(id);
                    if (n < 0) {
                        prev = -1;   // a node Overpass did not send: the way breaks there
                        continue;
                    }
                    if (prev >= 0 && prev != n) {
                        segA.add(prev);
                        segB.add(n);
                        segWay.add(way);
                    }
                    prev = n;
                }
            }
        }
        int nodes = lat.size, segs = segA.size;
        int[] degree = new int[nodes + 1];
        for (int s = 0; s < segs; s++) {
            degree[segA.get(s)]++;
            degree[segB.get(s)]++;
        }
        int[] first = new int[nodes + 1];
        for (int n = 0; n < nodes; n++) first[n + 1] = first[n] + degree[n];
        int half = first[nodes];
        int[] to = new int[half], wayOf = new int[half], segOf = new int[half];
        boolean[] ok = new boolean[half];
        int[] fill = Arrays.copyOf(first, nodes);
        byte[] one = oneway.toArray();
        for (int s = 0; s < segs; s++) {
            int a = segA.get(s), b = segB.get(s), w = segWay.get(s);
            int k = fill[a]++;
            to[k] = b; wayOf[k] = w; segOf[k] = s; ok[k] = one[w] != -1;
            k = fill[b]++;
            to[k] = a; wayOf[k] = w; segOf[k] = s; ok[k] = one[w] != 1;
        }
        Set<Long> keys = new HashSet<>();
        for (Tile t : tiles) keys.add(t.key);
        DoubleList cLat = new DoubleList(), cLng = new DoubleList(), cDir = new DoubleList();
        Set<String> seenCams = new HashSet<>();
        for (Tile t : tiles) {
            for (int i = 0; i < t.camLat.length; i++) {
                if (!seenCams.add(t.camLat[i] + "," + t.camLng[i])) continue;
                cLat.add(t.camLat[i]);
                cLng.add(t.camLng[i]);
                cDir.add(t.camDir[i]);
            }
        }
        Graph graph = new Graph(nodes, lat.toArray(), lng.toArray(), first, to, wayOf, segOf, ok, wayIds.size, rank.toArray(),
                flags.toArray(), names.toArray(new String[0]), refs.toArray(new String[0]), wayIds.toArray(), segs,
                segA.toArray(), segB.toArray(), segWay.toArray(), Collections.unmodifiableSet(keys));
        graph.speedF = speedF.toArray();
        graph.speedB = speedB.toArray();
        graph.camLat = cLat.toArray();
        graph.camLng = cLng.toArray();
        graph.camDir = cDir.toArray();
        return graph;
    }

    // ---- loading -------------------------------------------------------------------------------------

    /** How a square is fetched: from Overpass (the tests put their own here). */
    interface Fetch {
        /** The answer to [query] (Overpass QL), or an IOException. */
        byte[] get(String query) throws IOException;
    }

    static volatile Fetch FETCH = Roads::overpass;
    /** The graph of the squares loaded now; null until the first one. */
    private static volatile Graph graph;
    private static final Map<Long, Tile> LOADED = new ConcurrentHashMap<>();
    /** The squares wanted, most urgent first (the latest wish of the drive mode). */
    private static volatile List<Long> wanted = Collections.emptyList();
    /** When a square last failed, so it is not asked for again at once. */
    private static final Map<Long, Long> FAILED = new ConcurrentHashMap<>();
    private static final Object LOCK = new Object();
    private static Thread worker;
    private static volatile Runnable onChange;
    private static volatile int server;
    private static volatile long pauseUntil, lastAsked;
    private static volatile String problem = "";
    private static volatile long loadedBytes;
    private static volatile int fetched, fromDisk, failures;
    private static volatile double hereLat = Double.NaN, hereLng;
    private static int sinceBuild;

    static Graph graph() {
        return graph;
    }

    /** What went wrong last ("" when nothing), for the settings. */
    static String problem() {
        return problem;
    }

    /** "12 Gebiete im Speicher, 3 geladen (412 kB), 9 vom Handy" -- for the settings. */
    static String stats() {
        return BlitzerDe.f("%1$s Gebiete im Speicher, %2$s geladen (%3$s kB), %4$s vom Handy",
                "%1$s areas in memory, %2$s loaded (%3$s kB), %4$s from the phone", LOADED.size(), fetched, loadedBytes >> 10, fromDisk)
                + (failures > 0 ? BlitzerDe.f(", %s Fehler", ", %s errors", failures) : "");
    }

    /** Whether squares are still on their way. */
    static boolean loading() {
        for (long k : wanted) if (!LOADED.containsKey(k)) return true;
        return false;
    }

    /** [run] after each new graph (on the roads' thread). */
    static void onChange(Runnable run) {
        onChange = run;
    }

    /** The squares wanted now, most urgent first, and where you are (the farthest are let go first). */
    static void need(List<Long> keys, double lat, double lng) {
        hereLat = lat;
        hereLng = lng;
        wanted = keys;
        boolean missing = false;
        for (long k : keys) if (!LOADED.containsKey(k)) missing = true;
        if (!missing) return;
        synchronized (LOCK) {
            if (worker == null || !worker.isAlive()) {
                worker = new Thread(Roads::loop, "blitzer-roads");
                worker.setDaemon(true);
                worker.start();
            }
            LOCK.notifyAll();
        }
    }

    /** The square you are in failed to load lately (no connection, Overpass failing): not just loading. */
    static boolean failingNow() {
        if (Double.isNaN(hereLat)) return false;
        Long at = FAILED.get(key(MAJOR, hereLat, hereLng));
        return at != null && System.currentTimeMillis() - at < 120_000;
    }

    /** Drive mode off: nothing more is loaded; what is loaded stays a while (driving on soon costs nothing). */
    static void stop() {
        wanted = Collections.emptyList();
    }

    /** Everything let go (tests; Blitzer.de off). */
    static void reset() {
        wanted = Collections.emptyList();
        LOADED.clear();
        FAILED.clear();
        graph = null;
        pauseUntil = 0;
        problem = "";
        fetched = 0;
        fromDisk = 0;
        failures = 0;
        loadedBytes = 0;
    }

    private static void loop() {
        while (true) {
            long key = 0;
            boolean build = false;
            synchronized (LOCK) {
                Long next = null;
                long now = System.currentTimeMillis();
                long wait = 30_000;
                for (long k : wanted) {
                    if (LOADED.containsKey(k)) continue;
                    Long failedAt = FAILED.get(k);
                    if (failedAt != null && now - failedAt < 120_000) {
                        wait = Math.min(wait, 120_000 - (now - failedAt));
                        continue;
                    }
                    next = k;
                    break;
                }
                if (next == null) {
                    if (sinceBuild > 0) {
                        // Nothing more to load now (the rest failed a moment ago): what came is put together.
                        sinceBuild = 0;
                        build = true;
                    } else {
                        try {
                            LOCK.wait(Math.max(1000, wait));
                        } catch (InterruptedException e) {
                            return;
                        }
                        continue;
                    }
                } else {
                    key = next;
                }
            }
            if (build) {
                rebuild();
                continue;
            }
            try {
                Tile t = load(key);
                if (t != null) {
                    LOADED.put(key, t);
                    FAILED.remove(key);
                    trim();
                    // Several squares in a row (from the phone, at the start): the graph once for them, not after each --
                    // at once though for the square you are in, and when no other is waiting.
                    sinceBuild++;
                    if (graph == null || sinceBuild >= 4 || !loading() || Arrays.equals(box(key), box(key(tierOf(key), hereLat, hereLng)))) {
                        sinceBuild = 0;
                        rebuild();
                    }
                }
            } catch (Throwable e) {
                FAILED.put(key, System.currentTimeMillis());
                failures++;
                problem = String.valueOf(e.getMessage() != null ? e.getMessage() : e);
                BlitzerDe.log("roads: " + problem);
            }
        }
    }

    /** At most MAX_TILES squares of each kind: the farthest from you go. */
    private static void trim() {
        for (int tier = 0; tier < 2; tier++) {
            List<Long> keys = new ArrayList<>();
            for (long k : LOADED.keySet()) if (tierOf(k) == tier) keys.add(k);
            if (keys.size() <= MAX_TILES) continue;
            final double la = hereLat, ln = hereLng;
            Collections.sort(keys, (x, y) -> Double.compare(far(x, la, ln), far(y, la, ln)));
            Set<Long> keep = new HashSet<>(wanted);
            for (int i = keys.size() - 1; i >= MAX_TILES; i--) if (!keep.contains(keys.get(i))) LOADED.remove(keys.get(i));
        }
    }

    private static double far(long key, double lat, double lng) {
        if (Double.isNaN(lat)) return 0;
        double[] b = box(key);
        return BlitzerDe.metres(lat, lng, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2);
    }

    private static void rebuild() {
        long t0 = System.nanoTime();
        List<Tile> all = new ArrayList<>(LOADED.values());
        Graph g = build(all);
        graph = g;
        if (Trace.on()) Trace.event(String.format(Locale.ROOT, "roads: graph %d nodes, %d segments, %d squares, %d ms",
                g.nodes, g.segs, all.size(), (System.nanoTime() - t0) / 1_000_000));
        Runnable r = onChange;
        if (r != null) r.run();
    }

    /** Square [key]: from the phone when kept there (30 days), else from Overpass (then kept). */
    private static Tile load(long key) throws IOException {
        File f = file(key);
        if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < KEEP_MS) {
            try (Reader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(new FileInputStream(f)), StandardCharsets.UTF_8))) {
                Tile t = parse(key, r);
                fromDisk++;
                return t;
            } catch (IOException | RuntimeException e) {
                // A broken copy (cut short, a number Overpass never sends): gone, asked again -- not failing for 30 days.
                f.delete();
            }
        }
        long wait = Math.max(pauseUntil, lastAsked + 1000) - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                throw new IOException("interrupted");
            }
        }
        lastAsked = System.currentTimeMillis();
        double[] b = box(key);
        // The through roads' squares bring OpenStreetMap's speed cameras along (their direction for the filter).
        String q = tierOf(key) == MAJOR
                ? String.format(Locale.ROOT, "[out:json][timeout:25];(way[\"highway\"~\"%s\"](%.5f,%.5f,%.5f,%.5f);node[\"highway\"=\"speed_camera\"](%.5f,%.5f,%.5f,%.5f););out body;>;out skel qt;",
                        FILTER[MAJOR], b[0], b[1], b[2], b[3], b[0], b[1], b[2], b[3])
                : String.format(Locale.ROOT, "[out:json][timeout:25];way[\"highway\"~\"%s\"](%.5f,%.5f,%.5f,%.5f);out body;>;out skel qt;",
                        FILTER[tierOf(key)], b[0], b[1], b[2], b[3]);
        byte[] body = FETCH.get(q);
        Tile t;
        try (Reader r = new InputStreamReader(new ByteArrayInputStream(body), StandardCharsets.UTF_8)) {
            t = parse(key, r);
        }
        fetched++;
        loadedBytes += body.length;
        problem = "";
        if (f != null) keep(f, body);
        return t;
    }

    /**
     * The road right at [lat], [lng] by OpenStreetMap (within 40 m, the nearest; a motorway or a trunk road first when
     * it is about as near): {kind, ref, name} -- "motorway", "A 59", "" -- or null. For a report: Android's geocoder
     * only knows addresses, so on a motorway it names the nearest house beside it. Not on the main thread.
     */
    static String[] roadAt(double lat, double lng) {
        try {
            String q = String.format(Locale.ROOT, "[out:json][timeout:10];way(around:40,%.6f,%.6f)[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service)(_link)?$\"];out tags geom;", lat, lng);
            org.json.JSONArray els = new org.json.JSONObject(new String(FETCH.get(q), StandardCharsets.UTF_8)).optJSONArray("elements");
            if (els == null) return null;
            String[] best = null;
            double bestD = Double.MAX_VALUE;
            for (int i = 0; i < els.length(); i++) {
                org.json.JSONObject w = els.getJSONObject(i);
                org.json.JSONObject tags = w.optJSONObject("tags");
                org.json.JSONArray g = w.optJSONArray("geometry");
                if (tags == null || g == null || g.length() < 1) continue;
                String hw = tags.optString("highway", "");
                double d = Double.MAX_VALUE;
                for (int k = 0; k < g.length(); k++) {
                    org.json.JSONObject a = g.getJSONObject(k), b = g.getJSONObject(Math.min(k + 1, g.length() - 1));
                    d = Math.min(d, segment(lat, lng, a.getDouble("lat"), a.getDouble("lon"), b.getDouble("lat"), b.getDouble("lon")));
                }
                // A motorway's two carriageways and the road under its bridge lie close: within 12 m more it wins.
                if (hw.startsWith("motorway") || hw.startsWith("trunk")) d -= 12;
                if (d < bestD) {
                    bestD = d;
                    best = new String[]{hw, tags.optString("ref", ""), tags.optString("name", "")};
                }
            }
            return best;
        } catch (Throwable t) {
            BlitzerDe.log("report: road " + t);
            return null;
        }
    }

    /** Metres from [lat], [lng] to the segment a-b (flat, fine within a few hundred metres). */
    private static double segment(double lat, double lng, double aLat, double aLng, double bLat, double bLng) {
        double k = Math.cos(Math.toRadians(lat)) * 111_320, m = 110_540;
        double px = (lng - aLng) * k, py = (lat - aLat) * m, bx = (bLng - aLng) * k, by = (bLat - aLat) * m;
        double len = bx * bx + by * by, t = len == 0 ? 0 : Math.max(0, Math.min(1, (px * bx + py * by) / len));
        double dx = px - t * bx, dy = py - t * by;
        return Math.sqrt(dx * dx + dy * dy);
    }

    /** The phone's copy of square [key] (null without Maps' files, in the tests). */
    private static File file(long key) {
        Context c = App.context();
        if (c == null) return null;
        File dir = new File(c.getFilesDir(), "blitzer_roads");
        double[] b = box(key);
        // "c": the through roads' squares with OpenStreetMap's cameras (older copies without them are asked again).
        return new File(dir, String.format(Locale.ROOT, "%d_%d_%d%s.json.gz", tierOf(key),
                Math.round((b[0] + 90) / SIZE[tierOf(key)]), Math.round((b[1] + 180) / SIZE[tierOf(key)]), tierOf(key) == MAJOR ? "c" : ""));
    }

    private static void keep(File f, byte[] body) {
        try {
            File dir = f.getParentFile();
            if (dir != null) dir.mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            try (GZIPOutputStream out = new GZIPOutputStream(new FileOutputStream(tmp))) {
                out.write(body);
            }
            if (!tmp.renameTo(f)) tmp.delete();
            trimDisk(dir);
        } catch (Throwable t) {
            BlitzerDe.log("roads: not kept: " + t);
        }
    }

    /** The copies on the phone under 80 MB: the oldest go. */
    private static void trimDisk(File dir) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= DISK_MAX) return;
        Arrays.sort(files, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
        for (File f : files) {
            if (total <= DISK_TRIM_TO) break;
            total -= f.length();
            f.delete();
        }
    }

    /** Deletes the copies on the phone (the settings' "delete"); what is in memory stays for this drive. */
    static int deleteKept(Context c) {
        File[] files = new File(c.getFilesDir(), "blitzer_roads").listFiles();
        int n = 0;
        if (files != null) for (File f : files) if (f.delete()) n++;
        return n;
    }

    /** The size of the copies on the phone, bytes. */
    static long keptBytes(Context c) {
        File[] files = new File(c.getFilesDir(), "blitzer_roads").listFiles();
        long n = 0;
        if (files != null) for (File f : files) n += f.length();
        return n;
    }

    /** One Overpass query, at the server that worked last; the next server after a failure. */
    private static byte[] overpass(String query) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < SERVERS.length; attempt++) {
            int s = server % SERVERS.length;
            try {
                return ask(SERVERS[s] + "?data=" + URLEncoder.encode(query, "UTF-8"));
            } catch (IOException e) {
                last = e;
                server = s + 1;
                String m = String.valueOf(e.getMessage());
                // Too many requests: all of them wait a while.
                if (m.contains("HTTP 429")) pauseUntil = System.currentTimeMillis() + 30_000;
            }
        }
        throw last != null ? last : new IOException("Overpass: no server");
    }

    private static byte[] ask(String url) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(10_000);
            http.setReadTimeout(40_000);
            http.setRequestProperty("User-Agent", "Blitzer.de for Google Maps (Morphe patch; github.com/tro123N/morphe-patches)");
            int code = http.getResponseCode();
            if (code != 200) throw new IOException("Overpass: HTTP " + code);
            try (InputStream in = http.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) > 0) {
                    out.write(b, 0, n);
                    if (out.size() > (40 << 20)) throw new IOException("Overpass: answer too big");
                }
                return out.toByteArray();
            }
        } finally {
            http.disconnect();
        }
    }

    // ---- small growing arrays ------------------------------------------------------------------------

    static final class IntList {
        int[] a = new int[16];
        int size;
        void add(int v) { if (size == a.length) a = Arrays.copyOf(a, size * 2); a[size++] = v; }
        int get(int i) { return a[i]; }
        int[] toArray() { return Arrays.copyOf(a, size); }
    }

    static final class LongList {
        long[] a = new long[16];
        int size;
        void add(long v) { if (size == a.length) a = Arrays.copyOf(a, size * 2); a[size++] = v; }
        long[] toArray() { return Arrays.copyOf(a, size); }
    }

    static final class DoubleList {
        double[] a = new double[16];
        int size;
        void add(double v) { if (size == a.length) a = Arrays.copyOf(a, size * 2); a[size++] = v; }
        double get(int i) { return a[i]; }
        double[] toArray() { return Arrays.copyOf(a, size); }
    }

    static final class ByteList {
        byte[] a = new byte[16];
        int size;
        void add(byte v) { if (size == a.length) a = Arrays.copyOf(a, size * 2); a[size++] = v; }
        byte[] toArray() { return Arrays.copyOf(a, size); }
    }

    /** OpenStreetMap node id -> our index, without boxing (a city's roads are many thousand nodes). */
    static final class LongIntMap {
        private long[] keys;
        private int[] vals;
        private boolean[] used;
        private int size;

        LongIntMap(int capacity) {
            int c = Integer.highestOneBit(Math.max(16, capacity) * 2);
            keys = new long[c];
            vals = new int[c];
            used = new boolean[c];
        }

        private static int hash(long k) {
            k ^= k >>> 33;
            k *= 0xff51afd7ed558ccdL;
            k ^= k >>> 33;
            return (int) k;
        }

        int get(long k) {
            int m = keys.length - 1, i = hash(k) & m;
            while (used[i]) {
                if (keys[i] == k) return vals[i];
                i = (i + 1) & m;
            }
            return -1;
        }

        void put(long k, int v) {
            if ((size + 1) * 2 > keys.length) grow();
            int m = keys.length - 1, i = hash(k) & m;
            while (used[i]) {
                if (keys[i] == k) {
                    vals[i] = v;
                    return;
                }
                i = (i + 1) & m;
            }
            used[i] = true;
            keys[i] = k;
            vals[i] = v;
            size++;
        }

        private void grow() {
            long[] ok = keys;
            int[] ov = vals;
            boolean[] ou = used;
            keys = new long[ok.length * 2];
            vals = new int[ok.length * 2];
            used = new boolean[ok.length * 2];
            size = 0;
            for (int i = 0; i < ok.length; i++) if (ou[i]) put(ok[i], ov[i]);
        }
    }
}
