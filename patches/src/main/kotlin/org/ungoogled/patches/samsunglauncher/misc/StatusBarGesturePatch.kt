package org.ungoogled.patches.samsunglauncher.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val EXT = "Lorg/ungoogled/samsunglauncher"
private const val SYSTEM_UI_PROXY = "Lcom/android/systemui/shared/recents/ISystemUiProxy;"
private const val HONEY_SYSTEM_UI_PROXY = "Lcom/honeyspace/sdk/systemui/SystemUiProxy;"
private const val MOTION_EVENT = "Landroid/view/MotionEvent;"

/**
 * The home screen's "Swipe down for notification panel" gesture (StatusBarTouchController, not decompiled by jadx --
 * "Method dump skipped") forwards every touch of the gesture to the one place every build funnels it through: the
 * SystemUiProxy implementation's touch-forwarding override. 18.0.07.59 and 16.0.09.35 name it onStatusBarTouchEvent;
 * 15.1.03.75 names it onStatusBarMotionEvent -- found by shape (implements both proxy interfaces; the one method
 * taking a single MotionEvent whose body is wrapped in a try/catch, which excludes the no-op onStatusBarTrackpadEvent
 * sharing the same descriptor), not by either name. On One UI that live target follows the finger to reveal the real
 * status bar; off One UI no SystemUI ever calls onInitialize() to hand it one, so the field stays the inert
 * ISystemUiProxy$Default stub the constructor seeded it with (see EnableNonOneUiPatch) forever -- the gesture is
 * still detected and the touch still consumed, but nothing ever opens (issue #293). The patch reuses the register the
 * method already loads that field into (its first instruction) to also hand the touch to StatusBar, which opens the
 * panel itself through Android's public path while that field is still the stub.
 */
internal val statusBarGesturePatch = bytecodePatch(
    description = "Opens the notification panel from the home screen swipe gesture off One UI.",
) {
    extendWith(SAMSUNG_LAUNCHER_EXTENSION)

    execute {
        val proxy = mutableClassDefByOrNull { classDef ->
            classDef.interfaces.contains(SYSTEM_UI_PROXY) && classDef.interfaces.contains(HONEY_SYSTEM_UI_PROXY)
        } ?: throw PatchException("SystemUiProxy implementation not found")
        val touch = proxy.methods.firstOrNull { m ->
            m.returnType == "V" && m.parameterTypes.map { it.toString() } == listOf(MOTION_EVENT) &&
                m.implementation?.tryBlocks?.isNotEmpty() == true
        } ?: throw PatchException("SystemUiProxy's touch-forwarding method not found")
        val first = touch.implementation!!.instructions.first()
        if (first.opcode != Opcode.IGET_OBJECT) {
            throw PatchException("SystemUiProxy's touch-forwarding method does not start with a field read")
        }
        val target = (first as TwoRegisterInstruction).registerA
        touch.addInstructions(1, "invoke-static { v$target, p1 }, $EXT/StatusBar;->onTouch(Ljava/lang/Object;$MOTION_EVENT)V")
    }
}
