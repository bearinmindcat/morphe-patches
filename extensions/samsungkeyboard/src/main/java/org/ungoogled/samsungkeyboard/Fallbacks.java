package org.ungoogled.samsungkeyboard;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import java.lang.ref.WeakReference;

/**
 * One UI members the keyboard needs a real answer for off One UI, from Android's own equivalents: the user it runs
 * as, relative margins (its layouts), the key press vibration (a null effect would throw), app lists and the like.
 * Everything else a phone lacks answers "absent" (see OneUi). Only asked where the phone does not have the member.
 */
final class Fallbacks {
    static final Object NONE = new Object();

    /** Android's users each own a range of this many uids. */
    private static final int PER_USER_RANGE = 100000;

    private Fallbacks() {
    }

    private static int myUserId() {
        return Process.myUserHandle().hashCode();
    }

    /** The key press feel: Android's own keyboard click, which every phone tunes for itself. */
    private static VibrationEffect click() {
        return VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);
    }

    // semShowSoftInput: a settings page's keyboard preview, off One UI

    private static final String ANCHOR_TAG = "org.ungoogled.samsungkeyboard.ime_anchor";
    private static final int SHOW_RETRY_MS = 50;
    private static final int SHOW_RETRIES = 10;
    private static WeakReference<Activity> frontActivity = new WeakReference<>(null);
    private static boolean trackingActivity;

    /**
     * A view with nothing to show, only so Android has somewhere to show the keyboard for: the settings pages
     * that preview it (Size and transparency, font size, layout, theme) have no text field of their own.
     */
    private static final class ImeAnchor extends View {
        ImeAnchor(Context context) {
            super(context);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }

        @Override
        public boolean onCheckIsTextEditor() {
            return true;
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
            outAttrs.inputType = InputType.TYPE_NULL;
            outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
            return new BaseInputConnection(this, false);
        }
    }

    /**
     * Keeps track of the foreground Activity, lazily (only once a settings page asks to show the keyboard
     * without a field of its own): there is no other way to reach "the current screen" from here.
     */
    private static void trackActivity() {
        if (trackingActivity) return;
        trackingActivity = true;
        try {
            Application app = (Application) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app == null) return;
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityResumed(Activity a) {
                    frontActivity = new WeakReference<>(a);
                }

                @Override
                public void onActivityPaused(Activity a) {
                    if (frontActivity.get() == a) frontActivity = new WeakReference<>(null);
                }

                @Override
                public void onActivityCreated(Activity a, Bundle savedInstanceState) {
                }

                @Override
                public void onActivityStarted(Activity a) {
                }

                @Override
                public void onActivityStopped(Activity a) {
                }

                @Override
                public void onActivitySaveInstanceState(Activity a, Bundle outState) {
                }

                @Override
                public void onActivityDestroyed(Activity a) {
                }
            });
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Left untracked; the settings page's keyboard preview simply will not appear, as it did not before.
        }
    }

    /** Asks Android to show the keyboard for [anchor], retrying briefly: it only answers true once the anchor has
     *  actually become the focused, served view, which needs a layout pass it may not have had yet. */
    private static void retryShow(InputMethodManager imm, View anchor, int tries) {
        if (imm.showSoftInput(anchor, 0) || tries >= SHOW_RETRIES) return;
        anchor.postDelayed(() -> retryShow(imm, anchor, tries + 1), SHOW_RETRY_MS);
    }

    private static void showSoftInput(InputMethodManager imm) {
        trackActivity();
        Activity host = frontActivity.get();
        if (host == null) return;
        View root = host.findViewById(android.R.id.content);
        if (!(root instanceof ViewGroup)) return;
        ViewGroup content = (ViewGroup) root;
        View anchor = content.findViewWithTag(ANCHOR_TAG);
        if (anchor == null) {
            anchor = new ImeAnchor(host);
            anchor.setTag(ANCHOR_TAG);
            content.addView(anchor, new ViewGroup.LayoutParams(1, 1));
        }
        anchor.requestFocus();
        retryShow(imm, anchor, 0);
    }

    static Object call(Object receiver, String key, Object[] args) {
        int arrow = key.indexOf("->");
        String member = key.substring(arrow + 2);
        if (member.equals("semSetMarginsRelative(IIII)V") && receiver instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) receiver;
            p.setMarginStart((Integer) args[0]);
            p.topMargin = (Integer) args[1];
            p.setMarginEnd((Integer) args[2]);
            p.bottomMargin = (Integer) args[3];
            return null;
        }
        switch (key) {
            case "Landroid/os/UserHandle;->semGetMyUserId()I":
            case "Landroid/app/ActivityManager;->semGetCurrentUser()I":
                return myUserId();
            case "Landroid/os/UserHandle;->semGetUserId(I)I":
                return (Integer) args[0] / PER_USER_RANGE;
            case "Landroid/os/UserHandle;->semGetCallingUserId()I":
                return Binder.getCallingUid() / PER_USER_RANGE;
            case "Landroid/os/UserHandle;->semGetIdentifier()I":
                return receiver.hashCode();
            case "Landroid/os/VibrationEffect;->semCreateWaveform(IILandroid/os/VibrationEffect$SemMagnitudeType;)Landroid/os/VibrationEffect;":
            case "Landroid/os/VibrationEffect;->semCreateWaveform(II)Landroid/os/VibrationEffect;":
                return click();
            case "Landroid/view/HapticFeedbackConstants;->semGetVibrationIndex(I)I":
                return HapticFeedbackConstants.KEYBOARD_TAP;
            case "Landroid/os/Vibrator;->semGetSupportedVibrationType()I":
                // Key-press vibration is only offered when this is >= 2 (or, with a floating feature that is
                // always false here, == 1); off One UI the phone's own answer is simply whether it has a
                // vibrator at all, so a phone that does gets a type that clears the ">= 2" test.
                return ((Vibrator) receiver).hasVibrator() ? 2 : 0;
            case "Landroid/graphics/Typeface;->semIsDefaultFontStyle()Z":
                // The phone's own font is the keyboard's default; One UI's font styles do not exist here.
                return true;
            case "Landroid/content/pm/PackageManager;->semQueryIntentActivitiesAsUser(Landroid/content/Intent;II)Ljava/util/List;":
                return ((PackageManager) receiver).queryIntentActivities((Intent) args[0], (Integer) args[1]);
            case "Landroid/media/AudioManager;->semGetSituationVolume(II)F":
                return 1f;
            case "Landroid/media/AudioDeviceInfo;->semGetAddress()Ljava/lang/String;":
                return ((AudioDeviceInfo) receiver).getAddress();
            case "Landroid/view/accessibility/AccessibilityManager;->semIsScreenReaderEnabled()Z":
                return ((AccessibilityManager) receiver).isTouchExplorationEnabled();
            case "Landroid/view/inputmethod/InputMethodManager;->semShowSoftInput(ILandroid/os/ResultReceiver;)V":
                // One UI's way for a settings page with no text field of its own (Size and transparency, font
                // size, layout, theme) to ask for the keyboard anyway; off One UI the page gets an invisible
                // field to ask Android for it the ordinary way.
                showSoftInput((InputMethodManager) receiver);
                return null;
            case "Landroid/app/Activity;->semOverridePendingTransition(II)V":
                ((Activity) receiver).overridePendingTransition((Integer) args[0], (Integer) args[1]);
                return null;
            case "Landroid/content/Context;->semStartServiceAsUser(Landroid/content/Intent;Landroid/os/UserHandle;)Landroid/content/ComponentName;":
                return ((Context) receiver).startService((Intent) args[0]);
            case "Landroid/view/MotionEvent;->semObtain(JJII[Landroid/view/MotionEvent$PointerProperties;[Landroid/view/MotionEvent$PointerCoords;IIIFFIIII)Landroid/view/MotionEvent;":
                // (down, event, action, pointers, properties, coordinates, meta, buttons, display, x, y, device, edges,
                // source, flags); the caller places the event itself.
                return MotionEvent.obtain((Long) args[0], (Long) args[1], (Integer) args[2], (Integer) args[3],
                        (MotionEvent.PointerProperties[]) args[4], (MotionEvent.PointerCoords[]) args[5],
                        (Integer) args[6], (Integer) args[7], 1f, 1f, (Integer) args[11], (Integer) args[12],
                        (Integer) args[13], (Integer) args[14]);
        }
        return NONE;
    }

    /**
     * One UI's version numbers. Every phone this keyboard build runs on has One UI 5.0 or newer (Android 13 at least),
     * and below that it takes code paths Samsung never ships it with (no clipboard button, for one): off One UI it is
     * given One UI 5.0's numbers, the oldest it supports, for its own feature switches.
     */
    private static final int ONE_UI_5_PLATFORM = 140000;
    private static final int ONE_UI_5_SEM = 3301;

    /** The Android version the phone shipped with (Build.VERSION.DEVICE_INITIAL_SDK_INT, Android 12+). */
    private static int firstSdk() {
        try {
            return android.os.Build.VERSION.class.getField("DEVICE_INITIAL_SDK_INT").getInt(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return android.os.Build.VERSION.SDK_INT;
        }
    }

    static Object get(Object receiver, String key) {
        switch (key) {
            case "Landroid/os/Build$VERSION;->SEM_PLATFORM_INT:I":
                return ONE_UI_5_PLATFORM;
            case "Landroid/os/Build$VERSION;->SEM_INT:I":
                return ONE_UI_5_SEM;
            case "Landroid/os/Build$VERSION;->SEM_FIRST_SDK_INT:I":
                return firstSdk();
            case "Landroid/os/UserHandle;->SEM_ALL:Landroid/os/UserHandle;":
                // Its one use, a broadcast "to every user", goes to this user (as SystemAccess sends it on One UI).
                return Process.myUserHandle();
        }
        return NONE;
    }
}
