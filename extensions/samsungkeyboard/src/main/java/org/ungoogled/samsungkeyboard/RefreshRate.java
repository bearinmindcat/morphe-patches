package org.ungoogled.samsungkeyboard;

import android.app.Dialog;
import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/**
 * 120 Hz (#279): nowhere in the keyboard's own code does it ask for a refresh rate -- no
 * {@code Window.setPreferredDisplayModeId}, no {@code LayoutParams.preferredRefreshRate}, no
 * {@code Surface.setFrameRate} anywhere in the dex (checked by decompile, not by name: the only
 * hits for those APIs are the bundled S Pen SDK's handwriting-latency tuning, a GIF encoder and
 * a shader view, none of them the IME window). So the keyboard's window carries no refresh-rate
 * vote of its own, and the system is free to settle it on whatever mode it likes -- the reported
 * 60 Hz lag on a 120 Hz phone, independent of whatever rate the app behind the keyboard runs at.
 *
 * Asks for the window's own display's fastest mode instead, every time the window's insets are
 * computed (same hook Text edit panel / Frosted glass use): a foldable's keyboard can show on
 * either screen, each with its own fastest mode, and the window itself is recreated across
 * split/floating and rotation, so this re-asks rather than asking once at creation.
 */
public final class RefreshRate {
    private static final String TAG = "SBoardRefreshRate";
    private static WeakReference<Window> last = new WeakReference<>(null);

    private RefreshRate() {
    }

    public static void shown(InputMethodService service) {
        try {
            Dialog dialog = service.getWindow();
            Window window = dialog == null ? null : dialog.getWindow();
            if (window == null) return;
            WindowManager wm = window.getWindowManager();
            Display display = wm == null ? null : wm.getDefaultDisplay();
            if (display == null) return;
            float max = 0f;
            for (Display.Mode m : display.getSupportedModes()) max = Math.max(max, m.getRefreshRate());
            if (max <= 0f) return;
            WindowManager.LayoutParams attributes = window.getAttributes();
            if (window == last.get() && attributes.preferredRefreshRate == max) return;
            attributes.preferredRefreshRate = max;
            window.setAttributes(attributes);
            last = new WeakReference<>(window);
        } catch (Throwable t) {
            Log.w(TAG, "shown", t);
        }
    }
}
