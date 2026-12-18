package org.ungoogled.samsunglauncher;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import java.lang.reflect.Method;

/**
 * The home screen's "Swipe down for notification panel" gesture (StatusBarTouchController, not decompiled by jadx)
 * forwards every touch of the gesture to the SystemUiProxy implementation's touch-forwarding override, which on One
 * UI follows the finger to reveal the real status bar. Off One UI no SystemUI ever calls onInitialize() to hand that
 * proxy a live target, so it stays the inert ISystemUiProxy$Default stub its constructor seeded it with forever: the
 * gesture is still detected and the touch still consumed, but nothing ever opens (issue #293). While that stub is
 * still the current target, this tracks the gesture's own down-to-up distance itself and opens the panel through
 * Android's public StatusBarManager instead.
 */
public final class StatusBar {
    private static final String STUB_CLASS = "com.android.systemui.shared.recents.ISystemUiProxy$Default";
    private static boolean stubClassLoaded;
    private static Class<?> stubClass;

    private static boolean armed;
    private static float startY;

    private StatusBar() {
    }

    private static Class<?> stubClass() {
        if (!stubClassLoaded) {
            stubClassLoaded = true;
            try {
                stubClass = Class.forName(STUB_CLASS, false, StatusBar.class.getClassLoader());
            } catch (ReflectiveOperationException | RuntimeException e) {
                stubClass = null;
            }
        }
        return stubClass;
    }

    /** [proxy] is the SystemUiProxy's current live target; [event] the touch it was just asked to forward to it. */
    public static void onTouch(Object proxy, MotionEvent event) {
        Class<?> stub = stubClass();
        if (stub == null || !stub.isInstance(proxy)) {
            // A real proxy answered (or the class itself is gone): leave the gesture to it, as on One UI.
            armed = false;
            return;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                armed = true;
                startY = event.getRawY();
                break;
            case MotionEvent.ACTION_UP:
                if (armed && event.getRawY() - startY > slop()) expand();
                armed = false;
                break;
            case MotionEvent.ACTION_MOVE:
                break;
            default:
                armed = false;
        }
    }

    /** A generous multiple of the touch slop, so a tap (or the apps-screen swipe-up) never opens the panel. */
    private static float slop() {
        Context c = App.context();
        int base = c == null ? 24 : ViewConfiguration.get(c).getScaledTouchSlop();
        return base * 3f;
    }

    private static void expand() {
        Context c = App.context();
        if (c == null) return;
        try {
            Object manager = c.getSystemService(Context.STATUS_BAR_SERVICE);
            if (manager == null) return;
            Method expand = manager.getClass().getMethod("expandNotificationsPanel");
            expand.setAccessible(true);
            expand.invoke(manager);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // No public fallback either: leave it alone, same as on a build that refuses both paths.
        }
    }
}
