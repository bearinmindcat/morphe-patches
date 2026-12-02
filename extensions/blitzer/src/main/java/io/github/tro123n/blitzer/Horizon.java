package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * For the drive mode: which road you are on (match) and the way you most likely go on from there (walk) -- what a
 * navigation system calls the electronic horizon. Pure work on a road graph (Roads.Graph), no Android: the tests drive
 * it with roads of their own.
 *
 * Matching weighs, for every road stretch near the GPS fix and each way along it: how far the fix is from it, how well
 * the stretch's direction fits your heading, one-way streets, and whether you could have got there from where you were
 * a moment ago along the roads. The way ahead follows the road through each junction: the same road number (A 7, B 27)
 * or street name first, then the straightest and most important road; slip roads off a motorway only when nothing else
 * goes on; round a roundabout to the exit that goes on most nearly the way you came in.
 */
final class Horizon {
    private Horizon() {}

    /** Where you are: on segment [seg], driving from its A to B ([dir] +1) or B to A (-1), at [t] (0 at A .. 1 at B). */
    static final class Pos {
        final int seg, dir;
        final double t, lat, lng, dist;

        Pos(int seg, int dir, double t, double lat, double lng, double dist) {
            this.seg = seg; this.dir = dir; this.t = t; this.lat = lat; this.lng = lng; this.dist = dist;
        }

        int ahead(Roads.Graph g) { return dir > 0 ? g.segB[seg] : g.segA[seg]; }
        int behind(Roads.Graph g) { return dir > 0 ? g.segA[seg] : g.segB[seg]; }

        /** Metres to the node ahead. */
        double toAhead(Roads.Graph g) { return g.length(seg) * (dir > 0 ? 1 - t : t); }

        /** The direction of travel on the segment, degrees. */
        double bearing(Roads.Graph g) { return g.bearing(behind(g), ahead(g)); }
    }

    /** The way ahead from [start]: the nodes passed, the segment leading to each, metres from the start to each. */
    static final class Way {
        final Pos start;
        final int[] nodes, segs;
        final double[] at;

        Way(Pos start, int[] nodes, int[] segs, double[] at) {
            this.start = start; this.nodes = nodes; this.segs = segs; this.at = at;
        }

        double length() { return at.length == 0 ? 0 : at[at.length - 1]; }

        /** lat, lng, lat, lng, ... from the start along the way. */
        double[] line(Roads.Graph g) {
            double[] out = new double[2 + 2 * nodes.length];
            out[0] = start.lat;
            out[1] = start.lng;
            for (int i = 0; i < nodes.length; i++) {
                out[2 + 2 * i] = g.lat[nodes[i]];
                out[3 + 2 * i] = g.lng[nodes[i]];
            }
            return out;
        }

        /** The road names along it, for the log: "B 27 › Hauptstraße › A 81". */
        String roads(Roads.Graph g) {
            StringBuilder b = new StringBuilder();
            String last = null;
            for (int s : segs) {
                int w = g.segWay[s];
                String r = !g.ref[w].isEmpty() ? g.ref[w] : g.name[w];
                if (r.isEmpty() || r.equals(last)) continue;
                if (b.length() > 0) b.append(" › ");
                b.append(r);
                last = r;
                if (b.length() > 120) break;
            }
            return b.toString();
        }
    }

    // ---- which road ---------------------------------------------------------------------------------

    /**
     * The road stretch you are on, and which way: null when none fits (off the roads loaded, a car park). [heading] in
     * degrees (NaN: not known -- standing, slow), [speed] m/s, [accuracy] metres; [prev] where you were matched
     * [moved] metres ago (null: not lately).
     */
    static Pos match(Roads.Graph g, double lat, double lng, double heading, double speed, double accuracy, Pos prev, double moved) {
        double radius = Math.max(25, Math.min(60, accuracy * 1.5 + 12));
        int[] near = g.near(lat, lng, radius);
        if (near.length == 0) return null;
        boolean headed = !Double.isNaN(heading) && speed >= 2.5;
        double sigma = Math.max(8, Math.min(30, accuracy));
        Map<Integer, Double> reach = null;
        if (prev != null && prev.seg < g.segs) reach = reachable(g, prev, Math.max(80, moved * 1.6 + 60));
        Pos best = null;
        double bestCost = Double.MAX_VALUE;
        for (int s : near) {
            double[] p = g.project(s, lat, lng);
            if (p[0] > radius) continue;
            double segBearing = g.bearing(g.segA[s], g.segB[s]);
            int way = g.segWay[s];
            for (int dir = 1; dir >= -1; dir -= 2) {
                double travel = dir > 0 ? segBearing : (segBearing + 180) % 360;
                double cost = (p[0] / sigma) * (p[0] / sigma);
                if (headed) {
                    double off = Roads.turn(travel, heading);
                    if (off > 100) continue;
                    cost += (off / 35) * (off / 35);
                } else if (prev != null && prev.seg < g.segs) {
                    // Standing: the way you were driving.
                    double off = Roads.turn(travel, prev.bearing(g));
                    cost += off > 90 ? 4 : 0;
                }
                int half = g.halfEdge(dir > 0 ? g.segA[s] : g.segB[s], s);
                if (half >= 0 && !g.ok[half]) cost += 6;   // against a one-way street: the data may be wrong, you not
                cost += g.rank[way] >= 7 ? 0.2 : 0;           // two roads side by side: rather the bigger one
                if (reach != null) {
                    double d = netDistance(g, prev, s, dir, p[1], reach);
                    cost += d < 0 ? 3 : Math.min(2, Math.abs(d - moved) / 40);
                }
                if (cost < bestCost) {
                    bestCost = cost;
                    best = new Pos(s, dir, p[1], p[2], p[3], p[0]);
                }
            }
        }
        return best;
    }

