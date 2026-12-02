package io.github.tro123n.blitzer;

import java.util.Calendar;

/** BlitzerText: when the state traffic centres' messages apply, closure dates, symbols and delays. */
public class TextTest {
    static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(BlitzerText.BERLIN);
        c.clear();
        c.set(y, mo - 1, d, h, mi);
        return c.getTimeInMillis();
    }

    public static void main(String[] args) {
        long[] v = BlitzerText.validity("A42 Baustelle, 1 rechter Fahrstreifen gesperrt, am 02.12.2099 von 07:00 Uhr bis 17:00 Uhr");
        DownloadTest.check("one day, 07:00 to 17:00: from", v[0] == at(2099, 12, 2, 7, 0));
        DownloadTest.check("one day, 07:00 to 17:00: until", v[1] == at(2099, 12, 2, 17, 0));
        DownloadTest.check("not yet on 2 Dec 2099 06:00", !BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 6, 0)));
        DownloadTest.check("shows 30 min ahead (06:40)", BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 6, 40)));
        DownloadTest.check("applies at noon", BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 12, 0)));
        DownloadTest.check("over at 17:30", !BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 17, 30)));

        long[] nightly = BlitzerText.validity("vom 01.12.2099 bis 05.12.2099, jeweils von 20:00 Uhr bis 05:00 Uhr");
        DownloadTest.check("nightly: a window over midnight", nightly[2] == 20 * 60 && nightly[3] == 5 * 60);
        DownloadTest.check("nightly: on at 23:00", BlitzerText.applies(nightly[0], nightly[1], nightly[2], nightly[3], at(2099, 12, 3, 23, 0)));
        DownloadTest.check("nightly: off at noon", !BlitzerText.applies(nightly[0], nightly[1], nightly[2], nightly[3], at(2099, 12, 3, 12, 0)));

        long[] until = BlitzerText.validity("Sperrung bis 15.12.2099 18:00 Uhr");
        DownloadTest.check("until a date and time", until[0] == 0 && until[1] == at(2099, 12, 15, 18, 0));
        long[] none = BlitzerText.validity("Vollgesperrt");
        DownloadTest.check("no dates: always", none[0] == 0 && none[1] == 0 && none[2] == -1 && BlitzerText.applies(none[0], none[1], none[2], none[3], at(2099, 1, 1, 0, 0)));

        DownloadTest.check("closure date, end of day", BlitzerText.date("2099-12-31", true) > BlitzerText.date("2099-12-31", false));
        DownloadTest.check("delay: 762 s is +12 Min. (whole minutes), under a minute nothing", BlitzerText.delay(762, true).equals("+12 Min.") && BlitzerText.delay(40, true).isEmpty());
        // French settings menu: every text translated, only while the settings page is in front, German otherwise.
        DownloadTest.check("French: all settings texts", Fr.size() >= 480 && "Langue".equals(Fr.get("Sprache")));
        boolean german = BlitzerDe.GERMAN;
        BlitzerDe.GERMAN = true;
        Fr.ON = true;
        Fr.front = false;
        DownloadTest.check("French off the settings page: German", BlitzerDe.t("Sprache", "Language").equals("Sprache"));
        Fr.ON = false;
        Fr.front = true;
        DownloadTest.check("French not chosen: German", BlitzerDe.t("Sprache", "Language").equals("Sprache"));
        Fr.front = false;
        BlitzerDe.GERMAN = german;
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
