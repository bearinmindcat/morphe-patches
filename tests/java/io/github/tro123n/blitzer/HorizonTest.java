package io.github.tro123n.blitzer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/**
 * The drive mode: Overpass' answer read, the road you are on found, the way ahead through junctions, a roundabout and
 * past a motorway exit, a turn off the way, cameras on the other carriageway left out -- and the whole of it with
 * Blitzer.de's (fake) server: the cameras on the way ahead, at their distance along it.
 */
public class HorizonTest {
    // ---- a small road network, in metres east (x) and north (y) of 51.0 N, 9.0 E ----
    static final double LAT0 = 51.0, LNG0 = 9.0;
    static double lat(double y) { return LAT0 + y / 110540.0; }
    static double lng(double x) { return LNG0 + x / (111320.0 * Math.cos(Math.toRadians(LAT0))); }

    static final class Net {
        final Map<String, Long> nodeAt = new LinkedHashMap<>();
        final Map<Long, double[]> nodes = new LinkedHashMap<>();
        final List<Object[]> ways = new ArrayList<>();   // {id, tags map, long[] nodes}
        long nextNode = 1000, nextWay = 1;

        long node(double x, double y) {
            String k = Math.round(x) + "," + Math.round(y);
            Long id = nodeAt.get(k);
            if (id == null) {
                id = nextNode++;
                nodeAt.put(k, id);
                nodes.put(id, new double[]{lat(y), lng(x)});
            }
            return id;
        }

        /** A way through the points (x, y, x, y, ...), every [step] metres in between. */
        long way(Map<String, String> tags, double step, double... xy) {
            List<Long> ns = new ArrayList<>();
            for (int i = 0; i + 3 < xy.length; i += 2) {
                double x0 = xy[i], y0 = xy[i + 1], x1 = xy[i + 2], y1 = xy[i + 3];
                int n = Math.max(1, (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) / step));
                for (int k = 0; k < n; k++) ns.add(node(x0 + (x1 - x0) * k / n, y0 + (y1 - y0) * k / n));
            }
            ns.add(node(xy[xy.length - 2], xy[xy.length - 1]));
            long id = nextWay++;
            long[] arr = new long[ns.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = ns.get(i);
            ways.add(new Object[]{id, tags, arr});
            return id;
        }

        /** Overpass' JSON for the ways of [tier] with a node in the box, and all their nodes. */
        String json(int tier, double s, double w, double n, double e) {
            StringBuilder b = new StringBuilder("{\"version\":0.6,\"generator\":\"test\",\"elements\":[");
            Set<Long> need = new LinkedHashSet<>();
            boolean first = true;
            for (Object[] way : ways) {
                @SuppressWarnings("unchecked") Map<String, String> tags = (Map<String, String>) way[1];
                String hw = tags.get("highway");
                boolean minor = hw.equals("residential") || hw.equals("living_street");
                if (minor != (tier == Roads.MINOR)) continue;
                long[] ns = (long[]) way[2];
                boolean inside = false;
                for (long id : ns) {
                    double[] p = nodes.get(id);
                    if (p[0] >= s && p[0] <= n && p[1] >= w && p[1] <= e) inside = true;
                }
                if (!inside) continue;
                if (!first) b.append(',');
                first = false;
                b.append("{\"type\":\"way\",\"id\":").append(way[0]).append(",\"nodes\":[");
                for (int i = 0; i < ns.length; i++) b.append(i == 0 ? "" : ",").append(ns[i]);
                b.append("],\"tags\":{");
                int k = 0;
                for (Map.Entry<String, String> t : tags.entrySet()) {
                    b.append(k++ == 0 ? "" : ",").append('"').append(t.getKey()).append("\":\"").append(t.getValue().replace("\"", "\\\"")).append('"');
                }
                b.append("}}");
                for (long id : ns) need.add(id);
            }
            for (long id : need) {
                double[] p = nodes.get(id);
                if (!first) b.append(',');
                first = false;
                b.append("{\"type\":\"node\",\"id\":").append(id).append(",\"lat\":").append(p[0]).append(",\"lon\":").append(p[1]).append('}');
            }
            return b.append("]}").toString();
        }

