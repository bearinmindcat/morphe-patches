package io.github.tro123n.blitzer;

import java.io.StringReader;

/** OpenStreetMap's speed limits (the sign) and the direction of its fixed cameras (the direction filter). */
public class SpeedTest {
    static int failed;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        check("maxspeed 50", Roads.speed("50") == 50);
        check("maxspeed 30 mph", Roads.speed("30 mph") == 48);
        check("maxspeed DE:urban", Roads.speed("DE:urban") == 50);
        check("maxspeed DE:rural", Roads.speed("DE:rural") == 100);
        check("maxspeed none", Roads.speed("none") == Roads.UNLIMITED);
        check("maxspeed DE:motorway: no limit", Roads.speed("DE:motorway") == Roads.UNLIMITED);
        check("maxspeed signals: unknown", Roads.speed("signals") == 0);
        check("maxspeed 80;60: the lower", Roads.speed("80;60") == 60);
        check("maxspeed DE:living_street: not shown", Roads.speed("DE:living_street") == 0);
        check("maxspeed DE:zone30: 30", Roads.speed("DE:zone30") == 30);
        check("maxspeed DE:zone:20: 20", Roads.speed("DE:zone:20") == 20);
        check("maxspeed PL:rural: 90", Roads.speed("PL:rural") == 90);
        check("maxspeed CZ:rural: 90", Roads.speed("CZ:rural") == 90);
        check("maxspeed BE-VLG:rural: 70", Roads.speed("BE-VLG:rural") == 70);
        check("maxspeed GB:nsl_single: 96", Roads.speed("GB:nsl_single") == 96);
        check("maxspeed GB:urban: 48", Roads.speed("GB:urban") == 48);
        check("maxspeed PL:motorway: 140", Roads.speed("PL:motorway") == 140);
        check("maxspeed AT:motorway: 130", Roads.speed("AT:motorway") == 130);
        check("direction 90", Roads.facing("90") == 90);
        check("direction NE", Roads.facing("NE") == 45);
        check("direction 90;270: none", Double.isNaN(Roads.facing("90;270")));
        check("direction forward: none", Double.isNaN(Roads.facing("forward")));

        // A street running north (two-way, 50; 30 northwards only), a motorway-like road east of it, a camera facing north.
        String json = "{\"elements\":["
                + "{\"type\":\"way\",\"id\":1,\"nodes\":[1,2],\"tags\":{\"highway\":\"secondary\",\"maxspeed\":\"50\",\"maxspeed:forward\":\"30\"}},"
                + "{\"type\":\"way\",\"id\":2,\"nodes\":[3,4],\"tags\":{\"highway\":\"secondary\",\"maxspeed\":\"70\"}},"
                + "{\"type\":\"node\",\"id\":9,\"lat\":50.0050,\"lon\":7.0000,\"tags\":{\"highway\":\"speed_camera\",\"direction\":\"N\"}},"
                + "{\"type\":\"node\",\"id\":1,\"lat\":50.0000,\"lon\":7.0000},"
                + "{\"type\":\"node\",\"id\":2,\"lat\":50.0100,\"lon\":7.0000},"
                + "{\"type\":\"node\",\"id\":3,\"lat\":50.0000,\"lon\":7.0100},"
                + "{\"type\":\"node\",\"id\":4,\"lat\":50.0100,\"lon\":7.0100}]}";
        long key = Roads.key(Roads.MAJOR, 50.005, 7.0);
        Roads.Tile t = Roads.parse(key, new StringReader(json));
        Roads.Graph g = Roads.build(java.util.Collections.singletonList(t));
        check("northwards on way 1: 30", SpeedLimit.match(g, 50.005, 7.0001, 0) == 30);
        check("southwards on way 1: 50", SpeedLimit.match(g, 50.005, 7.0001, 180) == 50);
        check("no heading, limits differ by direction: unknown", SpeedLimit.match(g, 50.005, 7.0001, Double.NaN) == 0);
        check("on way 2: 70", SpeedLimit.match(g, 50.005, 7.0099, 0) == 70);
        check("eastwards across: no road that way", SpeedLimit.match(g, 50.005, 7.0001, 90) == 0);
        check("far from any road: none", SpeedLimit.match(g, 50.005, 7.005, 0) == 0);

        BlitzerDe.Cam cam = new BlitzerDe.Cam(1, 50.0051, 7.0001, "6", 50, 0, true, "", BlitzerDe.G_FIXED);
        check("the camera's direction found", g.cameraFacing(cam.lat, cam.lng, 35) == 0);
        check("driving north: the camera faces away, it measures the other way", Direction.facesAway(g, cam, 5));
        check("driving south: it measures you", !Direction.facesAway(g, cam, 180));
        BlitzerDe.Cam mobile = new BlitzerDe.Cam(2, 50.0051, 7.0001, "1", 50, 0, true, "", BlitzerDe.G_MOBILE);
        check("a mobile camera: OpenStreetMap's direction not used", !Direction.facesAway(g, mobile, 5));
        BlitzerDe.Cam far = new BlitzerDe.Cam(3, 50.0080, 7.0001, "6", 50, 0, true, "", BlitzerDe.G_FIXED);
        check("a fixed camera with none mapped beside it stays", !Direction.facesAway(g, far, 5));
        Direction.OSM_FACING = false;
        check("switched off: stays", !Direction.facesAway(g, cam, 5));
        Direction.OSM_FACING = true;

        check("update: 2.25.0 newer than 2.24.1", Update.compare("2.25.0", "2.24.1") > 0);
        check("update: 2.24.0 not newer than 2.24.0", Update.compare("2.24.0", "2.24.0") == 0);
        check("update: 2.9.0 older than 2.10.0", Update.compare("2.9.0", "2.10.0") < 0);

        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        if (failed > 0) System.exit(1);
    }
}
