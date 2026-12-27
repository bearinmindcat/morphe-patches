package org.ungoogled.gmail;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.TextView;

/**
 * "Open to All inboxes" (issue #295). Two earlier attempts both tried to redirect Gmail's own INITIAL folder load
 * (rewriting the folder URI/stable id loadInboxOrInitialFolder or the legacy FolderLoads.onCreateLoader were about
 * to load) -- both hung on a blank screen forever for an IMAP-only setup, because the substitute URI/id did not
 * behave the same way inside those specific loaders as it does everywhere else in the app (confirmed live both
 * times: a manual tap on the real drawer row always worked fine).
 *
 * This version never touches the initial load at all. Gmail opens exactly as it always does, on whatever folder
 * it would show anyway; once the main mail activity's first onResume after that cold start fires (its own hook,
 * MailActivity.onResume), and only if the switch is on, this code waits for the navigation drawer's "All inboxes"
 * row to exist -- populated asynchronously by Gmail itself, the same way every other folder row is -- and then
 * taps it exactly as a real tap would, routing through whatever mechanism Gmail already uses for a manual tap
 * (SAPI stable id for a real Gmail account, CombinedAccountsProvider for IMAP/POP3/Exchange-only) -- this code
 * never needs to know or build either of those itself. If the row never appears within the timeout, it gives up
 * silently: no hang, no crash, just a one-time no-op for that particular launch.
 *
 * Decompiled confirmation that the drawer itself is the same view for every account type: Gmail's navigation
 * drawer fragment (GmailDrawerFragment) extends the shared FolderListFragment (com.android.mail.ui.folder,
 * via its thin override "zlw"), which is android.widget.ListView-based regardless of whether the folder rows
 * came from a real Google/SAPI account, IMAP/POP3/Exchange, or the merged CombinedAccountsProvider -- there is
 * only one drawer-fragment class in the whole app (no RecyclerView/Compose variant exists in this build), and
 * the row's visible text is always set verbatim from the folder's "name" column (FolderItemView.c.setText),
 * which for the synthetic All-inboxes folder is always literally the string resource this class already looks
 * up -- so the click mechanism below does not need to special-case SAPI vs IMAP, and a second, more general
 * fallback is kept only for a future/variant layout this decompile did not see (e.g. a row that is not a direct
 * AdapterView child).
 *
 * Decompiled root cause most likely behind "does nothing" reports: the All-inboxes virtual folder is gated by
 * Gmail's own EmailProvider.uiVirtualMailboxes(), which only adds it when the TOTAL configured account/inbox
 * count across every type (Google, IMAP, POP3, Exchange) is more than one (the exact check reads a live set's
 * size() and skips the synthetic folder entirely when it is <= 1); this is unconditional on account type -- the
 * same gate also explicitly handles a real Google/SAPI account (looked up as a GmailAndroidAccount) on the same
 * code path used for IMAP/POP3/Exchange. With a single configured inbox, the row this code waits for never
 * exists anywhere in the drawer, by Gmail's own design, and no view-tree trick changes that -- this is the most
 * likely explanation for a report that the switch "does nothing," not a different drawer implementation.
 */
public final class AllInboxes {
    private AllInboxes() {
    }

    private static final String PREFS = "UnifiedEmail";
    private static final String KEY = "ungoogled-open-all-inboxes";

    private static final String ACTION_MAIN = "android.intent.action.MAIN";
    private static final String EXTRA_FOLDER_URI = "folderUri";
    private static final String EXTRA_FOLDER = "folder";
    private static final String EXTRA_ARMED = "ungoogled-all-inboxes-armed";

    /**
     * Gmail's own string resource for the drawer's merged-folder row ("All inboxes") -- a source-level resource
     * name, not obfuscated (confirmed in this build's compiled resource table: id 0x7f152847, value "All inboxes").
     */
    private static final String ALL_INBOXES_STRING_RES = "mailbox_name_combined_inbox";

    private static final long POLL_INTERVAL_MS = 300L;
    private static final int POLL_ATTEMPTS = 20; // ~6s total, generous for a cold-start loader round trip

    private static volatile boolean pending;

    /** Called at the very start of handleIntent, before Gmail looks at the intent at all. */
    public static void maybeArmAllInboxes(Intent intent, Context context) {
        if (intent == null || context == null) return;
        if (!ACTION_MAIN.equals(intent.getAction())) return;
        // Already pointed at a specific folder (a notification, a widget, a shortcut) -- leave it alone.
        if (intent.hasExtra(EXTRA_FOLDER_URI) || intent.hasExtra(EXTRA_FOLDER)) return;
        // Only the first plain launch per Intent object arms the flag (handleIntent can run more than once
        // for the same Intent, e.g. a second onCreate after a configuration change).
        if (intent.getBooleanExtra(EXTRA_ARMED, false)) return;
        try {
            boolean on = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean(KEY, false);
            if (!on) return;
        } catch (Throwable t) {
            return;
        }
        intent.putExtra(EXTRA_ARMED, true);
        pending = true;
    }