    /** The nodes you could have reached from [prev] within [budget] metres along the roads (one-way streets kept): node -> metres. */
    static Map<Integer, Double> reachable(Roads.Graph g, Pos prev, double budget) {
        Map<Integer, Double> dist = new HashMap<>();
        PriorityQueue<double[]> q = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        int first = prev.ahead(g);
        double d0 = prev.toAhead(g);
        dist.put(first, d0);
        q.add(new double[]{d0, first});
        while (!q.isEmpty()) {
            double[] e = q.poll();
            int n = (int) e[1];
            if (e[0] > dist.get(n) || e[0] > budget) continue;
            for (int k = g.first[n]; k < g.first[n + 1]; k++) {
                if (!g.ok[k]) continue;
                double nd = e[0] + g.length(g.segOf[k]);
                if (nd > budget) continue;
                Double old = dist.get(g.to[k]);
                if (old != null && old <= nd) continue;
                dist.put(g.to[k], nd);
                q.add(new double[]{nd, g.to[k]});
            }
            if (dist.size() > 4000) break;
        }
        return dist;
    }

    /** Metres along the roads from [prev] to the point [t] on segment [s] driven [dir]; -1 when it cannot be reached. */
    private static double netDistance(Roads.Graph g, Pos prev, int s, int dir, double t, Map<Integer, Double> reach) {
        double len = g.length(s);
        if (s == prev.seg && dir == prev.dir) {
            double d = (dir > 0 ? t - prev.t : prev.t - t) * len;
            if (d >= -15) return Math.max(0, d);   // the same stretch, a little back: the GPS wobbles
        }
        int from = dir > 0 ? g.segA[s] : g.segB[s];
        Double d = reach.get(from);
        if (d == null) return -1;
        return d + (dir > 0 ? t : 1 - t) * len;
    }

    // ---- the way ahead ------------------------------------------------------------------------------

    /**
     * The way you most likely go on from [p], [length] metres (shorter where the roads end or the data does). [keep]: the
     * way worked out before -- while you are on it, its choices stay (it does not flip at every fix); off it, a new one.
     * [cameFrom]: the direction you came in with over the last 100 m or so (NaN: not known), for a roundabout you are in.
     */
    static Way walk(Roads.Graph g, Pos p, double length, Way keep, double cameFrom) {
        Roads.IntList nodes = new Roads.IntList(), segs = new Roads.IntList();
        Roads.DoubleList at = new Roads.DoubleList();
        Set<Integer> seen = new HashSet<>();
        int from = keep == null ? -1 : onWay(g, keep, p);
        double toAhead = p.toAhead(g);
        if (from >= 0) {
            double base = keep.at[from];
            for (int i = from; i < keep.nodes.length; i++) {
                if (!seen.add(keep.nodes[i])) break;
                nodes.add(keep.nodes[i]);
                segs.add(keep.segs[i]);
                at.add(keep.at[i] - base + toAhead);
                if (at.get(at.size - 1) > length + 2000) break;
            }
        } else {
            nodes.add(p.ahead(g));
            segs.add(p.seg);
            at.add(toAhead);
            seen.add(p.ahead(g));
        }
        seen.add(p.behind(g));
        int guard = 0;
        while (at.get(at.size - 1) < length && guard++ < 5000) {
            int last = nodes.size - 1;
            int cur = nodes.get(last);
            int prevNode = last == 0 ? p.behind(g) : nodes.get(last - 1);
            int way = g.segWay[segs.get(last)];
            double in = inBearing(g, p, nodes, last);
            int[] steps = decide(g, prevNode, cur, way, in, Double.isNaN(cameFrom) ? in : cameFrom, nodes.size == 1 && from < 0);
            if (steps == null || steps.length == 0) break;
            boolean loop = false;
            for (int k : steps) {
                int next = g.to[k];
                if (!seen.add(next)) {
                    loop = true;
                    break;
                }
                nodes.add(next);
                segs.add(g.segOf[k]);
                at.add(at.get(at.size - 1) + g.length(g.segOf[k]));
            }
            if (loop) break;
        }
        return new Way(p, nodes.toArray(), segs.toArray(), at.toArray());
    }

