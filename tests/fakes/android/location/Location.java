package android.location;
public class Location {
    public double lat, lng; public float speed = 14, bearing = 90; public long nanos = System.nanoTime();
    public Location(String p) {}
    public Location(double lat, double lng) { this.lat = lat; this.lng = lng; }
    public double getLatitude() { return lat; }
    public double getLongitude() { return lng; }
    public boolean hasSpeed() { return true; }
    public float getSpeed() { return speed; }
    public boolean hasBearing() { return true; }
    public float getBearing() { return bearing; }
    public boolean hasBearingAccuracy() { return false; }
    public float accuracy = 8; public String provider = "gps";
    public boolean hasAccuracy() { return true; }
    public float getAccuracy() { return accuracy; }
    public String getProvider() { return provider; }
    public float getBearingAccuracyDegrees() { return 5; }
    public long getElapsedRealtimeNanos() { return nanos; }
    public float distanceTo(Location o) { float[] r = new float[1]; distanceBetween(lat, lng, o.lat, o.lng, r); return r[0]; }
    public float bearingTo(Location o) { return (float) Math.toDegrees(Math.atan2((o.lng - lng) * Math.cos(Math.toRadians(lat)), o.lat - lat)); }
    public static void distanceBetween(double a, double b, double c, double d, float[] r) {
        double k = Math.cos(Math.toRadians((a + c) / 2)) * 111320, dx = (d - b) * k, dy = (c - a) * 110540;
        r[0] = (float) Math.hypot(dx, dy);
        if (r.length > 1) r[1] = (float) Math.toDegrees(Math.atan2(dx, dy));
    }
}
