package org.ungoogled.patches.kayak

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_KAYAK
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_MOMONDO
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

/** The saved stays price display (NIGHTLY_BASE, NIGHTLY_TAXES or TOTAL_TAXES), read by a ()String getter. */
private const val STAYS_PRICE_OPTION = "com.kayak.android.preferences.KEY_HOTELS_PRICE_OPTION"
private const val PRICES = "Lorg/ungoogled/kayak/Prices;"

/**
 * Presentation only: the prices are KAYAK's own; the patch picks which of KAYAK's price displays is the default.
 *
 * - Stays: KAYAK's own "Total price with taxes and fees" display is the default instead of the nightly base
 *   price (the default in the US and many other countries). A choice made in the app's settings still wins.
 * - Stays and cars: KAYAK's dual prices show the per-night (per-day) price under the total.
 * Cars already default to the total with taxes; flight prices already include taxes and fees.
 */
@Suppress("unused")
val totalPricePatch = bytecodePatch(
    name = "Show total price",
    description = "Shows stay prices with taxes and fees included, the nightly price under them.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_KAYAK, COMPATIBILITY_MOMONDO)
    dependsOn(featureFlagsHookPatch)
    extendWith(KAYAK_EXTENSION)

    execute {
        val getter = methodsUsing(STAYS_PRICE_OPTION).filter { (_, m) ->
            m.returnType == "Ljava/lang/String;" && m.parameterTypes.isEmpty()
        }.singleOrNull() ?: throw PatchException("stays price option getter not found")
        mutable(getter.first, getter.second).apply {
            val code = implementation!!.instructions.toList()
            val key = code.indexOfFirst { it.stringOrNull() == STAYS_PRICE_OPTION }
            val read = (key until code.size).firstOrNull {
                val ref = (code[it] as? ReferenceInstruction)?.reference as? MethodReference
                code[it].opcode == Opcode.INVOKE_INTERFACE && ref?.name == "getString" && ref.definingClass == "Landroid/content/SharedPreferences;"
            } ?: throw PatchException("stays price option is no longer read with SharedPreferences.getString")
            val result = code[read + 1]
            if (result.opcode != Opcode.MOVE_RESULT_OBJECT) throw PatchException("stays price option read has no result")
            val register = (result as OneRegisterInstruction).registerA
            addInstructionsAtLabel(
                read + 2,
                "invoke-static/range { v$register .. v$register }, $PRICES->stays(Ljava/lang/String;)Ljava/lang/String;\n" +
                    "move-result-object v$register",
            )
        }

        overrideFeatures("dualPrices")
    }
}
