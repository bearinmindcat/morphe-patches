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
 * Blitzer.de on Maps' screen: one card over Maps' map (top right, or where it was dragged), drawn as Maps draws its
 * own -- its Material 3 colours (light, dark, as Maps is and, navigating, by day and night where you drive), Google
 * Sans from Maps itself, its symbols (Material Symbols) instead of emoji, cameras and hazards on discs in their
 * colours as Maps' own incidents, a soft shadow, Material's motion.
 *
 * It has one width -- its right edge and its width stay put, so it never creeps across the screen as its texts
 * change -- and grows only downwards, part by part, smoothly:
 *
 *  - always (when chosen): what matters now, in a line, and beside it how fresh the data is as a dot -- green
 *    "aktuell" (only when it is), blue loading, amber with the seconds until the next try at Blitzer.de's limit, red
 *    offline (in words instead, as before, when chosen). It counts for a route only: choosing one, what lies on the
 *    route tapped (cameras by kind, the hazards shown in the card, the jams' delay) -- "✓ Route frei" once all of it is
 *    known; navigating, what comes next, how far and how long until it, and the strip of the way ahead -- as far as
 *    the preview reaches -- with everything on it in its place, gliding to you as you get closer. Beside it a round
 *    refresh button: it turns until the data is in, then shows a tick;
 *  - something ahead on the route, once: from the preview's reach its symbol, the metres counting down smoothly, its
 *    limit as a road sign -- it grows into the warning there (what it is, since when, your speed, red when too fast);
 *    over the last metres the card takes the warning's colour; passed, a tick for a moment. The strip shows the way
 *    there (else a ring closing round the symbol and a bar). Only when chosen, a new warning also spreads the card
 *    over the screen for 5 seconds;
 *  - a closure on the chosen route: "Sperrung umfahren" (Steer plans around it);
 *  - a tap: a few actions (the shown one's details, the route's list, mute, search here, the pins on the map,
 *    report, settings), closing by themselves; a tap on one of the small lines: that one's details; a long press:
 *    mute for an hour (or not any more); a drag: elsewhere, kept.
 *
 * With nothing to tell -- the map without a route, a route with nothing on it, nothing within the preview's reach -- it is a
 * button as big as Maps' own on the right (as round or square as they are), with the dot, a tick for a clear route,
 * the seconds of a wait; a tap opens it with its actions, and it grows by itself as something comes. It steps away
 * while a page of Maps' lies over the map (settings, the search, a sheet pulled up -- the navigation's too --, the
 * keyboard, picture-in-picture), out of the way of Maps' buttons (navigating, of its column on the right too), and
 * glides to its own place for navigation and back as guidance starts and ends. It fits itself to a turned screen and a small
 * window, keeps its texts readable at large font sizes without covering the map, and changes a text only when it
 * changed (each new text can lay Maps' window out again). Besides: the screen's edges blink as a warning starts and
 * glow over the last metres; the search button at the top middle once the map looks somewhere not loaded.
 */
final class BlitzerBanner {
    private BlitzerBanner() {}

    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";
    /** How long a new warning spreads the card over the screen; how long the actions stay open by themselves. */
    private static final long BURST_MS = 5000, PANEL_MS = 10_000;

    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static WeakReference<CardView> box = new WeakReference<>(null);
    private static WeakReference<TextView> searchButton = new WeakReference<>(null);
    /** The drive mode's button (Drive): "🚗 Fahrmodus", blue while on. */
    private static WeakReference<TextView> driveButton = new WeakReference<>(null);
    private static WeakReference<Glow> edge = new WeakReference<>(null);
    /** The card's own width: the width it always has, and goes back to after spreading. */
    private static int cardWidth;

    /** The warning (BlitzerWarn's card) and what lies ahead (its badge): kept, and drawn by [render]. */
    private static boolean alertOn, aheadOn, aTooFast;
    /** What lies ahead: within its last metres (BlitzerWarn holds that until it is passed). */
    private static boolean hLast;
    /** The warning's camera, what lies ahead's camera (to tell one from another), and a count of new ones ahead. */
    private static long alertId, hId = Long.MIN_VALUE, aheadSeq;
    private static String aEmoji = "", aTitle = "", aSub = "", aSpeed, hEmoji = "";
    private static double aMetres, hMetres;
    private static int aColor, hLimit, hStretch, hColor, hStretchColor;
    /** The warning's and what lies ahead's symbols (Icons; -1: none, their emoji then). */
    private static int aGlyph = -1, hGlyph = -1;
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
        show(id, emoji, what, details, speedLine, tooFast, metres, color, true);
    }

    /** As above; [loud] false: in the card only (not warned about) -- shown, but it does not spread over the screen. */
    static void show(long id, String emoji, String what, String details, String speedLine, boolean tooFast, double metres, int color, boolean loud) {
        show(id, emoji, CardBrain.glyphOf(emoji), what, details, speedLine, tooFast, metres, color, loud);
    }

    /** As above, with the symbol drawn for it ([glyph], Icons; -1: its [emoji]). */
    static void show(long id, String emoji, int glyph, String what, String details, String speedLine, boolean tooFast, double metres,
                     int color, boolean loud) {
        aLoud = loud;
        alertOn = true;
        alertId = id;
        aGlyph = glyph;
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
     * Main thread: camera or hazard [id] lies ahead on the route, [metres] away, within the preview's reach ([glyph]:
     * its symbol, Icons -- -1: its [emoji]; [vmax] above 0: its limit). Within its last [stretch] metres ([last]) the
     * card turns [stretchColor]; before that its symbol says what it is, in its [color].
     */
    static void badge(long id, String emoji, int glyph, double metres, int vmax, int stretch, boolean last, int color, int stretchColor) {
        String e = emoji == null ? "" : emoji;
        // Another one than before: shown at once (not counted down to), and the actions make room for it.
        if (!aheadOn || id != hId || metres > hMetres + 150) aheadSeq++;
        aheadOn = true;
        hId = id;
        hGlyph = glyph;
        hEmoji = e;
        hMetres = metres;
        hLimit = vmax;
        hStretch = stretch;
        hLast = last;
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
        // 20 seconds -- or until a little after you get there, driving: its metres would stand there after it is passed.
        long ms = 20_000;
        float mps = BlitzerWarn.speed() / 3.6f;
        if (mps > 3) ms = Math.max(4000, Math.min(ms, Math.round(metres / mps * 1000) + 3000));
        wazeUntil = SystemClock.uptimeMillis() + ms;
        BlitzerDe.MAIN.removeCallbacks(WAZE_END);
        BlitzerDe.MAIN.postDelayed(WAZE_END, ms);
        Trace.event("card: waze " + what + " in " + Math.round(metres) + " m");
        line(b);
        if (!isOpen(b.alert)) pulse(b);
        return true;
    }

    /** "✓ Passiert: Fester Blitzer" on the card's line, green, until [passUntil] (uptime). */
    private static String passLine;
    private static long passUntil;
    private static final Runnable PASS_END = () -> {
        passUntil = 0;
        CardView b = box.get();
        if (b != null) line(b);
    };

    /** From BlitzerWarn (any thread): [cam] was just passed -- a tick on the card's line for 4 seconds. Cameras only. */
    static void passed(BlitzerDe.Cam cam) {
        if (cam == null || cam.hazard()) return;
        String name = BlitzerDe.nameOf(cam);
        BlitzerDe.MAIN.post(() -> {
            CardView b = box.get();
            if (b == null || covered || !BlitzerDe.CHIP || b.getParent() == null) return;
            passLine = "✓ " + BlitzerDe.t("Passiert: ", "Passed: ") + name;
            passUntil = SystemClock.uptimeMillis() + 4000;
            BlitzerDe.MAIN.removeCallbacks(PASS_END);
            BlitzerDe.MAIN.postDelayed(PASS_END, 4000);
            Trace.event("card: passed " + name);
            line(b);
        });
    }

    /** For the recording: what the card shows, where, how big. */
    static String state() {
        CardView b = box.get();
        if (b == null) return "keins";
        if (covered) return "verdeckt";
        String w = isOpen(b.alert) ? "offen " + b.distance.getText() : "zu";
        return w + (wide ? " breit" : "") + (panelOpen ? " aktionen" : "") + (isOpen(b.avoid) ? " umfahren" : "") + (isOpen(b.report) ? " melden" : "")
                + (quiet ? " ruhig" : "") + (mini ? " klein" : "") + (isOpen(b.band) ? " streifen" : "")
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
            // Maps' notice "Route geht durch: Umweltzone …" never shown (its setting).
            if (isMapsScreen(a)) Notices.install(a);
        } else if (host.get() == a) {
            removeAll();
            host = new WeakReference<>(null);
        }
        NavPins.kick();
    }

    /** The settings the card was built from (its size, parts, place, language): another one builds it again. */
    private static String builtFor;

    private static String buildKey() {
        return BlitzerDe.ON + "|" + BlitzerDe.GERMAN + "|" + Fr.ON + "|" + BlitzerDe.CARD_SIZE + "|" + BlitzerDe.CHIP_VERTICAL + "|"
                + BlitzerDe.SEARCH_BUTTON + "|" + BlitzerDe.CHIP + "|" + BlitzerDe.CARD + "|" + BlitzerDe.BADGE + "|"
                + BlitzerDe.AVOID_BUTTON + "|" + BlitzerDe.CHIP_X + "|" + BlitzerDe.CHIP_Y + "|" + BlitzerDe.SEARCH_X + "|"
                + BlitzerDe.SEARCH_Y + "|" + BlitzerDe.BADGE_POS + "|" + BlitzerDe.CHIP_NAV_X + "|" + BlitzerDe.CHIP_NAV_Y + "|" + compactNow();
    }

    /** Whether Maps' window is small now (split screen, a pop-up window): the card is built smaller for it. */
    private static boolean compactNow() {
        Activity a = host.get();
        if (a == null) return false;
        View d = a.getWindow().getDecorView();
        int w = d.getWidth(), h = d.getHeight();
        if (w == 0 || h == 0) return false;   // not laid out yet: as for the whole screen
        return CardBrain.compact(w, h, a.getResources().getDisplayMetrics().density);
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
    /** A dataChanged on its way to the main thread (any thread asks; one is posted, not one per ask). */
    private static volatile boolean chipPosted;

    /**
     * New data or a moved map: the line and what is going on, at most every 1.5 s -- every 3 s while navigating, where
     * the map moves all the time and the card's lines change with the drive, not with the map (the metres of the
     * warning count on by themselves).
     */
    static void dataChanged() {
        if (chipPosted) return;
        chipPosted = true;
        BlitzerDe.MAIN.post(CHIP_ASKED);
    }

    private static final Runnable CHIP_NOW = () -> {
        chipQueued = false;
        lastChipUpdate = SystemClock.uptimeMillis();
        updateChip();
    };

    private static final Runnable CHIP_ASKED = () -> {
        chipPosted = false;
        if (chipQueued || (box.get() == null && searchButton.get() == null)) return;
        long gap = Gps.navigatingNow() ? 3000 : 1500;
        long wait = Math.max(0, gap - (SystemClock.uptimeMillis() - lastChipUpdate));
        // Another mode (navigation started or ended, a route chosen or left): at once, not seconds later.
        if (mode() != BlitzerBanner.shownMode) wait = 0;
        chipQueued = true;
        BlitzerDe.MAIN.postDelayed(CHIP_NOW, wait);
    };

    static void viewChanged() {
        dataChanged();
    }

    /**
     * Any thread, from BlitzerDe: a new route matched (another one tapped, a navigation's answer) -- the card counts it
     * at once, and gives a short pulse when it was already showing one (the count followed the tap).
     */
    static void routeChanged() {
        BlitzerDe.MAIN.post(() -> {
            CardView b = box.get();
            if (b == null) return;
            routePulse = mode() == M_ROUTE && shownMode == M_ROUTE;
            lastChipUpdate = 0;
            chipQueued = false;
            BlitzerDe.MAIN.removeCallbacks(CHIP_NOW);
            CHIP_NOW.run();
        });
    }

    /** The next new line is for a route just tapped: the card pulses with it. */
    private static boolean routePulse;

    // ---- the card's view ----------------------------------------------------------------------------

    /**
     * The card: the warning part (with a line under it), the line of what matters with the refresh button, the strip
     * of what lies ahead, the small lines, the buttons and the actions -- each part folding open and shut, the card's
     * width fixed. Its colours come from Maps' palette (palette), set again when the look changes.
     */
    static final class CardView extends LinearLayout {
        final float scale;
        final LinearLayout alert, idle, panel, texts, extra, statusRow;
        final TextView distance, title, sub, speed, main, status, avoid, report, drive, explain, hint;
        final CardParts.IconRing ring;
        final CardParts.LimitSign sign;
        final CardParts.GlyphButton refresh;
        final CardParts.LiveDot dot, pipDot;
        /** Beside the line: the freshness as a dot alone, the seconds until the next try small beside it (pipText). */
        final LinearLayout pip;
        final TextView pipText;
        final CardParts.RouteBand band;
        final CardParts.SectionBar section;
        final CardParts.MiniFace face;
        final FrameLayout bar;
        final View fill, rule;
        final GradientDrawable shape, speedPill;
        Look.Palette look = Look.LIGHT;
        boolean dark, pill;

        CardView(Activity a, float scale) {
            super(a);
            this.scale = scale;
            setOrientation(VERTICAL);
            shape = new GradientDrawable();
            shape.setCornerRadius(dpf(a, Look.cornerDp(24)));
            setBackground(shape);
            setElevation(dp(a, 4));
            setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
            setClickable(true);
            setContentDescription("Blitzer.de");
            Typeface big = Look.medium(a), plain = Look.text(a), strong = Look.textMedium(a);

            // The warning: its symbol in a ring, the metres, the limit as a sign; what it is, more, your speed; the
            // section control's gauge; the bar over the last metres.
            alert = new LinearLayout(a);
            alert.setOrientation(VERTICAL);
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            ring = new CardParts.IconRing(a, Math.round(dp(a, 46) * scale));
            row.addView(ring);
            // The metres fill the row (a fixed width): counting down never lays the window out again. Their digits all
            // one width (tnum): the number does not wobble as it counts.
            distance = text(a, 26 * scale, big);
            distance.setIncludeFontPadding(false);
            distance.setFontFeatureSettings("tnum");
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            dl.leftMargin = dp(a, 10);
            row.addView(distance, dl);
            sign = new CardParts.LimitSign(a, Math.round(dp(a, 36) * scale), big);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.leftMargin = dp(a, 8);
            sign.setVisibility(GONE);
            row.addView(sign, ll);
            alert.addView(row);
            title = wrap(text(a, 15 * scale, strong));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = dp(a, 8);
            title.setVisibility(GONE);
            alert.addView(title, tl);
            sub = wrap(text(a, 12.5f * scale, plain));
            sub.setLineSpacing(0, 1.1f);
            sub.setVisibility(GONE);
            LinearLayout.LayoutParams subl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subl.topMargin = dp(a, 2);
            alert.addView(sub, subl);
            // Your speed: a pill, tinted green within the limit, red above it.
            speed = text(a, 13 * scale, strong);
            speedPill = new GradientDrawable();
            speedPill.setCornerRadius(dp(a, 12));
            speed.setBackground(speedPill);
            speed.setPadding(dp(a, 10), dp(a, 3), dp(a, 10), dp(a, 3));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = dp(a, 6);
            speed.setVisibility(GONE);
            alert.addView(speed, sl);
            section = new CardParts.SectionBar(a, dp(a, 12));
            LinearLayout.LayoutParams secl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            secl.topMargin = dp(a, 8);
            section.setVisibility(GONE);
            alert.addView(section, secl);
            bar = new FrameLayout(a);
            GradientDrawable track = new GradientDrawable();
            track.setCornerRadius(dp(a, 2));
            bar.setBackground(track);
            fill = new View(a);
            GradientDrawable ink = new GradientDrawable();
            ink.setCornerRadius(dp(a, 2));
            fill.setBackground(ink);
            bar.addView(fill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 4));
            bl.topMargin = dp(a, 10);
            bar.setVisibility(GONE);
            alert.addView(bar, bl);
            // The line under the warning folds away with it (no jump as it closes).
            rule = new View(a);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
            rl.topMargin = dp(a, 10);
            rl.bottomMargin = dp(a, 8);
            alert.addView(rule, rl);
            alert.setVisibility(GONE);
            addView(alert, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // What matters now: the refresh button, the line and the data's freshness with its live dot.
            idle = new LinearLayout(a);
            idle.setOrientation(HORIZONTAL);
            idle.setGravity(Gravity.CENTER_VERTICAL);
            refresh = new CardParts.GlyphButton(a, dp(a, 36), Icons.REFRESH);
            refresh.setContentDescription(BlitzerDe.t("Aktualisieren", "Refresh"));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fl.rightMargin = dp(a, 10);
            idle.addView(refresh, fl);
            texts = new LinearLayout(a);
            texts.setOrientation(VERTICAL);
            main = wrap(text(a, 14, strong));
            main.setLineSpacing(0, 1.12f);
            texts.addView(main, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            statusRow = new LinearLayout(a);
            statusRow.setOrientation(HORIZONTAL);
            statusRow.setGravity(Gravity.CENTER_VERTICAL);
            dot = new CardParts.LiveDot(a, dp(a, 12));
            LinearLayout.LayoutParams dotl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dotl.rightMargin = dp(a, 4);
            statusRow.addView(dot, dotl);
            status = wrap(text(a, 12, plain));
            statusRow.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            statusRow.setVisibility(GONE);
            LinearLayout.LayoutParams srl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srl.topMargin = dp(a, 1);
            texts.addView(statusRow, srl);
            idle.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            // How fresh it is, beside the line: a dot, and while a download waits the seconds until it tries again.
            pip = new LinearLayout(a);
            pip.setOrientation(HORIZONTAL);
            pip.setGravity(Gravity.CENTER_VERTICAL);
            pip.setPadding(dp(a, 6), dp(a, 8), 0, dp(a, 8));   // room for a finger
            pipDot = new CardParts.LiveDot(a, dp(a, 14));
            pip.addView(pipDot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            pipText = text(a, 10, strong);
            pipText.setIncludeFontPadding(false);
            pipText.setFontFeatureSettings("tnum");
            pipText.setVisibility(GONE);
            pip.addView(pipText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            pip.setClickable(true);
            pip.setVisibility(GONE);
            idle.addView(pip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            // Small, while there is nothing to tell: a button as Maps' own, with the symbol, a tick or a wait, the dot.
            face = new CardParts.MiniFace(a, dp(a, 52), big);
            face.setVisibility(GONE);
            idle.addView(face, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addView(idle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Why the dot has its colour (its line tapped), folding open under it.
            explain = wrap(text(a, 12, plain));
            explain.setLineSpacing(0, 1.1f);
            explain.setVisibility(GONE);
            LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            el.topMargin = dp(a, 6);
            addView(explain, el);

            // Navigating: the strip of the way ahead, everything on it in its place.
            band = new CardParts.RouteBand(a, dp(a, 26), plain);
            band.setVisibility(GONE);
            LinearLayout.LayoutParams bandl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bandl.topMargin = dp(a, 8);
            addView(band, bandl);

            // A few small lines under it: what comes next, the other routes, the section control.
            extra = new LinearLayout(a);
            extra.setOrientation(VERTICAL);
            extra.setVisibility(GONE);
            LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            xl.topMargin = dp(a, 6);
            addView(extra, xl);

            // Something that does not work here, said once (tap: the settings).
            hint = wrap(text(a, 12, strong));
            hint.setLineSpacing(0, 1.1f);
            hint.setVisibility(GONE);
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hl.topMargin = dp(a, 6);
            addView(hint, hl);

            // A closure on the chosen route: one tap plans the route around it.
            avoid = button(a);
            addView(avoid, buttonPlace(a));
            // Held on the map: "Hier melden" for that spot, a few seconds (Report).
            report = button(a);
            addView(report, buttonPlace(a));
            // The drive mode's button in the card (its setting): start it, or -- filled -- it runs, tap to end it.
            drive = button(a);
            drive.setTag(Boolean.TRUE);
            addView(drive, buttonPlace(a));

            // The actions, a tap away (filled as they open).
            panel = new LinearLayout(a);
            panel.setOrientation(VERTICAL);
            panel.setVisibility(GONE);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.topMargin = dp(a, 6);
            addView(panel, pl);
        }

        /** A pill-shaped button as Maps' own (its colours set where it shows). */
        private static TextView button(Activity a) {
            TextView t = wrap(text(a, 14, Look.textMedium(a)));
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(a, 40));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dpf(a, Look.cornerDp(20)));
            t.setBackground(g);
            t.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 8));
            t.setVisibility(GONE);
            return t;
        }

        private static LinearLayout.LayoutParams buttonPlace(Activity a) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            l.topMargin = dp(a, 10);
            return l;
        }

        /** Any touch on the card: the actions stay open a while longer, and it stays big. */
        @Override
        public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) cardTouched();
            return super.dispatchTouchEvent(e);
        }

        /** The colours that do not depend on a warning, from Maps' light or dark palette. */
        void palette(boolean dark) {
            this.dark = dark;
            look = Look.of(dark);
            Look.Palette p = look;
            refresh.setColors(p.cardHigh, p.onSurfaceVariant);
            rule.setBackgroundColor(p.outlineVariant);
            ((GradientDrawable) bar.getBackground()).setColor(Look.alpha(p.onSurface, 0.12f));
            band.setColors(p.outlineVariant, p.primary, p.onSurface, p.onSurfaceVariant, p.card);
            section.setColors(p.tertiary, p.error, Look.alpha(p.onSurface, 0.12f), p.onSurface);
            face.setColors(p.onSurface, p.primary, p.onPrimary, p.card, Look.categoryColor(Look.CAT_GREEN, dark));
            pipText.setTextColor(p.onSurfaceVariant);
            hint.setTextColor(p.warning);
            ((GradientDrawable) avoid.getBackground()).setColor(p.error);
            avoid.setTextColor(p.onError);
            ((GradientDrawable) report.getBackground()).setColor(p.secondaryContainer);
            report.setTextColor(p.onSecondaryContainer);
            // A soft shadow as under Maps' own buttons; dark, a hairline too (a shadow hardly shows on a dark map).
            shadow(this, 0xFF000000);
            shape.setStroke(dark ? Math.max(1, dp(getContext(), 1)) : 0, dark ? hairline() : 0);
            if (!mini) shape.setCornerRadius(dpf(getContext(), Look.cornerDp(24)));
        }

        /** The dark card's edge: a little brighter on bearinmind's black, as Maps' own buttons have it there. */
        int hairline() {
            return look == Look.BLACK ? 0x2EFFFFFF : 0x14FFFFFF;
        }

        int base() {
            return look.card & 0xFFFFFF;
        }

        int ink() {
            return look.onSurface;
        }

        int soft() {
            return look.onSurfaceVariant;
        }

        /** Your speed's colour: within the limit, above it. */
        int ok() {
            return look.tertiary;
        }

        int bad() {
            return look.error;
        }

        /** [t] on as many lines as its text needs: the card grows downwards, nothing ends in "…". */
        static TextView wrap(TextView t) {
            t.setSingleLine(false);
            t.setMaxLines(Integer.MAX_VALUE);
            t.setEllipsize(null);
            return t;
        }

        static TextView text(Context a, float sp, boolean bold) {
            return text(a, sp, bold ? Look.textMedium(a) : Look.text(a));
        }

        static TextView text(Context a, float sp, Typeface face) {
            TextView t = new TextView(a);
            size(t, sp);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            if (face != null) t.setTypeface(face);
            FrameRate.neutral(t);
            return t;
        }

        /** [t]'s text [sp] large; Android's font size counts up to 1.3 times (larger, the card would cover the map). */
        static void size(TextView t, float sp) {
            android.content.res.Resources r = t.getResources();
            float px = sp * r.getDisplayMetrics().density * CardBrain.fontScale(r.getConfiguration().fontScale);
            if (Math.abs(t.getTextSize() - px) > 0.5f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        }
    }

    /** The card's shadow in [color] (Android 9 on): a warning's colour glows softly under it; black otherwise. */
    private static void shadow(View v, int color) {
        if (android.os.Build.VERSION.SDK_INT < 28) return;
        try {
            v.setOutlineSpotShadowColor(color);
            v.setOutlineAmbientShadowColor(color);
        } catch (Throwable ignored) {
        }
    }

    /** A part of a text fainter than the rest, in whatever colour the text has (the metres' unit). */
    static final class Faint extends android.text.style.CharacterStyle implements android.text.style.UpdateAppearance {
        private final float alpha;

        Faint(float alpha) {
            this.alpha = alpha;
        }

        @Override
        public void updateDrawState(android.text.TextPaint tp) {
            tp.setAlpha(Math.round(tp.getAlpha() * alpha));
        }
    }

    // ---- drawing the card ----------------------------------------------------------------------------

    /**
     * The look: as Maps is (dark in its dark mode; navigating, dark after sunset where you drive, as Maps' own
     * navigation turns dark), dark, or light.
     */
    private static boolean darkLook(Activity a) {
        int look = BlitzerDe.CARD_LOOK;
        if (look == 2) return false;
        if (look == 1) return true;
        if ((a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return true;
        return Gps.navigatingNow() && nightHere();
    }

    /**
     * Whether Maps looks dark now: its dark mode, or navigating after sunset where you drive (Maps' navigation turns
     * dark then) -- for the sheets over it (a pin's details, a report), not to glare white at night.
     */
    static boolean mapsDark(Activity a) {
        if ((a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) return true;
        return Gps.navigatingNow() && nightHere();
    }

    private static long nightAt;
    private static boolean nightNow;

    /** Whether the sun is down where you are (worked out once a minute); not known where you are: night, as before. */
    private static boolean nightHere() {
        long now = SystemClock.uptimeMillis();
        if (nightAt != 0 && now - nightAt < 60_000) return nightNow;
        nightAt = now;
        android.location.Location l = Gps.lastLocation();
        nightNow = l == null || CardBrain.night(l.getLatitude(), l.getLongitude(), System.currentTimeMillis());
        return nightNow;
    }

    /** The look again when it changed (light or dark): its fixed colours, and the texts drawn again. */
    private static boolean paletteIfChanged(Activity a, CardView b) {
        boolean dark = darkLook(a);
        // bearinmind's black theme or its shapes switched meanwhile: drawn again as well.
        String key = dark + "|" + (dark && Look.mapsBlack()) + "|" + Look.mapsRect();
        NavPins.dark = dark;
        if (key.equals(b.getTag())) return false;
        b.setTag(key);
        b.palette(dark);
        TextView sb = searchButton.get();
        if (sb != null) styleSearch(sb, dark);
        // The lines' symbols drawn again in the new colours.
        extraShown = "";
        chipText = null;
        statusShown = null;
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
    /** The warning shown is warned about (chime, voice ...), not in the card only. */
    private static boolean aLoud = true;

    /** Draws the card from what is kept; never throws into Maps (whatever goes wrong is logged). */
    private static void render() {
        long t0 = System.nanoTime();
        try {
            renderNow();
        } catch (Throwable t) {
            BlitzerDe.log("card: " + t);
        }
        Trace.slow("card: drawing", t0);
    }

    /** The card at rest: Maps' card colour (as see-through as chosen), its shadow black, the refresh button as always. */
    private static void restingLook(Activity a, CardView b) {
        Look.Palette p = b.look;
        b.shape.setColor((alpha() << 24) | b.base());
        b.shape.setStroke(b.dark ? Math.max(1, dp(a, 1)) : 0, b.dark ? b.hairline() : 0);
        b.refresh.setColors(p.cardHigh, p.onSurfaceVariant);
        b.rule.setBackgroundColor(p.outlineVariant);
        shadow(b, 0xFF000000);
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
        if (!warn && !line && !avoidOn && !reportOn && !drivePillWanted()) {
            show(b, View.GONE);
            return;
        }
        boolean was = b.getVisibility() == View.VISIBLE;
        show(b, tucked && !warn ? View.INVISIBLE : View.VISIBLE);
        if (!was && b.getVisibility() == View.VISIBLE) {
            snug(b, true);   // in view at once as wide as it needs, not first at its full width
            enter(b);
        }
        // As wide as it now needs, shortly (a warning: at once in its full width, below).
        snugSoon();
        show(b.idle, line ? View.VISIBLE : View.GONE);
        show(b.rule, line ? View.VISIBLE : View.GONE);
        Look.Palette p = b.look;
        if (!warn) {
            boolean closed = setOpen(b.alert, false);
            if (wide) setWide(false, false);
            burstFor = Long.MIN_VALUE;
            itemShown = Long.MIN_VALUE;
            shownId = Long.MIN_VALUE;
            restingLook(a, b);
            inkAll(b, p.onSurface, p.onSurfaceVariant);
            shownMetres = -1;
            if (counter != null) counter.cancel();
            if (closed) {
                line(b);
                fillBand(b);   // the strip lets go of it at once
                // The small lines as they are without it, at once (not at the next update).
                lastChipUpdate = 0;
                dataChanged();
            }
            b.setContentDescription("Blitzer.de: " + CardBrain.spoken(b.main.getText()));
            return;
        }
        // Something to warn about: big again (a short tick when it was small and nothing buzzed), the drive's look --
        // at once in its full width, in one movement with its growing.
        if (mini) {
            setMini(b, false);
            if (alert && !BlitzerDe.VIBRATE) b.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        }
        if (!wide && cardWidth > 0 && b.getWidth() > 0 && b.getWidth() < cardWidth) widthTo(b, cardWidth);
        driveLook(b);
        // The warning and the preview of one and the same camera (the warning grew out of its preview).
        boolean same = alert && ahead && alertId == hId;
        double metres = alert ? aMetres : hMetres;
        int color = alert ? aColor : hColor;
        long item = alert ? alertId : Long.MIN_VALUE + aheadSeq;
        int glyph = alert ? aGlyph : hGlyph;
        String emoji = alert ? aEmoji : hEmoji;
        // Whether it showed already, as the preview: then its warning is no new arrival (no pulse, no spreading).
        long wasShown = shownId;
        shownId = alert ? alertId : hId;
        boolean previewed = alert && wasShown == alertId;
        boolean newItem = item != itemShown;
        int parts = visibleParts(b);
        shownGlyph = glyph;
        shownSection = alert && alertId == -1;
        put(b.title, alert ? aTitle : "");
        show(b.title, alert && !aTitle.isEmpty() ? View.VISIBLE : View.GONE);
        put(b.sub, alert ? Glyph.decorate(aSub, false, b.dark) : "");
        // On the motorway fewer details: the symbol, the metres, what it is, your speed.
        show(b.sub, alert && !aSub.isEmpty() && !highway ? View.VISIBLE : View.GONE);
        put(b.speed, alert && aSpeed != null ? aSpeed : "");
        show(b.speed, alert && aSpeed != null ? View.VISIBLE : View.GONE);
        int vmax = ahead && (!alert || same) && BlitzerDe.BADGE_LIMIT ? hLimit : 0;
        b.sign.setValue(vmax);
        show(b.sign, vmax > 0 ? View.VISIBLE : View.GONE);
        // The section control: your average against its limit, as a gauge.
        double[] sec = shownSection ? BlitzerWarn.sectionNow() : null;
        if (sec != null && sec[1] > 0) b.section.set(sec[0], sec[1]);
        show(b.section, sec != null && sec[1] > 0 ? View.VISIBLE : View.GONE);
        // The strip follows it: the strip alone shows the way there (no ring closing, no bar besides) -- at every fix
        // while it shows, so its marks glide on what was just measured.
        if (newItem || !isOpen(b.alert) || bandOn) fillBand(b);
        // The last stretch before it: in its colour (with a bar filling up to it where the strip does not show).
        boolean last = ahead && (!alert || same) && hStretch > 0 && hLast;
        int shade;
        if (last) {
            int ink = Look.on(hStretchColor);
            b.shape.setColor((hStretchColor & 0x00FFFFFF) | 0xF2000000);
            b.shape.setStroke(0, 0);
            ((GradientDrawable) b.bar.getBackground()).setColor(Look.alpha(ink, 0.3f));
            ((GradientDrawable) b.fill.getBackground()).setColor(ink);
            b.rule.setBackgroundColor(Look.alpha(ink, 0.3f));
            b.refresh.setColors(Look.alpha(ink, 0.18f), ink);
            b.ring.set(glyph, emoji, ink, hStretchColor, ink, Look.alpha(ink, 0.3f));
            show(b.bar, bandTracks ? View.GONE : View.VISIBLE);
            inkAll(b, ink, Look.alpha(ink, 0.82f));
            shade = hStretchColor;
        } else {
            restingLook(a, b);
            // A warning: edged in its colour; what only lies ahead: its symbol says it.
            if (alert) b.shape.setStroke(dp(a, 2), color);
            ((GradientDrawable) b.bar.getBackground()).setColor(Look.alpha(p.onSurface, 0.12f));
            b.ring.set(glyph, emoji, color, Look.on(color), color, Look.alpha(color, 0.22f));
            show(b.bar, View.GONE);
            inkAll(b, p.onSurface, p.onSurfaceVariant);
            shade = color;
        }
        shadow(b, shade);
        // Your speed: a green pill within the limit; too fast, a red one, so it is seen at a glance.
        boolean pill = alert && aTooFast && aSpeed != null;
        b.pill = pill;
        b.speedPill.setColor(pill ? p.error : last ? Look.alpha(Look.on(hStretchColor), 0.2f) : p.tertiaryContainer);
        inkOf(b.speed, pill ? p.onError : last ? Look.on(hStretchColor) : p.onTertiaryContainer);
        boolean opened = setOpen(b.alert, true);
        // Open already, a line came or went (the warning's details as it grows out of the preview): the card's
        // height follows smoothly instead of jumping.
        if (!opened && parts != visibleParts(b)) resize(b.alert);
        if (newItem) {
            itemShown = item;
            activity();
            if (panelOpen) setPanel(false);
        }
        // A new warning: once. Shown already as the preview, it only grows its details there; else a short pulse --
        // or, when chosen, over the screen's width for 5 seconds.
        if (alert && alertId != burstFor) {
            burstFor = alertId;
            if (BlitzerDe.CARD_BURST && aLoud) setWide(true, true);
            else if (!previewed && !opened) pulse(b);
        }
        count(metres, item, last ? hStretch : 0);
        if (opened) line(b);
        b.setContentDescription("Blitzer.de: " + (alert ? aTitle + ", " : "") + BlitzerDe.distance(metres)
                + (vmax > 0 ? ", " + BlitzerDe.f("Tempolimit %s", "Speed limit %s", vmax) : ""));
    }

    /** The symbol of the warning shown, and whether it is the section control (no ring then: its gauge shows). */
    private static int shownGlyph = -1;
    private static boolean shownSection;
    /** The camera the warning part showed at its last drawing (Long.MIN_VALUE: none). */
    private static long shownId = Long.MIN_VALUE;

    /** Which of the warning part's lines show, as bits: a change of it is a change of its height. */
    private static int visibleParts(CardView b) {
        View[] v = {b.title, b.sub, b.speed, b.sign, b.section, b.bar};
        int bits = 0;
        for (int i = 0; i < v.length; i++) if (v[i].getVisibility() == View.VISIBLE) bits |= 1 << i;
        return bits;
    }

    /** The card comes into view: from a little smaller and clear, from its top right corner, as Maps' own cards do. */
    private static void enter(CardView b) {
        try {
            b.setPivotX(b.getWidth() > 0 ? b.getWidth() : cardWidth);
            b.setPivotY(0);
            b.setScaleX(0.94f);
            b.setScaleY(0.94f);
            float alpha = faded ? 0.35f : 1f;
            b.setAlpha(0f);
            b.animate().cancel();
            b.animate().scaleX(1f).scaleY(1f).alpha(alpha).setDuration(200).setInterpolator(Look.Motion.ENTER).withLayer().start();
        } catch (Throwable t) {
            b.setScaleX(1f);
            b.setScaleY(1f);
            b.setAlpha(1f);
        }
    }

    /** The card grows for a moment and back, from its top right corner. */
    private static void pulse(CardView b) {
        b.animate().cancel();
        b.setScaleX(1f);
        b.setScaleY(1f);
        b.setAlpha(faded ? 0.35f : 1f);
        b.setPivotX(b.getWidth());
        b.setPivotY(0);
        b.animate().scaleX(1.04f).scaleY(1.04f).setDuration(110).setInterpolator(Look.Motion.CHANGE).withLayer().withEndAction(() ->
                b.animate().scaleX(1f).scaleY(1f).setDuration(190).setInterpolator(Look.Motion.ENTER).withLayer().start()).start();
    }

    /** The texts' colours: the warning's and the line's. */
    private static void inkAll(CardView b, int ink, int soft) {
        inkOf(b.distance, ink);
        inkOf(b.title, ink);
        inkOf(b.main, ink);
        inkOf(b.sub, soft);
        inkOf(b.status, soft);
        inkOf(b.explain, soft);
        for (int i = 0; i < b.extra.getChildCount(); i++) {
            View row = b.extra.getChildAt(i);
            if (row instanceof TextView && !Boolean.TRUE.equals(row.getTag())) inkOf((TextView) row, soft);
        }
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
        TextView db = driveButton.get();
        if (db != null) driveLook(db);
        CardView cb = box.get();
        if (cb != null) drivePill(cb);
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
        long t0 = System.nanoTime();
        begin();
        try {
            if (paletteIfChanged(a, b)) render();
            int m = mode();
            if (m != shownMode) {
                int was = shownMode;
                shownMode = m;
                modeChanged(a, b, was, m);
            }
            quietCheck(b);
            line(b);
            fillExtra(a, b);
            updateAvoid();
            miniCheck();
        } finally {
            end();
        }
        Trace.slow("card: update", t0);
    }

    /** Until when (uptime) a new place out of the way is taken at the first look: just after another mode. */
    private static long settleUntil;

    /**
     * The card to its place for the mode now (navigation's, or the map's), gliding there from where it shows -- up or
     * down, as the place lies -- instead of a jump a while later.
     */
    private static void glideHome(CardView b) {
        try {
            if (!(b.getParent() instanceof View) || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams) || dragging) return;
            View parent = (View) b.getParent();
            int pw = parent.getWidth(), ph = parent.getHeight();
            if (pw == 0 || ph == 0 || b.getWidth() == 0) {
                BlitzerDe.MAIN.post(BlitzerBanner::fitToScreen);
                return;
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            float oldLeft = b.getLeft() + b.getTranslationX(), oldTop = b.getTop() + b.getTranslationY();
            int width = lp.width > 0 ? lp.width : b.getWidth();
            if (!placeCard(lp, pw, ph, chipX(), chipY())) placeDefault(b.getContext(), lp, ph);
            if (evading != null) evading.cancel();
            evadeX = evadeY = evadeSeen = 0;
            b.setLayoutParams(lp);
            float dx = oldLeft - (pw - lp.rightMargin - width), dy = oldTop - lp.topMargin;
            b.setTranslationX(dx);
            b.setTranslationY(dy);
            if (Math.abs(dx) < 2 && Math.abs(dy) < 2) return;
            evading = new android.animation.AnimatorSet();
            evading.playTogether(android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_X, 0f),
                    android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_Y, 0f));
            evading.setDuration(260);
            evading.setInterpolator(Look.Motion.CHANGE);
            evading.start();
            Trace.event("card: glides to its place for " + (Gps.navigatingNow() ? "navigation" : "the map") + " (" + Math.round(dy) + " px)");
        } catch (Throwable t) {
            BlitzerDe.log("card glide: " + t);
        }
    }

    // ---- the quiet drive ---------------------------------------------------------------------------

    /** Navigating (or in the drive mode) with nothing within the preview's reach: one quiet line ("Frei für 12 km"), or small. */
    private static boolean quiet;

    /** Quiet as the card shows it now: never while it warns, shows a button or its actions (at once, not at the next update). */
    private static boolean quietNow() {
        return quiet && !alertOn && !aheadOn && !avoidOn && !reportOn && !panelOpen && !hintOn;
    }

    /**
     * Quiet or not, as the way ahead is (CardBrain.quiet: nothing within the preview's reach -- back in full as
     * something comes within it, with the preview, so the card grows once). Never while it warns, shows a button or
     * its actions.
     */
    private static void quietCheck(CardView b) {
        boolean want = false;
        int m = mode();
        if (BlitzerDe.CARD_QUIET && BlitzerDe.ON && (m == M_NAV || m == M_DRIVE) && !alertOn && !aheadOn
                && !avoidOn && !reportOn && !panelOpen && !hintOn && (m == M_DRIVE ? Drive.route() != null : BlitzerDe.routeLive())) {
            List<Object[]> next = upcoming(b);
            want = CardBrain.quiet(quiet, next.isEmpty() ? -1 : (Double) next.get(0)[1], BlitzerDe.cardLead(BlitzerWarn.cruise()));
        }
        if (want == quiet) return;
        quiet = want;
        extraShown = "";
        Trace.event(want ? "card: quiet (nothing within the preview's reach)" : "card: in full again");
    }

    // ---- worked out once per update ---------------------------------------------------------------

    /**
     * Above 0 while one update of the card runs: the route's list and the freshness are worked out once in it, however
     * many of its parts ask (the line, the small lines, the avoid button, the dot) -- each update anew.
     */
    private static int updating;
    private static List<Object[]> routeMemo;
    private static long[] freshMemo;

    private static void begin() {
        if (updating++ == 0) {
            routeMemo = null;
            freshMemo = null;
            checkedMemo = -1;
        }
    }

    private static void end() {
        if (--updating <= 0) {
            updating = 0;
            routeMemo = null;
            freshMemo = null;
            checkedMemo = -1;
        }
    }

    /**
     * What lies on the route ahead as the card shows it -- only the kinds chosen for the card ("Im Kästchen"), not the
     * cameras never to warn about nor those dismissed -- worked out once per update.
     */
    private static List<Object[]> routeList() {
        if (updating == 0) return BlitzerDe.cardOnly(BlitzerDe.routeList());
        if (routeMemo == null) routeMemo = BlitzerDe.cardOnly(BlitzerDe.routeList());
        return routeMemo;
    }

    /** The drive mode's way ahead as the card shows it (its kinds, see routeList). */
    private static List<Object[]> driveList() {
        return BlitzerDe.cardOnly(BlitzerDe.driveList());
    }

    /** How fresh what the card shows is (BlitzerDe.cardFreshness: the route when there is one), once per update. */
    private static long[] freshness() {
        if (updating == 0) return cardFreshness();
        if (freshMemo == null) freshMemo = cardFreshness();
        return freshMemo;
    }

    private static long[] cardFreshness() {
        int m = mode();
        return BlitzerDe.cardFreshness(m == M_ROUTE, m == M_NAV);
    }

    /** How many closures lie on the route ahead (BlitzerDe.closuresOnRoute, from this update's list). */
    private static int closuresOnRoute() {
        int n = 0;
        try {
            for (Object[] o : routeList()) if ("closure".equals(((BlitzerDe.Cam) o[0]).code)) n++;
        } catch (Throwable ignored) {
        }
        return n;
    }

    // ---- what is going on: the map, a route being chosen, the drive ------------------------------

    static final int M_MAP = 0, M_ROUTE = 1, M_NAV = 2, M_DRIVE = 3;
    /** The mode the card shows now (-1: none yet). */
    private static int shownMode = -1;

    /** Navigating; choosing a route (the directions screen open with a route); or looking at the map. */
    private static int mode() {
        if (Gps.navigatingNow()) return M_NAV;
        if (Steer.canAvoid() && BlitzerDe.routeLive()) return M_ROUTE;
        if (Drive.active()) return M_DRIVE;
        return M_MAP;
    }

    /** When the card's mode last changed (uptime). */
    private static long modeSince;

    /** Another mode: the actions close, the card is big again, gliding to its place for the mode, with its touch sizes. */
    private static void modeChanged(Activity a, CardView b, int was, int now) {
        Trace.event("card: mode " + new String[]{"Karte", "Routenwahl", "Navigation", "Fahrmodus"}[now]);
        modeSince = SystemClock.uptimeMillis();
        activity();
        if (panelOpen) setPanel(false);
        if (mini) setMini(b, false);
        if (now != M_NAV && now != M_DRIVE) quiet = false;
        nightAt = 0;   // navigating or not: day or night looked at again
        touchSizes(a, b, now == M_NAV || now == M_DRIVE);
        // Navigation has its own place for the card (where it was moved to while navigating): it glides there.
        if (was >= 0 && (was == M_NAV) != (now == M_NAV)) glideHome(b);
        settleUntil = SystemClock.uptimeMillis() + 3000;   // out of Maps' way at the first look for a while
        BlitzerDe.MAIN.removeCallbacks(FPS_CHECK);
        if (now == M_NAV) BlitzerDe.MAIN.postDelayed(FPS_CHECK, 15_000);
    }

    /**
     * 15 s into a navigation: what holds Maps' picture back, told on the card -- the battery saver (Maps draws the
     * navigation at 10 frames a second then) once a day, bearinmind's "120 refresh rate" switched off once only (it may
     * be off on purpose), heat once per start of Maps. Tap: the diagnosis, with the way to lift it.
     */
    private static final Runnable FPS_CHECK = () -> {
        Activity a = host.get();
        if (a == null || !Gps.navigatingNow()) return;
        try {
            Trace.event("frame rate: " + FrameRate.line(a));
            int limit = FrameRate.limit(a);
            if (limit == FrameRate.LIMIT_NONE) return;
            String key = limit == FrameRate.LIMIT_SAVER ? "blitzer_fps_saver_day" : limit == FrameRate.LIMIT_120_OFF ? "blitzer_fps_120_told" : null;
            if (key != null) {
                long mark = limit == FrameRate.LIMIT_SAVER ? System.currentTimeMillis() / 86_400_000L : 1;
                if (BlitzerDe.prefs(a).getLong(key, -1) == mark) return;
                BlitzerDe.prefs(a).edit().putLong(key, mark).apply();
            }
            hint(FrameRate.limitText(limit) + BlitzerDe.t(" (antippen)", " (tap)"));
        } catch (Throwable t) {
            BlitzerDe.log("frame rate check: " + t);
        }
    };

    /** The line of what matters and the freshness under it, written again (each only when it changed). */
    private static void line(CardView b) {
        try {
            setChip(b, mainLine(b));
            setStatus(b, statusNow(), tinyNow());
        } catch (Throwable t) {
            BlitzerDe.log("card line: " + t);
        }
        if (!isOpen(b.alert)) {
            CharSequence st = b.statusRow.getVisibility() == View.VISIBLE ? b.status.getText() : "";
            b.setContentDescription("Blitzer.de: " + CardBrain.spoken(b.main.getText()) + (st.length() > 0 ? ", " + CardBrain.spoken(st) : ""));
        }
        snugSoon();
    }

    /**
     * The freshness as it shows now. In words, while quiet only when something is wrong with it (amber, red: muted,
     * offline ...); as the dot alone it is always there -- it is small.
     */
    private static CharSequence statusNow() {
        CharSequence st = statusLine();
        return BlitzerDe.CARD_STATUS_TEXT && quietNow() && !trouble(st) ? "" : st;
    }

    /**
     * What stands small beside the dot: muted, its symbol; waiting for the next try (Blitzer.de's limit, offline), the
     * seconds until then -- counting down (WAIT_TICK); else nothing.
     */
    private static String tinyNow() {
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) return "🔇";
        long[] f = freshness();
        if (f[0] == BlitzerDe.FRESH_LIMIT || f[0] == BlitzerDe.FRESH_OFFLINE) return CardBrain.waitShort(f[1] - System.currentTimeMillis());
        return "";
    }

    /** While a wait is shown, its seconds count down once a second (beside the dot, on the small card). */
    private static final Runnable WAIT_TICK = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null || b.getParent() == null || covered) return;
            String tiny;
            begin();
            try {
                tiny = tinyNow();
                if (mini) miniFace(b);
                else setStatus(b, statusNow(), tiny);
            } catch (Throwable t) {
                return;
            } finally {
                end();
            }
            if (tiny.endsWith(" s")) BlitzerDe.MAIN.postDelayed(this, 1000);
            else if (!tiny.isEmpty() && !tiny.equals("🔇")) BlitzerDe.MAIN.postDelayed(this, 15_000);
        }
    };

    /** The freshness dot's colours: fresh, older, loading, a problem, too far out. */
    private static final int DOT_GREEN = 0xFF34A853, DOT_AMBER = 0xFFF9AB00, DOT_BLUE = 0xFF4285F4, DOT_RED = 0xFFEA4335, DOT_GREY = 0xFF9AA0A6;

    /** Whether the freshness line [s] tells of a problem (its dot amber or red). */
    private static boolean trouble(CharSequence s) {
        int c = dotColor(s);
        return c == DOT_AMBER || c == DOT_RED;
    }

    // ---- the card as wide as its contents ----------------------------------------------------------

    private static final Runnable SNUG = () -> {
        CardView b = box.get();
        if (b != null) snug(b);
    };

    /** The card's width looked at again right after this change (one look for a burst of changes, on the next frame). */
    static void snugSoon() {
        BlitzerDe.MAIN.removeCallbacks(SNUG);
        BlitzerDe.MAIN.post(SNUG);
    }

    /** How wide [t] wants to be on one line (its own padding included), with its side margins. */
    private static int natural(TextView t) {
        if (t == null || t.getVisibility() == View.GONE || t.getText() == null || t.getText().length() == 0) return 0;
        return naturalView(t);
    }

    /** How wide [v] wants to be, with its side margins. */
    private static int naturalView(View v) {
        if (v == null || v.getVisibility() == View.GONE) return 0;
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = v.getMeasuredWidth();
        if (v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            w += m.leftMargin + m.rightMargin;
        }
        return w;
    }

    /**
     * The card as wide as what it shows, no wider than its usual width: "📷 0 · 🚨 0 / aktuell" leaves no empty space on
     * the right. A warning, the open actions, a spread or small card keep their own width. Steps of 8 dp, and only a
     * change of more than 6 dp: it does not twitch as a distance counts down.
     */
    private static void snug(CardView b) {
        snug(b, false);
    }

    /** As above; [now]: at once, not animated (the card just came into view at its full width). */
    private static void snug(CardView b, boolean now) {
        try {
            if (mini || wide || dragging || panelOpen || b.getVisibility() != View.VISIBLE || cardWidth <= 0) return;
            Context c = b.getContext();
            int want;
            // A warning, and the strip of what lies ahead, need the card's whole width.
            if (isOpen(b.alert) || isOpen(b.band)) {
                want = cardWidth;
            } else {
                int inner = 0;
                if (b.idle.getVisibility() != View.GONE) {
                    int refresh = naturalView(b.refresh);
                    int status = b.statusRow.getVisibility() != View.GONE ? natural(b.status) + naturalView(b.dot) : 0;
                    int texts = Math.max(natural(b.main), status);
                    inner = refresh + texts + naturalView(b.pip) + b.idle.getPaddingLeft() + b.idle.getPaddingRight()
                            + b.texts.getPaddingLeft() + b.texts.getPaddingRight();
                    if (b.texts.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) b.texts.getLayoutParams();
                        inner += m.leftMargin + m.rightMargin;
                    }
                }
                if (isOpen(b.extra)) {
                    for (int i = 0; i < b.extra.getChildCount(); i++) {
                        View v = b.extra.getChildAt(i);
                        if (v instanceof TextView) inner = Math.max(inner, natural((TextView) v) + b.extra.getPaddingLeft() + b.extra.getPaddingRight());
                    }
                }
                for (TextView t : new TextView[]{b.explain, b.hint, b.avoid, b.report, b.drive}) {
                    if (isOpen(t)) inner = Math.max(inner, natural(t));
                }
                int step = dp(c, 8);
                want = inner + b.getPaddingLeft() + b.getPaddingRight() + dp(c, 4);
                want = (want + step - 1) / step * step;
                want = Math.max(dp(c, 120), Math.min(cardWidth, want));
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            int was = lp.width > 0 ? lp.width : b.getWidth();
            if (Math.abs(was - want) <= dp(c, 6)) return;
            if (now) {
                if (widener != null) widener.cancel();
                if (b.getParent() instanceof View && ((View) b.getParent()).getWidth() > 0) anchorRight(b, lp, (View) b.getParent());
                lp.width = want;
                b.setLayoutParams(lp);
            } else {
                widthTo(b, want);
            }
        } catch (Throwable t) {
            BlitzerDe.log("card snug: " + t);
        }
    }

    /** Between the parts of a line drawn with symbols on discs: room, no dots (the discs part them). */
    private static final String SEP = "\u2003";

    /** The line of what matters now. */
    private static CharSequence mainLine(CardView b) {
        if (!BlitzerDe.ON) return "Blitzer.de " + BlitzerDe.t("aus", "off");
        if (passLine != null && SystemClock.uptimeMillis() < passUntil) return colored(passLine, b.ok());
        if (wazeLine != null && SystemClock.uptimeMillis() < wazeUntil) return wazeLine;
        String sep = BlitzerDe.CHIP_VERTICAL ? "\n" : SEP;
        int m = mode();
        // The pins off: on the map that is what to say; with a route or driving, the card goes on as ever (the pins
        // are the map's, the card and the warnings stay -- as the setting says).
        if (!BlitzerDe.MAP && m == M_MAP) return CardBrain.CAMS + " " + BlitzerDe.t("Pins aus · antippen", "pins off · tap");
        // "Hinweise und Warnungen unterwegs" off, or a country chosen for no warnings: nothing of what lies ahead (as the
        // switch says; the warnings themselves stop there too) -- and never "Route frei" for a route nobody looked along.
        if (!aheadAllowed() && (m == M_NAV || m == M_DRIVE)) {
            return "🔇 " + (BlitzerWarn.countryMuted() ? BlitzerDe.t("Keine Warnungen in diesem Land", "No warnings in this country")
                    : BlitzerDe.t("Warnungen unterwegs aus", "Warnings on the way off"));
        }
        if (m == M_DRIVE) return driveLine(b);
        // No route: the cameras in view only when chosen (as before); else the card counts for a route only.
        if (m == M_MAP) return BlitzerDe.CARD_IN_VIEW ? around(sep) : CardBrain.CAMS + " Blitzer.de";
        if (!BlitzerDe.routeLive()) {
            if (m != M_NAV) return BlitzerDe.CARD_IN_VIEW ? around(sep) : CardBrain.CAMS + " Blitzer.de";
            // Maps' route comes a moment after the navigation starts; without it for longer, the heading warns.
            boolean coming = Hooks.has("directions") && SystemClock.uptimeMillis() - modeSince < 20_000;
            return coming ? BlitzerDe.t("Route wird geladen …", "Loading the route …") : BlitzerDe.t("Ohne Route – warnt geradeaus", "No route -- warning straight ahead");
        }
        if (m == M_NAV) {
            List<Object[]> next = upcoming(b);
            if (next.isEmpty()) return clearLine(b);
            return nextLine(b, "", next);
        }
        // Choosing a route: what lies on the route tapped (Maps' first until another is tapped) -- all of it, the
        // cameras by kind as on the map, the hazards shown in the card, the jams' delay.
        BlitzerDe.Route r = shownRoute();
        int[] n = BlitzerDe.routeSummary(r, 0, true);
        if (!CardBrain.anything(n)) return clearLine(b);
        return CardBrain.routeCounts(n, BlitzerDe.BY_KIND, BlitzerDe.EMOJI_FIXED, BlitzerDe.EMOJI_MOBILE, sep);
    }

    /** The route the card counts for: the one navigated (or driven), choosing, the one tapped (first in the list). */
    private static BlitzerDe.Route shownRoute() {
        if (mode() == M_ROUTE) {
            List<BlitzerDe.Route> routes = BlitzerDe.ROUTES;
            if (!routes.isEmpty()) return routes.get(0);
        }
        return BlitzerDe.route();
    }

    /** Where you are on the route shown (metres from its start; 0 choosing, or not known). */
    private static double shownFrom(BlitzerDe.Route r) {
        return mode() == M_ROUTE || r == null ? 0 : Math.max(0, BlitzerWarn.progressOn(r));
    }

    /**
     * How far ahead the route shown is known whole (BlitzerDe.routeChecked), once per update: "Route frei" only for all
     * of it, "Frei für 12 km" for a part -- never a claim for what was not loaded (at Blitzer.de's limit, offline).
     */
    private static double checked() {
        if (updating > 0 && checkedMemo >= 0) return checkedMemo;
        BlitzerDe.Route r = shownRoute();
        double c = r == null ? 0 : BlitzerDe.routeChecked(r, shownFrom(r));
        if (updating > 0) checkedMemo = c;
        return c;
    }

    private static double checkedMemo = -1;

    /** When the card last wrote to the log why a clear route is clear (once a minute at most). */
    private static long clearToldAt;

    /** Nothing on the route (ahead): clear -- as far as it is known. */
    private static CharSequence clearLine(CardView b) {
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        double known = checked();
        if (showing) {
            // After the one shown: clear -- as far as the route is known there, no further.
            if (Double.isInfinite(known) || mode() == M_ROUTE) return BlitzerDe.t("Danach frei", "Clear after that");
            double after = known - (alertOn && BlitzerDe.CARD ? aMetres : hMetres);
            if (after >= 1000) return BlitzerDe.f("Danach frei für %s km", "Then clear for %s km", (long) Math.floor(after / 1000));
            return BlitzerDe.t("Danach: wird geprüft …", "After that: checking …");
        }
        long up = SystemClock.uptimeMillis();
        if (up - clearToldAt > 60_000) {
            // Something on the route all the same, left out of the card: why, into the log (a pin on the route, "frei").
            clearToldAt = up;
            String why = BlitzerDe.clearWhy();
            if (!why.isEmpty()) BlitzerDe.log("card: clear, though " + why + "; known " + (Double.isInfinite(known) ? "to the end" : Math.round(known) + " m"));
        }
        if (Double.isInfinite(known)) return colored("✓ " + BlitzerDe.t("Route frei", "Route clear"), b.ok());
        // Choosing a route, it is clear only all of it; on the way, as far as it is known.
        if (known >= 1000 && mode() != M_ROUTE) return colored("✓ " + CardBrain.clearFor(known), b.ok());
        return BlitzerDe.t("Route wird geprüft …", "Checking the route …");
    }

    /**
     * Whether the route shown is known clear as the card says it (the small card's tick): choosing one, all of it;
     * on the way, at least the next kilometre.
     */
    private static boolean routeClear() {
        int m = mode();
        if (m == M_MAP) return false;
        if (m == M_DRIVE) return Drive.route() != null;   // the way ahead, as far as the roads are loaded
        if (!BlitzerDe.routeLive()) return false;
        double known = checked();
        return Double.isInfinite(known) || (known >= 1000 && m != M_ROUTE);
    }

    /**
     * Navigating (the drive mode: [prefix], its car): what comes next ([next], not empty), how far and how long until
     * it -- "📷 50 · 4,2 km · 3 Min." -- or, with the warning showing one, what comes after it; quiet, how far the way
     * is clear ("✓ Frei für 12 km").
     */
    private static CharSequence nextLine(CardView b, String prefix, List<Object[]> next) {
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        double at = (Double) next.get(0)[1];
        if (quietNow() && !showing) {
            // Clear up to the next one -- as far as the route is known, no further.
            double known = mode() == M_DRIVE ? at : Math.min(at, checked());
            if (known >= 1000) return colored(prefix + "✓ " + CardBrain.clearFor(known), b.ok());
        }
        BlitzerDe.Cam cam = (BlitzerDe.Cam) next.get(0)[0];
        String what = BlitzerDe.emojiOf(cam) + (cam.vmax > 0 && !cam.hazard() ? " " + cam.vmax : "") + " · " + BlitzerDe.distance(at);
        if (showing) return prefix + BlitzerDe.t("Danach: ", "Then: ") + what;
        return prefix + what + " · " + CardBrain.eta(at, BlitzerWarn.speed());
    }

    /** The drive mode: what comes next on the way ahead -- or that it is clear, or why there is no way yet. */
    private static CharSequence driveLine(CardView b) {
        String car = CardBrain.CAR + " ";
        BlitzerDe.Route r = Drive.route();
        if (r == null) {
            int st = Drive.state();
            return car + (st == Drive.S_LOADING ? BlitzerDe.t("lädt die Straßen …", "loading the roads …")
                    : st == Drive.S_NO_ROAD ? BlitzerDe.t("keine Straße – warnt geradeaus", "no road – warning straight ahead")
                    : st == Drive.S_OFFLINE ? BlitzerDe.t("Straßen nicht ladbar – warnt geradeaus", "roads not loadable – warning straight ahead")
                    : BlitzerDe.t("sucht deine Straße …", "finding your road …"));
        }
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        List<Object[]> next = upcoming(b);
        if (next.isEmpty()) {
            double left = r.cum[r.cum.length - 1] - Drive.hereOn(r);
            return showing ? car + BlitzerDe.t("Danach frei", "Clear after that")
                    : colored(car + "✓ " + BlitzerDe.t("Weg frei", "Way clear") + " · " + BlitzerDe.distance(Math.max(0, left)), b.ok());
        }
        return nextLine(b, car, next);
    }

    /** What comes on the route after the warning the card shows (all of it without one): {cam, metres}, nearest first. */
    /** Whether the card may tell what lies ahead: the notes on the way on, not in a country chosen for no warnings. */
    private static boolean aheadAllowed() {
        return BlitzerDe.ALERT && !BlitzerWarn.countryMuted();
    }

    private static List<Object[]> upcoming(CardView b) {
        if (!aheadAllowed()) return new ArrayList<>();   // notes on the way off: nothing ahead in the card
        boolean showing = isOpen(b.alert) && (alertOn || aheadOn);
        double past = showing ? (alertOn && BlitzerDe.CARD ? aMetres : hMetres) + 30 : -1;
        List<Object[]> next = new ArrayList<>();
        for (Object[] o : mode() == M_DRIVE ? driveList() : routeList()) if ((Double) o[1] > past) next.add(o);
        return next;
    }

    /** The small lines' texts last written (written again only when they changed). */
    private static String extraShown = "";
    /** Each small line's text and colour as written in its view (by place), and whether in the motorway's size. */
    private static final List<String> extraRows = new ArrayList<>();
    /** What each small line tells of (null: no one thing -- a route, hazards together, the section control): a tap shows it. */
    private static final List<BlitzerDe.Cam> rowCams = new ArrayList<>();
    private static boolean extraBig;
    /** Whether the card was built for a small window (split screen, a pop-up): fewer lines, no strip. */
    private static boolean builtCompact;

    /**
     * The small lines under the line: navigating, the section control and what comes after the next one (hazards close
     * together as one line); choosing a route, the other routes and how each compares with the first, the one with the
     * fewest cameras ticked. Before them, navigating: the strip of the way ahead (what it shows, they leave out).
     */
    private static void fillExtra(Activity a, CardView b) {
        // The strip first: what it shows, the small lines leave out.
        fillBand(b);
        List<BlitzerDe.Cam> cams = new ArrayList<>();
        List<CharSequence> rows = rowsNow(b, cams);
        StringBuilder key = new StringBuilder();
        for (CharSequence r : rows) key.append(rowKey(r)).append('\n');
        if (!key.toString().equals(extraShown)) {
            extraShown = key.toString();
            boolean was = isOpen(b.extra) && b.extra.getVisibility() == View.VISIBLE && !rows.isEmpty();
            writeRows(a, b, rows);
            // Open already, a line more or fewer: its height follows smoothly.
            if (was) resize(b.extra);
        }
        rowCams.clear();
        rowCams.addAll(cams);
        // A line that tells of one camera or hazard: a tap shows its details (the others leave the tap to the card).
        for (int i = 0; i < b.extra.getChildCount(); i++) {
            View row = b.extra.getChildAt(i);
            boolean tap = i < cams.size() && cams.get(i) != null;
            if (row.isClickable() == tap) continue;
            row.setClickable(tap);
            if (tap) ripple(a, row);
            else row.setBackground(null);
        }
        setOpen(b.extra, !rows.isEmpty() && !mini);
    }

    /** A small line tapped: the details of what it tells of. */
    private static void rowTapped(Activity a, int index) {
        BlitzerDe.Cam cam = index < rowCams.size() ? rowCams.get(index) : null;
        if (cam == null) return;
        activity();
        Trace.event("card: line " + index + " tapped, details");
        try {
            Details.show(a, cam);
        } catch (Throwable t) {
            BlitzerDe.log("card line tapped: " + t);
        }
    }

    /** The strip's length held for what is on it now (metres; 0: none yet), and whether it shows. */
    private static int bandSpan;
    private static boolean bandOn;
    /** Whether the strip shows the one the warning part shows: then the strip alone shows the way there (no ring, no bar). */
    private static boolean bandTracks;

    /** The camera the warning part tells of (a section control's gauge aside), for the strip to mark; Long.MIN_VALUE: none. */
    private static long markedId() {
        if (alertOn && BlitzerDe.CARD && alertId != -1) return alertId;
        if (aheadOn && BlitzerDe.BADGE) return hId;
        return Long.MIN_VALUE;
    }

    /**
     * The strip of the way ahead (navigating, the drive mode; its setting on, not quiet, not in a small window): as
     * far as the preview reaches (BlitzerDe.cardLead -- by the speed, or as set), everything on the route in its
     * place, the one the warning part shows marked. It comes as the first thing comes onto it -- with the preview, so
     * the card grows once -- and keeps its length while anything is on it, so what you get closer to glides to you.
     */
    private static void fillBand(CardView b) {
        int m = mode();
        boolean want = BlitzerDe.CARD_BAND && BlitzerDe.ON && aheadAllowed() && (m == M_NAV || m == M_DRIVE) && !quietNow() && !mini
                && !builtCompact && !covered && (m == M_DRIVE ? Drive.route() != null : BlitzerDe.routeLive());
        boolean tracks = false;
        if (want) {
            List<Object[]> all = m == M_DRIVE ? driveList() : routeList();
            int lead = BlitzerDe.cardLead(BlitzerWarn.cruise());
            double nearest = all.isEmpty() ? -1 : (Double) all.get(0)[1];
            int span = CardBrain.span(bandSpan, lead, bandOn);
            want = CardBrain.bandShows(bandOn, nearest, span);
            if (want) {
                int n = Math.min(all.size(), 12);
                long[] ids = new long[n];
                double[] metres = new double[n];
                int[] glyphs = new int[n], colors = new int[n];
                long marked = markedId();
                for (int i = 0; i < n; i++) {
                    BlitzerDe.Cam cam = (BlitzerDe.Cam) all.get(i)[0];
                    ids[i] = cam.id;
                    metres[i] = (Double) all.get(i)[1];
                    glyphs[i] = CardBrain.glyphOf(cam);
                    colors[i] = Look.categoryColor(CardBrain.category(glyphs[i]), b.dark);
                    if (ids[i] == marked && metres[i] <= span * 1.1 + 50) tracks = true;
                }
                if (span != bandSpan) Trace.event("card: strip " + span + " m");
                bandSpan = span;
                b.band.set(ids, metres, glyphs, colors, span, CardBrain.spanLabel(span), marked, BlitzerWarn.speed() / 3.6f);
            }
        }
        bandOn = want;
        bandTracks = tracks;
        setOpen(b.band, want);
    }

    /** Whether something [metres] ahead is drawn on the strip (then a small line need not tell it again). */
    private static boolean onBand(double metres) {
        return bandOn && metres <= bandSpan;
    }

    /** A small line's text with its colour (a coloured one apart from the same words plain). */
    private static String rowKey(CharSequence r) {
        if (!(r instanceof Spanned)) return r.toString();
        ForegroundColorSpan[] s = ((Spanned) r).getSpans(0, r.length(), ForegroundColorSpan.class);
        return r + "|" + (s.length > 0 ? s[0].getForegroundColor() : 0);
    }

    /**
     * The small lines into their views: the ones there keep their views and only a changed text is written (in a line
     * as wide as the card that is no new layout of Maps' window); views come or go only when the number of lines does.
     */
    private static void writeRows(Activity a, CardView b, List<CharSequence> rows) {
        LinearLayout lines = b.extra;
        if (extraRows.size() != lines.getChildCount()) extraRows.clear();   // a card built anew: every line written
        boolean count = lines.getChildCount() != rows.size();
        while (lines.getChildCount() > rows.size()) lines.removeViewAt(lines.getChildCount() - 1);
        float sp = 12.5f * (highway ? 1.15f : 1f);
        boolean resize = extraBig != highway;
        extraBig = highway;
        for (int i = 0; i < rows.size(); i++) {
            CharSequence r = rows.get(i);
            String k = rowKey(r);
            TextView t;
            if (i < lines.getChildCount()) {
                t = (TextView) lines.getChildAt(i);
                if (resize) CardView.size(t, sp);
                if (i < extraRows.size() && k.equals(extraRows.get(i))) continue;
            } else {
                t = CardView.wrap(CardView.text(a, sp, false));
                t.setPadding(0, dp(a, 3), 0, dp(a, 3));
                t.setLineSpacing(0, 1.1f);
                final int index = i;
                t.setOnClickListener(v -> rowTapped(a, index));
                t.setClickable(false);
                lines.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            t.setText(Glyph.decorate(r, true, b.dark));
            if (r instanceof Spanned) {
                t.setTag(Boolean.TRUE);   // its own colour (inkAll leaves it)
            } else {
                t.setTag(null);
                t.setTextColor(b.soft());
            }
            if (i < extraRows.size()) extraRows.set(i, k);
            else extraRows.add(k);
        }
        while (extraRows.size() > rows.size()) extraRows.remove(extraRows.size() - 1);
        if (count) activity();
    }

    /** The small lines' texts for what is going on now (none on the plain map, none while quiet), [cams] what each tells of. */
    private static List<CharSequence> rowsNow(CardView b, List<BlitzerDe.Cam> cams) {
        List<CharSequence> rows = new ArrayList<>();
        int m = mode();
        if (quietNow()) return rows;
        if (BlitzerDe.ON && (BlitzerDe.routeLive() || m == M_DRIVE)) {
            if (m == M_NAV || m == M_DRIVE) {
                double[] sec = BlitzerWarn.sectionNow();
                // The section control's own card shows it already, with its gauge.
                boolean sectionCard = isOpen(b.alert) && alertOn && alertId == -1;
                if (sec != null && !sectionCard) {
                    String keep = BlitzerWarn.requiredLine(sec[3]);
                    String line = "⏱️ Ø " + Math.round(sec[0]) + (sec[1] > 0 ? " / " + Math.round(sec[1]) : "") + " km/h"
                            + (sec[2] >= 0 ? BlitzerDe.t(" · noch ", " · ") + BlitzerDe.distance(sec[2]) : "") + (keep.isEmpty() ? "" : " · " + keep);
                    rows.add(sec[1] > 0 && sec[0] > sec[1] ? colored(line, b.bad()) : line);
                    cams.add(null);
                }
                List<Object[]> next = upcoming(b);
                // On the motorway, lying on its side or in a small window: one line (the map needs the room).
                boolean landscape = b.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                int room = highway || landscape || builtCompact ? 1 : 2;
                for (int i = 1; i < next.size() && room > 0; i++) {
                    BlitzerDe.Cam cam = (BlitzerDe.Cam) next.get(i)[0];
                    double at = (Double) next.get(i)[1];
                    // On the strip already, in its place: told once is enough.
                    if (onBand(at)) continue;
                    room--;
                    // Hazards close together: one line for all of them.
                    int together = 1;
                    if (cam.hazard()) {
                        for (int k = i + 1; k < next.size(); k++) {
                            BlitzerDe.Cam c = (BlitzerDe.Cam) next.get(k)[0];
                            if (!c.hazard() || (Double) next.get(k)[1] - at > 2000) break;
                            together++;
                        }
                    }
                    if (together >= 3) {
                        rows.add("⚠️ " + together + BlitzerDe.t(" Gefahren auf 2 km ab ", " hazards within 2 km from ") + BlitzerDe.distance(at));
                        cams.add(null);
                        i += together - 1;
                    } else {
                        rows.add(BlitzerDe.emojiOf(cam) + " " + (cam.vmax > 0 && !cam.hazard() ? cam.vmax + " · " : "")
                                + BlitzerDe.nameOf(cam) + " · " + BlitzerDe.distance(at));
                        cams.add(cam);
                    }
                }
            }
        }
        return rows;
    }

    private static CharSequence colored(String text, int color) {
        SpannableStringBuilder s = new SpannableStringBuilder(text);
        s.setSpan(new ForegroundColorSpan(color), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** The cameras (fixed and mobile apart) and hazards in view -- or around you while the view is not known. */
    private static String around(String sep) {
        int[] n = BlitzerDe.counts(true);
        boolean inView = n[0] >= 0;
        List<String> parts = new ArrayList<>();
        if (BlitzerDe.BY_KIND) {
            parts.add(CardBrain.CAMS + " " + Math.max(0, inView ? n[0] : n[1]));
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

    /** The freshness line, with a small car at its end while the drive mode is on -- unless the main line already starts with one. */
    private static CharSequence statusLine() {
        CharSequence s = freshLine();
        if (!Drive.on() || (mode() == M_DRIVE && BlitzerDe.ON)) return s;
        SpannableStringBuilder t = new SpannableStringBuilder(s);
        if (t.length() > 0) t.append(" · ");
        return t.append(CardBrain.CAR);
    }

    /**
     * The freshness: muted until when, else how fresh what the card shows is (BlitzerDe.cardFreshness: with a route,
     * the route) -- green "aktuell" only when all of it was downloaded whole within two minutes ("Stand" within five);
     * yellow with the time of its oldest part, or where parts are missing; blue while loading; Blitzer.de's limit and
     * offline only when they leave something of it missing.
     */
    private static CharSequence freshLine() {
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            return dot(DOT_AMBER, "🔇 " + BlitzerDe.t("stumm bis ", "muted until ") + BlitzerDe.clock(BlitzerDe.MUTED_UNTIL)
                    + BlitzerDe.t(" · antippen: Ton an", " · tap: sound on"));
        }
        long[] f = freshness();
        long now = System.currentTimeMillis();
        switch ((int) f[0]) {
            case BlitzerDe.FRESH_NOW:
                return dot(DOT_GREEN, BlitzerDe.t("aktuell", "up to date"));
            case BlitzerDe.FRESH_OLDER:
                // A few minutes is the refresh's own rhythm (and Blitzer.de's): green; amber once it is older.
                return dot(BlitzerDe.green(f, now) ? DOT_GREEN : DOT_AMBER, BlitzerDe.t("Stand ", "as of ") + BlitzerDe.clock(f[1]));
            case BlitzerDe.FRESH_LOADING:
                return dot(DOT_BLUE, BlitzerDe.t("lädt …", "loading …"));
            case BlitzerDe.FRESH_PARTLY:
                return dot(DOT_AMBER, mode() == M_ROUTE || mode() == M_NAV ? BlitzerDe.t("Route noch nicht ganz geladen", "route not all loaded yet")
                        : BlitzerDe.t("nicht alles geladen – näher heran", "not all loaded – zoom in"));
            case BlitzerDe.FRESH_FAR:
                return dot(DOT_GREY, BlitzerDe.t("zum Laden näher heranzoomen", "zoom in to load"));
            case BlitzerDe.FRESH_LIMIT:
            case BlitzerDe.FRESH_OFFLINE: {
                long sec = Math.max(1, (f[1] - now + 999) / 1000);
                String in = sec < 60 ? sec + " s" : (sec + 59) / 60 + " min";
                return f[0] == BlitzerDe.FRESH_LIMIT ? dot(DOT_AMBER, BlitzerDe.t("Limit, weiter in ", "limit, again in ") + in + kept())
                        : dot(DOT_RED, BlitzerDe.t("offline, neu in ", "offline, again in ") + in + kept());
            }
            default:
                return "";
        }
    }

    /** Offline: what the phone still has, honestly -- " · 12 auf der Route gespeichert", " · 34 im Bild gespeichert". */
    private static String kept() {
        try {
            if (mode() != M_MAP && BlitzerDe.routeLive()) {
                BlitzerDe.Route r = BlitzerDe.route();
                int n = BlitzerDe.routeSummary(r, r == null ? 0 : Math.max(0, BlitzerWarn.progressOn(r)), true)[0];
                return " · " + n + BlitzerDe.t(" auf der Route gespeichert", " on the route, kept");
            }
            int[] c = BlitzerDe.counts(true);
            int n = Math.max(0, c[0] >= 0 ? c[0] : c[1]);
            return " · " + n + (c[0] >= 0 ? BlitzerDe.t(" im Bild gespeichert", " in view, kept") : BlitzerDe.t(" in der Nähe gespeichert", " nearby, kept"));
        } catch (Throwable t) {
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

    /** The freshness line now, over a held one (the refresh's own words while it waits). */
    private static void setStatusNow(CardView b, CharSequence text) {
        long hold = statusHold;
        statusHold = 0;
        setStatus(b, text);
        statusHold = hold;
    }

    /** The freshness line as last written, its dot included (the view shows it without, beside the live dot). */
    private static CharSequence statusShown;
    /** What stood small beside the dot, and whether the freshness was in words, as last written. */
    private static String tinyShown = "";
    private static boolean wordsShown;

    private static void setStatus(CardView b, CharSequence text) {
        setStatus(b, text, "");
    }

    /**
     * The freshness: as the dot alone beside the line, with [tiny] small beside it (the seconds of a wait) -- or, chosen,
     * in words under the line, its dot's colour on the live dot (sending out rings while it loads). Written only when
     * it changed, words or colour.
     */
    private static void setStatus(CardView b, CharSequence text, CharSequence tiny) {
        if (SystemClock.uptimeMillis() < statusHold) return;
        CharSequence t = text == null ? "" : text;
        String small = tiny == null ? "" : tiny.toString();
        boolean words = BlitzerDe.CARD_STATUS_TEXT;
        int color = dotColor(t);
        if (statusShown == null || !TextUtils.equals(statusShown, t) || !sameDot(statusShown, t) || !small.equals(tinyShown) || words != wordsShown) {
            // Only another length of what stands beside the line can change the card's width.
            boolean wider = statusShown == null || words != wordsShown || !TextUtils.equals(statusShown, t) || small.length() != tinyShown.length();
            statusShown = t;
            tinyShown = small;
            wordsShown = words;
            CharSequence w = color != 0 && t.length() >= 2 && t.charAt(0) == '●' ? t.subSequence(2, t.length()) : t;
            b.dot.setColor(color);
            b.dot.setPulsing(color == DOT_BLUE && words);
            show(b.dot, color != 0 ? View.VISIBLE : View.GONE);
            put(b.status, Glyph.decorate(w, false, b.dark));
            b.pipDot.setColor(color);
            b.pipDot.setPulsing(color == DOT_BLUE && !words);
            put(b.pipText, Glyph.decorate(small, false, b.dark));
            show(b.pipText, small.isEmpty() ? View.GONE : View.VISIBLE);
            inkOf(b.pipText, color == DOT_RED ? b.bad() : color == DOT_AMBER ? b.look.warning : b.soft());
            b.pip.setContentDescription(CardBrain.spoken(w));
            if (wider) snugSoon();
            if (!small.isEmpty() && !words) {
                BlitzerDe.MAIN.removeCallbacks(WAIT_TICK);
                BlitzerDe.MAIN.postDelayed(WAIT_TICK, 1000);
            }
        }
        show(b.statusRow, words && t.length() > 0 ? View.VISIBLE : View.GONE);
        show(b.pip, !words && !mini && color != 0 ? View.VISIBLE : View.GONE);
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

    /**
     * The line's text, only when it changed (a new text can lay out the whole window again), drawn with Maps' symbols:
     * cameras and hazards on discs in their colours.
     */
    private static void setChip(CardView b, CharSequence text) {
        TextView c = b.main;
        if (chipText != null && TextUtils.equals(chipText, text) && TextUtils.equals(c.getText(), text) && rowKey(chipText).equals(rowKey(text))) return;
        chipText = text;
        c.setText(Glyph.decorate(text, true, b.dark));
        if (!mini) activity();   // something new: it stays big a while (small, it only counts on)
        if (routePulse) {
            routePulse = false;
            if (!mini && b.getVisibility() == View.VISIBLE) pulse(b);
        }
    }

    // ---- small while there is nothing to tell ----------------------------------------------------------

    /** Whether the card is small (a button with the symbol, a tick or a wait, the dot), and when something last went on. */
    private static boolean mini;
    private static long lastActivity = SystemClock.uptimeMillis();
    /** After something went on (a tap, news, another mode), the card stays big this long before it is small again. */
    private static final long MINI_AFTER_MS = 4000;
    /** As before, with the cameras in view counted on the map (its setting): small after 15 s without news. */
    private static final long MINI_AFTER_COUNTING_MS = 15_000;

    /** Something went on (a touch, new text, another mode): the card stays big a while. */
    private static void activity() {
        lastActivity = SystemClock.uptimeMillis();
    }

    /** From the card itself: touched. */
    static void cardTouched() {
        activity();
        if (panelOpen) {
            BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, PANEL_MS);
        }
    }

    /**
     * Whether the card has nothing to tell now: the map without a route (unless the cameras in view are counted, as
     * chosen), a route with nothing on it -- known clear, or not known yet --, nothing within the preview's reach while navigating
     * or in the drive mode. Never with the pins off on the map, the warnings off on the way, a section control on.
     */
    private static boolean nothingToTell(CardView b, int m) {
        if (!BlitzerDe.ON) return false;
        if (m == M_MAP) return BlitzerDe.MAP;
        if ((m == M_NAV || m == M_DRIVE) && (!aheadAllowed() || BlitzerWarn.sectionNow() != null)) return false;
        if (m == M_DRIVE && Drive.route() == null) return false;
        if (!BlitzerDe.routeLive() && m != M_DRIVE) return m == M_ROUTE;
        if (m == M_ROUTE) return !CardBrain.anything(BlitzerDe.routeSummary(shownRoute(), 0, true));
        List<Object[]> next = upcoming(b);
        return next.isEmpty() || (BlitzerDe.CARD_QUIET && quiet);
    }

    /**
     * Small or big, as things are: small when there is nothing to tell (nothingToTell) and nothing goes on -- no
     * warning, button, actions, note --, a few seconds after the last news or touch; big again at once for anything.
     */
    private static void miniCheck() {
        CardView b = box.get();
        if (b == null || b.getParent() == null) return;
        if (!BlitzerDe.CARD_MINI || !BlitzerDe.CHIP || !BlitzerDe.ON) {
            if (mini) setMini(b, false);
            return;
        }
        int m = mode();
        boolean busy = alertOn || aheadOn || avoidOn || reportOn || panelOpen || wide || covered || hintOn || dragging
                || isOpen(b.explain) || (passLine != null && SystemClock.uptimeMillis() < passUntil)
                || (wazeLine != null && SystemClock.uptimeMillis() < wazeUntil);
        boolean nothing = !busy && nothingToTell(b, m);
        // No room above Maps' sheet for the whole card: small at once (the button fits where the card does not), and
        // small while the sheet stays up -- big again it would not fit again.
        if (tucked && !busy && !mini) miniForSheet = true;
        if (lastSheet == 0 || busy) miniForSheet = false;
        long wait = m == M_MAP && BlitzerDe.CARD_IN_VIEW ? MINI_AFTER_COUNTING_MS : MINI_AFTER_MS;
        boolean want = !busy && (miniForSheet || (nothing && SystemClock.uptimeMillis() - lastActivity > wait));
        if (want != mini) setMini(b, want);
        else if (mini) miniFace(b);
    }

    /** Small because Maps' sheet left no room for the whole card (until the sheet goes down). */
    private static boolean miniForSheet;

    /**
     * The small card's face: Blitzer.de's camera (the drive mode's car while it runs, a crossed-out bell while muted);
     * a tick for a route known clear, else the seconds until the next try while one waits; the freshness's dot.
     */
    private static void miniFace(CardView b) {
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        int m = mode();
        int glyph = muted ? Icons.MUTED : Drive.on() && m != M_NAV && m != M_ROUTE ? Icons.CAR : Icons.CAMERA_FIXED;
        boolean clear = m != M_MAP && routeClear() && nothingToTell(b, m);
        long[] f = freshness();
        String wait = f[0] == BlitzerDe.FRESH_LIMIT || f[0] == BlitzerDe.FRESH_OFFLINE ? CardBrain.waitShort(f[1] - System.currentTimeMillis()) : "";
        CharSequence st = statusLine();
        int dot = dotColor(st);
        int waitColor = f[0] == BlitzerDe.FRESH_OFFLINE ? DOT_RED : DOT_AMBER;
        b.face.set(glyph, clear, wait, waitColor, dot, dot == DOT_BLUE);
        String what = muted ? BlitzerDe.t("stumm", "muted") : clear ? CardBrain.spoken(b.main.getText()) : "Blitzer.de";
        b.face.setContentDescription("Blitzer.de: " + what + ", " + CardBrain.spoken(st) + BlitzerDe.t(" – antippen: öffnen", " – tap: open"));
        if (mini) b.setContentDescription(b.face.getContentDescription());
        if (wait.endsWith(" s")) {
            BlitzerDe.MAIN.removeCallbacks(WAIT_TICK);
            BlitzerDe.MAIN.postDelayed(WAIT_TICK, 1000);
        }
    }

    /** The small card's size: as Maps' own buttons on the right (measured on its screen), else 52 dp. */
    private static int miniSize(Context c) {
        int px = mapsButton;
        int least = dp(c, 44), most = dp(c, 64);
        return px >= least && px <= most ? px : dp(c, 52);
    }

    /** The width of Maps' square buttons at the right edge, as last seen (pixels; 0: none seen yet). */
    private static int mapsButton;

    /**
     * The card small ([on]): a button as Maps' own -- as big, as round or as square as they are -- with the symbol, a
     * tick or a wait, the dot, its right edge where it was; or big again. Both animated: the width glides, the corners
     * follow, the contents fade across.
     */
    private static void setMini(CardView b, boolean on) {
        try {
            mini = on;
            Trace.event(on ? "card: small (nothing to tell)" : "card: big again");
            Context c = b.getContext();
            if (on) {
                if (panelOpen) setPanel(false);
                int size = miniSize(c);
                b.face.setSize(size);
                miniFace(b);
                show(b.texts, View.GONE);
                show(b.refresh, View.GONE);
                show(b.pip, View.GONE);
                show(b.face, View.VISIBLE);
                b.face.setAlpha(0f);
                b.face.animate().alpha(1f).setDuration(160).setInterpolator(Look.Motion.ENTER).start();
                setOpen(b.extra, false);
                setOpen(b.band, false);
                b.setPadding(0, 0, 0, 0);
                corners(b, Look.mapsRect() ? dpf(c, Look.RECT_DP) : size / 2f);
                b.setContentDescription(b.face.getContentDescription());
                widthTo(b, size);
            } else {
                b.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
                corners(b, dpf(c, Look.cornerDp(24)));
                show(b.face, View.GONE);
                show(b.texts, View.VISIBLE);
                show(b.refresh, View.VISIBLE);
                b.texts.setAlpha(0f);
                b.texts.animate().alpha(1f).setDuration(170).setInterpolator(Look.Motion.ENTER).start();
                activity();
                chipText = null;
                statusShown = null;
                line(b);   // then as wide as it needs (snug)
            }
            drivePill(b);   // small: the drive mode's button folds away with the rest
        } catch (Throwable t) {
            BlitzerDe.log("card small: " + t);
        }
    }

    private static android.animation.ValueAnimator cornering;

    /** The card's corners to [px], smoothly (the button's round to the card's and back). */
    private static void corners(CardView b, float px) {
        if (cornering != null) cornering.cancel();
        float from = b.shape.getCornerRadius();
        if (Math.abs(from - px) < 0.5f) return;
        cornering = android.animation.ValueAnimator.ofFloat(from, px);
        cornering.setDuration(170);
        cornering.setInterpolator(Look.Motion.CHANGE);
        cornering.addUpdateListener(an -> b.shape.setCornerRadius((Float) an.getAnimatedValue()));
        cornering.start();
    }

    /** Where the width's animation goes (pixels): asked again for the same, it runs on rather than starting over. */
    private static int widenTarget;

    /** The card's width animated to [to], its right edge staying where it is. */
    private static void widthTo(CardView b, int to) {
        if (!(b.getLayoutParams() instanceof FrameLayout.LayoutParams) || !(b.getParent() instanceof View)) return;
        View parent = (View) b.getParent();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        if (parent.getWidth() > 0) anchorRight(b, lp, parent);
        int from = lp.width > 0 ? lp.width : b.getWidth() > 0 ? b.getWidth() : cardWidth;
        if (widener != null && widener.isRunning() && widenTarget == to) return;
        if (widener != null) widener.cancel();
        if (from == to) return;
        widenTarget = to;
        widener = android.animation.ValueAnimator.ofInt(from, to);
        widener.setDuration(160);
        widener.setInterpolator(Look.Motion.CHANGE);
        widener.addUpdateListener(an -> {
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) b.getLayoutParams();
            l.width = (Integer) an.getAnimatedValue();
            b.setLayoutParams(l);
        });
        widener.start();
    }

    // ---- the dot explains itself ---------------------------------------------------------------------

    private static final Runnable EXPLAIN_END = () -> {
        CardView b = box.get();
        if (b != null) setOpen(b.explain, false);
    };

    /** The status line tapped: not green, why (folding open for 12 s); green, as a tap on the card. */
    private static void statusTapped(CardView b) {
        activity();
        // Muted: the tap gives the sound back (the line says so).
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis()) {
            Activity a = host.get();
            if (a != null) {
                BlitzerWarn.muteAll(a, 0);
                b.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                android.widget.Toast.makeText(a, BlitzerDe.t("Warnungen wieder mit Ton", "Warnings with sound again"), android.widget.Toast.LENGTH_SHORT).show();
                Trace.event("card: unmuted by the status line");
                lastChipUpdate = 0;
                dataChanged();
            }
            return;
        }
        long[] f = freshness();
        // In words, a green line needs no explaining (a tap on it is one on the card); the dot alone always does.
        if (BlitzerDe.CARD_STATUS_TEXT && f[0] == BlitzerDe.FRESH_NOW && !isOpen(b.explain)) {
            b.performClick();
            return;
        }
        if (isOpen(b.explain)) {
            EXPLAIN_END.run();
            return;
        }
        int m = mode();
        put(b.explain, Glyph.decorate(BlitzerDe.cardFreshnessWhy(m == M_ROUTE, m == M_NAV), false, b.dark));
        setOpen(b.explain, true);
        BlitzerDe.MAIN.removeCallbacks(EXPLAIN_END);
        BlitzerDe.MAIN.postDelayed(EXPLAIN_END, 12_000);
        Trace.event("card: status explained");
    }

    // ---- once: what does not work here ------------------------------------------------------------

    private static boolean hintOn, hintsDone;
    private static final Runnable HINT_END = () -> {
        hintOn = false;
        CardView b = box.get();
        if (b != null) setOpen(b.hint, false);
    };

    /** A line in the card for 12 s (amber), tap: the settings' diagnosis. Each text once per start of Maps. */
    private static final java.util.Set<String> HINTS_SHOWN = new java.util.HashSet<>();

    static void hint(String text) {
        BlitzerDe.MAIN.post(() -> {
            CardView b = box.get();
            if (b == null || covered || text == null || !HINTS_SHOWN.add(text)) return;
            put(b.hint, Glyph.decorate("⚠ " + text, false, b.dark));
            hintOn = true;
            if (mini) setMini(b, false);
            setOpen(b.hint, true);
            BlitzerDe.MAIN.removeCallbacks(HINT_END);
            BlitzerDe.MAIN.postDelayed(HINT_END, 12_000);
            Trace.event("card hint: " + text);
        });
    }

    /** Once per start of Maps: the patch's hooks missing in this Maps version, no location, the guard held back. */
    private static void hints(Activity a) {
        if (hintsDone) return;
        hintsDone = true;
        List<String> lost = new ArrayList<>();
        if (!Hooks.applied().isEmpty()) {
            if (!Hooks.has("pins")) lost.add(BlitzerDe.t("Pins auf der Karte", "pins on the map"));
            if (!Hooks.has("camera")) lost.add(BlitzerDe.t("Pins antippen, „Hier melden“, der Karte folgen", "tapping pins, \"report here\", following the map"));
            if (!Hooks.has("directions")) lost.add(BlitzerDe.t("Route und Sperrungen umfahren", "the route and avoiding closures"));
            if (!Hooks.has("navigation")) lost.add(BlitzerDe.t("Navigation erkennen", "knowing navigation"));
        }
        if (!lost.isEmpty()) {
            hint(BlitzerDe.t("In dieser Maps-Version geht nicht: ", "Not in this Maps version: ") + TextUtils.join(", ", lost)
                    + BlitzerDe.t(" (antippen: Diagnose)", " (tap: diagnostics)"));
            return;
        }
        if (a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
                && a.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            hint(BlitzerDe.t("Maps hat keinen Standort: keine Warnungen", "Maps has no location: no warnings"));
            return;
        }
        if (Pocket.on()) {
            try {
                android.os.PowerManager pm = (android.os.PowerManager) a.getSystemService(Context.POWER_SERVICE);
                long day = System.currentTimeMillis() / 86_400_000L;
                if (pm != null && !pm.isIgnoringBatteryOptimizations(a.getPackageName())
                        && BlitzerDe.prefs(a).getLong("blitzer_guard_hint_day", -1) != day) {
                    BlitzerDe.prefs(a).edit().putLong("blitzer_guard_hint_day", day).apply();
                    hint(BlitzerDe.t("Vibrationswarnung: Akku-Optimierung für Maps ausschalten, sonst kann das Handy sie beenden (antippen)",
                            "Vibration warning: switch battery optimisation off for Maps, or the phone may stop it (tap)"));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    // ---- out of the way of Maps' buttons ---------------------------------------------------------

    /** Where the card was moved out of the way to (pixels from its own place), and the animation getting it there. */
    private static int evadeX, evadeY;
    private static android.animation.AnimatorSet evading;
    private static boolean dragging;
    /** A place out of the way worked out but not moved to yet, and how many looks in a row it came out the same. */
    private static int evadeNextX, evadeNextY, evadeSeen;

    /**
     * Twice a second, not while navigating: Maps' own buttons, bars and cards under the card (drawn over the map, not
     * the map itself) -- the card moves below them (or to their left) while they stay, then back to its own place. Only
     * for what stays: a place is moved to when two looks in a row found it, and back only after three. Navigating the
     * card stays at its place for navigation (where it was put, or its own): nothing moves on the screen but the map,
     * and Maps' screen is not looked through while it drives the map along.
     */
    private static void evade(Activity a, CardView b) {
        if (Gps.navigatingNow()) {
            evadeNav(a, b);
            return;
        }
        // Not while it is moved, spread, its actions are open (they may reach over Maps' buttons for a moment), or a
        // finger moves the map (Maps' buttons come and go with it).
        if (dragging || wide || panelOpen || covered || faded || (b.getVisibility() != View.VISIBLE && !tucked) || !(b.getParent() instanceof View)
                || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            evadeSeen = 0;
            return;
        }
        View parent = (View) b.getParent();
        // Its top part counts (what it always shows): a warning folding open below does not push it around.
        int pw = parent.getWidth(), ph = parent.getHeight(), w = b.getWidth(), h = Math.min(b.getHeight(), dp(a, 120));
        if (pw == 0 || ph == 0 || w == 0 || h == 0) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        int left = (lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT ? pw - lp.rightMargin - w : lp.leftMargin;
        android.graphics.Rect home = new android.graphics.Rect(left, lp.topMargin, left + w, lp.topMargin + h);
        List<android.graphics.Rect> things = obstacles(a, pw, ph);
        int gap = dp(a, 8), dx = 0, dy = 0;
        android.graphics.Rect at = new android.graphics.Rect(home);
        for (int round = 0; round < 3; round++) {
            int bottom = -1, leftmost = Integer.MAX_VALUE;
            for (android.graphics.Rect r : things) {
                if (!android.graphics.Rect.intersects(r, at)) continue;
                bottom = Math.max(bottom, r.bottom);
                leftmost = Math.min(leftmost, r.left);
            }
            if (bottom < 0) break;
            if (bottom + gap + h <= ph - dp(a, 96)) {
                at.offsetTo(at.left, bottom + gap);
            } else if (leftmost - gap - w >= gap) {
                at.offsetTo(leftmost - gap - w, at.top);
            } else {
                at.set(home);   // no room: stays where it is
                break;
            }
        }
        // Maps' sheet pulled half up (search results, a place): the whole card stays above its top edge -- moved up, and
        // left of Maps' buttons there; no room above it at all: out of sight until the sheet goes down again.
        int full = b.getHeight(), sheet = lastSheet;
        boolean tuck = false;
        if (sheet > 0 && at.top + full > sheet - gap) {
            at.offsetTo(at.left, sheet - gap - full);
            for (int round = 0; round < 3; round++) {
                android.graphics.Rect whole = new android.graphics.Rect(at.left, at.top, at.right, at.top + full);
                int leftmost = Integer.MAX_VALUE;
                for (android.graphics.Rect r : things) {
                    if (r.top >= sheet - gap) continue;   // inside the sheet itself
                    if (android.graphics.Rect.intersects(r, whole)) leftmost = Math.min(leftmost, r.left);
                }
                if (leftmost == Integer.MAX_VALUE) break;
                if (leftmost - gap - w >= gap) at.offsetTo(leftmost - gap - w, at.top);
                else {
                    tuck = true;
                    break;
                }
            }
            if (at.top < dp(a, 56)) tuck = true;   // up under the search bar: no room
            // A warning is never put out of sight: then it stays where it was, over the sheet.
            if (tuck && (alertOn || aheadOn)) {
                tuck = false;
                at.set(home);
            }
        }
        if (tuck != tucked) {
            tucked = tuck;
            Trace.event(tuck ? "card: no room above Maps' sheet, out of sight" : "card: room again");
            render();
            if (tuck) {
                miniCheck();   // on the map: small at once -- the round button may well fit
                return;
            }
        }
        if (tuck) return;
        dx = at.left - home.left;
        dy = at.top - home.top;
        // A few pixels are no reason to move.
        int still = dp(a, 6);
        if (Math.abs(dx - evadeX) < still && Math.abs(dy - evadeY) < still) {
            evadeSeen = 0;
            return;
        }
        if (evadeSeen > 0 && Math.abs(dx - evadeNextX) < still && Math.abs(dy - evadeNextY) < still) {
            evadeSeen++;
        } else {
            evadeNextX = dx;
            evadeNextY = dy;
            evadeSeen = 1;
        }
        // Further out of the way at the second look; back (or less far) only once that stayed so a while. Just after
        // another mode (Maps' screen built anew for it), at the first look.
        boolean back = Math.abs(dx) + Math.abs(dy) < Math.abs(evadeX) + Math.abs(evadeY);
        boolean settling = SystemClock.uptimeMillis() < settleUntil;
        if (evadeSeen < (settling ? 1 : back ? 3 : 2)) return;
        evadeSeen = 0;
        moveAside(b, dx, dy);
    }

    /**
     * Navigating: only Maps' green banner at the top (the next turn, lanes, "then") is kept clear -- the card goes
     * below it, and back up when it gets short again. Maps' other buttons come and go too often there to dodge them.
     */
    private static void evadeNav(Activity a, CardView b) {
        if (dragging || wide || panelOpen || covered || faded || (b.getVisibility() != View.VISIBLE && !tucked) || !(b.getParent() instanceof View)
                || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            evadeSeen = 0;
            return;
        }
        View parent = (View) b.getParent();
        int pw = parent.getWidth(), ph = parent.getHeight(), h = Math.min(b.getHeight(), dp(a, 120));
        if (pw == 0 || ph == 0 || h == 0) return;
        List<android.graphics.Rect> things = obstacles(a, pw, ph);   // notes lastTopBar too
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        int gap = dp(a, 8), dy = 0, dx = 0;
        if (lastTopBar > 0 && lp.topMargin < lastTopBar + gap && lastTopBar + gap + h <= ph - dp(a, 96)) dy = lastTopBar + gap - lp.topMargin;
        // Maps' column of round buttons on the right (sound, search, report ...): the card keeps to its left, where
        // there is room for it -- the buttons stay reachable.
        if ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
            int right = pw - lp.rightMargin, left = right - b.getWidth(), top = lp.topMargin + dy, bottom = top + h;
            int column = Integer.MAX_VALUE;
            for (android.graphics.Rect r : things) {
                if (r.right < pw - dp(a, 28) || r.width() > dp(a, 88) || r.height() > dp(a, 88) || r.top < lastTopBar) continue;
                if (r.bottom <= top || r.top >= bottom) continue;
                column = Math.min(column, r.left);
            }
            if (column != Integer.MAX_VALUE && column - gap < right && left + (column - gap - right) >= gap) dx = column - gap - right;
        }
        // Navigation's sheet pulled up (its menu: search along the route, the route's list, traffic ...): above it when
        // there is room, else out of sight while it is up -- a warning stays, over it.
        int full = b.getHeight(), sheet = lastSheet;
        boolean tuck = false;
        if (sheet > 0 && lp.topMargin + dy + full > sheet - gap) {
            int up = sheet - gap - full;
            if (up >= Math.max(dp(a, 56), lastTopBar + gap)) dy = up - lp.topMargin;
            else tuck = !(alertOn || aheadOn);
        }
        if (tuck != tucked) {
            tucked = tuck;
            Trace.event(tuck ? "card: navigation's sheet is up, out of sight" : "card: navigation's sheet down, back");
            render();
            if (tuck) {
                miniCheck();   // small at once: the button may well fit above the sheet
                return;
            }
        }
        if (tuck) return;
        int still = dp(a, 6);
        if (Math.abs(dx - evadeX) < still && Math.abs(dy - evadeY) < still) {
            evadeSeen = 0;
            return;
        }
        if (evadeSeen > 0 && Math.abs(dx - evadeNextX) < still && Math.abs(dy - evadeNextY) < still) evadeSeen++;
        else {
            evadeNextX = dx;
            evadeNextY = dy;
            evadeSeen = 1;
        }
        // Out of the way at the second look (a second apart); back only once that stayed so a while -- just after the
        // navigation started (its banner coming), at the first.
        boolean back = Math.abs(dx) + Math.abs(dy) < Math.abs(evadeX) + Math.abs(evadeY);
        boolean settling = SystemClock.uptimeMillis() < settleUntil;
        if (evadeSeen < (settling ? 1 : back ? 3 : 2)) return;
        evadeSeen = 0;
        moveAside(b, dx, dy);
    }

    /**
     * The bottom of a bar as wide as the screen at its top (navigation's green banner, the directions' from-and-to
     * panel), found by the last look at Maps' screen; 0: none. The card keeps below it.
     */
    private static int lastTopBar;

    /** No room for the card above Maps' sheet: it is out of sight (rendered invisible) until there is again. */
    private static boolean tucked;

    /** The top of Maps' sheet pulled part way up, found by the last look at Maps' screen (obstacles); 0: none. */
    private static int lastSheet;
    private static long lastSheetAt;
    /** The screen's size for the look under way (collect). */
    private static int walkW, walkH;

    /** For the drive mode: Maps' sheet (search results, a place) is half up now -- the map is not pulled back to you. */
    static boolean sheetUpNow() {
        return lastSheet > 0 && SystemClock.uptimeMillis() - lastSheetAt < 2000 && box.get() != null;
    }

    /** The card moved [dx], [dy] from its own place, smoothly. */
    private static void moveAside(View b, int dx, int dy) {
        evadeX = dx;
        evadeY = dy;
        Trace.event("card: out of the way by " + dx + "," + dy);
        if (evading != null) evading.cancel();
        evading = new android.animation.AnimatorSet();
        evading.playTogether(android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_X, dx),
                android.animation.ObjectAnimator.ofFloat(b, View.TRANSLATION_Y, dy));
        evading.setDuration(220);
        evading.start();
    }

    /** The card back at its own place at once (a drag starts, it is built again). */
    private static void unevade(View b) {
        if (evading != null) evading.cancel();
        evadeX = evadeY = 0;
        evadeSeen = 0;
        b.setTranslationX(0);
        b.setTranslationY(0);
    }

    /**
     * Maps' buttons, bars and small cards over the map (in its window, pixels): views drawn above the map's branch that
     * show something (a background) or take a touch -- not the clear layers as large as the map, not sheets over most of it.
     */
    private static List<android.graphics.Rect> obstacles(Activity a, int pw, int ph) {
        List<android.graphics.Rect> out = new ArrayList<>();
        lastSheet = 0;
        sheetView = new WeakReference<>(null);
        buttonsSeen = 0;
        lastTopBar = 0;
        lastSheetAt = SystemClock.uptimeMillis();
        walkW = pw;
        walkH = ph;
        View s = NavPins.mapSurface(a);
        if (s == null) return out;
        long screen = (long) pw * ph;
        View child = s;
        android.view.ViewParent p = s.getParent();
        while (p instanceof ViewGroup && out.size() < 60) {
            ViewGroup g = (ViewGroup) p;
            int at = g.indexOfChild(child);
            for (int i = at + 1; i < g.getChildCount(); i++) collect(g.getChildAt(i), screen, out, 0);
            child = g;
            p = g.getParent();
        }
        if (buttonsSeen > 0 && buttonsSeen != mapsButton) {
            mapsButton = buttonsSeen;
            CardView b = box.get();
            if (b != null && mini && b.face.size() != miniSize(a)) {
                b.face.setSize(miniSize(a));
                widthTo(b, miniSize(a));
            }
        }
        return out;
    }

    /** Maps' square buttons at the right edge seen in this look (the widest), 0: none. */
    private static int buttonsSeen;
    /** Maps' sheet found by the last look (SHEET_WATCH follows where its top is, between the looks), and that top. */
    private static WeakReference<View> sheetView = new WeakReference<>(null);
    private static int watchedTop;

    /**
     * Whether [bg] surely paints a solid area: a colour, a shape or Material's shape in an opaque colour. Unknown
     * kinds are not (a gradient, a scrim).
     */
    private static boolean solid(android.graphics.drawable.Drawable bg) {
        try {
            if (bg instanceof android.graphics.drawable.ColorDrawable) {
                return android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) >= 200;
            }
            if (bg.getOpacity() == android.graphics.PixelFormat.OPAQUE) return true;
            if (bg instanceof GradientDrawable && android.os.Build.VERSION.SDK_INT >= 24) {
                android.content.res.ColorStateList c = ((GradientDrawable) bg).getColor();
                return c != null && android.graphics.Color.alpha(c.getDefaultColor()) >= 200;
            }
            // Material's own shape (a bottom sheet's): its fill colour, by name.
            java.lang.reflect.Method fill = bg.getClass().getMethod("getFillColor");
            Object c = fill.invoke(bg);
            return c instanceof android.content.res.ColorStateList && android.graphics.Color.alpha(((android.content.res.ColorStateList) c).getDefaultColor()) >= 200;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Four times a second while Maps' sheet is known: has its top moved (pulled up or down)? Then the card looks
     * again at once -- out of sight as the sheet comes up, back as it goes down, not up to a second later.
     */
    private static final Runnable SHEET_WATCH = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null || b.getParent() == null) return;
            View sv = sheetView.get();
            if (sv != null && lastSheet > 0) {
                int top;
                if (!sv.isShown() || !sv.isAttachedToWindow()) {
                    top = 0;
                } else {
                    sv.getLocationInWindow(XY);
                    top = XY[1];
                }
                // Moved since it was last seen (once per move: the look then notes the new top).
                if (Math.abs(top - watchedTop) > dp(b.getContext(), 16)) {
                    watchedTop = top;
                    BlitzerDe.MAIN.removeCallbacks(COVER);
                    BlitzerDe.MAIN.post(COVER);
                }
            }
            BlitzerDe.MAIN.postDelayed(this, 250);
        }
    };

    /** Where a view is in its window (main thread only; one array for every look). */
    private static final int[] XY = new int[2];

    private static void collect(View v, long screen, List<android.graphics.Rect> out, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.5f || depth > 25 || out.size() >= 60) return;
        if (v == box.get() || v == searchButton.get() || v == edge.get() || v == driveButton.get()) return;
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0) return;
        long area = (long) w * h;
        android.graphics.drawable.Drawable bg = v.getBackground();
        boolean painted = bg != null && bg.getOpacity() != android.graphics.PixelFormat.TRANSPARENT
                && !(bg instanceof android.graphics.drawable.ColorDrawable && android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) < 16);
        // Maps' sheet pulled part way up (as wide as the screen, from the bottom up, painted): its top is noted, and
        // what is in it is no obstacle of its own -- the card keeps above the whole sheet (evade). In the same look.
        if (w >= walkW * 0.85f && bg != null && bg.getAlpha() >= 200
                && !(bg instanceof android.graphics.drawable.ColorDrawable && android.graphics.Color.alpha(((android.graphics.drawable.ColorDrawable) bg).getColor()) < 200)) {
            v.getLocationInWindow(XY);
            int top = XY[1];
            // Pulled up high (navigation's menu, a list nearly all the way up): a sheet too, when it is surely solid --
            // a clear layer as large as the screen must not hide the card.
            boolean high = top <= walkH * 0.12f && top > dp(v.getContext(), 24) && solid(bg);
            if (top + h >= walkH - 4 && (top > walkH * 0.12f || high) && top < walkH - dp(v.getContext(), 40)) {
                if (lastSheet == 0 || top < lastSheet) {
                    lastSheet = top;
                    watchedTop = top;
                    sheetView = new WeakReference<>(v);
                }
                return;
            }
            // A bar across the top (navigation's green banner, the directions' panel): an obstacle as wide as it is --
            // too large to count as one of Maps' buttons, it used to be ignored and the card sat on it.
            if (top <= walkH * 0.15f && top + h <= walkH * 0.6f && h >= dp(v.getContext(), 40)) {
                lastTopBar = Math.max(lastTopBar, top + h);
                out.add(new android.graphics.Rect(XY[0], top, XY[0] + w, top + h));
                return;
            }
        }
        boolean takes = v.isClickable() && area <= screen / 12;
        if ((painted && area <= screen / 5) || takes) {
            // Where it is, only for what counts (not for every layer on the way to it).
            v.getLocationInWindow(XY);
            out.add(new android.graphics.Rect(XY[0], XY[1], XY[0] + w, XY[1] + h));
            // One of Maps' square buttons at the right edge (layers, compass, sound ...): the small card takes its size.
            android.content.Context c = v.getContext();
            if (takes && XY[0] + w >= walkW - dp(c, 40) && Math.abs(w - h) <= dp(c, 6) && w >= dp(c, 40) && w <= dp(c, 72)) {
                buttonsSeen = buttonsSeen == 0 ? w : Math.max(buttonsSeen, w);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), screen, out, depth + 1);
        }
    }

    // ---- faint while the map moves ---------------------------------------------------------------

    private static android.animation.ObjectAnimator fading;
    private static boolean faded;
    /** The finger off the map: the card back, and what is in view counted at once (not up to 1.5 s later). */
    private static final Runnable UNFADE = () -> {
        fade(false);
        lastChipUpdate = 0;
        dataChanged();
    };

    /**
     * From PinTaps: the map is being dragged or pinched ([on]), or let go (the card comes back a moment later) -- with
     * nothing to tell, small then at once: the map is what you turned to.
     */
    static void mapGesture(boolean on) {
        BlitzerDe.MAIN.removeCallbacks(UNFADE);
        if (on) {
            fade(true);
            if (!panelOpen) lastActivity = SystemClock.uptimeMillis() - MINI_AFTER_COUNTING_MS;
        } else {
            BlitzerDe.MAIN.postDelayed(UNFADE, 500);
        }
    }

    private static void fade(boolean on) {
        CardView b = box.get();
        if (b == null || faded == on) return;
        faded = on;
        if (fading != null) fading.cancel();
        fading = android.animation.ObjectAnimator.ofFloat(b, View.ALPHA, on ? 0.35f : 1f);
        fading.setDuration(on ? 150 : 250);
        fading.start();
    }

    private static volatile long mapTouchedAt = -100_000L;

    /** From PinTaps: a finger on the map itself (down, up). */
    static void mapTouched() {
        mapTouchedAt = SystemClock.uptimeMillis();
    }

    /** When a finger was last on the map (uptime ms). */
    static long mapTouchedAt() {
        return mapTouchedAt;
    }

    /**
     * From PinTaps: a finger went down at [rawX], [rawY]; not on the card: its actions close, and with nothing to tell
     * it is small again at once -- the map is what you turned to.
     */
    static void touchedAt(float rawX, float rawY) {
        CardView b = box.get();
        if (b == null || !panelOpen) return;
        int[] xy = new int[2];
        b.getLocationOnScreen(xy);
        if (rawX < xy[0] || rawY < xy[1] || rawX > xy[0] + b.getWidth() || rawY > xy[1] + b.getHeight()) {
            setPanel(false);
            lastActivity = SystemClock.uptimeMillis() - MINI_AFTER_COUNTING_MS;
            BlitzerDe.MAIN.post(BlitzerBanner::miniCheck);
        }
    }

    // ---- the drive's look: larger on the motorway, bigger touch targets while navigating ---------------

    private static boolean highway;
    private static long fastSince, slowSince;

    /** Faster than 90 km/h for 8 s: larger metres, fewer details; below 70 for 20 s: as before. */
    private static void driveLook(CardView b) {
        float v = BlitzerWarn.speed();
        long now = SystemClock.uptimeMillis();
        if (v >= 90) {
            slowSince = 0;
            if (fastSince == 0) fastSince = now;
            if (!highway && now - fastSince > 8000) setHighway(b, true);
        } else if (v < 70) {
            fastSince = 0;
            if (slowSince == 0) slowSince = now;
            if (highway && now - slowSince > 20_000) setHighway(b, false);
        }
    }

    private static void setHighway(CardView b, boolean on) {
        highway = on;
        float k = on ? 1.2f : 1f;
        Context c = b.getContext();
        CardView.size(b.distance, 26 * b.scale * k);
        b.ring.setSize(Math.round(dp(c, 46) * b.scale * k));
        b.sign.setSize(Math.round(dp(c, 36) * b.scale * k));
        CardView.size(b.title, 15 * b.scale * (on ? 1.1f : 1f));
        extraShown = "";   // the small lines written again in their size
        Trace.event(on ? "card: motorway look" : "card: town look");
    }

    /** Bigger buttons while navigating (a finger in a moving car), as before otherwise. */
    private static boolean bigTouch;

    private static void touchSizes(Activity a, CardView b, boolean big) {
        if (bigTouch == big) return;
        bigTouch = big;
        int v = dp(a, big ? 12 : 8), hz = dp(a, 16);
        for (TextView t : new TextView[]{b.avoid, b.report, b.drive}) {
            t.setPadding(hz, v, hz, v);
            t.setMinHeight(dp(a, big ? 48 : 40));
        }
        // Navigating, Material's 48 dp for a finger in a moving car.
        b.refresh.setSize(dp(a, big ? 44 : 36));
    }

    // ---- keeping it fresh by itself -----------------------------------------------------------------

    private static long olderSince, autoRefreshedAt;

    /** "Stand HH:mm" for a minute with the connection there: loaded again by itself (at most every 5 minutes). */
    private static void autoRefresh(long[] f) {
        long now = SystemClock.uptimeMillis();
        if (f[0] != BlitzerDe.FRESH_OLDER || covered) {
            olderSince = 0;
            return;
        }
        if (olderSince == 0) olderSince = now;
        if (now - olderSince < 60_000 || (autoRefreshedAt != 0 && now - autoRefreshedAt < 5 * 60_000L)) return;
        autoRefreshedAt = now;
        olderSince = 0;
        Trace.event("card: refreshed by itself (stale for a minute)");
        BlitzerDe.refreshNow();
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
        // Quick and soft, as Maps' own sheets: opening a little slower than closing; a part resizing in between.
        anim.setDuration(open ? (from == 0 ? 210 : 170) : 150);
        anim.setInterpolator(open ? Look.Motion.ENTER : Look.Motion.CHANGE);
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

    /**
     * [part], open already, after its contents changed (a line more or fewer): from the height it had to the one it
     * needs now, smoothly -- the card's edge glides instead of jumping. Nothing when its height stays.
     */
    private static void resize(View part) {
        try {
            if (!isOpen(part) || part.getVisibility() != View.VISIBLE) return;
            ViewGroup.LayoutParams lp = part.getLayoutParams();
            int now = lp.height >= 0 ? lp.height : part.getHeight();
            if (now <= 0) return;
            part.measure(View.MeasureSpec.makeMeasureSpec(innerWidth(part), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            if (Math.abs(part.getMeasuredHeight() - now) <= 1) return;
            fold(part, true);
        } catch (Throwable t) {
            BlitzerDe.log("card resize: " + t);
        }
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
        if (on && mini) setMini(b, false);
        if (on == wide) return;
        wide = on;
        Trace.event("card " + (on ? "wide" : "narrow") + (auto ? " (5 s)" : ""));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        anchorRight(b, lp, parent);
        int from = lp.width > 0 ? lp.width : b.getWidth() > 0 ? b.getWidth() : cardWidth;
        int to = on ? Math.max(cardWidth, parent.getWidth() - lp.rightMargin - dp(b.getContext(), 8)) : cardWidth;
        if (widener != null) widener.cancel();
        widenTarget = to;
        widener = android.animation.ValueAnimator.ofInt(from, to);
        widener.setDuration(220);
        widener.setInterpolator(Look.Motion.CHANGE);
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
            if (!wide && cardWidth > 0 && b.getWidth() < cardWidth) widthTo(b, cardWidth);   // the actions need the room
        } else {
            snugSoon();
        }
        setOpen(b.panel, open);
    }

    private static void fillPanel(Activity a, CardView b) {
        b.panel.removeAllViews();
        View top = new View(a);
        top.setBackgroundColor(b.look.outlineVariant);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1)));
        tl.topMargin = dp(a, 2);
        tl.bottomMargin = dp(a, 8);
        b.panel.addView(top, tl);
        // Quick switches: pins, mute, chime, voice, the screen-off guard.
        toggles(a, b);
        // What the card shows now: its details, away for now, and never again (a camera).
        BlitzerDe.Cam cam = isOpen(b.alert) && (alertOn || aheadOn) ? BlitzerWarn.current() : null;
        if (cam != null) {
            action(a, b, "ℹ️ " + BlitzerDe.t("Details: ", "Details: ") + BlitzerDe.emojiOf(cam) + " " + BlitzerDe.title(cam), () -> Details.show(a, cam));
            action(a, b, "✕ " + BlitzerDe.t("Diese Warnung ausblenden", "Dismiss this warning"), () -> BlitzerWarn.dismiss(a, cam));
            if (!cam.hazard()) action(a, b, "🚫 " + BlitzerDe.t("Vor diesem Blitzer nie mehr warnen", "Never warn about this camera"), () -> BlitzerWarn.mute(a, cam));
        }
        List<Object[]> route = BlitzerDe.routeList();
        List<Object[]> way = mode() == M_DRIVE ? BlitzerDe.driveList() : java.util.Collections.emptyList();
        if (!route.isEmpty()) {
            action(a, b, "📋 " + BlitzerDe.t("Auf der Route", "On the route") + " (" + route.size() + ")", () -> routeList(a));
        } else if (!way.isEmpty()) {
            action(a, b, "📋 " + BlitzerDe.t("Auf deinem Weg", "On your way") + " (" + way.size() + ")",
                    () -> Details.list(a, BlitzerDe.t("Auf deinem Weg", "On your way"), BlitzerDe.driveList(), true));
        } else if (mode() == M_MAP && BlitzerDe.MAP) {
            List<Object[]> seen = BlitzerDe.inViewList();
            if (!seen.isEmpty()) {
                action(a, b, "📋 " + BlitzerDe.t("Alles im Bild", "All in view") + " (" + seen.size() + ")",
                        () -> Details.list(a, BlitzerDe.t("Im Bild", "In view"), BlitzerDe.inViewList(), false));
            }
        }
        if (Drive.ENABLED && !Gps.navigatingNow()) {
            action(a, b, CardBrain.CAR + " " + (Drive.on() ? BlitzerDe.t("Fahrmodus ausschalten", "Switch the drive mode off")
                    : BlitzerDe.t("Fahrmodus: Blitzer auf meinem Weg", "Drive mode: cameras on my way")), () -> {
                Drive.toggle(a);
                driveChanged();
            });
        }
        if (!Gps.navigatingNow() && BlitzerDe.MAP) action(a, b, "🔍 " + BlitzerDe.t("In diesem Gebiet suchen", "Search this area"), () -> searchHere(a));
        action(a, b, "📣 " + BlitzerDe.t("Melden (wo ich bin)", "Report (where I am)"), () -> Report.here(a));
        action(a, b, "⚙️ " + BlitzerDe.t("Einstellungen", "Settings"), () -> BlitzerSettings.open(a, null));
        FrameRate.neutral(b.panel);
    }

    /** A switch in the quick row: on or off. */
    private interface Flip {
        void set(boolean on);
    }

    /** The quick row: a symbol and a word each, lit while on (as Maps' own filter chips); a tap switches it (the actions stay open). */
    private static void toggles(Activity a, CardView b) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        toggle(a, b, row, "📍", BlitzerDe.t("Pins", "Pins"), BlitzerDe.MAP, on -> BlitzerDe.set(a, BlitzerDe.KEY_MAP, on));
        toggle(a, b, row, "🔕", BlitzerDe.t("Stumm 1 h", "Mute 1 h"), muted, on -> BlitzerWarn.muteAll(a, on ? 60 : 0));
        toggle(a, b, row, "🔊", BlitzerDe.t("Ton", "Chime"), BlitzerDe.CHIME, on -> BlitzerDe.set(a, BlitzerDe.KEY_CHIME, on));
        toggle(a, b, row, "🗣️", BlitzerDe.t("Ansage", "Voice"), BlitzerDe.VOICE, on -> BlitzerDe.set(a, BlitzerDe.KEY_VOICE, on));
        toggle(a, b, row, "📳", BlitzerDe.t("Wächter", "Guard"), BlitzerDe.POCKET, on -> BlitzerDe.set(a, BlitzerDe.KEY_POCKET, on));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.bottomMargin = dp(a, 6);
        b.panel.addView(row, rl);
    }

    private static void toggle(Activity a, CardView b, LinearLayout row, String icon, String label, boolean on, Flip flip) {
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(a, 2), dp(a, bigTouch ? 9 : 7), dp(a, 2), dp(a, bigTouch ? 9 : 7));
        cell.setClickable(true);
        TextView i = CardView.text(a, bigTouch ? 20 : 18, false);
        i.setText(Glyph.decorate(icon, false, b.dark));
        i.setGravity(Gravity.CENTER);
        i.setIncludeFontPadding(false);
        TextView l = CardView.text(a, 10.5f, true);
        l.setText(label);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = dp(a, 2);
        cell.addView(i);
        cell.addView(l, ll);
        final boolean[] state = {on};
        Look.Palette p = b.look;
        Runnable paint = () -> {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dpf(a, Look.cornerDp(12)));
            g.setColor(state[0] ? p.secondaryContainer : 0x00000000);
            g.setStroke(state[0] ? 0 : Math.max(1, dp(a, 1)), p.outlineVariant);
            cell.setBackground(g);
            int ink = state[0] ? p.onSecondaryContainer : p.onSurfaceVariant;
            i.setTextColor(ink);
            l.setTextColor(ink);
            cell.setContentDescription(label + (state[0] ? BlitzerDe.t(": an", ": on") : BlitzerDe.t(": aus", ": off")));
        };
        paint.run();
        cell.setOnClickListener(v -> {
            state[0] = !state[0];
            paint.run();
            tick(v);
            BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
            BlitzerDe.MAIN.postDelayed(PANEL_CLOSE, PANEL_MS);
            try {
                flip.set(state[0]);
            } catch (Throwable t) {
                BlitzerDe.log("card switch: " + t);
            }
            Trace.event("card: " + label + (state[0] ? " an" : " aus"));
            lastChipUpdate = 0;
            dataChanged();
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.leftMargin = cl.rightMargin = dp(a, 2);
        row.addView(cell, cl);
    }

    /** One of the actions: its symbol, its words; a tap closes the actions and does it. */
    private static TextView action(Activity a, CardView b, String label, Runnable run) {
        TextView t = CardView.wrap(CardView.text(a, 14, false));
        t.setText(Glyph.decorate(label, false, b.dark));
        t.setTextColor(b.ink());
        t.setLineSpacing(0, 1.1f);
        t.setCompoundDrawablePadding(dp(a, 12));
        t.setPadding(dp(a, 6), dp(a, bigTouch ? 13 : 10), dp(a, 6), dp(a, bigTouch ? 13 : 10));
        t.setMinHeight(dp(a, bigTouch ? 48 : 40));
        t.setGravity(Gravity.CENTER_VERTICAL);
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

    private static void ripple(Activity a, View v) {
        TypedValue r = new TypedValue();
        if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, r, true) && r.resourceId != 0) v.setBackgroundResource(r.resourceId);
    }

    // ---- the buttons -------------------------------------------------------------------------------

    /** The refresh tapped how often: only the newest tap's check goes on. */
    private static int refreshRound, avoidRound;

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
        CardParts.GlyphButton r = b.refresh;
        r.setGlyph(Icons.REFRESH);
        r.spin(true);
        statusHold = 0;
        int m = mode();
        setStatus(b, dot(DOT_BLUE, m == M_ROUTE || m == M_NAV ? BlitzerDe.t("aktualisiere die Route …", "refreshing the route …")
                : BlitzerDe.t("aktualisiere, was du siehst …", "refreshing what you see …")));
        statusHold = SystemClock.uptimeMillis() + 25_000;
        long started = SystemClock.uptimeMillis();
        final int mine = ++refreshRound;   // tapped again: the older check stops, one line of news only
        Runnable check = new Runnable() {
            /** When the last answer came, and when it was seen to come: progress keeps the refresh waiting. */
            long answerAt = BlitzerDe.lastAnswerAt(), progressAt = started;

            @Override public void run() {
                if (box.get() != b || mine != refreshRound) return;
                // Done once every part of what the screen shows (the part the tap asked for) was answered after the tap.
                // A dead spot or Blitzer.de's limit on the way is waited out: the downloads try again by themselves
                // (in 5 s, or at once when the network is back) -- up to 90 s while answers keep coming, 30 s without.
                long up = SystemClock.uptimeMillis(), took = up - started;
                if (BlitzerDe.lastAnswerAt() != answerAt) {
                    answerAt = BlitzerDe.lastAnswerAt();
                    progressAt = up;
                }
                boolean done = BlitzerDe.refreshedSince(BlitzerDe.refreshAt);
                long[] f = BlitzerDe.freshness();
                boolean stuck = f[0] == BlitzerDe.FRESH_OFFLINE || f[0] == BlitzerDe.FRESH_LIMIT;
                long next = stuck ? f[1] - System.currentTimeMillis() : 0;
                boolean keepWaiting = !done && took < 90_000 && (up - progressAt < 30_000 || (stuck && next < 20_000 && took < 60_000));
                if (took < 800 || keepWaiting) {
                    if (stuck) {
                        long sec = Math.max(1, (next + 999) / 1000);
                        setStatusNow(b, dot(DOT_BLUE, f[0] == BlitzerDe.FRESH_LIMIT
                                ? BlitzerDe.t("Blitzer.de bremst – weiter in ", "Blitzer.de slows down – again in ") + sec + " s"
                                : BlitzerDe.t("Verbindung hakt – neuer Versuch in ", "connection drops – trying again in ") + sec + " s"));
                    }
                    BlitzerDe.MAIN.postDelayed(this, 400);
                    return;
                }
                r.spin(false);
                r.setGlyph(done ? Icons.CHECK : Icons.ERROR);
                statusHold = 0;
                if (done) {
                    setStatus(b, dot(DOT_GREEN, BlitzerDe.t("gerade aktualisiert ", "just refreshed ") + BlitzerDe.clock(System.currentTimeMillis())));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else if (!stuck) {
                    setStatus(b, dot(DOT_AMBER, BlitzerDe.t("noch nicht alles geladen – lädt weiter", "not all loaded yet – still loading")));
                    statusHold = SystemClock.uptimeMillis() + 6000;
                } else {
                    setStatus(b, statusLine(), tinyNow());   // offline or at the limit, with when it tries again
                }
                Trace.event("card: refresh " + (done ? "done" : "not done") + " after " + took / 1000 + " s");
                BlitzerDe.MAIN.postDelayed(() -> { if (box.get() == b) r.setGlyph(Icons.REFRESH); }, 3000);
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
        final int mine = ++avoidRound;
        Runnable follow = new Runnable() {
            @Override public void run() {
                if (mine != avoidRound) return;   // tapped again: that one follows the work now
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
        int closures = route ? closuresOnRoute() : 0;
        boolean on = !covered && (closures > 0 || busy);
        if (on) {
            put(av, Glyph.decorate(busy ? "⏳ " + BlitzerDe.t("Umweg wird gesucht …", "Finding a way around …")
                    : "⛔ " + (closures == 1 ? BlitzerDe.t("Sperrung umfahren", "Avoid the closure")
                    : BlitzerDe.f("%s Sperrungen umfahren", "Avoid %s closures", closures)), false, b.dark));
            av.setEnabled(!busy);
            av.setAlpha(busy ? 0.75f : 1f);
        }
        if (on != avoidOn) {
            avoidOn = on;
            render();
        }
        pills();
    }

    /**
     * The buttons under the line, one at a time, the more urgent first: "Hier melden" (a long press just asked for it)
     * before "Sperrung umfahren" -- that one comes back as soon as the other goes.
     */
    private static void pills() {
        CardView b = box.get();
        if (b == null) return;
        boolean report = reportOn && reportAt != null && !covered, avoid = avoidOn && !covered && !report;
        if ((report || avoid) && mini) setMini(b, false);   // a button: the card big for it
        setOpen(b.report, report);
        setOpen(b.avoid, avoid);
    }

    /**
     * How long "Hier melden" stays when Maps shows no dropped pin for the spot (navigating, say); with one, as long as
     * it is there (at most 10 minutes).
     */
    private static final long REPORT_MS = 8000, REPORT_MAX_MS = 10 * 60_000L;
    /** Within how many metres Maps' dropped pin counts as the spot held (a finger's width at the zoom then). */
    private static double reportTolerance = 40;
    /** When the map was held (uptime), when Maps last showed the dropped pin there, and whether it ever did. */
    private static long reportSince, reportSeenAt;
    private static boolean reportSeen;

    /**
     * "Hier melden" follows Maps' dropped pin: while Maps writes the spot's coordinates (the search bar, the place's
     * sheet), it stays; once they are gone -- back pressed, the sheet closed, another place opened -- it goes. Maps
     * showing no pin for it (a long press while navigating): it goes after a few seconds.
     */
    private static final Runnable PIN_WATCH = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            double[] at = reportAt;
            Activity a = host.get();
            if (at == null) return;
            if (a == null || a.isFinishing()) {
                clearReport();
                return;
            }
            long now = SystemClock.uptimeMillis();
            boolean there = false;
            try {
                there = pinShown(a.getWindow().getDecorView(), at[0], at[1], 0);
            } catch (Throwable t) {
                BlitzerDe.log("report pin: " + t);
            }
            if (there) {
                if (!reportSeen) Trace.event("card: Maps shows the dropped pin for the report");
                reportSeen = true;
                reportSeenAt = now;
            } else if (reportSeen ? now - reportSeenAt > 900 : now - reportSince > REPORT_MS) {
                Trace.event(reportSeen ? "card: dropped pin gone, report button too" : "card: report button timed out (no dropped pin)");
                clearReport();
                return;
            }
            if (now - reportSince > REPORT_MAX_MS) {
                clearReport();
                return;
            }
            BlitzerDe.MAIN.postDelayed(this, 350);
        }
    };

    /** Whether a text Maps shows (not the card's) names the spot held: Maps' dropped pin is still there. */
    private static boolean pinShown(View v, double lat, double lng, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 60) return false;
        if (v == box.get() || v == searchButton.get() || v == edge.get() || v == driveButton.get()) return false;
        if (v instanceof TextView) return Report.names(((TextView) v).getText(), lat, lng, reportTolerance);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (pinShown(g.getChildAt(i), lat, lng, depth + 1)) return true;
        }
        return false;
    }

    /**
     * Main thread, from PinTaps: the map was held at [lat], [lng] -- "📣 Hier melden" in the card while Maps' dropped
     * pin is there (the card comes up for it if it was hidden); held again elsewhere, that spot instead.
     */
    static boolean reportHere(Activity a, double lat, double lng) {
        CardView b = box.get();
        if (b == null || host.get() != a || covered || b.getParent() == null) return false;
        reportAt = new double[]{lat, lng};
        // A finger's width at the zoom then: Maps' pin and the point worked out here can be that far apart.
        BlitzerDe.View v = BlitzerDe.lastView();
        View decor = a.getWindow().getDecorView();
        double perPixel = v != null && decor.getHeight() > 0 ? v.latSpan * 111_320 / decor.getHeight() : 0;
        reportTolerance = Math.max(40, Math.min(5000, perPixel * 60));
        reportSince = SystemClock.uptimeMillis();
        reportSeen = false;
        put(b.report, Glyph.decorate("📣 " + BlitzerDe.t("Hier melden", "Report here"), false, b.dark));
        if (!reportOn) {
            reportOn = true;
            render();
        }
        pills();
        BlitzerDe.MAIN.removeCallbacks(PIN_WATCH);
        BlitzerDe.MAIN.postDelayed(PIN_WATCH, 350);
        Trace.event(String.format(java.util.Locale.ROOT, "card: report here at %.5f,%.5f (pin within %.0f m)", lat, lng, reportTolerance));
        return true;
    }

    /** "Hier melden" gone from the card (tapped, the dropped pin gone, or Maps' screen went). */
    private static void clearReport() {
        BlitzerDe.MAIN.removeCallbacks(PIN_WATCH);
        reportAt = null;
        if (reportOn) {
            reportOn = false;
            pills();
            render();
        } else {
            pills();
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

    /** The 5-metre step the metres were last written for: their text changes only at such a step, not every frame. */
    private static long metresStep = Long.MIN_VALUE;

    private static void setMetres(double m, int stretch) {
        shownMetres = m;
        CardView b = box.get();
        if (b == null) return;
        // Counting down, the text is made only when it can have changed (it rounds to 10 m, or to 100 m from 1 km on).
        long step = (long) Math.floor(m / 5);
        if (step != metresStep || b.distance.length() == 0) {
            metresStep = step;
            put(b.distance, metresText(m));
        }
        if (stretch > 0) {
            b.fill.setPivotX(0f);
            b.fill.setScaleX((float) Math.max(0.03, Math.min(1.0, 1.0 - m / stretch)));
        }
        ring(b, m);
    }

    /** "450 m": the number big, the unit small and a little fainter beside it, as Maps writes its distances. */
    private static CharSequence metresText(double m) {
        String[] parts = CardBrain.distanceParts(BlitzerDe.distance(m));
        SpannableStringBuilder s = new SpannableStringBuilder(parts[0]);
        if (!parts[1].isEmpty()) {
            int at = s.length();
            s.append('\u2009').append(parts[1]);
            s.setSpan(new android.text.style.RelativeSizeSpan(0.55f), at, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new Faint(0.75f), at, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    /** Where the ring around the warning's symbol started (metres; it closes from there to 0), for which symbol. */
    private static double ringFrom = -1, ringLast = -1;
    private static int ringGlyph = Integer.MIN_VALUE;

    /**
     * The ring round the symbol closing as you get there: from where it first showed (at least 200 m) to it. Another
     * one -- another symbol, or further than the last one by more than 150 m -- starts it again. A section control has
     * none (its gauge shows how it goes), nor has one the strip follows (its mark gliding to you shows it).
     */
    private static void ring(CardView b, double m) {
        if (shownSection || bandTracks) {
            b.ring.setProgress(-1f);
            ringFrom = -1;
            return;
        }
        if (shownGlyph != ringGlyph || ringFrom < 0 || m > ringLast + 150) {
            ringGlyph = shownGlyph;
            ringFrom = Math.max(200, m);
        }
        ringLast = m;
        b.ring.setProgress((float) (1 - m / ringFrom));
    }

    // ---- only over the map --------------------------------------------------------------------

    /** Whether a page of Maps' lies over the map (its settings, the search, a sheet pulled up): the card steps away. */
    private static boolean covered;

    /** For PinTaps: whether a page of Maps' lies over the map now (known while the card is there). */
    static boolean coveredNow() {
        return covered && box.get() != null;
    }

    /**
     * Twice a second while the card is there (once a second while navigating), and as Maps lays its screen out anew: is
     * the map still what shows, and is the card out of the way of Maps' own buttons?
     */
    private static final Runnable COVER = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            Activity a = host.get();
            if (a == null || box.get() == null) return;
            long t0 = System.nanoTime();
            // Another mode (navigation started or ended, the directions screen closed): the card follows at once.
            try {
                if (mode() != shownMode) updateChip();
            } catch (Throwable t) {
                BlitzerDe.log("card mode: " + t);
            }
            try {
                checkCovered(a);
            } catch (Throwable t) {
                BlitzerDe.log("card cover: " + t);
            }
            CardView b = box.get();
            try {
                if (b != null) evade(a, b);
            } catch (Throwable t) {
                BlitzerDe.log("card out of the way: " + t);
            }
            Trace.slow("card: looking at Maps' screen", t0);
            // Navigating, once a second: Maps' own screen is busy enough while it drives the map along.
            BlitzerDe.MAIN.postDelayed(this, Gps.navigatingNow() ? 1000 : 500);
        }
    };
    /** Every 5 s while the card is there: the freshness line again ("aktuell" turns into "Stand …" with no news too). */
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            BlitzerDe.MAIN.removeCallbacks(this);
            CardView b = box.get();
            if (b == null) return;
            long t0 = System.nanoTime();
            begin();
            try {
                setStatus(b, statusNow(), tinyNow());
                // The line too: what lies ahead, how far it is known clear -- not only when new data comes.
                if (shownMode == M_NAV || shownMode == M_ROUTE || shownMode == M_DRIVE) setChip(b, mainLine(b));
                updateAvoid();
                autoRefresh(freshness());
                Activity ha = host.get();
                if (mode() != shownMode) updateChip();
                else if ((shownMode == M_NAV || shownMode == M_DRIVE) && ha != null) fillExtra(ha, b);   // the section's average, the metres
                miniCheck();
            } catch (Throwable t) {
                BlitzerDe.log("card tick: " + t);
            } finally {
                end();
            }
            Trace.slow("card: every 5 s", t0);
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
    /** Navigating, Maps lays its screen out again all the time (its distances, its banner): looked at less often then. */
    private static final android.view.ViewTreeObserver.OnGlobalLayoutListener LAID_OUT = () -> {
        if (coverSoon) return;
        coverSoon = true;
        BlitzerDe.MAIN.postDelayed(COVER_SOON, Gps.navigatingNow() ? 400 : 120);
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
        // Maps small in a corner (picture-in-picture), or the keyboard up (typing in Maps' search): no room for it.
        if (a.isInPictureInPictureMode() || keyboardUp(a)) return false;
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

    private static java.lang.reflect.Method imeVisible;
    private static int imeType;
    private static boolean imeTried;

    /**
     * Whether the keyboard is up in Maps' window: Android 11 on as Android says it (WindowInsets.isVisible(ime), by
     * reflection: built against an older Android here); before, the window's bottom inset taller than a quarter of it.
     */
    private static boolean keyboardUp(Activity a) {
        try {
            View d = a.getWindow().getDecorView();
            android.view.WindowInsets in = d.getRootWindowInsets();
            if (in == null) return false;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                if (!imeTried) {
                    imeTried = true;
                    imeType = (Integer) Class.forName("android.view.WindowInsets$Type").getMethod("ime").invoke(null);
                    imeVisible = android.view.WindowInsets.class.getMethod("isVisible", int.class);
                }
                if (imeVisible != null) return (Boolean) imeVisible.invoke(in, imeType);
            }
            return d.getHeight() > 0 && in.getSystemWindowInsetBottom() > d.getHeight() / 4;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether [v] (or a view in it) is opaque, shown and covers [need] of the map's area [map]. */
    private static boolean coversMap(View v, android.graphics.Rect map, long need, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.9f || depth > 12) return false;
        if (v == box.get() || v == searchButton.get() || v == edge.get() || v == driveButton.get()) return false;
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
            FrameRate.neutral(frame);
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
                FrameRate.neutral(g);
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

    /**
     * The card's width for a window [screenW] x [screenH]: 240 dp (by the size chosen), at most 3/4 of an upright
     * window and 40 % of one on its side (CardBrain.cardWidth).
     */
    private static int widthFor(Context c, float scale, int screenW, int screenH) {
        return CardBrain.cardWidth(screenW, screenH, c.getResources().getDisplayMetrics().density, scale);
    }

    /** The card's place when never moved: top right, under Maps' search bar and layers button. */
    private static void placeDefault(Context c, FrameLayout.LayoutParams lp, int screenH) {
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.leftMargin = 0;
        lp.bottomMargin = 0;
        lp.rightMargin = dp(c, 10);
        lp.topMargin = Math.round(screenH * BlitzerDe.BADGE_TOP[Math.max(0, Math.min(BlitzerDe.BADGE_TOP.length - 1, BlitzerDe.BADGE_POS))]);
        homeTop = lp.topMargin;
    }

    /** The card's top where it was put (its place, or where it was dragged): grown taller it moves up, smaller back to it. */
    private static int homeTop = -1;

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
        // The window got small (split screen) or big again: the card built anew for it.
        boolean compact = CardBrain.compact(w, h, b.getResources().getDisplayMetrics().density);
        Activity ha = host.get();
        if (compact != builtCompact && ha != null) {
            Trace.event("card: window " + (compact ? "small" : "large") + ", built anew");
            removeAll();
            attachMapViews(ha);
            return;
        }
        int width = widthFor(b.getContext(), b.scale, w, h);
        if (widener != null) widener.cancel();
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        wide = false;
        cardWidth = width;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
        lp.width = width;
        if (mini) setMini(b, false);
        if (!placeCard(lp, w, h, chipX(), chipY())) placeDefault(b.getContext(), lp, h);
        unevade(b);
        b.setLayoutParams(lp);
        Trace.event("card fitted to " + w + "x" + h + ": w=" + width);
        b.post(() -> keepCardOnScreen(b));
    }

    private static void attachMapViews(Activity a) {
        if (!isMaps(a)) return;
        BlitzerSettings.maybeSetup(a);   // the first start with the patch: the setup, once
        BlitzerWarn.learnLater(a);       // a question learnt while driving, now that Maps shows its map standing
        FrameRate.performance(a);        // Höchstleistung (or its window mode given back)
        Update.check(a);                 // a newer release of the patch
        if (!BlitzerDe.ON) return;
        try {
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            int screenW = decor.getWidth() > 0 ? decor.getWidth() : dm.widthPixels;
            int screenH = decor.getHeight() > 0 ? decor.getHeight() : dm.heightPixels;
            if ((BlitzerDe.CHIP || BlitzerDe.CARD || BlitzerDe.BADGE || BlitzerDe.AVOID_BUTTON) && box.get() == null) {
                float scale = new float[]{0.85f, 1f, 1.2f}[Math.max(0, Math.min(2, BlitzerDe.CARD_SIZE))];
                // A small window (split screen, a pop-up): the small card, one small line, no strip.
                builtCompact = decor.getWidth() > 0 && CardBrain.compact(screenW, screenH, dm.density);
                if (builtCompact) scale = Math.min(scale, 0.85f);
                CardView c = new CardView(a, scale);
                // One width, always: it never creeps across the screen as its texts change.
                cardWidth = widthFor(a, scale, screenW, screenH);
                // Grown taller (whole texts, a button): never past the screen's bottom -- it moves up as far as needed.
                c.addOnLayoutChangeListener((v, l, t, r, bottom, ol, ot, or, ob) -> {
                    if (bottom != ob) BlitzerDe.MAIN.post(() -> keepAboveBottom(c));
                });
                paletteIfChanged(a, c);
                c.refresh.setOnClickListener(v -> {
                    tick(v);
                    try {
                        refreshTapped(a);
                    } catch (Throwable t) {
                        BlitzerDe.log("card refresh: " + t);
                    }
                });
                c.avoid.setOnClickListener(v -> {
                    tick(v);
                    try {
                        avoidTapped(a);
                    } catch (Throwable t) {
                        BlitzerDe.log("card avoid: " + t);
                    }
                });
                c.drive.setOnClickListener(v -> {
                    tick(v);
                    try {
                        Drive.toggle(a);
                        driveChanged();
                    } catch (Throwable t) {
                        BlitzerDe.log("card drive: " + t);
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
                // The status line (its dot too), or the dot alone beside the line: why it has its colour; muted, the sound back.
                View.OnClickListener why = v -> {
                    try {
                        statusTapped(c);
                    } catch (Throwable t) {
                        BlitzerDe.log("card status: " + t);
                    }
                };
                c.statusRow.setOnClickListener(why);
                c.pip.setOnClickListener(why);
                c.hint.setOnClickListener(v -> {
                    HINT_END.run();
                    BlitzerSettings.open(a, BlitzerSettings.PAGE_BLITZER_DIAG);
                });
                // A tap: small, big again (small for want of room above Maps' sheet: with its actions, over the sheet);
                // big, the actions (with a warning on the card, its details first).
                c.setOnClickListener(v -> {
                    if (mini) {
                        // Small: open, with its actions at once (refresh, pins, mute ... -- one tap, not two).
                        miniForSheet = false;
                        setMini(c, false);
                        setPanel(true);
                        return;
                    }
                    if (wide) setWide(false, false);
                    setPanel(!panelOpen);
                });
                // A long press: no sound for an hour -- or, muted, the sound back. Felt, and said in a line.
                c.setLongClickable(true);
                c.setOnLongClickListener(v -> {
                    try {
                        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
                        BlitzerWarn.muteAll(a, muted ? 0 : 60);
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        android.widget.Toast.makeText(a, muted ? BlitzerDe.t("Warnungen wieder mit Ton", "Warnings with sound again")
                                : BlitzerDe.t("Stumm für 1 Stunde – lange drücken: wieder Ton", "Muted for 1 hour – long press: sound again"),
                                android.widget.Toast.LENGTH_SHORT).show();
                        Trace.event("card: long press, " + (muted ? "sound on" : "muted 1 h"));
                        lastChipUpdate = 0;
                        dataChanged();
                    } catch (Throwable t) {
                        BlitzerDe.log("card long press: " + t);
                    }
                    return true;
                });
                draggable(a, c, BlitzerDe.KEY_CHIP_X, BlitzerDe.KEY_CHIP_Y);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
                if (!placeCard(lp, screenW, screenH, chipX(), chipY())) placeDefault(a, lp, screenH);
                covered = false;
                wide = false;
                mini = false;
                miniForSheet = false;
                quiet = false;
                statusShown = null;
                ringFrom = -1;
                highway = false;
                bigTouch = false;
                faded = false;
                dragging = false;
                evadeX = evadeY = evadeSeen = 0;
                shownMode = -1;
                extraShown = "";
                extraRows.clear();
                hintOn = false;
                // Nothing to tell at the start: small at once (not first big for a few seconds).
                lastActivity = SystemClock.uptimeMillis() - MINI_AFTER_COUNTING_MS;
                tinyShown = "";
                sheetView = new WeakReference<>(null);
                avoidOn = false;
                reportOn = false;
                reportAt = null;
                burstFor = Long.MIN_VALUE;
                itemShown = Long.MIN_VALUE;
                panelOpen = false;
                chipText = null;
                statusHold = 0;
                // Shown by its first drawing, coming into view (enter) -- or not at all, when there is nothing to show.
                c.setVisibility(View.GONE);
                decor.addView(c, lp);
                FrameRate.neutral(c);   // its lines changing take no part in Android's choice of the screen's rate
                box = new WeakReference<>(c);
                builtFor = buildKey();
                c.post(() -> keepCardOnScreen(c));
                decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
                decor.addOnLayoutChangeListener(RESIZED);
                BlitzerDe.MAIN.postDelayed(COVER, 300);
                BlitzerDe.MAIN.postDelayed(TICK, 5000);
                BlitzerDe.MAIN.postDelayed(SHEET_WATCH, 600);
                touchSizes(a, c, Gps.navigatingNow());
                updateChip();
                render();
                BlitzerDe.MAIN.postDelayed(() -> {
                    if (box.get() == c) hints(a);
                }, 2500);
            }
            // Its own button, top middle like Maps' own: "🔍 In diesem Gebiet suchen", once the map looks
            // somewhere not loaded.
            if (BlitzerDe.SEARCH_BUTTON && searchButton.get() == null) {
                // As Maps' own "Search this area": a pill in its card colour, the words in its blue, a soft shadow.
                TextView sb = CardView.text(a, 14, true);
                sb.setText(Glyph.decorate("🔍 " + BlitzerDe.t("Blitzer in diesem Gebiet suchen", "Search this area for cameras"), false, false));
                GradientDrawable sbg = new GradientDrawable();
                sbg.setCornerRadius(dpf(a, Look.cornerDp(20)));
                sb.setBackground(sbg);
                styleSearch(sb, darkLook(a));
                sb.setElevation(dp(a, 4));
                sb.setGravity(Gravity.CENTER_VERTICAL);
                sb.setMinHeight(dp(a, 40));
                sb.setPadding(dp(a, 16), dp(a, 8), dp(a, 18), dp(a, 8));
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
            // The drive mode's button: on the left, above Maps' sheet; moved where the finger leaves it.
            if (Drive.ENABLED && Drive.BUTTON_MAP && BlitzerDe.ON && driveButton.get() == null) {
                TextView db = CardView.text(a, 14, true);
                GradientDrawable dbg = new GradientDrawable();
                dbg.setCornerRadius(dpf(a, Look.cornerDp(24)));
                db.setBackground(dbg);
                db.setElevation(dp(a, 4));
                db.setGravity(Gravity.CENTER_VERTICAL);
                db.setMinHeight(dp(a, 48));
                db.setPadding(dp(a, 16), dp(a, 10), dp(a, 18), dp(a, 10));
                db.setOnClickListener(v -> {
                    tick(v);
                    Drive.toggle(a);
                    driveChanged();
                });
                draggable(a, db, BlitzerDe.KEY_DRIVE_X, BlitzerDe.KEY_DRIVE_Y);
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT);
                if (!placeMoved(dlp, screenW, screenH, BlitzerDe.DRIVE_X, BlitzerDe.DRIVE_Y)) {
                    dlp.leftMargin = dp(a, 12);
                    dlp.topMargin = Math.round(screenH * 0.56f);
                }
                decor.addView(db, dlp);
                FrameRate.neutral(db);
                driveButton = new WeakReference<>(db);
                driveLook(db);
            }
            // OpenStreetMap's speed limit: a sign at the left (shown once a limit is known).
            SpeedLimit.attach(a, decor, screenW, screenH);
        } catch (Throwable t) {
            BlitzerDe.log("map card: " + t);
        }
    }

    /** The drive mode came on or went off, or Maps navigates: the button's look, the card's mode. Main thread. */
    static void driveChanged() {
        try {
            TextView db = driveButton.get();
            Activity a = host.get();
            if (db == null && a != null && Drive.ENABLED && Drive.BUTTON_MAP && BlitzerDe.ON) {
                attachMapViews(a);
                db = driveButton.get();
            } else if (db != null && (!Drive.ENABLED || !Drive.BUTTON_MAP || !BlitzerDe.ON)) {
                remove(db);
                driveButton = new WeakReference<>(null);
                db = null;
            }
            if (db != null) driveLook(db);
            CardView cb = box.get();
            if (cb != null) drivePill(cb);
            awake(Drive.on() && Drive.AWAKE && !Gps.navigatingNow());   // also without card and button
        } catch (Throwable t) {
            BlitzerDe.log("drive button: " + t);
        }
        dataChanged();
    }

    /**
     * The drive mode's button in the card: there when its setting says so, Blitzer.de on, not navigating, not while a
     * route is being chosen, the card big. The card keeps the screen on while the drive mode runs (whether or not the
     * button on the map is there).
     */
    /** The drive mode's button belongs in the card now (it alone keeps the card up, the line switched off or not). */
    private static boolean drivePillWanted() {
        return Drive.ENABLED && Drive.BUTTON_CARD && BlitzerDe.ON && !Gps.navigatingNow() && !covered
                && !(Steer.canAvoid() && BlitzerDe.routeLive());
    }

    private static void drivePill(CardView b) {
        boolean nav = Gps.navigatingNow();
        boolean on = Drive.on();
        boolean show = drivePillWanted() && !mini;
        boolean wasShown = isOpen(b.drive);
        TextView d = b.drive;
        if (show) {
            String text = CardBrain.CAR + " " + (on ? BlitzerDe.t("Fahrmodus an · tippen zum Ausschalten", "Drive mode on · tap to switch off")
                    : BlitzerDe.t("Fahrmodus starten", "Start the drive mode"));
            put(d, Glyph.decorate(text, false, b.dark));
            Look.Palette p = b.look;
            // Running: filled in Maps' blue; else a quiet tonal button.
            inkOf(d, on ? p.onPrimary : p.onSecondaryContainer);
            if (d.getBackground() instanceof GradientDrawable) ((GradientDrawable) d.getBackground()).setColor(on ? p.primary : p.secondaryContainer);
            d.setContentDescription(CardBrain.spoken(text));
        }
        setOpen(d, show);
        if (show != wasShown) render();   // the card may be up for the button alone (or go with it)
        awake(on && Drive.AWAKE && !nav);
    }

    /** A view of 1 pixel, see-through, that keeps the screen on while the drive mode runs -- card or button there or not. */
    private static WeakReference<View> awakeView = new WeakReference<>(null);

    private static void awake(boolean on) {
        View v = awakeView.get();
        if (v != null && !v.isAttachedToWindow()) {   // went with a screen of Maps built anew: a new one on the new screen
            awakeView = new WeakReference<>(null);
            v = null;
        }
        Activity a = host.get();
        if (on && v == null && a != null) {
            View w = new View(a);
            w.setAlpha(0f);
            w.setKeepScreenOn(true);
            ((ViewGroup) a.getWindow().getDecorView()).addView(w, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
            awakeView = new WeakReference<>(w);
            BlitzerDe.log("drive mode: screen kept on");
        } else if (!on && v != null) {
            remove(v);
            awakeView = new WeakReference<>(null);
        }
    }

    /**
     * As Maps' own buttons on the map: its card colour with a blue car while off; filled blue while on (the screen kept
     * on through it); away while Maps navigates.
     */
    private static void driveLook(TextView db) {
        boolean on = Drive.on();
        boolean show = !Gps.navigatingNow();
        db.setVisibility(show ? View.VISIBLE : View.GONE);
        Activity ha = host.get();
        Look.Palette p = Look.of(ha != null && darkLook(ha));
        String text = CardBrain.CAR + " " + (on ? BlitzerDe.t("Fahrmodus an", "Drive mode on") : BlitzerDe.t("Fahrmodus", "Drive mode"));
        if (!TextUtils.equals(db.getText(), text) || !Boolean.valueOf(p.dark).equals(db.getTag())) {
            db.setText(Glyph.decorate(text, false, p.dark));
            db.setTag(p.dark);
        }
        db.setTextColor(on ? p.onPrimary : p.primary);
        if (db.getBackground() instanceof GradientDrawable) ((GradientDrawable) db.getBackground()).setColor(on ? p.primary : p.card);
        db.setContentDescription(on ? BlitzerDe.t("Fahrmodus an – tippen zum Ausschalten", "Drive mode on – tap to switch off")
                : BlitzerDe.t("Fahrmodus: Blitzer auf deinem Weg ohne Route – tippen", "Drive mode: cameras on your way without a route – tap"));
        // The screen stays on while the drive mode runs (a view's own wish, gone with it; Maps' navigation keeps its own).
        awake(on && Drive.AWAKE && show);
        if (show) db.post(() -> keepOnScreen(db));
    }

    /** The search button in Maps' colours for a light or dark look. */
    private static void styleSearch(TextView sb, boolean dark) {
        Look.Palette p = Look.of(dark);
        sb.setTextColor(p.primary);
        if (sb.getBackground() instanceof GradientDrawable) ((GradientDrawable) sb.getBackground()).setColor(p.card);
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
    /**
     * Starts Blitzer.de's app (Plus first); false when neither is on the phone. Started without asking the package
     * manager first: a copy of Maps whose manifest does not name the app (a root mount install) is not shown it, but
     * may still start it.
     */
    static boolean launchApp(Activity a) {
        for (String pkg : new String[]{"de.blitzer.plus", "de.blitzer"}) {
            try {
                a.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /** Blitzer.de's app when installed (Plus first), else null. */
    static String blitzerApp(Activity a) {
        for (String pkg : new String[]{"de.blitzer.plus", "de.blitzer"}) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
                if (i.resolveActivity(a.getPackageManager()) != null) return pkg;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * A pin's spot in Blitzer.de: its app at that place where it takes a place link (geo:), else the app as it opens;
     * without the app, Blitzer.de's map -- its website has no link to a single report or a place.
     */
    static void openAt(Activity a, double lat, double lng) {
        String pkg = blitzerApp(a);
        if (pkg != null) {
            try {
                Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse(String.format(java.util.Locale.ROOT, "geo:%.6f,%.6f?q=%.6f,%.6f", lat, lng, lat, lng)))
                        .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (geo.resolveActivity(a.getPackageManager()) != null) {
                    a.startActivity(geo);
                    BlitzerDe.log("details: opened " + pkg + " at the spot");
                    return;
                }
            } catch (Throwable ignored) {
            }
            report(a);
            return;
        }
        // Not seen (a copy of Maps whose manifest does not name it): started all the same, if it is there.
        if (launchApp(a)) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.blitzer.de/karte/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            BlitzerDe.log("details: " + t);
        }
    }

    static void report(Activity a) {
        if (launchApp(a)) return;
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
    static void draggable(Activity a, View v, String keyX, String keyY) {
        final int slop = android.view.ViewConfiguration.get(a).getScaledTouchSlop();
        final long longPress = android.view.ViewConfiguration.getLongPressTimeout();
        v.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moving, longDone, slid;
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
                        // Where it shows (moved out of the way of Maps' buttons, maybe): it follows the finger from there.
                        startX = view.getLeft() + Math.round(view.getTranslationX());
                        startY = view.getTop() + Math.round(view.getTranslationY());
                        moving = false;
                        longDone = false;
                        slid = false;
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
                        if (!moving && !longDone && !slid && !BlitzerDe.DRAG && Math.hypot(dx, dy) > slop) {
                            // Moving it is switched off: a finger sliding over it is neither a tap nor a long press
                            // (held on, it muted the warnings for an hour).
                            slid = true;
                            view.setPressed(false);
                            if (pending != null) view.removeCallbacks(pending);
                        }
                        if (!moving && !longDone && BlitzerDe.DRAG && Math.hypot(dx, dy) > slop) {
                            moving = true;
                            view.setPressed(false);
                            if (view == box.get()) {
                                dragging = true;
                                unevade(view);
                            }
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
                        if (view == box.get()) dragging = false;
                        if (longDone || slid) return true;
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
                            int width = lp.width > 0 ? lp.width : view.getWidth();
                            float fx = (card ? left + width : left) / (float) parent.getWidth();
                            float fy = top / (float) parent.getHeight();
                            // Navigating, the card has a place of its own.
                            boolean nav = card && Gps.navigatingNow();
                            BlitzerDe.prefs(a).edit().putFloat(nav ? BlitzerDe.KEY_CHIP_NAV_X : keyX, fx)
                                    .putFloat(nav ? BlitzerDe.KEY_CHIP_NAV_Y : keyY, fy).apply();
                            if (!card && BlitzerDe.KEY_DRIVE_X.equals(keyX)) {
                                BlitzerDe.DRIVE_X = fx;
                                BlitzerDe.DRIVE_Y = fy;
                            } else if (!card && BlitzerDe.KEY_SEARCH_X.equals(keyX)) {
                                BlitzerDe.SEARCH_X = fx;
                                BlitzerDe.SEARCH_Y = fy;
                            } else if (card) {
                                if (nav) {
                                    BlitzerDe.CHIP_NAV_X = fx;
                                    BlitzerDe.CHIP_NAV_Y = fy;
                                } else {
                                    BlitzerDe.CHIP_X = fx;
                                    BlitzerDe.CHIP_Y = fy;
                                }
                                placeCard(lp, parent.getWidth(), parent.getHeight(), fx, fy);
                                if (mini) lp.width = width;
                                view.setLayoutParams(lp);
                            }
                            if (box.get() != null) builtFor = buildKey();
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        if (pending != null) view.removeCallbacks(pending);
                        if (view == box.get()) dragging = false;
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    /** Where the card was moved to for the mode now: while navigating its own place (once moved there), else the map's. */
    private static float chipX() {
        return Gps.navigatingNow() && BlitzerDe.CHIP_NAV_X >= 0 ? BlitzerDe.CHIP_NAV_X : BlitzerDe.CHIP_X;
    }

    private static float chipY() {
        return Gps.navigatingNow() && BlitzerDe.CHIP_NAV_X >= 0 ? BlitzerDe.CHIP_NAV_Y : BlitzerDe.CHIP_Y;
    }

    /** The moved card's place: its right edge [fx] and top [fy] as parts of the screen; false when never moved. */
    private static boolean placeCard(FrameLayout.LayoutParams lp, int w, int h, float fx, float fy) {
        if (fx < 0 || fy < 0) return false;
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.leftMargin = 0;
        lp.bottomMargin = 0;
        lp.rightMargin = Math.max(0, Math.min(Math.max(0, w - cardWidth), Math.round((1 - Math.min(1f, fx)) * w)));
        lp.topMargin = Math.max(0, Math.round(fy * h));
        homeTop = lp.topMargin;
        return true;
    }

    /** A moved view's place: [fx],[fy] parts of the screen; false when it was never moved. */
    static boolean placeMoved(FrameLayout.LayoutParams lp, int w, int h, float fx, float fy) {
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

    /** The card's bottom on the screen (it grew): moved up by what reaches past it, not while a finger moves it. */
    private static void keepAboveBottom(CardView b) {
        try {
            if (dragging || !(b.getParent() instanceof View) || !(b.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.getLayoutParams();
            if ((lp.gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM) return;   // grows upwards anyway
            int ph = ((View) b.getParent()).getHeight();
            if (ph == 0) return;
            // As high as it must be to end above the screen's bottom -- and back down to its own place once it is
            // smaller again (it used to stay up for good after the actions or a long warning had opened).
            int home = homeTop >= 0 ? homeTop : lp.topMargin;
            int want = Math.max(0, Math.min(home, ph - dp(b.getContext(), 8) - b.getHeight()));
            if (want == lp.topMargin) return;
            lp.topMargin = want;
            b.setLayoutParams(lp);
        } catch (Throwable t) {
            BlitzerDe.log("card bottom: " + t);
        }
    }

    /** A light tick under the finger for the card's and the map's buttons (felt in a moving car, without looking). */
    private static void tick(View v) {
        try {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Throwable ignored) {
        }
    }

    // ---- helpers ----------------------------------------------------------------------------

    private static void removeAll() {
        View aw = awakeView.get();
        if (aw != null) remove(aw);
        awakeView = new WeakReference<>(null);
        BlitzerDe.MAIN.removeCallbacks(NARROW);
        BlitzerDe.MAIN.removeCallbacks(COVER);
        BlitzerDe.MAIN.removeCallbacks(COVER_SOON);
        BlitzerDe.MAIN.removeCallbacks(PANEL_CLOSE);
        BlitzerDe.MAIN.removeCallbacks(WAZE_END);
        BlitzerDe.MAIN.removeCallbacks(TICK);
        BlitzerDe.MAIN.removeCallbacks(PIN_WATCH);
        BlitzerDe.MAIN.removeCallbacks(EXPLAIN_END);
        BlitzerDe.MAIN.removeCallbacks(HINT_END);
        BlitzerDe.MAIN.removeCallbacks(UNFADE);
        BlitzerDe.MAIN.removeCallbacks(FPS_CHECK);
        BlitzerDe.MAIN.removeCallbacks(PASS_END);
        BlitzerDe.MAIN.removeCallbacks(SHEET_WATCH);
        BlitzerDe.MAIN.removeCallbacks(WAIT_TICK);
        sheetView = new WeakReference<>(null);
        tinyShown = "";
        if (cornering != null) cornering.cancel();
        if (fading != null) fading.cancel();
        if (evading != null) evading.cancel();
        faded = false;
        mini = false;
        miniForSheet = false;
        quiet = false;
        passUntil = 0;
        statusShown = null;
        ringFrom = -1;
        dragging = false;
        evadeX = evadeY = evadeSeen = 0;
        shownMode = -1;
        extraShown = "";
        extraRows.clear();
        hintOn = false;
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
        CardView spun = box.get();
        if (spun != null) spun.refresh.spin(false);
        for (android.animation.ValueAnimator anim : new ArrayList<>(FOLDS.values())) anim.cancel();
        FOLDS.clear();
        OPEN.clear();
        remove(box.get());
        box = new WeakReference<>(null);
        remove(searchButton.get());
        searchButton = new WeakReference<>(null);
        remove(driveButton.get());
        driveButton = new WeakReference<>(null);
        remove(edge.get());
        edge = new WeakReference<>(null);
    }

    private static void remove(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }
}
