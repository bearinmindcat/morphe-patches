package org.ungoogled.patches.tripadvisor.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_TRIPADVISOR
import org.ungoogled.patches.shared.replaceBlockAtLabel

/** Tripadvisor's own rating-prompt gate class: keeps the `PREF_COMPLETED_APP_RATING` preference key. */
private const val RATING_GATE = "Ll7t;"

/**
 * Tripadvisor's own rating-prompt gate (not Play Core's in-app review, which this build does not use at all):
 * [RATING_GATE] keeps two static POI-type allow-lists (hotel/restaurant/attraction/geo, and restaurant/attraction/geo
 * without hotel); both the list screen and the POI-details screen only ever ask it whether to show the rating/survey
 * prompt when the current place's type is in one of those lists, and skip straight to "no" otherwise. Emptying both
 * lists makes every screen take the "no" path, without touching the actual (coroutine-heavy, hard to safely
 * re-derive) decision logic itself. Verified by the `PREF_COMPLETED_APP_RATING` string, the only occurrence of which
 * in the whole APK is inside this class.
 */
@Suppress("unused")
val ratingNagPatch = bytecodePatch(
    name = "No rating prompts",
    description = "Hides the in-app rating/survey prompt shown after viewing hotels, restaurants, attractions or places.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRIPADVISOR)

    execute {
        val ratingClass = mutableClassDefByOrNull(RATING_GATE) ?: throw PatchException("$RATING_GATE not found")
        val hasRatingPrefKey = ratingClass.methods.any { method ->
            method.implementation?.instructions?.any { insn ->
                ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "PREF_COMPLETED_APP_RATING"
            } == true
        }
        if (!hasRatingPrefKey) throw PatchException("$RATING_GATE no longer reads PREF_COMPLETED_APP_RATING")
        val clinit = ratingClass.methods.firstOrNull { it.name == "<clinit>" }
            ?: throw PatchException("$RATING_GATE no longer has a <clinit>")
        val listFields = ratingClass.fields.filter {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.type == "Ljava/util/List;"
        }
        if (listFields.isEmpty()) throw PatchException("$RATING_GATE no longer keeps its POI-type allow-lists")

        val locals = (clinit.implementation?.registerCount ?: 0)
        if (locals < 1) throw PatchException("Tripadvisor's rating gate <clinit> has no free register")

        val smali = buildString {
            for (field in listFields) {
                appendLine("invoke-static {}, Lkotlin/collections/CollectionsKt;->emptyList()Ljava/util/List;")
                appendLine("move-result-object v0")
                appendLine("sput-object v0, ${ratingClass.type}->${field.name}:${field.type}")
            }
            append("return-void")
        }
        clinit.replaceBlockAtLabel(0, smali)
    }
}
