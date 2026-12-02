package io.github.tro123n.blitzer;

/**
 * The card's and the guard's own reckoning, without Android: the vibration patterns, a section control's speed to keep,
 * a report's guess from how you drove, which way a camera measures, how sure a report is, how long the way there is.
 */
public class CardTest {
    public static void main(String[] args) {
        android.util.Log.QUIET = true;

        // The guard's patterns: long enough to be felt, the near one shorter, strengths 0..255, on/off for plain motors.
        for (int p = 0; p < 3; p++) {
            Pocket.Wave full = Pocket.wave(p, false), near = Pocket.wave(p, true);
            long[] t = full.timings();
            int[] a = full.amplitudes();
            boolean strengths = t.length == a.length && t.length > 4;
            for (int x : a) strengths &= x >= 0 && x <= 255;
            for (long x : t) strengths &= x > 0;
            DownloadTest.check("pattern " + p + ": " + full.total() + " ms, near " + near.total() + " ms, " + t.length + " pieces",
                    strengths && full.total() >= 1500 && full.total() <= 4000 && near.total() < full.total() && near.total() >= 600);
            long[] onOff = full.onOff();
            long sum = 0;
            for (long x : onOff) sum += x;
            boolean alternating = onOff.length >= 5 && onOff[0] < 200;   // a rhythm, starting at once (or nearly)
            DownloadTest.check("pattern " + p + " for a plain motor: " + onOff.length + " parts, " + sum + " ms", alternating && sum == full.total());
        }
        int[] knock = Pocket.wave(0, false).amplitudes();
        DownloadTest.check("pattern 0 starts with a hard knock", knock[0] == 255 && knock[1] == 0);

        // Section control: 5 km done in 200 s (90 km/h), 5 km to go, limit 80 -> the rest at most 72 km/h.
        double most = BlitzerWarn.required(80, 5000, 5000, 200);
        DownloadTest.check("section: rest at most " + most, Math.abs(most - 72) < 0.01);
        DownloadTest.check("section: much too fast so far, only a crawl would help", BlitzerWarn.required(80, 9000, 1000, 250) == -1);
        DownloadTest.check("section: slow enough so far, any speed", BlitzerWarn.required(80, 5000, 1000, 300) == 0);
        DownloadTest.check("section: lines", BlitzerWarn.requiredLine(72.9).equals("Rest max. 72 km/h")
                && BlitzerWarn.requiredLine(-1).equals("Ø bleibt wohl über dem Limit") && BlitzerWarn.requiredLine(400).isEmpty()
                && BlitzerWarn.requiredLine(0).isEmpty());

        // A report's guess: braking hard, standing after a fast drive, or nothing.
        float[][] braking = {{-20, 100}, {-15, 98}, {-10, 95}, {-6, 70}, {-3, 40}, {-1, 22}, {0, 18}};
        Object[] g = BlitzerWarn.guess(braking);
        DownloadTest.check("guess: hard braking -> tailback end", g != null && (Integer) g[0] == 5);
        float[][] standing = {{-80, 120}, {-60, 118}, {-40, 60}, {-20, 10}, {-5, 2}, {0, 0}};
        g = BlitzerWarn.guess(standing);
        DownloadTest.check("guess: standing after a fast drive -> tailback end", g != null && (Integer) g[0] == 5);
        float[][] cruising = {{-30, 50}, {-20, 52}, {-10, 49}, {0, 51}};
        DownloadTest.check("guess: cruising -> nothing", BlitzerWarn.guess(cruising) == null);
        float[][] gently = {{-60, 60}, {-40, 50}, {-20, 40}, {0, 25}};
        DownloadTest.check("guess: slowing down gently -> nothing", BlitzerWarn.guess(gently) == null);

        // Which way a camera measures, from Blitzer.de's description.
        DownloadTest.check("direction: Fahrtrichtung Köln", BlitzerText.direction("Fahrtrichtung Köln, rechts").equals("Richtung Köln"));
        DownloadTest.check("direction: Frankfurt am Main", BlitzerText.direction("Richtung Frankfurt am Main vor der Ampel").equals("Richtung Frankfurt am Main"));
        DownloadTest.check("direction: stadteinwärts", BlitzerText.direction("Starenkasten stadteinwärts").equals("stadteinwärts"));
        DownloadTest.check("direction: beide Richtungen", BlitzerText.direction("misst in beide Richtungen").equals("beide Richtungen"));
        DownloadTest.check("direction: none", BlitzerText.direction("Säule am Straßenrand").isEmpty() && BlitzerText.direction(null).isEmpty());

        // How sure a report is.
        long now = System.currentTimeMillis();
        BlitzerDe.Cam fresh = new BlitzerDe.Cam(1, 51, 7, "0", 50, now - 10 * 60_000L, false, "", BlitzerDe.G_MOBILE);
        BlitzerDe.Cam confirmed = new BlitzerDe.Cam(2, 51, 7, "0", 50, now - 50 * 60_000L, true, "", BlitzerDe.G_MOBILE);
        confirmed.confirmedAt = now - 5 * 60_000L;
        confirmed.confirmations = 3;
        BlitzerDe.Cam old = new BlitzerDe.Cam(3, 51, 7, "0", 50, now - 3 * 3600_000L, false, "", BlitzerDe.G_MOBILE);
        BlitzerDe.Cam fixed = new BlitzerDe.Cam(4, 51, 7, "107", 50, 0, true, "", BlitzerDe.G_FIXED);
        DownloadTest.check("trust: reported 10 min ago -> likely", BlitzerDe.trust(fresh, now) == 2);
        DownloadTest.check("trust: confirmed 5 min ago, 3 times -> sure", BlitzerDe.trust(confirmed, now) == 3);
        DownloadTest.check("trust: 3 hours old, never confirmed -> unsure", BlitzerDe.trust(old, now) == 1);
        DownloadTest.check("trust: a fixed camera -> not the question", BlitzerDe.trust(fixed, now) == 0);

        // How long the way there is: 60 km/h for 20 km, 90 after that.
        long t20 = BlitzerDe.etaMs(20_000), t50 = BlitzerDe.etaMs(50_000);
        DownloadTest.check("way there: 20 km " + t20 / 1000 + " s, 50 km " + t50 / 1000 + " s",
                Math.abs(t20 / 1000 - 1198) <= 1 && Math.abs(t50 / 1000 - 2398) <= 1 && BlitzerDe.etaMs(-5) == 0);

        // The minute of the day in Berlin, without a Calendar each time: the same as a Calendar's, summer time and its
        // switches included (every 7 minutes for two years, and each minute around the switches of 2026).
        java.util.Calendar cal = java.util.Calendar.getInstance(BlitzerText.BERLIN, java.util.Locale.ROOT);
        int wrong = 0, tried = 0;
        long start = BlitzerText.date("2025-01-01", false), stop = BlitzerText.date("2027-01-01", false);
        java.util.List<Long> instants = new java.util.ArrayList<>();
        for (long t = start; t < stop; t += 7 * 60_000L + 13_000L) instants.add(t);
        for (String day : new String[]{"2026-03-29", "2026-10-25"}) {
            long d = BlitzerText.date(day, false);
            for (long t = d - 3600_000L; t < d + 5 * 3600_000L; t += 60_000L) instants.add(t);
        }
        instants.add(-90_061_000L);   // before 1970: down, not towards 0
        for (long t : instants) {
            cal.setTimeInMillis(t);
            int want = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE);
            tried++;
            if (BlitzerText.minuteOfDay(t) != want) wrong++;
        }
        DownloadTest.check("minute of the day: as the Calendar says, " + tried + " times, " + wrong + " off", wrong == 0 && tried > 100_000);
        // Applies at night only (20:00 to 05:00), Berlin time: at 23:30 yes, at 12:00 no, at 19:45 yes (half an hour ahead).
        long day0 = BlitzerText.date("2026-07-15", false);
        long night = BlitzerText.date("2026-07-15", false) + (23 * 60 + 30) * 60_000L, noon = day0 + 12 * 3600_000L, early = day0 + (19 * 60 + 45) * 60_000L;
        DownloadTest.check("at night only: 23:30 yes, 12:00 no, 19:45 yes (ahead)",
                BlitzerText.applies(0, 0, 20 * 60, 5 * 60, night) && !BlitzerText.applies(0, 0, 20 * 60, 5 * 60, noon)
                        && BlitzerText.applies(0, 0, 20 * 60, 5 * 60, early));

        // Frame rate: bearinmind's patches not in a test, nothing measured, then a second's measurement told as it came
        // (not navigating: kept out of the last drive's numbers).
        DownloadTest.check("frame rate: bearinmind missing, nothing measured yet",
                FrameRate.bearinmind() == FrameRate.BEARINMIND_MISSING && FrameRate.compact().equals("?/?") && FrameRate.lastDrive() == null);
        FrameRate.measured(31.4f, 120f);
        DownloadTest.check("frame rate: 31/120 told, not kept as a drive", FrameRate.compact().equals("31/120") && FrameRate.lastDrive() == null
                && FrameRate.limitText(FrameRate.LIMIT_NONE) == null && FrameRate.limitText(FrameRate.LIMIT_SAVER).contains("10"));
        FrameRate.neutral(null);

        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
