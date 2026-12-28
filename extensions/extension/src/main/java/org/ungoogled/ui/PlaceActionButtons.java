package org.ungoogled.ui;

import android.app.Activity;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Shared builder for the extra place-sheet action buttons (Drive with Waze, WhatsApp).
 *
 * Maps' own action bar is a horizontal row of compact icon + label buttons whose width follows
 * their text. The old implementation created plain TextViews using the inner label's left padding
 * on every side, which produced oversized square blocks with clipped labels and no icon, and one
 * full-width row per button. This helper instead builds buttons from the real action button's
 * background, label typography, colour, icon and height, sizes them WRAP_CONTENT so they adapt to
 * their text like Maps' own buttons, and puts all extra actions in one shared horizontal row below
 * the action bar.
 */
final class PlaceActionButtons {
    private static final String ROW_TAG = "ua_extra_action_row";
    private static final String INNER_TAG = "ua_extra_action_inner";
    static final String DRIVE_TAG = "ua_drive_with_waze_button";
    static final String WHATSAPP_TAG = "ua_whatsapp_button";

    private PlaceActionButtons() {}

    static void add(
            Activity activity,
            TextView label,
            String buttonTag,
            String text,
            String description,
            Drawable fallbackIcon,
            View.OnClickListener click
    ) {
        try {
            if (activity == null || label == null || !label.isShown()) return;
            View clickable = labeledAncestor(label);
            if (clickable == null) clickable = label;
            View[] anchorAndStack = flowAnchor(clickable);
            if (anchorAndStack == null) return;
            View anchor = anchorAndStack[0];
            ViewGroup stack = (ViewGroup) anchorAndStack[1];
            int index = stack.indexOfChild(anchor);
            if (index < 0) return;

            LinearLayout row = findRow(stack);
            if (row == null) {
                HorizontalScrollView scroller = new HorizontalScrollView(activity);
                scroller.setTag(ROW_TAG);
                scroller.setHorizontalScrollBarEnabled(false);
                scroller.setClipToPadding(false);
                scroller.setFillViewport(false);

                row = new LinearLayout(activity);
                row.setTag(INNER_TAG);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int padH = stack.getPaddingLeft();
                if (padH <= 0 || padH > dp(activity, 32)) {
                    int offset = horizontalOffset(clickable, stack);
                    int maxOffset = Math.max(dp(activity, 32), stack.getWidth() / 5);
                    if (offset > 0 && offset <= maxOffset) padH = offset;
                    else padH = dp(activity, 14);
                }
                row.setPadding(padH, 0, padH, 0);

                scroller.addView(row, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                int insertAt = Math.min(index + 1, stack.getChildCount());
                if (stack instanceof LinearLayout) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = dp(activity, 8);
                    lp.bottomMargin = dp(activity, 2);
                    stack.addView(scroller, insertAt, lp);
                } else {
                    stack.addView(scroller, insertAt, new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
            }

            View existing = row.findViewWithTag(buttonTag);
            if (existing != null) {
                existing.setOnClickListener(click);
                return;
            }

            View button = buildButton(activity, label, clickable, text, description, fallbackIcon, click);
            if (button == null) return;
            button.setTag(buttonTag);
            LinearLayout.LayoutParams lp = button.getLayoutParams() instanceof LinearLayout.LayoutParams
                    ? (LinearLayout.LayoutParams) button.getLayoutParams()
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.setMarginEnd(dp(activity, 8));
            row.addView(button, lp);
        } catch (Throwable t) {
            android.util.Log.w("UA", "extra action button", t);
        }
    }

    private static LinearLayout findRow(ViewGroup stack) {
        for (int i = 0; i < stack.getChildCount(); i++) {
            View child = stack.getChildAt(i);
            if (!ROW_TAG.equals(child.getTag())) continue;
            if (child instanceof HorizontalScrollView) {
                View inner = ((HorizontalScrollView) child).getChildAt(0);
                if (inner instanceof LinearLayout && INNER_TAG.equals(inner.getTag())) {
                    return (LinearLayout) inner;
                }
            }
        }
        return null;
    }

    private static View buildButton(
            Activity activity,
            TextView label,
            View clickable,
            String text,
            String description,
            Drawable fallbackIcon,
            View.OnClickListener click
    ) {
        Drawable background = clickable.getBackground();
        if (background == null) background = label.getBackground();
        Drawable backgroundCopy = copyDrawable(background, activity);

        Drawable icon = null;
        int iconSize = 0;
        int iconGap = dp(activity, 8);
        Drawable chipIcon = findChipIcon(label);
        if (chipIcon == null) chipIcon = findChipIcon(clickable);
        if (chipIcon != null) {
            icon = copyDrawable(chipIcon, activity);
            int chipSize = chipIconSize(label, clickable);
            if (chipSize > 0) iconSize = chipSize;
            else {
                int w = chipIcon.getIntrinsicWidth();
                int h = chipIcon.getIntrinsicHeight();
                if (w > 0 && h > 0) iconSize = Math.max(w, h);
            }
        }
        if (icon == null) {
            Drawable[] relative = label.getCompoundDrawablesRelative();
            Drawable compound = relative != null && relative.length > 0 ? relative[0] : null;
            if (compound == null) {
                Drawable[] absolute = label.getCompoundDrawables();
                if (absolute != null && absolute.length > 0) compound = absolute[0];
            }
            if (compound != null) {
                icon = copyDrawable(compound, activity);
                Rect bounds = compound.getBounds();
                int w = bounds.width() > 0 ? bounds.width() : compound.getIntrinsicWidth();
                int h = bounds.height() > 0 ? bounds.height() : compound.getIntrinsicHeight();
                if (w > 0 && h > 0) iconSize = Math.max(w, h);
                if (label.getCompoundDrawablePadding() > 0) iconGap = label.getCompoundDrawablePadding();
            }
        }
        if (icon == null) {
            ImageView originalIcon = findIconView(clickable, label);
            if (originalIcon != null && originalIcon.getDrawable() != null) {
                icon = copyDrawable(originalIcon.getDrawable(), activity);
                int w = originalIcon.getWidth() > 0 ? originalIcon.getWidth() : originalIcon.getDrawable().getIntrinsicWidth();
                int h = originalIcon.getHeight() > 0 ? originalIcon.getHeight() : originalIcon.getDrawable().getIntrinsicHeight();
                if (originalIcon.getWidth() > 0 && originalIcon.getWidth() > dp(activity, 40)) w = dp(activity, 22);
                if (originalIcon.getHeight() > 0 && originalIcon.getHeight() > dp(activity, 40)) h = dp(activity, 22);
                if (w > 0 && h > 0) iconSize = Math.max(w, h);
                ViewGroup.LayoutParams ilp = originalIcon.getLayoutParams();
                if (ilp instanceof ViewGroup.MarginLayoutParams) {
                    int margin = ((ViewGroup.MarginLayoutParams) ilp).getMarginEnd();
                    if (margin > 0 && margin <= dp(activity, 24)) iconGap = margin;
                }
            }
        }
        if (icon == null && fallbackIcon != null) icon = copyDrawable(fallbackIcon, activity);
        if (icon == null) {
            // No icon available: just show the label.
            iconSize = 0;
        }
        int approxIcon = Math.round(label.getTextSize() * 1.15f);
        if (icon != null && iconSize <= 0) iconSize = approxIcon > 0 ? approxIcon : dp(activity, 20);
        if (icon != null && iconSize > dp(activity, 30)) iconSize = Math.round(label.getTextSize() * 1.2f);
        if (icon != null && iconSize <= 0) iconSize = dp(activity, 20);

        int height = clickable.getHeight();
        if (height <= 0) height = label.getHeight();

        int padLeft = clickable.getPaddingLeft();
        int padRight = clickable.getPaddingRight();
        int padTop = clickable.getPaddingTop();
        int padBottom = clickable.getPaddingBottom();
        if (clickable == label) {
            // The label's own padding may reserve room for an icon the parent drew; never reuse
            // that as vertical padding (the old huge-block bug). Keep only sane outer padding.
            padLeft = Math.min(padLeft, dp(activity, 28));
            padRight = Math.min(padRight, dp(activity, 28));
            padTop = Math.min(padTop, dp(activity, 12));
            padBottom = Math.min(padBottom, dp(activity, 12));
        } else {
            if (padLeft > dp(activity, 32)) padLeft = dp(activity, 14);
            if (padRight > dp(activity, 32)) padRight = dp(activity, 14);
            if (padTop > dp(activity, 20)) padTop = 0;
            if (padBottom > dp(activity, 20)) padBottom = 0;
        }
        if (padLeft <= 0) padLeft = dp(activity, 14);
        if (padRight <= 0) padRight = dp(activity, 14);
        if (padTop < 0) padTop = 0;
        if (padBottom < 0) padBottom = 0;
        if (height > 0) {
            // Match the original button height exactly; vertical gravity centers the content.
            padTop = 0;
            padBottom = 0;
        } else if (padTop == 0 && padBottom == 0) {
            padTop = dp(activity, 10);
            padBottom = dp(activity, 10);
        }

        LinearLayout button = new LinearLayout(activity);
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER_VERTICAL);
        if (backgroundCopy != null) button.setBackground(backgroundCopy);
        button.setPadding(padLeft, padTop, padRight, padBottom);
        button.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                height > 0 ? height : ViewGroup.LayoutParams.WRAP_CONTENT));
        if (height <= 0) button.setMinimumHeight(dp(activity, 48));
        button.setClickable(true);
        button.setFocusable(true);

