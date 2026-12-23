package org.ungoogled.samsungkeyboard;

import android.app.Dialog;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ToggleButton;

import java.lang.ref.WeakReference;

/**
 * Text edit panel (#310): a button, docked where the toolbar sits, that opens a row of Left / Right / Start / End /
 * Select all controls -- the mix the reporter described as "previously on One UI 8".
 *
 * Samsung's own "Text edit" panel is gone from every build this patches: its layout
 * ({@code text_editing_layout[.xml/_land/_tablet/_tablet_floating]}), its {@code ic_textedit_*} icons and every
 * {@code accessibility_description_text_edit_panel_*} / {@code text_edit_panel_popup_selectall} string are present in
 * the 5.7.00.49 line and absent from every build this patches targets (nothing left in {@code res/} under any of
 * those names). What survives in the dex, unreachable: the toolbar's "text_editing" bee type (id -139) is declared in
 * the keyboard's own toolbar-item enum but never added to any list -- its backing literal string appears exactly once
 * in the whole dex, the enum's own declaration; the per-key action dispatcher the panel's buttons called into is still
 * there too, tagged "[TEP]" in the keyboard's logs (Text Edit Panel), correctly implementing Left/Right/Up/Down (ids
 * -1001/-1002/-1005/-1006), Go to start/end (-354/-355, KEYCODE_MOVE_HOME/END + META_CTRL_ON) and Select
 * all/Copy/Cut/Paste (-350.. -353, performContextMenuAction) -- and the per-key icon lookup for those same ids still
 * resolves real drawables in some builds. None of that is reachable: there is no live object left to add to the
 * toolbar's bee list (unlike, say, the "ocr" bee Scan text reuses), and the toolbar's own 45-method bee interface and
 * its Builder-constructed BeeInfo differ enough between the two build families that cloning a real bee class into
 * every target reliably was not the safer way to spend this patch's risk budget.
 *
 * So this is an independent rebuild against the stable, public {@link InputConnection}/{@link KeyEvent} API (same
 * key codes and meta flags Samsung's own dispatcher used), reachable from a small button rather than a native 6th
 * toolbar icon -- one implementation, no per-build class names, works unmodified on every target.
 */
public final class TextEdit {
    private static final String TAG = "SBoardTextEdit";
    private static final int SOFT_KEYBOARD_FLAGS = KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE;

    private static WeakReference<View> decorView = new WeakReference<>(null);
    private static Button toggle;
    private static LinearLayout panel;
    private static ToggleButton selectButton;
    private static boolean open;

    private TextEdit() {
    }

    /** As the keyboard works out its insets (its window is shown or changed): make sure the button sits right. */
    public static void shown(InputMethodService service, InputMethodService.Insets insets) {
        try {
            Dialog dialog = service.getWindow();
            Window window = dialog == null ? null : dialog.getWindow();
            View decor = window == null ? null : window.peekDecorView();
            if (!(decor instanceof ViewGroup)) return;
            ViewGroup root = (ViewGroup) decor;
            if (decorView.get() != decor) {
                // A new window: our old views (if any) belong to the previous one.
                decorView = new WeakReference<>(decor);
                toggle = null;
                panel = null;
                open = false;
            }
            float density = service.getResources().getDisplayMetrics().density;
            int top = Math.max(0, insets.contentTopInsets);
            if (toggle == null) {
                toggle = makeToggle(service);
                int size = Math.round(36 * density);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
                lp.gravity = Gravity.TOP | Gravity.END;
                lp.rightMargin = Math.round(6 * density);
                lp.topMargin = top;
                root.addView(toggle, lp);
                toggle.setOnClickListener(v -> toggle(service));
            } else {
                setTop(toggle, top);
            }
            if (panel != null) setTop(panel, top);
        } catch (Throwable t) {
            Log.w(TAG, "shown", t);
        }
    }

    private static void setTop(View v, int top) {
        ViewGroup.LayoutParams raw = v.getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        if (lp.topMargin != top) {
            lp.topMargin = top;
            v.setLayoutParams(lp);
        }
    }

    private static Button makeToggle(InputMethodService service) {
        Button b = new Button(service);
        b.setText("Edit");
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0x99202020);
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private static void toggle(InputMethodService service) {
        if (panel == null) {
            panel = makePanel(service);
            View decor = decorView.get();
            if (!(decor instanceof ViewGroup)) return;
            int height = Math.round(44 * service.getResources().getDisplayMetrics().density);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.topMargin = ((FrameLayout.LayoutParams) toggle.getLayoutParams()).topMargin;
            ((ViewGroup) decor).addView(panel, lp);
        }
        open = !open;
        panel.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    private static LinearLayout makePanel(InputMethodService service) {
        LinearLayout row = new LinearLayout(service);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(0xF0202020);
        row.setGravity(Gravity.CENTER_VERTICAL);
        selectButton = new ToggleButton(service);
        selectButton.setTextOn("Select: on");
        selectButton.setTextOff("Select");
        selectButton.setChecked(false); // force the label to sync now, not just on the first tap (shows "OFF" otherwise)
        selectButton.setAllCaps(false);
        selectButton.setTextColor(Color.WHITE);
        selectButton.setTextSize(11);
        row.addView(selectButton, weighted(1.3f));
        addButton(row, service, "<", v -> move(service, KeyEvent.KEYCODE_DPAD_LEFT, 0));
        addButton(row, service, ">", v -> move(service, KeyEvent.KEYCODE_DPAD_RIGHT, 0));
        addButton(row, service, "Start", v -> move(service, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.META_CTRL_ON));
        addButton(row, service, "End", v -> move(service, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON));
        addButton(row, service, "Select all", v -> action(service, android.R.id.selectAll));
        addButton(row, service, "X", v -> toggle(service));
        return row;
    }

    private static LinearLayout.LayoutParams weighted(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
    }

    private static void addButton(LinearLayout row, InputMethodService service, String label, View.OnClickListener l) {
        Button b = new Button(service);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0x00000000);
        b.setOnClickListener(l);
        row.addView(b, weighted(1f));
    }

    private static boolean selecting() {
        return selectButton != null && selectButton.isChecked();
    }

    /** Left/Right/Start/End: shift is added only when "Select" is on, exactly as Samsung's own panel did it. */
    private static void move(InputMethodService service, int keyCode, int baseMeta) {
        int meta = baseMeta | (selecting() ? KeyEvent.META_SHIFT_ON : 0);
        sendKey(service, keyCode, meta);
    }

    private static void action(InputMethodService service, int id) {
        InputConnection ic = service.getCurrentInputConnection();
        if (ic != null) ic.performContextMenuAction(id);
    }

    private static void sendKey(InputMethodService service, int keyCode, int metaState) {
        InputConnection ic = service.getCurrentInputConnection();
        if (ic == null) return;
        long t = SystemClock.uptimeMillis();
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0, metaState, 0, 0, SOFT_KEYBOARD_FLAGS));
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0, metaState, 0, 0, SOFT_KEYBOARD_FLAGS));
    }
}
