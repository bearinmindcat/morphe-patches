package io.github.tro123n.blitzer;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.ActionMode;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * A tap on one of the pins shows what Blitzer.de knows about it, as its own app does (Details): gemeldet, bestätigt,
 * Tempo, Beschreibung -- for every camera and hazard on the map, and Waze's alerts.
 *
 * Maps' window hands its touches here first (its callback, wrapped). A press that lands on a pin -- one Maps draws,
 * found by projecting the pins with Maps' own camera, or one drawn over the navigation map (NavPins) -- is held back:
 * lifted without moving, it opens the pin's details, and Maps never sees it (so no sheet for a place there); held, the
 * same; moved past the touch slop, or a second finger down, and Maps gets the whole gesture from its start, so the map
 * pans and zooms as ever. Only on the map itself: never on Maps' buttons, cards and sheets over it, nor while one of
 * Maps' pages lies over the map, nor on the card.
 *
 * A long press anywhere else on the map is only watched (Maps gets it and drops its own pin): "Hier melden" comes up
 * in the card, for a report to Blitzer.de at that very point (Report).
 */
final class PinTaps implements Window.Callback {
    private final Window.Callback inner;
    private final WeakReference<Activity> activity;
    private final int slop;
    private final long longPress;

    /** The press held back (Maps has not seen it), what it landed on, and where. */
    private MotionEvent held;
    private Object heldWhat;
    private float downX, downY;
    /** The details are open already (held long): the rest of the gesture is ours too. */
    private boolean shown;
    /**
     * Whether a pin is under the first finger is being worked out on the overlay's thread (Maps' camera is asked
     * there, never on the main thread, which must not wait for Maps' renderer): the gesture's events meanwhile, kept.
     */
    private boolean checking;
    private int checkId;
    private final java.util.ArrayList<MotionEvent> kept = new java.util.ArrayList<>();
    /** Another of these, outside this one, has looked at the event already. */
    private static int depth;

    private final Runnable longHeld = this::heldLong;
    /** No answer in time (Maps' renderer busy): Maps gets the gesture as it came. */
    private final Runnable checkLate = () -> {
        if (!checking) return;
        checking = false;
        replay();
    };

    private PinTaps(Activity a, Window.Callback inner) {
        this.inner = inner;
        this.activity = new WeakReference<>(a);
        ViewConfiguration vc = ViewConfiguration.get(a);
        this.slop = vc.getScaledTouchSlop();
        this.longPress = ViewConfiguration.getLongPressTimeout();
    }

    /** From BlitzerBanner as Maps' screen comes to the front: its window's touches pass through here. */
    static void install(Activity a) {
        try {
            Window w = a.getWindow();
            Window.Callback cb = w == null ? null : w.getCallback();
            if (cb == null || cb instanceof PinTaps) return;
            w.setCallback(new PinTaps(a, cb));
        } catch (Throwable t) {
            BlitzerDe.log("pin taps: " + t);
        }
    }