        int textColor = label.getCurrentTextColor();
        if (icon != null) {
            ImageView iconView = new ImageView(activity);
            iconView.setImageDrawable(icon);
            iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            try {
                iconView.setColorFilter(textColor, PorterDuff.Mode.SRC_IN);
            } catch (Throwable ignored) {}
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);
            ilp.setMarginEnd(iconGap);
            button.addView(iconView, ilp);
        }

        TextView textView = new TextView(activity);
        textView.setText(text);
        textView.setSingleLine(true);
        textView.setEllipsize(null);
        textView.setGravity(Gravity.CENTER_VERTICAL);
        try {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
            textView.setTypeface(label.getTypeface());
            textView.setTextColor(textColor);
            textView.setAllCaps(label.isAllCaps());
            textView.setLetterSpacing(label.getLetterSpacing());
            textView.setIncludeFontPadding(label.getIncludeFontPadding());
        } catch (Throwable ignored) {}
        textView.setPadding(0, 0, 0, 0);
        button.addView(textView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        button.setContentDescription(description);
        button.setOnClickListener(click);
        return button;
    }

    private static ImageView findIconView(View root, TextView label) {
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == label) continue;
            if (child instanceof ImageView && ((ImageView) child).getDrawable() != null) {
                return (ImageView) child;
            }
            if (child instanceof ViewGroup) {
                ImageView nested = findIconView(child, label);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    /** Material Chip stores its icon in the ChipDrawable, not as a compound drawable. */
    private static Drawable findChipIcon(View view) {
        if (view == null) return null;
        try {
            java.lang.reflect.Method method = view.getClass().getMethod("getChipIcon");
            Object value = method.invoke(view);
            if (value instanceof Drawable) return (Drawable) value;
        } catch (Throwable ignored) {}
        return null;
    }

    private static int chipIconSize(View first, View second) {
        for (View view : new View[]{first, second}) {
            if (view == null) continue;
            try {
                java.lang.reflect.Method method = view.getClass().getMethod("getChipIconSize");
                Object value = method.invoke(view);
                if (value instanceof Number) {
                    int size = ((Number) value).intValue();
                    if (size > 0) return size;
                }
            } catch (Throwable ignored) {}
        }
        return 0;
    }

    private static Drawable copyDrawable(Drawable drawable, Activity activity) {
        if (drawable == null) return null;
        Drawable.ConstantState state = drawable.getConstantState();
        if (state != null) {
            try {
                return state.newDrawable(activity.getResources()).mutate();
            } catch (Throwable ignored) {}
        }
        return drawable;
    }

    private static CharSequence accessibleDescription(View v) {
        CharSequence live = v.getContentDescription();
        if (live != null) return live;
        try {
            android.view.accessibility.AccessibilityNodeInfo info = v.createAccessibilityNodeInfo();
            if (info == null) return null;
            CharSequence desc = info.getContentDescription();
            info.recycle();
            return desc;
        } catch (Throwable t) {
            return null;
        }
    }

    private static View labeledAncestor(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (accessibleDescription((View) p) != null) return (View) p;
        }
        return null;
    }

    private static View[] flowAnchor(View from) {
        View node = from;
        int screenWidth = from.getResources().getDisplayMetrics().widthPixels;
        for (int hops = 0; hops < 14; hops++) {
            ViewParent parent = node.getParent();
            if (!(parent instanceof ViewGroup)) return null;
            ViewGroup group = (ViewGroup) parent;
            if (group instanceof LinearLayout && ((LinearLayout) group).getOrientation() == LinearLayout.VERTICAL) {
                // The action row is built from per-button vertical columns; only the place sheet's
                // real content stack spans most of the screen. Skip narrow column wrappers.
                if (group.getWidth() >= screenWidth * 2 / 3) return new View[] {node, group};
            }
            node = group;
        }
        return null;
    }

    private static int horizontalOffset(View clickable, ViewGroup stack) {
        try {
            int[] clickLocation = new int[2];
            int[] stackLocation = new int[2];
            clickable.getLocationInWindow(clickLocation);
            stack.getLocationInWindow(stackLocation);
            return clickLocation[0] - stackLocation[0];
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int dp(Activity activity, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics()));
    }
}
