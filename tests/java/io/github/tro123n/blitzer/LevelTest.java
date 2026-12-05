package io.github.tro123n.blitzer;

import java.util.Arrays;

/** What shows where: map ⊇ card ⊇ warning, the levels following each other, and what the warnings go by. */
public class LevelTest {
    static int failed;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        int all = BlitzerDe.SHOW_ALL, police = 1 << BlitzerDe.G_POLICE, fixed = 1 << BlitzerDe.G_FIXED;
        // The defaults: cameras and police on all three, hazards on the map and in the card, not warned.
        int[] cams = BlitzerDe.levelDefaults(false), hz = BlitzerDe.levelDefaults(true);
        check("defaults: cameras everywhere " + Arrays.toString(cams), cams[0] == all && cams[1] == all && cams[2] == all);
        check("defaults: hazards on the map and in the card, not warned " + Arrays.toString(hz), hz[0] == BlitzerDe.H_ALL && hz[1] == BlitzerDe.H_ALL && hz[2] == 0);
        // Taken off the map: out of the card and the warning too.
        int[] m = BlitzerDe.cascade(cams, 0, all & ~fixed);
        check("fixed cameras off the map: not in the card, not warned " + Arrays.toString(m), (m[1] & fixed) == 0 && (m[2] & fixed) == 0);
        // Warned about: in the card and on the map again.
        m = BlitzerDe.cascade(m, 2, m[2] | fixed);
        check("fixed cameras warned again: in the card and on the map too " + Arrays.toString(m), (m[0] & fixed) != 0 && (m[1] & fixed) != 0 && (m[2] & fixed) != 0);
        // Out of the card: no warning, still on the map.
        m = BlitzerDe.cascade(m, 1, m[1] & ~police);
        check("police out of the card: not warned, still on the map " + Arrays.toString(m), (m[0] & police) != 0 && (m[1] & police) == 0 && (m[2] & police) == 0);
        // A warning without the card cannot be kept.
        int[] n = BlitzerDe.norm(new int[]{fixed, 0, fixed});
        check("norm: a warning outside the card goes " + Arrays.toString(n), n[2] == 0);
        n = BlitzerDe.norm(new int[]{0, fixed, fixed});
        check("norm: card and warning outside the map go " + Arrays.toString(n), n[1] == 0 && n[2] == 0);

        // What the warning flow goes by: a jam in the card only (silent), a camera warned about.
        DownloadTest.set("ON", true);
        DownloadTest.set("HAZARDS", BlitzerDe.H_ALL);
        DownloadTest.set("CARD_HAZARDS", BlitzerDe.H_ALL);
        DownloadTest.set("WARN_HAZARDS", 0);
        DownloadTest.set("SHOW", all);
        DownloadTest.set("CARD_KINDS", all);
        DownloadTest.set("WARN_KINDS", all & ~fixed);
        BlitzerDe.Cam jam = new BlitzerDe.Cam(11, 51.4, 6.7, "20", 0, 0, true, "", 100, "Stauende");
        BlitzerDe.Cam cam = new BlitzerDe.Cam(12, 51.4, 6.7, "1", 50, 0, true, "", BlitzerDe.G_MOBILE, "");
        BlitzerDe.Cam fix = new BlitzerDe.Cam(13, 51.4, 6.7, "6", 50, 0, true, "", BlitzerDe.G_FIXED, "");
        check("a jam: on the map, in the card, not warned", BlitzerDe.shown(jam) && BlitzerDe.carded(jam) && !BlitzerDe.warnable(jam));
        check("a mobile camera: in the card and warned", BlitzerDe.carded(cam) && BlitzerDe.warnable(cam));
        check("a fixed camera set to the card only: in it, not warned", BlitzerDe.carded(fix) && !BlitzerDe.warnable(fix));
        DownloadTest.set("WARN_HAZARDS", 1);   // the tailback end warned, but not in the card: no warning either
        DownloadTest.set("CARD_HAZARDS", BlitzerDe.H_ALL & ~1);
        check("a warning bit without the card: no warning", !BlitzerDe.warnable(jam) && !BlitzerDe.carded(jam));
        // The route you tapped on the directions screen comes first (the card's "this route" and its counts go by it).
        java.lang.reflect.Field primary = Steer.class.getDeclaredField("primary");
        primary.setAccessible(true);
        double[] a = {1, 1, 2, 2}, b = {3, 3, 4, 4}, c = {5, 5, 6, 6};
        primary.set(null, 2);
        java.util.List<double[]> p = Steer.picked(Arrays.asList(a, b, c), new int[]{0, 1, 2});
        check("route 3 tapped: it is first, the others after it", p.get(0) == c && p.get(1) == a && p.get(2) == b);
        primary.set(null, 1);
        p = Steer.picked(Arrays.asList(a, c), new int[]{0, 2});   // trip 1 no driving route: nothing changes
        check("a tapped trip that is no driving route: order unchanged", p.get(0) == a && p.get(1) == c);
        primary.set(null, 0);
        if (failed > 0) {
            System.out.println(failed + " FAILED");
            System.exit(1);
        }
        System.out.println("ALL PASSED");
    }
}
