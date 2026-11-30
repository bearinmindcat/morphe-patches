package io.github.tro123n.blitzer;

import java.lang.reflect.*;
import java.util.*;

public class Step2Test {
    static String enc(double[] p) {
        StringBuilder b = new StringBuilder(); long plat = 0, plng = 0;
        for (int i = 0; i < p.length; i += 2) {
            long lat = Math.round(p[i] * 1e5), lng = Math.round(p[i + 1] * 1e5);
            for (long v : new long[]{lat - plat, lng - plng}) { long x = v < 0 ? ~(v << 1) : (v << 1); while (x >= 0x20) { b.append((char) ((0x20 | (x & 0x1f)) + 63)); x >>= 5; } b.append((char) (x + 63)); }
            plat = lat; plng = lng;
        }
        return b.toString();
    }
    static double[] line(double[]... pts) {
        List<Double> out = new ArrayList<>();
        for (int k = 0; k + 1 < pts.length; k++) {
            double[] a = pts[k], b = pts[k + 1];
            int steps = (int) Math.max(1, Math.ceil(BlitzerDe.metres(a[0], a[1], b[0], b[1]) / 30));
            for (int s = 0; s < steps; s++) { out.add(a[0] + (b[0] - a[0]) * s / steps); out.add(a[1] + (b[1] - a[1]) * s / steps); }
        }
        double[] last = pts[pts.length - 1]; out.add(last[0]); out.add(last[1]);
        double[] r = new double[out.size()]; for (int i = 0; i < r.length; i++) r[i] = out.get(i); return r;
    }
    static Object call(Class<?> c, String m, Class<?>[] t, Object... a) throws Exception { Method x = c.getDeclaredMethod(m, t); x.setAccessible(true); return x.invoke(null, a); }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        // The closures are given here, not by the server: it cannot be reached, so what is kept stays.
        DownloadTest.OFFLINE = true;
        DownloadTest.set("ON", true); DownloadTest.set("LIVE", false); DownloadTest.set("MAP", false); DownloadTest.set("ALERT", true); DownloadTest.set("HAZARD_WARN", true);
        double[] S = {51.45, 6.70}, D = {51.45, 6.7144}, T = {51.46, 6.76};
        double[] A = line(S, D, new double[]{51.45, 6.743}, T);
        double[] B = line(S, D, new double[]{51.459, 6.7144}, T);
        // Closure 1: on A, 400 m after the fork, eastbound; closure 2: a road across A (north-south).
        BlitzerDe.Cam c1 = new BlitzerDe.Cam(1L << 62 | 1, 51.45, 6.7200, "closure", 0, 0, true, "", 108, "Vollgesperrt");
        c1.line = enc(new double[]{51.45, 6.7200, 51.45, 6.7300});
        BlitzerDe.Cam c2 = new BlitzerDe.Cam(1L << 62 | 2, 51.447, 6.725, "closure", 0, 0, true, "", 108, "Vollgesperrt");
        c2.line = enc(new double[]{51.447, 6.725, 51.453, 6.725});
        BlitzerDe.Cam c3 = new BlitzerDe.Cam(1L << 62 | 3, 51.45, 6.7300, "closure", 0, 0, true, "", 108, "Vollgesperrt");   // closure 1's other half, westbound
        c3.line = enc(new double[]{51.45, 6.7300, 51.45, 6.7200});
        Map<Long, List<BlitzerDe.Cam>> htiles = (Map<Long, List<BlitzerDe.Cam>>) DownloadTest.get("HTILES");
        htiles.put(BlitzerDe.tile(51.45, 6.72), Arrays.asList(c1, c2, c3));
        // closedAlong: eastbound A along closure 1 (its way), not along its westbound half, nor the crossing one.
        double along1 = BlitzerDe.closedAlong(A, BlitzerDe.decodePolyline(c1.line));
        double along3 = BlitzerDe.closedAlong(A, BlitzerDe.decodePolyline(c3.line));
        double along2 = BlitzerDe.closedAlong(A, BlitzerDe.decodePolyline(c2.line));
        DownloadTest.check(String.format("A drives along closure 1: %.0f m; its other direction %.0f m; the crossing one %.0f m", along1, along3, along2), along1 > 600 && along3 < 5 && along2 < 25);
        // A curved road (radius 200 m, 60 degrees) and a closure given by its two ends only.
        double R = 200, cLat = 51.50, cLng = 6.80, k = Math.cos(Math.toRadians(cLat));
        List<double[]> arc = new ArrayList<>();
        for (int d = 0; d <= 60; d += 3) { double t = Math.toRadians(d); arc.add(new double[]{cLat + R * Math.cos(t) / 110540, cLng + R * Math.sin(t) / (111320 * k)}); }
        double[] arcLine = new double[arc.size() * 2]; for (int i = 0; i < arc.size(); i++) { arcLine[2 * i] = arc.get(i)[0]; arcLine[2 * i + 1] = arc.get(i)[1]; }
        double[] chord = {arcLine[0], arcLine[1], arcLine[arcLine.length - 2], arcLine[arcLine.length - 1]};
        double alongArc = BlitzerDe.closedAlong(arcLine, chord);
        DownloadTest.check(String.format("a bend with a two-point closure: %.0f of %.0f m found", alongArc, BlitzerDe.length(chord)), alongArc >= Math.min(25, 0.4 * BlitzerDe.length(chord)));
        // Steer's points: along closure 1 every 20 m, clear of its ends.
        DownloadTest.set("AVOID_CLOSURES", true);
        List<Camera> pts = BlitzerDe.closuresAlong(A);
        double minEnd = Double.MAX_VALUE;
        for (Camera p : pts) minEnd = Math.min(minEnd, Math.min(BlitzerDe.metres(p.lat, p.lng, 51.45, 6.72), BlitzerDe.metres(p.lat, p.lng, 51.45, 6.73)));
        DownloadTest.check("avoid points: " + pts.size() + ", nearest end " + Math.round(minEnd) + " m", pts.size() >= 30 && minEnd >= 24 && BlitzerDe.closuresAlong(B).isEmpty());
        // The routes: A offered first, B second (chosen); the warning rides on which you are on.
        List<double[]> drives = new ArrayList<>(Arrays.asList(A, B));
        Field f = BlitzerDe.class.getDeclaredField("routeTiles"); f.setAccessible(true);
        DownloadTest.main(() -> BlitzerDe.routes(drives));
        Thread.sleep(500);
        call(BlitzerDe.class, "rematchRoute", new Class<?>[]{Set.class}, (Object) null);
        List<BlitzerDe.Route> routes = BlitzerDe.ROUTES;
        DownloadTest.check("route A has closure 1 (not the crossing one), B none: " + routes.get(0).cams.keySet().size() + "/" + routes.get(1).cams.size(),
                routes.size() == 2 && routes.get(0).cams.containsKey(c1.id) && !routes.get(0).cams.containsKey(c2.id) && routes.get(1).cams.isEmpty());
        Method hit = BlitzerWarn.class.getDeclaredMethod("routeHit", android.location.Location.class, double.class); hit.setAccessible(true);
        // 500 m before the fork: closure 1 is 900 m ahead on A, nowhere on B -> no warning.
        Object h = hit.invoke(null, new android.location.Location(51.45, 6.7072), 1000.0);
        DownloadTest.check("before the fork, nothing (the closure is only on A)", h == null);
        // Onto B after the fork: A is left after 3 fixes, still nothing.
        for (int i = 1; i <= 5; i++) h = hit.invoke(null, new android.location.Location(51.45 + i * 0.0008, 6.7144), 1000.0);
        DownloadTest.check("on B: nothing, and B is yours", h == null && BlitzerWarn.currentRoute() == BlitzerDe.ROUTES.get(1));
        // Again from the start, now driving on along A.
        DownloadTest.main(() -> BlitzerDe.routes(new ArrayList<>(Arrays.asList(A.clone(), B.clone()))));
        Thread.sleep(300);
        call(BlitzerDe.class, "rematchRoute", new Class<?>[]{Set.class}, (Object) null);
        hit.invoke(null, new android.location.Location(51.45, 6.7072), 1000.0);
        for (int i = 1; i <= 5; i++) h = hit.invoke(null, new android.location.Location(51.45, 6.7144 + i * 0.0006), 1000.0);
        DownloadTest.check("on A after the fork: the closure ahead", h != null && BlitzerWarn.currentRoute() == BlitzerDe.ROUTES.get(0));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
