package io.github.tro123n.blitzer;

import java.net.URLDecoder;
import java.util.Random;

/** Report: the message for Blitzer.de's traffic desk, its links, and the point under a finger (the projection inverted). */
public class ReportTest {
    public static void main(String[] args) throws Exception {
        // The message: what blitzer.de/melden asks for, in German.
        String m = Report.message(0, 48.137154, 11.576124, 50, "nach Osten", " hinter der Brücke ", "Marienplatz 1, 80331 München");
        DownloadTest.check("message: all of it", m.equals("Mobiler Blitzer\n"
                + "Ort: https://maps.google.com/?q=48.13715,11.57612\n"
                + "Bei: Marienplatz 1, 80331 München\n"
                + "Tempolimit: 50 km/h\n"
                + "Fahrtrichtung: nach Osten\n"
                + "Hinweis: hinter der Brücke"));
        String hazard = Report.message(4, 52.5, 13.4, 80, "", "", "");
        DownloadTest.check("message: a hazard says so, no limit: " + hazard.replace('\n', '|'),
                hazard.equals("Gefahrenstelle: Unfall\nOrt: https://maps.google.com/?q=52.50000,13.40000"));
        String police = Report.message(3, 50.1, 8.7, 50, "nach Süden", "", null);
        DownloadTest.check("message: a police check has no limit", !police.contains("Tempolimit") && police.startsWith("Polizeikontrolle\n")
                && police.endsWith("Fahrtrichtung: nach Süden"));
        DownloadTest.check("message: a note stays on one line", Report.message(1, 0, 0, 0, "", "a\nb", "").endsWith("Hinweis: a b"));
        DownloadTest.check("message: south and west keep their signs", Report.mapsLink(-33.865143, -151.2099).equals("https://maps.google.com/?q=-33.86514,-151.20990"));

        // The links: everything but letters, digits and -_.~ percent-encoded (a space %20, never '+').
        DownloadTest.check("encode: space, newline, umlaut, & = ?", Report.encode("a b\nÄ&=?+").equals("a%20b%0A%C3%84%26%3D%3F%2B"));
        String wa = Report.whatsAppLink(m);
        DownloadTest.check("WhatsApp link: the desk's number", wa.startsWith("whatsapp://send?phone=491706000110&text="));
        DownloadTest.check("WhatsApp link: the message comes back whole",
                URLDecoder.decode(wa.substring(wa.indexOf("&text=") + 6), "UTF-8").equals(m));
        String tg = Report.telegramLink(m);
        DownloadTest.check("Telegram link: the desk's chat", tg.startsWith("tg://resolve?domain=blitzer_de&text=")
                && URLDecoder.decode(tg.substring(tg.indexOf("&text=") + 6), "UTF-8").equals(m));

        // Maps' dropped pin, as it writes it: is it still there?
        DownloadTest.check("pin: search bar's 51.466427,6.803058", Report.names("51.466427,6.803058", 51.4664273, 6.8030577, 40));
        DownloadTest.check("pin: sheet's 51,4664273, 6,8030577", Report.names("51,4664273, 6,8030577", 51.46643, 6.80306, 40));
        DownloadTest.check("pin: degrees, minutes, seconds", Report.names("51°27'59.1\"N 6°48'10.9\"E", 51.46642, 6.80303, 40));
        DownloadTest.check("pin: another place is not it", !Report.names("51.476427,6.803058", 51.4664273, 6.8030577, 40));
        DownloadTest.check("pin: words and a plus code are not a place", !Report.names("FR83+H6F Duisburg", 51.4664, 6.8030, 40)
                && !Report.names("In der Nähe von Obermeiderich, Meiderich/Beeck, Duisburg", 51.4664, 6.8030, 40));
        DownloadTest.check("pin: south and west", Report.placesIn("-33.865143, -151.209900").size() == 1
                && Math.abs(Report.placesIn("-33.865143, -151.209900").get(0)[1] + 151.2099) < 1e-6);

        // The direction of travel.
        DownloadTest.check("compass: north", Report.compass(0).equals("nach Norden") && Report.compass(359).equals("nach Norden"));
        DownloadTest.check("compass: north-east at 44", Report.compass(44).equals("nach Nordosten"));
        DownloadTest.check("compass: west at -90", Report.compass(-90).equals("nach Westen"));
        DownloadTest.check("compass: south-west at 225", Report.compass(225).equals("nach Südwesten"));

        // The point under a finger: a made-up camera (Mercator, turned, tilted), inverted from the view's middle.
        Random rnd = new Random(7);
        int worst = 0, cases = 0;
        double worstPx = 0;
        for (double zoom : new double[]{8, 13, 16.5, 20}) {
            for (double bearing : new double[]{0, 37, 180, 301}) {
                for (double tilt : new double[]{0, 0.9}) {
                    double cLat = 48.137, cLng = 11.575;
                    Report.Projector p = camera(cLat, cLng, zoom, bearing, tilt, 1080, 2000);
                    double degPerPx = 360 / (256 * Math.pow(2, zoom));
                    double h = Math.max(1e-7, Math.min(1e-3, 2000 * degPerPx * 0.7 / 2000));
                    for (int i = 0; i < 40; i++) {
                        double lat = cLat + (rnd.nextDouble() - 0.5) * 1400 * degPerPx * 0.7;
                        double lng = cLng + (rnd.nextDouble() - 0.5) * 1000 * degPerPx;
                        double[] t = new double[2];
                        if (!p.at(lat, lng, t) || t[0] < 0 || t[0] > 1080 || t[1] < 0 || t[1] > 2000) continue;
                        cases++;
                        double[] r = Report.invert(p, t[0], t[1], cLat, cLng, h);
                        double[] back = new double[2];
                        if (r == null || !p.at(r[0], r[1], back)) {
                            worst++;
                            continue;
                        }
                        double px = Math.hypot(back[0] - t[0], back[1] - t[1]);
                        worstPx = Math.max(worstPx, px);
                        if (px > 0.5 || Math.abs(r[0] - lat) > 2 * degPerPx || Math.abs(r[1] - lng) > 2 * degPerPx) worst++;
                    }
                }
            }
        }
        DownloadTest.check("point under the finger: " + cases + " points, " + worst + " off, worst " + String.format("%.3f", worstPx) + " px",
                cases > 500 && worst == 0);
        Report.Projector tilted = camera(48.137, 11.575, 16, 0, 0.9, 1080, 2000);
        DownloadTest.check("point under the finger: above the horizon, none (and no hang)",
                Report.invert(tilted, 540, -40_000, 48.137, 11.575, 1e-5) == null);

        // A spot on the motorway: its number, the street beside it without a house number.
        String mw = Report.describe("Wolframstraße 36, 47167 Duisburg", new String[]{"motorway", "A 59", ""});
        DownloadTest.check("motorway named: " + mw, mw.equals("A 59, Höhe Wolframstraße, 47167 Duisburg"));
        String town = Report.describe("Hauptstraße 5, 47167 Duisburg", new String[]{"residential", "", "Hauptstraße"});
        DownloadTest.check("a town street: the address as it was: " + town, town.equals("Hauptstraße 5, 47167 Duisburg"));
        DownloadTest.check("no road known: the address", Report.describe("X 1, Y", null).equals("X 1, Y"));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }

    /**
     * A map camera at [cLat], [cLng]: Web Mercator at [zoom], turned by [bearing], tilted ([tilt]: farther up is
     * smaller, as in Maps' navigation view), on a [w] x [h] surface with its target low in the middle.
     */
    static Report.Projector camera(double cLat, double cLng, double zoom, double bearing, double tilt, int w, int h) {
        double scale = 256 * Math.pow(2, zoom);
        double cx = mx(cLng) * scale, cy = my(cLat) * scale;
        double br = Math.toRadians(bearing), cos = Math.cos(br), sin = Math.sin(br);
        return (lat, lng, out) -> {
            double dx = mx(lng) * scale - cx, dy = my(lat) * scale - cy;
            double rx = dx * cos - dy * sin, ry = dx * sin + dy * cos;
            double depth = 1 - ry * tilt / h;
            if (depth <= 0.2) return false;
            out[0] = w / 2.0 + rx / depth;
            out[1] = h * 0.6 + ry / depth;
            return true;
        };
    }

    static double mx(double lng) {
        return (lng + 180) / 360;
    }

    static double my(double lat) {
        double s = Math.sin(Math.toRadians(lat));
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }
}
