package org.ungoogled.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Blitzer.de on Maps' screen, drawn by us so it shows whatever Maps draws:
 *
 *  - the warning card, "🚓 420 m / Mobiler Blitzer · 50 km/h / Auf deiner Route · vor 12 Min. / Du: 62 km/h",
 *    counting down at every fix; a tap puts it away for that camera, a long press offers muting it for good,
 *    muting all warnings for an hour, or reporting;
 *  - the screen's edges blinking as a warning starts (the middle stays clear, touches go through);
 *  - the Blitzer button on the map, "📷 12 · 🛣 3": cameras in view (or around you) and on your route; its menu
 *    shows or hides the pins, mutes the warnings, lists the route's cameras, reports, opens the settings;
 *  - the overview (beta): cameras as counted bubbles when zoomed out, where Maps hides its place pins.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";

    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static WeakReference<LinearLayout> card = new WeakReference<>(null);
    private static WeakReference<TextView> chip = new WeakReference<>(null);
    private static WeakReference<Overview> overview = new WeakReference<>(null);
    private static TextView icon, distance, title, sub, speed;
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

    /** A setting changed: the card is built again next time, the button and the overview now. */
    static void settingsChanged() {
        BlitzerDe.MAIN.post(() -> {
            removeAll();
            Activity a = host.get();
            if (a != null) attachMapViews(a);
        });
    }

    private static long lastChipUpdate;
    private static boolean chipQueued;

    /** New data or a moved map: the button's counts (at most every 1.5 s) and the overview. */
    static void dataChanged() {
        BlitzerDe.MAIN.post(() -> {
            Overview o = overview.get();
            if (o != null) o.invalidate();
            if (chipQueued || chip.get() == null) return;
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
        distance.setText(Ahead.distance(metres, PowerSaving.miles()));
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
            if (BlitzerDe.CARD_POS == 2) lp.bottomMargin = Math.round(dm.heightPixels * 0.22f);
            else lp.topMargin = Math.round(dm.heightPixels * (BlitzerDe.CARD_POS == 1 ? 0.42f : 0.27f));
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

    // ---- the Blitzer button and the overview, on Maps' own screen ----------------------------

    private static boolean isMaps(Activity a) {
        return a != null && MAPS_ACTIVITY.equals(a.getClass().getName());
    }

    private static void attachMapViews(Activity a) {
        if (!isMaps(a) || !BlitzerDe.ON) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            if (BlitzerDe.OVERLAY && overview.get() == null) {
                Overview o = new Overview(a);
                decor.addView(o, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                overview = new WeakReference<>(o);
            }
            if (BlitzerDe.CHIP && chip.get() == null) {
                TextView c = new TextView(a);
                c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                c.setTextColor(0xFFFFFFFF);
                c.setTypeface(Typeface.DEFAULT_BOLD);
                c.setSingleLine(true);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xE6202124);
                bg.setCornerRadius(dp(a, 18));
                bg.setStroke(dp(a, 1), 0xFF5F6368);
                c.setBackground(bg);
                c.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
                c.setElevation(dp(a, 6));
                c.setContentDescription("Blitzer.de");
                c.setOnClickListener(v -> chipMenu(a, v));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
                lp.leftMargin = dp(a, 10);
                lp.topMargin = Math.round(dm.heightPixels * new float[]{0.18f, 0.55f, 0.70f}[BlitzerDe.CHIP_POS]);
                decor.addView(c, lp);
                chip = new WeakReference<>(c);
                updateChip();
            }
        } catch (Throwable t) {
            BlitzerDe.log("map button: " + t);
        }
    }

    private static void updateChip() {
        TextView c = chip.get();
        if (c == null) return;
        if (!BlitzerDe.MAP) {
            c.setText("📷 " + BlitzerDe.t("aus", "off"));
            return;
        }
        int[] n = BlitzerDe.counts();
        String text = "📷 " + (n[0] >= 0 ? n[0] : n[1]);
        if (n[2] > 0) text += " · 🛣️ " + n[2];
        int[] alts = BlitzerDe.alternativeCounts;
        if (alts != null && alts.length > 1 && !SpeedCameras.navigatingNow()) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < alts.length; i++) b.append(i == 0 ? "" : "/").append(alts[i]);
            text += " · " + BlitzerDe.t("Routen ", "routes ") + b;
        }
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) text += " · 🔇";
        c.setText(text);
    }

    private static void chipMenu(Activity a, View anchor) {
        PopupMenu menu = new PopupMenu(a, anchor);
        Menu m = menu.getMenu();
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
            items[i] = Ahead.distance(d, PowerSaving.miles()) + "  " + BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam)
                    + (cam.reported > 0 && cam.group != BlitzerDe.G_FIXED ? " · " + BlitzerDe.ago(cam.reported) : "");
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

    // ---- the overview (beta) ----------------------------------------------------------------

    /**
     * Cameras as counted bubbles when zoomed out (below zoom 12, where Maps hides its place pins), placed from
     * Maps' camera position with the map's middle as its target -- so roughly, hence beta; flat maps only.
     * Touches go through.
     */
    static final class Overview extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;

        Overview(Context c) {
            super(c);
            density = c.getResources().getDisplayMetrics().density;
            fill.setColor(0xE6202124);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(2 * density);
            label.setColor(0xFFFFFFFF);
            label.setTextAlign(Paint.Align.CENTER);
            label.setTextSize(12 * density);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            BlitzerDe.View v = BlitzerDe.currentView();
            if (!BlitzerDe.OVERLAY || !BlitzerDe.MAP || v == null || v.zoom >= 12f) return;
            if (!Float.isNaN(v.tilt) && v.tilt > 8f) return;
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            double world = 256 * Math.pow(2, v.zoom) * density;
            double cx = x(v.lng, world), cy = y(v.lat, world);
            double rad = Float.isNaN(v.bearing) ? 0 : Math.toRadians(-v.bearing);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            List<BlitzerDe.Cam> cams = BlitzerDe.inBox(v.lat - v.latSpan, v.lng - v.lngSpan, v.lat + v.latSpan, v.lng + v.lngSpan, 4000);
            float cell = 56 * density;
            Map<Long, int[]> cells = new HashMap<>();
            Map<Long, float[]> where = new HashMap<>();
            Map<Long, BlitzerDe.Cam> first = new HashMap<>();
            for (BlitzerDe.Cam cam : cams) {
                double dx = x(cam.lng, world) - cx, dy = y(cam.lat, world) - cy;
                float px = (float) (w / 2.0 + dx * cos - dy * sin), py = (float) (h / 2.0 + dx * sin + dy * cos);
                if (px < 0 || py < 0 || px > w || py > h) continue;
                long key = ((long) (px / cell)) << 32 | (long) (py / cell);
                int[] n = cells.get(key);
                if (n == null) {
                    cells.put(key, new int[]{1});
                    where.put(key, new float[]{px, py});
                    first.put(key, cam);
                } else {
                    n[0]++;
                    float[] p = where.get(key);
                    p[0] += (px - p[0]) / n[0];
                    p[1] += (py - p[1]) / n[0];
                }
            }
            for (Map.Entry<Long, int[]> e : cells.entrySet()) {
                float[] p = where.get(e.getKey());
                BlitzerDe.Cam cam = first.get(e.getKey());
                int n = e.getValue()[0];
                float r = (n > 1 ? 15 : 12) * density;
                ring.setColor(BlitzerWarn.color(cam));
                canvas.drawCircle(p[0], p[1], r, fill);
                canvas.drawCircle(p[0], p[1], r, ring);
                String t = n > 1 ? String.valueOf(n) : BlitzerDe.emojiOf(cam);
                canvas.drawText(t, p[0], p[1] + label.getTextSize() / 3, label);
            }
        }

        private static double x(double lng, double world) {
            return (lng + 180) / 360 * world;
        }

        private static double y(double lat, double world) {
            double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, lat))));
            return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * world;
        }
    }

    // ---- helpers ----------------------------------------------------------------------------

    private static void removeAll() {
        remove(card.get());
        card = new WeakReference<>(null);
        remove(chip.get());
        chip = new WeakReference<>(null);
        remove(overview.get());
        overview = new WeakReference<>(null);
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
