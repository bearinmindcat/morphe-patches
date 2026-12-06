package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private val logger = java.util.logging.Logger.getLogger("BlitzerPatch")

/**
 * Maps' speed limit manager (the sign beside the speedometer in navigation), handed to Limits.manager as it is made:
 * its own dump (speed limit, setting, visibility) goes into Blitzer.de's log while navigating -- why no sign shows.
 * Found by its dump's first line ("SpeedLimitManager: ").
 */
internal fun BytecodePatchContext.hookSpeedLimits() {
    var manager: String? = null
    mapsClassForEach { c ->
        for (m in c.methods) {
            val code = m.implementation?.instructions ?: continue
            if (code.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "SpeedLimitManager: " }) {
                if (manager != null && manager != c.type) throw PatchException("speed limits: more than one manager")
                manager = c.type
            }
        }
    }
    val type = manager ?: throw PatchException("speed limits: the speed limit manager not found")
    var n = 0
    for (init in mutableClassDefBy(type).methods.filter { it.name == "<init>" }) {
        val returns = init.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        for (at in returns.sortedDescending()) {
            init.addInstruction(at, "invoke-static/range { p0 .. p0 }, $LIMITS->manager(Ljava/lang/Object;)V")
            n++
        }
    }
    if (n == 0) throw PatchException("speed limits: the manager's constructor does not return")
    logger.info("Blitzer.de: speed limit manager $type")
}
