package org.ungoogled.samsungkeyboard.localai;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

/**
 * SBoard's "Local AI", Scan text: the keyboard's "Text scan" toolbar button (Samsung's, for Sogou's camera on Chinese
 * phones) is offered everywhere and opens ScanTextActivity, which reads a chosen picture with Samsung Gallery's Extract
 * text engine on the phone (not the AI model) and puts the text where the user was typing.
 */
public final class ScanText {
    private static final String TAG = "SBoardLocalAi";

    private ScanText() {
    }

    /**
     * Called as the keyboard's input method service starts: a toolbar order the user already saved (main and cover
     * screen) gets "Text scan" under "...", before the editor's marker, once. The keyboard reads it after this.
     */
    public static void keyboardCreated(Context context) {
        try {
            android.content.SharedPreferences prefs =
                    context.getSharedPreferences(context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor edit = null;
            for (String key : new String[] {"bee_user_set_main", "bee_user_set_sub"}) {
                String order = prefs.getString(key, null);
                if (order == null || order.isEmpty() || order.contains("\"id\":\"" + SCAN_BUTTON + "\"")) continue;
                int marker = order.indexOf("{\"id\":\"edit_toolbar\"");
                if (marker < 0) continue;
                if (edit == null) edit = prefs.edit();
                edit.putString(key, order.substring(0, marker) + "{\"id\":\"" + SCAN_BUTTON + "\",\"isNew\":false};" + order.substring(marker));
            }
            if (edit != null) edit.commit();
        } catch (RuntimeException e) {
            // Storage locked (before the first unlock): next time.
            Log.w(TAG, "saved toolbar orders left as they are", e);
        }
    }

    /** The toolbar's "Text scan" button. */
    private static final String SCAN_BUTTON = "ocr";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Where Scan text was started: its result goes back there only. */
    private static volatile String scanTarget;

    /** Whether [button] is the "Text scan" button: it is offered everywhere (not only in China) and needs no network. */
    public static boolean scanButton(String button) {
        if (SCAN_BUTTON.equals(button) && Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "Text scan button: " + caller());
        return SCAN_BUTTON.equals(button);
    }

    /**
     * A toolbar order (Samsung's preset or the user's saved one): "Text scan" is added under "..." (before the
     * editor's marker, after which buttons are only offered) when the order doesn't have it yet. Samsung puts it in
     * the order only on Chinese phones.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static java.util.List withScanButton(java.util.List order) {
        if (order == null) return null;
        try {
            int marker = -1;
            for (int i = 0; i < order.size(); i++) {
                String id = beeId(order.get(i));
                if (SCAN_BUTTON.equals(id)) return order;
                if ("edit_toolbar".equals(id) && marker < 0) marker = i;
            }
            if (marker < 0 || order.isEmpty()) return order;
            Class<?> tag = order.get(marker).getClass();
            order.add(marker, tag.getConstructor(String.class, boolean.class).newInstance(SCAN_BUTTON, false));
            if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "Text scan added to a toolbar order at " + marker + ": " + caller());
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "toolbar order left as it is", e);
        }
        return order;
    }

    private static String caller() {
        StackTraceElement[] stack = new Throwable().getStackTrace();
        StringBuilder b = new StringBuilder();
        for (int i = 2; i < Math.min(stack.length, 7); i++) b.append(stack[i].getClassName()).append('.').append(stack[i].getMethodName()).append(' ');
        return b.toString();
    }

    private static String beeId(Object tag) throws ReflectiveOperationException {
        return tag == null ? null : (String) tag.getClass().getMethod("getId").invoke(tag);
    }

    /** The button whose visibility rules "Text scan" follows: Samsung's text extraction (Smart select's) button. */
    public static String visibilityId(String button) {
        return SCAN_BUTTON.equals(button) ? "com.samsung.android.app.smartscan.knoxcapture_bee_id" : button;
    }

    /** The "Text scan" button was tapped: true when handled here (Scan text opens instead of Sogou's camera). */
    public static boolean scanText(String button) {
        if (!scanButton(button)) return false;
        InputMethodService service = LocalAi.keyboard();
        if (service == null) return true;
        EditorInfo editor = service.getCurrentInputEditorInfo();
        scanTarget = editor == null ? null : editor.packageName;
        Intent open = new Intent(service, ScanTextActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try {
            service.requestHideSelf(0);
            service.startActivity(open);
        } catch (ActivityNotFoundException e) {
            // A root (mount) install keeps the stock manifest, which has no Scan text screen.
            Toast.makeText(service, "Scan text isn't available on this install.", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    /**
     * Inserts Scan text's result once the app it was started from has its text field back (the field reconnects to the
     * keyboard when Scan text closes); given up after a few seconds.
     */
    static void insertWhenBack(String text) {
        String target = scanTarget;
        if (text == null || text.isEmpty() || target == null) return;
        long until = SystemClock.uptimeMillis() + 6_000;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                InputMethodService service = LocalAi.keyboard();
                EditorInfo editor = service == null ? null : service.getCurrentInputEditorInfo();
                InputConnection connection = service == null ? null : service.getCurrentInputConnection();
                if (editor != null && connection != null && target.equals(editor.packageName)
                        && !service.getPackageName().equals(editor.packageName)) {
                    connection.commitText(text, 1);
                    scanTarget = null;
                    return;
                }
                if (SystemClock.uptimeMillis() < until) MAIN.postDelayed(this, 150);
                else Log.w(TAG, "scan text: " + target + " did not get its text field back");
            }
        });
    }

}
