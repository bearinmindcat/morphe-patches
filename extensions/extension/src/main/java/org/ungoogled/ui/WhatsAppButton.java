package org.ungoogled.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A WhatsApp action next to Call on a business's place sheet (issue #300): opens a chat with the
 * place's phone number through WhatsApp or WhatsApp Business, shown only when one of the two is
 * installed. Call's button and its row are plain views, not part of the place sheet's
 * server-driven (Elements) action list, so a new one is added the same way the nav zoom tiles and
 * the media panel's own controls are (issues #40, #136): found in the view tree once Maps has
 * drawn it, not built into Maps' own action list. Nothing here changes what Maps itself sends.
 */
public final class WhatsAppButton {
    private static final String[] PACKAGES = {"com.whatsapp", "com.whatsapp.w4b"};
    private static final Object MARKER = new Object();

    private static volatile WeakReference<Activity> current = new WeakReference<>(null);
    private static String callLabel;
    // Which (decor, business) pair has already had its sibling added: the Call action is rebuilt
    // more than once per place sheet (an ETA refresh, a data update, ...), each one its own
    // independent bind() and insertWhenReady() retry loop, so a view-tree marker alone -- checked
    // fresh by each loop against whatever it last read -- let more than one of them win the race
    // and add a second (third, ...) button once the row had settled from its own rebuilds.
    private static WeakReference<View> handledDecor = new WeakReference<>(null);
    private static String handledIdentity;

    private WhatsAppButton() {}

    /**
     * Called by the patch with every Activity of the app, from inside its own attachBaseContext
     * (the same hook activityContextHookPatch uses for wrap()) -- synchronous with the Activity's
     * own construction, so it is current well before the Call action (and so bind(), below) is
     * ever built. An Application-level ActivityLifecycleCallbacks was tried first and dropped: it
     * depends on registering before the Activity's own lifecycle starts, and the reflection used
     * to find the Application early in process start does not reliably answer that early.
     */
    public static void trackActivity(Object activity) {
        if (activity instanceof Activity) current = new WeakReference<>((Activity) activity);
    }

    /**
     * Called by the patch with the place's phone number, raw as Maps reads it for the Call
     * action, every time that action is built (a place sheet opening or changing place).
     */
    public static void bind(String phone) {
        try {
            if (!Shapes.WHATSAPP_BUTTON || phone == null || phone.trim().isEmpty()) return;
            Activity a = current.get();
            if (a == null || a.isFinishing()) return;
            String number = waNumber(a, phone);
            String pkg = installedPackage(a);
            if (number == null || pkg == null) return;
            if (a.getWindow() == null) return;
            View decor = a.getWindow().getDecorView();
            if (Res.string_CALL == 0) return;
            if (callLabel == null) callLabel = a.getString(Res.string_CALL);
            String label = callLabel;
            // bind() runs while the Call action's data is being built, which is ahead of the row's own
            // views being inflated: one post() is not reliably late enough, so try again a few times.
            insertWhenReady(decor, a, number, pkg, label, 10);
        } catch (Throwable t) {
            android.util.Log.w("UA", "whatsapp button", t);
        }
    }

