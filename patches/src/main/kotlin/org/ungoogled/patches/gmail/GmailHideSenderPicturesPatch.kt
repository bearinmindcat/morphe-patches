package org.ungoogled.patches.gmail

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

/** A Settings switch (off by default, stock otherwise) that hides sender pictures and letter tiles in the list. */
private val gmailHideSenderPicturesSettingPatch: ResourcePatch = resourcePatch {
    dependsOn(gmailResolveMultilineCheckboxPreferencePatch)

    execute {
        decode("res/xml/general_preferences.xml", "res/values/strings.xml")
        document("res/xml/general_preferences.xml").use { xml ->
            val screen = xml.documentElement
            val row = xml.createElement(multilineCheckboxPreferenceClass)
            row.setAttribute("android:persistent", "true")
            row.setAttribute("android:key", "ungoogled-hide-sender-pictures")
            row.setAttribute("android:title", "@string/ungoogled_hide_sender_pictures_title")
            row.setAttribute("android:summary", "@string/ungoogled_hide_sender_pictures_summary")
            row.setAttribute("android:defaultValue", "false")
            screen.appendChild(row)
        }
        document("res/values/strings.xml").use { strings ->
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_hide_sender_pictures_title")
                    textContent = "Hide sender pictures"
                },
            )
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_hide_sender_pictures_summary")
                    textContent = "Removes sender pictures and letter tiles from the conversation list."
                },
            )
        }
    }
}

/**
 * AppCompatActivity's constructor: the only no-argument constructor that registers AppCompat's saved-state provider
 * under "androidx:appcompat" (same fingerprint Extra compact list / Maps use). Duplicated here, rather than reused
 * from GmailExtraCompactListPatch, to keep this feature's bytecode patches independent of that one's.
 */
private object SenderPicturesAppCompatConstructorFingerprint : Fingerprint(
    name = "<init>",
    parameters = emptyList(),
    filters = listOf(string("androidx:appcompat")),
)

/** AppCompatActivity.attachBaseContext -- the base class every Gmail screen descends from. */
private object SenderPicturesAttachBaseContextFingerprint : Fingerprint(
    classFingerprint = SenderPicturesAppCompatConstructorFingerprint,
    name = "attachBaseContext",
    returnType = "V",
    parameters = listOf("Landroid/content/Context;"),
    filters = listOf(methodCall(opcode = Opcode.INVOKE_SUPER, name = "attachBaseContext")),
)

/**
 * Refreshes Avatars' cached switch value right before every Activity's super.attachBaseContext: Canvas.drawCircle
 * (where the switch is actually read, see below) has no Context of its own to read a SharedPreferences from.
 */
private val gmailHideSenderPicturesContextHookPatch: BytecodePatch = bytecodePatch(
    description = "Refreshes the hide-sender-pictures switch on every Gmail Activity attach.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val method = SenderPicturesAttachBaseContextFingerprint.method
        val superCalls = method.implementation!!.instructions.withIndex().filter { (_, insn) ->
            (insn.opcode == Opcode.INVOKE_SUPER || insn.opcode == Opcode.INVOKE_SUPER_RANGE) &&
                ((insn as ReferenceInstruction).reference as MethodReference).name == "attachBaseContext"
        }
        if (superCalls.isEmpty()) throw PatchException("Gmail's AppCompatActivity base no longer calls super.attachBaseContext")
        for ((superCall, insn) in superCalls.asReversed()) {
            val registers = insn as? Instruction35c ?: throw PatchException("super.attachBaseContext uses a range call")
            if (registers.registerCount != 2) throw PatchException("super.attachBaseContext takes ${registers.registerCount} registers")
            val context = "v${registers.registerD}"
            method.addInstructionsAtLabel(
                superCall,
                "invoke-static { $context }, Lorg/ungoogled/gmail/Avatars;->refresh(Landroid/content/Context;)V",
            )
        }
    }
}

/**
 * Routes the sender picture drawable's circles through Avatars.drawCircleOrHide, composing with Extra compact
 * list's "Square sender pictures" option if that one is also selected and has already run (issue #295: the
 * class search and the rewrite, in GmailAvatarDrawable.kt, are shared with and tolerant of that sibling patch,
 * whichever of the two runs second).
 */
private val gmailHideSenderPicturesDrawPatch: BytecodePatch = bytecodePatch(
    description = "Routes the sender picture drawable's circles through the hide-sender-pictures extension.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val type = findAvatarDrawableType()
        val replaced = rewriteAvatarDrawCalls(type, target = "drawCircleOrHide", composeWith = mapOf("drawCircle" to "drawSquareOrHide"))
        // The picture or letter tile, and the outline around it.
        if (replaced != 2) throw PatchException("sender picture drawable: expected 2 circles, found $replaced")
    }
}

@Suppress("unused")
val gmailHideSenderPicturesPatch: BytecodePatch = bytecodePatch(
    name = "Hide sender pictures",
    description = "A Settings switch (off by default, stock otherwise) that hides sender pictures and letter tiles in the conversation list.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GMAIL)
    extendWith(GMAIL_EXTENSION)
    dependsOn(gmailHideSenderPicturesSettingPatch, gmailHideSenderPicturesContextHookPatch, gmailHideSenderPicturesDrawPatch)

    execute {}
}
