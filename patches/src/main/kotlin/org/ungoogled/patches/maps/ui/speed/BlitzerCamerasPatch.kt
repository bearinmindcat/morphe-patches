package org.ungoogled.patches.maps.ui.speed

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS
import java.util.logging.Logger

/** org.ungoogled.ui.BlitzerView: where Maps' map is looking, for Blitzer.de. */
private const val VIEW = "Lorg/ungoogled/ui/BlitzerView;"
private const val SLOTS = 3
private val ZOOM_MIN = java.lang.Float.floatToRawIntBits(2.0f)
private val ZOOM_MAX = java.lang.Float.floatToRawIntBits(21.0f)
private val logger = Logger.getLogger("BlitzerCamerasPatch")

/** A class shaped like Maps' camera position: the constructor that clamps its zoom, and the fields BlitzerDe reads. */
private class CameraShape(val type: String, val ctor: Method, val zoomField: String, val targetField: String)

private fun isFloat(insn: Instruction, bits: Int): Boolean {
    if (insn.opcode != Opcode.CONST_HIGH16 && insn.opcode != Opcode.CONST) return false
    val value = (insn as? NarrowLiteralInstruction)?.narrowLiteral ?: return false
    // const/high16 carries the top 16 bits; dexlib2 hands them back shifted, but accept either.
    return value == bits || (insn.opcode == Opcode.CONST_HIGH16 && value == bits ushr 16)
}

private fun ownField(insn: Instruction, classDef: ClassDef, opcode: Opcode): FieldReference? {
    if (insn.opcode != opcode) return null
    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: return null
    return if (ref.definingClass == classDef.type) ref else null
}

/**
 * Maps' camera position, found by its shape because R8 renames it every build: three or more
 * float fields (zoom, tilt, bearing) and an object one (the target), and a constructor that clamps
 * the zoom to [2, 21] -- the zoom field is the first float it stores after the 21.
 */
private fun cameraShape(classDef: ClassDef): CameraShape? {
    if (classDef.type.startsWith("Lorg/ungoogled/")) return null
    val fields = classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (fields.count { it.type == "F" } < 3 || fields.none { it.type.startsWith("L") }) return null
    for (ctor in classDef.methods) {
        if (ctor.name != "<init>") continue
        val code = ctor.implementation?.instructions?.toList() ?: continue
        val max = code.indexOfFirst { isFloat(it, ZOOM_MAX) }
        if (max < 0 || code.none { isFloat(it, ZOOM_MIN) }) continue
        val zoom = code.drop(max).firstNotNullOfOrNull { insn ->
            ownField(insn, classDef, Opcode.IPUT)?.takeIf { it.type == "F" }?.name
        } ?: continue
        val target = code.firstNotNullOfOrNull { insn ->
            ownField(insn, classDef, Opcode.IPUT_OBJECT)?.takeIf { it.type.startsWith("L") && !it.type.startsWith("Ljava/") }?.name
        } ?: ""
        return CameraShape(classDef.type, ctor, zoom, target)
    }
    return null
}

/**
 * Hands each new position to BlitzerView.mapCamera[slot], right after the constructor's call to its
 * parent's: the register it passed holds an initialised `this` there, whatever the method does later.
 */
private fun BytecodePatchContext.hookCamera(shape: CameraShape, slot: Int) {
    val cls = mutableClassDefBy(shape.type)
    val ctor = cls.methods.single { it.name == "<init>" && it.parameterTypes == shape.ctor.parameterTypes }
    val code = ctor.implementation!!.instructions
    val superCall = code.indexOfFirst { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        (insn.opcode == Opcode.INVOKE_DIRECT || insn.opcode == Opcode.INVOKE_DIRECT_RANGE) &&
            ref != null && ref.name == "<init>" && (ref.definingClass == cls.superclass || ref.definingClass == cls.type)
    }
    if (superCall < 0) throw PatchException("${shape.type}: no call to the parent constructor")
    val self = when (val insn = code[superCall]) {
        is Instruction35c -> insn.registerC
        is Instruction3rc -> insn.startRegister
        else -> throw PatchException("${shape.type}: unexpected parent constructor call ${insn.opcode}")
    }
    ctor.addInstruction(superCall + 1, "invoke-static/range { v$self .. v$self }, $VIEW->mapCamera$slot(Ljava/lang/Object;)V")
}

@Suppress("unused")
val blitzerCamerasPatch = bytecodePatch(
    name = "Blitzer.de cameras",
    description = "Puts Blitzer.de's live mobile speed traps, trailers, police checks and fixed cameras on the map -- " +
        "around you, wherever you scroll the map to, along your route and around places you open, also while " +
        "navigating and searching -- and chimes and shows a note when one is coming up ahead. Refreshed every 5 " +
        "minutes while Maps is open (2 to 15, your choice), with filters for each kind. Off until turned on in " +
        "Waze & external data source, a row on the account sheet, because it downloads them from blitzer.de's map.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // Location, alerts and pins are the speed cameras' (SpeedCameras); BlitzerDe is their Blitzer.de part.
    dependsOn(speedCamerasPatch)

    execute {
        markPatched("blitzerCamerasPatched")

        // Following the map: best effort. When Maps' camera position cannot be found, Blitzer.de still
        // loads around you, along your route and around places you open, and the patch still applies.
        try {
            val shapes = mutableListOf<CameraShape>()
            classDefForEach { classDef -> cameraShape(classDef)?.let { shapes += it } }
            if (shapes.isEmpty() || shapes.size > SLOTS) {
                logger.warning("Blitzer.de: map camera not found (${shapes.size} candidates: ${shapes.map { it.type }}); not following the map")
                return@execute
            }
            shapes.forEachIndexed { slot, shape -> hookCamera(shape, slot) }
            val spec = shapes.joinToString("|") { "${it.type},${it.zoomField},${it.targetField}" }
            val fields = mutableClassDefBy(VIEW).methods.single { it.name == "fields" && it.parameterTypes.isEmpty() }
            if (fields.implementation!!.instructions.first().opcode != Opcode.CONST_4) {
                throw PatchException("BlitzerView.fields() no longer starts with const/4 v0, 0x0")
            }
            fields.replaceInstruction(0, "const-string v0, \"$spec\"")
            logger.info("Blitzer.de: following the map through $spec")
        } catch (e: Exception) {
            logger.warning("Blitzer.de: not following the map: $e")
        }
    }
}