        Roads.Graph graph() throws Exception {
            List<Roads.Tile> tiles = new ArrayList<>();
            for (int tier = 0; tier < 2; tier++) {
                String j = json(tier, -90, -180, 90, 180);
                tiles.add(Roads.parse(Roads.key(tier, LAT0, LNG0), new java.io.StringReader(j)));
            }
            // Mark the squares around as loaded (the filter asks whether roads are known there).
            List<Roads.Tile> all = new ArrayList<>(tiles);
            for (int tier = 0; tier < 2; tier++) {
                int ny = (int) Math.ceil(0.1 / Roads.SIZE[tier]), nx = (int) Math.ceil(0.2 / Roads.SIZE[tier]);
                for (int iy = -ny; iy <= ny; iy++) {
                    for (int ix = -nx; ix <= nx; ix++) {
                        // The middle of each square: no doubt which square a point at its edge is in.
                        double la = LAT0 + (iy + 0.5) * Roads.SIZE[tier], ln = LNG0 + (ix + 0.5) * Roads.SIZE[tier];
                        all.add(new Roads.Tile(Roads.key(tier, la, ln), new long[0], new byte[0], new byte[0], new byte[0],
                                new String[0], new String[0], new long[0][], new long[0], new double[0], new double[0]));
                    }
                }
            }
            return Roads.build(all);
        }
    }

