package org.ungoogled.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Current city / county / state during navigation (issue #272): a small label near the
 * speedometer, stacked above it the same way the nav zoom tiles are. Reverse-geocoded from
 * the live GPS fix with Android's own {@link Geocoder} -- the same on-device lookup Maps'
 * own code already calls elsewhere (a rail-crossing check, unrelated to this feature) -- so
 * no server of ours is involved, only whatever already answers Geocoder on this install:
 * Google Play services' geocoder on a real-GMS build, nothing on microG (the label then
 * simply never appears; {@link Geocoder#isPresent()} is checked on every attempt).
 *
 * Off until turned on in Customization, because it keeps GPS listening (only while
 * navigating) and makes a lookup whenever the fix has moved far enough or enough time has
 * passed -- never on every GPS update.
 */
public final class Locality {
    private Locality() {}

    public static final String KEY_ON = "nav_locality";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService GEOCODE = Executors.newSingleThreadExecutor();

    /** Re-geocode only after moving this far, or after this long -- a parked phone must not ask every second. */
    private static final float MOVE_METERS = 300f;
    private static final long MIN_INTERVAL_MS = 15_000L;

    private static boolean navigating, listening;
    private static volatile boolean geocoding;
    private static volatile Location lastGeocodeFix;
    private static long lastGeocodeAt;
    /** Current text, or null while none is known yet (view stays detached). */
    private static volatile String label;
    /** The county/sub-admin line under it, or null when there is none worth showing. */
    private static volatile String subLine;

    static android.view.View view;

    // ---- settings ------------------------------------------------------------------------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return Shapes.localityPatched() && prefs(c).getBoolean(KEY_ON, false);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ON, on).commit();
        MAIN.post(() -> {
            listen();
            if (!on) { label = null; subLine = null; detach(); }
        });
    }

    // ---- navigation hook -------------------------------------------------------------------

    /** From the navigation camera hook: about once a second while guidance runs, false when it ends. */
    static void navigating(boolean on) {
        if (navigating == on) return;
        MAIN.post(() -> {
            navigating = on;
            if (!on) { label = null; subLine = null; lastGeocodeFix = null; detach(); }
            listen();
        });
    }

    /** From the one navigation ticker, while the nav screen is up (decor != null) or not. Main thread. */
    static void navTick(android.view.ViewGroup decor, boolean navUp) {
        if (decor == null || !navUp || !navigating) { detach(); return; }
        Context ctx = decor.getContext();
        if (ctx == null || !enabled(ctx)) { detach(); return; }
        attach(decor);
    }

    // ---- location --------------------------------------------------------------------------

    private static final LocationListener GPS = new LocationListener() {
        @Override public void onLocationChanged(Location l) { located(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    /** GPS on while navigating and switched on; off otherwise. Main thread. */
    private static void listen() {
        Context c = Shapes.appContext();
        if (c == null) return;
        boolean want = navigating && enabled(c);
        if (want == listening) return;
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            if (want) {
                if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        != PackageManager.PERMISSION_GRANTED) return;
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 50f, GPS, Looper.getMainLooper());
                listening = true;
                Location known = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (known != null) located(known);
            } else {
                lm.removeUpdates(GPS);
                listening = false;
            }
        } catch (Throwable t) {
            android.util.Log.w("UA", "current locality: location", t);
        }
    }

    private static void located(Location l) {
        long now = android.os.SystemClock.elapsedRealtime();
        Location prev = lastGeocodeFix;
        boolean moved = prev == null || prev.distanceTo(l) >= MOVE_METERS;
        boolean due = now - lastGeocodeAt >= MIN_INTERVAL_MS;
        if (geocoding || (!moved && !due)) return;
        geocoding = true;
        lastGeocodeAt = now;
        lastGeocodeFix = l;
        double lat = l.getLatitude(), lon = l.getLongitude();
        GEOCODE.execute(() -> geocode(lat, lon));
    }

    /** Background thread: Geocoder.getFromLocation() is a blocking (network) call. */
    private static void geocode(double lat, double lon) {
        try {
            Context c = Shapes.appContext();
            if (c == null || !Geocoder.isPresent()) return;
            List<Address> found = new Geocoder(c, Locale.getDefault()).getFromLocation(lat, lon, 1);
            if (found == null || found.isEmpty()) return;
            Address a = found.get(0);
            String text = format(a);
            if (text == null || text.equals(label)) return;
            label = text;
            subLine = subLine(a);
            MAIN.post(Locality::refreshView);
        } catch (Throwable t) {
            android.util.Log.w("UA", "current locality: geocode", t);
        } finally {
            geocoding = false;
        }
    }

    /** "Dallas, TX" -- locality + admin area, falling back to whatever is present. */
    private static String format(Address a) {
        String locality = a.getLocality();
        String admin = a.getAdminArea();
        StringBuilder b = new StringBuilder();
        if (locality != null) b.append(locality);
        if (admin != null) {
            if (b.length() > 0) b.append(", ");
            b.append(admin);
        }
        if (b.length() == 0 && a.getCountryName() != null) b.append(a.getCountryName());
        return b.length() == 0 ? null : b.toString();
    }

    /** "Dallas County" -- shown only when it is not just the locality's own name again. */
    private static String subLine(Address a) {
        String county = a.getSubAdminArea();
        String locality = a.getLocality();
        if (county == null || county.equalsIgnoreCase(locality)) return null;
        return county;
    }

    // ---- view: attached above the speed badge, the same anchor the nav zoom tiles use ------

    private static void refreshView() {
        android.view.View v = view;
        if (!(v instanceof android.widget.LinearLayout) || !"locality".equals(v.getTag())) return;
        android.widget.LinearLayout box = (android.widget.LinearLayout) v;
        ((android.widget.TextView) box.getChildAt(0)).setText(label);
        if (box.getChildCount() > 1) {
            android.widget.TextView s = (android.widget.TextView) box.getChildAt(1);
            String sl = subLine;
            if (sl != null) { s.setText(sl); s.setVisibility(android.view.View.VISIBLE); }
            else s.setVisibility(android.view.View.GONE);
        }
    }

    private static android.widget.LinearLayout buildBox(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        boolean dark = Shapes.navDarkScheme();
        int textColour = dark ? 0xFFFFFFFF : 0xFF1F1F1F;
        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setTag("locality");
        int padH = Math.round(14f * d), padV = Math.round(8f * d);
        box.setPadding(padH, padV, padH, padV);

        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        // Same surface colour the nav zoom tiles use for this scheme, so the two look like
        // one family of controls rather than two different patches bolted on.
        int colour = dark ? (Shapes.BLACK ? 0xFF000000 : 0xFF202124) : 0xFFFFFFFF;
        bg.setColor(colour);
        bg.setCornerRadius(Shapes.RECT ? 8f * d : 18f * d);
        box.setBackground(bg);
        box.setElevation(6f * d);

        android.widget.TextView title = new android.widget.TextView(ctx);
        title.setTextColor(textColour);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        box.addView(title);

        android.widget.TextView sub = new android.widget.TextView(ctx);
        sub.setTextColor((textColour & 0x00FFFFFF) | 0xB0000000);   // same colour, ~70% alpha
        sub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
        sub.setSingleLine(true);
        sub.setVisibility(android.view.View.GONE);
        box.addView(sub);

        box.setContentDescription("Current location");
        return box;
    }

    private static void attach(android.view.ViewGroup decor) {
        if (view != null && view.getParent() == decor) { reposition(decor); return; }
        if (view != null) detach();
        android.view.View badgeLabel = Shapes.findSpeedBadge(decor);
        if (badgeLabel == null) return;   // retried every tick
        android.view.View card = Shapes.badgeCard(badgeLabel, decor);
        Context ctx = decor.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        int gap = Math.round(12f * d);
        android.widget.LinearLayout box = buildBox(ctx);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.START;
        lp.leftMargin = Math.round(16f * d);
        lp.bottomMargin = computeBottom(decor, card, gap);
        decor.addView(box, lp);
        view = box;
        refreshView();
    }

    /** Once laid out, follow the badge (and, in portrait, the nav zoom tiles above it) if it moved. */
    private static void reposition(android.view.ViewGroup decor) {
        try {
            android.view.View badgeLabel = Shapes.findSpeedBadge(decor);
            if (badgeLabel == null || decor.getHeight() <= 0) return;
            android.view.View card = Shapes.badgeCard(badgeLabel, decor);
            float d = decor.getResources().getDisplayMetrics().density;
            int gap = Math.round(12f * d);
            int bottom = computeBottom(decor, card, gap);
            android.view.ViewGroup.LayoutParams lp0 = view.getLayoutParams();
            if (!(lp0 instanceof android.widget.FrameLayout.LayoutParams)) return;
            android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) lp0;
            if (Math.abs(lp.bottomMargin - bottom) <= 2) return;
            lp.bottomMargin = bottom;
            view.setLayoutParams(lp);
        } catch (Throwable t) { }
    }

    /** Sits `gap` above whatever already occupies that corner: the nav zoom tiles' column in
     *  portrait (they move beside Maps' own buttons in landscape, so the badge governs there
     *  too), or the speed badge itself when there are no tiles. */
    private static int computeBottom(android.view.ViewGroup decor, android.view.View card, int gap) {
        boolean landscape = decor.getWidth() > decor.getHeight();
        android.view.View tiles = Shapes.navTiles;
        android.view.View anchor = (!landscape && tiles != null && tiles.getParent() == decor) ? tiles : card;
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        int top = at[1] - Shapes.decorTop(decor);
        return Math.max(0, decor.getHeight() - top + gap);
    }

    static void detach() {
        android.view.View v = view;
        view = null;
        if (v == null) return;
        try {
            android.view.ViewParent p = v.getParent();
            if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(v);
        } catch (Throwable t) { }
    }
}
