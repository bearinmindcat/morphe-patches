package org.ungoogled.patches.gmail

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * Gmail's sender picture drawable in the conversation list (photos, letter tiles, their outline) draws circles
 * through a static (Canvas, Rect, Paint) helper. Both "Square sender pictures" (GmailExtraCompactListPatch's
 * squareAvatars option) and "Hide sender pictures" (GmailHideSenderPicturesPatch) find that same drawable and
 * rewrite the same two drawCircle calls, to whichever org.ungoogled.gmail.Avatars method fits what each of
 * them selects. Issue #295: when both ran, whichever ran second used to find its drawCircle calls already
 * gone (rewritten by the other) and throw "expected one, found 0" -- these two functions make the search and
 * the rewrite tolerant of either having already run, so it does not matter which of the two patches runs
 * second: it still finds the class, and composes with whatever the first one already did instead of failing.
 */
private const val CANVAS = "Landroid/graphics/Canvas;"
private const val AVATARS = "Lorg/ungoogled/gmail/Avatars;"
private const val DRAW_CIRCLE = "drawCircle"

/** Gmail's own, unpatched Canvas.drawCircle(cx, cy, radius, paint) call. */
private fun isOriginalDrawCircle(insn: Instruction): Boolean {
    if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: return false
    return ref.definingClass == CANVAS && ref.name == DRAW_CIRCLE &&
        ref.parameterTypes.map(CharSequence::toString) == listOf("F", "F", "F", "Landroid/graphics/Paint;")
}

/** The Avatars method [insn] already calls in place of the circle draw, or null if it is not such a call. */
private fun avatarsCallTarget(insn: Instruction): String? {
    if (insn.opcode != Opcode.INVOKE_STATIC && insn.opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: return null
    if (ref.definingClass != AVATARS) return null
    return ref.name
}

/** Whether [insn] draws, or -- already rewritten by either sibling patch -- would draw, the circle or its outline. */
private fun isAvatarDrawCall(insn: Instruction): Boolean = isOriginalDrawCircle(insn) || avatarsCallTarget(insn) != null

/**
 * The abstract drawable every sender picture extends: a static (Canvas, Rect, Paint) helper draws the circle
 * (however it is currently rewritten, so this still finds the class once either sibling patch has already run),
 * and the picture itself is painted through a BitmapShader.
 */
internal fun BytecodePatchContext.findAvatarDrawableType(): String {
    val candidates = mutableListOf<String>()
    classDefForEach { c ->
        if (c.superclass != "Landroid/graphics/drawable/Drawable;" || !AccessFlags.ABSTRACT.isSet(c.accessFlags)) return@classDefForEach
        val helper = c.methods.any { m ->
            AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "V" &&
                m.parameterTypes.map(CharSequence::toString) == listOf(CANVAS, "Landroid/graphics/Rect;", "Landroid/graphics/Paint;") &&
                m.implementation?.instructions?.any(::isAvatarDrawCall) == true
        }
        val shader = c.methods.any { m ->
            m.implementation?.instructions?.any { insn ->
                insn.opcode == Opcode.NEW_INSTANCE && ((insn as ReferenceInstruction).reference.toString() == "Landroid/graphics/BitmapShader;")
            } == true
        }
        if (helper && shader) candidates += c.type
    }
    return candidates.singleOrNull() ?: throw PatchException("sender picture drawable: expected one, found ${candidates.size}")
}

/**
 * Routes every sender-picture circle draw call in [type] to [target] -- unless a call is already routed to one
 * of [composeWith]'s keys (the sibling patch ran first), in which case it is routed to that key's value instead,
 * composing both effects rather than losing what the sibling already did.
 *
 * @return How many circle draw calls now reflect this (expected: 2, the picture or letter tile and its outline).
 */
internal fun BytecodePatchContext.rewriteAvatarDrawCalls(type: String, target: String, composeWith: Map<String, String> = emptyMap()): Int {
    var count = 0
    for (method in mutableClassDefBy(type).methods) {
        val code = method.implementation?.instructions?.toList() ?: continue
        for ((index, insn) in code.withIndex()) {
            val existing = avatarsCallTarget(insn)
            if (!isOriginalDrawCircle(insn) && existing == null) continue
            count++
            val finalTarget = existing?.let { composeWith[it] ?: it } ?: target
            if (existing == finalTarget) continue // already there, by this call or the sibling patch's
            val call = "$AVATARS->$finalTarget(${CANVAS}FFFLandroid/graphics/Paint;)V"
            val smali = if (insn is RegisterRangeInstruction) {
                "invoke-static/range { v${insn.startRegister} .. v${insn.startRegister + 4} }, $call"
            } else {
                val insn35c = insn as Instruction35c
                "invoke-static { v${insn35c.registerC}, v${insn35c.registerD}, v${insn35c.registerE}, v${insn35c.registerF}, v${insn35c.registerG} }, $call"
            }
            method.replaceInstruction(index, smali)
        }
    }
    return count
}