    static Map<String, String> tags(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    static Net net() {
        Net n = new Net();
        // B 27 north to J1 (0, 0), turning west there; the K 12 goes straight on north (smaller); a street to the east.
        n.way(tags("highway", "primary", "ref", "B 27", "name", "Hauptstraße"), 100, 0, -3000, 0, 0);
        n.way(tags("highway", "primary", "ref", "B 27"), 100, 0, 0, -3000, 0);
        n.way(tags("highway", "tertiary", "ref", "K 12"), 100, 0, 0, 0, 3000);
        n.way(tags("highway", "residential", "name", "Gartenweg"), 50, 0, 0, 600, 0);
        // A roundabout at (5000, 0), 30 m round, counter-clockwise; roads from the south (in), the east, north and west.
        double cx = 5000, cy = 0, r = 30;
        double[] ring = new double[2 * 9];
        for (int k = 0; k <= 8; k++) {
            double a = Math.toRadians(-90 + 45 * k);   // from the south, counter-clockwise
            ring[2 * k] = cx + r * Math.cos(a);
            ring[2 * k + 1] = cy + r * Math.sin(a);
        }
        n.way(tags("highway", "secondary", "junction", "roundabout"), 100, ring);
        n.way(tags("highway", "secondary"), 100, cx, -2000, cx, -30);
        n.way(tags("highway", "secondary"), 100, cx + 30, 0, cx + 2000, 0);
        n.way(tags("highway", "secondary"), 100, cx, 30, cx, 2000);
        n.way(tags("highway", "secondary"), 100, cx - 30, 0, cx - 2000, 0);
        // The A 7: two carriageways 25 m apart (north on the west one), an exit to the north-east off the northbound one.
        n.way(tags("highway", "motorway", "ref", "A 7"), 200, 10000, -4000, 10000, 4000);
        n.way(tags("highway", "motorway", "ref", "A 7"), 200, 10025, 4000, 10025, -4000);
        n.way(tags("highway", "motorway_link"), 100, 10000, 0, 10150, 400, 10400, 700);
        return n;
    }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        Net n = net();

        // ---- Overpass' JSON read ----
        String json = n.json(Roads.MAJOR, -90, -180, 90, 180);
        Roads.Tile t = Roads.parse(1L, new java.io.StringReader(json));
        int motorway = -1, round = -1;
        for (int i = 0; i < t.wayId.length; i++) {
            if ("A 7".equals(t.ref[i]) && motorway < 0) motorway = i;
            if ((t.flags[i] & Roads.FLAG_ROUND) != 0) round = i;
        }
        DownloadTest.check("Overpass read: ways and nodes", t.wayId.length == 11 && t.nodeId.length > 100);
        DownloadTest.check("a motorway is one-way without a tag", motorway >= 0 && t.oneway[motorway] == 1);
        DownloadTest.check("a roundabout is one-way and marked", round >= 0 && t.oneway[round] == 1);
        boolean threw = false;
        try {
            Roads.parse(1L, new java.io.StringReader("{\"version\":0.6,\"remark\":\"runtime error: Query timed out\",\"elements\":[]}"));
        } catch (java.io.IOException e) {
            threw = true;
        }
        DownloadTest.check("an answer with an error remark is not kept", threw);

        Roads.Graph g = n.graph();

        // ---- the B 27: north to J1, then west with the B 27 (not straight on with the smaller K 12) ----
        Horizon.Pos p = Horizon.match(g, lat(-1000), lng(3), 2, 14, 8, null, 0);
        DownloadTest.check("matched on the B 27, northwards", p != null && "B 27".equals(g.ref[g.segWay[p.seg]]) && Roads.turn(p.bearing(g), 0) < 10);
        Horizon.Way w = Horizon.walk(g, p, 3000, null, Double.NaN);
        double[] end = w.line(g);
        double endX = (end[end.length - 1] - LNG0) * 111320.0 * Math.cos(Math.toRadians(LAT0));
        double endY = (end[end.length - 2] - LAT0) * 110540.0;
        DownloadTest.check(String.format(Locale.ROOT, "the way follows the B 27 west at the junction (ends at %.0f, %.0f)", endX, endY),
                endX < -1500 && Math.abs(endY) < 50 && Math.abs(w.length() - 3000) < 150);

        // ---- the driver goes straight on anyway: the new way follows the K 12 north ----
        Horizon.Pos q = Horizon.match(g, lat(80), lng(2), 0, 14, 8, p, 1080);
        DownloadTest.check("off the way onto the K 12: matched there", q != null && "K 12".equals(g.ref[g.segWay[q.seg]]));
        DownloadTest.check("not on the old way any more", Horizon.onWay(g, w, q) < 0);
        Horizon.Way w2 = Horizon.walk(g, q, 2000, w, Double.NaN);
        double[] e2 = w2.line(g);
        DownloadTest.check("the new way goes north on the K 12", (e2[e2.length - 2] - LAT0) * 110540.0 > 1800);
        // Still on it a fix later: its choices are kept.
        Horizon.Pos q2 = Horizon.match(g, lat(180), lng(1), 0, 14, 8, q, 100);
        DownloadTest.check("further on the same way: kept", q2 != null && Horizon.onWay(g, w2, q2) >= 0);

        // ---- the roundabout: in from the south, out to the north (straight on) ----
        Horizon.Pos rp = Horizon.match(g, lat(-1000), lng(5002), 0, 12, 8, null, 0);
        Horizon.Way rw = Horizon.walk(g, rp, 2500, null, Double.NaN);
        double[] re = rw.line(g);
        double rx = (re[re.length - 1] - LNG0) * 111320.0 * Math.cos(Math.toRadians(LAT0)), ry = (re[re.length - 2] - LAT0) * 110540.0;
        DownloadTest.check(String.format(Locale.ROOT, "round the roundabout to the exit straight on (ends at %.0f, %.0f)", rx, ry),
                Math.abs(rx - 5000) < 50 && ry > 1000);
        // In the roundabout already (coming from the west, going round): out to the east, straight on from the west.
        Horizon.Pos in = Horizon.match(g, lat(-21), lng(5000 - 21), 135, 8, 8, null, 0);
        Horizon.Way iw = Horizon.walk(g, in, 1500, null, 90);
        double[] ie = iw.line(g);
        double ix = (ie[ie.length - 1] - LNG0) * 111320.0 * Math.cos(Math.toRadians(LAT0));
        DownloadTest.check(String.format(Locale.ROOT, "in the roundabout: out where you came in to go on (east, ends at x %.0f)", ix), ix > 5800);

        // ---- the A 7: on the northbound carriageway, past the exit ----
        Horizon.Pos mp = Horizon.match(g, lat(-2000), lng(10004), 0, 33, 8, null, 0);
        DownloadTest.check("matched on the northbound carriageway", mp != null && Math.abs(g.lng[g.segA[mp.seg]] - lng(10000)) < 1e-6);
        Horizon.Way mw = Horizon.walk(g, mp, 5000, null, Double.NaN);
        double[] me = mw.line(g);
        double mx = (me[me.length - 1] - LNG0) * 111320.0 * Math.cos(Math.toRadians(LAT0));
        DownloadTest.check(String.format(Locale.ROOT, "past the exit on the motorway (ends at x %.0f)", mx), Math.abs(mx - 10000) < 5 && mw.length() > 4500);
        // Heading south beside it: the southbound carriageway, not the northbound one against its way.
        Horizon.Pos sp = Horizon.match(g, lat(-2000), lng(10021), 180, 33, 8, null, 0);
        DownloadTest.check("heading south: the southbound carriageway", sp != null && Math.abs(g.lng[g.segA[sp.seg]] - lng(10025)) < 1e-6);
        // A camera by the southbound carriageway is not on the way north; one by the northbound one is.
        Set<Integer> segs = Horizon.segments(mw);
        double[] line = mw.line(g);
        double dOther = Drive.distanceToLine(lat(500), lng(10023), line), dMine = Drive.distanceToLine(lat(800), lng(10004), line);
        DownloadTest.check("camera on the other carriageway: left out", Horizon.onOtherRoad(g, segs, lat(500), lng(10023), dOther));
        DownloadTest.check("camera on our carriageway: kept", !Horizon.onOtherRoad(g, segs, lat(800), lng(10004), dMine));
        // Gegenrichtung (Direction), with a route or without: the camera's carriageway against your direction.
        DownloadTest.check("direction: camera by the southbound carriageway, driving north: other side",
                Direction.otherSide(g, lat(500), lng(10023), 0));
        DownloadTest.check("direction: camera by the northbound carriageway, driving north: kept",
                !Direction.otherSide(g, lat(800), lng(10004), 0));
        DownloadTest.check("direction: the same camera driving south: kept", !Direction.otherSide(g, lat(500), lng(10023), 180));
        DownloadTest.check("direction: camera between the carriageways (13 m / 12 m): kept", !Direction.otherSide(g, lat(500), lng(10012), 0)
                && !Direction.otherSide(g, lat(500), lng(10013), 180));
        DownloadTest.check("direction: a two-way road (B 27): every camera kept", !Direction.otherSide(g, lat(-1000), lng(3), 0)
                && !Direction.otherSide(g, lat(-1000), lng(3), 180));
        DownloadTest.check("direction: no carriageway of yours beside it: kept", !Direction.otherSide(g, lat(500), lng(10023), 90));
        // A route's direction at a spot: along its line.
        BlitzerDe.Route northRoute = BlitzerDe.lineRoute(new double[]{lat(-3000), lng(10000), lat(-1000), lng(10000), lat(3000), lng(10000)});
        DownloadTest.check("direction: the route runs north at 2 km", Roads.turn(BlitzerWarn.bearingAt(northRoute, 2000), 0) < 1);
        // Taking the exit: the way follows the slip road.
        Horizon.Pos xp = Horizon.match(g, lat(200), lng(10077), 21, 25, 8, null, 0);
        DownloadTest.check("on the slip road: matched there", xp != null && g.link(g.segWay[xp.seg]));

        // ---- standing, no heading: the way you were driving ----
        Horizon.Pos still = Horizon.match(g, lat(-990), lng(2), Double.NaN, 0, 8, p, 10);
        DownloadTest.check("standing: still northwards on the B 27", still != null && Roads.turn(still.bearing(g), 0) < 10);

        // ---- all of it: Overpass (fake), Blitzer.de (fake), the drive mode at a fix ----
        Roads.reset();
        Roads.FETCH = query -> {
            Matcher m = Pattern.compile("\\((-?[0-9.]+),(-?[0-9.]+),(-?[0-9.]+),(-?[0-9.]+)\\)").matcher(query);
            if (!m.find()) throw new java.io.IOException("no box");
            int tier = query.contains("residential") ? Roads.MINOR : Roads.MAJOR;
            return n.json(tier, Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)),
                    Double.parseDouble(m.group(4))).getBytes(StandardCharsets.UTF_8);
        };
        DownloadTest.POINTS.add(DownloadTest.pt("7001", lat(-500), lng(4), "1"));      // on the B 27, 500 m ahead
        DownloadTest.POINTS.add(DownloadTest.pt("7002", lat(3), lng(-1000), "1"));     // on the B 27 after the turn west
        DownloadTest.POINTS.add(DownloadTest.pt("7003", lat(1000), lng(3), "1"));      // on the K 12: not the way
        DownloadTest.set("ON", true); DownloadTest.set("LIVE", true); DownloadTest.set("FOLLOW", true); DownloadTest.set("MAP", false);
        DownloadTest.main(() -> BlitzerDe.located(lat(-1000), lng(0)));
        DownloadTest.settle();
        Drive.testReset();
        Drive.testOn(true);
        android.location.Location fix = new android.location.Location(lat(-1000), lng(2));
        fix.bearing = 0;
        fix.speed = 14;
        BlitzerDe.Route r = null;
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 20_000) {
            Drive.testStep(fix);
            r = Drive.route();
            if (r != null && r.along.size() >= 2) break;
            Thread.sleep(200);
        }
        Map<String, Double> ahead = new TreeMap<>();
        if (r != null) {
            double here = Drive.hereOn(r);
            for (Map.Entry<Long, Double> e : r.along.entrySet()) {
                BlitzerDe.Cam c = r.cams.get(e.getKey());
                ahead.put(String.format(Locale.ROOT, "%.0f,%.0f", (c.lng - LNG0) * 111320.0 * Math.cos(Math.toRadians(LAT0)), (c.lat - LAT0) * 110540.0),
                        e.getValue() - here);
            }
        }
        DownloadTest.check("drive mode: a way ahead with the cameras on it: " + ahead + " (" + Drive.stateText() + ")",
                r != null && ahead.size() == 2);
        Double a1 = ahead.get("4,-500"), a2 = ahead.get("-1000,3");
        DownloadTest.check("the first camera 500 m along the way: " + a1, a1 != null && Math.abs(a1 - 500) < 30);
        DownloadTest.check("the second after the turn, 2 km along: " + a2, a2 != null && Math.abs(a2 - 2000) < 40);
        List<Object[]> list = BlitzerDe.driveList();
        DownloadTest.check("the card's list of the way: " + list.size(), list.size() == 2 && Math.abs((Double) list.get(0)[1] - 500) < 30);
        // The last metres before each camera, coloured on the blue line as on a route (the route's colour and metres).
        DownloadTest.set("ALERT", true);
        BlitzerDe.ROUTE_COLOUR = 1;
        BlitzerDe.STRETCH = 2;   // 200 m
        List<double[]> st = r == null ? java.util.Collections.emptyList() : BlitzerLines.stretches(r);
        double here0 = r == null ? 0 : Drive.hereOn(r);
        DownloadTest.check("drive line: 200 m coloured before each camera: " + st.size(), st.size() == 2
                && Math.abs(st.get(0)[1] - here0 - 500) < 30 && Math.abs(st.get(0)[1] - st.get(0)[0] - 200) < 1);
        double[] pc = st.isEmpty() ? new double[0] : BlitzerLines.piece(r.line, r.cum, st.get(0)[0], st.get(0)[1]);
        DownloadTest.check("drive line: the piece is 200 m long (" + Math.round(BlitzerDe.length(pc)) + ")", pc.length >= 4 && Math.abs(BlitzerDe.length(pc) - 200) < 3);
        BlitzerDe.STRETCH = 0;
        DownloadTest.check("drive line: metres off: nothing coloured", r != null && BlitzerLines.stretches(r).isEmpty());
        BlitzerDe.STRETCH = 3;
        DownloadTest.check("drive line: 300 m chosen: 300 m", r != null && Math.abs(BlitzerLines.stretches(r).get(0)[1] - BlitzerLines.stretches(r).get(0)[0] - 300) < 1);
        BlitzerDe.ROUTE_COLOUR = 0;
        DownloadTest.check("drive line: colour off: nothing coloured", r != null && BlitzerLines.stretches(r).isEmpty());
        BlitzerDe.ROUTE_COLOUR = 6;
        DownloadTest.check("drive line: red as a jam", BlitzerLines.stretchColour() == 0xFFE53935);
        BlitzerDe.ROUTE_COLOUR = 1;
        BlitzerDe.STRETCH = 2;
        double waze = Drive.aheadOnWay(lat(3), lng(-1000));
        DownloadTest.check("a Waze alert on the way: measured along it (" + Math.round(waze) + " m)", Math.abs(waze - 2000) < 40);
        DownloadTest.check("a Waze alert off the way: not ahead", Drive.aheadOnWay(lat(1000), lng(3)) < 0);
        DownloadTest.check("Overpass asked (fake): " + Roads.stats(), Roads.stats().contains("geladen"));
        Drive.testOn(false);
        DownloadTest.check("off: no way any more", Drive.route() == null);

        // The automatic mode: on from 20 km/h (three fixes), off by hand it stays off for this drive.
        Drive.ENABLED = true;
        Drive.AUTO = true;
        DownloadTest.set("ALERT", false);
        for (int i = 0; i < 5; i++) Drive.speed(9f);
        DownloadTest.check("automatic: not on with the warnings off", !Drive.on());
        android.location.Location fast = new android.location.Location(lat(-1000), lng(2));
        Direction.ENABLED = true;
        Direction.fix(fast, 25f, 0f);
        DownloadTest.check("direction: no roads loaded, nothing left out, with the warnings off", !Direction.active());
        DownloadTest.set("ALERT", true);
        Direction.fix(fast, 25f, 0f);
        DownloadTest.check("direction: at work from 20 km/h with the warnings on", Direction.active());
        Direction.fix(fast, 3f, 0f);
        DownloadTest.check("direction: below 20 km/h it stops", !Direction.active());
        Drive.speed(7f);
        Drive.speed(7f);
        DownloadTest.check("automatic: not on after two fast fixes", !Drive.on());
        Drive.speed(7f);
        DownloadTest.check("automatic: on from 20 km/h", Drive.on());
        Drive.toggle(null);
        for (int i = 0; i < 5; i++) Drive.speed(9f);
        DownloadTest.check("automatic: switched off by hand, stays off this drive", !Drive.on());
        Drive.AUTO = false;
        Drive.toggle(null);
        Drive.toggle(null);
        for (int i = 0; i < 5; i++) Drive.speed(9f);
        DownloadTest.check("by the button only: never on by itself", !Drive.on());

        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