    // ---- the touches ------------------------------------------------------------------------

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (depth > 0) return inner.dispatchTouchEvent(e);
        depth++;
        try {
            Boolean mine = null;
            try {
                // Once per gesture: whether it starts on the map itself.
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    onMapNow = mapAt(e);
                    BlitzerBanner.touchedAt(e.getRawX(), e.getRawY());   // elsewhere than the card: its actions close
                }
                // A finger on the map (down, moving it -- a long drag too --, lifting): the drive mode lets the map be a
                // while (Drive.follow) and never taps the location button in the middle of a gesture.
                int act = e.getActionMasked();
                if (onMapNow && act != MotionEvent.ACTION_CANCEL) BlitzerBanner.mapTouched();
                faint(e);
                watch(e);
                if (held != null || shown || checking || e.getActionMasked() == MotionEvent.ACTION_DOWN) mine = touch(e);
            } catch (Throwable t) {
                BlitzerDe.log("pin taps: " + t);
                reset();
                stopWatch();
            }
            return mine != null ? mine : inner.dispatchTouchEvent(e);
        } finally {
            depth--;
        }
    }

    /** The gesture began on the map itself (no button, card or sheet of Maps' there); its surface: {left, top, width, height}. */
    private boolean onMapNow;
    private final int[] surfaceAt = new int[4];

    /** Main thread, a first finger down: on the map itself (a pin's tap, a long press for a report, the map dragged)? */
    private boolean mapAt(MotionEvent e) {
        if (!BlitzerDe.ON) return false;
        Activity a = activity.get();
        if (a == null || BlitzerBanner.mapsNow() != a || BlitzerBanner.coveredNow()) return false;
        View surface = NavPins.mapSurface(a);
        if (surface == null || !surface.isShown()) return false;
        final float x = e.getX(), y = e.getY();
        surface.getLocationInWindow(AT);
        if (x < AT[0] || y < AT[1] || x >= AT[0] + surface.getWidth() || y >= AT[1] + surface.getHeight()) return false;
        if (!onMap(surface, x, y)) return false;
        surfaceAt[0] = AT[0];
        surfaceAt[1] = AT[1];
        surfaceAt[2] = surface.getWidth();
        surfaceAt[3] = surface.getHeight();
        density = surface.getResources().getDisplayMetrics().density;
        return true;
    }

    // ---- the map dragged or pinched: the card goes faint meanwhile ----------------------------

    private boolean gestureFaint;
    private float gestureX, gestureY;

    private void faint(MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            gestureFaint = false;
            gestureX = e.getRawX();
            gestureY = e.getRawY();
            return;
        }
        if (onMapNow && !gestureFaint && (act == MotionEvent.ACTION_POINTER_DOWN
                || (act == MotionEvent.ACTION_MOVE && Math.hypot(e.getRawX() - gestureX, e.getRawY() - gestureY) > slop))) {
            gestureFaint = true;
            BlitzerBanner.mapGesture(true);
        }
        if ((act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) && gestureFaint) {
            gestureFaint = false;
            BlitzerBanner.mapGesture(false);
        }
    }

    // ---- held on the map: "Hier melden" (Report) -------------------------------------------

    /**
     * A press on the map is watched (never held back: Maps gets it, and drops its own pin as ever): kept still for a
     * long press, "Hier melden" comes up in the card for that spot -- unless it was on a pin (its details came up instead).
     */
    private boolean watching;
    private float watchX, watchY, watchRawX, watchRawY;
    private final Runnable watchHeld = this::heldForReport;

    private void watch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                stopWatch();
                if (!onMapNow || !BlitzerDe.REPORT_HOLD) return;
                watching = true;
                watchX = e.getX();
                watchY = e.getY();
                watchRawX = e.getRawX();
                watchRawY = e.getRawY();
                // A moment after a pin's own long press would have come (that one wins).
                BlitzerDe.MAIN.postDelayed(watchHeld, longPress + 80);
                return;
            case MotionEvent.ACTION_MOVE:
                if (watching && Math.hypot(e.getRawX() - watchRawX, e.getRawY() - watchRawY) > slop) stopWatch();
                return;
            default:
                // Lifted, cancelled, or a second finger: no long press.
                stopWatch();
        }
    }

    private void stopWatch() {
        watching = false;
        BlitzerDe.MAIN.removeCallbacks(watchHeld);
    }

    /** Held still long enough: the map's point under the finger (Maps' camera, on the overlay's thread), then the chip. */
    private void heldForReport() {
        if (!watching) return;
        watching = false;
        if (shown || held != null || !BlitzerDe.ON || !BlitzerDe.REPORT_HOLD) return;   // a pin's details took it
        final Activity a = activity.get();
        if (a == null || a.isFinishing() || BlitzerBanner.mapsNow() != a) return;
        final int left = surfaceAt[0], top = surfaceAt[1], sw = surfaceAt[2], sh = surfaceAt[3];
        final float x = watchX, y = watchY, rawX = watchRawX, rawY = watchRawY;
        NavPins.onWorker(() -> {
            double[] at = null;
            try {
                at = Report.world(left, top, sw, sh, x, y);
            } catch (Throwable t) {
                BlitzerDe.log("report: where " + t);
            }
            final double[] point = at;
            BlitzerDe.MAIN.post(() -> {
                if (point == null) {
                    BlitzerDe.log("report: the point under the finger is not known (Maps' camera not seen yet)");
                    BlitzerBanner.hint(BlitzerDe.t("„Hier melden“: wo der Finger auf der Karte ist, ist noch nicht bekannt – Karte kurz bewegen, dann noch einmal",
                            "\"Report here\": where the finger is on the map is not known yet -- move the map a little, then again"));
                    return;
                }
                if (BlitzerBanner.mapsNow() != a || a.isFinishing()) return;
                // In the card at the top right; only without the card (switched off, say) as a chip by the finger.
                if (!BlitzerBanner.reportHere(a, point[0], point[1])) Report.chip(a, rawX, rawY, point[0], point[1]);
            });
        });
    }

    /** True: the event is ours (kept, held back, or a pin's tap); null: Maps gets it as ever. */
    private Boolean touch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (checking) replay();   // the last gesture's, never answered: Maps gets it first
            reset();
            return start(e) ? Boolean.TRUE : null;
        }
        if (shown) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) shown = false;
            return true;
        }
        if (checking) {
            kept.add(MotionEvent.obtain(e));
            return true;
        }
        if (held == null) return null;
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(e.getRawX() - downX, e.getRawY() - downY) <= slop) return true;
                give();   // a drag: Maps gets it from its start, then this move
                return null;
            case MotionEvent.ACTION_UP: {
                Object what = heldWhat;
                drop();
                open(what);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                drop();
                return true;
            default:
                // A second finger (a pinch), or anything else: Maps gets the gesture from its start.
                give();
                return null;
        }
    }

    private float density = 2.75f;

    /**
     * A first finger down: on one of the pins, on the map itself? Navigating, the overlay knows where it drew them; else
     * the overlay's thread asks Maps' camera, the gesture kept meanwhile. False: Maps gets it at once.
     */
    private boolean start(MotionEvent e) {
        if (!BlitzerDe.ON || !BlitzerDe.PIN_DETAILS || (!BlitzerDe.MAP && !WazeAlerts.MAP)) return false;
        if (!onMapNow) return false;   // not on the map itself (mapAt, for this gesture)
        final float x = e.getX(), y = e.getY();
        if (buttonColumn(x, y, surfaceAt[0], surfaceAt[1], surfaceAt[2], surfaceAt[3], density)) return false;
        downX = e.getRawX();
        downY = e.getRawY();
        if (NavPins.drawing()) {
            Object what = NavPins.pinAt(x, y);
            if (what == null) return false;
            held = MotionEvent.obtain(e);
            heldWhat = what;
            BlitzerDe.MAIN.postDelayed(longHeld, longPress);
            return true;
        }
        if (BlitzerDe.pinnedCount() == 0 && !WazeAlerts.MAP) return false;
        final int id = ++checkId, left = surfaceAt[0], top = surfaceAt[1], sw = surfaceAt[2], sh = surfaceAt[3];
        final float r = 22 * density;
        checking = true;
        kept.add(MotionEvent.obtain(e));
        BlitzerDe.MAIN.postDelayed(checkLate, 150);
        NavPins.onWorker(() -> {
            Object what = null;
            try {
                what = projected(left, top, sw, sh, r, x, y);
            } catch (Throwable ignored) {
                // Maps' camera not there (yet): no pin.
            }
            final Object found = what;
            BlitzerDe.MAIN.post(() -> checked(id, found));
        });
        return true;
    }

    /** Main thread: the overlay's thread's answer for gesture [id]: [what] is under the finger (null: nothing of ours). */
    private void checked(int id, Object what) {
        if (id != checkId || !checking) return;
        checking = false;
        BlitzerDe.MAIN.removeCallbacks(checkLate);
        if (what == null || kept.isEmpty()) {
            replay();
            return;
        }
        // On a pin: what the finger did meanwhile decides.
        MotionEvent down = kept.get(0);
        boolean lifted = false;
        for (int i = 1; i < kept.size(); i++) {
            MotionEvent m = kept.get(i);
            int act = m.getActionMasked();
            boolean moved = act == MotionEvent.ACTION_MOVE && Math.hypot(m.getRawX() - downX, m.getRawY() - downY) > slop;
            if (moved || (act != MotionEvent.ACTION_MOVE && act != MotionEvent.ACTION_UP)) {
                replay();   // dragged, a second finger, or cancelled: all of it is Maps'
                return;
            }
            if (act == MotionEvent.ACTION_UP) lifted = true;
        }
        if (lifted) {
            clearKept();
            open(what);
            return;
        }
        // Still down on the pin: held from here, as if known at once.
        held = MotionEvent.obtain(down);
        heldWhat = what;
        long waited = SystemClock.uptimeMillis() - down.getDownTime();
        clearKept();
        BlitzerDe.MAIN.postDelayed(longHeld, Math.max(0, longPress - waited));
    }

    /** Held long on a pin without moving: its details, the rest of the gesture swallowed. */
    private void heldLong() {
        if (held == null) return;
        Object what = heldWhat;
        drop();
        shown = true;
        open(what);
    }

    /** The held press handed to Maps after all, as it came. */
    private void give() {
        MotionEvent h = held;
        held = null;
        heldWhat = null;
        BlitzerDe.MAIN.removeCallbacks(longHeld);
        if (h == null) return;
        try {
            inner.dispatchTouchEvent(h);
        } finally {
            h.recycle();
        }
    }

    /** The kept events handed to Maps, in order, as they came. */
    private void replay() {
        BlitzerDe.MAIN.removeCallbacks(checkLate);
        checking = false;
        java.util.List<MotionEvent> events = new java.util.ArrayList<>(kept);
        kept.clear();
        depth++;
        try {
            for (MotionEvent m : events) {
                try {
                    inner.dispatchTouchEvent(m);
                } catch (Throwable t) {
                    BlitzerDe.log("pin taps replay: " + t);
                } finally {
                    m.recycle();
                }
            }
        } finally {
            depth--;
        }
    }

    private void clearKept() {
        for (MotionEvent m : kept) m.recycle();
        kept.clear();
    }

    private void drop() {
        BlitzerDe.MAIN.removeCallbacks(longHeld);
        if (held != null) held.recycle();
        held = null;
        heldWhat = null;
    }

    private void reset() {
        drop();
        BlitzerDe.MAIN.removeCallbacks(checkLate);
        checking = false;
        checkId++;
        clearKept();
        shown = false;
    }

    private void open(Object what) {
        Activity a = activity.get();
        if (a == null || a.isFinishing()) return;
        try {
            a.getWindow().getDecorView().performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable ignored) {
        }
        Trace.event("pin tapped: " + (what instanceof BlitzerDe.Cam ? BlitzerDe.title((BlitzerDe.Cam) what) : "waze"));
        if (what instanceof BlitzerDe.Cam) Details.show(a, (BlitzerDe.Cam) what);
        else if (what instanceof WazeAlerts.Alert) Details.showWaze(a, (WazeAlerts.Alert) what);
    }

    // ---- what is under the finger -----------------------------------------------------------

    /** Main thread only. */
    private static final int[] AT = new int[2], VIEW_AT = new int[2];
    /** The overlay's thread only. */
    private static final int[] SIZES = new int[2];
    private static final float[] POINT = new float[2];

    /**
     * The overlay's thread: the pin Maps draws nearest to window point [x], [y] (within [r] pixels), found by projecting
     * ours with Maps' camera onto the map's surface ([left], [top], [sw] x [sh] in the window); or null.
     */
    private static Object projected(int left, int top, int sw, int sh, float r, float x, float y) {
        Object cam = NavPins.cameraNow();
        Object proj = cam == null ? null : Pins.projection(cam);
        if (proj == null) return null;
        SIZES[0] = SIZES[1] = 0;
        Pins.sizes(proj, SIZES);
        float a = SIZES[0], b = SIZES[1];
        if (a <= 0 || b <= 0 || sw <= 0 || sh <= 0) return null;
        // Which of the projection's two sizes is the width: the pair with the surface's shape (as NavPins).
        double shape = (double) sw / sh;
        float pw, ph;
        if (Math.abs(a / b - shape) <= Math.abs(b / a - shape)) { pw = a; ph = b; } else { pw = b; ph = a; }
        float sx = sw / pw, sy = sh / ph, best = r * r;
        Object found = null;
        if (BlitzerDe.MAP) {
            for (BlitzerDe.Cam c : BlitzerDe.pinnedCams()) {
                if (!Pins.screen(proj, c.lat, c.lng, POINT)) continue;
                float dx = left + POINT[0] * sx - x, dy = top + POINT[1] * sy - y, dd = dx * dx + dy * dy;
                if (dd < best) {
                    best = dd;
                    found = c;
                }
            }
        }
        if (WazeAlerts.MAP) {
            try {
                for (WazeAlerts.Alert w : WazeAlerts.current()) {
                    if (BlitzerDe.ON && BlitzerDe.blitzerFor(w.lat, w.lng, w.kind) != null) continue;
                    if (!Pins.screen(proj, w.lat, w.lng, POINT)) continue;
                    float dx = left + POINT[0] * sx - x, dy = top + POINT[1] * sy - y, dd = dx * dx + dy * dy;
                    if (dd < best) {
                        best = dd;
                        found = w;
                    }
                }
            } catch (Throwable ignored) {
                // Waze's list changed while read: its pins are not tapped this time.
            }
        }
        return found;
    }

    /**
     * Whether [x], [y] is on the map itself: no view drawn over the map's branch there takes the touch (clickable) or
     * covers the map (a background) -- Maps' buttons, its cards and sheets, the card.
     */
    private static boolean onMap(View surface, float x, float y) {
        long area = (long) surface.getWidth() * surface.getHeight();
        View child = surface;
        ViewParent p = surface.getParent();
        while (p instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) p;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View v = g.getChildAt(i);
                if (v == child) break;   // the ones before it lie under the map's branch
                if (takes(v, x, y, area, 0)) return false;
            }
            child = g;
            p = g.getParent();
        }
        return true;
    }

    /**
     * Whether [v] (or a view in it) at [x], [y] covers the map there (anything painted: a sheet, a card, a scrim) or
     * takes the touch (clickable) -- except a clear one as large as the map (a layer for gestures over all of it).
     */
    private static boolean takes(View v, float x, float y, long mapArea, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || depth > 30) return false;
        v.getLocationInWindow(VIEW_AT);
        if (x < VIEW_AT[0] || y < VIEW_AT[1] || x >= VIEW_AT[0] + v.getWidth() || y >= VIEW_AT[1] + v.getHeight()) return false;
        Drawable bg = v.getBackground();
        boolean painted = bg != null && bg.getOpacity() != PixelFormat.TRANSPARENT
                && !(bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) < 16);
        if (painted) return true;
        long area = (long) v.getWidth() * v.getHeight();
        boolean wholeMap = area >= mapArea * 85 / 100;
        if ((v.isClickable() || v.isLongClickable()) && !wholeMap) return true;
        // Maps' newer buttons (my location, layers, the compass) are drawn by Compose: one view, neither clickable nor
        // painted for Android, its buttons inside. Small, it is a button -- far out, with pins under it, a tap on "my
        // location" opened a pin's details. Large ones (a layer over the map) still let taps through.
        if (!wholeMap && area <= mapArea * 30 / 100 && v.getClass().getName().contains("Compose")) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) if (takes(g.getChildAt(i), x, y, mapArea, depth + 1)) return true;
        }
        return false;
    }

    /**
     * Where Maps' own round buttons sit -- the right edge: layers and compass at the top, my location in the lower
     * half. Drawn in one Compose layer over the whole map, Android cannot tell them from the map: a tap there goes to
     * Maps, never to a pin under it (far out, a tap on "my location" opened the details of a pin beneath it).
     */
    private static boolean buttonColumn(float x, float y, int left, int top, int w, int h, float density) {
        if (x < left + w - 88 * density) return false;
        // Layers and compass at the top, my location (and in navigation: re-centre, sound) in the lower half.
        return y < top + h * 0.38f || y > top + h * 0.5f;
    }

    // ---- everything else, as it was -----------------------------------------------------------

    @Override public boolean dispatchKeyEvent(KeyEvent event) { return inner.dispatchKeyEvent(event); }
    @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) { return inner.dispatchKeyShortcutEvent(event); }
    @Override public boolean dispatchTrackballEvent(MotionEvent event) { return inner.dispatchTrackballEvent(event); }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) { return inner.dispatchGenericMotionEvent(event); }
    @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return inner.dispatchPopulateAccessibilityEvent(event); }
    @Override public View onCreatePanelView(int featureId) { return inner.onCreatePanelView(featureId); }
    @Override public boolean onCreatePanelMenu(int featureId, Menu menu) { return inner.onCreatePanelMenu(featureId, menu); }
    @Override public boolean onPreparePanel(int featureId, View view, Menu menu) { return inner.onPreparePanel(featureId, view, menu); }
    @Override public boolean onMenuOpened(int featureId, Menu menu) { return inner.onMenuOpened(featureId, menu); }
    @Override public boolean onMenuItemSelected(int featureId, MenuItem item) { return inner.onMenuItemSelected(featureId, item); }
    @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { inner.onWindowAttributesChanged(attrs); }
    @Override public void onContentChanged() { inner.onContentChanged(); }
    @Override public void onWindowFocusChanged(boolean hasFocus) { inner.onWindowFocusChanged(hasFocus); }
    @Override public void onAttachedToWindow() { inner.onAttachedToWindow(); }
    @Override public void onDetachedFromWindow() { inner.onDetachedFromWindow(); }
    @Override public void onPanelClosed(int featureId, Menu menu) { inner.onPanelClosed(featureId, menu); }
    @Override public boolean onSearchRequested() { return inner.onSearchRequested(); }
    @Override public boolean onSearchRequested(SearchEvent searchEvent) { return inner.onSearchRequested(searchEvent); }
    @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return inner.onWindowStartingActionMode(callback); }
    @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return inner.onWindowStartingActionMode(callback, type); }
    @Override public void onActionModeStarted(ActionMode mode) { inner.onActionModeStarted(mode); }
    @Override public void onActionModeFinished(ActionMode mode) { inner.onActionModeFinished(mode); }
    @Override public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> data, Menu menu, int deviceId) { inner.onProvideKeyboardShortcuts(data, menu, deviceId); }
    @Override public void onPointerCaptureChanged(boolean hasCapture) { inner.onPointerCaptureChanged(hasCapture); }
}
