package io.github.tro123n.blitzer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Blitzer.de's (and Waze's) pins over Maps' navigation map. While navigating, Maps' map stops drawing personal places
 * -- our pins are Maps' personal places -- once zoomed out past the building outlines: the pins were gone. Here they
 * are drawn over the map instead, at the points Maps' own projection gives (the camera comes with Maps' tile source,
 * Pins.camera), so they stay at every zoom and sit where Maps would put them. Meanwhile Maps gets none of them
 * (Pins.withPins), so no pin shows twice; without navigation nothing changes.
 *
 * The projection runs on a thread of its own, once a frame (Maps' camera answers under a lock of its renderer, which
 * the main thread should not wait for); the main thread only draws the last result, in the overlay of the map's
 * surface's parent: above the map, below Maps' buttons and cards.
 */
final class NavPins {
    private NavPins() {}

    /** At most this many pins are projected a frame (the nearest), and drawn. */
    private static final int MAX_PROJECTED = 700, MAX_DRAWN = 160;
    /** Without a projected frame for this long, Maps draws the pins again. */
    private static final long STALE_MS = 2500;

    // ---- from the patch -------------------------------------------------------------------

    private static volatile WeakReference<Object> camera = new WeakReference<>(null);
    private static volatile boolean running;

    /** From Maps' tile source (any thread, often): the map's camera. */
    static void camera(Object c) {
        if (c == null) return;
        if (camera.get() != c) camera = new WeakReference<>(c);
        if (!running && wanted()) kick();
    }

    // ---- what goes on ---------------------------------------------------------------------

    private static volatile boolean drawing;
    private static volatile long okAt;
    private static volatile String state = "aus";
    private static volatile Frame frame = Frame.EMPTY;

    /** Whether the pins should be drawn over the map: navigating, with Blitzer.de's or Waze's pins on the map. */
    static boolean wanted() {
        return BlitzerDe.ON && BlitzerDe.NAV_PINS && (BlitzerDe.MAP || WazeAlerts.MAP) && Gps.navigatingNow();
    }

    /** Whether the pins are drawn over the map now (Maps then gets none of them). */
    static boolean drawing() {
        return drawing;
    }

    /** For the recording. */
    static String state() {
        return state;
    }

    // ---- the thread -----------------------------------------------------------------------

    private static Handler worker;
    private static Choreographer choreographer;
    private static boolean queued;   // worker thread only

    private static synchronized void ensureThread() {
        if (worker != null) return;
        HandlerThread t = new HandlerThread("blitzer-navpins");
        t.setDaemon(true);
        t.start();
        worker = new Handler(t.getLooper());
        worker.post(() -> choreographer = Choreographer.getInstance());
    }

    /** Something changed (navigation, a setting, Maps came to the front): look again. Any thread. */
    static void kick() {
        try {
            ensureThread();
            worker.post(NavPins::schedule);
        } catch (Throwable t) {
            BlitzerDe.log("navpins: " + t);
        }
    }

    private static final Choreographer.FrameCallback FRAME = time -> tick();
    private static final Runnable LATER = NavPins::tick;

    /** Worker thread: the next frame. */
    private static void schedule() {
        if (queued) return;
        queued = true;
        running = true;
        if (choreographer != null) choreographer.postFrameCallback(FRAME);
        else worker.post(LATER);
    }

    private static long hostAskedAt, candidatesAt, failedAt;

    /** Worker thread, once a frame while navigating (twice a second while Maps is not on the screen). */
    private static void tick() {
        queued = false;
        long now = SystemClock.uptimeMillis();
        boolean want = false;
        try {
            want = wanted() && now - failedAt > 10_000;
            if (want) {
                if (now - hostAskedAt > 1000) {
                    hostAskedAt = now;
                    BlitzerDe.MAIN.post(NavPins::ensureHost);
                }
                if (now - candidatesAt > 1000 || candidates.isEmpty() && now - candidatesAt > 250) {
                    candidatesAt = now;
                    candidates = candidates();
                }
                if (hostShown && project()) okAt = now;
            } else {
                state = !BlitzerDe.NAV_PINS ? "aus (Einstellung)" : Gps.navigatingNow() ? "aus" : "aus (keine Navigation)";
            }
        } catch (Throwable t) {
            failedAt = now;
            state = "Fehler: " + t;
            BlitzerDe.log("navpins: " + t);
        }
        if (!want && frame.n > 0) {
            frame = Frame.EMPTY;
            invalidateHost();
        }
        boolean draw = want && now - okAt < STALE_MS;
        if (draw != drawing) {
            drawing = draw;
            if (Trace.on()) Trace.event(draw ? "navpins: draws the pins over the navigation map" : "navpins: Maps draws the pins again");
            BlitzerDe.log(draw ? "navpins: pins over the navigation map" : "navpins: pins back to Maps");
            Pins.refresh();
        }
        if (!want) {
            running = false;
            return;
        }
        if (hostShown) {
            schedule();
        } else {
            queued = true;
            worker.postDelayed(() -> {
                queued = false;
                schedule();
            }, 500);
        }
    }

