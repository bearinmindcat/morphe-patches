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
 * taps it exactly as a real tap would: AdapterView.performItemClick on that row, routing through Gmail's own
 * FolderListFragment click handler and from there through whatever mechanism Gmail already uses for a manual tap
 * (SAPI stable id for a real Gmail account, CombinedAccountsProvider for IMAP/POP3/Exchange-only) -- this code
 * never needs to know or build either of those itself. If the row never appears within the timeout, it gives up
 * silently: no hang, no crash, just a one-time no-op for that particular launch.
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
                CharSequence wanted = activity.getString(resId);
                if (wanted == null || wanted.length() == 0) return false;
                View decor = activity.getWindow().getDecorView();
                TextView row = findText(decor, wanted);
                if (row == null) return false;
                return clickListRow(row);
            } catch (Throwable t) {
                return false;
            }
        }

        private static TextView findText(View view, CharSequence wanted) {
            if (view instanceof TextView) {
                TextView tv = (TextView) view;
                if (wanted.equals(tv.getText())) return tv;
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

        /** Walks up from [row] to the ListView that owns it and simulates a real tap on the row. */
        private static boolean clickListRow(View row) {
            View v = row;
            ViewGroup parent = (v.getParent() instanceof ViewGroup) ? (ViewGroup) v.getParent() : null;
            while (parent != null) {
                if (parent instanceof AdapterView) {
                    AdapterView<?> list = (AdapterView<?>) parent;
                    int position = list.getPositionForView(row);
                    if (position == AdapterView.INVALID_POSITION) return false;
                    long id = list.getItemIdAtPosition(position);
                    return list.performItemClick(row, position, id);
                }
                v = parent;
                parent = (parent.getParent() instanceof ViewGroup) ? (ViewGroup) parent.getParent() : null;
            }
            return false;
        }
    }
}
