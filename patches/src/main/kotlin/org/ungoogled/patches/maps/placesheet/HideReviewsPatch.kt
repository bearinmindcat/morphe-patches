package org.ungoogled.patches.maps.placesheet

import org.ungoogled.patches.maps.ui.mapsId
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.ungoogled.patches.maps.ui.SHAPES
import org.ungoogled.patches.maps.ui.activityContextHookPatch
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS
import org.ungoogled.patches.shared.addInstructionsAtLabel

/** RELATED_TO_YOUR_SEARCH_SNIPPET_JUSTIFICATION: built only by the "Related to your search" quote card's view model. */
private val RELATED_SNIPPET_JUSTIFICATION get() = mapsId(ResourceType.STRING, "RELATED_TO_YOUR_SEARCH_SNIPPET_JUSTIFICATION")

/** The place sheet's "Related to your search" review-quote card: the only class naming that disclaimer. */
private object RelatedSnippetFingerprint : Fingerprint(
    filters = listOf(literal({ RELATED_SNIPPET_JUSTIFICATION.toLong() })),
)

/**
 * PlaceTabsBlueprintImpl.addAllTabsBasedOnPlacemark: builds a place sheet's finished tab list --
 * one entry per group the server reported for the place (Overview, Menu, Reviews, Photos, ...) --
 * which the per-tab module registry and the tab strip are then both driven from. Matched by its
 * own trace label: Maps compiles these strings into the dex for its tracing, and this one names
 * the method uniquely (verified across all dex files).
 */
private object PlaceTabsFingerprint : Fingerprint(
    filters = listOf(string("PlaceTabsBlueprintImpl.addAllTabsBasedOnPlacemark")),
)

internal val hideReviewsPatch = bytecodePatch(
    name = "Hide reviews",
    description = "Removes the Reviews tab and review quotes (\"Related to your search\", the place's own " +
        "review snippets) from place sheets, keeping the rating and its star row. Off by default.",
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // HIDE_REVIEWS is refreshed from the Customization switch at every Activity attach.
    dependsOn(sharedExtensionPatch, activityContextHookPatch)

    execute {
        markPatched("hideReviewsPatched")

        // The Reviews tab: filtered out of the FINISHED tab list addAllTabsBasedOnPlacemark builds,
        // right before that list's iterator is first asked for -- not by emptying the per-group
        // lookup's Optional for the Reviews kind (see HideReviews.java for why that crashed on some
        // businesses: the same lookup also feeds this method's own "nothing matched" fallback, a
        // hardcoded list naming every tab kind including Reviews, and emptying the Optional could
        // make the real list empty too, triggering that fallback regardless). Filtering the finished
        // list happens after the fallback decision has already been made from the server's real
        // data, so it only ever removes the Reviews entry and never changes that decision.
        run {
            val method = PlaceTabsFingerprint.method
            val impl = method.implementation!!
            val at = impl.instructions.indexOfFirst { insn ->
                insn.opcode == Opcode.INVOKE_VIRTUAL &&
                    ((insn as ReferenceInstruction).reference as? MethodReference)?.let {
                        it.name == "iterator" &&
                            it.definingClass == "Lcom/google/common/collect/ImmutableList;" &&
                            it.parameterTypes.isEmpty()
                    } == true
            }
            if (at < 0) throw PatchException("addAllTabsBasedOnPlacemark: no ImmutableList.iterator() call found")
            val reg = (impl.instructions[at] as FiveRegisterInstruction).registerC
            method.addInstructionsAtLabel(
                at,
                """
                    invoke-static { v$reg }, Lorg/ungoogled/ui/HideReviews;->filterTabs(Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$reg
                    check-cast v$reg, Lcom/google/common/collect/ImmutableList;
                """,
            )
        }

        // "Related to your search": a single review's quote, shown on the Overview tab when it matched the
        // search. Built only from an Optional of the place's own review-snippet data; absent reads as "no
        // snippet for this place", what a place without a matching review gets.
        run {
            val builder = RelatedSnippetFingerprint.method.definingClass
            val sites = mutableListOf<Pair<String, Method>>()
            classDefForEach { c ->
                if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
                for (m in c.methods) {
                    val at = m.implementation?.instructions?.indexOfFirst { insn ->
                        insn.opcode == Opcode.NEW_INSTANCE && ((insn as ReferenceInstruction).reference as TypeReference).type == builder
                    } ?: -1
                    if (at >= 0) sites += c.type to m
                }
            }
            val (owner, found) = sites.singleOrNull()
                ?: throw PatchException("\"Related to your search\" card builder: found ${sites.size} call sites")
            val method = mutableClassDefBy(owner).methods.single {
                it.name == found.name && it.parameterTypes == found.parameterTypes && it.returnType == found.returnType
            }
            if (method.returnType != "Ljava/lang/Object;") throw PatchException("\"Related to your search\" card builder no longer returns Object")
            val at = method.implementation!!.instructions.indexOfFirst { insn ->
                insn.opcode == Opcode.NEW_INSTANCE && ((insn as ReferenceInstruction).reference as TypeReference).type == builder
            }
            val original = method.implementation!!.instructions[at]
            val reg = (original as OneRegisterInstruction).registerA
            method.addInstructionsWithLabels(
                at,
                """
                    sget-boolean v$reg, $SHAPES->HIDE_REVIEWS:Z
                    if-eqz v$reg, :keep_related_snippet
                    const/4 v$reg, 0x0
                    return-object v$reg
                """,
                ExternalLabel("keep_related_snippet", original),
            )
        }
    }
}
