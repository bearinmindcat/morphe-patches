package org.ungoogled.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * The Blitzer.de camera ahead, as a card over Maps' screen -- in navigation, while just driving, at any zoom:
 *
 *     🚓  420 m
 *         Mobile speed trap · 50 km/h
 *         On your route · reported 12 min ago
 *
 * It comes up at the warning distance, counts down at every GPS fix and goes once the camera is passed.
 * A tap puts it away for that camera. It needs nothing of Maps' own map, so it works whatever Maps draws.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static WeakReference<LinearLayout> card = new WeakReference<>(null);
    private static TextView icon, distance, title, sub;
    /** The camera shown now, and one tapped away. */
    private static long showing, snoozed;

    /** From the lifecycle (main thread): [a] came to the front, or went away. */
    static void activity(Activity a, boolean resumed) {
        if (resumed) {
            if (host.get() != a) remove();
            host = new WeakReference<>(a);
        } else if (host.get() == a) {
            remove();
            host = new WeakReference<>(null);
        }
    }

    /** Main thread: shows or updates the card for camera [id], [metres] ahead. */
    static void show(long id, String emoji, String what, String details, double metres, boolean mobile) {
        if (id == snoozed) return;
        Activity a = host.get();
        if (a == null || a.isFinishing()) return;
        LinearLayout c = card.get();
        if (c == null || c.getParent() == null) c = build(a);
        if (c == null) return;
        showing = id;
        icon.setText(emoji);
        distance.setText(Ahead.distance(metres, PowerSaving.miles()));
        title.setText(what);
        sub.setText(details);
        sub.setVisibility(details == null || details.isEmpty() ? View.GONE : View.VISIBLE);
        ((GradientDrawable) c.getBackground()).setStroke(dp(a, 3), mobile ? 0xFFEA4335 : 0xFFFBBC04);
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

    /**
     * Main thread: the screen's edges blink three times in the camera's colour -- a frame only, so the
     * route in the middle stays in view, and touches go through to the map.
     */
    static void flash(boolean mobile) {
        Activity a = host.get();
        if (a == null || a.isFinishing()) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            View frame = new View(a);
            GradientDrawable edge = new GradientDrawable();
            edge.setColor(0x00000000);
            edge.setStroke(dp(a, 12), mobile ? 0xCCEA4335 : 0xCCFBBC04);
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
                    if (frame.getParent() instanceof ViewGroup) ((ViewGroup) frame.getParent()).removeView(frame);
                }
            });
            blink.start();
        } catch (Throwable t) {
            android.util.Log.w("UA", "blitzer.de: flash", t);
        }
    }

    private static LinearLayout build(Activity a) {
        remove();
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            LinearLayout c = new LinearLayout(a);
            c.setOrientation(LinearLayout.HORIZONTAL);
            c.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF2202124);
            bg.setCornerRadius(dp(a, 20));
            bg.setStroke(dp(a, 3), 0xFFEA4335);
            c.setBackground(bg);
            c.setPadding(dp(a, 14), dp(a, 10), dp(a, 18), dp(a, 10));
            c.setElevation(dp(a, 8));
            icon = text(a, 30, true, 0xFFFFFFFF);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.rightMargin = dp(a, 12);
            c.addView(icon, ip);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            distance = text(a, 24, true, 0xFFFFFFFF);
            title = text(a, 15, false, 0xFFFFFFFF);
            sub = text(a, 12, false, 0xFFBDC1C6);
            int max = Math.round(dm.widthPixels * 0.62f);
            title.setMaxWidth(max);
            sub.setMaxWidth(max);
            col.addView(distance);
            col.addView(title);
            col.addView(sub);
            c.addView(col);
            c.setOnClickListener(v -> {
                snoozed = showing;
                hide();
            });
            c.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            lp.leftMargin = dp(a, 12);
            // Below the turn card of navigation and the search bar of the map.
            lp.topMargin = Math.round(dm.heightPixels * 0.27f);
            decor.addView(c, lp);
            card = new WeakReference<>(c);
            return c;
        } catch (Throwable t) {
            android.util.Log.w("UA", "blitzer.de: banner", t);
            return null;
        }
    }

    private static void remove() {
        LinearLayout c = card.get();
        card = new WeakReference<>(null);
        if (c != null && c.getParent() instanceof ViewGroup) ((ViewGroup) c.getParent()).removeView(c);
    }

    private static TextView text(Activity a, int sp, boolean bold, int color) {
        TextView t = new TextView(a);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        return t;
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
