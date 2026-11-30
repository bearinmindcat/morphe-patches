package io.github.tro123n.blitzer;
import java.lang.reflect.*;
import java.util.*;
public class WazeTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        android.util.Log.QUIET = true;
        DownloadTest.set("ON", true);
        long now = System.currentTimeMillis();
        BlitzerDe.Cam mob = new BlitzerDe.Cam(1L << 62 | 1, 51.4700, 6.7700, "1", 30, now - 10 * 60_000L, true, "", BlitzerDe.G_MOBILE);
        BlitzerDe.Cam jam = new BlitzerDe.Cam(1L << 62 | 2, 51.4900, 6.7600, "20", 0, now - 60_000L, true, "", 100);
        Map<Long, List<BlitzerDe.Cam>> tiles = (Map<Long, List<BlitzerDe.Cam>>) DownloadTest.get("TILES"), htiles = (Map<Long, List<BlitzerDe.Cam>>) DownloadTest.get("HTILES");
        tiles.put(BlitzerDe.tile(mob.lat, mob.lng), Collections.singletonList(mob));
        htiles.put(BlitzerDe.tile(jam.lat, jam.lng), Collections.singletonList(jam));
        // Waze: police 80 m from the mobile trap (same), police 1 km away (not), a jam 300 m from Blitzer.de's (same), a crash (not).
        DownloadTest.check("police beside the trap is the same", BlitzerDe.blitzerFor(51.4707, 6.7700, WazeAlerts.POLICE) == mob);
        DownloadTest.check("police 1 km away is not", BlitzerDe.blitzerFor(51.4790, 6.7700, WazeAlerts.POLICE) == null);
        DownloadTest.check("jam 300 m on is the same", BlitzerDe.blitzerFor(51.4927, 6.7600, WazeAlerts.JAM) == jam);
        DownloadTest.check("a crash at the jam is not", BlitzerDe.blitzerFor(51.4900, 6.7600, WazeAlerts.CRASH) == null);
        DownloadTest.check("a Waze camera at a mobile trap is the same", BlitzerDe.blitzerFor(51.4701, 6.7701, WazeAlerts.CAMERA) == mob);
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails);
    }
}
