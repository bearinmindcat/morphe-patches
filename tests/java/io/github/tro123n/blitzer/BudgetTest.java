package io.github.tro123n.blitzer;

import java.net.*;
import java.util.*;

/** With a budget of 40 (whole squares 5): the squares stop early, what is near still loads, and the button says "aktuell". */
public class BudgetTest {
    public static void main(String[] args) throws Exception {
        URL.setURLStreamHandlerFactory(p -> "https".equals(p) ? new URLStreamHandler() { protected URLConnection openConnection(URL u) { return new DownloadTest.Conn(u); } } : null);
        android.util.Log.QUIET = true;
        DownloadTest.set("BUDGET", 40);
        Random rnd = new Random(3);
        for (int i = 0; i < 600; i++) DownloadTest.POINTS.add(DownloadTest.pt(String.valueOf(9000 + i), 51.25 + rnd.nextDouble() * 0.5, 6.5 + rnd.nextDouble() * 0.5, rnd.nextBoolean() ? "26" : "107"));
        DownloadTest.set("ON", true); DownloadTest.set("LIVE", true); DownloadTest.set("FOLLOW", true); DownloadTest.set("MAP", false);
        double lat = 51.48, lng = 6.78; float zoom = 14;
        double world = 256 * Math.pow(2, zoom);
        double lngSpan = 411.0 / world * 360, latSpan = 914.0 / world * 360 * Math.cos(Math.toRadians(lat));
        DownloadTest.set("view", new BlitzerDe.View(lat, lng, zoom, 0, 0, latSpan, lngSpan, android.os.SystemClock.uptimeMillis()));
        DownloadTest.main(() -> BlitzerDe.located(lat, lng));
        Thread.sleep(6000);
        int first = DownloadTest.URLS.size();
        DownloadTest.check("stopped at the budget: " + first + " requests", first <= 40);
        long held = (Long) DownloadTest.get("tilesNotBefore");
        DownloadTest.check("whole squares held back", held > System.currentTimeMillis());
        DownloadTest.check("no pause for what is near", (Long) DownloadTest.get("retryAt") < System.currentTimeMillis());
        // A jam appears in view: the tap still gets it.
        DownloadTest.POINTS.add(DownloadTest.pt("4242", lat + 0.005, lng + 0.003, "20"));
        DownloadTest.main(BlitzerDe::refreshNow);
        Thread.sleep(3000);
        DownloadTest.check("jam in view loaded during the hold: " + (DownloadTest.URLS.size() - first) + " requests",
                DownloadTest.stored(lat - 0.01, lng - 0.01, lat + 0.01, lng + 0.01).contains("20:4242"));
        final String[] line = new String[1];
        DownloadTest.main(() -> line[0] = BlitzerDe.loadLine());
        DownloadTest.check("button: " + line[0], line[0] != null && line[0].startsWith("✓"));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
