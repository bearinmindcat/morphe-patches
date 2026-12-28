package org.ungoogled.patches.maps.placesheet

import org.ungoogled.patches.maps.ui.mapsId
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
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
import org.w3c.dom.Element

/** ACCESSIBILITY_PLACE_CALL, "Call %s": built only by the Call action's accessibility-label getter. */
private val ACCESSIBILITY_PLACE_CALL get() = mapsId(ResourceType.STRING, "ACCESSIBILITY_PLACE_CALL")

/** The place sheet's Call action: the only class naming that accessibility label. */
private object CallActionFingerprint : Fingerprint(
    filters = listOf(literal({ ACCESSIBILITY_PLACE_CALL.toLong() })),
)

/**
 * Since Android 11 Maps sees only the apps its manifest names. Lets it see whether WhatsApp or
 * WhatsApp Business is installed, the same way as Any media app's own `<queries>` addition.
 */
private val whatsAppVisiblePatch = resourcePatch(
    description = "Lets Maps see whether WhatsApp or WhatsApp Business is installed.",
) {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val queries = (0 until root.childNodes.length).map { root.childNodes.item(it) }
                .filterIsInstance<Element>().firstOrNull { it.tagName == "queries" }
                ?: manifest.createElement("queries").also { root.appendChild(it) }
            for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                queries.appendChild(
                    manifest.createElement("package").apply { setAttribute("android:name", pkg) },
                )
            }
        }
    }
}

/**
 * The Call action's "is there a phone number" check: `aumj.f && !bvaz.bs(aumj.d.aK())`. The
 * distinctive, contiguous shape within it -- call a no-arg method returning String, keep the
 * result, hand it straight to a one-String-argument boolean check (a blank/empty test) -- is not
 * shared by the action's other Boolean getter (its enabled check, which calls no String method at
 * all), so it finds the right one without needing either method's obfuscated name.
 */
private fun Method.phoneNumberSite(): Pair<Int, Int>? {
    val insns = implementation?.instructions?.toList() ?: return null
    for (i in 0 until insns.size - 2) {
        val call = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
        if (insns[i].opcode != Opcode.INVOKE_VIRTUAL || call == null) continue
        if (call.parameterTypes.isNotEmpty() || call.returnType != "Ljava/lang/String;") continue
        if (insns[i + 1].opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val blank = (insns[i + 2] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        if (insns[i + 2].opcode != Opcode.INVOKE_STATIC) continue
        if (blank.parameterTypes.map(CharSequence::toString) != listOf("Ljava/lang/String;") || blank.returnType != "Z") continue
        return (i + 1) to (insns[i + 1] as OneRegisterInstruction).registerA
    }
    return null
}

internal val whatsAppButtonPatch = bytecodePatch(
    name = "WhatsApp button",
    description = "Adds a WhatsApp action next to Call on a business's place sheet, shown only when " +
        "WhatsApp or WhatsApp Business is installed.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // WHATSAPP_BUTTON is refreshed from the Customization switch at every Activity attach.
    dependsOn(sharedExtensionPatch, activityContextHookPatch, whatsAppVisiblePatch)

    execute {
        markPatched("whatsAppButtonPatched")

        val action = mutableClassDefBy(CallActionFingerprint.method.definingClass)
        val matched = action.methods
            // 26.49 returns the flag as a primitive boolean instead of a boxed Boolean.
            .filter { (it.returnType == "Ljava/lang/Boolean;" || it.returnType == "Z") && it.parameterTypes.isEmpty() }
            .mapNotNull { m -> m.phoneNumberSite()?.let { Triple(m, it.first, it.second) } }
        val (check, at, reg) = matched.singleOrNull()
            ?: throw PatchException("Call action's phone-number check: found ${matched.size} candidates")
        // Right after the phone string is read, before Maps asks whether it is blank: a side channel to the
        // WhatsApp button's own view, which Maps' action list has no slot for.
        check.addInstructions(
            at + 1,
            "invoke-static { v$reg }, Lorg/ungoogled/ui/WhatsAppButton;->bind(Ljava/lang/String;)V",
        )

        // bind() needs an Activity to find and insert the button's own view in, and has no Context of its
        // own to start from (same as the check above). The one place every Activity of the app is reliably
        // seen, synchronously, before anything it builds: its own attachBaseContext, right where
        // activityContextHookPatch already reads it for wrap() -- "this" there is the Activity itself.
        val method = AppCompatAttachBaseContextFingerprint.method
        val superCalls = method.implementation!!.instructions.withIndex().filter { (_, insn) ->
            (insn.opcode == Opcode.INVOKE_SUPER || insn.opcode == Opcode.INVOKE_SUPER_RANGE) &&
                ((insn as ReferenceInstruction).reference as MethodReference).name == "attachBaseContext"
        }
        if (superCalls.isEmpty()) throw PatchException("attachBaseContext has no super call to anchor the Activity tracker on")
        for ((superCall, _) in superCalls.asReversed()) {
            method.addInstructionsAtLabel(
                superCall,
                "invoke-static { p0 }, Lorg/ungoogled/ui/WhatsAppButton;->trackActivity(Ljava/lang/Object;)V",
            )
        }
    }
}
