package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.Typeface;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

/**
 * The card's look as Google Maps' own: Maps' Material 3 colours (light and dark, read from Maps' resources), Google
 * Sans from Maps' own font files, and Material's motion curves. The colours and their arithmetic are plain Java
 * (tested); the fonts and the curves need Android and are made only when first drawn.
 */
final class Look {
    private Look() {}

    /** One of Maps' two sets of colours. */
    static final class Palette {
        final boolean dark;
        /** The card itself (Maps' search bar and floating buttons), and the shades above it. */
        final int card, cardHigh, cardHighest;
        final int onSurface, onSurfaceVariant, outline, outlineVariant;
        final int primary, onPrimary, primaryContainer, onPrimaryContainer;
        final int secondaryContainer, onSecondaryContainer;
        final int tertiary, tertiaryContainer, onTertiaryContainer;
        final int error, onError, errorContainer, onErrorContainer;
        /** Amber for notes ("not all loaded"), readable on the card. */
        final int warning;

        Palette(boolean dark, int[] c) {
            this.dark = dark;
            card = c[0];
            cardHigh = c[1];
            cardHighest = c[2];
            onSurface = c[3];
            onSurfaceVariant = c[4];
            outline = c[5];
            outlineVariant = c[6];
            primary = c[7];
            onPrimary = c[8];
            primaryContainer = c[9];
            onPrimaryContainer = c[10];
            secondaryContainer = c[11];
            onSecondaryContainer = c[12];
            tertiary = c[13];
            tertiaryContainer = c[14];
            onTertiaryContainer = c[15];
            error = c[16];
            onError = c[17];
            errorContainer = c[18];
            onErrorContainer = c[19];
            warning = c[20];
        }
    }

    /** Maps' light colours (gm3 sys light, as in Maps' resources). */
    static final Palette LIGHT = new Palette(false, new int[]{
            0xFFFFFFFF, 0xFFF0F4F9, 0xFFE9EEF6,
            0xFF1F1F1F, 0xFF444746, 0xFF747775, 0xFFC4C7C5,
            0xFF0B57D0, 0xFFFFFFFF, 0xFFD3E3FD, 0xFF041E49,
            0xFFC2E7FF, 0xFF001D35,
            0xFF146C2E, 0xFFC4EED0, 0xFF072711,
            0xFFB3261E, 0xFFFFFFFF, 0xFFF9DEDC, 0xFF410E0B,
            0xFFB06000});
    /** Maps' dark colours (gm3 sys dark). */
    static final Palette DARK = new Palette(true, new int[]{
            0xFF282A2C, 0xFF333537, 0xFF3C3F41,
            0xFFE3E3E3, 0xFFC4C7C5, 0xFF8E918F, 0xFF444746,
            0xFFA8C7FA, 0xFF062E6F, 0xFF0842A0, 0xFFD3E3FD,
            0xFF004A77, 0xFFC2E7FF,
            0xFF6DD58C, 0xFF0F5223, 0xFFC4EED0,
            0xFFF2B8B5, 0xFF601410, 0xFF8C1D18, 0xFFF9DEDC,
            0xFFFDD663});

    /**
     * Maps' dark colours with bearinmind's "black theme" on (its own patch in the same Maps): what is dark grey there is
     * black -- the search bar, the buttons -- so the card is black too, its buttons a shade lifted, as Maps' are then.
     */
    static final Palette BLACK = new Palette(true, new int[]{
            0xFF000000, 0xFF1C1C1C, 0xFF2A2A2A,
            0xFFE3E3E3, 0xFFC4C7C5, 0xFF8E918F, 0xFF3A3A3A,
            0xFFA8C7FA, 0xFF062E6F, 0xFF0842A0, 0xFFD3E3FD,
            0xFF004A77, 0xFFC2E7FF,
            0xFF6DD58C, 0xFF0F5223, 0xFFC4EED0,
            0xFFF2B8B5, 0xFF601410, 0xFF8C1D18, 0xFFF9DEDC,
            0xFFFDD663});

    static Palette of(boolean dark) {
        return dark ? (mapsBlack() ? BLACK : DARK) : LIGHT;
    }

    // ---- as bearinmind's patch shapes Maps -----------------------------------------------------------

    /** Its corner radius for everything with "rectangle shapes" on (Shapes.RADIUS_DP there). */
    static final float RECT_DP = 8f;
    private static long shapesAt = -60_000;
    private static boolean rect, black;

    /**
     * Whether bearinmind's patch (bundled into the same Maps) has "rectangle shapes" on: Maps' buttons and cards then
     * have small corners, and the card has them too. Read from its own switch (by name, so nothing breaks when it is
     * not there or changes), at most every few seconds.
     */
    static boolean mapsRect() {
        shapes();
        return rect;
    }

    /** Whether bearinmind's "black theme" is on: Maps' dark greys are black then (BLACK). */
    static boolean mapsBlack() {
        shapes();
        return black;
    }

