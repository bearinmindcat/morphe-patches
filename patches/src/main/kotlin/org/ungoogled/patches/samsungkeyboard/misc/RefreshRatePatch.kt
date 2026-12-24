package org.ungoogled.patches.samsungkeyboard.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.samsungkeyboard.SamsungKeyboardConstants.COMPATIBILITY_SAMSUNG_KEYBOARD

private const val KEYBOARD_SERVICE = "Lcom/samsung/android/honeyboard/service/HoneyBoardService;"
private const val INSETS = "Landroid/inputmethodservice/InputMethodService\$Insets;"
private const val IME = "Landroid/inputmethodservice/InputMethodService;"
private const val REFRESH_RATE = "Lorg/ungoogled/samsungkeyboard/RefreshRate;"

/**
 * 120 Hz (#279): the keyboard's window never asks for a refresh rate of its own (checked by
 * decompile: no Window.setPreferredDisplayModeId / LayoutParams.preferredRefreshRate /
 * Surface.setFrameRate anywhere outside the bundled S Pen SDK, a GIF encoder and a shader view,
 * none of them the IME window) -- so on a high-refresh-rate phone the keyboard can settle on a
 * slower mode than the screen's fastest, independent of whatever rate the app behind it runs at.
 * RefreshRate.shown asks for the fastest mode the window's own display offers instead, every time
 * the window's insets are computed (same hook Text edit panel / Frosted glass use).
 */
@Suppress("unused")
val refreshRatePatch = bytecodePatch(
    name = "120 Hz",
    description = "Asks the keyboard's window for your screen's fastest refresh rate. Uses more battery.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYBOARD)
    extendWith(SAMSUNG_KEYBOARD_EXTENSION)

    execute {
        val service = mutableClassDefBy(KEYBOARD_SERVICE)
        service.methods.firstOrNull {
            it.name == "onComputeInsets" && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(INSETS)
        }?.addInstructions(0, "invoke-static/range { p0 .. p0 }, $REFRESH_RATE->shown($IME)V")
            ?: throw PatchException("the keyboard service's onComputeInsets was not found")
    }
}
