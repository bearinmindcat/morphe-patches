package io.github.tro123n.blitzer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * The card's drawn parts, each a small view of its own -- the symbol in its ring, the limit sign, the round buttons,
 * the live dot, the strip of what lies ahead, the section control's gauge, the small card's face. Each draws only
 * what it is given; BlitzerBanner decides what and when. Main thread.
 */
final class CardParts {
    private CardParts() {}

    private static float dp(View v, float dp) {
        return dp * v.getResources().getDisplayMetrics().density;
    }

    /** A square view [size] pixels wide whatever its parent offers. */
    private static int square(int size, int spec) {
        return View.resolveSize(size, spec);
    }

    /**
     * The warning's symbol on a disc in its colour, in a ring that closes as you get there (the way from where it
     * first showed). Its kind at a glance, how near at a glance.
     */
    static final class IconRing extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint emojiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private int glyph = -1, fill, ink, ring, track, size;
        private String emoji = "";
        private float progress = -1f;

        IconRing(Context c, int size) {
            super(c);
            this.size = size;
            emojiPaint.setTextAlign(Paint.Align.CENTER);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        /** [glyph] (none: [emoji], a symbol of the settings' own) in [ink] on a disc of [fill]; the ring [ring] on [track]. */
        void set(int glyph, String emoji, int fill, int ink, int ring, int track) {
            String e = emoji == null ? "" : emoji;
            if (glyph == this.glyph && e.equals(this.emoji) && fill == this.fill && ink == this.ink && ring == this.ring && track == this.track) return;
            this.glyph = glyph;
            this.emoji = e;
            this.fill = fill;
            this.ink = ink;
            this.ring = ring;
            this.track = track;
            invalidate();
        }

        /** How far along the way to it (0 to 1); below 0: not known, the ring empty. */
        void setProgress(float p) {
            float q = p < 0 ? -1f : Math.max(0f, Math.min(1f, p));
            if (Math.abs(q - progress) < 0.004f) return;
            progress = q;
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float stroke = Math.max(2f, s * 0.07f);
            float r = s / 2f - stroke / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(track);
            c.drawCircle(cx, cy, r, paint);
            if (progress > 0) {
                arc.set(cx - r, cy - r, cx + r, cy + r);
                paint.setColor(ring);
                c.drawArc(arc, -90f, 360f * progress, false, paint);
            }
            float inner = s / 2f - stroke * 1.8f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            c.drawCircle(cx, cy, inner, paint);
            if (glyph >= 0) {
                Glyph.draw(c, glyph, cx, cy, inner * 1.24f, ink);
            } else if (!emoji.isEmpty()) {
                emojiPaint.setTextSize(inner * 1.05f);
                Paint.FontMetrics m = emojiPaint.getFontMetrics();
                c.drawText(emoji, cx, cy - (m.ascent + m.descent) / 2f, emojiPaint);
            }
        }
    }

    /** The limit as a road sign: white, a red ring, the number in black -- light card or dark. */
    static final class LimitSign extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private int value, size;
        private String label = "";

