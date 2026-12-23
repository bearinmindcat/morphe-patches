package org.ungoogled.patches.samsungkeyboard.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.samsungkeyboard.SamsungKeyboardConstants.COMPATIBILITY_SAMSUNG_KEYBOARD

private const val KEYBOARD_SERVICE = "Lcom/samsung/android/honeyboard/service/HoneyBoardService;"
private const val INSETS = "Landroid/inputmethodservice/InputMethodService\$Insets;"
private const val IME = "Landroid/inputmethodservice/InputMethodService;"
private const val TEXT_EDIT = "Lorg/ungoogled/samsungkeyboard/TextEdit;"

/**
 * Text edit panel (#310): restores the Left / Right / Go to start / Go to end / Select all controls the reporter
 * described as "previously on One UI 8" -- Samsung's own panel (layout, icons and strings) is gone from every build
 * this patches; see TextEdit.java for what survives of it in the dex, unreachable, and why this is an independent
 * rebuild rather than a revived toolbar bee. A small "Edit" button is docked where the toolbar sits (each time the
 * keyboard works out its window insets, same hook Frosted glass uses); tapping it opens the row of controls, which
 * act directly on the focused field's InputConnection.
 */
@Suppress("unused")
val textEditPanelPatch = bytecodePatch(
    name = "Text edit panel",
    description = "Adds a button that opens left/right/start/end/select-all text controls.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYBOARD)
    extendWith(SAMSUNG_KEYBOARD_EXTENSION)

    execute {
        val service = mutableClassDefBy(KEYBOARD_SERVICE)
        service.methods.firstOrNull {
            it.name == "onComputeInsets" && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(INSETS)
        }?.addInstructions(0, "invoke-static/range { p0 .. p1 }, $TEXT_EDIT->shown($IME$INSETS)V")
            ?: throw PatchException("the keyboard service's onComputeInsets was not found")
    }
}
