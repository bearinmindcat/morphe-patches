package org.ungoogled.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.ungoogled.patches.waze.WazeConstants.COMPATIBILITY_WAZE_BUTTON_PACK

/**
 * The map's drive-time floating button column ("ButtonPack": Compose source `com.waze.main_screen.button_pack`,
 * file ButtonPack.kt) -- share, the audio player, sound, and a few server-gated ones (Assistant, nav connect,
 * transport SDK). Its entry point is one of two Composables depending on orientation, each collecting a
 * `State<List<?>>` of the buttons to draw and iterating it; every button is one element of that list, so
 * removing an element removes the whole button (no empty slot left behind).
 */
private object ButtonPackPortraitFingerprint : Fingerprint(
    strings = listOf("com.waze.main_screen.button_pack.ButtonPackPortrait (ButtonPack.kt:103)"),
)

private object ButtonPackLandscapeFingerprint : Fingerprint(
    strings = listOf("com.waze.main_screen.button_pack.ButtonPackLandscape (ButtonPack.kt:161)"),
)

/**
 * The column's per-slot dispatcher: takes one list element and, after narrowing it to the specific button's own
 * type, calls that button's Composable. Used here only to learn the Share button's own element type -- the one
 * `check-cast` immediately ahead of an `->a()` call returning [ShareDriveStateHolderFingerprint]'s first parameter.
 */
private object ButtonPackButtonFingerprint : Fingerprint(
    strings = listOf("com.waze.main_screen.button_pack.ButtonPackButton (ButtonPack.kt:263)"),
)

/** The Share button's own Composable entry point; its first parameter is the state holder type passed to it. */
private object ShareDriveStateHolderFingerprint : Fingerprint(
    strings = listOf(
        "com.waze.main_screen.button_pack.share_drive_button.ButtonPackShareDriveButton " +
            "(ButtonPackShareDriveButton.kt:40)",
    ),
)

private fun Instruction.isCheckCastTo(type: String) =
    opcode == Opcode.CHECK_CAST && ((this as ReferenceInstruction).reference as TypeReference).type == type

/**
 * Hide share button (issue #353): removes the Share button from the drive-time button column, leaving the
 * audio player and sound buttons where they are with no gap. New in Waze 5.27.5.0 -- the column does not exist
 * in any older supported build, so this patch is scoped to that one version only.
 */
@Suppress("unused")
val wazeHideShareButtonPatch = bytecodePatch(
    name = "Hide share button",
    description = "Removes the Share button from the map's button column.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE_BUTTON_PACK)
    dependsOn(wazeCustomizationPatch)

    execute {
        declareWazeToggle("hideShareButton")

        val shareHolderType = ShareDriveStateHolderFingerprint.method.parameterTypes.firstOrNull()?.toString()
            ?: throw PatchException("the Share button's own Composable has no parameters")

        // The Share button's element type, found inside ButtonPackButton's dispatch: a check-cast immediately
        // followed by a zero-argument ->a() call returning the Share button's own state holder type.
        val dispatch = ButtonPackButtonFingerprint.method.implementation!!.instructions.toList()
        val shareDriveType = dispatch.withIndex().firstNotNullOfOrNull { (i, insn) ->
            if (insn.opcode != Opcode.CHECK_CAST) return@firstNotNullOfOrNull null
            val castType = ((insn as ReferenceInstruction).reference as TypeReference).type
            (i + 1 until minOf(dispatch.size, i + 4)).firstOrNull { j ->
                val ref = (dispatch[j] as? ReferenceInstruction)?.reference as? MethodReference
                dispatch[j].opcode == Opcode.INVOKE_VIRTUAL && ref != null && ref.name == "a" &&
                    ref.parameterTypes.isEmpty() && ref.returnType == shareHolderType && ref.definingClass == castType
            } ?: return@firstNotNullOfOrNull null
            castType
        } ?: throw PatchException("the Share button's element type not found in ButtonPackButton")

        // Right after each orientation's List<element> is read from its collected state, filter out any
        // element of the Share button's own type before the list is iterated to draw the column.
        listOf("Portrait" to ButtonPackPortraitFingerprint, "Landscape" to ButtonPackLandscapeFingerprint).forEach { (label, fingerprint) ->
            fingerprint.method.apply {
                val code = implementation!!.instructions.toList()
                val listCast = code.indexOfFirst { it.isCheckCastTo("Ljava/util/List;") }
                if (listCast == -1) throw PatchException("ButtonPack$label: the button list's check-cast not found")
                val listRegister = (code[listCast] as OneRegisterInstruction).registerA

                val iterate = (listCast + 1 until code.size).firstOrNull { j ->
                    val ref = (code[j] as? ReferenceInstruction)?.reference as? MethodReference
                    code[j].opcode == Opcode.INVOKE_INTERFACE && ref?.name == "iterator" &&
                        ref.definingClass == "Ljava/lang/Iterable;" && ref.parameterTypes.isEmpty()
                } ?: throw PatchException("ButtonPack$label: the button list's iterator() call not found")

                // A scratch register: the loop header's hasNext() result register is overwritten on every entry
                // to the loop (including the first, right after the list is read), so it is dead right here.
                // (The move-result-object right after iterate() itself just reuses the list's own register for
                // the Iterator -- skip past that one, it is not free.)
                val hasNext = (iterate + 1 until code.size).firstOrNull { j ->
                    val ref = (code[j] as? ReferenceInstruction)?.reference as? MethodReference
                    code[j].opcode == Opcode.INVOKE_INTERFACE && ref?.name == "hasNext" &&
                        ref.returnType == "Z" && ref.parameterTypes.isEmpty()
                } ?: throw PatchException("ButtonPack$label: the loop's hasNext() call not found")
                val scratch = (code.getOrNull(hasNext + 1) as? OneRegisterInstruction)?.takeIf {
                    code[hasNext + 1].opcode == Opcode.MOVE_RESULT
                }?.registerA ?: throw PatchException("ButtonPack$label: hasNext() result register not found")

                addInstructions(
                    listCast + 1,
                    """
                        const-class v$scratch, $shareDriveType
                        invoke-static { v$listRegister, v$scratch }, $WAZE_CUSTOMIZATION->filterButtonPack(Ljava/util/List;Ljava/lang/Class;)Ljava/util/List;
                        move-result-object v$listRegister
                    """,
                )
            }
        }
    }
}
