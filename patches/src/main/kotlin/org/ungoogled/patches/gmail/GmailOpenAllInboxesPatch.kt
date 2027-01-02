package org.ungoogled.patches.gmail

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val CONTEXT = "Landroid/content/Context;"

/** Unique to handleIntent's search-intent branch (one sentence, found nowhere else) -- anchors the method itself. */
private const val HANDLE_INTENT_ANCHOR = "Malformed search intent. Finishing."

/**
 * The main mail activity's own registerReceiver probe for a low-storage broadcast, inside its onResume -- a
 * stable AOSP action name, not obfuscated. Across the whole app this string shows up in exactly four classes
 * (a BroadcastReceiver, an IntentService and two small helpers besides this one); only this one also contains
 * an actual Activity/Fragment onResume override (confirmed by grepping each of the other three), which the
 * methodCall filter below checks for directly.
 */
private const val MAIL_ACTIVITY_ON_RESUME_ANCHOR = "android.intent.action.DEVICE_STORAGE_LOW"

private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

/** A Settings switch at the top of General settings, off by default (stock behaviour by default). */
private val gmailOpenAllInboxesSettingPatch: ResourcePatch = resourcePatch {
    dependsOn(gmailResolveMultilineCheckboxPreferencePatch)

    execute {
        decode("res/xml/general_preferences.xml", "res/values/strings.xml")
        document("res/xml/general_preferences.xml").use { xml ->
            val screen = xml.documentElement
            val row = xml.createElement(multilineCheckboxPreferenceClass)
            row.setAttribute("android:persistent", "true")
            row.setAttribute("android:key", "ungoogled-open-all-inboxes")
            row.setAttribute("android:title", "@string/ungoogled_open_all_inboxes_title")
            row.setAttribute("android:summary", "@string/ungoogled_open_all_inboxes_summary")
            row.setAttribute("android:defaultValue", "false")
            val first = screen.firstChild ?: throw PatchException("general_preferences.xml: empty PreferenceScreen")
            screen.insertBefore(row, first)
        }
        document("res/values/strings.xml").use { strings ->
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_open_all_inboxes_title")
                    textContent = "Open to All inboxes"
                },
            )
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_open_all_inboxes_summary")
                    textContent = "Launching Gmail goes straight to All inboxes, for accounts with more than one inbox."
                },
            )
        }
    }
}

/**
 * Arms a one-shot flag (AllInboxes.maybeArmAllInboxes) at the very start of handleIntent, Gmail's own entry
 * point for a plain launcher tap. Does not redirect anything itself -- it only records that the switch is on
 * and this is a plain launch, not a notification/widget/shortcut already pointed at a folder. The actual
 * switch happens later, once the activity has resumed (see gmailOpenAllInboxesOnResumePatch below) -- two
 * earlier attempts tried to redirect Gmail's own initial folder load instead and both hung forever for an
 * IMAP-only account on a loader that does not behave the same way with a substitute folder id/URI as it does
 * for a real tap; this version never touches that load at all.
 */
private val gmailOpenAllInboxesArmPatch = bytecodePatch(
    description = "Arms the All-inboxes redirect at the start of Gmail's plain-launch handling.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val handleIntent = methodsUsing(setOf(HANDLE_INTENT_ANCHOR)).single(HANDLE_INTENT_ANCHOR, "Gmail's handleIntent")
        val method = mutable(handleIntent)
        val code = method.implementation!!.instructions

        // The Context field handleIntent itself reads (e.g. to resolve an account by name) -- needed to read our
        // own setting; reused rather than guessing the field's (obfuscated) name.
        val contextFields = code.filter { it.opcode == Opcode.IGET_OBJECT }
            .mapNotNull { it.fieldRef() }
            .filter { it.type == CONTEXT }
            .distinctBy { "${it.definingClass}.${it.name}" }
        val contextField = contextFields.singleOrNull()
            ?: throw PatchException("Gmail's handleIntent does not read exactly one Context field (found ${contextFields.size})")

        val paramRegisters = method.parameterTypes.size + 1 // instance method: +1 for p0 (this)
        if (method.implementation!!.registerCount - paramRegisters < 3) {
            throw PatchException("Gmail's handleIntent has no free local registers to borrow")
        }

        // handleIntent has enough locals that p0/p1 sit above v15 -- out of reach of the short iget form below,
        // which only encodes a 4-bit register. Copy them into low registers first (/from16 takes a register of
        // any size as its source) rather than touching the rest of the method's instruction formats.
        method.addInstructionsAtLabel(
            0,
            """
                move-object/from16 v0, p0
                move-object/from16 v1, p1
                iget-object v2, v0, ${contextField.definingClass}->${contextField.name}:$CONTEXT
                invoke-static { v1, v2 }, Lorg/ungoogled/gmail/AllInboxes;->maybeArmAllInboxes(Landroid/content/Intent;Landroid/content/Context;)V
            """,
        )
    }
}

/**
 * Consumes the flag (AllInboxes.maybeAutoOpenAllInboxes) right after the main mail activity's super.onResume().
 * Does not build or resolve any folder itself: the extension method waits for the navigation drawer's own
 * "All inboxes" row to exist (same as every other folder row, populated asynchronously by Gmail) and taps it
 * exactly as a real tap would, through Gmail's own click handling -- whichever mechanism Gmail already uses
 * for that (a real Gmail/SAPI account or an IMAP/POP3/Exchange-only one) runs unchanged and unexamined by us.
 */
private val gmailOpenAllInboxesOnResumePatch = bytecodePatch(
    description = "Lets the main mail activity open All inboxes once it has resumed, if the redirect is armed.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val onResumeCandidates = methodsUsing(setOf(MAIL_ACTIVITY_ON_RESUME_ANCHOR))[MAIL_ACTIVITY_ON_RESUME_ANCHOR]
            .orEmpty()
            .filter { it.method.name == "onResume" && it.method.parameterTypes.isEmpty() && it.method.returnType == "V" }
        val onResumeFound = onResumeCandidates.singleOrNull()
            ?: throw PatchException(
                "Gmail's main mail activity does not have exactly one onResume() using the low-storage " +
                    "broadcast string (found ${onResumeCandidates.size})",
            )
        val method = mutable(onResumeFound)
        val code = method.implementation!!.instructions

        val superCall = code.indexOfFirst { insn ->
            (insn.opcode == Opcode.INVOKE_SUPER || insn.opcode == Opcode.INVOKE_SUPER_RANGE) &&
                insn.methodRef()?.name == "onResume"
        }
        if (superCall < 0) throw PatchException("Gmail's main mail activity no longer calls super.onResume()")

        method.addInstructionsAtLabel(
            superCall + 1,
            """
                invoke-static/range { p0 .. p0 }, Lorg/ungoogled/gmail/AllInboxes;->maybeAutoOpenAllInboxes(Landroid/app/Activity;)V
            """,
        )
    }
}

@Suppress("unused")
val gmailOpenAllInboxesPatch = bytecodePatch(
    name = "Open to All inboxes",
    description = "A Settings switch (off by default, stock otherwise) that makes a plain launch open All inboxes.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GMAIL)
    extendWith(GMAIL_EXTENSION)
    dependsOn(
        gmailOpenAllInboxesSettingPatch,
        gmailOpenAllInboxesArmPatch,
        gmailOpenAllInboxesOnResumePatch,
    )

    execute {}
}