    // ---- what is drawn --------------------------------------------------------------------

    /** A pin to draw: where, its symbol, its ring colour, how much it matters (cameras first). */
    private static final class Cand {
        final double lat, lng;
        final String text;
        final int color, rank;

        Cand(double lat, double lng, String text, int color, int rank) {
            this.lat = lat; this.lng = lng; this.text = text; this.color = color; this.rank = rank;
        }
    }

    private static volatile List<Cand> candidates = Collections.emptyList();

    /** The map's cameras and hazards (and Waze's alerts), nearest to the camera first. */
    private static List<Cand> candidates() {
        List<Cand> out = new ArrayList<>();
        try {
            for (BlitzerDe.Cam c : BlitzerDe.mapCams()) {
                out.add(new Cand(c.lat, c.lng, BlitzerDe.pinSymbol(c), BlitzerDe.pinColor(c), c.hazard() ? 1 : 3));
            }
        } catch (Throwable t) {
            // The lists changed while read: the last ones stay a second longer.
            return candidates;
        }
        try {
            if (WazeAlerts.MAP) {
                for (WazeAlerts.Alert a : WazeAlerts.current()) {
                    if (BlitzerDe.ON && BlitzerDe.blitzerFor(a.lat, a.lng, a.kind) != null) continue;
                    out.add(new Cand(a.lat, a.lng, WazeAlerts.emoji(a), 0xFF1A73E8, 2));
                }
            }
        } catch (Throwable ignored) {
            // Waze's pins wait for the next second.
        }
        double[] at = centre();
        if (at != null) {
            final double lat = at[0], lng = at[1], k = Math.cos(Math.toRadians(lat));
            Collections.sort(out, (x, y) -> Double.compare(sq(x, lat, lng, k), sq(y, lat, lng, k)));
        }
        return out;
    }

    private static double sq(Cand c, double lat, double lng, double k) {
        double dy = c.lat - lat, dx = (c.lng - lng) * k;
        return dx * dx + dy * dy;
    }

    /** Where the map looks (its camera), else where you are. */
    private static double[] centre() {
        BlitzerDe.View v = BlitzerDe.viewNow();
        if (v != null) return new double[]{v.lat, v.lng, v.zoom};
        double[] g = BlitzerDe.gpsPosition();
        return g == null ? null : new double[]{g[0], g[1], 15};
    }

    private static final int[] SIZES = new int[2];
    private static final float[] POINT = new float[2];
    private static float[] px = new float[MAX_PROJECTED], py = new float[MAX_PROJECTED];
    private static int[] pi = new int[MAX_PROJECTED];

    /** Worker thread: the pins projected with Maps' camera now; false when there is no camera or surface yet. */
    private static boolean project() {
        Object cam = camera.get();
        if (cam == null) {
            state = "wartet auf Maps' Kamera";
            return false;
        }
        Object proj = Pins.projection(cam);
        if (proj == null) {
            state = "keine Projektion (Patch?)";
            return false;
        }
        int sw = surfW, sh = surfH;
        if (sw <= 0 || sh <= 0) {
            state = "wartet auf die Kartenfläche";
            return false;
        }
        SIZES[0] = SIZES[1] = 0;
        Pins.sizes(proj, SIZES);
        float a = SIZES[0], b = SIZES[1];
        if (a <= 0 || b <= 0) {
            state = "Projektion ohne Größe";
            return false;
        }
        // Which of the two is the width: the pair with the surface's shape.
        double shape = (double) sw / sh;
        float pw, ph;
        if (Math.abs(a / b - shape) <= Math.abs(b / a - shape)) { pw = a; ph = b; } else { pw = b; ph = a; }
        float sx = sw / pw, sy = sh / ph, left = surfLeft, top = surfTop;
        float d = density, margin = 40 * d;

        // Only what could be on the screen: within a distance that grows as the map zooms out.
        double[] at = centre();
        double radius = 1e9, lat0 = 0, lng0 = 0, k = 1;
        if (at != null) {
            lat0 = at[0]; lng0 = at[1]; k = Math.cos(Math.toRadians(lat0));
            double metresPerDp = 156543.03 * Math.max(0.2, k) / Math.pow(2, Math.max(2, at[2]));
            radius = Math.max(3000, metresPerDp * 5000) / 111_320.0;   // in degrees of latitude
        }
        double r2 = radius * radius;
        List<Cand> list = candidates;
        int n = 0;
        for (int i = 0, size = list.size(); i < size && n < MAX_PROJECTED; i++) {
            Cand c = list.get(i);
            if (at != null && sq(c, lat0, lng0, k) > r2) break;   // nearest first: the rest is farther
            if (!Pins.screen(proj, c.lat, c.lng, POINT)) continue;
            float x = left + POINT[0] * sx, y = top + POINT[1] * sy;
            if (Float.isNaN(x) || Float.isNaN(y) || x < left - margin || x > left + sw + margin || y < top - margin || y > top + sh + margin) continue;
            px[n] = x; py[n] = y; pi[n] = i; n++;
        }
        publish(list, n, top, sh, d);
        state = String.format(Locale.ROOT, "zeichnet %d von %d (Projektion %.0fx%.0f, Fläche %dx%d)", frame.n, list.size(), pw, ph, sw, sh);
        return true;
    }

