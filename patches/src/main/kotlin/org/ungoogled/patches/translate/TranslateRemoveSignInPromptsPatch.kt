package org.ungoogled.patches.translate

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.methodsUsing
import org.ungoogled.patches.shared.addInstructionsAtLabel
import org.ungoogled.patches.translate.TranslateConstants.COMPATIBILITY_TRANSLATE

/** Home's fields for the express sign-in helper, named in its null checks. */
private const val EXPRESS_SIGN_IN_RESTORER = "expressSignInSelectionRestorer"

/** The Saved screen (PhrasebookFragment, by its logger name) and its "Keep your common phrases synced" card. */
private const val PHRASEBOOK = "com/google/android/apps/translate/inputs/PhrasebookFragment"
private const val SIGN_IN_CARD = "panel_signin"
private const val LINEAR_LAYOUT = "Landroid/widget/LinearLayout;"

@Suppress("unused")
val translateRemoveSignInPromptsPatch = bytecodePatch(
    name = "Remove sign-in prompts",
    description = "Removes the \"Back up your translation history\" sheet and the Saved screen's sign-in card.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRANSLATE)

    execute {
        val anchors = methodsUsing(setOf(EXPRESS_SIGN_IN_RESTORER, PHRASEBOOK))

        // 1. The express sign-in sheet ("Back up your translation history" at start-up, "Sign in to start practicing"):
        //    the helper that opens it, found through the field Home reads the sheet's restorer from, now opens nothing.
        //    Signing in from the account button stays.
        val helper = anchors[EXPRESS_SIGN_IN_RESTORER].orEmpty().flatMap { found ->
            found.method.implementation!!.instructions.mapNotNull { insn ->
                if (insn.opcode != Opcode.IGET_BOOLEAN && insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
                ((insn as ReferenceInstruction).reference as FieldReference).definingClass
            }
        }.toSet().filter { type ->
            classDefBy(type).methods.count { it.isOpener() } == 2
        }.singleOrNull() ?: throw PatchException("express sign-in helper not found")
        val openers = mutableClassDefBy(helper).methods.filter { it.isOpener() }
        for (opener in openers) opener.addInstruction(0, "return-void")

        // 2. The Saved screen's card: the step that shows it for a signed-out user now hides it.
        val cardId = resourceId(ResourceType.ID, SIGN_IN_CARD).toInt()
        val phrasebook = anchors[PHRASEBOOK].orEmpty().map { it.classDef }.distinctBy { it.type }.singleOrNull()
            ?: throw PatchException("Saved screen not found")
        // The field the card is kept in: assigned from findViewById(panel_signin).
        val card = phrasebook.methods.firstNotNullOfOrNull { method ->
            val code = method.implementation?.instructions?.toList() ?: return@firstNotNullOfOrNull null
            val at = code.indexOfFirst { (it.opcode == Opcode.CONST || it.opcode == Opcode.CONST_HIGH16) && (it as NarrowLiteralInstruction).narrowLiteral == cardId }
            if (at < 0) return@firstNotNullOfOrNull null
            code.drop(at).take(6).firstOrNull { it.opcode == Opcode.IPUT_OBJECT }
                ?.let { (it as ReferenceInstruction).reference as FieldReference }?.takeIf { it.type == LINEAR_LAYOUT }
        } ?: throw PatchException("Saved screen no longer keeps its sign-in card in a field")
        var hidden = 0
        for (method in mutableClassDefBy(phrasebook.type).methods) {
            val code = method.implementation?.instructions?.toList() ?: continue
            val read = code.indices.filter { i ->
                code[i].opcode == Opcode.IGET_OBJECT && ((code[i] as ReferenceInstruction).reference as FieldReference).let { it.name == card.name && it.definingClass == card.definingClass }
            }
            for (i in read) {
                val register = (code[i] as TwoRegisterInstruction).registerA
                val show = (i + 1 until code.size).firstOrNull { j ->
                    code[j].opcode == Opcode.INVOKE_VIRTUAL && ((code[j] as ReferenceInstruction).reference as MethodReference).name == "setVisibility" &&
                        (code[j] as FiveRegisterInstruction).registerC == register
                } ?: continue
                if (code.getOrNull(show + 1)?.opcode != Opcode.RETURN_VOID) throw PatchException("Saved screen's card update changed shape")
                method.addInstructionsAtLabel(show, "const/16 v${(code[show] as FiveRegisterInstruction).registerD}, 0x8")
                hidden++
            }
        }
        if (hidden != 1) throw PatchException("expected one update of the Saved screen's sign-in card, found $hidden")
    }
}

/** The express sign-in helper's two openers: (fragment or activity, title, text, on result, on dismiss)V. */
private fun com.android.tools.smali.dexlib2.iface.Method.isOpener() =
    returnType == "V" && parameterTypes.size == 5 && parameterTypes[1] == "Ljava/lang/String;" && parameterTypes[2] == "Ljava/lang/String;" &&
        parameterTypes[3] == "Ljava/util/function/Consumer;"
