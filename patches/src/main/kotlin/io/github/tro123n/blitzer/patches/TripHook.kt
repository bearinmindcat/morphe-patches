package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private val logger = java.util.logging.Logger.getLogger("BlitzerPatch")

/**
 * The route you picked on the directions screen. Maps keeps the screen's trips in a state object: its trips by index
 * and the primary one's index -- the route drawn highlighted, the one you tapped. Every such state reports itself to
 * Steer.trips as it is made (at the end of its constructor, its fields set); Steer.primaryOf reads the index.
 * Found by its own log line ("primaryTripIndex %d is not found in the tripsAndIndices() map."), whose method reads
 * the index first.
 */
internal fun BytecodePatchContext.hookPrimaryTrip() {
    var state: String? = null
    var getter: String? = null
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (m.parameterTypes.isNotEmpty()) continue
            val code = m.implementation?.instructions?.toList() ?: continue
            if (code.none { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string?.startsWith("primaryTripIndex %d is not found") == true }) continue
            val index = code.firstNotNullOfOrNull { i ->
                if (i.opcode != Opcode.INVOKE_VIRTUAL) null
                else ((i as ReferenceInstruction).reference as? MethodReference)
                    ?.takeIf { r -> r.definingClass == c.type && r.returnType == "I" && r.parameterTypes.isEmpty() }?.name
            } ?: continue
            if (state != null && state != c.type) throw PatchException("primary trip: more than one state class")
            state = c.type
            getter = index
        }
    }
    val type = state ?: throw PatchException("primary trip: the directions screen's trips state not found")
    val index = getter!!
    val made = mutableListOf<ClassDef>()
    mapsClassForEach { c -> if (c.superclass == type && !AccessFlags.ABSTRACT.isSet(c.accessFlags)) made += c }
    if (made.isEmpty()) throw PatchException("primary trip: no class makes $type")
    replaceStub(
        STEER, "primaryOf", listOf("Ljava/lang/Object;"), "I", 2,
        """
            check-cast p0, $type
            invoke-virtual { p0 }, $type->$index()I
            move-result v0
            return v0
        """,
    )
    for (c in made) {
        for (init in mutableClassDefBy(c.type).methods.filter { it.name == "<init>" }) {
            val returns = init.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
            if (returns.isEmpty()) throw PatchException("primary trip: ${c.type}'s constructor does not return")
            for (at in returns.sortedDescending()) init.addInstruction(at, "invoke-static/range { p0 .. p0 }, $STEER->trips(Ljava/lang/Object;)V")
        }
    }
    logger.info("Blitzer.de: primary trip through $type->$index (made by ${made.map { it.type }})")
}