    /** Worker thread: the projected pins thinned out where they crowd (cameras first, the nearest first), drawn far to near. */
    private static void publish(List<Cand> list, int n, float top, int sh, float d) {
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final List<Cand> l = list;
        java.util.Arrays.sort(order, (x, y) -> {
            int r = Integer.compare(l.get(pi[y]).rank, l.get(pi[x]).rank);
            return r != 0 ? r : Float.compare(py[y], py[x]);
        });
        float[] fx = new float[Math.min(n, MAX_DRAWN)], fy = new float[fx.length], fs = new float[fx.length];
        String[] text = new String[fx.length];
        int[] color = new int[fx.length];
        int m = 0;
        float base = BADGE_DP * d;
        for (int o = 0; o < n && m < fx.length; o++) {
            int i = order[o];
            float x = px[i], y = py[i];
            // Far up the tilted map (near the horizon) a little smaller.
            float depth = sh > 0 ? Math.max(0f, Math.min(1f, (y - top) / sh)) : 1f;
            float s = 0.62f + 0.38f * depth;
            float gap = base * s * 0.85f;
            boolean free = true;
            for (int j = 0; j < m; j++) {
                float dx = fx[j] - x, dy = fy[j] - y;
                float g = Math.max(gap, base * fs[j] * 0.85f);
                if (dx * dx + dy * dy < g * g) { free = false; break; }
            }
            if (!free) continue;
            Cand c = l.get(pi[i]);
            fx[m] = x; fy[m] = y; fs[m] = s; text[m] = c.text; color[m] = c.color; m++;
        }
        // Far (small y) first, so the near ones lie on top.
        Integer[] draw = new Integer[m];
        for (int i = 0; i < m; i++) draw[i] = i;
        final float[] yy = fy;
        java.util.Arrays.sort(draw, (x, y) -> Float.compare(yy[x], yy[y]));
        Frame f = new Frame(m);
        for (int i = 0; i < m; i++) {
            int j = draw[i];
            f.x[i] = fx[j]; f.y[i] = fy[j]; f.s[i] = fs[j]; f.text[i] = text[j]; f.color[i] = color[j];
        }
        frame = f;
        invalidateHost();
    }

    private static final class Frame {
        static final Frame EMPTY = new Frame(0);
        final int n;
        final float[] x, y, s;
        final String[] text;
        final int[] color;

        Frame(int n) {
            this.n = n;
            x = new float[n]; y = new float[n]; s = new float[n];
            text = new String[n];
            color = new int[n];
        }
    }

    // ---- the map's surface (main thread) --------------------------------------------------

    private static volatile WeakReference<ViewGroup> host = new WeakReference<>(null);
    private static WeakReference<View> surface = new WeakReference<>(null);
    private static volatile int surfW, surfH, surfLeft, surfTop;
    private static volatile boolean hostShown;
    private static volatile float density = 2.75f;
    private static final Layer LAYER = new Layer();

