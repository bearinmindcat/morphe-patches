package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private val logger = java.util.logging.Logger.getLogger("BlitzerPatch")

/**
 * Höchstleistung: Maps asks Android whether the battery saver is on, and with it on draws the navigation at 10 frames
 * a second and holds back elsewhere. Every such question in Maps' own code goes to Perf.powerSave instead, which
 * answers as Android does -- unless Höchstleistung is on (then "no").
 */
internal fun BytecodePatchContext.hookPowerSave() {
    val sites = mutableListOf<Pair<String, Pair<String, String>>>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            val code = m.implementation?.instructions ?: continue
            if (code.any { it.opcode == Opcode.INVOKE_VIRTUAL && isPowerSave(it) }) sites += c.type to (m.name to m.toString())
        }
    }
    if (sites.isEmpty()) throw PatchException("power save: Maps no longer asks for the battery saver")
    var n = 0
    for ((type, method) in sites) {
        val mm = mutableClassDefBy(type).methods.single { it.toString() == method.second }
        val ins = mm.implementation!!.instructions.toList()
        for (i in ins.indices.reversed()) {
            val x = ins[i]
            if (x.opcode != Opcode.INVOKE_VIRTUAL || !isPowerSave(x)) continue
            val r = (x as Instruction35c).registerC
            mm.replaceInstruction(i, "invoke-static { v$r }, $PERF->powerSave(Landroid/os/PowerManager;)Z")
            n++
        }
    }
    logger.info("Blitzer.de: battery saver asked through Perf at $n places")
}

private fun isPowerSave(i: com.android.tools.smali.dexlib2.iface.instruction.Instruction): Boolean {
    val r = (i as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return r.definingClass == "Landroid/os/PowerManager;" && r.name == "isPowerSaveMode" && r.parameterTypes.isEmpty()
}