    /**
     * Called from the main mail activity's own onResume, right after its super.onResume(). Consumes the one-shot
     * flag armed above (at most once per cold start) and, if it was set, starts a short bounded poll for the
     * drawer's "All inboxes" row. Safe to call on every resume: a no-op once the flag has been consumed, and a
     * no-op if it was never armed (switch off, or this was not a plain launch).
     */
    public static void maybeAutoOpenAllInboxes(Activity activity) {
        if (!pending || activity == null) return;
        pending = false;
        new Handler(Looper.getMainLooper()).post(new Poll(activity, POLL_ATTEMPTS));
    }

    private static final class Poll implements Runnable {
        private final Activity activity;
        private int attemptsLeft;

        Poll(Activity activity, int attemptsLeft) {
            this.activity = activity;
            this.attemptsLeft = attemptsLeft;
        }

        @Override
        public void run() {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (tap()) return;
            attemptsLeft--;
            if (attemptsLeft <= 0) return;
            new Handler(Looper.getMainLooper()).postDelayed(this, POLL_INTERVAL_MS);
        }

        private boolean tap() {
            try {
                int resId = activity.getResources().getIdentifier(ALL_INBOXES_STRING_RES, "string", activity.getPackageName());
                if (resId == 0) return false;
                String wanted = activity.getString(resId);
                if (wanted == null) return false;
                wanted = wanted.trim();
                if (wanted.length() == 0) return false;
                View decor = activity.getWindow().getDecorView();
                TextView row = findText(decor, wanted);
                if (row == null) return false;
                return clickListRow(row);
            } catch (Throwable t) {
                return false;
            }
        }

        /**
         * Walks the whole view tree looking for a TextView whose text matches [wanted] (trimmed, so an extra
         * leading/trailing space from a theme or a locale does not break the match). Plain recursion over
         * ViewGroup children, not an AdapterView-specific walk, so this already covers a RecyclerView row
         * (RecyclerView is itself a ViewGroup, and so is every ViewHolder's itemView) exactly the same as a
         * ListView row -- no special case needed for either.
         */
        private static TextView findText(View view, String wanted) {
            if (view instanceof TextView) {
                TextView tv = (TextView) view;
                CharSequence text = tv.getText();
                if (text != null && wanted.equals(text.toString().trim())) return tv;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                int count = group.getChildCount();
                for (int i = 0; i < count; i++) {
                    TextView found = findText(group.getChildAt(i), wanted);
                    if (found != null) return found;
                }
            }
            return null;
        }

        /**
         * Simulates a real tap on [row]. Two strategies, tried in order:
         *
         * 1. Walk up to the nearest AdapterView ancestor (ListView, GridView, ...) and use
         *    AdapterView.performItemClick -- the verified mechanism for Gmail's current drawer
         *    (GmailDrawerFragment / FolderListFragment, ListView-based for every account type, confirmed by
         *    decompile -- see the class comment above). This routes through the fragment's own item-click
         *    handling exactly as a touch would.
         * 2. If no AdapterView ancestor exists -- a RecyclerView row, or any other container Gmail might use
         *    in a build this project has not seen -- walk up from the row instead looking for the nearest
         *    ancestor (including the row itself) that is clickable, and call View.performClick() on it. This
         *    fires whatever OnClickListener Gmail itself attached, the same way a touch would, without this
         *    code needing to know what that listener does.
         *
         * Returns false (never throws) if neither strategy finds anything to click.
         */
        private static boolean clickListRow(View row) {
            View v = row;
            ViewGroup parent = (v.getParent() instanceof ViewGroup) ? (ViewGroup) v.getParent() : null;
            while (parent != null) {
                if (parent instanceof AdapterView) {
                    AdapterView<?> list = (AdapterView<?>) parent;
                    int position = list.getPositionForView(row);
                    if (position != AdapterView.INVALID_POSITION) {
                        long id = list.getItemIdAtPosition(position);
                        if (list.performItemClick(row, position, id)) return true;
                    }
                    break;
                }
                v = parent;
                parent = (parent.getParent() instanceof ViewGroup) ? (ViewGroup) parent.getParent() : null;
            }

            v = row;
            while (v != null) {
                if (v.isClickable() && v.isEnabled()) {
                    if (v.performClick()) return true;
                }
                v = (v.getParent() instanceof View) ? (View) v.getParent() : null;
            }
            return false;
        }
    }
}
