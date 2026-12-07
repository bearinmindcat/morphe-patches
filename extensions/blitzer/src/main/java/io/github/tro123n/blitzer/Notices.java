package io.github.tro123n.blitzer;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Maps' notice "Route geht durch: Umweltzone Duisburg" (with "Beenden" and a "Weiter" that counts down) never shown:
 * the text comes from Google's route, so it is found where Maps puts it on the screen -- at each new layout of Maps'
 * window, before that frame is drawn -- and its sheet is made invisible and continued ("Weiter") at once. Setting
 * KEY_NO_LEZ. Main thread.
 */
final class Notices {
    private Notices() {}

    static final String KEY_NO_LEZ = "blitzer_no_lez_notice";
    static volatile boolean NO_LEZ = true;

    /** The words that end or go on, as the notice's buttons say them (German, English, French). */
    private static final String[] GO_ON = {"weiter", "continue", "continuer", "fortfahren", "resume"};

    private static WeakReference<View> installed = new WeakReference<>(null);
    /** Notices done, and when (uptime): the same view shown again later -- Maps keeps its views -- is done again. */
    private static final WeakHashMap<View, Long> DONE = new WeakHashMap<>();

    /** Whether [text] is the low emission zone notice ("Route geht durch: Umweltzone …", "Route goes through: … Low Emission Zone"). */
    static boolean lezNotice(CharSequence text) {
        if (text == null || text.length() < 8 || text.length() > 200) return false;
        String s = text.toString().toLowerCase(Locale.ROOT);
        // About the route (not a place named so in a list), and about such a zone.
        boolean route = s.contains("route") || s.contains("itinéraire");
        boolean zone = s.contains("umweltzone") || s.contains("low emission") || s.contains("low-emission") || s.contains("faibles émissions")
                || s.contains("emissions zone") || s.contains("clean air zone");
        return route && zone;
    }

    private static final ViewTreeObserver.OnGlobalLayoutListener LAID_OUT = () -> {
        if (!NO_LEZ) return;
        View root = installed.get();
        if (root == null) return;
        try {
            look(root, 0, new int[]{0});
        } catch (Throwable t) {
            BlitzerDe.log("notice: " + t);
        }
    };

    /** On Maps' screen [a]: looked for at each layout of its window. */
    static void install(Activity a) {
        try {
            View decor = a.getWindow().getDecorView();
            View old = installed.get();
            if (old == decor) return;
            if (old != null) old.getViewTreeObserver().removeOnGlobalLayoutListener(LAID_OUT);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(LAID_OUT);
            installed = new WeakReference<>(decor);
        } catch (Throwable t) {
            BlitzerDe.log("notice install: " + t);
        }
    }

    /** Walks Maps' window (at most 2500 views) for the notice's text. */
    private static void look(View v, int depth, int[] seen) {
        if (v == null || v.getVisibility() != View.VISIBLE || depth > 60 || ++seen[0] > 2500) return;
        if (v instanceof TextView) {
            if (lezNotice(((TextView) v).getText())) hide((TextView) v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) look(g.getChildAt(i), depth + 1, seen);
        }
    }

    /** The notice's sheet away before it is drawn, and its "Weiter" pressed: the navigation goes on as after the countdown. */
    private static void hide(TextView text) {
        long now = android.os.SystemClock.uptimeMillis();
        Long at = DONE.get(text);
        if (at != null && now - at < 3000) return;   // this one just now: its "Weiter" is on its way
        DONE.put(text, now);
        View root = installed.get();
        int screen = root != null ? root.getWidth() : 0;
        // The sheet: the nearest view round the text as wide as most of the screen with a background of its own.
        View sheet = text;
        for (View p = text; p.getParent() instanceof View; ) {
            p = (View) p.getParent();
            if (p == root) break;
            sheet = p;
            if (p.getBackground() != null && screen > 0 && p.getWidth() >= screen * 0.8f && containsButton(p)) break;
        }
        View go = findGoOn(sheet);
        if (go == null) return;   // not the notice with its buttons: left alone
        sheet.setAlpha(0f);
        sheet.setVisibility(View.INVISIBLE);
        go.performClick();
        // Maps closes it by "Weiter"; its sheet as it was a moment later (Maps may show other notices in it).
        final View shown = sheet;
        BlitzerDe.MAIN.postDelayed(() -> {
            shown.setVisibility(View.VISIBLE);
            shown.setAlpha(1f);
        }, 1500);
        Trace.event("notice: \"" + text.getText() + "\" hidden, continued");
        BlitzerDe.log("notice: low emission zone notice hidden and continued");
    }

    private static boolean containsButton(View v) {
        return findGoOn(v) != null;
    }

    /** The clickable view in [v] whose words say go on ("Weiter"). */
    private static View findGoOn(View v) {
        if (v == null) return null;
        if (v.isClickable() && says(v, GO_ON)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findGoOn(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Whether [v] or a text in it is one of [words] (or its content description is). */
    private static boolean says(View v, String[] words) {
        CharSequence d = v.getContentDescription();
        if (d != null && one(d, words)) return true;
        if (v instanceof TextView) return one(((TextView) v).getText(), words);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (says(g.getChildAt(i), words)) return true;
        }
        return false;
    }

    private static boolean one(CharSequence text, String[] words) {
        if (text == null) return false;
        String s = text.toString().trim().toLowerCase(Locale.ROOT);
        for (String w : words) if (s.equals(w)) return true;
        return false;
    }
}
