package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;

/**
 * Blitzer.de on Maps' screen, drawn by us so it shows whatever Maps draws -- one card at the top right:
 *
 *  - closed: the counts, "📷 12 · 🚨 2 · ⚠️ 5 · 🛣 3" (fixed and mobile cameras and hazards in view, or around you,
 *    and on your route), and what is going on underneath ("⟳ lädt …", "✓ aktuell", "⏸ Limit, weiter in 40 s");
 *  - open, as soon as something lies ahead on the route (from up to 5 km) or a warning starts: its symbol, the metres
 *    counting down smoothly from fix to fix, its limit as a round sign, what it is, since when, your speed; a new
 *    warning makes it pulse. Over the last 100 to 300 m it turns orange (or the colour chosen) with a bar filling up
 *    to the camera, and the screen's edges glow in that colour until it is passed;
 *  - a tap reloads what the map shows and what is around you (it never hides anything); a long press: never warn
 *    about this camera, mute for an hour, the route's list, search here, the pins on or off, report, the settings;
 *  - it moves where a finger drags it, and stays there.
 * Besides: the screen's edges blink as a warning starts (the middle stays clear, touches go through), and the
 * search button at the top middle once the map looks far out somewhere not loaded.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";

    private static WeakReference<Activity> host = new WeakReference<>(null);
    /** The one card at the top right: the warning (when there is one) above the counts and what is going on. */
    private static WeakReference<LinearLayout> box = new WeakReference<>(null);
    private static LinearLayout warnPart, countPart;
    private static View divider;
    private static TextView icon, distance, limit, title, sub, speed, chipMain, status;
    private static FrameLayout bar;
    private static View fill;
    private static WeakReference<TextView> searchButton = new WeakReference<>(null);
    private static WeakReference<Glow> edge = new WeakReference<>(null);

    /** The warning (BlitzerWarn's card) and what lies ahead (its badge): kept, and drawn by [render]. */
    private static boolean alertOn, aheadOn, aTooFast;
    private static long alertId, pulsedId;
    private static String aEmoji = "", aTitle = "", aSub = "", aSpeed, hEmoji = "";
    private static double aMetres, hMetres;
    private static int aColor, hLimit, hStretch, hColor, hStretchColor;
    /** The metres on the card, counting down smoothly between fixes. */
    private static android.animation.ValueAnimator counter;
    private static double shownMetres = -1;
    private static long shownFor;

    private static TextView refresh;
    private static android.animation.ObjectAnimator spin;
    private static TextView avoidButton;

    /** The "Sperrung umfahren" button's tap: the route planned around its closures; the button shows how it goes. */
    private static void avoidTapped(Activity a) {
        Trace.event("card: avoid closures tapped");
        String why = Steer.avoidClosuresNow();
        if (why != null) {
            android.widget.Toast.makeText(a, "⛔ " + why, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        android.widget.Toast.makeText(a, "⛔ " + BlitzerDe.t("Suche einen Weg um die Sperrung …", "Finding a way around the closure …"),
                android.widget.Toast.LENGTH_SHORT).show();
        // The button follows the work: once a second until it is done (at most two minutes).
        long started = SystemClock.uptimeMillis();
        Runnable follow = new Runnable() {
            @Override public void run() {
                updateAvoid();
                if (Steer.avoidBusy() && SystemClock.uptimeMillis() - started < 120_000) BlitzerDe.MAIN.postDelayed(this, 1000);
                else BlitzerDe.MAIN.postDelayed(BlitzerBanner::updateAvoid, 3000);
            }
        };
        BlitzerDe.MAIN.post(follow);
    }

    /** The button shown while a route with a closure on it is chosen or driven; busy while a way around is sought. */
    private static void updateAvoid() {
        TextView av = avoidButton;
        if (av == null) return;
        boolean busy = Steer.avoidBusy();
        int closures = BlitzerDe.ON && BlitzerDe.AVOID_BUTTON && Steer.canAvoid() ? BlitzerDe.closuresOnRoute() : 0;
        boolean on = closures > 0 || busy;
        if (on) {
            put(av, busy ? "⏳ " + BlitzerDe.t("Umweg wird gesucht …", "Finding a way around …")
                    : "⛔ " + (closures == 1 ? BlitzerDe.t("Sperrung umfahren", "Avoid the closure")
                    : BlitzerDe.t(closures + " Sperrungen umfahren", "Avoid " + closures + " closures")));
            av.setEnabled(!busy);
            av.setAlpha(busy ? 0.7f : 1f);
        }
        show(av, on ? View.VISIBLE : View.GONE);
    }

    /**
     * The refresh button: everything on the screen (at any zoom) and around you downloaded again now; it turns
     * until the downloads are done (or 30 s), then shows ✓ and the line under the counts the time.
     */
    private static void refreshTapped(Activity a) {
        BlitzerDe.refreshNow();
        Trace.event("card: refresh tapped");
        TextView r = refresh;
        if (r == null) return;
        if (spin != null) spin.cancel();
        r.setText("⟳");
        spin = android.animation.ObjectAnimator.ofFloat(r, View.ROTATION, 0f, 360f);
        spin.setDuration(800);
        spin.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        spin.setInterpolator(new android.view.animation.LinearInterpolator());
        spin.start();
        put(status, "⟳ " + BlitzerDe.t("aktualisiere, was du siehst …", "refreshing what you see …"));
        show(status, View.VISIBLE);
        statusText = null;
        long started = SystemClock.uptimeMillis();
        Runnable check = new Runnable() {
            @Override public void run() {
                if (refresh != r) return;
                // Done once what the screen shows was downloaded after the tap (the live sync keeps the queue busy).
                boolean busy = !BlitzerDe.refreshedSince(BlitzerDe.refreshAt);
                long took = SystemClock.uptimeMillis() - started;
                if ((busy || took < 800) && took < 20_000) {
                    BlitzerDe.MAIN.postDelayed(this, 400);
                    return;
                }
                if (spin != null) spin.cancel();
                r.setRotation(0f);
                r.setText(busy ? "!" : "✓");
                put(status, busy ? "⚠️ " + BlitzerDe.t("noch nicht alles geladen", "not all loaded yet")
                        : "✓ " + BlitzerDe.t("aktualisiert ", "refreshed ") + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date()));
                statusHold = SystemClock.uptimeMillis() + 8000;
                BlitzerDe.MAIN.postDelayed(() -> { if (refresh == r) r.setText("⟳"); }, 3000);
                dataChanged();
            }
        };
        BlitzerDe.MAIN.postDelayed(check, 400);
    }

    /** Until when the refresh's result stays on the line under the counts. */
    private static long statusHold;

    /** For the recording: what the card shows. */
    static String state() {
        LinearLayout b = box.get();
        if (b == null) return "keins";
        String w = warnPart != null && warnPart.getVisibility() == View.VISIBLE ? "offen " + (distance != null ? distance.getText() : "") : "zu";
        return w + " x=" + b.getLeft() + " y=" + b.getTop() + " w=" + b.getWidth() + " h=" + b.getHeight();
    }

    /** Maps' own screen at the front now (NavPins draws over its map); null when none is. */
    static Activity mapsNow() {
        Activity a = host.get();
        return isMaps(a) && !a.isFinishing() ? a : null;
    }

    static boolean hasHost() {
        Activity a = host.get();
        return a != null && !a.isFinishing();
    }

    /** From the lifecycle (main thread): [a] came to the front, or went away. */
    static void activity(Activity a, boolean resumed) {
        if (resumed) {
            if (host.get() != a) removeAll();
            host = new WeakReference<>(a);
            attachMapViews(a);
        } else if (host.get() == a) {
            removeAll();
            host = new WeakReference<>(null);
        }
        NavPins.kick();
    }

    /** A setting changed: the card built again. */
    static void settingsChanged() {
        BlitzerDe.MAIN.post(() -> {
            removeAll();
            Activity a = host.get();
            if (a != null) attachMapViews(a);
        });
    }

    private static long lastChipUpdate;
    private static boolean chipQueued;

    /** New data or a moved map: the counts and what is going on, at most every 1.5 s. */
    static void dataChanged() {
        BlitzerDe.MAIN.post(() -> {
            if (chipQueued || (box.get() == null && searchButton.get() == null)) return;
            long wait = Math.max(0, 1500 - (SystemClock.uptimeMillis() - lastChipUpdate));
            chipQueued = true;
            BlitzerDe.MAIN.postDelayed(() -> {
                chipQueued = false;
                lastChipUpdate = SystemClock.uptimeMillis();
                updateChip();
            }, wait);
        });
    }

    static void viewChanged() {
        dataChanged();
    }

    // ---- the warning, on the card ----------------------------------------------------------------

    /**
     * Main thread: the warning for camera [id] ([id] -1: section control), [metres] ahead: the card opens with its
     * symbol, the metres counting down, what it is, more about it and your speed; a new one makes the card pulse.
     */
    static void show(long id, String emoji, String what, String details, String speedLine, boolean tooFast, double metres, int color) {
        alertOn = true;
        alertId = id;
        aEmoji = emoji;
        aTitle = what == null ? "" : what;
        aSub = details == null ? "" : details;
        aSpeed = speedLine;
        aTooFast = tooFast;
        aMetres = metres;
        aColor = color;
        render();
    }

    /** Main thread: no warning (any more). */
    static void hide() {
        if (!alertOn) return;
        alertOn = false;
        render();
    }

    /**
     * Main thread: what lies ahead on the route, [metres] away, from up to 5 km ([vmax] above 0: its limit). Over the
     * last [stretch] metres the card turns [stretchColor] and a bar fills up to it; before that it is dark, edged in
     * the camera's [color].
     */
    static void badge(String emoji, double metres, int vmax, int stretch, int color, int stretchColor) {
        aheadOn = true;
        hEmoji = emoji;
        hMetres = metres;
        hLimit = vmax;
        hStretch = stretch;
        hColor = color;
        hStretchColor = stretchColor;
        render();
    }

    /** Main thread: nothing ahead (any more). */
    static void badgeHide() {
        if (!aheadOn) return;
        aheadOn = false;
        render();
    }

    /** The warning tapped away: folded until another one comes (or the same one comes again later). */
    private static long foldedFor = Long.MIN_VALUE;

    private static void fold() {
        foldedFor = alertOn ? alertId : Double.doubleToLongBits(hColor) ^ hEmoji.hashCode();
        render();
    }

    private static boolean folding, wide;
    private static long wideFor = Long.MIN_VALUE;
    private static android.animation.ValueAnimator widener;
    private static final Runnable NARROW = () -> setWide(false, false);

    /**
     * The card over the screen's width ([on]) or back to its own size at its place, its right edge staying where it
     * is; [auto]: for 5 seconds (a new warning), else until tapped again.
     */
    private static void setWide(boolean on, boolean auto) {
        LinearLayout b = box.get();
        if (b == null || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        View parent = (View) b.getParent();
        if (parent == null || parent.getWidth() == 0) return;
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        wide = on;
        if (on && auto) BlitzerDe.MAIN.postDelayed(NARROW, 5000);
        Trace.event("card " + (on ? "wide" : "small") + (auto ? " (5 s)" : ""));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        int edge = dp(b.getContext(), 8);
        int from = b.getWidth();
        int to;
        if (on) {
            // Right edge where it is (gravity right, or its left margin plus width), the left edge near the screen's.
            int right = (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT ? parent.getWidth() - lp.rightMargin : b.getRight();
            to = Math.max(from, right - edge);
        } else {
            int keep = lp.width;
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            b.measure(View.MeasureSpec.makeMeasureSpec(parent.getWidth(), View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            to = b.getMeasuredWidth();
            lp.width = keep;
        }
        if (widener != null) widener.cancel();
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) != Gravity.RIGHT) {
            // A card kept by its left side (never moved here since): from now on by its right edge.
            lp.rightMargin = Math.max(0, parent.getWidth() - b.getRight());
            lp.leftMargin = 0;
            lp.gravity = Gravity.TOP | Gravity.RIGHT;
        }
        final int end = to;
        widener = android.animation.ValueAnimator.ofInt(from, to);
        widener.setDuration(320);
        widener.setInterpolator(new android.view.animation.DecelerateInterpolator());
        widener.addUpdateListener(an -> {
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
            l.width = (Integer) an.getAnimatedValue();
            b.setLayoutParams(l);
        });
        widener.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
                l.width = on ? end : ViewGroup.LayoutParams.WRAP_CONTENT;
                b.setLayoutParams(l);
            }
        });
        widener.start();
    }
    /**
     * The card itself. Its warning bar and divider fill its width, and Android measures a card of its own size with
     * the whole screen as the limit -- so with a warning shown it took the screen's width and never got small again.
     * Unless set wide (an exact width), it is now at most [cap] wide: a little more than without a warning.
     */
    private static final class Card extends LinearLayout {
        private final int cap;

        Card(Context context, int cap) {
            super(context);
            this.cap = cap;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            if (View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.EXACTLY) {
                int size = View.MeasureSpec.getSize(widthSpec);
                // Never narrower than the counts row needs on its own (the card as it was without a warning).
                int own = cap;
                View counts = getChildCount() > 0 ? getChildAt(getChildCount() - 1) : null;
                if (counts != null && counts.getVisibility() != View.GONE) {
                    counts.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    own = Math.max(cap, counts.getMeasuredWidth() + getPaddingLeft() + getPaddingRight());
                }
                int limit = View.MeasureSpec.getMode(widthSpec) == View.MeasureSpec.UNSPECIFIED ? own : Math.min(size, own);
                widthSpec = View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private static android.animation.ValueAnimator folder;

    /**
     * The warning part opening ([open]) or closing: its height grows from nothing to what it needs (or back) and it
     * fades in (or out), so the card grows and shrinks smoothly, towards the left and down from its top right corner.
     */
    private static void fold(View part, boolean open) {
        Trace.event("card " + (open ? "opens" : "closes"));
        if (folder != null) folder.cancel();
        int from = part.getVisibility() == View.VISIBLE ? part.getHeight() : 0;
        int to = 0;
        if (open) {
            part.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            to = part.getMeasuredHeight();
        }
        ViewGroup.LayoutParams lp = part.getLayoutParams();
        lp.height = from;
        part.setLayoutParams(lp);
        part.setVisibility(View.VISIBLE);
        folding = !open;
        final int end = to;
        folder = android.animation.ValueAnimator.ofInt(from, to);
        folder.setDuration(open ? 260 : 200);
        folder.setInterpolator(new android.view.animation.DecelerateInterpolator());
        folder.addUpdateListener(an -> {
            ViewGroup.LayoutParams l = part.getLayoutParams();
            l.height = (Integer) an.getAnimatedValue();
            part.setLayoutParams(l);
            part.setAlpha(end == 0 ? 1f - an.getAnimatedFraction() : an.getAnimatedFraction());
        });
        folder.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                folding = false;
                ViewGroup.LayoutParams l = part.getLayoutParams();
                l.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                part.setLayoutParams(l);
                part.setAlpha(1f);
                if (end == 0) part.setVisibility(View.GONE);
            }
        });
        folder.start();
    }

    // ---- only over the map --------------------------------------------------------------------

    /** Whether a page of Maps' lies over the map (its settings, the search, a sheet pulled up): the card steps away. */
    private static boolean covered;

    /** Twice a second while the card is there, and as Maps lays its screen out anew: is the map still what shows? */
    private static final Runnable COVER = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            Activity a = host.get();
            if (a == null || box.get() == null) return;
            checkCovered(a);
            BlitzerDe.MAIN.postDelayed(this, 500);
        }
    };
    private static boolean coverSoon;
    /** After a new layout (a page opens or closes): looked at a moment later, once for a burst of layouts. */
    private static final Runnable COVER_SOON = () -> {
        coverSoon = false;
        Activity a = host.get();
        if (a != null && box.get() != null) checkCovered(a);
    };
    private static final android.view.ViewTreeObserver.OnGlobalLayoutListener LAID_OUT = () -> {
        if (coverSoon) return;
        coverSoon = true;
        BlitzerDe.MAIN.postDelayed(COVER_SOON, 120);
    };

    private static void checkCovered(Activity a) {
        boolean now;
        try {
            now = !mapShows(a);
        } catch (Throwable t) {
            now = false;
        }
        if (now == covered) return;
        covered = now;
        Trace.event(now ? "card: hidden, a page lies over the map" : "card: back, the map shows");
        render();
        TextView sb = searchButton.get();
        if (sb != null && now) sb.setVisibility(View.GONE);
        Glow g = edge.get();
        if (g != null && now) g.setVisibility(View.GONE);
        if (!now) updateChip();
    }

    /**
     * Whether Maps' map is what the screen shows: its surface shown, and nothing opaque drawn over most of it -- a
     * page of Maps' own (settings, the search, a sheet pulled all the way up) is a view above the map's branch.
     */
    private static boolean mapShows(Activity a) {
        View s = NavPins.mapSurface(a);
        if (s == null || !s.isShown()) return false;
        android.graphics.Rect map = new android.graphics.Rect();
        if (!s.getGlobalVisibleRect(map) || map.isEmpty()) return false;
        long need = (long) map.width() * map.height() * 8 / 10;
        View child = s;
        android.view.ViewParent p = s.getParent();
        while (p instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) p;
            int at = g.indexOfChild(child);
            for (int i = at + 1; i < g.getChildCount(); i++) {
                if (coversMap(g.getChildAt(i), map, need, 0)) return false;
            }
            child = g;
            p = g.getParent();
        }
        return true;
    }

    /** Whether [v] (or a view in it) is opaque, shown and covers [need] of the map's area [map]. */
    private static boolean coversMap(View v, android.graphics.Rect map, long need, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.9f || depth > 12) return false;
        if (v == box.get() || v == searchButton.get() || v == edge.get()) return false;
        android.graphics.Rect r = new android.graphics.Rect();
        if (!v.getGlobalVisibleRect(r) || !r.intersect(map) || (long) r.width() * r.height() < need) return false;
        if (opaque(v)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (coversMap(g.getChildAt(i), map, need, depth + 1)) return true;
        }
        return false;
    }

    private static boolean opaque(View v) {
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (bg instanceof android.graphics.drawable.ColorDrawable) {
            return android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) >= 235 && bg.getAlpha() >= 235;
        }
        if (bg != null && bg.getOpacity() == android.graphics.PixelFormat.OPAQUE) return true;
        return v.isOpaque() && !(v instanceof android.view.SurfaceView) && !(v instanceof android.view.TextureView);
    }

    /** Draws the card from what is kept: open for a warning or what lies ahead, else the counts alone. */
    private static void render() {
        Activity a = host.get();
        LinearLayout b = box.get();
        if (a == null || b == null || b.getParent() == null) return;
        if (covered) {
            show(b, View.GONE);
            return;
        }
        boolean alert = alertOn && BlitzerDe.CARD, ahead = aheadOn && BlitzerDe.BADGE;
        long current = alertOn ? alertId : Double.doubleToLongBits(hColor) ^ hEmoji.hashCode();
        if (current == foldedFor) alert = ahead = false;
        else foldedFor = Long.MIN_VALUE;
        boolean warn = alert || ahead, counts = BlitzerDe.CHIP;
        if (!warn && !counts) {
            show(b, View.GONE);
            return;
        }
        show(b, View.VISIBLE);
        show(divider, warn && counts ? View.VISIBLE : View.GONE);
        show(countPart, counts ? View.VISIBLE : View.GONE);
        GradientDrawable bg = (GradientDrawable) b.getBackground();
        int alpha = Math.round(255 * BlitzerDe.CARD_ALPHA_PERCENT[BlitzerDe.CARD_ALPHA] / 100f);
        if (!warn) {
            if (warnPart.getVisibility() == View.VISIBLE && !folding) fold(warnPart, false);
            if (wide) setWide(false, false);
            wideFor = Long.MIN_VALUE;
            bg.setColor((alpha << 24) | 0x202124);
            bg.setStroke(dp(a, 1), 0xFF5F6368);
            ink(chipMain, 0xFFFFFFFF);
            shownMetres = -1;
            return;
        }
        boolean same = alert && ahead && Math.abs(aMetres - hMetres) < 1;
        double metres = alert ? aMetres : hMetres;
        int color = alert ? aColor : hColor;
        long item = alert ? alertId : Double.doubleToLongBits(hColor) ^ hEmoji.hashCode();
        put(icon, alert ? aEmoji : hEmoji);
        put(title, alert ? aTitle : "");
        show(title, alert && !aTitle.isEmpty() ? View.VISIBLE : View.GONE);
        put(sub, alert ? aSub : "");
        show(sub, alert && !aSub.isEmpty() ? View.VISIBLE : View.GONE);
        put(speed, alert && aSpeed != null ? aSpeed : "");
        ink(speed, aTooFast ? 0xFFFF6E63 : 0xFF81C995);
        show(speed, alert && aSpeed != null ? View.VISIBLE : View.GONE);
        int vmax = ahead && (!alert || same) ? hLimit : 0;
        put(limit, vmax > 0 ? String.valueOf(vmax) : "");
        show(limit, vmax > 0 ? View.VISIBLE : View.GONE);
        // The last stretch before it: in colour, a bar filling up to it.
        boolean last = ahead && (!alert || same) && hStretch > 0 && hMetres <= hStretch;
        int ink = 0xFFFFFFFF;
        if (last) {
            ink = whiteReads(hStretchColor) ? 0xFFFFFFFF : 0xFF202124;
            bg.setColor((hStretchColor & 0x00FFFFFF) | 0xF2000000);
            bg.setStroke(dp(a, 2), 0xFFFFFFFF);
            ((GradientDrawable) bar.getBackground()).setColor(ink == 0xFFFFFFFF ? 0x55FFFFFF : 0x40000000);
            ((GradientDrawable) fill.getBackground()).setColor(ink);
            show(bar, View.VISIBLE);
        } else {
            bg.setColor((alpha << 24) | 0x202124);
            bg.setStroke(dp(a, alert ? 3 : 2), color);
            show(bar, View.GONE);
        }
        ink(distance, ink);
        ink(title, ink);
        ink(chipMain, ink);
        ink(sub, last ? ink : 0xFFBDC1C6);
        ink(status, last ? ink : 0xFFBDC1C6);
        if (warnPart.getVisibility() != View.VISIBLE || folding) fold(warnPart, true);
        // A new warning: the card spreads over the screen's width for 5 seconds, then goes back to its corner.
        if (current != wideFor) {
            wideFor = current;
            setWide(true, true);
        }
        count(metres, item, last ? hStretch : 0);
        // A new warning: the card pulses once.
        if (alert && alertId != pulsedId) {
            pulsedId = alertId;
            b.animate().cancel();
            b.setScaleX(1f);
            b.setScaleY(1f);
            b.setPivotX(b.getWidth());
            b.setPivotY(0);
            b.animate().scaleX(1.08f).scaleY(1.08f).setDuration(140).withEndAction(() ->
                    b.animate().scaleX(1f).scaleY(1f).setDuration(220).start()).start();
        }
        b.setContentDescription("Blitzer.de: " + (alert ? aTitle + ", " : "") + BlitzerDe.distance(metres));
    }

    /**
     * The metres on the card: from one fix to the next they count down smoothly (about a second each), as does the
     * bar over the last [stretch] metres; another item, or a jump, shows at once.
     */

    /** Sets a text only when it changed: every new text lays the whole window out again (Maps' too), and the card
     * is drawn about once a second while navigating. */
    private static void put(TextView v, CharSequence text) {
        if (v != null && !android.text.TextUtils.equals(v.getText(), text)) v.setText(text);
    }

    private static void show(View v, int visibility) {
        if (v != null && v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    private static void ink(TextView v, int color) {
        if (v != null && v.getCurrentTextColor() != color) v.setTextColor(color);
    }

    private static void count(double target, long item, int stretch) {
        if (counter != null) counter.cancel();
        double from = shownMetres;
        if (from < 0 || item != shownFor || Math.abs(from - target) > 400 || target > from) {
            shownFor = item;
            setMetres(target, stretch);
            return;
        }
        counter = android.animation.ValueAnimator.ofFloat((float) from, (float) target);
        counter.setDuration(950);
        counter.setInterpolator(new android.view.animation.LinearInterpolator());
        counter.addUpdateListener(an -> setMetres((Float) an.getAnimatedValue(), stretch));
        counter.start();
    }

    private static void setMetres(double m, int stretch) {
        shownMetres = m;
        put(distance, BlitzerDe.distance(m));
        if (fill != null && stretch > 0) {
            fill.setPivotX(0f);
            fill.setScaleX((float) Math.max(0.03, Math.min(1.0, 1.0 - m / stretch)));
        }
    }

    private static void cardMenu(Activity a, View anchor) {
        BlitzerDe.Cam cam = BlitzerWarn.current();
        PopupMenu menu = new PopupMenu(a, anchor);
        Menu m = menu.getMenu();
        boolean warning = alertOn || aheadOn;
        if (warning && cam != null) m.add(0, 0, 0, BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam)).setEnabled(false);
        if (warning && cam != null) m.add(0, 8, 0, BlitzerDe.t("Details: gemeldet, bestätigt, Beschreibung", "Details: reported, confirmed, description"));
        if (warning && cam != null && !cam.hazard()) m.add(0, 1, 0, BlitzerDe.t("Vor diesem Blitzer nie mehr warnen", "Never warn about this camera"));
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        m.add(0, 2, 0, muted ? BlitzerDe.t("Warnungen wieder an", "Warnings on again") : BlitzerDe.t("Warnungen 1 Stunde stumm", "Mute warnings for an hour"));
        List<Object[]> route = BlitzerDe.routeList();
        if (!route.isEmpty()) m.add(0, 3, 0, BlitzerDe.t("Blitzer auf der Route (", "Cameras on the route (") + route.size() + ")");
        m.add(0, 6, 0, BlitzerDe.t("In diesem Gebiet suchen", "Search this area"));
        m.add(0, 7, 0, BlitzerDe.MAP ? BlitzerDe.t("Blitzer auf der Karte ausblenden", "Hide cameras on the map")
                : BlitzerDe.t("Blitzer auf der Karte zeigen", "Show cameras on the map"));
        m.add(0, 4, 0, BlitzerDe.t("Blitzer melden oder bestätigen …", "Report or confirm …"));
        m.add(0, 5, 0, BlitzerDe.t("Blitzer.de-Einstellungen", "Blitzer.de settings"));
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: if (cam != null) BlitzerWarn.mute(a, cam); break;
                case 2: BlitzerWarn.muteAll(a, muted ? 0 : 60); break;
                case 3: routeList(a); break;
                case 4: report(a); break;
                case 5: BlitzerSettings.open(a, null); break;
                case 6: searchHere(a); break;
                case 7: BlitzerDe.set(a, BlitzerDe.KEY_MAP, !BlitzerDe.MAP); break;
                case 8: Details.show(a, cam); break;
                default: break;
            }
            dataChanged();
            return true;
        });
        menu.show();
    }

    /**
     * Main thread: the screen's edges blink three times in [color] -- a frame only, so the route in the
     * middle stays in view, and touches go through to the map.
     */
    static void flash(int color) {
        Activity a = host.get();
        if (a == null || a.isFinishing()) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            View frame = new View(a);
            GradientDrawable edge = new GradientDrawable();
            edge.setColor(0x00000000);
            edge.setStroke(dp(a, 12), (color & 0x00FFFFFF) | 0xCC000000);
            edge.setCornerRadius(dp(a, 28));
            frame.setBackground(edge);
            frame.setClickable(false);
            frame.setFocusable(false);
            frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.setAlpha(0f);
            decor.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            android.animation.ObjectAnimator blink = android.animation.ObjectAnimator.ofFloat(frame, "alpha", 0f, 1f, 0f, 1f, 0f, 1f, 0f);
            blink.setDuration(1800);
            blink.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    remove(frame);
                }
            });
            blink.start();
        } catch (Throwable t) {
            BlitzerDe.log("flash: " + t);
        }
    }

    // ---- the glow, on Maps' own screen ------------------------------------------------------

    /** Whether white reads better on [color] than near-black (WCAG contrast). */
    private static boolean whiteReads(int color) {
        double l = 0.2126 * linear((color >> 16) & 0xFF) + 0.7152 * linear((color >> 8) & 0xFF) + 0.0722 * linear(color & 0xFF);
        return 1.05 / (l + 0.05) > (l + 0.05) / 0.066;
    }

    private static double linear(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /**
     * Main thread: while [on], the screen's edges glow in [color] -- the last metres before a camera, until it is
     * passed. Only the edges, so the route in the middle stays clear; touches go through.
     */
    static void glow(boolean on, int color) {
        final Glow current = edge.get();
        if (!on) {
            if (current != null && current.lit) {
                current.lit = false;
                current.animate().cancel();
                current.animate().alpha(0f).setDuration(300).withEndAction(() -> current.setVisibility(View.GONE)).start();
            }
            return;
        }
        Activity a = host.get();
        if (a == null || a.isFinishing() || !isMapsScreen(a) || covered) return;
        try {
            Glow g = current;
            if (g == null || g.getParent() == null) {
                remove(g);
                g = new Glow(a);
                g.setVisibility(View.GONE);
                ((ViewGroup) a.getWindow().getDecorView()).addView(g, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                edge = new WeakReference<>(g);
                // The card, the badge and the button stay above it.
                View v = box.get();
                if (v != null && v.getParent() != null) v.bringToFront();
            }
            g.tint(color);
            if (!g.lit) {
                g.lit = true;
                g.animate().cancel();
                if (g.getVisibility() != View.VISIBLE) g.setAlpha(0f);
                g.setVisibility(View.VISIBLE);
                g.animate().alpha(1f).setDuration(300).start();
            }
        } catch (Throwable t) {
            BlitzerDe.log("glow: " + t);
        }
    }

    /** The edges' glow: each side shades from the colour to clear, 40 dp in. */
    static final class Glow extends View {
        boolean lit;
        private final Paint paint = new Paint();
        private final float depth;
        private int color;
        private Shader top, bottom, left, right;

        Glow(Context c) {
            super(c);
            depth = 40 * c.getResources().getDisplayMetrics().density;
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setWillNotDraw(false);
        }

        void tint(int c) {
            if (c == color && top != null) return;
            color = c;
            top = null;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            top = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            if (top == null) {
                int solid = (color & 0x00FFFFFF) | 0xD9000000, clear = color & 0x00FFFFFF;
                top = new LinearGradient(0, 0, 0, depth, solid, clear, Shader.TileMode.CLAMP);
                bottom = new LinearGradient(0, h, 0, h - depth, solid, clear, Shader.TileMode.CLAMP);
                left = new LinearGradient(0, 0, depth, 0, solid, clear, Shader.TileMode.CLAMP);
                right = new LinearGradient(w, 0, w - depth, 0, solid, clear, Shader.TileMode.CLAMP);
            }
            paint.setShader(top);
            canvas.drawRect(0, 0, w, depth, paint);
            paint.setShader(bottom);
            canvas.drawRect(0, h - depth, w, h, paint);
            paint.setShader(left);
            canvas.drawRect(0, 0, depth, h, paint);
            paint.setShader(right);
            canvas.drawRect(w - depth, 0, w, h, paint);
        }
    }

    // ---- the Blitzer button, on Maps' own screen --------------------------------------------

    private static boolean isMaps(Activity a) {
        return a != null && MAPS_ACTIVITY.equals(a.getClass().getName());
    }

    /** Any of Maps' own screens (navigation included), not one of ours such as the settings. */
    private static boolean isMapsScreen(Activity a) {
        return a != null && a.getClass().getName().startsWith("com.google.");
    }

    private static void attachMapViews(Activity a) {
        if (!isMaps(a) || !BlitzerDe.ON) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            if ((BlitzerDe.CHIP || BlitzerDe.CARD || BlitzerDe.BADGE) && box.get() == null) {
                float scale = new float[]{0.85f, 1f, 1.25f}[BlitzerDe.CARD_SIZE];
                LinearLayout c = new Card(a, Math.round(dp(a, 250) * scale));
                c.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xE6202124);
                bg.setCornerRadius(dp(a, 20));
                bg.setStroke(dp(a, 1), 0xFF5F6368);
                c.setBackground(bg);
                c.setElevation(dp(a, 6));
                c.setPadding(dp(a, 14), dp(a, 10), dp(a, 12), dp(a, 10));
                // The warning: symbol, metres and limit; what it is, more, your speed; the bar of the last stretch.
                LinearLayout w = new LinearLayout(a);
                w.setOrientation(LinearLayout.VERTICAL);
                w.setMinimumWidth(Math.round(dp(a, 190) * scale));
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                icon = text(a, 26 * scale, false, 0xFFFFFFFF);
                row.addView(icon);
                distance = text(a, 24 * scale, true, 0xFFFFFFFF);
                distance.setSingleLine(true);
                // A fixed width for the longest distance: the card keeps its size as the metres count down.
                int dw = Math.round(distance.getPaint().measureText("9999 m") + dp(a, 4));
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dw, ViewGroup.LayoutParams.WRAP_CONTENT);
                dl.leftMargin = dp(a, 8);
                row.addView(distance, dl);
                limit = text(a, 12, true, 0xFF202124);
                limit.setGravity(Gravity.CENTER);
                limit.setIncludeFontPadding(false);
                GradientDrawable sign = new GradientDrawable();
                sign.setShape(GradientDrawable.OVAL);
                sign.setColor(0xFFFFFFFF);
                sign.setStroke(dp(a, 3), 0xFFEA4335);
                limit.setBackground(sign);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(dp(a, 32), dp(a, 32));
                ll.leftMargin = dp(a, 6);
                row.addView(limit, ll);
                w.addView(row);
                int max = Math.round(dm.widthPixels * 0.55f);
                title = text(a, 15 * scale, true, 0xFFFFFFFF);
                title.setMaxWidth(max);
                sub = text(a, 12 * scale, false, 0xFFBDC1C6);
                sub.setMaxWidth(max);
                sub.setSingleLine(false);
                sub.setMaxLines(2);
                speed = text(a, 14 * scale, true, 0xFF81C995);
                w.addView(title);
                w.addView(sub);
                w.addView(speed);
                bar = new FrameLayout(a);
                GradientDrawable track = new GradientDrawable();
                track.setColor(0x40000000);
                track.setCornerRadius(dp(a, 3));
                bar.setBackground(track);
                fill = new View(a);
                GradientDrawable ink = new GradientDrawable();
                ink.setColor(0xFF202124);
                ink.setCornerRadius(dp(a, 3));
                fill.setBackground(ink);
                bar.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 6));
                bl.topMargin = dp(a, 6);
                bar.setVisibility(View.GONE);
                w.addView(bar, bl);
                w.setVisibility(View.GONE);
                c.addView(w);
                warnPart = w;
                View line = new View(a);
                line.setBackgroundColor(0x33FFFFFF);
                LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
                lineLp.topMargin = dp(a, 6);
                lineLp.bottomMargin = dp(a, 4);
                line.setVisibility(View.GONE);
                c.addView(line, lineLp);
                divider = line;
                // The counts and what is going on.
                LinearLayout counts = new LinearLayout(a);
                counts.setOrientation(LinearLayout.VERTICAL);
                TextView main = text(a, 14, true, 0xFFFFFFFF);
                main.setSingleLine(false);   // single-line clips the last symbol at the screen's edge
                main.setMaxLines(BlitzerDe.CHIP_VERTICAL ? 8 : 2);
                main.setEllipsize(null);
                // The counts, and a switch for Blitzer.de's pins on the map.
                LinearLayout countRow = new LinearLayout(a);
                countRow.setOrientation(LinearLayout.HORIZONTAL);
                countRow.setGravity(Gravity.CENTER_VERTICAL);
                // Bottom left: refresh what the screen shows now; it turns while loading, then shows ✓.
                TextView again = text(a, 18, true, 0xFFFFFFFF);
                again.setText("⟳");
                again.setGravity(Gravity.CENTER);
                again.setIncludeFontPadding(false);
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setColor(0x33FFFFFF);
                again.setBackground(ring);
                again.setContentDescription(BlitzerDe.t("Aktualisieren", "Refresh"));
                again.setOnClickListener(v -> refreshTapped(a));
                LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(a, 36), dp(a, 36));
                al.rightMargin = dp(a, 10);
                countRow.addView(again, al);
                refresh = again;
                countRow.addView(main, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                android.widget.Switch pinsOn = new android.widget.Switch(a);
                pinsOn.setChecked(BlitzerDe.MAP);
                pinsOn.setContentDescription(BlitzerDe.t("Blitzer auf der Karte", "Cameras on the map"));
                pinsOn.setOnCheckedChangeListener((sw, on) -> {
                    if (on == BlitzerDe.MAP) return;
                    BlitzerDe.set(a, BlitzerDe.KEY_MAP, on);
                    android.widget.Toast.makeText(a, on ? BlitzerDe.t("Blitzer auf der Karte an", "Cameras on the map on")
                            : BlitzerDe.t("Blitzer auf der Karte aus", "Cameras on the map off"), android.widget.Toast.LENGTH_SHORT).show();
                });
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pl.leftMargin = dp(a, 8);
                countRow.addView(pinsOn, pl);
                counts.addView(countRow);
                TextView st = text(a, 12, false, 0xFFBDC1C6);
                counts.addView(st);
                // A route with a closure on it chosen (or driven): one tap plans it around the closure.
                TextView avoid = text(a, 13, true, 0xFFFFFFFF);
                avoid.setGravity(Gravity.CENTER);
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(dp(a, 16));
                pill.setColor(0x40E91D40);
                pill.setStroke(dp(a, 1), 0xFFE91D40);
                avoid.setBackground(pill);
                avoid.setPadding(dp(a, 12), dp(a, 7), dp(a, 12), dp(a, 7));
                avoid.setVisibility(View.GONE);
                avoid.setOnClickListener(v -> avoidTapped(a));
                LinearLayout.LayoutParams avl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                avl.topMargin = dp(a, 8);
                counts.addView(avoid, avl);
                avoidButton = avoid;
                c.addView(counts);
                countPart = counts;
                chipMain = main;
                status = st;
                // No layout animation: each of its frames would lay Maps' whole window out again.
                c.setContentDescription("Blitzer.de");
                c.setClickable(true);
                c.setLongClickable(true);
                c.setOnClickListener(v -> {
                    if (warnPart.getVisibility() == View.VISIBLE) setWide(!wide, false);
                });
                c.setOnLongClickListener(v -> {
                    cardMenu(a, v);
                    return true;
                });
                draggable(a, c, BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
                // Top right, under the search bar and Maps' layers button (and navigation's turn card).
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
                if (!placeCard(lp, dm.widthPixels, dm.heightPixels, BlitzerDe.CHIP_X, BlitzerDe.CHIP_Y)) {
                    lp.rightMargin = dp(a, 10);
                    lp.topMargin = Math.round(dm.heightPixels * BlitzerDe.BADGE_TOP[BlitzerDe.BADGE_POS]);
                }
                decor.addView(c, lp);
                c.post(() -> keepOnScreen(c));
                box = new WeakReference<>(c);
                covered = false;
                decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
                BlitzerDe.MAIN.postDelayed(COVER, 300);
                updateChip();
                render();
            }
            // Its own button, top middle like Maps' own: "🔍 In diesem Gebiet suchen", once the map looks
            // somewhere not loaded.
            if (BlitzerDe.SEARCH_BUTTON && searchButton.get() == null) {
                TextView sb = text(a, 14, true, 0xFF1A73E8);
                sb.setText("🔍 " + BlitzerDe.t("Blitzer in diesem Gebiet suchen", "Search this area for cameras"));
                GradientDrawable sbg = new GradientDrawable();
                sbg.setColor(0xFFFFFFFF);
                sbg.setCornerRadius(dp(a, 20));
                sb.setBackground(sbg);
                sb.setElevation(dp(a, 6));
                sb.setPadding(dp(a, 16), dp(a, 9), dp(a, 16), dp(a, 9));
                sb.setOnClickListener(v -> searchHere(a));
                sb.setVisibility(View.GONE);
                draggable(a, sb, BlitzerDe.KEY_SEARCH_X, BlitzerDe.KEY_SEARCH_Y);
                FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                if (!placeMoved(slp, dm, BlitzerDe.SEARCH_X, BlitzerDe.SEARCH_Y)) slp.topMargin = Math.round(dm.heightPixels * 0.16f);
                decor.addView(sb, slp);
                searchButton = new WeakReference<>(sb);
            }
        } catch (Throwable t) {
            BlitzerDe.log("map card: " + t);
        }
    }

    private static void updateChip() {
        TextView sb = searchButton.get();
        if (sb != null) {
            boolean show = !covered && BlitzerDe.searchable();
            if (show != (sb.getVisibility() == View.VISIBLE)) {
                sb.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) sb.post(() -> keepOnScreen(sb));
            }
        }
        LinearLayout b = box.get();
        TextView c = chipMain;
        if (b == null || c == null) return;
        String load = BlitzerDe.loadLine();
        setStatus(load);
        updateAvoid();
        if (!BlitzerDe.MAP) {
            setChip(c, "📷 " + BlitzerDe.t("aus", "off"));
            return;
        }
        int[] n = BlitzerDe.counts();
        boolean inView = n[0] >= 0;
        List<String> parts = new java.util.ArrayList<>();
        if (BlitzerDe.BY_KIND) {
            parts.add("📷 " + (inView ? n[0] : n[1]));
        } else {
            // Fixed and mobile apart, with their own symbols: "📷 8 · 🚨 3".
            int all = inView ? n[0] : n[1], fixed = inView ? n[3] : n[4];
            parts.add(BlitzerDe.EMOJI_FIXED + " " + fixed);
            parts.add(BlitzerDe.EMOJI_MOBILE + " " + (all - fixed));
        }
        if (BlitzerDe.HAZARDS != 0 && n.length > 5 && n[5] > 0) parts.add("⚠️ " + n[5]);
        if (n[2] > 0) parts.add("🛣️ " + n[2]);
        int[] alts = BlitzerDe.alternativeCounts;
        if (alts != null && alts.length > 1 && !Gps.navigatingNow()) {
            StringBuilder r = new StringBuilder();
            for (int i = 0; i < alts.length; i++) r.append(i == 0 ? "" : "/").append(alts[i]);
            parts.add(BlitzerDe.t("Routen ", "routes ") + r);
        }
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) parts.add("🔇");
        setChip(c, android.text.TextUtils.join(BlitzerDe.CHIP_VERTICAL ? "\n" : " · ", parts));
    }

    private static String statusText;

    /** The line under the counts, turning while loading ("⟳ lädt …"). */
    private static void setStatus(String load) {
        TextView st = status;
        if (st == null || SystemClock.uptimeMillis() < statusHold) return;
        String text = load == null ? "" : load;
        if (!text.equals(statusText)) {
            statusText = text;
            st.setText(text);
            st.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private static String chipText;

    /** The counts' text, only when it changed: a new text lays out the whole screen again. */
    private static void setChip(TextView c, String text) {
        if (text.equals(chipText) && text.contentEquals(c.getText())) return;
        chipText = text;
        c.setText(text);
    }

    /**
     * The button's tap: everything where the map looks and around you downloaded again now (the line under the counts
     * shows it loading); with the pins hidden, they come back. Hiding them is in the long press's menu.
     */
    private static void tapped(Activity a) {
        if (!BlitzerDe.MAP) {
            BlitzerDe.set(a, BlitzerDe.KEY_MAP, true);
            android.widget.Toast.makeText(a, BlitzerDe.t("Blitzer eingeblendet", "Cameras shown"), android.widget.Toast.LENGTH_SHORT).show();
        }
        BlitzerDe.refreshNow();
        lastChipUpdate = 0;
        dataChanged();
    }

    /** The button's 🔍: Blitzer.de loads where the map looks. */
    private static void searchHere(Activity a) {
        boolean ok = BlitzerDe.searchHere();
        android.widget.Toast.makeText(a, ok ? BlitzerDe.t("Suche Blitzer in diesem Gebiet …", "Searching this area for cameras …")
                : BlitzerDe.t("Wo die Karte hinschaut, ist nicht bekannt", "Where the map looks is not known"), android.widget.Toast.LENGTH_SHORT).show();
        TextView sb = searchButton.get();
        if (ok && sb != null) sb.setVisibility(View.GONE);
    }

    /** The route's cameras and hazards, nearest first; a tap shows one on the map (not while navigating). */
    static void routeList(Activity a) {
        List<Object[]> route = BlitzerDe.routeList();
        if (route.isEmpty()) {
            android.widget.Toast.makeText(a, BlitzerDe.t("Keine Blitzer auf der Route", "No cameras on the route"), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[route.size()];
        for (int i = 0; i < items.length; i++) {
            BlitzerDe.Cam cam = (BlitzerDe.Cam) route.get(i)[0];
            double d = (Double) route.get(i)[1];
            String when = BlitzerDe.shortTime(cam);
            items[i] = BlitzerDe.distance(d) + "  " + BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam) + (when.isEmpty() ? "" : " · " + when);
        }
        new AlertDialog.Builder(a)
                .setTitle(BlitzerDe.t("Blitzer auf der Route", "Cameras on the route"))
                .setItems(items, (dialog, which) -> {
                    if (Gps.navigatingNow()) return;
                    Details.show(a, (BlitzerDe.Cam) route.get(which)[0]);
                })
                .setNegativeButton(BlitzerDe.t("Schließen", "Close"), null)
                .show();
    }

    /** Maps opens the camera's spot, as for any geo: link. */
    private static void showOnMap(Activity a, BlitzerDe.Cam cam) {
        try {
            String label = Uri.encode(BlitzerDe.title(cam));
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(String.format(Locale.ROOT, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)",
                    cam.lat, cam.lng, cam.lat, cam.lng, label)));
            i.setPackage(a.getPackageName());
            a.startActivity(i);
        } catch (Throwable t) {
            BlitzerDe.log("show on map: " + t);
        }
    }

    /**
     * Reporting and confirming need Blitzer.de's own app (its server takes reports only from it): opens the app
     * when installed, else blitzer.de.
     */
    static void report(Activity a) {
        for (String pkg : new String[]{"de.blitzer.plus", "de.blitzer"}) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.blitzer.de/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            BlitzerDe.log("report: " + t);
        }
    }

    // ---- moving the badge and the button ---------------------------------------------------

    /**
     * [v] follows a finger once it moves (when moving is on) and remembers where it was left, as parts of the
     * screen in [keyX] and [keyY]; a tap without moving is a click.
     */
    private static void draggable(Activity a, View v, String keyX, String keyY) {
        draggable(a, v, v, keyX, keyY);
    }

    /** As above, with [handle] moving [target] (the button's parts move the button). */
    private static void draggable(Activity a, View handle, View target, String keyX, String keyY) {
        final int slop = android.view.ViewConfiguration.get(a).getScaledTouchSlop();
        final long longPress = android.view.ViewConfiguration.getLongPressTimeout();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moving, longDone;
            private Runnable pending;

            @Override
            public boolean onTouch(View view, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = target.getLeft();
                        startY = target.getTop();
                        moving = false;
                        longDone = false;
                        view.setPressed(true);
                        if (view.isLongClickable()) {
                            pending = () -> {
                                if (moving) return;
                                longDone = true;
                                view.setPressed(false);
                                view.performLongClick();
                            };
                            view.postDelayed(pending, longPress);
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!moving && !longDone && BlitzerDe.DRAG && Math.hypot(dx, dy) > slop) {
                            moving = true;
                            view.setPressed(false);
                            if (pending != null) view.removeCallbacks(pending);
                        }
                        if (moving) moveTo(target, startX + Math.round(dx), startY + Math.round(dy));
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                        view.setPressed(false);
                        if (pending != null) view.removeCallbacks(pending);
                        if (longDone) return true;
                        if (!moving) {
                            view.performClick();
                            return true;
                        }
                        View parent = (View) target.getParent();
                        if (parent != null && parent.getWidth() > 0 && parent.getHeight() > 0) {
                            boolean card = !BlitzerDe.KEY_SEARCH_X.equals(keyX);
                            // The card keeps its right edge: it grows and shrinks to the left, never off its place.
                            float fx = (card ? target.getRight() : target.getLeft()) / (float) parent.getWidth();
                            float fy = target.getTop() / (float) parent.getHeight();
                            BlitzerDe.prefs(a).edit().putFloat(keyX, fx).putFloat(keyY, fy).apply();
                            if (!card) {
                                BlitzerDe.SEARCH_X = fx;
                                BlitzerDe.SEARCH_Y = fy;
                            } else {
                                BlitzerDe.CHIP_X = fx;
                                BlitzerDe.CHIP_Y = fy;
                                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) target.getLayoutParams();
                                placeCard(lp, parent.getWidth(), parent.getHeight(), fx, fy);
                                target.setLayoutParams(lp);
                            }
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        if (pending != null) view.removeCallbacks(pending);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    /** The moved card's place: its right edge [fx] and top [fy] as parts of the screen; false when never moved. */
    private static boolean placeCard(FrameLayout.LayoutParams lp, int w, int h, float fx, float fy) {
        if (fx < 0 || fy < 0) return false;
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.leftMargin = 0;
        lp.bottomMargin = 0;
        lp.rightMargin = Math.max(0, Math.round((1 - Math.min(1f, fx)) * w));
        lp.topMargin = Math.max(0, Math.round(fy * h));
        return true;
    }

    /** A moved view's place: [fx],[fy] parts of the screen; false when it was never moved. */
    private static boolean placeMoved(FrameLayout.LayoutParams lp, DisplayMetrics dm, float fx, float fy) {
        if (fx < 0 || fy < 0) return false;
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = Math.round(fx * dm.widthPixels);
        lp.topMargin = Math.round(fy * dm.heightPixels);
        lp.rightMargin = 0;
        return true;
    }

    /** Puts [view] at [x],[y] in its parent, all of it on screen. */
    private static void moveTo(View view, int x, int y) {
        View parent = (View) view.getParent();
        if (parent == null || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        int maxX = Math.max(0, parent.getWidth() - view.getWidth()), maxY = Math.max(0, parent.getHeight() - view.getHeight());
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = Math.max(0, Math.min(maxX, x));
        lp.topMargin = Math.max(0, Math.min(maxY, y));
        lp.rightMargin = 0;
        lp.bottomMargin = 0;
        view.setLayoutParams(lp);
    }

    /** A moved view that would stick out past the screen's edge comes back in. */
    private static void keepOnScreen(View view) {
        if (!(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp.gravity != (Gravity.TOP | Gravity.LEFT)) return;
        moveTo(view, lp.leftMargin, lp.topMargin);
    }

    // ---- helpers ----------------------------------------------------------------------------

    private static void removeAll() {
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        BlitzerDe.MAIN.removeCallbacks(COVER);
        BlitzerDe.MAIN.removeCallbacks(COVER_SOON);
        coverSoon = false;
        try {
            LinearLayout old = box.get();
            if (old != null && old.getRootView() != null) old.getRootView().getViewTreeObserver().removeOnGlobalLayoutListener(LAID_OUT);
        } catch (Throwable ignored) {
        }
        if (widener != null) widener.cancel();
        wide = false;
        wideFor = Long.MIN_VALUE;
        if (counter != null) counter.cancel();
        shownMetres = -1;
        if (spin != null) spin.cancel();
        refresh = null;
        remove(box.get());
        box = new WeakReference<>(null);
        remove(searchButton.get());
        searchButton = new WeakReference<>(null);
        remove(edge.get());
        edge = new WeakReference<>(null);
    }

    private static void remove(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    private static TextView text(Activity a, float sp, boolean bold, int color) {
        TextView t = new TextView(a);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
