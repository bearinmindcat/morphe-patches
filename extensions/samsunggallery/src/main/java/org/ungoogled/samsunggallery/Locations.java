package org.ungoogled.samsunggallery;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.location.Address;
import android.location.Geocoder;
import android.os.Process;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Samsung's "location" table (Menu > Location, the search screen's Location category): Gallery's own query joins
 * the files table to a table of that name by exact (latitude, longitude, locale), reading the locality name One
 * UI's own reverse-geocoding wrote there (SecLocationView.getFilesJoinCondition / groupByLocality) -- a table only
 * Samsung's media provider carries, so off One UI the join always found nothing and the screen stayed "No
 * locations" even once a photo's real coordinates are read (see MediaMirror -- issue #270). Geocoded here instead,
 * once per distinct place (kept in the saved database, by locale, so it outlives a copy made again) through
 * Android's own Geocoder, the same one Gallery's own AddressHelper already calls for a photo's address text.
 */
final class Locations {
    private static final String TAG = "UA";
    /** Unread places geocoded at once (the newest); the rest are read in the background, same shape as ExifOrientation. */
    private static final int AT_ONCE = 8;
    private static final int CHUNK = 40;
    /** About 50 m: a second lookup this close to an already-geocoded place reuses its answer instead of a fresh one. */
    private static final double NEAR = 0.0005;
    private static final AtomicBoolean reading = new AtomicBoolean();

    private Locations() {
    }

    static void createTable(SQLiteDatabase d, String schema) {
        d.execSQL("CREATE TABLE IF NOT EXISTS " + schema + ".location (latitude NUMERIC, longitude NUMERIC, "
                + "locale TEXT, locality TEXT, PRIMARY KEY (latitude, longitude, locale))");
        // Gallery's own query (caught live, issue #270) reads all four address levels and coalesces them itself
        // (coalesce(L.locality, L.sub_admin_area, L.admin_area, L.country_name)); a kept table from before this
        // only had "locality" gets the rest added so it is not made again just for this.
        java.util.Set<String> have = new java.util.HashSet<>();
        try (Cursor c = d.rawQuery("PRAGMA " + schema + ".table_info(location)", null)) {
            while (c.moveToNext()) have.add(c.getString(1));
        }
        for (String column : new String[]{"sub_admin_area", "admin_area", "country_name"}) {
            if (!have.contains(column)) d.execSQL("ALTER TABLE " + schema + ".location ADD COLUMN " + column + " TEXT");
        }
        // Unqualified, as Gallery's own join names it (SecLocationView.setDefaultTable: "location" AS L); TEMP so it
        // is remade from the real columns above on every open, not left stale from an older layout. Both drops are
        // schema-qualified to temp/main: unqualified, with "saved" already attached above, SQLite resolves a bare
        // "location" to the real saved.location table (no temp or main entry yet shadows it) and refuses to drop
        // it as a view -- dropping that one would lose every place already geocoded. main.location is a copy kept
        // from before this feature existed, whose join had already healed a generic empty TABLE of that name (its
        // join failed "no such table: location" before Locations.createTable ever ran).
        d.execSQL("DROP VIEW IF EXISTS temp.location");
        d.execSQL("DROP TABLE IF EXISTS main.location");
        d.execSQL("CREATE TEMP VIEW location AS SELECT * FROM " + schema + ".location");
    }