    /** The place's phone number as a wa.me path: digits only, with the country code. */
    private static String waNumber(Context c, String raw) {
        try {
            String iso = countryIso(c);
            String e164 = PhoneNumberUtils.formatNumberToE164(raw, iso);
            String digits = (e164 != null ? e164 : raw).replaceAll("[^0-9]", "");
            return digits.isEmpty() ? null : digits;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String countryIso(Context c) {
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            String iso = tm == null ? null : tm.getNetworkCountryIso();
            if (iso == null || iso.isEmpty()) iso = tm == null ? null : tm.getSimCountryIso();
            if (iso == null || iso.isEmpty()) iso = Locale.getDefault().getCountry();
            return iso == null ? "" : iso.toUpperCase(Locale.ROOT);
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * WhatsApp, else WhatsApp Business, else null -- null whenever neither is visible to this
     * app: not installed, or (a root mount install keeping stock Maps' manifest) not named in a
     * {@code <queries>} the running manifest actually has. Never claims an app is missing from a
     * real check failing for some other reason.
     */
    private static String installedPackage(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String pkg : PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0);
                return pkg;
            } catch (PackageManager.NameNotFoundException ignored) {
            } catch (Throwable t) {
                android.util.Log.w("UA", "whatsapp button: checking " + pkg, t);
            }
        }
        return null;
    }

    /**
     * bind() runs as the Call action's data is built, ahead of that row's own views being
     * inflated, so the first look (and often the next few) finds nothing yet: retried a handful of
     * times, a short step apart, then given up on.
     */
    private static void insertWhenReady(View decor, Activity a, String number, String pkg, String label, int attemptsLeft) {
        decor.postDelayed(() -> {
            if (insert(decor, a, number, pkg, label) || attemptsLeft <= 1) return;
            insertWhenReady(decor, a, number, pkg, label, attemptsLeft - 1);
        }, 150);
    }

    /**
     * Every button row showing Call for the SAME business (the place sheet's own header row and,
     * once scrolled, its sticky copy) gets its own sibling. The search results list shows a Call
     * button per business too, built from this same action class: with more than one on screen --
     * each a different business, each its own content description -- which one this call's number
     * belongs to cannot be told apart by text alone, so nothing is added rather than risking the
     * wrong number on the wrong row. Returns whether the row was found at all (whether or not a
     * sibling was added for it), so the caller knows whether to try again later.
     */
    private static boolean insert(View decor, Activity a, String number, String pkg, String label) {
        try {
            List<TextView> found = new ArrayList<>();
            findByText(decor, label, found);
            List<TextView> calls = new ArrayList<>();
            for (TextView call : found) {
                if (call.isShown() && call.getWindowVisibility() == View.VISIBLE) calls.add(call);
            }
            if (calls.isEmpty()) return false;
            String identity = null;
            for (TextView call : calls) {
                View clickable = labeledAncestor(call);
                CharSequence desc = clickable == null ? null : accessibleDescription(clickable);
                if (desc == null) return false;   // row found but not fully bound yet
                if (identity == null) identity = desc.toString();
                else if (!identity.equals(desc.toString())) return true;   // more than one business on screen: stop, add nothing
            }
            if (decor == handledDecor.get() && identity.equals(handledIdentity)) return true;   // another bind() already added it
            handledDecor = new WeakReference<>(decor);
            handledIdentity = identity;
            Drawable fallbackIcon = null;
            try {
                fallbackIcon = a.getDrawable(android.R.drawable.sym_action_chat);
            } catch (Throwable ignored) {}
            for (TextView call : calls) {
                if (labeledAncestor(call) == null) continue;
                PlaceActionButtons.add(
                        a, call, PlaceActionButtons.WHATSAPP_TAG, "WhatsApp", "Message on WhatsApp",
                        fallbackIcon, v -> open(a, number, pkg));
                break;
            }
            return true;
        } catch (Throwable t) {
            android.util.Log.w("UA", "whatsapp button: insert", t);
            return true;
        }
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

    /**
     * A view's accessibility description, however it answers it: a plain {@code
     * setContentDescription()} if it has one, else what {@code onInitializeAccessibilityNodeInfo()}
     * reports -- the same thing a screen reader or {@code uiautomator} sees, which for Maps' own
     * Call button (a custom view that computes its a11y label, "Call <business>, <address>",
     * rather than storing it as a plain property) is the only way to read it at all.
     */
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

    /**
     * The nearest ancestor with an accessibility description: the actual Call button, found the
     * way accessibility services (and so Maps' own a11y label) see it, not by counting view-tree
     * hops -- which missed it: the real view tree has a plain wrapper (no description of its own)
     * between the label and the button accessibility reports it as.
     */
    private static View labeledAncestor(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (accessibleDescription((View) p) != null) return (View) p;
        }
        return null;
    }

    /**
     * The nearest ancestor whose class name says RecyclerView: the action row itself (its
     * accessibility-reported "LinearLayout"/"CompoundButton" classes, like the wrapper
     * labeledAncestor sees through, are not its real ones). A RecyclerView manages its own
     * children through its adapter -- addView() on it directly corrupts its layout manager
     * (a NullPointerException deep in its own measure pass, not a safe failure) -- so the sibling
     * goes outside it, in its own parent, instead of inside it next to the Call button's slot.
     */
    private static View recyclerAncestor(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (((View) p).getClass().getName().contains("RecyclerView")) return (View) p;
        }
        return null;
    }

    /**
     * A new row under the action button row, in the plain (non-RecyclerView) vertical layout the
     * row itself sits in -- so it flows below the row instead of overlapping it, with no gravity
     * or position math needed.
     */
    private static void addSibling(Activity a, TextView label, String number, String pkg) {
        View recycler = recyclerAncestor(label);
        if (recycler == null) return;
        ViewParent wrapperParent = recycler.getParent();
        if (!(wrapperParent instanceof View)) return;
        View wrapper = (View) wrapperParent;
        ViewParent stackParent = wrapper.getParent();
        if (!(stackParent instanceof ViewGroup)) return;
        ViewGroup stack = (ViewGroup) stackParent;
        int index = stack.indexOfChild(wrapper);
        if (index < 0) return;
        View next = index + 1 < stack.getChildCount() ? stack.getChildAt(index + 1) : null;
        if (next != null && next.getTag() == MARKER) return;   // already added below this row

        TextView text = new TextView(a);
        text.setText("WhatsApp");
        text.setContentDescription("Message on WhatsApp");
        text.setSingleLine(true);
        text.setGravity(android.view.Gravity.CENTER_VERTICAL);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
        text.setTypeface(label.getTypeface());
        text.setTextColor(label.getCurrentTextColor());
        int pad = label.getPaddingLeft();
        text.setPadding(pad, pad / 2, pad, pad / 2);
        Drawable background = label.getBackground();
        View clickable = labeledAncestor(label);
        if (clickable != null && clickable.getBackground() != null) background = clickable.getBackground();
        if (background != null) {
            Drawable.ConstantState state = background.getConstantState();
            text.setBackground(state != null ? state.newDrawable(a.getResources()) : null);
        }
        text.setClickable(true);
        text.setFocusable(true);
        text.setTag(MARKER);
        text.setOnClickListener(v -> open(a, number, pkg));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(wrapper.getPaddingLeft(), 0, wrapper.getPaddingRight(), wrapper.getPaddingBottom());
        row.addView(text, new LinearLayout.LayoutParams(-2, -2));
        stack.addView(row, index + 1, new ViewGroup.LayoutParams(-1, -2));
    }

    private static void open(Activity a, String number, String pkg) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + number));
            intent.setPackage(pkg);
            a.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + number)));
            } catch (Throwable ignored) {}
        } catch (Throwable t) {
            android.util.Log.w("UA", "whatsapp button: open", t);
        }
    }
}
