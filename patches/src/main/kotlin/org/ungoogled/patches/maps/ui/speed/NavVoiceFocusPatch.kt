package org.ungoogled.patches.maps.ui.speed

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.maps.ui.SHAPES
import org.ungoogled.patches.maps.ui.activityContextHookPatch
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS

/**
 * Maps' one audio-focus request point for its own navigation sounds (spoken turn instructions, lane advice,
 * the pre-instruction "ding", reroute/arrival responses, ...): a single method building an
 * `AudioFocusRequest` from a caller-given focus-gain int and asking `AudioManager` for it, right there. Found
 * structurally (issue #308): the only method in Maps' own code that both constructs
 * `AudioFocusRequest.Builder(int)` and calls `AudioManager.requestAudioFocus(AudioFocusRequest)` -- library
 * audio (ExoPlayer's own AudioFocusManager) builds and requests in two different methods, so it never matches.
 */
private object AudioFocusFilters {
    fun Method.buildsFocusRequest() = implementation?.instructions?.any { insn ->
        insn.opcode == Opcode.INVOKE_DIRECT &&
            ((insn as ReferenceInstruction).reference as? MethodReference)?.let {
                it.definingClass == "Landroid/media/AudioFocusRequest\$Builder;" && it.name == "<init>" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("I")
            } == true
    } == true

    fun Method.requestsFocus() = implementation?.instructions?.any { insn ->
        insn.opcode == Opcode.INVOKE_VIRTUAL &&
            ((insn as ReferenceInstruction).reference as? MethodReference)?.let {
                it.definingClass == "Landroid/media/AudioManager;" && it.name == "requestAudioFocus" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/media/AudioFocusRequest;")
            } == true
    } == true
}

/**
 * Lets navigation's spoken prompts play without taking audio focus, so music and podcasts keep their volume
 * instead of being ducked or paused (issue #308). Off by default: Maps' own behaviour (duck or pause other
 * audio, depending on the kind of prompt) is unchanged until the Customization switch is turned on.
 */
@Suppress("unused")
val navVoiceFocusPatch = bytecodePatch(
    name = "Don't duck media for voice guidance",
    description = "Navigation's spoken prompts no longer take audio focus, so music and podcasts keep their " +
        "volume instead of being ducked or paused. Off by default.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // NAV_VOICE_NO_DUCK is refreshed from the Customization switch at every Activity attach.
    dependsOn(sharedExtensionPatch, activityContextHookPatch)

    execute {
        markPatched("navVoiceFocusPatched")

        with(AudioFocusFilters) {
            val candidates = mutableListOf<Pair<String, Method>>()
            classDefForEach { c ->
                if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
                for (m in c.methods) {
                    if (m.buildsFocusRequest() && m.requestsFocus()) candidates += c.type to m
                }
            }
            val (owner, found) = candidates.singleOrNull()
                ?: throw PatchException("navigation audio focus request: found ${candidates.size} methods")
            val method = mutableClassDefBy(owner).methods.single {
                it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameterTypes.map(CharSequence::toString) &&
                    it.returnType == found.returnType
            }
            if (method.returnType != "Z") throw PatchException("navigation audio focus request method does not return boolean")
            if (AccessFlags.STATIC.isSet(method.accessFlags)) throw PatchException("navigation audio focus request method is unexpectedly static")
            val impl = method.implementation!!
            if (impl.registerCount - method.parameterTypes.size - 1 < 1) {
                throw PatchException("navigation audio focus request method has no local register")
            }
            // Pretend the request succeeded, without ever asking AudioManager: other apps are never told to
            // duck or pause, and Maps proceeds exactly as it does on a real grant.
            method.addInstructionsWithLabels(
                0,
                """
                    sget-boolean v0, $SHAPES->NAV_VOICE_NO_DUCK:Z
                    if-eqz v0, :take_focus
                    const/4 v0, 0x1
                    return v0
                    :take_focus
                """,
                ExternalLabel("take_focus", impl.instructions.first()),
            )
        }
    }
}
