package org.ungoogled.patches.maps.placesheet

import org.ungoogled.patches.maps.ui.mapsId
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.maps.ui.AppCompatAttachBaseContextFingerprint
import org.ungoogled.patches.maps.ui.activityContextHookPatch
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS
import org.ungoogled.patches.shared.addInstructionsAtLabel

/** ACCESSIBILITY_DIRECTIONS_TO, "Directions to %s": built only by the place sheet's Directions-button label getter. */
private val ACCESSIBILITY_DIRECTIONS_TO get() = mapsId(ResourceType.STRING, "ACCESSIBILITY_DIRECTIONS_TO")

/**
 * The place sheet's Directions-button accessibility label: the only method in the whole app naming that
 * string, in both its single-destination and multi-stop ("add as a stop") forms.
 */
private object DirectionsLabelFingerprint : Fingerprint(
    filters = listOf(literal({ ACCESSIBILITY_DIRECTIONS_TO.toLong() })),
)

/**
 * The single-destination branch's own name/address getter: a no-argument, same-class method returning
 * String, called right before its result becomes the "Directions to %s" format argument. That string
 * (the place's title plus whatever secondary line Maps itself already shows) is good enough for Waze's
 * own geocoder, and needs no latitude/longitude of our own -- Maps' internal place model is never read.
 */
private fun Method.destinationQuerySite(): Pair<Int, Int>? {
    val insns = implementation?.instructions?.toList() ?: return null
    for (i in 0 until insns.size - 1) {
        if (insns[i].opcode != Opcode.INVOKE_VIRTUAL) continue
        val call = (insns[i] as ReferenceInstruction).reference as? MethodReference ?: continue
        if (call.definingClass != definingClass) continue
        if (call.parameterTypes.isNotEmpty() || call.returnType != "Ljava/lang/String;") continue
        if (insns[i + 1].opcode != Opcode.MOVE_RESULT_OBJECT) continue
        return (i + 1) to (insns[i + 1] as OneRegisterInstruction).registerA
    }
    return null
}

/**
 * A Drive with Waze action next to Directions on a business's place sheet (issue #59's open lead): opens
 * turn-by-turn navigation there through Waze's own public deep links (`google.navigation:`, `waze.com/ul`
 * -- no private API, no sign-in needed), shown only when Waze is installed. Maps already lists com.waze in
 * its stock `<queries>` (see wazeAlertsPatch's own comment), so no manifest change is needed here.
 */
internal val driveWithWazePatch = bytecodePatch(
    name = "Drive with Waze",
    description = "Adds a Drive with Waze action next to Directions on a place sheet, shown only when Waze " +
        "is installed.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // DRIVE_WITH_WAZE is refreshed from the Customization switch at every Activity attach.
    dependsOn(sharedExtensionPatch, activityContextHookPatch)

    execute {
        markPatched("driveWithWazePatched")

        val method = DirectionsLabelFingerprint.method
        val (at, reg) = method.destinationQuerySite()
            ?: throw PatchException("Directions label getter: no same-class String getter call found")
        // Right after the name/address string is read, before Maps formats its own accessibility label with
        // it: a side channel to the Drive with Waze button's own view, which the place sheet has no slot for.
        method.addInstructions(
            at + 1,
            "invoke-static { v$reg }, Lorg/ungoogled/ui/DriveWithWazeButton;->bind(Ljava/lang/String;)V",
        )

        // bind() needs an Activity to find and insert the button's own view in, the same way the WhatsApp
        // button (issue #300) tracks it: from inside every Activity's own attachBaseContext, right where
        // activityContextHookPatch already reads it for wrap() -- "this" there is the Activity itself.
        val attach = AppCompatAttachBaseContextFingerprint.method
        val superCalls = attach.implementation!!.instructions.withIndex().filter { (_, insn) ->
            (insn.opcode == Opcode.INVOKE_SUPER || insn.opcode == Opcode.INVOKE_SUPER_RANGE) &&
                ((insn as ReferenceInstruction).reference as MethodReference).name == "attachBaseContext"
        }
        if (superCalls.isEmpty()) throw PatchException("attachBaseContext has no super call to anchor the Activity tracker on")
        for ((superCall, _) in superCalls.asReversed()) {
            attach.addInstructionsAtLabel(
                superCall,
                "invoke-static { p0 }, Lorg/ungoogled/ui/DriveWithWazeButton;->trackActivity(Ljava/lang/Object;)V",
            )
        }
    }
}
