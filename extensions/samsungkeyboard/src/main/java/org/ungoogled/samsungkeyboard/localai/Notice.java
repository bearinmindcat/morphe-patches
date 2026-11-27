package org.ungoogled.samsungkeyboard.localai;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * What the keyboard says when Local Model Host can't serve a request: a dialog on the keyboard (attached to its window,
 * as keyboards show their dialogs) with the one thing to do about it, or a toast when the keyboard isn't showing.
 */
final class Notice {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The same notice isn't repeated within this time (Translate asks again as you type). */
    private static final long QUIET_MS = 30_000L;
    private static String lastCode;
    private static long lastAt;
    private static AlertDialog showing;

    private Notice() {
    }

    static String message(String code) {
        switch (code) {
            case ModelHost.MISSING:
                return "Translating on the phone needs the Local Model Host app. It runs the AI model for SBoard and other apps.";
            case ModelHost.UNSUPPORTED:
                return "Local Model Host, which runs the AI model, needs a 64-bit ARM phone with Android 11 or later.";
            case ModelHost.UNTRUSTED:
                return "The installed Local Model Host isn't the official app, so nothing is sent to it.";
            case ModelHost.OFF:
                return "Local AI is off in Local Model Host. Turn it on, with text, there.";
            case ModelHost.NO_MODEL:
                return "Local Model Host has no model yet. Choose and download one there.";
            case ModelHost.LOADING:
                return "The model is still loading. Try again in a moment.";
            case ModelHost.MEMORY:
                return "Local Model Host paused the model: not enough free memory.";
            case ModelHost.ACCESS:
                return "Local Model Host doesn't allow SBoard. Allow it under App access there.";
            case ModelHost.UNAVAILABLE:
                return "Local Model Host isn't responding.";
            default:
                return "Local Model Host couldn't do this (" + code + ").";
        }
    }

    /** Shows the notice for [code] (once per code within QUIET_MS). Any thread. */
    static void show(Context context, String code) {
        MAIN.post(() -> {
            long now = SystemClock.elapsedRealtime();
            if (code.equals(lastCode) && now - lastAt < QUIET_MS) return;
            if (showing != null && showing.isShowing()) return;
            lastCode = code;
            lastAt = now;
            String action;
            Runnable run;
            switch (code) {
                case ModelHost.MISSING:
                case ModelHost.UNTRUSTED:
                    action = "Get Local Model Host";
                    run = () -> browse(context, ModelHost.RELEASES);
                    break;
                case ModelHost.UNSUPPORTED:
                case ModelHost.LOADING:
                    action = null;
                    run = null;
                    break;
                default:
                    action = "Open Local Model Host";
                    run = () -> ModelHost.open(context);
                    break;
            }
            InputMethodService keyboard = LocalAi.keyboard();
            IBinder token = token(keyboard);
            if (token == null || action == null) {
                Toast.makeText(context, message(code), Toast.LENGTH_LONG).show();
                return;
            }
            try {
                AlertDialog dialog = new AlertDialog.Builder(new ContextThemeWrapper(keyboard,
                        android.R.style.Theme_DeviceDefault_DayNight))
                        .setTitle("Local AI")
                        .setMessage(message(code))
                        .setPositiveButton(action, (d, w) -> {
                            keyboard.requestHideSelf(0);
                            run.run();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();
                Window window = dialog.getWindow();
                WindowManager.LayoutParams attributes = window.getAttributes();
                attributes.token = token;
                attributes.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
                window.setAttributes(attributes);
                window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                dialog.setOnDismissListener(d -> showing = null);
                showing = dialog;
                dialog.show();
            } catch (RuntimeException e) {
                showing = null;
                Toast.makeText(context, message(code), Toast.LENGTH_LONG).show();
            }
        });
    }

    /** The keyboard window's token while the keyboard is on screen, else null. */
    private static IBinder token(InputMethodService keyboard) {
        try {
            if (keyboard == null || !keyboard.isInputViewShown() || keyboard.getWindow() == null) return null;
            Window window = keyboard.getWindow().getWindow();
            return window == null ? null : window.getDecorView().getWindowToken();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static void browse(Context context, String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(context, url, Toast.LENGTH_LONG).show();
        }
    }
}
