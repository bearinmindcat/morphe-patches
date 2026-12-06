package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private val logger = java.util.logging.Logger.getLogger("BlitzerPatch")

/**
 * Maps' own speed limit sign. Its source (the class the speed limit manager's model is made with) gets two switches
 * from Google's server settings: whether the limit is shown while driving without navigation, and whether in every
 * country rather than only those on a server list. Off (as Google sends them to many phones), only the speedometer
 * shows. Both go through Limits.server first, which turns them on (unless switched off in Blitzer.de's settings).
 *
 * Found by the manager's dump ("speedLimitSettingEnabled: "): the model it reads, the model's constructor's source
 * type, whose constructor takes the two booleans.
 */
internal fun BytecodePatchContext.hookSpeedLimits() {
    var dumpModel: String? = null
    mapsClassForEach { c ->
        if (dumpModel != null) return@mapsClassForEach
        for (m in c.methods) {
            val code = m.implementation?.instructions?.toList() ?: continue
            if (code.none { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "speedLimitSettingEnabled: " }) continue
            // The manager's dump: the first field it reads is the model's.
            val f = code.firstOrNull { it.opcode == Opcode.IGET_OBJECT }?.let { (it as ReferenceInstruction).reference as FieldReference }
                ?: continue
            dumpModel = f.type
        }
    }
    val model = dumpModel ?: throw PatchException("speed limits: the speed limit manager not found")
    val modelInit = mutableClassDefBy(model).methods.filter { it.name == "<init>" }
    val source = modelInit.mapNotNull { it.parameterTypes.getOrNull(1)?.toString() }.distinct().singleOrNull()
        ?: throw PatchException("speed limits: the model's source not found")
    val inits = mutableClassDefBy(source).methods.filter { m ->
        m.name == "<init>" && m.parameterTypes.map { it.toString() }.let { p -> "Ljava/util/concurrent/Executor;" in p && p.count { it == "Z" } == 2 }
    }
    if (inits.size != 1) throw PatchException("speed limits: ${inits.size} constructors of $source with the two switches")
    val init = inits.single()
    val params = init.parameterTypes.map { it.toString() }
    val regs = init.implementation!!.registerCount
    val paramRegs = 1 + params.sumOf { if (it == "J" || it == "D") 2 else 1 }
    var reg = regs - paramRegs + 1   // p1
    val smali = StringBuilder()
    for (p in params) {
        if (p == "Z") smali.append("invoke-static/range { v$reg .. v$reg }, $LIMITS->server(Z)Z\nmove-result v$reg\n")
        reg += if (p == "J" || p == "D") 2 else 1
    }
    init.addInstructions(0, smali.toString())
    logger.info("Blitzer.de: speed limits through $source (model $model)")
}