    private static void shapes() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - shapesAt < 5000) return;
        shapesAt = now;
        try {
            Class<?> c = Class.forName("org.ungoogled.ui.Shapes");
            rect = c.getField("RECT").getBoolean(null);
            black = c.getField("BLACK").getBoolean(null);
        } catch (Throwable t) {
            rect = black = false;
        }
    }

    /** A corner of [dp] as Maps has it now: bearinmind's small one with its rectangle shapes, else [dp]. */
    static float cornerDp(float dp) {
        return mapsRect() ? Math.min(dp, RECT_DP) : dp;
    }

    // ---- what a symbol stands for, in Google's colours -------------------------------------------

    /** The kinds of symbol (CardBrain.category): no colour of its own, or the colour of its kind. */
    static final int CAT_NONE = 0, CAT_RED = 1, CAT_AMBER = 2, CAT_BLUE = 3, CAT_ORANGE = 4, CAT_GREEN = 5;

    /** A kind's colour behind its symbol (as Maps' own incident symbols: filled circles). */
    static int categoryColor(int category, boolean dark) {
        switch (category) {
            case CAT_RED: return dark ? 0xFFEA4335 : 0xFFD93025;
            case CAT_AMBER: return dark ? 0xFFFBBC04 : 0xFFF9AB00;
            case CAT_BLUE: return dark ? 0xFF4285F4 : 0xFF1A73E8;
            case CAT_ORANGE: return 0xFFE37400;
            case CAT_GREEN: return dark ? 0xFF34A853 : 0xFF1E8E3E;
            default: return dark ? 0xFF9AA0A6 : 0xFF5F6368;
        }
    }

    // ---- colour arithmetic --------------------------------------------------------------------

    /** [a] and [b] mixed: [t] 0 is [a], 1 is [b] (alpha too). */
    static int mix(int a, int b, float t) {
        float u = Math.max(0f, Math.min(1f, t));
        int r = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int x = (a >>> shift) & 0xFF, y = (b >>> shift) & 0xFF;
            r |= Math.round(x + (y - x) * u) << shift;
        }
        return r;
    }

    /** [color] with [alpha] (0..1) instead of its own. */
    static int alpha(int color, float alpha) {
        return (Math.round(Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (color & 0x00FFFFFF);
    }

    /** WCAG's relative luminance of [color] (alpha left aside). */
    static double luminance(int color) {
        return 0.2126 * linear((color >> 16) & 0xFF) + 0.7152 * linear((color >> 8) & 0xFF) + 0.0722 * linear(color & 0xFF);
    }

    private static double linear(int v) {
        double c = v / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** WCAG's contrast of two colours: 1 (the same) to 21 (black on white). */
    static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** What reads on [background]: white, or Maps' near-black -- the one with more contrast. */
    static int on(int background) {
        return contrast(0xFFFFFFFF, background) >= contrast(0xFF1F1F1F, background) ? 0xFFFFFFFF : 0xFF1F1F1F;
    }

    // ---- Google Sans, from Maps itself ------------------------------------------------------------

    /** Maps' own font files (res/font: GoogleSansMedium.ttf ...); null where this Maps has none (then Android's). */
    private static Typeface medium, text, textMedium;
    private static boolean fontsLoaded;

    /** Google Sans Medium: the card's big numbers and titles. */
    static Typeface medium(Context c) {
        fonts(c);
        return medium != null ? medium : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    /** Google Sans Text: the card's small lines. */
    static Typeface text(Context c) {
        fonts(c);
        return text != null ? text : Typeface.DEFAULT;
    }

    /** Google Sans Text Medium: the card's line of what matters, buttons. */
    static Typeface textMedium(Context c) {
        fonts(c);
        return textMedium != null ? textMedium : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    /** Whether Maps' own fonts were found (for the log). */
    static boolean mapsFonts() {
        return medium != null;
    }

    private static void fonts(Context c) {
        if (fontsLoaded || c == null) return;
        fontsLoaded = true;
        medium = mapsFont(c, "GoogleSansMedium", "google_sans_medium");
        text = mapsFont(c, "GoogleSansTextRegular", "google_sans_text");
        textMedium = mapsFont(c, "GoogleSansTextMedium", "google_sans_text_medium");
        if (textMedium == null) textMedium = medium;
        BlitzerDe.log("card: Google Sans " + (medium != null ? "from Maps" : "not found, Android's font"));
    }

    private static Typeface mapsFont(Context c, String... names) {
        android.content.res.Resources r = c.getResources();
        for (String name : names) {
            for (String pkg : new String[]{c.getPackageName(), "com.google.android.apps.maps"}) {
                try {
                    int id = r.getIdentifier(name, "font", pkg);
                    if (id == 0) continue;
                    Typeface t = r.getFont(id);
                    if (t != null) return t;
                } catch (Throwable ignored) {
                    // not this one (a downloadable font, another Maps): the next name
                }
            }
        }
        return null;
    }

    // ---- motion ---------------------------------------------------------------------------------

    /** Material 3's curves (made on first use: Android's classes). */
    static final class Motion {
        private Motion() {}

        /** Things arriving: fast, then settling (emphasized decelerate). */
        static final Interpolator ENTER = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
        /** Things leaving: slow, then away (emphasized accelerate). */
        static final Interpolator EXIT = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
        /** Things changing in place (standard). */
        static final Interpolator CHANGE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    }
}