    /** Where [p] lies on [keep]: the index of the node ahead of it there, or -1 when it does not. */
    static int onWay(Roads.Graph g, Way keep, Pos p) {
        int ahead = p.ahead(g);
        for (int i = 0; i < keep.segs.length && i < 400; i++) {
            if (keep.segs[i] == p.seg && keep.nodes[i] == ahead) return i;
        }
        return -1;
    }

    /** The direction you come into node [i] of the way with: from about 30 m before it. */
    private static double inBearing(Roads.Graph g, Pos p, Roads.IntList nodes, int i) {
        int cur = nodes.get(i);
        double run = 0;
        double lat = g.lat[cur], lng = g.lng[cur];
        for (int j = i - 1; j >= 0; j--) {
            int n = nodes.get(j);
            run += BlitzerDe.metres(lat, lng, g.lat[n], g.lng[n]);
            lat = g.lat[n];
            lng = g.lng[n];
            if (run >= 30) return Roads.bearing(lat, lng, g.lat[cur], g.lng[cur]);
        }
        // Not 30 m of way yet: from the start, or the segment's own direction when that is right at the node.
        if (BlitzerDe.metres(p.lat, p.lng, g.lat[cur], g.lng[cur]) >= 5 && i == 0) return Roads.bearing(p.lat, p.lng, g.lat[cur], g.lng[cur]);
        if (i == 0) return p.bearing(g);
        return Roads.bearing(lat, lng, g.lat[cur], g.lng[cur]);
    }

    /**
     * At node [cur], come from [prev] on [way] with direction [in]: the half-edges to drive next -- one, or round a
     * roundabout to its exit. Null at a dead end or where the roads loaded end.
     */
    private static int[] decide(Roads.Graph g, int prev, int cur, int way, double in, double cameFrom, boolean atStart) {
        if (g.round(way)) {
            // In a roundabout (you start in one): round to the exit that fits the way you came in.
            int[] seq = roundabout(g, prev, cur, -1, cameFrom, way, true);
            if (seq != null) return seq;
        }
        int[] best = null;
        double bestScore = Double.MAX_VALUE;
        for (int k = g.first[cur]; k < g.first[cur + 1]; k++) {
            if (!g.ok[k] || g.to[k] == prev) continue;
            int w = g.wayOf[k];
            int[] seq;
            double score;
            if (g.round(w) && !g.round(way)) {
                double[] got = new double[1];
                seq = roundaboutFrom(g, cur, k, in, way, got);
                score = got[0];
            } else {
                double turn = Roads.turn(in, optionBearing(g, cur, k));
                score = score(g, way, w, turn);
                seq = new int[]{k};
            }
            if (score < bestScore) {
                bestScore = score;
                best = seq;
            }
        }
        return best;
    }

    /** How unlikely it is to go from [way] onto [option] with a turn of [turn] degrees: lower is likelier. */
    static double score(Roads.Graph g, int way, int option, double turn) {
        double s = (turn / 60) * (turn / 60);
        if (option == way) s -= 1.0;
        String r1 = g.ref[way], r2 = g.ref[option];
        if (!r1.isEmpty() && !r2.isEmpty()) s += sameRef(r1, r2) ? -2.5 : 0.8;
        else if (!r1.isEmpty() && r2.isEmpty() && !g.link(option) && g.rank[option] > g.rank[way]) s += 0.5;   // leaving the numbered road
        String n1 = g.name[way], n2 = g.name[option];
        if (!n1.isEmpty() && n1.equals(n2)) s -= 1.5;
        int d = g.rank[option] - g.rank[way];
        s += d > 0 ? 0.7 * d : 0.2 * -d;
        boolean fromLink = g.link(way), toLink = g.link(option);
        if (!fromLink && toLink) s += 1.2;    // an exit: most go on
        if (fromLink && !toLink) s -= 0.3;    // the end of a slip road: onto the road
        if (turn > 150) s += 8;                // turning back
        return s;
    }

