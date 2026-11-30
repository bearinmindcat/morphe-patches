package io.github.tro123n.blitzer;

import java.util.List;

/** A camera or hazard spot: where, what kind, and a speed limit ("50") when one is known. */
final class Camera {
    /** Fixed kinds (as in OpenStreetMap's tags) and Blitzer.de's own: a reported mobile trap, a trailer, a police check. */
    static final int SPEED = 0, RED_LIGHT = 1, AVERAGE = 2, STOP = 3, PLATE = 4;
    static final int MOBILE = 5, SEMI = 6, CHECK = 7;

    final long id;
    final double lat, lng;
    final int kind;
    /** A speed camera's limit ("50"); may be empty. */
    final String limit;

    Camera(long id, double lat, double lng, int kind, String limit) {
        this.id = id;
        this.lat = lat;
        this.lng = lng;
        this.kind = kind;
        this.limit = limit;
    }

    /** No other source's cameras along a route: Blitzer.de's are the only ones here. */
    static List<Camera> none(double[] route) {
        return null;
    }
}
