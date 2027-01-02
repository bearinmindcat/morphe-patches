package org.ungoogled.patches.samsungmyfiles.misc

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.samsungmyfiles.SamsungMyFilesConstants.COMPATIBILITY_SAMSUNG_MY_FILES

private const val RENAME_SUGGESTIONS_EXTENSION = "extensions/samsungmyfiles.mpe"
private const val RENAME_SUGGESTIONS = "Lorg/ungoogled/samsungmyfiles/RenameSuggestions;"

/**
 * F6.w's event handler is the only caller of DialogManager.getRenameDialog; right before that call it still holds
 * the live file item (from the event it was handed) in a register the call's own argument shuffle never touches.
 * Both log strings are unique to this one method.
 */
private object RenameHandleEventFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Lk5/c;", "Ll5/e;"),
    strings = listOf("createDialog() ] NullPointerException e : ", "createDialog() ] NotFoundException e : "),
)

/**
 * Issue #351: Samsung My Files has a rename-suggestion feature in later One UI that this 15.2.03.2 build simply
 * does not carry at all -- the rename dialog (DialogManager.getRenameDialog / EditTextDialogFragment) is a plain
 * EditText with no suggestion source. This records the path of the file about to be renamed (RenameSuggestions),
 * the one thing the dialog itself is never given, so our own on-device suggestions (see the other patch below) can
 * be computed from it -- no Galaxy AI, no Samsung account or servers.
 */
private val captureRenameTargetPatch = bytecodePatch(
    description = "Records the path of the file about to be renamed.",
) {
    extendWith(RENAME_SUGGESTIONS_EXTENSION)

    execute {
        val method = RenameHandleEventFingerprint.methodOrNull
            ?: throw PatchException("the rename dialog's event handler was not found")
        val instructions = method.implementation!!.instructions.toList()

        val callIndex = instructions.indexOfFirst {
            val r = (it as? ReferenceInstruction)?.reference as? MethodReference
            it.opcode == Opcode.INVOKE_INTERFACE_RANGE && r?.name == "getRenameDialog"
        }
        if (callIndex < 0) throw PatchException("the getRenameDialog call was not found")

        // The last read of the event's file-item field (type Le5/f;) before the call: still the live file object.
        val fileFieldIndex = instructions.subList(0, callIndex).indexOfLast {
            val f = (it as? ReferenceInstruction)?.reference as? FieldReference
            it.opcode == Opcode.IGET_OBJECT && f?.type == "Le5/f;"
        }
        if (fileFieldIndex < 0) throw PatchException("the file item field read was not found")
        val fileReg = (instructions[fileFieldIndex] as OneRegisterInstruction).registerA

        // Every local register (v0-v15) is already live by this point in the method, and the patcher's instruction
        // compiler rejects touching the parameter-alias registers (p0-p2) mid-method -- so there is no scratch
        // register free to hold the path string in. Passing the file item itself instead needs no extra register at
        // all: RenameSuggestions reads the path back by reflection (the item's v() is a public method).
        method.addInstructions(
            callIndex,
            "invoke-static {v$fileReg}, $RENAME_SUGGESTIONS->setTarget(Ljava/lang/Object;)V",
        )
    }
}

/**
 * EditTextDialogFragment backs rename, create-folder, compress-name and network-storage-name dialogs alike;
 * initLayout runs for all of them right after the EditText is wired up and its starting text set. Calling
 * RenameSuggestions.populate there is harmless for every dialog but rename: it finds nothing recorded (the other
 * patch only ever sets a target for the rename flow) and leaves the dialog exactly as it was.
 */
private val showRenameSuggestionsPatch = bytecodePatch(
    description = "Shows rename suggestions as tap-to-fill chips below the name field.",
) {
    extendWith(RENAME_SUGGESTIONS_EXTENSION)

    execute {
        val initLayout = mutableClassDefBy("Lcom/sec/android/app/myfiles/ui/dialog/EditTextDialogFragment;").methods
            .first { it.name == "initLayout" && it.parameterTypes == listOf("Landroid/view/View;") }
        val instructions = initLayout.implementation!!.instructions
        val returnIndex = instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
        if (returnIndex < 0) throw PatchException("initLayout's return was not found")

        // p1 is reassigned to the EditText itself (checkcast EditTextEx) a few lines up; EditTextEx extends EditText.
        initLayout.addInstructions(returnIndex, "invoke-static {p1}, $RENAME_SUGGESTIONS->populate(Landroid/widget/EditText;)V")
    }
}

@Suppress("unused")
val renameSuggestionsPatch = bytecodePatch(
    name = "Rename suggestions",
    description = "Suggests a name when renaming an APK, photo or video, tap to fill it in.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_MY_FILES)
    dependsOn(captureRenameTargetPatch, showRenameSuggestionsPatch)
    extendWith(RENAME_SUGGESTIONS_EXTENSION)
}
