package io.github.tro123n.blitzer;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps' own kind of symbols in the card (Material Symbols, Icons): drawn as paths at the size they are drawn at
 * (sharp at any size, on any Android), and set into the card's texts in place of their emoji -- a symbol in the
 * text's colour, or a camera's or a hazard's on a disc in its kind's colour, as Maps draws its own incidents.
 * Main thread only.
 */
final class Glyph {
    private Glyph() {}

    /** Each symbol's outline in its own square of 960 x 960, read once. */
    private static final Path[] UNIT = new Path[Icons.COUNT];
    /** The outlines scaled to the sizes drawn (a few sizes each): never scaled while drawing. */
    private static final Map<Long, Path> SIZED = new HashMap<>();
    private static final Matrix SCALE = new Matrix();
    private static final Paint PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** [glyph]'s outline in a square [size] pixels wide, its corner at 0,0; null for no symbol. */
    static Path path(int glyph, float size) {
        if (glyph < 0 || glyph >= Icons.COUNT || size <= 0) return null;
        long key = ((long) glyph << 32) | Math.round(size * 4);
        Path p = SIZED.get(key);
        if (p != null) return p;
        Path unit = UNIT[glyph];
        if (unit == null) {
            Path u = new Path();
            boolean whole = SvgPath.parse(Icons.path(glyph), new SvgPath.Sink() {
                @Override public void moveTo(float x, float y) { u.moveTo(x, y + 960); }
                @Override public void lineTo(float x, float y) { u.lineTo(x, y + 960); }
                @Override public void quadTo(float x1, float y1, float x, float y) { u.quadTo(x1, y1 + 960, x, y + 960); }
                @Override public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) { u.cubicTo(x1, y1 + 960, x2, y2 + 960, x, y + 960); }
                @Override public void close() { u.close(); }
            });
            if (!whole) BlitzerDe.log("card: symbol " + glyph + " not read whole");
            UNIT[glyph] = unit = u;
        }
        if (SIZED.size() > 200) SIZED.clear();
        p = new Path();
        SCALE.setScale(size / 960f, size / 960f);
        unit.transform(SCALE, p);
        SIZED.put(key, p);
        return p;
    }

    /** Draws [glyph] [size] pixels wide in [color], centred on [cx], [cy]. */
    static void draw(Canvas c, int glyph, float cx, float cy, float size, int color) {
        Path p = path(glyph, size);
        if (p == null) return;
        PAINT.setStyle(Paint.Style.FILL);
        PAINT.setColor(color);
        c.save();
        c.translate(cx - size / 2f, cy - size / 2f);
        c.drawPath(p, PAINT);
        c.restore();
    }

    /** Draws [glyph] white or dark (whichever reads) on a disc of [color], [diameter] wide, centred on [cx], [cy]. */
    static void chip(Canvas c, int glyph, float cx, float cy, float diameter, int color) {
        PAINT.setStyle(Paint.Style.FILL);
        PAINT.setColor(color);
        c.drawCircle(cx, cy, diameter / 2f, PAINT);
        draw(c, glyph, cx, cy, diameter * 0.64f, Look.on(color));
    }

    /** As above, all of it [alpha] opaque (0 to 1): a mark coming onto the strip or leaving it. */
    static void chip(Canvas c, int glyph, float cx, float cy, float diameter, int color, float alpha) {
        if (alpha >= 0.999f) {
            chip(c, glyph, cx, cy, diameter, color);
            return;
        }
        if (alpha <= 0.004f) return;
        PAINT.setStyle(Paint.Style.FILL);
        PAINT.setColor(Look.alpha(color, alpha));
        c.drawCircle(cx, cy, diameter / 2f, PAINT);
        draw(c, glyph, cx, cy, diameter * 0.64f, Look.alpha(Look.on(color), alpha));
    }

    // ---- in texts -------------------------------------------------------------------------------------

    /**
     * [text] with its emoji drawn as Maps' symbols: with [chips], cameras and hazards on discs in their kind's colour
     * (the line of what matters, the small lines); else every symbol in the text's colour. The text itself stays as
     * it is (the card compares texts, TalkBack reads them), only the drawing changes. [dark]: the card is dark.
     */
    static CharSequence decorate(CharSequence text, boolean chips, boolean dark) {
        if (text == null || text.length() == 0) return text;
        List<int[]> tokens = CardBrain.tokens(text);
        if (tokens.isEmpty()) return text;
        SpannableStringBuilder s = new SpannableStringBuilder(text);
        for (int[] t : tokens) {
            int category = t[4];
            Object span = chips && category != Look.CAT_NONE ? new ChipSpan(t[2], Look.categoryColor(category, dark))
                    : new IconSpan(t[2], t[3]);
            s.setSpan(span, t[0], t[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    /** Lines laid out with room for a symbol [size] pixels high, centred on the text's middle. */
    private static void fit(Paint paint, Paint.FontMetricsInt fm, int size) {
        if (fm == null) return;
        Paint.FontMetricsInt own = paint.getFontMetricsInt();
        int middle = (own.ascent + own.descent) / 2;
        int top = middle - size / 2, bottom = top + size;
        fm.ascent = Math.min(own.ascent, top);
        fm.top = Math.min(own.top, top);
        fm.descent = Math.max(own.descent, bottom);
        fm.bottom = Math.max(own.bottom, bottom);
        fm.leading = own.leading;
    }

    /** The middle of the text's letters on its line, [baseline] given. */
    private static float middle(Paint paint, int baseline) {
        Paint.FontMetrics m = paint.getFontMetrics();
        return baseline + (m.ascent + m.descent) / 2f;
    }

    /** A symbol in the text's colour (or its own, [tint]), as tall as the text's capitals and a bit. */
    static final class IconSpan extends ReplacementSpan {
        final int glyph, tint;

        IconSpan(int glyph, int tint) {
            this.glyph = glyph;
            this.tint = tint;
        }

        private int size(Paint p) {
            return Math.max(1, Math.round(p.getTextSize() * 1.2f));
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            int size = size(paint);
            fit(paint, fm, size);
            return size;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            int size = size(paint);
            // A dot ("●" before the freshness) smaller: it is a dot, not a symbol.
            float drawn = glyph == Icons.DOT ? size * 0.62f : size;
            Glyph.draw(canvas, glyph, x + size / 2f, middle(paint, y), drawn, tint != 0 ? tint : paint.getColor());
        }
    }

    /** A camera's or hazard's symbol on a disc in its kind's colour, a little taller than the text. */
    static final class ChipSpan extends ReplacementSpan {
        final int glyph, color;

        ChipSpan(int glyph, int color) {
            this.glyph = glyph;
            this.color = color;
        }

        private int size(Paint p) {
            return Math.max(1, Math.round(p.getTextSize() * 1.36f));
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            int size = size(paint);
            fit(paint, fm, size);
            return size;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            int size = size(paint);
            chip(canvas, glyph, x + size / 2f, middle(paint, y), size, color);
        }
    }
}
