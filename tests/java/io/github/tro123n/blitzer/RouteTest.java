package io.github.tro123n.blitzer;

import java.net.*;
import java.util.*;

public class RouteTest {
    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        // A route from Duisburg to Essen, 30 km east; a closure and a mobile camera on it, a jam beside it.
        double[] line = new double[62];
        for (int i = 0; i < 31; i++) { line[2 * i] = 51.45 + i * 0.0005; line[2 * i + 1] = 6.70 + i * 0.0143; }
        DownloadTest.POINTS.add(DownloadTest.pt("5001", 51.4525, 6.7715, "1"));              // on it, 5 km in
        DownloadTest.POINTS.add(DownloadTest.pt("Essen_X_fwd", 51.4600, 6.9860, "closure")); // on it, 20 km in
        DownloadTest.POINTS.add(DownloadTest.pt("5002", 51.5200, 6.9000, "20"));             // 7 km off it
        DownloadTest.set("ON", true); DownloadTest.set("LIVE", true); DownloadTest.set("FOLLOW", true); DownloadTest.set("MAP", false);
        DownloadTest.main(() -> BlitzerDe.located(51.45, 6.70));
        List<double[]> drives = new ArrayList<>(); drives.add(line);
        DownloadTest.main(() -> BlitzerDe.routes(drives));
        DownloadTest.settle();
        BlitzerDe.Route r = BlitzerDe.ROUTE;
        Set<String> on = new TreeSet<>();
        if (r != null) for (BlitzerDe.Cam c : r.cams.values()) on.add(c.code);
        DownloadTest.check("route sees the camera and the closure: " + on, on.contains("1") && on.contains("closure") && !on.contains("20"));
        int[] sum = BlitzerDe.routeSummary(r, 0);
        DownloadTest.check("route summary: 1 camera, 1 closure: " + java.util.Arrays.toString(sum), sum[0] == 1 && sum[1] == 1);
        int[] later = BlitzerDe.routeSummary(r, 21_000);
        DownloadTest.check("route summary past the closure: nothing: " + java.util.Arrays.toString(later), later[0] == 0 && later[1] == 0);
        DownloadTest.check("route summary: the camera is a mobile one, no fixed", sum.length == 6 && sum[5] == 0);
        double known = BlitzerDe.routeChecked(r, 0);
        DownloadTest.check("route known whole to its end: " + known, Double.isInfinite(known));
        final long[][] fresh = new long[1][];
        DownloadTest.main(() -> fresh[0] = BlitzerDe.cardFreshness(true, false));
        DownloadTest.check("the card: the route all loaded, fresh: " + java.util.Arrays.toString(fresh[0]),
                BlitzerDe.green(fresh[0], System.currentTimeMillis()));
        long routeBoxes = DownloadTest.URLS.stream().filter(u -> u.contains("type=0,1,2,3,4,5,6,7,ts,20")).count();
        DownloadTest.check("route checked for what comes and goes: " + routeBoxes + " live requests of " + DownloadTest.URLS.size(), routeBoxes >= 5);
        // Blitzer.de says "too many requests": waits, says so, and goes on later.
        DownloadTest.TOO_MANY = true;
        DownloadTest.main(BlitzerDe::refreshNow);
        Thread.sleep(1500);
        final String[] line1 = new String[1];
        DownloadTest.main(() -> line1[0] = BlitzerDe.loadLine());
        DownloadTest.check("429: button says offline/limit: " + line1[0], line1[0] != null && (line1[0].startsWith("⚠️") || line1[0].startsWith("⏸")));
        // The card, choosing this route meanwhile: all of it is there and fresh -- the limit holds back nothing of it.
        final long[][] during = new long[1][];
        DownloadTest.main(() -> during[0] = BlitzerDe.cardFreshness(true, false));
        DownloadTest.check("429: the card's route still all there, green: " + java.util.Arrays.toString(during[0]),
                BlitzerDe.green(during[0], System.currentTimeMillis()));
        // A route never loaded: neither "Route frei" nor green.
        double[] far = new double[]{48.10, 11.50, 48.12, 11.60, 48.14, 11.70};
        BlitzerDe.Route none = new BlitzerDe.Route(far, BlitzerDe.cumulative(far), new HashMap<>(), new HashMap<>(), new HashMap<>());
        DownloadTest.check("a route not loaded is not known clear: " + BlitzerDe.routeChecked(none, 0), BlitzerDe.routeChecked(none, 0) == 0);
        final long[][] unknown = new long[1][];
        DownloadTest.main(() -> unknown[0] = BlitzerDe.routeFreshness(none, 0, true));
        DownloadTest.check("a route not loaded is not fresh: " + java.util.Arrays.toString(unknown[0]),
                !BlitzerDe.green(unknown[0], System.currentTimeMillis()));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
