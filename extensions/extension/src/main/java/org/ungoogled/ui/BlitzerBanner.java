package org.ungoogled.ui;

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
 * Blitzer.de on Maps' screen, drawn by us so it shows whatever Maps draws:
 *
 *  - the warning card, "🚓 420 m / Mobiler Blitzer · 50 km/h / Auf deiner Route · vor 12 Min. / Du: 62 km/h",
 *    counting down at every fix; a tap puts it away for that camera, a long press offers muting it for good,
 *    muting all warnings for an hour, or reporting;
 *  - the screen's edges blinking as a warning starts (the middle stays clear, touches go through);
 *  - the badge at the top right, "🚨 1,4 km (50)": the next camera on the route and the metres to it, from up to
 *    5 km ahead; over the last 100 to 300 m it turns orange (or the colour chosen) with a bar filling up to the
 *    camera, and the screen's edges glow in that colour until it is passed;
 *  - the Blitzer button at the top right, "📷 12 · 🚨 2 · 🛣 3": fixed and mobile cameras in view (or around
 *    you) and on your route; a tap shows or hides the pins, 🔍 (once the map looks somewhere not loaded) loads
 *    there, a long press mutes the warnings, lists the route's cameras, reports, opens the settings;
 *  - the badge and the button move where a finger drags them, and stay there.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";

    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static WeakReference<LinearLayout> card = new WeakReference<>(null);
    private static WeakReference<LinearLayout> chip = new WeakReference<>(null);
    private static TextView chipMain, chipSearch;
    private static WeakReference<TextView> searchButton = new WeakReference<>(null);
    private static WeakReference<LinearLayout> badge = new WeakReference<>(null);
    private static WeakReference<Glow> edge = new WeakReference<>(null);
    private static TextView icon, distance, title, sub, speed;
    private static TextView badgeIcon, badgeDistance, badgeLimit;
    private static View badgeBar, badgeFill;
    /** The camera shown now, and one tapped away. */
    private static long showing, snoozed;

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
    }

    /** A setting changed: the card and the badge are built again next time, the button now. */
    static void settingsChanged() {
        BlitzerDe.MAIN.post(() -> {
            removeAll();
            Activity a = host.get();
            if (a != null) attachMapViews(a);
        });
    }

    private static long lastChipUpdate;
    private static boolean chipQueued;

    /** New data or a moved map: the button's counts, at most every 1.5 s. */
    static void dataChanged() {
        BlitzerDe.MAIN.post(() -> {
            if (chipQueued || (chip.get() == null && searchButton.get() == null)) return;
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

    // ---- the warning card --------------------------------------------------------------------

    /** Main thread: shows or updates the card for camera [id] ([id] -1: section control), [metres] ahead. */
    static void show(long id, String emoji, String what, String details, String speedLine, boolean tooFast, double metres, int color) {
        if (id != -1 && id == snoozed) return;
        Activity a = host.get();
        if (a == null || a.isFinishing()) return;
        LinearLayout c = card.get();
        if (c == null || c.getParent() == null) c = build(a);
        if (c == null) return;
        showing = id;
        icon.setText(emoji);
        distance.setText(BlitzerDe.distance(metres));
        title.setText(what);
        sub.setText(details);
        sub.setVisibility(details == null || details.isEmpty() ? View.GONE : View.VISIBLE);
        speed.setText(speedLine);
        speed.setTextColor(tooFast ? 0xFFFF6E63 : 0xFF81C995);
        speed.setVisibility(speedLine == null ? View.GONE : View.VISIBLE);
        ((GradientDrawable) c.getBackground()).setStroke(dp(a, 3), color);
        if (c.getVisibility() != View.VISIBLE) {
            c.animate().cancel();
            c.setAlpha(0f);
            c.setVisibility(View.VISIBLE);
            c.animate().alpha(1f).setDuration(200).start();
        }
    }

    /** Main thread: nothing ahead (any more). */
    static void hide() {
        showing = 0;
        LinearLayout c = card.get();
        if (c == null || c.getVisibility() != View.VISIBLE) return;
        c.animate().cancel();
        c.animate().alpha(0f).setDuration(250).withEndAction(() -> c.setVisibility(View.GONE)).start();
    }

    private static LinearLayout build(Activity a) {
        remove(card.get());
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            float scale = new float[]{0.85f, 1f, 1.25f}[BlitzerDe.CARD_SIZE];
            LinearLayout c = new LinearLayout(a);
            c.setOrientation(LinearLayout.HORIZONTAL);
            c.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF202124);
            bg.setCornerRadius(dp(a, 20));
            bg.setStroke(dp(a, 3), 0xFFEA4335);
            bg.setAlpha(Math.round(255 * BlitzerDe.CARD_ALPHA_PERCENT[BlitzerDe.CARD_ALPHA] / 100f));
            c.setBackground(bg);
            c.setPadding(dp(a, 14), dp(a, 10), dp(a, 18), dp(a, 10));
            c.setElevation(dp(a, 8));
            icon = text(a, 30 * scale, true, 0xFFFFFFFF);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.rightMargin = dp(a, 12);
            c.addView(icon, ip);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            distance = text(a, 24 * scale, true, 0xFFFFFFFF);
            title = text(a, 15 * scale, false, 0xFFFFFFFF);
            sub = text(a, 12 * scale, false, 0xFFBDC1C6);
            speed = text(a, 14 * scale, true, 0xFF81C995);
            int max = Math.round(dm.widthPixels * 0.62f);
            title.setMaxWidth(max);
            sub.setMaxWidth(max);
            col.addView(distance);
            col.addView(title);
            col.addView(sub);
            col.addView(speed);
            c.addView(col);
            c.setOnClickListener(v -> {
                snoozed = showing;
                hide();
            });
            c.setOnLongClickListener(v -> {
                cardMenu(a, v);
                return true;
            });
            c.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    (BlitzerDe.CARD_POS == 2 ? Gravity.BOTTOM : Gravity.TOP) | Gravity.START);
            lp.leftMargin = dp(a, 12);
            // Top: below the turn card of navigation and the search bar; bottom: above Maps' bottom bar.
            if (BlitzerDe.CARD_POS == 2) {
                lp.bottomMargin = Math.round(dm.heightPixels * 0.22f);
            } else {
                int top = Math.round(dm.heightPixels * (BlitzerDe.CARD_POS == 1 ? 0.42f : 0.27f));
                // Below the badge when both are at the top.
                if (BlitzerDe.CARD_POS == 0 && BlitzerDe.BADGE && BlitzerDe.BADGE_POS == 0 && BlitzerDe.BADGE_X < 0) top = Math.max(top, badgeTop(dm) + dp(a, 64));
                lp.topMargin = top;
            }
            decor.addView(c, lp);
            card = new WeakReference<>(c);
            return c;
        } catch (Throwable t) {
            BlitzerDe.log("card: " + t);
            return null;
        }
    }

    private static void cardMenu(Activity a, View anchor) {
        BlitzerDe.Cam cam = BlitzerWarn.current();
        PopupMenu menu = new PopupMenu(a, anchor);
        Menu m = menu.getMenu();
        if (cam != null && !cam.hazard()) m.add(0, 1, 0, BlitzerDe.t("Vor diesem Blitzer nie mehr warnen", "Never warn about this camera"));
        m.add(0, 2, 0, BlitzerDe.t("Alle Warnungen 1 Stunde stumm", "Mute all warnings for an hour"));
        m.add(0, 3, 0, BlitzerDe.t("Blitzer melden oder bestätigen …", "Report or confirm …"));
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: if (cam != null) BlitzerWarn.mute(a, cam); break;
                case 2: BlitzerWarn.muteAll(a, 60); break;
                case 3: report(a); break;
                default: break;
            }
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

    // ---- the badge and the glow, on Maps' own screen ------------------------------------------

    /**
     * Main thread: the badge at the top right for the camera [metres] ahead: its symbol, the distance and
     * ([vmax] above 0) the limit. Over the last [stretch] metres it turns [stretchColor] and a bar fills up to
     * the camera; before that it is dark, edged in the camera's [color]. A tap opens its menu.
     */
    static void badge(String emoji, double metres, int vmax, int stretch, int color, int stretchColor) {
        Activity a = host.get();
        if (a == null || a.isFinishing() || !isMapsScreen(a)) return;
        LinearLayout b = badge.get();
        if (b == null || b.getParent() == null) b = buildBadge(a);
        if (b == null) return;
        String away = BlitzerDe.distance(metres);
        badgeIcon.setText(emoji);
        badgeDistance.setText(away);
        badgeLimit.setText(vmax > 0 ? String.valueOf(vmax) : "");
        badgeLimit.setVisibility(vmax > 0 ? View.VISIBLE : View.GONE);
        GradientDrawable bg = (GradientDrawable) b.getBackground();
        if (stretch > 0 && metres <= stretch) {
            int ink = whiteReads(stretchColor) ? 0xFFFFFFFF : 0xFF202124;
            bg.setColor((stretchColor & 0x00FFFFFF) | 0xF2000000);
            bg.setStroke(dp(a, 2), 0xFFFFFFFF);
            badgeDistance.setTextColor(ink);
            ((GradientDrawable) badgeBar.getBackground()).setColor(ink == 0xFFFFFFFF ? 0x55FFFFFF : 0x40000000);
            ((GradientDrawable) badgeFill.getBackground()).setColor(ink);
            badgeFill.setPivotX(0f);
            badgeFill.setScaleX((float) Math.max(0.03, Math.min(1.0, 1.0 - metres / stretch)));
            badgeBar.setVisibility(View.VISIBLE);
        } else {
            bg.setColor(0xE6202124);
            bg.setStroke(dp(a, 2), color);
            badgeDistance.setTextColor(0xFFFFFFFF);
            badgeBar.setVisibility(View.GONE);
        }
        b.setContentDescription("Blitzer.de: " + away);
        if (b.getVisibility() != View.VISIBLE) {
            b.animate().cancel();
            b.setAlpha(0f);
            b.setVisibility(View.VISIBLE);
            b.animate().alpha(1f).setDuration(200).start();
            final LinearLayout shown = b;
            b.post(() -> keepOnScreen(shown));
        }
    }

    /** Main thread: no badge (nothing ahead, or it is off). */
    static void badgeHide() {
        LinearLayout b = badge.get();
        if (b == null || b.getVisibility() != View.VISIBLE) return;
        b.animate().cancel();
        b.animate().alpha(0f).setDuration(250).withEndAction(() -> b.setVisibility(View.GONE)).start();
    }

    private static int badgeTop(DisplayMetrics dm) {
        return Math.round(dm.heightPixels * BlitzerDe.BADGE_TOP[BlitzerDe.BADGE_POS]);
    }

    private static LinearLayout buildBadge(Activity a) {
        remove(badge.get());
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            LinearLayout b = new LinearLayout(a);
            b.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE6202124);
            bg.setCornerRadius(dp(a, 16));
            bg.setStroke(dp(a, 2), 0xFFEA4335);
            b.setBackground(bg);
            b.setPadding(dp(a, 10), dp(a, 6), dp(a, 10), dp(a, 6));
            b.setElevation(dp(a, 6));
            boolean vertical = BlitzerDe.BADGE_VERTICAL;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            row.setGravity(vertical ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
            badgeIcon = text(a, vertical ? 22 : 18, false, 0xFFFFFFFF);
            row.addView(badgeIcon);
            badgeDistance = text(a, 18, true, 0xFFFFFFFF);
            badgeDistance.setGravity(Gravity.CENTER);
            badgeDistance.setMinWidth(dp(a, 64));   // the badge keeps its width as the metres count down
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (vertical) dl.topMargin = dp(a, 2);
            else dl.leftMargin = dp(a, 4);
            row.addView(badgeDistance, dl);
            // The limit as a round sign: white, red ring.
            badgeLimit = text(a, 11, true, 0xFF202124);
            badgeLimit.setGravity(Gravity.CENTER);
            badgeLimit.setIncludeFontPadding(false);
            GradientDrawable sign = new GradientDrawable();
            sign.setShape(GradientDrawable.OVAL);
            sign.setColor(0xFFFFFFFF);
            sign.setStroke(dp(a, 3), 0xFFEA4335);
            badgeLimit.setBackground(sign);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(dp(a, 28), dp(a, 28));
            if (vertical) ll.topMargin = dp(a, 4);
            else ll.leftMargin = dp(a, 6);
            row.addView(badgeLimit, ll);
            b.addView(row);
            // The bar of the last stretch: fills up to the camera.
            FrameLayout bar = new FrameLayout(a);
            GradientDrawable track = new GradientDrawable();
            track.setColor(0x40000000);
            track.setCornerRadius(dp(a, 3));
            bar.setBackground(track);
            View fill = new View(a);
            GradientDrawable ink = new GradientDrawable();
            ink.setColor(0xFF202124);
            ink.setCornerRadius(dp(a, 3));
            fill.setBackground(ink);
            bar.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 5));
            bl.topMargin = dp(a, 5);
            bar.setVisibility(View.GONE);
            b.addView(bar, bl);
            badgeBar = bar;
            badgeFill = fill;
            b.setOnClickListener(v -> badgeMenu(a, v));
            draggable(a, b, BlitzerDe.KEY_BADGE_X, BlitzerDe.KEY_BADGE_Y);
            b.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
            if (!placeMoved(lp, dm, BlitzerDe.BADGE_X, BlitzerDe.BADGE_Y)) {
                lp.rightMargin = dp(a, 12);
                lp.topMargin = badgeTop(dm);
            }
            decor.addView(b, lp);
            badge = new WeakReference<>(b);
            return b;
        } catch (Throwable t) {
            BlitzerDe.log("badge: " + t);
            return null;
        }
    }

    private static void badgeMenu(Activity a, View anchor) {
        BlitzerDe.Cam cam = BlitzerWarn.current();
        PopupMenu menu = new PopupMenu(a, anchor);
        Menu m = menu.getMenu();
        if (cam != null) m.add(0, 0, 0, BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam)).setEnabled(false);
        if (cam != null && !cam.hazard()) m.add(0, 1, 0, BlitzerDe.t("Vor diesem Blitzer nie mehr warnen", "Never warn about this camera"));
        m.add(0, 2, 0, BlitzerDe.t("Alle Warnungen 1 Stunde stumm", "Mute all warnings for an hour"));
        List<Object[]> route = BlitzerDe.routeList();
        if (!route.isEmpty()) m.add(0, 3, 0, BlitzerDe.t("Blitzer auf der Route (", "Cameras on the route (") + route.size() + ")");
        m.add(0, 4, 0, BlitzerDe.t("Abzeichen ausschalten", "Turn the badge off"));
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: if (cam != null) BlitzerWarn.mute(a, cam); break;
                case 2: BlitzerWarn.muteAll(a, 60); break;
                case 3: routeList(a); break;
                case 4:
                    BlitzerDe.set(a, BlitzerDe.KEY_BADGE, false);
                    android.widget.Toast.makeText(a, BlitzerDe.t("Abzeichen aus. Wieder an: Blitzer.de-Einstellungen",
                            "Badge off. On again: Blitzer.de settings"), android.widget.Toast.LENGTH_LONG).show();
                    break;
                default: break;
            }
            return true;
        });
        menu.show();
    }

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
        if (a == null || a.isFinishing() || !isMapsScreen(a)) return;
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
                for (View v : new View[]{card.get(), badge.get(), chip.get()}) if (v != null && v.getParent() != null) v.bringToFront();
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
            if (BlitzerDe.CHIP && chip.get() == null) {
                boolean vertical = BlitzerDe.CHIP_VERTICAL;
                LinearLayout c = new LinearLayout(a);
                c.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                c.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xE6202124);
                bg.setCornerRadius(dp(a, 18));
                bg.setStroke(dp(a, 1), 0xFF5F6368);
                c.setBackground(bg);
                c.setElevation(dp(a, 6));
                TextView main = text(a, 14, true, 0xFFFFFFFF);
                // Not single-line: that clips the last symbol at the screen's edge.
                main.setSingleLine(false);
                main.setMaxLines(vertical ? 9 : 3);
                main.setEllipsize(null);
                main.setGravity(Gravity.CENTER);
                main.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
                main.setContentDescription("Blitzer.de");
                main.setOnClickListener(v -> tapped(a));
                main.setOnLongClickListener(v -> {
                    chipMenu(a, v);
                    return true;
                });
                c.addView(main);
                draggable(a, main, c, BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
                // Top right: under the search bar and Maps' layers button, above the badge's place.
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
                if (!placeMoved(lp, dm, BlitzerDe.CHIP_X, BlitzerDe.CHIP_Y)) {
                    lp.rightMargin = dp(a, 10);
                    lp.topMargin = Math.round(dm.heightPixels * new float[]{0.29f, 0.50f, 0.66f}[BlitzerDe.CHIP_POS]);
                }
                decor.addView(c, lp);
                c.post(() -> keepOnScreen(c));
                chip = new WeakReference<>(c);
                chipMain = main;
                updateChip();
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
            BlitzerDe.log("map button: " + t);
        }
    }

    private static void updateChip() {
        TextView sb = searchButton.get();
        if (sb != null) {
            boolean show = BlitzerDe.searchable();
            if (show != (sb.getVisibility() == View.VISIBLE)) {
                sb.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) sb.post(() -> keepOnScreen(sb));
            }
        }
        LinearLayout box = chip.get();
        TextView c = chipMain;
        if (box == null || c == null) return;
        if (!BlitzerDe.MAP) {
            setChip(c, "📷 " + BlitzerDe.t("aus", "off"), 0xFF9AA0A6);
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
        if (alts != null && alts.length > 1 && !SpeedCameras.navigatingNow()) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < alts.length; i++) b.append(i == 0 ? "" : "/").append(alts[i]);
            parts.add(BlitzerDe.t("Routen ", "routes ") + b);
        }
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) parts.add("🔇");
        String text = android.text.TextUtils.join(BlitzerDe.CHIP_VERTICAL ? "\n" : " · ", parts);
        // What is going on: loading, up to date, paused for the request limit, offline.
        String load = BlitzerDe.loadLine();
        if (load != null) text += "\n" + load;
        setChip(c, text, 0xFFFFFFFF);
    }

    private static String chipText;
    private static int chipColor;

    /** The button's text and colour, only when they changed: a new text lays out the whole screen again. */
    private static void setChip(TextView c, String text, int color) {
        if (color != chipColor || c.getCurrentTextColor() != color) {
            chipColor = color;
            c.setTextColor(color);
        }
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

    private static void chipMenu(Activity a, View anchor) {
        PopupMenu menu = new PopupMenu(a, anchor);
        Menu m = menu.getMenu();
        m.add(0, 6, 0, BlitzerDe.t("In diesem Gebiet suchen", "Search this area"));
        m.add(0, 1, 0, BlitzerDe.MAP ? BlitzerDe.t("Blitzer auf der Karte ausblenden", "Hide cameras on the map")
                : BlitzerDe.t("Blitzer auf der Karte zeigen", "Show cameras on the map"));
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        m.add(0, 2, 0, muted ? BlitzerDe.t("Warnungen wieder an", "Warnings on again") : BlitzerDe.t("Warnungen 1 Stunde stumm", "Mute warnings for an hour"));
        List<Object[]> route = BlitzerDe.routeList();
        if (!route.isEmpty()) m.add(0, 3, 0, BlitzerDe.t("Blitzer auf der Route (", "Cameras on the route (") + route.size() + ")");
        m.add(0, 4, 0, BlitzerDe.t("Blitzer melden oder bestätigen …", "Report or confirm …"));
        m.add(0, 5, 0, BlitzerDe.t("Blitzer.de-Einstellungen", "Blitzer.de settings"));
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: BlitzerDe.set(a, BlitzerDe.KEY_MAP, !BlitzerDe.MAP); break;
                case 2: BlitzerWarn.muteAll(a, muted ? 0 : 60); break;
                case 3: routeList(a); break;
                case 4: report(a); break;
                case 5: a.startActivity(Screens.intent(a, CustomizationActivity.class).putExtra(CustomizationActivity.EXTRA_PAGE, CustomizationActivity.PAGE_BLITZER)); break;
                case 6: searchHere(a); break;
                default: break;
            }
            dataChanged();
            return true;
        });
        menu.show();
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
            items[i] = BlitzerDe.distance(d) + "  " + BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam)
                    + (cam.reported > 0 && !BlitzerDe.fixed(cam) ? " · " + BlitzerDe.ago(cam.reported) : "");
        }
        new AlertDialog.Builder(a)
                .setTitle(BlitzerDe.t("Blitzer auf der Route", "Cameras on the route"))
                .setItems(items, (dialog, which) -> {
                    if (SpeedCameras.navigatingNow()) return;
                    showOnMap(a, (BlitzerDe.Cam) route.get(which)[0]);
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
                            float fx = target.getLeft() / (float) parent.getWidth(), fy = target.getTop() / (float) parent.getHeight();
                            BlitzerDe.prefs(a).edit().putFloat(keyX, fx).putFloat(keyY, fy).apply();
                            if (BlitzerDe.KEY_BADGE_X.equals(keyX)) {
                                BlitzerDe.BADGE_X = fx;
                                BlitzerDe.BADGE_Y = fy;
                            } else if (BlitzerDe.KEY_SEARCH_X.equals(keyX)) {
                                BlitzerDe.SEARCH_X = fx;
                                BlitzerDe.SEARCH_Y = fy;
                            } else {
                                BlitzerDe.CHIP_X = fx;
                                BlitzerDe.CHIP_Y = fy;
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
        remove(card.get());
        card = new WeakReference<>(null);
        remove(chip.get());
        chip = new WeakReference<>(null);
        remove(searchButton.get());
        searchButton = new WeakReference<>(null);
        remove(badge.get());
        badge = new WeakReference<>(null);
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
