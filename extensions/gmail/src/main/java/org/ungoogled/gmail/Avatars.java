package org.ungoogled.gmail;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

/** Square sender pictures, as in Gmail before 2014; and "Hide sender pictures" (issue #295). */
public final class Avatars {
    private Avatars() {}

    private static final String PREFS = "UnifiedEmail";
    private static final String HIDE_KEY = "ungoogled-hide-sender-pictures";
    private static volatile boolean hidden;

    /**
     * Called right before every super.attachBaseContext(context) in Gmail's AppCompatActivity
     * base, refreshing the cached switch value: Canvas.drawCircle has no Context of its own to
     * read a SharedPreferences from.
     */
    public static void refresh(Context context) {
        try {
            hidden = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean(HIDE_KEY, false);
        } catch (Throwable t) {
            // Leave the cached value as it was.
        }
    }

    /** In place of Canvas.drawCircle in Gmail's sender picture drawable (picture, letter tile and its outline). */
    public static void drawCircle(Canvas canvas, float cx, float cy, float radius, Paint paint) {
        float corner = radius * 0.12f;
        canvas.drawRoundRect(cx - radius, cy - radius, cx + radius, cy + radius, corner, corner, paint);
    }

    /** In place of Canvas.drawCircle for "Hide sender pictures": skips the draw entirely (outline or fill) when on. */
    public static void drawCircleOrHide(Canvas canvas, float cx, float cy, float radius, Paint paint) {
        if (hidden) return;
        canvas.drawCircle(cx, cy, radius, paint);
    }

    /** "Square sender pictures" and "Hide sender pictures" both selected: hides when on, else draws the square. */
    public static void drawSquareOrHide(Canvas canvas, float cx, float cy, float radius, Paint paint) {
        if (hidden) return;
        drawCircle(canvas, cx, cy, radius, paint);
    }
}