        LimitSign(Context c, int size, Typeface face) {
            super(c);
            this.size = size;
            text.setTypeface(face);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFF1F1F1F);
            text.setFakeBoldText(face == null);
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        void setValue(int v) {
            if (v == value) return;
            value = v;
            label = v > 0 ? String.valueOf(v) : "";
            setContentDescription(v > 0 ? BlitzerDe.f("Tempolimit %s", "Speed limit %s", v) : null);
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0 || label.isEmpty()) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s / 2f - 1f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(cx, cy, r, paint);
            float ring = s * 0.115f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ring);
            paint.setColor(0xFFD93025);
            c.drawCircle(cx, cy, r - ring / 2f, paint);
            // A hairline round it: the white sign stays a sign on a white card too.
            paint.setStrokeWidth(Math.max(1f, s * 0.02f));
            paint.setColor(0x33000000);
            c.drawCircle(cx, cy, r, paint);
            text.setTextSize(s * (label.length() >= 3 ? 0.34f : 0.44f));
            Paint.FontMetrics m = text.getFontMetrics();
            c.drawText(label, cx, cy - (m.ascent + m.descent) / 2f, text);
        }
    }

    /** A round button with a symbol (refresh: it turns while it works, then a tick or a "!"); a ripple when tapped. */
    static final class GlyphButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int glyph, bg, fg, size;
        private float angle;
        private ValueAnimator spinner;

        GlyphButton(Context c, int size, int glyph) {
            super(c);
            this.size = size;
            this.glyph = glyph;
            setClickable(true);
            setFocusable(true);
            try {
                setForeground(new RippleDrawable(ColorStateList.valueOf(0x33888888), null, new ShapeDrawable(new OvalShape())));
            } catch (Throwable ignored) {
                // no ripple: still a button
            }
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        void setGlyph(int g) {
            if (g == glyph) return;
            glyph = g;
            invalidate();
        }

        void setColors(int background, int ink) {
            if (background == bg && ink == fg) return;
            bg = background;
            fg = ink;
            invalidate();
        }

        /** Turning ([on]) while it works, or still. */
        void spin(boolean on) {
            if (on) {
                if (spinner != null) return;
                spinner = ValueAnimator.ofFloat(0f, 360f);
                spinner.setDuration(900);
                spinner.setRepeatCount(ValueAnimator.INFINITE);
                spinner.setInterpolator(new LinearInterpolator());
                spinner.addUpdateListener(an -> {
                    angle = (Float) an.getAnimatedValue();
                    invalidate();
                });
                spinner.start();
            } else {
                if (spinner != null) spinner.cancel();
                spinner = null;
                angle = 0f;
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            spin(false);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bg);
            c.drawCircle(cx, cy, s / 2f, paint);
            c.save();
            c.rotate(angle, cx, cy);
            Glyph.draw(c, glyph, cx, cy, s * 0.56f, fg);
            c.restore();
        }
    }

    /** The freshness's dot: its colour says how fresh; while loading it sends out a slow ring, like Maps' own "live". */
    static final class LiveDot extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color, size;
        private float phase;
        private boolean wantPulse;
        private ValueAnimator pulse;

        LiveDot(Context c, int size) {
            super(c);
            this.size = size;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setColor(int c) {
            if (c == color) return;
            color = c;
            invalidate();
        }

        void setPulsing(boolean on) {
            if (on == wantPulse) return;
            wantPulse = on;
            if (on && isAttachedToWindow()) start();
            else if (!on) stop();
        }

        private void start() {
            if (pulse != null) return;
            pulse = ValueAnimator.ofFloat(0f, 1f);
            pulse.setDuration(1400);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.addUpdateListener(an -> {
                phase = (Float) an.getAnimatedValue();
                invalidate();
            });
            pulse.start();
        }

        private void stop() {
            if (pulse != null) pulse.cancel();
            pulse = null;
            phase = 0f;
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (wantPulse) start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0 || color == 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s * 0.2f;
            paint.setStyle(Paint.Style.FILL);
            if (pulse != null) {
                paint.setColor(Look.alpha(color, (1f - phase) * 0.45f));
                c.drawCircle(cx, cy, r + (s / 2f - r) * phase, paint);
            }
            paint.setColor(color);
            c.drawCircle(cx, cy, r, paint);
        }
    }

    /**
     * The strip of what lies ahead: you at the left, the next kilometres to its right (2, 5, 10, 20 or 50 -- as far as
     * the next three reach), each camera and hazard as its symbol where it is; close ones as one, with their number.
     */
    static final class RouteBand extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private double[] metres = new double[0];
        private int[] glyphs = new int[0], colors = new int[0];
        private int scale = 2000, highlight = -1, height;
        private int track, you, soft, card, ink;
        private String end = "";

        RouteBand(Context c, int height, Typeface face) {
            super(c);
            this.height = height;
            label.setTypeface(face);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setHeight(int px) {
            if (px == height) return;
            height = px;
            requestLayout();
            invalidate();
        }

        void setColors(int track, int you, int ink, int soft, int card) {
            this.track = track;
            this.you = you;
            this.ink = ink;
            this.soft = soft;
            this.card = card;
            invalidate();
        }

        /** What lies ahead: [metres] away (nearest first), its symbols and colours; the strip [scale] metres long, labelled [end]. */
        void set(double[] metres, int[] glyphs, int[] colors, int scale, String end, int highlight) {
            if (java.util.Arrays.equals(metres, this.metres) && java.util.Arrays.equals(glyphs, this.glyphs)
                    && java.util.Arrays.equals(colors, this.colors) && scale == this.scale && end.equals(this.end) && highlight == this.highlight) return;
            this.metres = metres;
            this.glyphs = glyphs;
            this.colors = colors;
            this.scale = Math.max(1, scale);
            this.end = end;
            this.highlight = highlight;
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(View.MeasureSpec.getSize(w), View.resolveSize(height, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cy = h / 2f, d = h * 0.7f;
            label.setTextSize(h * 0.42f);
            label.setColor(soft);
            float lw = label.measureText(end);
            float x0 = d * 0.9f, x1 = w - lw - dp(this, 6) - d / 2f;
            if (x1 <= x0 + d) return;
            // The road ahead.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(2f, h * 0.13f));
            paint.setColor(track);
            c.drawLine(x0, cy, x1, cy, paint);
            // You, heading right.
            c.save();
            c.rotate(90f, d * 0.45f, cy);
            Glyph.draw(c, Icons.ARROW, d * 0.45f, cy, d * 0.85f, you);
            c.restore();
            // What lies ahead, close ones as one.
            int n = 0;
            while (n < metres.length && metres[n] <= scale) n++;
            float[] xs = new float[n];
            for (int i = 0; i < n; i++) xs[i] = (float) (x0 + d / 2f + (x1 - x0 - d / 2f) * Math.max(0, metres[i]) / scale);
            int[][] groups = CardBrain.groups(xs, d * 1.08f);
            for (int g = groups.length - 1; g >= 0; g--) {
                int i = groups[g][0], count = groups[g][1];
                boolean big = i == highlight;
                float size = big ? d * 1.12f : d;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(card);
                c.drawCircle(xs[i], cy, size / 2f + Math.max(1.5f, h * 0.06f), paint);
                Glyph.chip(c, glyphs[i], xs[i], cy, size, colors[i]);
                if (count > 1) {
                    float r = d * 0.3f, bx = xs[i] + size * 0.42f, by = cy - size * 0.38f;
                    paint.setColor(card);
                    c.drawCircle(bx, by, r + 1.5f, paint);
                    paint.setColor(ink);
                    c.drawCircle(bx, by, r, paint);
                    Paint t = label;
                    float was = t.getTextSize();
                    int col = t.getColor();
                    t.setTextSize(r * 1.35f);
                    t.setColor(card);
                    t.setTextAlign(Paint.Align.CENTER);
                    Paint.FontMetrics m = t.getFontMetrics();
                    c.drawText(String.valueOf(Math.min(count, 9)), bx, by - (m.ascent + m.descent) / 2f, t);
                    t.setTextAlign(Paint.Align.LEFT);
                    t.setTextSize(was);
                    t.setColor(col);
                }
            }
            // How far the strip reaches.
            Paint.FontMetrics m = label.getFontMetrics();
            c.drawText(end, w - lw, cy - (m.ascent + m.descent) / 2f, label);
        }
    }

    /** A section control: your average so far against its limit -- a bar, green within it, red above, the limit a mark. */
    static final class SectionBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float average, limit;
        private int ok, bad, track, mark, height;

        SectionBar(Context c, int height) {
            super(c);
            this.height = height;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setColors(int ok, int bad, int track, int mark) {
            this.ok = ok;
            this.bad = bad;
            this.track = track;
            this.mark = mark;
            invalidate();
        }

        void set(double average, double limit) {
            float a = (float) Math.max(0, average), l = (float) Math.max(0, limit);
            if (Math.abs(a - this.average) < 0.2f && l == this.limit) return;
            this.average = a;
            this.limit = l;
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(View.MeasureSpec.getSize(w), View.resolveSize(height, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || limit <= 0) return;
            float bar = h * 0.5f, top = (h - bar) / 2f, r = bar / 2f;
            float most = Math.max(limit * 1.25f, average * 1.05f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(track);
            rect.set(0, top, w, top + bar);
            c.drawRoundRect(rect, r, r, paint);
            float x = Math.max(bar, w * Math.min(1f, average / most));
            paint.setColor(average > limit ? bad : ok);
            rect.set(0, top, x, top + bar);
            c.drawRoundRect(rect, r, r, paint);
            float at = w * limit / most;
            paint.setColor(mark);
            float half = Math.max(1f, dp(this, 1f));
            c.drawRect(at - half, 0, at + half, h, paint);
        }
    }

    /**
     * The small card: a button like Maps' own on the right (as big as they are), with Blitzer.de's symbol, at its upper
     * right a green tick once the route is known clear -- or, while a download waits, the seconds until it tries again
     * -- and at its lower right the freshness as a dot (sending out a slow ring while it loads).
     */
    static final class MiniFace extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final RectF rect = new RectF();
        private int glyph = Icons.CAMERA_FIXED, dot, cornerColor, ink, badge, badgeInk, card, size, tick;
        private boolean check, wantPulse;
        private String corner = "";
        private float phase;
        private ValueAnimator pulse;

        MiniFace(Context c, int size, Typeface face) {
            super(c);
            this.size = size;
            text.setTypeface(face);
            text.setTextAlign(Paint.Align.CENTER);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setSize(int px) {
            if (px == size) return;
            size = px;
            requestLayout();
            invalidate();
        }

        int size() {
            return size;
        }

        /** [ink] the symbol; [badge], [badgeInk] the corner's pill; [tick] the tick's disc; [card] the card under it all. */
        void setColors(int ink, int badge, int badgeInk, int card, int tick) {
            this.ink = ink;
            this.badge = badge;
            this.badgeInk = badgeInk;
            this.card = card;
            this.tick = tick;
            invalidate();
        }

        /**
         * [glyph] in the middle; [check] a green tick at the upper right, else [corner] (the seconds until the next try)
         * on a pill of [cornerColor] there; [dot] the freshness's colour at the lower right (0: none), [pulsing] while
         * it loads.
         */
        void set(int glyph, boolean check, String corner, int cornerColor, int dot, boolean pulsing) {
            String c = corner == null ? "" : corner;
            if (glyph != this.glyph || check != this.check || !c.equals(this.corner) || cornerColor != this.cornerColor || dot != this.dot) {
                this.glyph = glyph;
                this.check = check;
                this.corner = c;
                this.cornerColor = cornerColor;
                this.dot = dot;
                invalidate();
            }
            setPulsing(pulsing && dot != 0);
        }

        private void setPulsing(boolean on) {
            if (on == wantPulse) return;
            wantPulse = on;
            if (on && isAttachedToWindow() && getVisibility() == VISIBLE) start();
            else if (!on) stop();
        }

        private void start() {
            if (pulse != null) return;
            pulse = ValueAnimator.ofFloat(0f, 1f);
            pulse.setDuration(1400);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.addUpdateListener(an -> {
                phase = (Float) an.getAnimatedValue();
                invalidate();
            });
            pulse.start();
        }

        private void stop() {
            if (pulse != null) pulse.cancel();
            pulse = null;
            phase = 0f;
            invalidate();
        }

        @Override
        protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            if (visibility == VISIBLE && wantPulse && isShown()) start();
            else if (visibility != VISIBLE) stop();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (wantPulse) start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(square(size, w), square(size, h));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            Glyph.draw(c, glyph, cx, cy, s * 0.46f, ink);
            float edge = Math.max(1.5f, s * 0.035f);
            paint.setStyle(Paint.Style.FILL);
            if (check) {
                float r = s * 0.15f, bx = cx + s * 0.21f, by = cy - s * 0.21f;
                paint.setColor(card);
                c.drawCircle(bx, by, r + edge, paint);
                paint.setColor(tick);
                c.drawCircle(bx, by, r, paint);
                Glyph.draw(c, Icons.CHECK, bx, by, r * 1.5f, Look.on(tick));
            } else if (!corner.isEmpty()) {
                text.setTextSize(s * 0.2f);
                float r = s * 0.14f, tw = text.measureText(corner);
                float half = Math.max(r, tw / 2f + s * 0.06f);
                float bx = Math.min(getWidth() - half - edge, cx + s * 0.2f), by = cy - s * 0.24f;
                paint.setColor(card);
                rect.set(bx - half - edge, by - r - edge, bx + half + edge, by + r + edge);
                c.drawRoundRect(rect, r + edge, r + edge, paint);
                paint.setColor(cornerColor != 0 ? cornerColor : badge);
                rect.set(bx - half, by - r, bx + half, by + r);
                c.drawRoundRect(rect, r, r, paint);
                text.setColor(Look.on(cornerColor != 0 ? cornerColor : badge));
                Paint.FontMetrics m = text.getFontMetrics();
                c.drawText(corner, bx, by - (m.ascent + m.descent) / 2f, text);
            }
            if (dot != 0) {
                float r = s * 0.075f, bx = cx + s * 0.21f, by = cy + s * 0.21f;
                if (pulse != null) {
                    paint.setColor(Look.alpha(dot, (1f - phase) * 0.45f));
                    c.drawCircle(bx, by, r + s * 0.12f * phase, paint);
                }
                paint.setColor(card);
                c.drawCircle(bx, by, r + edge, paint);
                paint.setColor(dot);
                c.drawCircle(bx, by, r, paint);
            }
        }
    }
}
