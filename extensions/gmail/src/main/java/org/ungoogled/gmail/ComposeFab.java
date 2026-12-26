package org.ungoogled.gmail;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

/**
 * "Hide Compose button" (issue #295). A Settings switch (off by default) that removes the
 * floating Compose button from the conversation list. Compose stays reachable through Gmail's
 * own static launcher shortcut (long-press the Gmail icon -&gt; Compose, declared in the app's
 * own shortcuts.xml as "manifest_compose_shortcut", entirely unrelated to this button).
 *
 * Called right where AbstractActivityController's onCreate(Bundle) assigns its Compose-FAB field
 * (both branches: a freshly inflated ViewStub, or an already-present view on a wider layout).
 * Removing the view from its parent -- rather than fighting whatever later code shows, hides or
 * animates it on scroll -- is the one intervention nothing afterwards can undo: a detached view
 * is never drawn, however many times something still calls setVisibility(VISIBLE) on it.
 */
public final class ComposeFab {
    private ComposeFab() {
    }

    private static final String PREFS = "UnifiedEmail";
    private static final String KEY = "ungoogled-hide-fab";

    public static void maybeHide(View view) {
        try {
            if (view == null) return;
            Context context = view.getContext();
            if (context == null) return;
            boolean hide = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean(KEY, false);
            if (!hide) return;
            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(view);
            } else {
                view.setVisibility(View.GONE);
            }
        } catch (Throwable t) {
            // A cosmetic toggle must never crash Gmail.
        }
    }
}