    /**
     * Geocodes the newest coordinates not yet looked up, then the rest of the library in the background (Gallery's
     * query does not wait for it); runs inside the copy's sync, right after ExifOrientation.fill. One row per exact
     * coordinate (not rounded): Gallery's own join matches files.latitude/longitude against this table exactly
     * (SecLocationView.getFilesJoinCondition), so a bucketed key would never match a photo's real position.
     */
    static void fill(MediaMirror mirror, SQLiteDatabase d, String schema) {
        Geocoder geocoder = geocoder(mirror);
        if (geocoder == null) return;
        String locale = Locale.getDefault().toString();
        List<double[]> unread = new ArrayList<>();
        try (Cursor c = d.rawQuery("SELECT latitude, longitude, MAX(datetime) FROM files WHERE latitude IS NOT NULL "
                + "AND longitude IS NOT NULL AND (latitude != 0 OR longitude != 0) AND NOT EXISTS (SELECT 1 FROM "
                + schema + ".location l WHERE l.latitude = files.latitude AND l.longitude = files.longitude AND "
                + "l.locale = ?) GROUP BY latitude, longitude ORDER BY 3 DESC", new String[]{locale})) {
            while (c.moveToNext()) unread.add(new double[]{c.getDouble(0), c.getDouble(1)});
        } catch (RuntimeException e) {
            Log.w(TAG, "mirror: places not listed: " + e);
            return;
        }
        if (unread.isEmpty()) return;
        List<double[]> now = unread.subList(0, Math.min(AT_ONCE, unread.size()));
        for (double[] place : now) geocode(geocoder, d, schema, locale, place);
        if (unread.size() <= now.size() || !reading.compareAndSet(false, true)) return;
        List<double[]> later = new ArrayList<>(unread.subList(now.size(), unread.size()));
        Thread t = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            long started = System.currentTimeMillis();
            try {
                for (int i = 0; i < later.size(); i += CHUNK) {
                    List<double[]> chunk = later.subList(i, Math.min(later.size(), i + CHUNK));
                    synchronized (mirror) {
                        for (double[] place : chunk) geocode(geocoder, mirror.database(), schema, locale, place);
                    }
                }
            } finally {
                reading.set(false);
            }
            Log.i(TAG, "mirror: " + later.size() + " places geocoded in " + (System.currentTimeMillis() - started) + " ms");
        }, "UA-geocode");
        t.start();
    }

    /**
     * One place: all four address levels kept (even as all null), so an unresolvable spot is not retried every
     * sync -- Gallery's own query coalesces locality, then sub-admin area, then admin area, then country name. A
     * place already answered for close by (about 50 m, the same building or block) reuses that answer instead of
     * asking again -- photos from one visit rarely share the exact GPS fix.
     */
    private static void geocode(Geocoder geocoder, SQLiteDatabase d, String schema, String locale, double[] place) {
        String[] args = {locale, String.valueOf(place[0] - NEAR), String.valueOf(place[0] + NEAR),
                String.valueOf(place[1] - NEAR), String.valueOf(place[1] + NEAR)};
        try (Cursor near = d.rawQuery("SELECT locality, sub_admin_area, admin_area, country_name FROM " + schema
                + ".location WHERE locale = ? AND latitude BETWEEN ? AND ? AND longitude BETWEEN ? AND ? LIMIT 1", args)) {
            if (near.moveToFirst()) {
                keep(d, schema, locale, place, near.getString(0), near.getString(1), near.getString(2), near.getString(3));
                return;
            }
        } catch (RuntimeException e) {
            // Falls through to a fresh lookup.
        }
        String locality = null, subAdminArea = null, adminArea = null, countryName = null;
        try {
            List<Address> found = geocoder.getFromLocation(place[0], place[1], 1);
            if (found != null && !found.isEmpty()) {
                Address address = found.get(0);
                locality = address.getLocality();
                subAdminArea = address.getSubAdminArea();
                adminArea = address.getAdminArea();
                countryName = address.getCountryName();
            }
        } catch (IOException | RuntimeException e) {
            // No backend right now (offline, quota, ...): leave it unread, tried again next sync.
            Log.w(TAG, "mirror: place not geocoded: " + e);
            return;
        }
        keep(d, schema, locale, place, locality, subAdminArea, adminArea, countryName);
    }

    private static void keep(SQLiteDatabase d, String schema, String locale, double[] place, String locality,
            String subAdminArea, String adminArea, String countryName) {
        d.execSQL("INSERT OR REPLACE INTO " + schema + ".location (latitude, longitude, locale, locality, "
                + "sub_admin_area, admin_area, country_name) VALUES (?, ?, ?, ?, ?, ?, ?)",
                new Object[]{place[0], place[1], locale, locality, subAdminArea, adminArea, countryName});
    }

    private static Geocoder geocoder(MediaMirror mirror) {
        if (!Geocoder.isPresent()) return null;
        Context c = mirror.getContext();
        return c == null ? null : new Geocoder(c, Locale.getDefault());
    }
}
