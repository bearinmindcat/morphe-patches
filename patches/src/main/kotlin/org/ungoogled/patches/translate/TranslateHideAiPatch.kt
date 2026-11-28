package org.ungoogled.patches.translate

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import org.ungoogled.patches.gmail.methodsUsing
import org.ungoogled.patches.gmail.mutable
import org.ungoogled.patches.translate.TranslateConstants.COMPATIBILITY_TRANSLATE

/**
 * Google's switches for Translate's generative AI features and their promotions, each pinned to its "off" value
 * (all of them are off until Google's server turns them on).
 */
private val AI_SWITCHES = linkedMapOf<String, Any>(
    // Practice: AI-powered language lessons (home button with its "Beta" tag, tooltip, widget, reminders).
    "SpeakEasy__enabled" to false,
    "Widgets__enable_speak_easy_experimental_widgets" to false,
    "HomeScreenExperiments__home_screen_practice_entry_variant" to 0L,
    // The AI tools on a translation: ask a follow-up, explanations, AI alternatives.
    "Expert__enable_ai_tools" to false,
    "AppRedesign__auto_fetch_ai_alternatives" to false,
    // The "Advanced" (Gemini) translation model: no picker, and the classic model as the default.
    "TranslationModelPicker__enable_translation_model_picker" to false,
    "TranslationModelPicker__enable_advanced_model_silently" to false,
    "TranslationModelPicker__default_selected_translation_model" to "TRANSLATION_MODEL_UNSPECIFIED",
    // The home screen's "AI-powered live translation" promo.
    "OpenMic__enable_home_screen_live_translate_promo" to false,
)

/** Home's tooltip chooser: it reads how often the Practice tooltip was shown. */
private const val PRACTICE_TOOLTIP_DISMISSED = "key_speak_easy_home_tooltip_dismissed"
private const val HOME_FRAGMENT = "Lcom/google/android/apps/translate/home/HomeFragment;"

@Suppress("unused")
val translateHideAiPatch = bytecodePatch(
    name = "Hide AI",
    description = "Hides Practice, the Gemini model picker, AI tools and AI promos; translations use the classic model.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRANSLATE)

    execute {
        for ((name, value) in AI_SWITCHES) pinSwitch(name, value)

        // Home's tooltips advertise Practice ("Practice with AI-powered conversations") and Live translate ("Use
        // AI-powered live translation"); the chooser now always answers 1, its "no tooltip" answer.
        val chooser = methodsUsing(setOf(PRACTICE_TOOLTIP_DISMISSED))[PRACTICE_TOOLTIP_DISMISSED].orEmpty()
            .filter { it.type == HOME_FRAGMENT && it.method.returnType == "I" && it.method.parameterTypes.isEmpty() }
            .singleOrNull() ?: throw PatchException("home tooltip chooser not found")
        val code = chooser.method.implementation!!.instructions.toList()
        // It returns the literal 1 when no tooltip applies (a register set to 1 and returned).
        val returned = code.filter { it.opcode == Opcode.RETURN }.map { (it as OneRegisterInstruction).registerA }.toSet()
        val none = code.any {
            it.opcode == Opcode.CONST_4 && (it as NarrowLiteralInstruction).narrowLiteral == 1 && (it as OneRegisterInstruction).registerA in returned
        }
        if (!none) throw PatchException("home tooltip chooser no longer returns 1 for no tooltip")
        mutable(chooser).addInstructions(0, "const/4 v0, 0x1\nreturn v0")
    }
}