    /** Whether two ref tags share a road number ("B 27;B 29" and "B27"). */
    static boolean sameRef(String a, String b) {
        for (String x : a.split(";")) {
            String nx = x.replace(" ", "").toUpperCase(Locale.ROOT);
            if (nx.isEmpty()) continue;
            for (String y : b.split(";")) if (nx.equals(y.replace(" ", "").toUpperCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** The direction of half-edge [k] from [from], over its first 30 m or so (a short first stretch says little). */
    static double optionBearing(Roads.Graph g, int from, int k) {
        int prev = from, cur = g.to[k], way = g.wayOf[k];
        double d = g.length(g.segOf[k]);
        int guard = 0;
        while (d < 30 && guard++ < 20) {
            int next = -1;
            for (int h = g.first[cur]; h < g.first[cur + 1]; h++) {
                if (g.wayOf[h] == way && g.to[h] != prev && g.ok[h]) {
                    next = h;
                    break;
                }
            }
            if (next < 0) break;
            prev = cur;
            cur = g.to[next];
            d += g.length(g.segOf[next]);
        }
        return g.bearing(from, cur);
    }

    /** Into a roundabout at [entry] by half-edge [k]: the half-edges round to the best exit and out; its score into [score][0]. */
    private static int[] roundaboutFrom(Roads.Graph g, int entry, int k, double in, int way, double[] score) {
        int[] seq = roundabout(g, entry, g.to[k], k, in, way, false);
        score[0] = lastScore;
        return seq;
    }

    private static double lastScore;

    /**
     * Round the roundabout: from [cur] (reached from [prev], by half-edge [k] when just entered), the exits in turn, each
     * weighed by how nearly it goes on the way you came in ([in]) and the road you came from ([way]); [exitsHere]: the
     * exits at [cur] itself count (you are in it already). The half-edges to the best exit and out of it (lastScore);
     * null when it has no exit loaded.
     */
    private static int[] roundabout(Roads.Graph g, int prev, int cur, int k, double in, int way, boolean exitsHere) {
        Roads.IntList ring = new Roads.IntList();
        if (k >= 0) ring.add(k);
        int start = k >= 0 ? prev : cur;
        double run = k >= 0 ? g.length(g.segOf[k]) : 0;
        int bestAt = -1, bestExit = -1;
        double best = Double.MAX_VALUE;
        boolean first = true;
        for (int guard = 0; guard < 80 && run < 2000; guard++) {
            if (!first || exitsHere || k >= 0) {
                for (int h = g.first[cur]; h < g.first[cur + 1]; h++) {
                    if (!g.ok[h] || g.round(g.wayOf[h])) continue;
                    double turn = Roads.turn(in, optionBearing(g, cur, h));
                    double s = score(g, way, g.wayOf[h], turn) + run / 400;
                    if (s < best) {
                        best = s;
                        bestAt = ring.size;
                        bestExit = h;
                    }
                }
            }
            first = false;
            if (cur == start && guard > 0) break;   // round once
            int next = -1;
            for (int h = g.first[cur]; h < g.first[cur + 1]; h++) {
                if (g.ok[h] && g.round(g.wayOf[h]) && g.to[h] != prev) {
                    next = h;
                    break;
                }
            }
            if (next < 0) break;
            ring.add(next);
            run += g.length(g.segOf[next]);
            prev = cur;
            cur = g.to[next];
        }
        if (bestExit < 0) {
            lastScore = 2;
            return ring.size > 0 ? ring.toArray() : null;
        }
        lastScore = best;
        int[] out = Arrays.copyOf(ring.toArray(), bestAt + 1);
        out[bestAt] = bestExit;
        return out;
    }

    /** The segments of [w] and the one you are on: the camera filter leaves cameras on them alone. */
    static Set<Integer> segments(Way w) {
        Set<Integer> out = new HashSet<>();
        out.add(w.start.seg);
        for (int s : w.segs) out.add(s);
        return out;
    }

    /**
     * Whether a camera or hazard at [lat],[lng], [fromWay] metres from the way, rather lies on another road: one 8 m
     * nearer or more (the other carriageway of a motorway, a street alongside). Close to the way (15 m), it is on it.
     */
    static boolean onOtherRoad(Roads.Graph g, Set<Integer> waySegs, double lat, double lng, double fromWay) {
        if (fromWay <= 15) return false;
        // Only where the streets are loaded too: a street not loaded cannot be nearer.
        if (!g.covers(lat, lng, Roads.MAJOR)) return false;
        for (int s : g.near(lat, lng, fromWay)) {
            if (waySegs.contains(s)) continue;
            if (g.rank[g.segWay[s]] >= 7 && !g.covers(lat, lng, Roads.MINOR)) continue;
            if (g.project(s, lat, lng)[0] <= fromWay - 8) return true;
        }
        return false;
    }

    /** For the tests and the log: a way's nodes as "lat,lng" pairs. */
    static List<String> describe(Roads.Graph g, Way w) {
        List<String> out = new ArrayList<>();
        for (int n : w.nodes) out.add(String.format(Locale.ROOT, "%.5f,%.5f", g.lat[n], g.lng[n]));
        return out;
    }
}
