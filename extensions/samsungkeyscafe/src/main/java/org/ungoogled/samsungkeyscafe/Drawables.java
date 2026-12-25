package org.ungoogled.samsungkeyscafe;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

/**
 * Several of Keys Cafe's own small keyboard-preview icons (the space/shift/symbol/etc. key glyphs used while
 * building a custom layout, e.g. drawable/textinput_qwerty_ic_space) are not PNG, XML or any other format Android's
 * own image codecs know: their bytes start "SPR\0" -- a Samsung-proprietary sprite format, decoded only by a native
 * codec Samsung's own One UI image stack ships on-device. Off One UI, Context.getDrawable(int) for one of these
 * genuinely returns null (not an exception -- Resources/Drawable.createFromResourceStream fails silently when no
 * codec recognises the bytes), which then NPEs a Kotlin "!!" a few lines later (H4.i.<clinit>, SpaceKeyUtilsWrapper)
 * and crashes Keys Cafe the moment a preset keyboard (Simple, Dvorak, ...) is first previewed. There is no way to
 * decode Samsung's own format here, so every Context.getDrawable(int) call in the app is redirected through this
 * null-safe wrapper (see EnableNonOneUiPatch's safeDrawablesPatch): a transparent 1x1 ColorDrawable stands in only
 * when the real drawable fails to load, so a key simply shows no icon instead of taking the app down. ColorDrawable
 * also keeps the division in getMainIconWidthRatio() safe -- its intrinsic width/height are both -1, not 0.
 */
public final class Drawables {
    private Drawables() {
    }

    public static Drawable getDrawable(Context context, int id) {
        Drawable drawable = context.getDrawable(id);
        return drawable != null ? drawable : new ColorDrawable(Color.TRANSPARENT);
    }
}
