package org.ungoogled.patches.gmail

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel
import org.w3c.dom.Element
import java.io.File

/** The conversation list's rows: with sender pictures (Default and Comfortable density) and with checkboxes (Compact). */
private const val PICTURE_ROW = "res/layout/conversation_item_view.xml"
private const val COMPACT_ROW = "res/layout/conversation_item_view_compact.xml"
private const val DIMENS = "res/values/dimens.xml"
/** The gap above the subject and the snippet; Gmail also sets the snippet's margin from it in code. */
private const val LINE_GAP = "conv_list_item_details_padding_top"
/** Morphe reserves mobile codes 1000..9999 for configurations patches add (see ExtraCompactList.wrap). */
private const val MNC = "mnc9999"

/**
 * The spacing, tightened as -mnc9999 resource variants; text sizes stay. Picture rows (Default/Comfortable: 16dp
 * above the sender, 16dp below the snippet, a 40dp picture in a 72dp box, at least 88dp per row): 6dp above and
 * below, a 36dp picture. Compact (8dp above the sender, 8dp below, at least 56dp with a 48dp checkbox, and the star
 * hanging below the subject line): 4dp above, 3dp below. Lines 1dp apart instead of 3dp. Numbers carried over from
 * the build-time resource patch this replaces (issue #192/#299): measured on the emulator (420 dpi), picture rows
 * 96dp to 75dp apart, Compact rows 60dp to 50dp.
 */
private val SPACING = mapOf(
    PICTURE_ROW to mapOf(
        // view id (null = the row itself) to its new attributes
        null to mapOf("android:paddingBottom" to "6.0dip", "android:minHeight" to "48.0dip"),
        // 16 + 36 + 12 wide, 6 + 36 + 6 tall: the picture's top is level with the sender's name.
        "contact_image" to mapOf(
            "android:layout_width" to "64.0dip", "android:layout_height" to "48.0dip",
            "android:paddingTop" to "6.0dip", "android:paddingBottom" to "6.0dip", "android:paddingEnd" to "12.0dip",
        ),
        "senders" to mapOf("android:layout_marginTop" to "6.0dip"),
        "attachment_chips" to mapOf("android:paddingTop" to "4.0dip"),
    ),
    COMPACT_ROW to mapOf(
        null to mapOf("android:paddingBottom" to "3.0dip", "android:minHeight" to "44.0dip"),
        "compact_checkbox" to mapOf("android:layout_height" to "40.0dip", "android:paddingTop" to "4.0dip"),
        "senders" to mapOf("android:layout_marginTop" to "4.0dip"),
        "subject" to mapOf("android:layout_marginTop" to "2.0dip"),
        "star" to mapOf("android:layout_height" to "20.0dip"),
    ),
)

private val gmailExtraCompactListSettingPatch: ResourcePatch = resourcePatch {
    execute {
        decode("res/xml/general_preferences.xml", "res/values/strings.xml")
        document("res/xml/general_preferences.xml").use { xml ->
            val all = xml.getElementsByTagName("*")
            val density = (0 until all.length).map { all.item(it) as Element }
                .singleOrNull { it.getAttribute("android:key") == "gm-density" }
                ?: throw PatchException("general_preferences.xml: no gm-density row to add the switch next to")
            val row = xml.createElement("com.android.mail.ui.settings.preference.MultilineCheckboxPreference")
            row.setAttribute("android:persistent", "true")
            row.setAttribute("android:key", "ungoogled-extra-compact-list")
            row.setAttribute("android:title", "@string/ungoogled_extra_compact_list_title")
            row.setAttribute("android:summary", "@string/ungoogled_extra_compact_list_summary")
            row.setAttribute("android:defaultValue", "false")
            val parent = density.parentNode ?: throw PatchException("general_preferences.xml: gm-density has no parent")
            parent.insertBefore(row, density.nextSibling)
        }
        document("res/values/strings.xml").use { strings ->
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_extra_compact_list_title")
                    textContent = "Extra compact list"
                },
            )
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", "ungoogled_extra_compact_list_summary")
                    textContent = "Tighter spacing in the conversation list."
                },
            )
        }
    }
}

/**
 * Sharp-eyed copies of the two row layouts and the one line-gap dimen, written under an -mnc9999 qualifier that
 * nothing in stock Gmail ever sets: the default (-less) directories stay byte-for-byte what Gmail shipped, so the
 * switch defaulting off is really a no-op, not just a flag nobody reads. Gmail's own inflation picks the variant
 * once ExtraCompactList.wrap() (the bytecode half below) gives the Activity an override Configuration with
 * mnc=9999 while the switch is on.
 */
