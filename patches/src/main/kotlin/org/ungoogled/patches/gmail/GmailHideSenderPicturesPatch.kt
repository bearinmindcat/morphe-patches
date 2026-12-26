package org.ungoogled.patches.gmail

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

/** A Settings switch (off by default, stock otherwise) that hides sender pictures and letter tiles in the list. */
private val gmailHideSenderPicturesSettingPatch: ResourcePatch = resourcePatch {
    execute {
        decode("res/xml/general_preferences.xml", "res/values/strings.xml")
        document("res/xml/general_preferences.xml").use { xml ->
            val screen = xml.documentElement
            val row = xml.createElement("com.android.mail.ui.settings.preference.MultilineCheckboxPreference")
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

/** Gmail's sender picture drawable in the conversation list (photos, letter tiles, their outline) draws circles. */
private const val CANVAS = "Landroid/graphics/Canvas;"
private const val DRAW_CIRCLE = "drawCircle"

private fun isDrawCircle(insn: Instruction): Boolean {
    if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: return false
    return ref.definingClass == CANVAS && ref.name == DRAW_CIRCLE &&
        ref.parameterTypes.map(CharSequence::toString) == listOf("F", "F", "F", "Landroid/graphics/Paint;")
}

/**
 * Routes the sender picture drawable's circles through Avatars.drawCircleOrHide. Independent copy of the same
 * classDefForEach search Extra compact list's (build-time, opt-in) "Square sender pictures" option uses: by
 * default that option never runs (its own execute body returns immediately unless explicitly selected at build
 * time), so in any ordinary build only this patch ever rewrites these two calls. Selecting both features in the
 * same unusual build would make whichever one runs second find no drawCircle calls left and fail loudly, rather
 * than silently -- an accepted, documented limitation rather than a default-path risk.
 */
private val gmailHideSenderPicturesDrawPatch: BytecodePatch = bytecodePatch(
    description = "Routes the sender picture drawable's circles through the hide-sender-pictures extension.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val candidates = mutableListOf<String>()
        classDefForEach { c ->
            if (c.superclass != "Landroid/graphics/drawable/Drawable;" || !AccessFlags.ABSTRACT.isSet(c.accessFlags)) return@classDefForEach
            val helper = c.methods.any { m ->
                AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                    m.parameterTypes.map(CharSequence::toString) == listOf(CANVAS, "Landroid/graphics/Rect;", "Landroid/graphics/Paint;") &&
                    m.implementation?.instructions?.any { isDrawCircle(it) } == true
            }
            val shader = c.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    insn.opcode == Opcode.NEW_INSTANCE && ((insn as ReferenceInstruction).reference.toString() == "Landroid/graphics/BitmapShader;")
                } == true
            }
            if (helper && shader) candidates += c.type
        }
        val type = candidates.singleOrNull() ?: throw PatchException("sender picture drawable: expected one, found ${candidates.size}")
        var replaced = 0
        for (method in mutableClassDefBy(type).methods) {
            val code = method.implementation?.instructions?.toList() ?: continue
            for ((index, insn) in code.withIndex()) {
                if (!isDrawCircle(insn)) continue
                val target = "Lorg/ungoogled/gmail/Avatars;->drawCircleOrHide(${CANVAS}FFFLandroid/graphics/Paint;)V"
                val smali = if (insn is RegisterRangeInstruction) {
                    "invoke-static/range { v${insn.startRegister} .. v${insn.startRegister + 4} }, $target"
                } else {
                    val call = insn as Instruction35c
                    "invoke-static { v${call.registerC}, v${call.registerD}, v${call.registerE}, v${call.registerF}, v${call.registerG} }, $target"
                }
                method.replaceInstruction(index, smali)
                replaced++
            }
        }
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
