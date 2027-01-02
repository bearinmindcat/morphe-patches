package org.ungoogled.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import org.ungoogled.patches.waze.WazeConstants.COMPATIBILITY_WAZE

/**
 * The speedometer's over-the-limit sound player: logs "playing alert sound!" right before playing it,
 * and "no previous alert sound" the very first time -- a unique pair of strings, checked on 5.24.5.0
 * and 5.26.x. Its own class also holds the re-beep cooldowns (the constructor this patch edits).
 */
private object OverspeedBeepPlayFingerprint : Fingerprint(
    returnType = "Z",
    parameters = emptyList(),
    strings = listOf("playing alert sound!", "no previous alert sound"),
)

/**
 * This class re-beeps on the SAME speed limit only after Waze's own 180 000 ms (3 minute) cooldown --
 * a much shorter one (30 s) already applies when the limit itself just changed, and is left alone. With
 * the feature on, there is no cooldown here at all: the beep's own re-arm logic already requires the
 * speed to drop back to or under the limit before it can fire again (issue #348 -- "slow down, speed up
 * again, no sound"), so removing just this cooldown makes it beep every time, not merely sooner.
 */
@Suppress("unused")
val wazeOverspeedBeepPatch = bytecodePatch(
    name = "Beep every time over the limit",
    description = "Repeats the speed-limit sound every time you go back over it, not just once per limit.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeCustomizationPatch)

    execute {
        // Found structurally, not by name: the alert player's own constructor is the only one with two
        // "J" parameters (the two cooldowns, same-road first -- matches its Java source on every checked
        // version). The literal 180000L itself lives one step further back, in whichever DI factory
        // method builds this class (one case among many in a shared lambda there) -- patching it here
        // instead, at the single place both cooldowns are stored, needs no fingerprint on that method.
        val playMethod = OverspeedBeepPlayFingerprint.method
        val alertClass = mutableClassDefBy(playMethod.definingClass)
        val ctor = alertClass.methods.singleOrNull {
            it.name == "<init>" && it.parameterTypes.count { t -> t.toString() == "J" } == 2
        } ?: throw PatchException("the overspeed beep's cooldown constructor not found")
        val code = ctor.implementation!!.instructions.toList()
        val wides = code.withIndex().filter { (_, insn) -> insn.opcode == Opcode.IPUT_WIDE }
        if (wides.size != 2) {
            throw PatchException("expected 2 iput-wide in the overspeed beep constructor, found ${wides.size}")
        }
        val (at, insn) = wides.first()
        val register = (insn as TwoRegisterInstruction).registerA
        ctor.addInstructions(
            at,
            """
                invoke-static/range { v$register .. v${register + 1} }, $WAZE_CUSTOMIZATION->overspeedBeepInterval(J)J
                move-result-wide v$register
            """,
        )

        declareWazeToggle("repeatOverspeedBeep")
    }
}