private val gmailExtraCompactListResourcePatch: ResourcePatch = resourcePatch(
    description = "Adds tightened -mnc9999 variants of the conversation list's row layouts.",
) {
    execute {
        decode(PICTURE_ROW, COMPACT_ROW, DIMENS)
        val res = this["res"]
        for ((path, views) in SPACING) {
            val src = File(res, path.removePrefix("res/"))
            if (!src.isFile) throw PatchException("$path not found")
            val outPath = "res/layout-$MNC/" + path.substringAfterLast('/')
            val out = File(res, outPath.removePrefix("res/"))
            out.parentFile.mkdirs()
            src.copyTo(out, overwrite = true)
            document(outPath).use { xml ->
                val root = xml.documentElement
                val all = xml.getElementsByTagName("*").let { list -> (0 until list.length).map { list.item(it) as Element } }
                fun view(id: String) = all.singleOrNull { it.getAttribute("android:id").substringAfter('/') == id }
                    ?: throw PatchException("$path: no view with id $id")
                for ((id, attributes) in views) {
                    val element = if (id == null) root else view(id)
                    for ((name, value) in attributes) {
                        if (!element.hasAttribute(name)) throw PatchException("$path: ${id ?: "the row"} has no $name")
                        element.setAttribute(name, value)
                    }
                }
                if (path == COMPACT_ROW) {
                    // The star sat under the date and reached below the subject line; now centred on the subject line.
                    val star = view("star")
                    val below = (0 until star.attributes.length).map { star.attributes.item(it).nodeName }
                        .singleOrNull { it.endsWith(":layout_constraintTop_toBottomOf") }
                        ?: throw PatchException("$path: the star is no longer placed under the date")
                    val app = below.substringBefore(':')
                    star.removeAttribute(below)
                    star.setAttribute("$app:layout_constraintTop_toTopOf", "@id/subject")
                    star.setAttribute("$app:layout_constraintBottom_toBottomOf", "@id/subject")
                }
            }
        }

        val dimensText = File(res, DIMENS.removePrefix("res/")).readText()
        if (!Regex("<dimen name=\"$LINE_GAP\">[^<]*</dimen>").containsMatchIn(dimensText)) {
            throw PatchException("$DIMENS: no $LINE_GAP")
        }
        val dimensOut = File(res, "values-$MNC/dimens.xml")
        dimensOut.parentFile.mkdirs()
        dimensOut.writeText(
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <dimen name=\"$LINE_GAP\">1.0dip</dimen>\n</resources>\n",
        )
    }
}

/**
 * AppCompatActivity's constructor: the only no-argument constructor that registers AppCompat's saved-state provider
 * under "androidx:appcompat" -- a key androidx keeps across releases, so the class is found without its obfuscated
 * name (same fingerprint Maps uses for Rectangle shapes / Black theme).
 */
private object GmailAppCompatActivityConstructorFingerprint : Fingerprint(
    name = "<init>",
    parameters = emptyList(),
    filters = listOf(string("androidx:appcompat")),
)

/** AppCompatActivity.attachBaseContext -- the base class every Gmail screen (MailActivityGmail included) descends from. */
private object GmailAppCompatAttachBaseContextFingerprint : Fingerprint(
    classFingerprint = GmailAppCompatActivityConstructorFingerprint,
    name = "attachBaseContext",
    returnType = "V",
    parameters = listOf("Landroid/content/Context;"),
    filters = listOf(methodCall(opcode = Opcode.INVOKE_SUPER, name = "attachBaseContext")),
)

/**
 * Routes every Activity's base Context through ExtraCompactList.wrap(), right before each super.attachBaseContext
 * (AppCompat's locale handling reaches it from more than one branch, so every super call is handled, last to first
 * so earlier indices stay valid).
 */
private val gmailActivityContextHookPatch: BytecodePatch = bytecodePatch(
    description = "Routes every Gmail Activity's base context through the extra-compact-list extension.",
) {
    extendWith(GMAIL_EXTENSION)

    execute {
        val method = GmailAppCompatAttachBaseContextFingerprint.method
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
                """
                    invoke-static { $context }, Lorg/ungoogled/gmail/ExtraCompactList;->wrap(Landroid/content/Context;)Landroid/content/Context;
                    move-result-object $context
                """,
            )
        }
    }
}

/** Gmail's sender picture drawable in the conversation list (photos, letter tiles, their outline) draws circles. */
private const val CANVAS = "Landroid/graphics/Canvas;"
private const val DRAW_CIRCLE = "drawCircle"

private val gmailSquareAvatarsPatch: BytecodePatch = bytecodePatch {
    extendWith(GMAIL_EXTENSION)

    execute {
        if (gmailExtraCompactListPatch.options["squareAvatars"]?.value != true) return@execute
        // The abstract drawable every sender picture extends: a static (Canvas, Rect, Paint) helper draws the circle,
        // and the picture itself is painted through a BitmapShader.
        val candidates = mutableListOf<String>()
        classDefForEach { c ->
            if (c.superclass != "Landroid/graphics/drawable/Drawable;" || AccessFlags.ABSTRACT.isSet(c.accessFlags).not()) return@classDefForEach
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
                val target = "Lorg/ungoogled/gmail/Avatars;->drawCircle(${CANVAS}FFFLandroid/graphics/Paint;)V"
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

private fun isDrawCircle(insn: com.android.tools.smali.dexlib2.iface.instruction.Instruction): Boolean {
    if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: return false
    return ref.definingClass == CANVAS && ref.name == DRAW_CIRCLE && ref.parameterTypes.map(CharSequence::toString) == listOf("F", "F", "F", "Landroid/graphics/Paint;")
}

@Suppress("unused")
val gmailExtraCompactListPatch: BytecodePatch = bytecodePatch(
    name = "Extra compact list",
    description = "A list-density switch in Settings (off by default) that tightens the conversation list further than Gmail's own Compact.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GMAIL)
    extendWith(GMAIL_EXTENSION)
    dependsOn(gmailExtraCompactListSettingPatch, gmailExtraCompactListResourcePatch, gmailActivityContextHookPatch, gmailSquareAvatarsPatch)

    booleanOption(
        key = "squareAvatars",
        default = false,
        title = "Square sender pictures",
        description = "Sender pictures in the conversation list as squares, as before 2014.",
    )

    execute {}
}
