package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Blitzer.de on Maps' screen: one card over Maps' map (top right, or where it was dragged).
 *
 * It has one width -- its right edge and its width stay put, so it never creeps across the screen as its texts
 * change -- and grows only downwards, part by part, smoothly:
 *
 *  - always (when chosen): what matters now, in a line, and how fresh the data is, with a coloured dot. Looking at
 *    the map: the fixed and mobile cameras and the hazards in view; choosing a route: what lies on it
 *    ("Route: 📷 2 · ⛔ 1") and on the other routes; navigating: what comes next ("Nächstes: 📷 50 in 4,2 km"),
 *    or that the route is clear. Beside it a refresh button: it turns until the data is in, then shows ✓;
 *  - something ahead on the route, or a warning: its symbol, the metres counting down smoothly, its limit as a sign,
 *    what it is, since when, your speed (red when too fast); over the last metres the card takes the warning's colour
 *    and a bar fills up to it. The line below then says what comes after it. A new warning spreads the card over the
 *    screen for 5 seconds, then it is back at its own width, exactly where it was;
 *  - a closure on the chosen route: "⛔ Sperrung umfahren" (Steer plans around it);
 *  - a tap: a few actions (the shown one's details, the route's list, mute, search here, the pins on the map,
 *    report, settings), closing by themselves; a drag: elsewhere, kept.
 *
 * It steps away while a page of Maps' lies over the map (settings, the search, a sheet pulled up); it is dark and
 * see-through as it always was (or light, or as Maps is, by the setting); it fits itself to a turned screen; it
 * changes a text only when it changed (each new text can lay Maps' window out again). Besides: the screen's edges
 * blink as a warning starts and glow over the last metres; the search button at the top middle once the map looks
 * somewhere not loaded.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";
    /** How long a new warning spreads the card over the screen; how long the actions stay open by themselves. */
    private static final long BURST_MS = 5000, PANEL_MS = 10_000;

    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static WeakReference<CardView> box = new WeakReference<>(null);
    private static WeakReference<TextView> searchButton = new WeakReference<>(null);
    private static WeakReference<Glow> edge = new WeakReference<>(null);
    /** The card's own width: the width it always has, and goes back to after spreading. */
    private static int cardWidth;

    /** The warning (BlitzerWarn's card) and what lies ahead (its badge): kept, and drawn by [render]. */
    private static boolean alertOn, aheadOn, aTooFast;
    private static long alertId, aheadSeq;
    private static String aEmoji = "", aTitle = "", aSub = "", aSpeed, hEmoji = "";
    private static double aMetres, hMetres;
    private static int aColor, hLimit, hStretch, hColor, hStretchColor;
    /** The metres on the card, counting down smoothly between fixes. */
    private static android.animation.ValueAnimator counter;
    private static double shownMetres = -1;
    private static long shownFor;

    // ---- the API: warnings and what lies ahead ------------------------------------------------

    /**
     * Main thread: the warning for camera [id] ([id] -1: section control), [metres] ahead: the card opens with its
     * symbol, the metres counting down, what it is, more about it and your speed; a new one spreads the card for a
     * moment (or makes it pulse).
     */
    static void show(long id, String emoji, String what, String details, String speedLine, boolean tooFast, double metres, int color) {
        alertOn = true;
        alertId = id;
        aEmoji = emoji == null ? "" : emoji;
        aTitle = what == null ? "" : what;
        aSub = details == null ? "" : details;
        aSpeed = speedLine;
        aTooFast = tooFast;
        aMetres = metres;
        aColor = color;
        renderSoon();
    }

    /** Main thread: no warning (any more). */
    static void hide() {
        if (!alertOn) return;
        alertOn = false;
        renderSoon();
    }

    /**
     * Main thread: what lies ahead on the route, [metres] away, from up to 5 km ([vmax] above 0: its limit). Over the
     * last [stretch] metres the card turns [stretchColor] and a bar fills up to it; before that it is edged in the
     * camera's [color].
     */
    static void badge(String emoji, double metres, int vmax, int stretch, int color, int stretchColor) {
        String e = emoji == null ? "" : emoji;
        // Another one than before: shown at once (not counted down to), and the actions make room for it.
        if (!aheadOn || !e.equals(hEmoji) || metres > hMetres + 150) aheadSeq++;
        aheadOn = true;
        hEmoji = e;
        hMetres = metres;
        hLimit = vmax;
        hStretch = stretch;
        hColor = color;
        hStretchColor = stretchColor;
        renderSoon();
    }

    /** Main thread: nothing ahead (any more). */
    static void badgeHide() {
        if (!aheadOn) return;
        aheadOn = false;
        renderSoon();
    }

    private static boolean renderQueued;
    private static final Runnable RENDER = () -> {
        renderQueued = false;
        render();
    };

    /**
     * The card drawn once all of a fix's news is in: BlitzerWarn hands the badge and then the warning one after the
     * other, and drawn between them the card would show a mix of both (and lay the window out twice).
     */
    private static void renderSoon() {
        if (renderQueued) return;
        renderQueued = true;
        BlitzerDe.MAIN.post(RENDER);
    }

    /** A Waze alert ahead, on the card's line instead of what matters (blue, for 20 s). */
    private static String wazeLine;
    private static long wazeUntil;
    private static final Runnable WAZE_END = () -> {
        wazeUntil = 0;
        CardView b = box.get();
        if (b != null) line(b);
    };

    /**
     * Main thread, from WazeAlerts: Waze's alert [what] ([emoji]) is [metres] ahead -- on the card's line for 20
     * seconds, blue. False when no card shows it now (WazeAlerts then shows a note).
     */
    static boolean wazeAhead(String emoji, String what, double metres) {
        CardView b = box.get();
        if (b == null || covered || !BlitzerDe.CHIP || b.getParent() == null || b.getVisibility() != View.VISIBLE) return false;
        wazeLine = "🔵 " + emoji + " " + what + " · " + BlitzerDe.distance(metres);
        wazeUntil = SystemClock.uptimeMillis() + 20_000;
        BlitzerDe.MAIN.removeCallbacks(WAZE_END);
        BlitzerDe.MAIN.postDelayed(WAZE_END, 20_000);
        Trace.event("card: waze " + what + " in " + Math.round(metres) + " m");
        line(b);
        if (!isOpen(b.alert)) pulse(b);
        return true;
    }

    /** For the recording: what the card shows, where, how big. */
    static String state() {
        CardView b = box.get();
        if (b == null) return "keins";
        if (covered) return "verdeckt";
        String w = isOpen(b.alert) ? "offen " + b.distance.getText() : "zu";
        return w + (wide ? " breit" : "") + (panelOpen ? " aktionen" : "") + (isOpen(b.avoid) ? " umfahren" : "") + (isOpen(b.report) ? " melden" : "")
                + (b.dark ? " dunkel" : " hell") + " x=" + b.getLeft() + " y=" + b.getTop() + " w=" + b.getWidth()
                + " h=" + b.getHeight() + " soll=" + cardWidth;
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
            // A tap on a pin shows its details.
            if (isMaps(a) && BlitzerDe.ON) PinTaps.install(a);
        } else if (host.get() == a) {
            removeAll();
            host = new WeakReference<>(null);
        }
        NavPins.kick();
    }

    /** The settings the card was built from (its size, parts, place, language): another one builds it again. */
    private static String builtFor;

    private static String buildKey() {
        return BlitzerDe.ON + "|" + BlitzerDe.GERMAN + "|" + BlitzerDe.CARD_SIZE + "|" + BlitzerDe.CHIP_VERTICAL + "|"
                + BlitzerDe.SEARCH_BUTTON + "|" + BlitzerDe.CHIP + "|" + BlitzerDe.CARD + "|" + BlitzerDe.BADGE + "|"
                + BlitzerDe.AVOID_BUTTON + "|" + BlitzerDe.CHIP_X + "|" + BlitzerDe.CHIP_Y + "|" + BlitzerDe.SEARCH_X + "|"
                + BlitzerDe.SEARCH_Y + "|" + BlitzerDe.BADGE_POS;
    }

    /**
     * A setting changed: the card built again when it is built from it; else only drawn again, as it is (the pins'
     * switch in the actions, mute, the look and the opacity: the actions stay open, nothing flickers).
     */
    static void settingsChanged() {
        BlitzerDe.MAIN.post(() -> {
            Activity a = host.get();
            CardView b = box.get();
            if (a != null && b != null && b.getParent() != null && buildKey().equals(builtFor)) {
                b.setTag(null);
                lastChipUpdate = 0;
                render();
                updateChip();
                return;
            }
            removeAll();
            if (a != null) attachMapViews(a);
        });
    }

    private static long lastChipUpdate;
    private static boolean chipQueued;

    /** New data or a moved map: the line and what is going on, at most every 1.5 s. */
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

    // ---- the card's view ----------------------------------------------------------------------------

    /**
     * The card: the warning part (with a line under it), the line of what matters with the refresh button, the
     * "avoid the closure" button and the actions -- each part folding open and shut, the card's width fixed.
     */
    static final class CardView extends LinearLayout {
        final float scale;
        final LinearLayout alert, idle, panel;
        final TextView icon, distance, limit, title, sub, speed, refresh, main, status, avoid, report;
        final FrameLayout bar;
        final View fill, rule;
        final GradientDrawable speedPill;
        boolean dark, pill;

        CardView(Activity a, float scale) {
            super(a);
            this.scale = scale;
            setOrientation(VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(a, 18));
            setBackground(bg);
            setElevation(dp(a, 6));
            setPadding(dp(a, 12), dp(a, 9), dp(a, 12), dp(a, 9));
            setClickable(true);
            setLongClickable(false);
            setContentDescription("Blitzer.de");

            // The warning: symbol, metres and limit; what it is, more, your speed; the bar over the last metres.
            alert = new LinearLayout(a);
            alert.setOrientation(VERTICAL);
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            icon = text(a, 24 * scale, false);
            icon.setIncludeFontPadding(false);
            row.addView(icon);
            // The metres fill the row (a fixed width): counting down never lays the window out again.
            distance = text(a, 24 * scale, true);
            distance.setIncludeFontPadding(false);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            dl.leftMargin = dp(a, 8);
            row.addView(distance, dl);
            limit = text(a, 12 * scale, true);
            limit.setGravity(Gravity.CENTER);
            limit.setIncludeFontPadding(false);
            limit.setTextColor(0xFF202124);
            GradientDrawable sign = new GradientDrawable();
            sign.setShape(GradientDrawable.OVAL);
            sign.setColor(0xFFFFFFFF);
            sign.setStroke(Math.max(2, Math.round(dp(a, 3) * scale)), 0xFFEA4335);
            limit.setBackground(sign);
            int signSize = Math.round(dp(a, 32) * scale);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(signSize, signSize);
            ll.leftMargin = dp(a, 6);
            limit.setVisibility(GONE);
            row.addView(limit, ll);
            alert.addView(row);
            title = text(a, 15 * scale, true);
            title.setSingleLine(false);
            title.setMaxLines(2);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = dp(a, 5);
            title.setVisibility(GONE);
            alert.addView(title, tl);
            sub = text(a, 12 * scale, false);
            sub.setSingleLine(false);
            sub.setMaxLines(2);
            sub.setVisibility(GONE);
            alert.addView(sub, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            speed = text(a, 13 * scale, true);
            speedPill = new GradientDrawable();
            speedPill.setCornerRadius(dp(a, 10));
            speedPill.setColor(0xFFB3261E);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = dp(a, 2);
            speed.setVisibility(GONE);
            alert.addView(speed, sl);
            bar = new FrameLayout(a);
            GradientDrawable track = new GradientDrawable();
            track.setCornerRadius(dp(a, 3));
            bar.setBackground(track);
            fill = new View(a);
            GradientDrawable ink = new GradientDrawable();
            ink.setCornerRadius(dp(a, 3));
            fill.setBackground(ink);
            bar.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 5));
            bl.topMargin = dp(a, 7);
            bar.setVisibility(GONE);
            alert.addView(bar, bl);
            // The line under the warning folds away with it (no jump as it closes).
            rule = new View(a);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
            rl.topMargin = dp(a, 8);
            rl.bottomMargin = dp(a, 7);
            alert.addView(rule, rl);
            alert.setVisibility(GONE);
            addView(alert, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // What matters now: the refresh button, the line and the data's freshness.
            idle = new LinearLayout(a);
            idle.setOrientation(HORIZONTAL);
            idle.setGravity(Gravity.CENTER_VERTICAL);
            refresh = text(a, 17, true);
            refresh.setText("⟳");
            refresh.setGravity(Gravity.CENTER);
            refresh.setIncludeFontPadding(false);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            refresh.setBackground(ring);
            refresh.setContentDescription(BlitzerDe.t("Aktualisieren", "Refresh"));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(dp(a, 34), dp(a, 34));
            fl.rightMargin = dp(a, 10);
            idle.addView(refresh, fl);
            LinearLayout texts = new LinearLayout(a);
            texts.setOrientation(VERTICAL);
            main = text(a, 14, true);
            main.setSingleLine(false);
            main.setMaxLines(BlitzerDe.CHIP_VERTICAL ? 8 : 3);
            main.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(main, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            status = text(a, 12, false);
            status.setVisibility(GONE);
            texts.addView(status, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            idle.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            addView(idle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // A closure on the chosen route: one tap plans the route around it.
            avoid = text(a, 13, true);
            avoid.setGravity(Gravity.CENTER);
            avoid.setTextColor(0xFFFFFFFF);
            GradientDrawable p = new GradientDrawable();
            p.setCornerRadius(dp(a, 17));
            p.setColor(0xFFD93025);
            avoid.setBackground(p);
            avoid.setPadding(dp(a, 10), dp(a, 8), dp(a, 10), dp(a, 8));
            avoid.setVisibility(GONE);
            LinearLayout.LayoutParams avl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            avl.topMargin = dp(a, 9);
            addView(avoid, avl);

            // Held on the map: "Hier melden" for that spot, a few seconds (Report).
            report = text(a, 13, true);
            report.setGravity(Gravity.CENTER);
            report.setTextColor(0xFFFFFFFF);
            GradientDrawable rp = new GradientDrawable();
            rp.setCornerRadius(dp(a, 17));
            rp.setColor(0xFFE8710A);
            report.setBackground(rp);
            report.setPadding(dp(a, 10), dp(a, 8), dp(a, 10), dp(a, 8));
            report.setVisibility(GONE);
            LinearLayout.LayoutParams rpl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rpl.topMargin = dp(a, 9);
            addView(report, rpl);

            // The actions, a tap away (filled as they open).
            panel = new LinearLayout(a);
            panel.setOrientation(VERTICAL);
            panel.setVisibility(GONE);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.topMargin = dp(a, 6);
            addView(panel, pl);
        }

        /** The colours that do not depend on a warning, for a light or dark card. */
        void palette(boolean dark) {
            this.dark = dark;
            ((GradientDrawable) refresh.getBackground()).setColor(dark ? 0x29FFFFFF : 0x12000000);
            rule.setBackgroundColor(dark ? 0x2EFFFFFF : 0x1F000000);
        }

        int base() {
            return dark ? 0x202124 : 0xFFFFFF;
        }

        int ink() {
            return dark ? 0xFFFFFFFF : 0xFF202124;
        }

        int soft() {
            return dark ? 0xFFBDC1C6 : 0xFF5F6368;
        }

        /** Your speed's colour: within the limit, above it. */
        int ok() {
            return dark ? 0xFF81C995 : 0xFF188038;
        }

        int bad() {
            return dark ? 0xFFFF8A80 : 0xFFD93025;
        }

        static TextView text(Context a, float sp, boolean bold) {
            TextView t = new TextView(a);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
            return t;
        }
    }

    // ---- drawing the card ----------------------------------------------------------------------------

    /** The look: dark and see-through as it always was, light, or as Maps is (dark in its dark mode and while navigating). */
    private static boolean darkLook(Activity a) {
        int look = BlitzerDe.CARD_LOOK;
        if (look == 2) return false;
        if (look != 0) return true;
        if ((a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return true;
        return Gps.navigatingNow();
    }

    /** The look again when it changed (light or dark): its fixed colours, and the texts drawn again. */
    private static boolean paletteIfChanged(Activity a, CardView b) {
        boolean dark = darkLook(a);
        if (b.getTag() instanceof Boolean && (Boolean) b.getTag() == dark) return false;
        b.setTag(dark);
        b.palette(dark);
        return true;
    }

    private static int alpha() {
        return Math.round(255 * BlitzerDe.CARD_ALPHA_PERCENT[Math.max(0, Math.min(BlitzerDe.CARD_ALPHA_PERCENT.length - 1, BlitzerDe.CARD_ALPHA))] / 100f);
    }

    /** Whether the avoid button is up (it alone keeps the card on the screen too). */
    private static boolean avoidOn;
    /** The spot held on the map ("Hier melden" in the card until reportUntil, uptime); null when none. */
    private static double[] reportAt;
    private static boolean reportOn;
    /** The warning the card last spread (or pulsed) for, and the item it shows (the actions close for a new one). */
    private static long burstFor = Long.MIN_VALUE, itemShown = Long.MIN_VALUE;

    /** Draws the card from what is kept; never throws into Maps (whatever goes wrong is logged). */
    private static void render() {
        try {
            renderNow();
        } catch (Throwable t) {
            BlitzerDe.log("card: " + t);
        }
    }

    /** Draws the card from what is kept: the warning part when one is on, the line below when chosen. */
    private static void renderNow() {
        Activity a = host.get();
        CardView b = box.get();
        if (a == null || b == null || b.getParent() == null) return;
        if (covered) {
            show(b, View.GONE);
            return;
        }
        if (paletteIfChanged(a, b)) chipText = null;
        boolean alert = alertOn && BlitzerDe.CARD, ahead = aheadOn && BlitzerDe.BADGE;
        boolean warn = alert || ahead, line = BlitzerDe.CHIP;
        if (!warn && !line && !avoidOn && !reportOn) {
            show(b, View.GONE);
            return;
        }
        show(b, View.VISIBLE);
        show(b.idle, line ? View.VISIBLE : View.GONE);
        show(b.rule, line ? View.VISIBLE : View.GONE);
        GradientDrawable bg = (GradientDrawable) b.getBackground();
        if (!warn) {
            boolean closed = setOpen(b.alert, false);
            if (wide) setWide(false, false);
            burstFor = Long.MIN_VALUE;
            itemShown = Long.MIN_VALUE;
            bg.setColor((alpha() << 24) | b.base());
            bg.setStroke(dp(a, 1), b.dark ? 0x40FFFFFF : 0x24000000);
            inkAll(b, b.ink(), b.soft());
            shownMetres = -1;
            if (counter != null) counter.cancel();
            if (closed) line(b);
            b.setContentDescription("Blitzer.de: " + b.main.getText());
            return;
        }
        boolean same = alert && ahead && Math.abs(aMetres - hMetres) < 1;
        double metres = alert ? aMetres : hMetres;
        int color = alert ? aColor : hColor;
        long item = alert ? alertId : Long.MIN_VALUE + aheadSeq;
        put(b.icon, alert ? aEmoji : hEmoji);
        put(b.title, alert ? aTitle : "");
        show(b.title, alert && !aTitle.isEmpty() ? View.VISIBLE : View.GONE);
        put(b.sub, alert ? aSub : "");
        show(b.sub, alert && !aSub.isEmpty() ? View.VISIBLE : View.GONE);
        put(b.speed, alert && aSpeed != null ? aSpeed : "");
        show(b.speed, alert && aSpeed != null ? View.VISIBLE : View.GONE);
        int vmax = ahead && (!alert || same) && BlitzerDe.BADGE_LIMIT ? hLimit : 0;
        put(b.limit, vmax > 0 ? String.valueOf(vmax) : "");
        show(b.limit, vmax > 0 ? View.VISIBLE : View.GONE);
        // The last stretch before it: in its colour, a bar filling up to it.
        boolean last = ahead && (!alert || same) && hStretch > 0 && hMetres <= hStretch;
        if (last) {
            int ink = whiteReads(hStretchColor) ? 0xFFFFFFFF : 0xFF202124;
            bg.setColor((hStretchColor & 0x00FFFFFF) | 0xF2000000);
            bg.setStroke(dp(a, 2), ink == 0xFFFFFFFF ? 0xCCFFFFFF : 0x66000000);
            ((GradientDrawable) b.bar.getBackground()).setColor(ink == 0xFFFFFFFF ? 0x55FFFFFF : 0x33000000);
            ((GradientDrawable) b.fill.getBackground()).setColor(ink);
            b.rule.setBackgroundColor(ink == 0xFFFFFFFF ? 0x55FFFFFF : 0x33000000);
            show(b.bar, View.VISIBLE);
            inkAll(b, ink, ink);
        } else {
            bg.setColor((alpha() << 24) | b.base());
            bg.setStroke(dp(a, alert ? 3 : 2), color);
            b.rule.setBackgroundColor(b.dark ? 0x2EFFFFFF : 0x1F000000);
            show(b.bar, View.GONE);
            inkAll(b, b.ink(), b.soft());
        }
        // Your speed: green or red; too fast on the coloured last stretch, white on a red pill.
        boolean pill = last && aTooFast;
        if (pill != b.pill) {
            b.pill = pill;
            b.speed.setBackground(pill ? b.speedPill : null);
            int h = pill ? dp(a, 8) : 0, v = pill ? dp(a, 2) : 0;
            b.speed.setPadding(h, v, h, v);
        }
        inkOf(b.speed, pill ? 0xFFFFFFFF : last ? b.distance.getCurrentTextColor() : aTooFast ? b.bad() : b.ok());
        boolean opened = setOpen(b.alert, true);
        if (item != itemShown) {
            itemShown = item;
            if (panelOpen) setPanel(false);
        }
        // A new warning: over the screen's width for 5 seconds, then back to its own width (or a pulse instead).
        if (alert && alertId != burstFor) {
            burstFor = alertId;
            if (BlitzerDe.CARD_BURST) setWide(true, true);
            else pulse(b);
        }
        count(metres, item, last ? hStretch : 0);
        if (opened) line(b);
        b.setContentDescription("Blitzer.de: " + (alert ? aTitle + ", " : "") + BlitzerDe.distance(metres));
    }

    /** The card grows for a moment and back, from its top right corner. */
    private static void pulse(CardView b) {
        b.animate().cancel();
        b.setScaleX(1f);
        b.setScaleY(1f);
        b.setPivotX(b.getWidth());
        b.setPivotY(0);
        b.animate().scaleX(1.06f).scaleY(1.06f).setDuration(140).withEndAction(() ->
                b.animate().scaleX(1f).scaleY(1f).setDuration(220).start()).start();
    }

    /** The texts' colours: the warning's and the line's. */
    private static void inkAll(CardView b, int ink, int soft) {
        inkOf(b.icon, ink);
        inkOf(b.distance, ink);
        inkOf(b.title, ink);
        inkOf(b.main, ink);
        inkOf(b.refresh, ink);
        inkOf(b.sub, soft);
        inkOf(b.status, soft);
    }

    /** The line and the data's freshness; never throws into Maps. */
    private static void updateChip() {
        try {
            updateChipNow();
        } catch (Throwable t) {
            BlitzerDe.log("card line: " + t);
        }
    }

    /** The line and the data's freshness, for what is going on: the map, the route being chosen, the drive. */
    private static void updateChipNow() {
        TextView sb = searchButton.get();
        if (sb != null) {
            boolean show = !covered && BlitzerDe.searchable();
            if (show != (sb.getVisibility() == View.VISIBLE)) {
                sb.setVisibility(show ? View.VISIBLE : View.GONE);
                if (show) sb.post(() -> keepOnScreen(sb));
            }
        }
        Activity a = host.get();
        CardView b = box.get();
        if (a == null || b == null) return;
        if (paletteIfChanged(a, b)) render();
        line(b);
        updateAvoid();
    }

    /** The line of what matters and the freshness under it, written again (each only when it changed). */
    private static void line(CardView b) {
        try {
            setChip(b.main, mainLine(b));
            setStatus(b, statusLine());
        } catch (Throwable t) {
            BlitzerDe.log("card line: " + t);
        }
        if (!isOpen(b.alert)) b.setContentDescription("Blitzer.de: " + b.main.getText());
    }

    /** The line of what matters now. */
    private static CharSequence mainLine(CardView b) {
        if (!BlitzerDe.ON) return "Blitzer.de " + BlitzerDe.t("aus", "off");
        if (wazeLine != null && SystemClock.uptimeMillis() < wazeUntil) return wazeLine;
        if (!BlitzerDe.MAP) return "📷 " + BlitzerDe.t("Pins aus · antippen", "pins off · tap");
        String sep = BlitzerDe.CHIP_VERTICAL ? "\n" : " · ";
        boolean navigating = Gps.navigatingNow();
        boolean choosing = !navigating && Steer.canAvoid() && BlitzerDe.routeLive();
        if (!navigating && !choosing) return around(sep);
        List<Object[]> route = BlitzerDe.routeList();
        if (navigating) {
            if (!BlitzerDe.routeLive()) return around(sep);
            // The warning shows one: the line tells what comes after it.
            boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
            double past = showing ? (alertOn && BlitzerDe.CARD ? aMetres : hMetres) + 30 : -1;
            List<Object[]> next = new ArrayList<>();
            for (Object[] o : route) if ((Double) o[1] > past) next.add(o);
            if (next.isEmpty()) {
                return showing ? BlitzerDe.t("Danach frei", "Clear after that") : "✓ " + BlitzerDe.t("Route frei", "Route clear");
            }
            BlitzerDe.Cam cam = (BlitzerDe.Cam) next.get(0)[0];
            String what = BlitzerDe.emojiOf(cam) + (cam.vmax > 0 && !cam.hazard() ? " " + cam.vmax : "")
                    + BlitzerDe.t(" in ", " in ") + BlitzerDe.distance((Double) next.get(0)[1]);
            String more = next.size() > 1 ? sep + BlitzerDe.t("dann noch " + (next.size() - 1), "then " + (next.size() - 1) + " more") : "";
            // Short enough for one line of the card: "Nächstes: 📷 50 in 4,2 km".
            return (showing ? BlitzerDe.t("Danach: ", "Then: ") : BlitzerDe.t("Nächstes: ", "Next: ")) + what + more;
        }
        // Choosing a route: what lies on it (cameras, closures, roadworks, the rest), then on the other routes offered.
        int cams = 0, closures = 0, works = 0, hazards = 0;
        for (Object[] o : route) {
            BlitzerDe.Cam cam = (BlitzerDe.Cam) o[0];
            if (!cam.hazard()) cams++;
            else if ("closure".equals(cam.code)) {
                if (BlitzerDe.applies(cam)) closures++;
            } else if ("22".equals(cam.code) || "26".equals(cam.code)) works++;
            else hazards++;
        }
        StringBuilder s = new StringBuilder(BlitzerDe.t("Route: ", "Route: "));
        s.append("📷 ").append(cams);
        if (closures > 0) s.append(sep).append("⛔ ").append(closures);
        if (works > 0) s.append(sep).append("🚧 ").append(works);
        if (hazards > 0) s.append(sep).append("⚠️ ").append(hazards);
        if (!BlitzerDe.routeLoaded()) s.append(" …");
        int[] alts = BlitzerDe.alternativeCounts;
        if (alts != null && alts.length > 1) {
            s.append('\n').append(BlitzerDe.t("Andere Routen: ", "Other routes: "));
            for (int i = 1; i < alts.length; i++) s.append(i == 1 ? "" : " · ").append("📷 ").append(alts[i]);
        }
        return s.toString();
    }

    /** The cameras (fixed and mobile apart) and hazards in view -- or around you while the view is not known. */
    private static String around(String sep) {
        int[] n = BlitzerDe.counts();
        boolean inView = n[0] >= 0;
        List<String> parts = new ArrayList<>();
        if (BlitzerDe.BY_KIND) {
            parts.add("📷 " + Math.max(0, inView ? n[0] : n[1]));
        } else {
            int all = Math.max(0, inView ? n[0] : n[1]), fixed = Math.max(0, Math.min(all, inView ? n[3] : n[4]));
            parts.add(BlitzerDe.EMOJI_FIXED + " " + fixed);
            parts.add(BlitzerDe.EMOJI_MOBILE + " " + (all - fixed));
        }
        if (BlitzerDe.HAZARDS != 0 && n.length > 5 && n[5] > 0) parts.add("⚠️ " + n[5]);
        if (WazeAlerts.ON && WazeAlerts.MAP) {
            int w = WazeAlerts.shownCount();
            if (w > 0) parts.add("🔵 " + w);
        }
        return TextUtils.join(sep, parts);
    }

    /**
     * The line under it: muted until when, else how fresh what the card shows is (BlitzerDe.freshness) -- green
     * "aktuell" only when all of it was downloaded whole within two minutes; yellow with the time of its oldest part,
     * or where Blitzer.de still groups points; blue while loading; red offline.
     */
    private static CharSequence statusLine() {
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            return dot(0xFFF9AB00, "🔇 " + BlitzerDe.t("stumm bis ", "muted until ") + BlitzerDe.clock(BlitzerDe.MUTED_UNTIL));
        }
        long[] f = BlitzerDe.freshness();
        long now = System.currentTimeMillis();
        switch ((int) f[0]) {
            case BlitzerDe.FRESH_NOW:
                return dot(0xFF34A853, BlitzerDe.t("aktuell", "up to date"));
            case BlitzerDe.FRESH_OLDER:
                return dot(0xFFF9AB00, BlitzerDe.t("Stand ", "as of ") + BlitzerDe.clock(f[1]));
            case BlitzerDe.FRESH_LOADING:
                return dot(0xFF4285F4, BlitzerDe.t("lädt …", "loading …"));
            case BlitzerDe.FRESH_PARTLY:
                return dot(0xFFF9AB00, BlitzerDe.t("nicht alles geladen – näher heran", "not all loaded – zoom in"));
            case BlitzerDe.FRESH_FAR:
                return dot(0xFF9AA0A6, BlitzerDe.t("zum Laden näher heranzoomen", "zoom in to load"));
            case BlitzerDe.FRESH_LIMIT:
            case BlitzerDe.FRESH_OFFLINE: {
                long sec = Math.max(1, (f[1] - now + 999) / 1000);
                String in = sec < 60 ? sec + " s" : (sec + 59) / 60 + " min";
                return f[0] == BlitzerDe.FRESH_LIMIT ? dot(0xFFF9AB00, BlitzerDe.t("Limit, weiter in ", "limit, again in ") + in)
                        : dot(0xFFEA4335, BlitzerDe.t("offline, neu in ", "offline, again in ") + in);
            }
            default:
                return "";
        }
    }

    private static CharSequence dot(int color, String text) {
        SpannableStringBuilder s = new SpannableStringBuilder("● ").append(text);
        s.setSpan(new ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** Until when the refresh's result stays on the line under it. */
    private static long statusHold;

    private static void setStatus(CardView b, CharSequence text) {
        if (SystemClock.uptimeMillis() < statusHold) return;
        CharSequence t = text == null ? "" : text;
        if (!TextUtils.equals(b.status.getText(), t) || !sameDot(b.status.getText(), t)) b.status.setText(t);
        show(b.status, t.length() == 0 ? View.GONE : View.VISIBLE);
    }

    /** Whether two lines' dots have one colour (the same words can come in another colour). */
    private static boolean sameDot(CharSequence x, CharSequence y) {
        return dotColor(x) == dotColor(y);
    }

    private static int dotColor(CharSequence s) {
        if (!(s instanceof Spanned)) return 0;
        ForegroundColorSpan[] spans = ((Spanned) s).getSpans(0, 1, ForegroundColorSpan.class);
        return spans.length == 0 ? 0 : spans[0].getForegroundColor();
    }

    private static CharSequence chipText;

    /** The line's text, only when it changed: a new text can lay out the whole window again. */
    private static void setChip(TextView c, CharSequence text) {
        if (chipText != null && TextUtils.equals(chipText, text) && TextUtils.equals(c.getText(), text)) return;
        chipText = text;
        c.setText(text);
    }

    // ---- the parts: folding open and shut, the width ------------------------------------------------

    private static final WeakHashMap<View, android.animation.ValueAnimator> FOLDS = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> OPEN = new WeakHashMap<>();

    /** Whether [part] is open, or opening. */
    private static boolean isOpen(View part) {
        Boolean open = OPEN.get(part);
        return open != null ? open : part.getVisibility() == View.VISIBLE;
    }

    /** [part] opening or closing, unless it already is (or is on its way there); true when it changed. */
    private static boolean setOpen(View part, boolean open) {
        if (isOpen(part) == open) return false;
        OPEN.put(part, open);
        fold(part, open);
        return true;
    }

    /**
     * [part] opening ([open]) or closing: its height grows from nothing to what it needs (or back) and it fades in
     * (or out), so the card grows and shrinks smoothly, downwards from its top -- never sideways.
     */
    private static void fold(View part, boolean open) {
        android.animation.ValueAnimator running = FOLDS.remove(part);
        if (running != null) running.cancel();
        ViewGroup.LayoutParams lp = part.getLayoutParams();
        int from = part.getVisibility() != View.VISIBLE ? 0 : lp.height >= 0 ? lp.height : part.getHeight();
        int to = 0;
        if (open) {
            part.measure(View.MeasureSpec.makeMeasureSpec(innerWidth(part), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            to = part.getMeasuredHeight();
        }
        lp.height = from;
        part.setLayoutParams(lp);
        // Opening from nothing: it fades in from clear; otherwise from where it is now.
        if (open && (from == 0 || part.getVisibility() != View.VISIBLE)) part.setAlpha(0f);
        part.setVisibility(View.VISIBLE);
        final int end = to;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofInt(from, to);
        anim.setDuration(open ? 240 : 180);
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator());
        float alphaFrom = part.getAlpha();
        anim.addUpdateListener(an -> {
            ViewGroup.LayoutParams l = part.getLayoutParams();
            l.height = (Integer) an.getAnimatedValue();
            part.setLayoutParams(l);
            float f = an.getAnimatedFraction();
            part.setAlpha(end == 0 ? alphaFrom * (1f - f) : alphaFrom + (1f - alphaFrom) * f);
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                FOLDS.remove(part);
                ViewGroup.LayoutParams l = part.getLayoutParams();
                l.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                part.setLayoutParams(l);
                part.setAlpha(1f);
                if (end == 0) part.setVisibility(View.GONE);
            }
        });
        FOLDS.put(part, anim);
        anim.start();
    }

    /** The width a part of the card has inside it (the card's, without its padding). */
    private static int innerWidth(View part) {
        View card = part.getParent() instanceof View ? (View) part.getParent() : null;
        int w = card != null && card.getWidth() > 0 ? card.getWidth() : cardWidth;
        int pad = card != null ? card.getPaddingLeft() + card.getPaddingRight() : dp(part.getContext(), 24);
        return Math.max(1, w - pad);
    }

    private static boolean wide;
    private static android.animation.ValueAnimator widener;
    private static final Runnable NARROW = () -> setWide(false, false);

    /**
     * The card over the screen's width ([on]), or back to its own width -- its right edge staying where it is, so it
     * is exactly where it was afterwards. [auto]: for 5 seconds (a new warning), else until tapped again.
     */
    private static void setWide(boolean on, boolean auto) {
        try {
            setWideNow(on, auto);
        } catch (Throwable t) {
            BlitzerDe.log("card width: " + t);
        }
    }

    private static void setWideNow(boolean on, boolean auto) {
        CardView b = box.get();
        if (b == null || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        View parent = (View) b.getParent();
        if (parent == null || parent.getWidth() == 0) return;
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        if (on && auto) BlitzerDe.MAIN.postDelayed(NARROW, BURST_MS);
        if (on == wide) return;
        wide = on;
        Trace.event("card " + (on ? "wide" : "narrow") + (auto ? " (5 s)" : ""));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        anchorRight(b, lp, parent);
        int from = lp.width > 0 ? lp.width : b.getWidth() > 0 ? b.getWidth() : cardWidth;
        int to = on ? Math.max(cardWidth, parent.getWidth() - lp.rightMargin - dp(b.getContext(), 8)) : cardWidth;
        if (widener != null) widener.cancel();
        widener = android.animation.ValueAnimator.ofInt(from, to);
        widener.setDuration(280);
        widener.setInterpolator(new android.view.animation.DecelerateInterpolator());
        widener.addUpdateListener(an -> {
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
            l.width = (Integer) an.getAnimatedValue();
            b.setLayoutParams(l);
        });
        final int end = to;
        widener.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator an) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                if (cancelled) return;
                FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
                l.width = end;
                b.setLayoutParams(l);
            }
        });
        widener.start();
    }

    /** A card kept by its left side (moved by a finger just now): from now on by its right edge, where it is. */
    private static void anchorRight(View b, FrameLayout.LayoutParams lp, View parent) {
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) return;
        lp.rightMargin = Math.max(0, parent.getWidth() - b.getRight());
        lp.leftMargin = 0;
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        b.setLayoutParams(lp);
    }

    // ---- the actions, a tap away --------------------------------------------------------------------

    private static boolean panelOpen;
    private static final Runnable PANEL_CLOSE = () -> setPanel(false);

    /** The actions opening (filled for what is going on now) or closing; they close by themselves after 10 s. */
    private static void setPanel(boolean open) {
        try {
            setPanelNow(open);
        } catch (Throwable t) {
            panelOpen = false;
            BlitzerDe.log("card actions: " + t);
        }
    }

    private static void setPanelNow(boolean open) {
        Activity a = host.get();
        CardView b = box.get();
        BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
        if (a == null || b == null) {
            panelOpen = false;
            return;
        }
        panelOpen = open;
        if (open) {
            fillPanel(a, b);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, PANEL_MS);
        }
        setOpen(b.panel, open);
    }

    private static void fillPanel(Activity a, CardView b) {
        b.panel.removeAllViews();
        View top = new View(a);
        top.setBackgroundColor(b.dark ? 0x2EFFFFFF : 0x1F000000);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
        tl.bottomMargin = dp(a, 2);
        b.panel.addView(top, tl);
        // What the card shows now: its details, and never again (a camera).
        BlitzerDe.Cam cam = isOpen(b.alert) && (alertOn || aheadOn) ? BlitzerWarn.current() : null;
        if (cam != null) {
            action(a, b, "ℹ️ " + BlitzerDe.t("Details: ", "Details: ") + BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam), () -> Details.show(a, cam));
            if (!cam.hazard()) action(a, b, "🚫 " + BlitzerDe.t("Vor diesem Blitzer nie mehr warnen", "Never warn about this camera"), () -> BlitzerWarn.mute(a, cam));
        }
        List<Object[]> route = BlitzerDe.routeList();
        if (!route.isEmpty()) {
            action(a, b, "📋 " + BlitzerDe.t("Auf der Route", "On the route") + " (" + route.size() + ")", () -> routeList(a));
        }
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        action(a, b, muted ? "🔔 " + BlitzerDe.t("Warnungen wieder an", "Warnings on again") : "🔇 " + BlitzerDe.t("1 Stunde stumm", "Mute for an hour"),
                () -> BlitzerWarn.muteAll(a, muted ? 0 : 60));
        if (!Gps.navigatingNow() && BlitzerDe.MAP) action(a, b, "🔍 " + BlitzerDe.t("In diesem Gebiet suchen", "Search this area"), () -> searchHere(a));
        pinsRow(a, b);
        action(a, b, "📣 " + BlitzerDe.t("Melden (wo ich bin)", "Report (where I am)"), () -> Report.here(a));
        action(a, b, "⚙️ " + BlitzerDe.t("Einstellungen", "Settings"), () -> BlitzerSettings.open(a, null));
    }

    private static TextView action(Activity a, CardView b, String label, Runnable run) {
        TextView t = CardView.text(a, 14, false);
        t.setText(label);
        t.setTextColor(b.ink());
        t.setPadding(dp(a, 4), dp(a, 9), dp(a, 4), dp(a, 9));
        ripple(a, t);
        t.setOnClickListener(v -> {
            setPanel(false);
            try {
                run.run();
            } catch (Throwable e) {
                BlitzerDe.log("card action: " + e);
            }
            dataChanged();
        });
        b.panel.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    /** "Blitzer auf der Karte" with its switch: the actions stay open, so the switch is seen moving. */
    private static void pinsRow(Activity a, CardView b) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(a, 4), dp(a, 2), 0, dp(a, 2));
        ripple(a, row);
        TextView label = CardView.text(a, 14, false);
        label.setText("📍 " + BlitzerDe.t("Blitzer auf der Karte", "Cameras on the map"));
        label.setTextColor(b.ink());
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch sw = new android.widget.Switch(a);
        sw.setChecked(BlitzerDe.MAP);
        sw.setContentDescription(BlitzerDe.t("Blitzer auf der Karte", "Cameras on the map"));
        sw.setOnCheckedChangeListener((s, on) -> {
            BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, PANEL_MS);
            if (on == BlitzerDe.MAP) return;
            BlitzerDe.set(a, BlitzerDe.KEY_MAP, on);
            lastChipUpdate = 0;
            dataChanged();
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        b.panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void ripple(Activity a, View v) {
        TypedValue r = new TypedValue();
        if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, r, true) && r.resourceId != 0) v.setBackgroundResource(r.resourceId);
    }

    // ---- the buttons -------------------------------------------------------------------------------

    private static android.animation.ObjectAnimator spin;

    /**
     * The refresh button: everything on the screen (at any zoom) and around you downloaded again now; it turns until
     * the downloads are done (or 20 s), then shows ✓ and the line under it the time.
     */
    private static void refreshTapped(Activity a) {
        if (!BlitzerDe.MAP) {
            BlitzerDe.set(a, BlitzerDe.KEY_MAP, true);
            android.widget.Toast.makeText(a, BlitzerDe.t("Blitzer eingeblendet", "Cameras shown"), android.widget.Toast.LENGTH_SHORT).show();
        }
        BlitzerDe.refreshNow();
        Trace.event("card: refresh tapped");
        CardView b = box.get();
        if (b == null) return;
        TextView r = b.refresh;
        if (spin != null) spin.cancel();
        r.setText("⟳");
        spin = android.animation.ObjectAnimator.ofFloat(r, View.ROTATION, 0f, 360f);
        spin.setDuration(800);
        spin.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        spin.setInterpolator(new android.view.animation.LinearInterpolator());
        spin.start();
        statusHold = 0;
        setStatus(b, dot(0xFF4285F4, BlitzerDe.t("aktualisiere, was du siehst …", "refreshing what you see …")));
        statusHold = SystemClock.uptimeMillis() + 25_000;
        long started = SystemClock.uptimeMillis();
        Runnable check = new Runnable() {
            @Override public void run() {
                if (box.get() != b) return;
                // Done once what the screen shows was downloaded after the tap (the live sync keeps the queue busy);
                // offline or at the limit it is not, and the line says why.
                long[] f = BlitzerDe.freshness();
                boolean failed = f[0] == BlitzerDe.FRESH_OFFLINE || f[0] == BlitzerDe.FRESH_LIMIT;
                boolean busy = !failed && (!BlitzerDe.refreshedSince(BlitzerDe.refreshAt) || f[0] == BlitzerDe.FRESH_LOADING);
                long took = SystemClock.uptimeMillis() - started;
                if (!failed && (busy || took < 800) && took < 20_000) {
                    BlitzerDe.MAIN.postDelayed(this, 400);
                    return;
                }
                if (spin != null) spin.cancel();
                r.setRotation(0f);
                // Green only when the freshness line itself says "aktuell" (all of it downloaded whole just now).
                boolean whole = !failed && !busy && f[0] == BlitzerDe.FRESH_NOW;
                r.setText(whole ? "✓" : "!");
                statusHold = 0;
                if (whole) {
                    setStatus(b, dot(0xFF34A853, BlitzerDe.t("gerade aktualisiert ", "just refreshed ") + BlitzerDe.clock(System.currentTimeMillis())));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else if (busy) {
                    setStatus(b, dot(0xFFF9AB00, BlitzerDe.t("noch nicht alles geladen", "not all loaded yet")));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else if (f[0] == BlitzerDe.FRESH_PARTLY) {
                    setStatus(b, dot(0xFFF9AB00, BlitzerDe.t("geladen, aber nicht alles – näher heran", "loaded, not all – zoom in")));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else {
                    setStatus(b, statusLine());   // offline, at the limit, still loading, or as of a time
                }
                BlitzerDe.MAIN.postDelayed(() -> { if (box.get() == b) r.setText("⟳"); }, 3000);
                lastChipUpdate = 0;
                dataChanged();
            }
        };
        BlitzerDe.MAIN.postDelayed(check, 400);
    }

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
        CardView b = box.get();
        if (b == null) return;
        TextView av = b.avoid;
        // Only with a route: the directions screen open, or navigating -- never on the plain map.
        boolean route = BlitzerDe.ON && BlitzerDe.AVOID_BUTTON && Steer.canAvoid();
        if (!route) Steer.dropIfGone();   // the route closed: what the button started ends with it
        boolean busy = route && Steer.avoidBusy();
        int closures = route ? BlitzerDe.closuresOnRoute() : 0;
        boolean on = !covered && (closures > 0 || busy);
        if (on) {
            put(av, busy ? "⏳ " + BlitzerDe.t("Umweg wird gesucht …", "Finding a way around …")
                    : "⛔ " + (closures == 1 ? BlitzerDe.t("Sperrung umfahren", "Avoid the closure")
                    : BlitzerDe.t(closures + " Sperrungen umfahren", "Avoid " + closures + " closures")));
            av.setEnabled(!busy);
            av.setAlpha(busy ? 0.75f : 1f);
        }
        if (on != avoidOn) {
            avoidOn = on;
            render();
        }
        setOpen(av, on);
    }

    /** How long "Hier melden" stays in the card after the map was held. */
    private static final long REPORT_MS = 8000;
    private static final Runnable REPORT_END = BlitzerBanner::clearReport;

    /**
     * Main thread, from PinTaps: the map was held at [lat], [lng] -- "📣 Hier melden" in the card for a few seconds
     * (the card comes up for it if it was hidden); held again elsewhere, that spot instead.
     */
    static boolean reportHere(Activity a, double lat, double lng) {
        CardView b = box.get();
        if (b == null || host.get() != a || covered || b.getParent() == null) return false;
        reportAt = new double[]{lat, lng};
        put(b.report, "📣 " + BlitzerDe.t("Hier melden", "Report here"));
        BlitzerDe.MAIN.removeCallbacks(REPORT_END);
        BlitzerDe.MAIN.postDelayed(REPORT_END, REPORT_MS);
        if (!reportOn) {
            reportOn = true;
            render();
        }
        setOpen(b.report, true);
        Trace.event(String.format(java.util.Locale.ROOT, "card: report here at %.5f,%.5f", lat, lng));
        return true;
    }

    /** "Hier melden" gone from the card (tapped, timed out, or Maps' screen went). */
    private static void clearReport() {
        BlitzerDe.MAIN.removeCallbacks(REPORT_END);
        reportAt = null;
        CardView b = box.get();
        if (b != null) setOpen(b.report, false);
        if (reportOn) {
            reportOn = false;
            render();
        }
    }

    // ---- the counting metres --------------------------------------------------------------------

    /** Sets a text only when it changed: every new text can lay the whole window out again (Maps' too). */
    private static void put(TextView v, CharSequence text) {
        if (v != null && !TextUtils.equals(v.getText(), text)) v.setText(text);
    }

    private static void show(View v, int visibility) {
        if (v != null && v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    private static void inkOf(TextView v, int color) {
        if (v != null && v.getCurrentTextColor() != color) v.setTextColor(color);
    }

    /**
     * The metres on the card: from one fix to the next they count down smoothly (about a second each), as does the
     * bar over the last [stretch] metres; another item, or a jump, shows at once.
     */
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
        CardView b = box.get();
        if (b == null) return;
        put(b.distance, BlitzerDe.distance(m));
        if (stretch > 0) {
            b.fill.setPivotX(0f);
            b.fill.setScaleX((float) Math.max(0.03, Math.min(1.0, 1.0 - m / stretch)));
        }
    }

    // ---- only over the map --------------------------------------------------------------------

    /** Whether a page of Maps' lies over the map (its settings, the search, a sheet pulled up): the card steps away. */
    private static boolean covered;

    /** For PinTaps: whether a page of Maps' lies over the map now (known while the card is there). */
    static boolean coveredNow() {
        return covered && box.get() != null;
    }

    /** Twice a second while the card is there, and as Maps lays its screen out anew: is the map still what shows? */
    private static final Runnable COVER = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            Activity a = host.get();
            if (a == null || box.get() == null) return;
            try {
                checkCovered(a);
            } catch (Throwable t) {
                BlitzerDe.log("card cover: " + t);
            }
            BlitzerDe.MAIN.postDelayed(this, 500);
        }
    };
    /** Every 5 s while the card is there: the freshness line again ("aktuell" turns into "Stand …" with no news too). */
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null) return;
            try {
                setStatus(b, statusLine());
                updateAvoid();
            } catch (Throwable t) {
                BlitzerDe.log("card tick: " + t);
            }
            BlitzerDe.MAIN.postDelayed(this, 5000);
        }
    };
    private static boolean coverSoon;
    /** After a new layout (a page opens or closes): looked at a moment later, once for a burst of layouts. */
    private static final Runnable COVER_SOON = () -> {
        coverSoon = false;
        Activity a = host.get();
        try {
            if (a != null && box.get() != null) checkCovered(a);
        } catch (Throwable t) {
            BlitzerDe.log("card cover: " + t);
        }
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
        if (now) {
            if (panelOpen) setPanel(false);
            if (wide) setWide(false, false);
            if (reportAt != null) clearReport();
        }
        render();
        TextView sb = searchButton.get();
        if (sb != null && now) sb.setVisibility(View.GONE);
        Glow g = edge.get();
        if (g != null && now) g.setVisibility(View.GONE);
        if (!now) {
            Glow lit = edge.get();
            if (lit != null && lit.lit) {
                lit.setAlpha(1f);
                lit.setVisibility(View.VISIBLE);
            }
            updateChip();
        }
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

    // ---- the edges: a blink as a warning starts, a glow over the last metres ----------------------------

    /**
     * Main thread: the screen's edges blink three times in [color] -- a frame only, so the route in the
     * middle stays in view, and touches go through to the map.
     */
    static void flash(int color) {
        Activity a = host.get();
        if (a == null || a.isFinishing() || covered) return;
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
            // The card and the button stay above it.
            View card = box.get();
            if (card != null && card.getParent() == decor) card.bringToFront();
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
                // The card and the button stay above it.
                View v = box.get();
                if (v != null && v.getParent() != null) v.bringToFront();
                View s = searchButton.get();
                if (s != null && s.getParent() != null) s.bringToFront();
            }
            g.tint(color);
            if (!g.lit) {
                g.lit = true;
                g.animate().cancel();
                if (covered) return;   // lit, shown once the map is back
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

    // ---- putting the card on Maps' screen ------------------------------------------------------

    private static boolean isMaps(Activity a) {
        return a != null && MAPS_ACTIVITY.equals(a.getClass().getName());
    }

    /** Any of Maps' own screens (navigation included), not one of ours such as the settings. */
    private static boolean isMapsScreen(Activity a) {
        return a != null && a.getClass().getName().startsWith("com.google.");
    }

    /** The card's width for a screen [screenW] wide: 240 dp (by the size chosen), at most 3/4 of the screen. */
    private static int widthFor(Context c, float scale, int screenW) {
        int want = Math.min(Math.round(dp(c, 240) * scale), Math.round(screenW * 0.74f));
        return Math.max(Math.min(dp(c, 196), screenW - dp(c, 16)), want);
    }

    /** The card's place when never moved: top right, under Maps' search bar and layers button. */
    private static void placeDefault(Context c, FrameLayout.LayoutParams lp, int screenH) {
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.leftMargin = 0;
        lp.bottomMargin = 0;
        lp.rightMargin = dp(c, 10);
        lp.topMargin = Math.round(screenH * BlitzerDe.BADGE_TOP[Math.max(0, Math.min(BlitzerDe.BADGE_TOP.length - 1, BlitzerDe.BADGE_POS))]);
    }

    /** The screen turned or the window changed size: the card's width and place worked out for it again. */
    private static final View.OnLayoutChangeListener RESIZED = (v, l, t, r, btm, ol, ot, or, ob) -> {
        if (r - l == or - ol && btm - t == ob - ot) return;
        BlitzerDe.MAIN.post(BlitzerBanner::fitToScreen);
    };

    private static void fitToScreen() {
        try {
            fitToScreenNow();
        } catch (Throwable t) {
            BlitzerDe.log("card fit: " + t);
        }
    }

    private static void fitToScreenNow() {
        CardView b = box.get();
        if (b == null || !(b.getParent() instanceof View) || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        View parent = (View) b.getParent();
        int w = parent.getWidth(), h = parent.getHeight();
        if (w == 0 || h == 0) return;
        int width = widthFor(b.getContext(), b.scale, w);
        if (widener != null) widener.cancel();
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        wide = false;
        cardWidth = width;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        lp.width = width;
        if (!placeCard(lp, w, h, BlitzerDe.CHIP_X, BlitzerDe.CHIP_Y)) placeDefault(b.getContext(), lp, h);
        b.setLayoutParams(lp);
        Trace.event("card fitted to " + w + "x" + h + ": w=" + width);
        b.post(() -> keepCardOnScreen(b));
    }

    private static void attachMapViews(Activity a) {
        if (!isMaps(a) || !BlitzerDe.ON) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            int screenW = decor.getWidth() > 0 ? decor.getWidth() : dm.widthPixels;
            int screenH = decor.getHeight() > 0 ? decor.getHeight() : dm.heightPixels;
            if ((BlitzerDe.CHIP || BlitzerDe.CARD || BlitzerDe.BADGE || BlitzerDe.AVOID_BUTTON) && box.get() == null) {
                float scale = new float[]{0.85f, 1f, 1.2f}[Math.max(0, Math.min(2, BlitzerDe.CARD_SIZE))];
                CardView c = new CardView(a, scale);
                // One width, always: it never creeps across the screen as its texts change.
                cardWidth = widthFor(a, scale, screenW);
                paletteIfChanged(a, c);
                c.refresh.setOnClickListener(v -> {
                    try {
                        refreshTapped(a);
                    } catch (Throwable t) {
                        BlitzerDe.log("card refresh: " + t);
                    }
                });
                c.avoid.setOnClickListener(v -> {
                    try {
                        avoidTapped(a);
                    } catch (Throwable t) {
                        BlitzerDe.log("card avoid: " + t);
                    }
                });
                c.report.setOnClickListener(v -> {
                    try {
                        double[] at = reportAt;
                        clearReport();
                        if (at != null) Report.at(a, at[0], at[1], false);
                    } catch (Throwable t) {
                        BlitzerDe.log("card report: " + t);
                    }
                });
                // A tap: the actions (with a warning on the card, its details first). No long press.
                c.setOnClickListener(v -> {
                    if (wide) setWide(false, false);
                    setPanel(!panelOpen);
                });
                draggable(a, c, BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
                if (!placeCard(lp, screenW, screenH, BlitzerDe.CHIP_X, BlitzerDe.CHIP_Y)) placeDefault(a, lp, screenH);
                covered = false;
                wide = false;
                avoidOn = false;
                reportOn = false;
                reportAt = null;
                burstFor = Long.MIN_VALUE;
                itemShown = Long.MIN_VALUE;
                panelOpen = false;
                chipText = null;
                statusHold = 0;
                decor.addView(c, lp);
                box = new WeakReference<>(c);
                builtFor = buildKey();
                c.post(() -> keepCardOnScreen(c));
                decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
                decor.addOnLayoutChangeListener(RESIZED);
                BlitzerDe.MAIN.postDelayed(COVER, 300);
                BlitzerDe.MAIN.postDelayed(TICK, 5000);
                updateChip();
                render();
            }
            // Its own button, top middle like Maps' own: "🔍 In diesem Gebiet suchen", once the map looks
            // somewhere not loaded.
            if (BlitzerDe.SEARCH_BUTTON && searchButton.get() == null) {
                TextView sb = CardView.text(a, 14, true);
                sb.setTextColor(0xFF1A73E8);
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
                if (!placeMoved(slp, screenW, screenH, BlitzerDe.SEARCH_X, BlitzerDe.SEARCH_Y)) slp.topMargin = Math.round(screenH * 0.16f);
                decor.addView(sb, slp);
                searchButton = new WeakReference<>(sb);
                updateChip();
            }
        } catch (Throwable t) {
            BlitzerDe.log("map card: " + t);
        }
    }

    /** The button's 🔍: Blitzer.de loads where the map looks. */
    private static void searchHere(Activity a) {
        boolean ok = BlitzerDe.searchHere();
        android.widget.Toast.makeText(a, ok ? BlitzerDe.t("Suche Blitzer in diesem Gebiet …", "Searching this area for cameras …")
                : BlitzerDe.t("Wo die Karte hinschaut, ist nicht bekannt", "Where the map looks is not known"), android.widget.Toast.LENGTH_SHORT).show();
        TextView sb = searchButton.get();
        if (ok && sb != null) sb.setVisibility(View.GONE);
    }

    /** The route's cameras and hazards, nearest first, in a sheet; a tap shows one's details. */
    static void routeList(Activity a) {
        List<Object[]> route = BlitzerDe.routeList();
        if (route.isEmpty()) {
            android.widget.Toast.makeText(a, BlitzerDe.t("Nichts auf der Route", "Nothing on the route"), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        Details.routeList(a, route);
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
                if (i.resolveActivity(a.getPackageManager()) == null) continue;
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

    // ---- moving the card and the button ---------------------------------------------------

    /**
     * [v] follows a finger once it moves (when moving is on) and remembers where it was left, as parts of the
     * screen in [keyX] and [keyY]; a tap without moving is a click, a long press the long click.
     */
    private static void draggable(Activity a, View v, String keyX, String keyY) {
        final int slop = android.view.ViewConfiguration.get(a).getScaledTouchSlop();
        final long longPress = android.view.ViewConfiguration.getLongPressTimeout();
        v.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moving, longDone;
            private Runnable pending;

            @Override
            public boolean onTouch(View view, android.view.MotionEvent e) {
                try {
                    return touch(view, e);
                } catch (Throwable t) {
                    BlitzerDe.log("card touch: " + t);
                    return false;
                }
            }

            private boolean touch(View view, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = view.getLeft();
                        startY = view.getTop();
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
                            // Moving a spread card: it is narrow again first, its right edge under the finger.
                            if (view == box.get() && wide) {
                                BlitzerDe.MAIN.removeCallbacks(NARROW);
                                if (widener != null) widener.cancel();
                                wide = false;
                                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                                startX = view.getRight() - cardWidth;
                                lp.width = cardWidth;
                                view.setLayoutParams(lp);
                            }
                        }
                        if (moving) moveTo(view, startX + Math.round(dx), startY + Math.round(dy));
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
                        View parent = (View) view.getParent();
                        if (parent != null && parent.getWidth() > 0 && parent.getHeight() > 0) {
                            boolean card = view == box.get();
                            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                            // The card keeps its right edge: it grows to the left and down, never off its place.
                            int left = lp.leftMargin, top = lp.topMargin;
                            float fx = (card ? left + cardWidth : left) / (float) parent.getWidth();
                            float fy = top / (float) parent.getHeight();
                            BlitzerDe.prefs(a).edit().putFloat(keyX, fx).putFloat(keyY, fy).apply();
                            if (!card) {
                                BlitzerDe.SEARCH_X = fx;
                                BlitzerDe.SEARCH_Y = fy;
                            } else {
                                BlitzerDe.CHIP_X = fx;
                                BlitzerDe.CHIP_Y = fy;
                                placeCard(lp, parent.getWidth(), parent.getHeight(), fx, fy);
                                view.setLayoutParams(lp);
                            }
                            if (box.get() != null) builtFor = buildKey();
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
        lp.rightMargin = Math.max(0, Math.min(Math.max(0, w - cardWidth), Math.round((1 - Math.min(1f, fx)) * w)));
        lp.topMargin = Math.max(0, Math.round(fy * h));
        return true;
    }

    /** A moved view's place: [fx],[fy] parts of the screen; false when it was never moved. */
    private static boolean placeMoved(FrameLayout.LayoutParams lp, int w, int h, float fx, float fy) {
        if (fx < 0 || fy < 0) return false;
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = Math.round(fx * w);
        lp.topMargin = Math.round(fy * h);
        lp.rightMargin = 0;
        return true;
    }

    /** Puts [view] at [x],[y] in its parent, all of it on screen. */
    private static void moveTo(View view, int x, int y) {
        View parent = (View) view.getParent();
        if (parent == null || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        int w = lp.width > 0 ? lp.width : view.getWidth();
        int maxX = Math.max(0, parent.getWidth() - w), maxY = Math.max(0, parent.getHeight() - view.getHeight());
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

    /** The card wholly on the screen (a turned phone, a smaller window): its right edge and top kept where they fit. */
    private static void keepCardOnScreen(View view) {
        View parent = (View) view.getParent();
        if (parent == null || parent.getWidth() == 0 || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) != Gravity.RIGHT) {
            keepOnScreen(view);
            return;
        }
        int right = Math.max(0, Math.min(lp.rightMargin, parent.getWidth() - cardWidth));
        int top = Math.max(0, Math.min(lp.topMargin, parent.getHeight() - Math.max(view.getHeight(), dp(view.getContext(), 64))));
        if (right != lp.rightMargin || top != lp.topMargin) {
            lp.rightMargin = right;
            lp.topMargin = top;
            view.setLayoutParams(lp);
        }
    }

    // ---- helpers ----------------------------------------------------------------------------

    private static void removeAll() {
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        BlitzerDe.MAIN.removeCallbacks(COVER);
        BlitzerDe.MAIN.removeCallbacks(COVER_SOON);
        BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
        BlitzerDe.MAIN.removeCallbacks(WAZE_END);
        BlitzerDe.MAIN.removeCallbacks(TICK);
        BlitzerDe.MAIN.removeCallbacks(REPORT_END);
        Report.dismissChip();
        reportAt = null;
        reportOn = false;
        wazeUntil = 0;
        coverSoon = false;
        panelOpen = false;
        try {
            CardView old = box.get();
            if (old != null && old.getParent() instanceof View) {
                View decor = (View) old.getParent();
                decor.removeOnLayoutChangeListener(RESIZED);
                decor.getViewTreeObserver().removeOnGlobalLayoutListener(LAID_OUT);
            }
        } catch (Throwable ignored) {
        }
        if (widener != null) widener.cancel();
        wide = false;
        avoidOn = false;
        burstFor = Long.MIN_VALUE;
        itemShown = Long.MIN_VALUE;
        if (counter != null) counter.cancel();
        shownMetres = -1;
        if (spin != null) spin.cancel();
        for (android.animation.ValueAnimator anim : new ArrayList<>(FOLDS.values())) anim.cancel();
        FOLDS.clear();
        OPEN.clear();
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

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
