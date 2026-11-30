package io.github.tro123n.blitzer;
import java.util.*;
public class TimesTest {
    public static void main(String[] a) throws Exception {
        android.util.Log.QUIET = true;
        DownloadTest.set("ON", true);
        long now = System.currentTimeMillis();
        BlitzerDe.Cam mob = new BlitzerDe.Cam(1, 51.47, 6.77, "1", 30, now - 17 * 60_000L, true, "Franz-Lenze-Straße, Duisburg", BlitzerDe.G_MOBILE);
        mob.confirmedAt = now - 2 * 60_000L;
        BlitzerDe.Cam fix = new BlitzerDe.Cam(2, 51.47, 6.77, "110", 0, 0, true, "Duisburger Straße, Duisburg", BlitzerDe.G_RED);
        fix.desc = "Ecke August-Thyssen-Straße, PoliScan (3R), 6-22Uhr 50km/h, 22-6Uhr 30 km/h";
        BlitzerDe.Cam clo = new BlitzerDe.Cam(3, 51.48, 6.78, "closure", 0, now - 30L * 24 * 3600_000L, true, "Beecker Straße, Duisburg", 108, "Vollgesperrt · bis 20.12.2026");
        clo.from = BlitzerText.date("2026-10-26", false);
        BlitzerDe.Cam jam = new BlitzerDe.Cam(4, 51.49, 6.76, "20", 0, now - 3 * 60_000L, true, "A59, Duisburg", 100);
        jam.delay = 762; jam.km = 4.7;
        BlitzerDe.Cam old = new BlitzerDe.Cam(5, 51.49, 6.76, "7", 30, now - 5L * 24 * 3600_000L, true, "Auf dem Damm, Duisburg", BlitzerDe.G_MOBILE);
        old.confirmedAt = now - 20 * 60_000L;
        for (BlitzerDe.Cam c : new BlitzerDe.Cam[]{mob, fix, clo, jam, old}) {
            System.out.println(BlitzerDe.title(c) + "\n   " + BlitzerDe.details(c) + "\n   card: " + BlitzerDe.shortTime(c));
        }
        String fiveDaysAgo = new java.text.SimpleDateFormat("d.M.", java.util.Locale.ROOT).format(new Date(now - 5L * 24 * 3600_000L));
        DownloadTest.check("mobile trap: name and limit", BlitzerDe.title(mob).equals("Mobiler Blitzer · 30 km/h"));
        DownloadTest.check("mobile trap: reported and confirmed, the street", BlitzerDe.details(mob).contains("gemeldet") && BlitzerDe.details(mob).contains("bestätigt")
                && BlitzerDe.details(mob).contains("Franz-Lenze-Straße"));
        DownloadTest.check("mobile trap: the card says when it was confirmed", BlitzerDe.shortTime(mob).startsWith("bestätigt"));
        DownloadTest.check("fixed camera: its description, no time on the card", BlitzerDe.details(fix).contains("PoliScan") && BlitzerDe.shortTime(fix).isEmpty());
        DownloadTest.check("closure: since when and until when", BlitzerDe.details(clo).contains("gesperrt seit 26.10.2026") && BlitzerDe.details(clo).contains("bis 20.12.2026")
                && BlitzerDe.shortTime(clo).equals("seit 26.10."));
        DownloadTest.check("jam: delay and length", BlitzerDe.title(jam).equals("Stau · +12 Min.") && BlitzerDe.details(jam).contains("4,7 km Stau"));
        DownloadTest.check("an older report: its date", BlitzerDe.details(old).contains("gemeldet " + fiveDaysAgo));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
