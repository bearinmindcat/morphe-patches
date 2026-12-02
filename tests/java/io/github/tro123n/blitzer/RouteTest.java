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
        long routeBoxes = DownloadTest.URLS.stream().filter(u -> u.contains("type=0,1,2,3,4,5,6,7,ts,20")).count();
        DownloadTest.check("route checked for what comes and goes: " + routeBoxes + " live requests of " + DownloadTest.URLS.size(), routeBoxes >= 5);
        // Blitzer.de says "too many requests": waits, says so, and goes on later.
        DownloadTest.TOO_MANY = true;
        DownloadTest.main(BlitzerDe::refreshNow);
        Thread.sleep(1500);
        final String[] line1 = new String[1];
        DownloadTest.main(() -> line1[0] = BlitzerDe.loadLine());
        DownloadTest.check("429: button says offline/limit: " + line1[0], line1[0] != null && (line1[0].startsWith("⚠️") || line1[0].startsWith("⏸")));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
