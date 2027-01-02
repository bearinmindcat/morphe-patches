package org.ungoogled.patches.gmail

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.resource.resourceId
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION

/** The id of Gmail's resource [type]/[name]. Resource ids move with every build, so never hard-coded. */
private fun gmailId(type: ResourceType, name: String): Int {
    if (!hasResourceId(type, name)) throw PatchException("Gmail has no resource ${type.value}/$name")
    return resourceId(type, name).toInt()
}

/** layout/standalone_floating_action_button: the Compose FAB's own layout, inflated from its ViewStub. */
private val FAB_LAYOUT get() = gmailId(ResourceType.LAYOUT, "standalone_floating_action_button")

/** id/compose_button: the id Gmail gives the FAB, whether freshly inflated or already present in a wider layout. */
private val COMPOSE_BUTTON_ID get() = gmailId(ResourceType.ID, "compose_button")

/**
 * AbstractActivityController's own Compose-FAB setup: the only method that both inflates the
 * standalone_floating_action_button layout and gives a view the id compose_button.
 */
private object ComposeFabSetupFingerprint : Fingerprint(
    // In bytecode order: compose_button is read first (the if-condition's own findViewById), then the layout id.
    filters = listOf(literal({ COMPOSE_BUTTON_ID.toLong() }), literal({ FAB_LAYOUT.toLong() })),
)

/** A Settings switch (off by default, stock otherwise) that removes the floating Compose button. */
private val gmailHideComposeFabSettingPatch: ResourcePatch = resourcePatch {
    dependsOn(gmailResolveMultilineCheckboxPreferencePatch)

    execute {
        decode("res/xml/general_preferences.xml", "res/values/strings.xml")
        document("res/xml/general_preferences.xml").use { xml ->
            val screen = xml.documentElement
            val row = xml.createElement(multilineCheckboxPreferenceClass)
            row.setAttribute("android:persistent", "true")
            row.setAttribute("android:key", "ungoogled-hide-fab")
            row.setAttribute("android:title", "@string/ungoogled_hide_fab_title")
            row.setAttribute("android:summary", "@string/ungoogled_hide_fab_summary")
            row.setAttribute("android:defaultValue", "false")
            screen.appendChild(row)
        }
        document("res/values/strings.xml").use { strings ->
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_hide_fab_title")
                    textContent = "Hide Compose button"
                },
            )
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_hide_fab_summary")
                    textContent = "Removes the floating Compose button. Long-press the Gmail icon for a Compose shortcut instead."
                },
            )
        }
    }
}

/**
 * Routes both of the FAB field's own assignments (a freshly inflated ViewStub, or an already-present view on a
 * wider layout) through the hide-FAB extension. Found structurally, not by the field's own (obfuscated) name:
 * within this one method, exactly one field of plain type android.view.View is ever assigned, and it is assigned
 * exactly twice -- that field is the Compose FAB, whatever R8 happens to call it this build.
 */
private val gmailHideComposeFabHookPatch: BytecodePatch = bytecodePatch(
    description = "Lets the Compose FAB be removed from the conversation list once it is created.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val method = ComposeFabSetupFingerprint.method
        val code = method.implementation!!.instructions
        val iputs = code.withIndex().filter { (_, insn) -> insn.opcode == Opcode.IPUT_OBJECT }
        val fields = iputs.map { (_, insn) -> (insn as ReferenceInstruction).reference as FieldReference }
            .filter { it.type == "Landroid/view/View;" }
            .distinctBy { "${it.definingClass}.${it.name}" }
        val fabField = fields.singleOrNull()
            ?: throw PatchException("Gmail's Compose-FAB setup: expected one plain-View field assigned, found ${fields.size}")
        val hits = iputs.filter { (_, insn) ->
            ((insn as ReferenceInstruction).reference as FieldReference).let { it.definingClass == fabField.definingClass && it.name == fabField.name }
        }
        if (hits.size != 2) throw PatchException("Gmail's Compose-FAB setup: expected 2 assignments to the FAB field, found ${hits.size}")
        for ((index, insn) in hits.asReversed()) {
            val register = (insn as OneRegisterInstruction).registerA
            val target = "Lorg/ungoogled/gmail/ComposeFab;->maybeHide(Landroid/view/View;)V"
            val smali = if (register > 15) {
                "invoke-static/range { v$register .. v$register }, $target"
            } else {
                "invoke-static { v$register }, $target"
            }
            method.addInstructions(index + 1, smali)
        }
    }
}

@Suppress("unused")
val gmailHideComposeFabPatch: BytecodePatch = bytecodePatch(
    name = "Hide Compose button",
    description = "A Settings switch (off by default, stock otherwise) that removes the floating Compose button from the conversation list.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GMAIL)
    extendWith(GMAIL_EXTENSION)
    dependsOn(gmailHideComposeFabSettingPatch, gmailHideComposeFabHookPatch)

    execute {}
}
