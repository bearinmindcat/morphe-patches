package org.ungoogled.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * A Drive with Waze action next to Directions on a business's place sheet (issue #59's open lead):
 * starts turn-by-turn navigation there through Waze's own public deep links, shown only when Waze is
 * installed. The Directions button's own row is a plain view, not part of the place sheet's
 * server-driven (Elements) action list, so a new one is added the same way the WhatsApp button (issue
 * #300) and the nav zoom tiles (#40) are: found in the view tree once Maps has drawn it, not built into
 * Maps' own action list. Nothing here changes what Maps itself sends.
 *
 * No latitude/longitude is read from Maps' own place model -- the place's name and address line, read
 * as a plain String the same way the Directions button's own "Directions to %s" accessibility label is
 * built, are handed to Waze as a plain search/navigate query, which Waze geocodes itself. Waze's manifest
 * accepts `google.navigation:q=<query>` (the long-standing Android convention third-party apps use to ask
 * ANY installed navigation app to start driving there) and the `https://waze.com/ul` deep link documented
 * at https://developers.google.com/waze/deeplinks -- both public, neither needs Waze signed in.
 */
public final class DriveWithWazeButton {
    private static final String WAZE_PACKAGE = "com.waze";
    private static final Object MARKER = new Object();

    private static volatile WeakReference<Activity> current = new WeakReference<>(null);
    private static String directionsLabel;
    // The one button this class has ever added, wherever it still lives. The Directions label is
    // rebuilt more than once per place sheet (an ETA refresh, a data update, ...), each its own
    // independent bind()/insertWhenReady() retry loop, and the destination text passed to bind()
    // can itself change between those rebuilds (skeleton name -> full name+address) -- comparing a
    // *fixed* (decor, destination) pair let every chain whose destination differed even slightly
    // from the last-recorded one think it was first and add its own sibling, which is why the
    // button could show up two or three times on one place sheet. findExisting() below is the real
    // guard now: it finds whatever this class already put in the tree, however it got there, and
    // reuses it -- never adds a second regardless of how many times bind() reruns or how the text
    // it was called with changes.
    private static WeakReference<TextView> addedButton = new WeakReference<>(null);

    private DriveWithWazeButton() {}

    /**
     * Called by the patch with every Activity of the app, from inside its own attachBaseContext (the
     * same hook activityContextHookPatch uses for wrap()) -- synchronous with the Activity's own
     * construction, so it is current well before the Directions label (and so bind(), below) is built.
     */
    public static void trackActivity(Object activity) {
        if (activity instanceof Activity) current = new WeakReference<>((Activity) activity);
    }

    /**
     * Called by the patch with the place's name/address, raw as Maps reads it for the Directions
     * button's own accessibility label, every time that label is built (a place sheet opening or
     * changing place).
     */
    public static void bind(String destination) {
        try {
            if (!Shapes.DRIVE_WITH_WAZE || destination == null || destination.trim().isEmpty()) return;
            Activity a = current.get();
            if (a == null || a.isFinishing()) return;
            if (!wazeInstalled(a)) return;
            if (a.getWindow() == null) return;
            View decor = a.getWindow().getDecorView();
            if (Res.string_GET_DIRECTIONS_ACTION == 0) return;
            if (directionsLabel == null) directionsLabel = a.getString(Res.string_GET_DIRECTIONS_ACTION);
            String label = directionsLabel;
            String query = destination.trim();
            // bind() runs while the label's data is being built, which is ahead of the row's own views
            // being inflated: one post() is not reliably late enough, so try again a few times.
            insertWhenReady(decor, a, query, label, 10);
        } catch (Throwable t) {
            android.util.Log.w("UA", "drive with waze", t);
        }
    }

    /** Never claims Waze is missing from a real check failing for some other reason. */
    private static boolean wazeInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(WAZE_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        } catch (Throwable t) {
            android.util.Log.w("UA", "drive with waze: checking waze", t);
            return false;
        }
    }

    private static void insertWhenReady(View decor, Activity a, String query, String label, int attemptsLeft) {
        decor.postDelayed(() -> {
            if (insert(decor, a, query, label) || attemptsLeft <= 1) return;
            insertWhenReady(decor, a, query, label, attemptsLeft - 1);
        }, 150);
    }

    /**
     * One "Drive with Waze" button per place sheet, period -- never one per Directions occurrence
     * (the header row and, once scrolled, its sticky copy both say "Directions", but they are the
     * same destination and deserve exactly one sibling, not two). findExisting() is checked first:
     * if this class already has a button anywhere in the decor tree, it is reused (its destination
     * updated in place) instead of adding another. Only when nothing exists yet does it fall
     * through to find a Directions row to anchor a new one under. A search results list shows a
     * Directions button per business too: with more than one on screen -- each its own content
     * description -- which one this call's query belongs to cannot be told apart by text alone, so
     * nothing is added rather than risking the wrong destination on the wrong row. Returns whether
     * the row was found/handled at all, so the caller knows whether to try again later.
     */
    private static boolean insert(View decor, Activity a, String query, String label) {
        try {
            TextView existing = findExisting(decor);
            if (existing != null) {
                existing.setOnClickListener(v -> open(a, query));
                return true;
            }
            List<TextView> buttons = new ArrayList<>();
            findByText(decor, label, buttons);
            if (buttons.isEmpty()) return false;
            String identity = null;
            for (TextView button : buttons) {
                View clickable = labeledAncestor(button);
                CharSequence desc = clickable == null ? null : accessibleDescription(clickable);
                if (desc == null) return false;   // row found but not fully bound yet
                if (identity == null) identity = desc.toString();
                else if (!identity.equals(desc.toString())) return true;   // more than one business on screen: stop, add nothing
            }
            TextView added = null;
            for (TextView button : buttons) {
                added = addSibling(a, button, query);
                if (added != null) break;   // exactly one button for the whole sheet
            }
            if (added == null) return false;   // anchor not ready yet: try again
            addedButton = new WeakReference<>(added);
            return true;
        } catch (Throwable t) {
            android.util.Log.w("UA", "drive with waze: insert", t);
            return true;
        }
    }

    /**
     * Whatever this class has already added, wherever Maps' own rebuilds left it -- the source of
     * truth for "already added", not a fixed sibling slot next to one particular anchor view. A
     * place-sheet data refresh can rebuild the Directions action bar's own views (new instances at
     * the same visual spot), which would make an index- or sibling-based check miss a button that is
     * still genuinely on screen; walking the whole decor tree for the tag never misses it as long as
     * it is still attached. The cheap path (a still-attached cached reference) is the common case;
     * the full walk only runs when that reference has gone stale.
     */
    private static TextView findExisting(View decor) {
        TextView cached = addedButton.get();
        if (cached != null && cached.isAttachedToWindow() && isDescendant(decor, cached)) return cached;
        return findTagged(decor);
    }

    private static TextView findTagged(View v) {
        if (v.getTag() == MARKER && v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView found = findTagged(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isDescendant(View root, View v) {
        for (ViewParent p = v.getParent(); p != null; p = p.getParent()) {
            if (p == root) return true;
        }
        return false;
    }

    private static void findByText(View v, String label, List<TextView> out) {
        if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) {
            out.add((TextView) v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) findByText(g.getChildAt(i), label, out);
        }
    }

    /** Same reasoning as the WhatsApp button's own reader (issue #300): a view's accessibility
     * description however it answers it, live property or computed delegate. */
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

    /** The nearest ancestor with an accessibility description: the actual Directions button. */
    private static View labeledAncestor(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (accessibleDescription((View) p) != null) return (View) p;
        }
        return null;
    }

    /**
     * Climbs from the Directions button up to the nearest ancestor that is itself a direct child of
     * a vertical LinearLayout -- the real flowing column the place sheet lays its sections out in
     * (title block, action bar, photo strip, ...). The action bar's own immediate parent is often a
     * tightly-bound wrapper (a RecyclerView, or a same-size FrameLayout skeleton/content overlay
     * around it) whose children OVERLAP rather than stack, so inserting a sibling there renders on
     * top of the bar instead of below it -- confirmed by dumping the real tree, not assumed. Climbing
     * to the first genuine vertical flow ancestor sidesteps needing to recognise every such wrapper
     * by name. Returns null rather than guessing when no such ancestor turns up within a few hops.
     */
    private static View[] flowAnchor(View from) {
        View node = from;
        for (int hops = 0; hops < 8; hops++) {
            ViewParent p = node.getParent();
            if (!(p instanceof ViewGroup)) return null;
            ViewGroup parent = (ViewGroup) p;
            if (parent instanceof LinearLayout && ((LinearLayout) parent).getOrientation() == LinearLayout.VERTICAL) {
                return new View[] {node, parent};
            }
            node = parent;
        }
        return null;
    }

    /**
     * A new row under the whole Directions/Start/Order/Call action bar, in the place sheet's own
     * vertical flow -- below the bar, never inside or on top of it (a sibling inserted into the
     * bar's own tightly-bound wrapper just overlapped it, which is what first shipped here untested).
     * Returns the created button, or null when the anchor was not ready -- the caller (insert())
     * decides whether to add it at all; this method itself no longer tries to detect a duplicate,
     * since findExisting() now does that once, globally, before any anchor search even runs.
     */
    private static TextView addSibling(Activity a, TextView label, String query) {
        View clickable = labeledAncestor(label);
        if (clickable == null) return null;
        View[] found = flowAnchor(clickable);
        if (found == null) return null;
        View anchor = found[0];
        ViewGroup stack = (ViewGroup) found[1];
        int index = stack.indexOfChild(anchor);
        if (index < 0) return null;

        TextView text = new TextView(a);
        text.setText("Drive with Waze");
        text.setContentDescription("Navigate there with Waze");
        text.setGravity(android.view.Gravity.CENTER);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
        text.setTypeface(label.getTypeface());
        text.setTextColor(label.getCurrentTextColor());
        int pad = label.getPaddingLeft();
        text.setPadding(pad, pad / 2, pad, pad / 2);
        Drawable background = clickable.getBackground();
        if (background == null) background = label.getBackground();
        if (background != null) {
            Drawable.ConstantState state = background.getConstantState();
            text.setBackground(state != null ? state.newDrawable(a.getResources()) : null);
        }
        text.setClickable(true);
        text.setFocusable(true);
        text.setTag(MARKER);
        text.setOnClickListener(v -> open(a, query));

        // A fixed pixel width, pre-measured in isolation with an UNSPECIFIED spec, is wrong once the
        // row's real container applies its own (narrower) constraint -- that is exactly how this
        // text ended up visibly cut with no ellipsis before. WRAP_CONTENT lets the normal layout
        // pass size it against whatever width the row actually gets; singleLine is dropped and two
        // lines are allowed so that if the real width genuinely is not enough for "Drive with Waze"
        // on one line, the label wraps onto a second line instead of being clipped -- the label is
        // always shown in full, on one line or two, never cut.
        text.setSingleLine(false);
        text.setMaxLines(2);
        text.setEllipsize(null);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(stack.getPaddingLeft(), 0, stack.getPaddingRight(), 0);
        row.addView(text, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        stack.addView(row, index + 1, new ViewGroup.LayoutParams(-1, -2));
        return text;
    }

    /**
     * google.navigation: is the long-standing Android convention for "ask whatever navigation app is
     * installed to start driving there" (every major nav app, Waze included, registers for it); the
     * waze.com/ul deep link (https://developers.google.com/waze/deeplinks) is Waze's own documented
     * fallback. Both targeted at Waze explicitly first (installation was already confirmed), then,
     * only if neither resolves there, left for Android to route however it can.
     */
    private static void open(Activity a, String query) {
        String q = Uri.encode(query);
        String[] uris = {"google.navigation:q=" + q, "https://waze.com/ul?q=" + q + "&navigate=yes"};
        for (String uri : uris) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
                intent.setPackage(WAZE_PACKAGE);
                a.startActivity(intent);
                return;
            } catch (ActivityNotFoundException ignored) {
            } catch (Throwable t) {
                android.util.Log.w("UA", "drive with waze: open " + uri, t);
            }
        }
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uris[1])));
        } catch (Throwable t) {
            android.util.Log.w("UA", "drive with waze: open fallback", t);
        }
    }
}