    /** Main thread: the map's surface found (the largest SurfaceView or TextureView), the layer in its parent's overlay. */
    private static void ensureHost() {
        try {
            Activity a = BlitzerBanner.mapsNow();
            if (a == null || !wanted()) {
                hostShown = false;
                return;
            }
            density = a.getResources().getDisplayMetrics().density;
            View s = surface.get();
            if (s == null || !s.isAttachedToWindow() || !s.isShown() || s.getRootView() != a.getWindow().getDecorView()) {
                s = largestSurface(a.getWindow().getDecorView(), null);
                surface = new WeakReference<>(s);
            }
            if (s == null || !(s.getParent() instanceof ViewGroup)) {
                hostShown = false;
                state = "keine Kartenfläche gefunden";
                return;
            }
            ViewGroup parent = (ViewGroup) s.getParent();
            ViewGroup old = host.get();
            if (old != parent) {
                if (old != null) old.getOverlay().remove(LAYER);
                parent.getOverlay().add(LAYER);
                host = new WeakReference<>(parent);
                if (Trace.on()) Trace.event("navpins: drawn over " + s.getClass().getName() + " " + s.getWidth() + "x" + s.getHeight()
                        + " in " + parent.getClass().getName());
            }
            LAYER.setBounds(0, 0, parent.getWidth(), parent.getHeight());
            surfLeft = s.getLeft();
            surfTop = s.getTop();
            surfW = s.getWidth();
            surfH = s.getHeight();
            hostShown = parent.isShown() && parent.getWindowVisibility() == View.VISIBLE;
        } catch (Throwable t) {
            hostShown = false;
            BlitzerDe.log("navpins host: " + t);
        }
    }

    private static View largestSurface(View v, View best) {
        if ((v instanceof SurfaceView || v instanceof TextureView) && v.isShown() && v.getWidth() > 0 && v.getHeight() > 0) {
            if (best == null || (long) v.getWidth() * v.getHeight() > (long) best.getWidth() * best.getHeight()) best = v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) best = largestSurface(g.getChildAt(i), best);
        }
        return best;
    }

    private static void invalidateHost() {
        ViewGroup h = host.get();
        if (h != null) h.postInvalidateOnAnimation();
    }

    // ---- drawing (main thread) ------------------------------------------------------------

    /** A pin's size: its round head, in dp. */
    private static final float BADGE_DP = 28;

    private static final class Layer extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF dst = new RectF();
        private final Map<String, Badge> badges = new HashMap<>();

        @Override
        public void draw(Canvas canvas) {
            Frame f = frame;
            if (f.n == 0) return;
            for (int i = 0; i < f.n; i++) {
                Badge b = badge(f.text[i], f.color[i]);
                if (b == null) continue;
                float s = f.s[i];
                float w = b.bitmap.getWidth() * s, h = b.bitmap.getHeight() * s;
                float tip = b.tip * s;
                dst.set(f.x[i] - w / 2, f.y[i] - tip, f.x[i] + w / 2, f.y[i] - tip + h);
                canvas.drawBitmap(b.bitmap, null, dst, paint);
            }
        }

        private Badge badge(String text, int color) {
            String key = text + "|" + color;
            Badge b = badges.get(key);
            if (b == null) {
                if (badges.size() > 96) badges.clear();
                b = Badge.make(text == null ? "" : text, color, density);
                badges.put(key, b);
            }
            return b;
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** One pin's picture: a white round head with a coloured ring and the symbol, a short point below. */
    private static final class Badge {
        final Bitmap bitmap;
        /** From the picture's top to the point's tip, in pixels: the tip sits on the place. */
        final float tip;

        private Badge(Bitmap bitmap, float tip) {
            this.bitmap = bitmap;
            this.tip = tip;
        }

        static Badge make(String text, int color, float d) {
            float size = BADGE_DP * d, ring = 2.5f * d, point = 7 * d, pad = 3 * d;
            int w = Math.round(size + 2 * pad), h = Math.round(size + point + 2 * pad);
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            float cx = w / 2f, cy = pad + size / 2f, r = size / 2f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            // The point, under the head.
            Path tail = new Path();
            tail.moveTo(cx - 5.5f * d, cy + r - 4 * d);
            tail.lineTo(cx + 5.5f * d, cy + r - 4 * d);
            tail.lineTo(cx, cy + r + point);
            tail.close();
            p.setColor(color);
            p.setShadowLayer(2 * d, 0, 0.8f * d, 0x66000000);
            c.drawPath(tail, p);
            c.drawCircle(cx, cy, r, p);
            p.clearShadowLayer();
            p.setColor(0xFFFFFFFF);
            c.drawCircle(cx, cy, r - ring, p);
            // The symbol (a speed limit's number, an emoji), as large as fits.
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setTextAlign(Paint.Align.CENTER);
            boolean digits = !text.isEmpty() && Character.isDigit(text.charAt(text.length() - 1));
            t.setColor(digits ? 0xFF202124 : 0xFF000000);
            if (digits) t.setTypeface(Typeface.DEFAULT_BOLD);
            float ts = (digits ? 12.5f : 15f) * d, room = 2 * (r - ring) - 4 * d;
            t.setTextSize(ts);
            while (ts > 6 * d && t.measureText(text) > room) {
                ts -= 0.5f * d;
                t.setTextSize(ts);
            }
            Paint.FontMetrics fm = t.getFontMetrics();
            c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2, t);
            return new Badge(bm, cy + r + point);
        }
    }
}
