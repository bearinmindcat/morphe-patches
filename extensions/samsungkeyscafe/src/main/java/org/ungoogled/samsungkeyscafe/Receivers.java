package org.ungoogled.samsungkeyscafe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

/**
 * Keys Cafe registers two receivers at run time without saying whether other apps may send to them (an installed
 * app targeting Android 13+ gets a SecurityException): the HoneyTea plugin's own setting-change notice
 * (action.keyscafe.honeytea.ACTION_SETTING_CHANGE, sent only by Keys Cafe's own code to its plugin copy loaded in
 * the keyboard's process -- the two now share a user id, so this is the keyboard's own app by Android's reckoning)
 * and the GTS cell provider's Sticker Center listener (a real other app's broadcast, but that provider needs
 * WRITE_SECURE_SETTINGS and never starts here). Marked not-exported by default, as Android required before
 * Android 13 for a receiver with no matching system broadcast; flags that say either are kept.
 */
public final class Receivers {
    private Receivers() {
    }

    public static Intent registerReceiver(Context context, BroadcastReceiver receiver, IntentFilter filter) {
        return context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
    }

    public static Intent registerReceiver(Context context, BroadcastReceiver receiver, IntentFilter filter, int flags) {
        return context.registerReceiver(receiver, filter, notExported(flags));
    }

    private static int notExported(int flags) {
        int either = Context.RECEIVER_EXPORTED | Context.RECEIVER_NOT_EXPORTED;
        return (flags & either) == 0 ? flags | Context.RECEIVER_NOT_EXPORTED : flags;
    }
}
