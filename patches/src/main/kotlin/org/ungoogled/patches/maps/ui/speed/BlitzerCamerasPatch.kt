package org.ungoogled.patches.maps.ui.speed

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.ungoogled.patches.maps.ui.customization.accountSheet
import org.ungoogled.patches.maps.ui.mapsId
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS
import org.ungoogled.patches.shared.addInstructionsAtLabel
import org.w3c.dom.Element
import java.util.logging.Logger

/** org.ungoogled.ui.BlitzerView: where Maps' map is looking, for Blitzer.de. */
private const val VIEW = "Lorg/ungoogled/ui/BlitzerView;"
/** The account sheet row's listener: opens the Blitzer.de page with the sheet left open behind it. */
private const val OPEN_BLITZER = "Lorg/ungoogled/ui/CustomizationActivity\$OpenBlitzer;"
private const val SLOTS = 3
/** What the camera position class was called in the Maps builds this bundle was made with. */
private const val KNOWN_CAMERA = "Lbjow;"
private val ZOOM_MIN = java.lang.Float.floatToRawIntBits(2.0f)
private val ZOOM_MAX = java.lang.Float.floatToRawIntBits(21.0f)
private val FULL_TURN = java.lang.Float.floatToRawIntBits(360.0f)
private val TILT_MAX = java.lang.Float.floatToRawIntBits(90.0f)
/** Icons for the account sheet row, the first Maps has: a speedometer, a camera, a police badge ... a car. */
private val ROW_ICONS = listOf(
    "gs_speed_vd_theme_24", "gs_speed_camera_vd_theme_24", "gs_photo_camera_vd_theme_24", "gs_local_police_vd_theme_24",
    "gs_warning_vd_theme_24", "gs_directions_car_vd_theme_24",
)
private val logger = Logger.getLogger("BlitzerCamerasPatch")

/** A class shaped like Maps' camera position: the constructor that clamps its zoom, and the fields BlitzerDe reads. */
private class CameraShape(
    val type: String,
    val ctor: Method,
    val zoomField: String,
    val bearingField: String,
    val tiltField: String,
    val objectFields: List<String>,
) {
    var targetField = ""
    var score = 0
}

private fun isFloat(insn: Instruction, bits: Int): Boolean {
    if (insn.opcode != Opcode.CONST_HIGH16 && insn.opcode != Opcode.CONST) return false
    val value = (insn as? NarrowLiteralInstruction)?.narrowLiteral ?: return false
    // const/high16 carries the top 16 bits; dexlib2 hands them back shifted, but accept either.
    return value == bits || (insn.opcode == Opcode.CONST_HIGH16 && value == bits ushr 16)
}

private fun hasZoomLimits(method: Method): Boolean {
    val code = method.implementation?.instructions ?: return false
    return code.any { isFloat(it, ZOOM_MAX) } && code.any { isFloat(it, ZOOM_MIN) }
}

private fun isStatic(flags: Int) = AccessFlags.STATIC.isSet(flags)

/** The float field of [classDef] that [insn] stores into, if it does. */
private fun ownFloat(insn: Instruction, classDef: ClassDef): String? {
    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: return null
    return ref.takeIf { insn.opcode == Opcode.IPUT && it.definingClass == classDef.type && it.type == "F" }?.name
}

/**
 * Maps' camera position, found by its shape because R8 renames it every build: three or more float
 * fields (zoom, tilt, bearing) and an object one (the target), and a constructor that clamps the zoom
 * to [2, 21], itself or through a static float helper in [clamps]. The zoom field is the first float
 * the constructor stores after that; the bearing the first after a 360 (its wrap-around), the tilt the
 * first after a 90 (its limit), when there are such.
 */
private fun cameraShape(classDef: ClassDef, clamps: Set<String>): CameraShape? {
    if (classDef.type.startsWith("Lorg/ungoogled/")) return null
    val fields = classDef.fields.filter { !isStatic(it.accessFlags) }
    if (fields.count { it.type == "F" } < 3 || fields.none { it.type.startsWith("L") }) return null
    for (ctor in classDef.methods) {
        if (ctor.name != "<init>") continue
        val code = ctor.implementation?.instructions?.toList() ?: continue
        var clampAt = code.indexOfFirst { isFloat(it, ZOOM_MAX) }
        if (clampAt >= 0 && code.none { isFloat(it, ZOOM_MIN) }) clampAt = -1
        if (clampAt < 0) {
            clampAt = code.indexOfFirst { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                insn.opcode == Opcode.INVOKE_STATIC && ref != null && "${ref.definingClass}->${ref.name}" in clamps
            }
        }
        if (clampAt < 0) continue
        val zoom = code.drop(clampAt).firstNotNullOfOrNull { ownFloat(it, classDef) } ?: continue
        fun floatAfter(bits: Int, vararg not: String): String {
            val at = code.indexOfFirst { isFloat(it, bits) }
            if (at < 0) return ""
            return code.drop(at).firstNotNullOfOrNull { insn -> ownFloat(insn, classDef)?.takeIf { it !in not } } ?: ""
        }
        val bearing = floatAfter(FULL_TURN, zoom)
        val tilt = floatAfter(TILT_MAX, zoom, bearing)
        val objects = code.mapNotNull { insn ->
            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
            ref?.takeIf {
                insn.opcode == Opcode.IPUT_OBJECT && it.definingClass == classDef.type &&
                    it.type.startsWith("L") && !it.type.startsWith("Ljava/")
            }
        }.distinctBy { it.name }.map { "${it.name}:${it.type}" }
        return CameraShape(classDef.type, ctor, zoom, bearing, tilt, objects)
    }
    return null
}

/** Maps' LatLng: the type whose toString writes "lat/lng: (". */
private fun BytecodePatchContext.printsLatLng(type: String) = classDefByOrNull(type)?.methods?.any { m ->
    m.implementation?.instructions?.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "lat/lng: (" } == true
} == true

/** A point type: two or more double getters or fields (its latitude and longitude). */
private fun BytecodePatchContext.looksLikePoint(type: String) = classDefByOrNull(type)?.let { c ->
    c.methods.count { it.returnType == "D" && it.parameterTypes.isEmpty() } >= 2 ||
        c.fields.count { !isStatic(it.accessFlags) && it.type == "D" } >= 2
} == true

/** How much [shape] looks like the camera position, and which of its objects is the target. */
private fun BytecodePatchContext.rate(shape: CameraShape) {
    var score = 0
    if (shape.type == KNOWN_CAMERA) score += 4
    if (shape.zoomField == "q") score += 2
    if (shape.bearingField.isNotEmpty()) score += 1
    val objects = shape.objectFields.map { it.substringBefore(':') to it.substringAfter(':') }
    val latLng = objects.firstOrNull { printsLatLng(it.second) }
    val point = objects.firstOrNull { looksLikePoint(it.second) }
    when {
        latLng != null -> score += 3
        point != null -> score += 1
    }
    shape.targetField = (latLng ?: point ?: objects.firstOrNull())?.first ?: ""
    val floats = classDefByOrNull(shape.type)?.fields?.count { !isStatic(it.accessFlags) && it.type == "F" } ?: 0
    if (floats in 3..6) score += 1
    shape.score = score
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

/** org.ungoogled.ui.BlitzerRoute: the last metres before a camera, coloured on Maps' own route line. */
private const val ROUTE = "Lorg/ungoogled/ui/BlitzerRoute;"
/** Marks the road stretches BlitzerRoute adds: the three fields' presence bits and BlitzerRoute.MARK. */
private const val OUR_BITS = 0x20000007
/** BlitzerRoute.MARKER: the style id of our styled segments. */
private const val BLITZER_STYLE = 1999999001

/** Maps' route line as it is drawn: its toString starts with the road stretches that carry the traffic colours. */
private object RenderablePolylineFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("RenderablePolyline(roadStretches=")),
)

/** A polyline's toString ("Polyline{"): the route line's line. */
private object LinePolylineFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("Polyline{")),
)

/** A LatLng's toString ("lat/lng: ("): a point's position. */
private object LinePositionFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("lat/lng: (")),
)

private fun Instruction.fieldOf() = (this as? ReferenceInstruction)?.reference as? FieldReference
private fun Instruction.methodOf() = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun MethodReference.parameterNames() = parameterTypes.map { it.toString() }
private fun isPublic(flags: Int) = AccessFlags.PUBLIC.isSet(flags)
/** Opcodes by set, not by name: dexlib2's Opcode has a `name` field of its own ("const/4"). */
private val LITERALS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16)
private val FIELD_READS = setOf(
    Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
)

/** A protobuf enum's numbers by name, from its <clinit>: each constant is <init>(name, ordinal, number). */
private fun enumNumbers(classDef: ClassDef): Map<String, Int> {
    val code = classDef.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions ?: return emptyMap()
    val literals = HashMap<Int, Int>()
    val strings = HashMap<Int, String>()
    val out = HashMap<String, Int>()
    for (i in code) {
        if (i is NarrowLiteralInstruction && i is OneRegisterInstruction && i.opcode in LITERALS) {
            literals[i.registerA] = i.narrowLiteral
            strings.remove(i.registerA)
        } else if (i.opcode == Opcode.CONST_STRING || i.opcode == Opcode.CONST_STRING_JUMBO) {
            val r = (i as OneRegisterInstruction).registerA
            strings[r] = ((i as ReferenceInstruction).reference as StringReference).string
            literals.remove(r)
        } else if (i.opcode == Opcode.INVOKE_DIRECT && i.methodOf()?.let { it.name == "<init>" && it.definingClass == classDef.type } == true) {
            val call = i as FiveRegisterInstruction
            if (call.registerCount != 4) continue
            val name = strings[call.registerD] ?: continue
            out[name] = literals[call.registerF] ?: continue
        }
    }
    return out
}

/** Replaces the stub [name] of [owner] with [smali]; static, package-private. */
private fun BytecodePatchContext.replaceStub(owner: String, name: String, parameters: List<String>, returnType: String, registers: Int, smali: String) {
    val cls = mutableClassDefBy(owner)
    cls.methods.remove(cls.methods.singleOrNull { it.name == name } ?: throw PatchException("$owner->$name not found"))
    cls.methods.add(
        ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returnType,
            AccessFlags.STATIC.value, null, null, MutableMethodImplementation(registers),
        ).toMutable().apply { addInstructions(0, smali) },
    )
}

/** A text for a smali const-string: quotes, backslashes and line breaks escaped, kept short. */
private fun smaliText(text: String) = text.take(160).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

/** The static field an enum constant named [name] is kept in, from the enum's <clinit>. */
private fun enumField(classDef: ClassDef, name: String): String? {
    val code = classDef.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions?.toList() ?: return null
    val at = code.indexOfFirst { i -> i.opcode == Opcode.CONST_STRING && ((i as ReferenceInstruction).reference as StringReference).string == name }
    if (at < 0) return null
    return code.drop(at).firstNotNullOfOrNull { i -> i.fieldOf()?.takeIf { i.opcode == Opcode.SPUT_OBJECT && it.definingClass == classDef.type } }?.name
}

/** What BlitzerRoute's own colours need besides the route line: the styled segments, found with it. */
private class Segments(
    val stylesField: String,
    val segment: String, val caseField: String, val caseValue: Int, val valueField: String, val holderField: String,
    val range: String, val rangeStart: String, val rangeLength: String,
    val holder: String, val holderStyle: String,
)

/**
 * The route line hook: every renderable route polyline, as its constructor ends, hands its road stretches and
 * its styled segments to BlitzerRoute.stretches and .segments and keeps what comes back. The extension's stubs
 * read the polyline's line and travel mode and a line's points, and make road stretches and styled segments
 * through the messages' own builders. Everything is found from toString texts, an enum's names and shapes.
 * Returns what the own colours need (null when the styled segments were not found).
 */
private fun BytecodePatchContext.hookRouteColour(): Segments? {
    fun missing(what: String): Nothing = throw PatchException("$what not found")
    val toString = RenderablePolylineFingerprint.method
    val renderable = toString.definingClass
    val code = toString.implementation!!.instructions.toList()

    // The road stretches: the list its toString walks first, each element cast to the stretch message. Of
    // that, three ints: the one handed to the style enum's forNumber is the style, the others start and length.
    val casts = code.withIndex().filter { it.value.opcode == Opcode.CHECK_CAST }.map { it.index }
    val cast = casts.firstOrNull() ?: missing("the road stretch")
    val stretch = ((code[cast] as ReferenceInstruction).reference as TypeReference).type
    val stretchesField = code.take(cast).firstNotNullOfOrNull { i ->
        i.fieldOf()?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == renderable && it.type == "Ljava/util/List;" }
    } ?: missing("the road stretches")
    val reads = code.withIndex().drop(cast).filter { (_, i) ->
        i.opcode == Opcode.IGET && i.fieldOf()?.let { it.definingClass == stretch && it.type == "I" } == true
    }.take(3)
    if (reads.size < 3) missing("a road stretch's start, length and style")
    val forNumber = code.withIndex().drop(cast).firstOrNull { (_, i) ->
        i.opcode == Opcode.INVOKE_STATIC && i.methodOf()?.let { it.parameterNames() == listOf("I") && it.returnType == it.definingClass } == true
    } ?: missing("the traffic style enum")
    val styleRegister = (forNumber.value as FiveRegisterInstruction).registerC
    val styleRead = reads.lastOrNull { (at, i) -> at < forNumber.index && (i as TwoRegisterInstruction).registerA == styleRegister }
        ?: missing("a road stretch's style")
    val (startField, metersField) = reads.filter { it != styleRead }.map { it.value.fieldOf()!! }
    val styleField = styleRead.value.fieldOf()!!
    val numbers = enumNumbers(classDefBy(forNumber.value.methodOf()!!.definingClass))
    val slower = numbers["SLOWER_TRAFFIC"] ?: missing("SLOWER_TRAFFIC")
    val jam = numbers["TRAFFIC_JAM"] ?: missing("TRAFFIC_JAM")

    // A new road stretch: the default one's builder, built (a fresh message), its fields set.
    val stretchClass = classDefBy(stretch)
    val ints = stretchClass.fields.filter { !isStatic(it.accessFlags) && it.type == "I" }
    val bitsField = ints.singleOrNull { it.name !in setOf(startField.name, metersField.name, styleField.name) }
        ?: missing("a road stretch's presence bits")
    val defaultField = stretchClass.fields.singleOrNull { isStatic(it.accessFlags) && it.type == stretch } ?: missing("the default road stretch")
    fun findMethod(type: String, name: String): Method? {
        var t: String? = type
        while (t != null && !t.startsWith("Ljava/")) {
            val cd = runCatching { classDefBy(t) }.getOrNull() ?: return null
            cd.methods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }?.let { return it }
            t = cd.superclass
        }
        return null
    }
    val toBuilder = findMethod(stretchClass.superclass ?: missing("the message class"), "toBuilder") ?: missing("toBuilder")
    val build = findMethod(toBuilder.returnType, "build") ?: missing("build")
    if (!isPublic(stretchClass.accessFlags) || (ints + defaultField).any { !isPublic(it.accessFlags) } ||
        !isPublic(toBuilder.accessFlags) || !isPublic(build.accessFlags)
    ) missing("public access to road stretches")

    // The polyline's line: the field whose line the constructor asks for its points; its travel mode: the enum
    // field naming DRIVE and WALK.
    val line = LinePolylineFingerprint.classDef
    val renderableClass = classDefBy(renderable)
    val ctorRef = renderableClass.methods.singleOrNull { it.name == "<init>" } ?: missing("the route line's constructor")
    val ctorCode = ctorRef.implementation!!.instructions.toList()
    val asked = ctorCode.firstNotNullOfOrNull { i ->
        if (i.opcode == Opcode.INVOKE_VIRTUAL && i.methodOf()?.definingClass == line.type) (i as FiveRegisterInstruction).registerC else null
    } ?: missing("the route line's points")
    val lineField = ctorCode.firstNotNullOfOrNull { i ->
        i.fieldOf()?.takeIf { i.opcode == Opcode.IPUT_OBJECT && it.definingClass == renderable && it.type == line.type && (i as TwoRegisterInstruction).registerA == asked }
    } ?: missing("the route line's line")
    val modeField = renderableClass.fields.firstOrNull { f ->
        if (isStatic(f.accessFlags) || !f.type.startsWith("L")) return@firstOrNull false
        val cd = runCatching { classDefBy(f.type) }.getOrNull() ?: return@firstOrNull false
        cd.superclass == "Ljava/lang/Enum;" && enumNames(cd).containsAll(listOf("DRIVE", "WALK"))
    } ?: missing("the route line's travel mode")
    val own = renderableClass.fields.filter { it.name in setOf(stretchesField.name, lineField.name, modeField.name) }
    if (!isPublic(renderableClass.accessFlags) || own.size != 3 || own.any { !isPublic(it.accessFlags) }) missing("public access to the route line")

    // A line's points and their positions, as for Avoid Flock cameras.
    val pointCount = line.methods.singleOrNull { !isStatic(it.accessFlags) && it.returnType == "I" && it.parameterTypes.isEmpty() && it.name != "hashCode" }
        ?: missing("the line's point count")
    val pointAt = line.methods.singleOrNull {
        !isStatic(it.accessFlags) && it.parameterNames() == listOf("I") && it.returnType.startsWith("L") && !it.returnType.startsWith("Ljava/")
    } ?: missing("the line's point getter")
    val point = pointAt.returnType
    val latLng = LinePositionFingerprint.method.definingClass
    val latLngOf = classDefBy(point).methods.singleOrNull { it.returnType == latLng && it.parameterTypes.isEmpty() } ?: missing("a point's position")
    val (lat, lng) = LinePositionFingerprint.method.implementation!!.instructions.mapNotNull { i -> i.fieldOf()?.takeIf { i.opcode == Opcode.IGET_WIDE } }
        .takeIf { it.size == 2 } ?: missing("a position's latitude and longitude")

    // The styled segments (for the own colours; optional): the list toString walks second, each element a
    // segment whose value, in case [caseValue], is a range (start, length) and whose holder has its style.
    val segments: Segments? = runCatching {
        val cast2 = casts.getOrNull(1) ?: missing("the styled segment")
        val segment = ((code[cast2] as ReferenceInstruction).reference as TypeReference).type
        val stylesField = code.subList(cast, cast2).lastOrNull { i ->
            i.opcode == Opcode.IGET_OBJECT && i.fieldOf()?.let { it.definingClass == renderable && it.type == "Ljava/util/List;" } == true
        }?.fieldOf() ?: missing("the styled segments")
        val after = code.drop(cast2)
        val caseRead = after.indexOfFirst { i -> i.opcode == Opcode.IGET && i.fieldOf()?.let { it.definingClass == segment && it.type == "I" } == true }
        if (caseRead < 0) missing("a styled segment's case")
        val caseField = after[caseRead].fieldOf()!!.name
        val caseValue = after.drop(caseRead).firstNotNullOfOrNull { i ->
            (i as? NarrowLiteralInstruction)?.takeIf { i.opcode in LITERALS }?.narrowLiteral
        } ?: missing("a styled segment's range case")
        val valueField = after.firstNotNullOfOrNull { i ->
            i.fieldOf()?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == segment && it.type == "Ljava/lang/Object;" }
        }?.name ?: missing("a styled segment's value")
        val range = after.drop(1).firstNotNullOfOrNull { i ->
            if (i.opcode == Opcode.CHECK_CAST) ((i as ReferenceInstruction).reference as TypeReference).type else null
        } ?: missing("a styled segment's range")
        val rangeInts = after.mapNotNull { i -> i.fieldOf()?.takeIf { i.opcode == Opcode.IGET && it.definingClass == range && it.type == "I" }?.name }.distinct()
        if (rangeInts.size < 2) missing("a range's start and length")
        val holderRef = after.firstNotNullOfOrNull { i ->
            i.fieldOf()?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == segment && it.type.startsWith("L") && it.type != "Ljava/lang/Object;" }
        } ?: missing("a styled segment's style holder")
        val holder = holderRef.type
        val styleOf = after.firstNotNullOfOrNull { i -> i.fieldOf()?.takeIf { i.opcode == Opcode.IGET && it.definingClass == holder && it.type == "I" } }?.name
            ?: missing("a styled segment's style")
        Segments(stylesField.name, segment, caseField, caseValue, valueField, holderRef.name, range, rangeInts[0], rangeInts[1], holder, styleOf)
    }.onFailure { logger.warning("Blitzer.de: no styled segments: $it") }.getOrNull()

    // The stubs.
    replaceStub(ROUTE, "slower", emptyList(), "I", 1, "const v0, $slower\nreturn v0")
    replaceStub(ROUTE, "jam", emptyList(), "I", 1, "const v0, $jam\nreturn v0")
    for ((stub, field) in listOf("line" to lineField, "mode" to modeField)) {
        replaceStub(
            ROUTE, stub, listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 1,
            """
                check-cast p0, $renderable
                iget-object p0, p0, $renderable->${field.name}:${field.type}
                return-object p0
            """,
        )
    }
    for ((stub, field) in listOf("start" to startField, "meters" to metersField, "style" to styleField, "bits" to bitsField)) {
        replaceStub(
            ROUTE, stub, listOf("Ljava/lang/Object;"), "I", 1,
            """
                check-cast p0, $stretch
                iget p0, p0, $stretch->${field.name}:I
                return p0
            """,
        )
    }
    replaceStub(
        ROUTE, "stretch", listOf("I", "I", "I"), "Ljava/lang/Object;", 5,
        """
            sget-object v0, $stretch->${defaultField.name}:$stretch
            invoke-virtual { v0 }, ${toBuilder.definingClass}->${toBuilder.name}()${toBuilder.returnType}
            move-result-object v0
            invoke-virtual { v0 }, ${build.definingClass}->${build.name}()${build.returnType}
            move-result-object v0
            check-cast v0, $stretch
            sget-object v1, $stretch->${defaultField.name}:$stretch
            if-ne v0, v1, :fresh
            const/4 v0, 0x0
            return-object v0
            :fresh
            iput p0, v0, $stretch->${styleField.name}:I
            iput p1, v0, $stretch->${startField.name}:I
            iput p2, v0, $stretch->${metersField.name}:I
            const v1, $OUR_BITS
            iput v1, v0, $stretch->${bitsField.name}:I
            return-object v0
        """,
    )
    replaceStub(
        ROUTE, "points", listOf("Ljava/lang/Object;"), "[D", 11,
        """
            check-cast p0, ${line.type}
            invoke-virtual { p0 }, ${line.type}->${pointCount.name}()I
            move-result v2
            mul-int/lit8 v3, v2, 0x2
            new-array v3, v3, [D
            const/4 v4, 0x0
            :loop
            if-ge v4, v2, :done
            invoke-virtual { p0, v4 }, ${line.type}->${pointAt.name}(I)$point
            move-result-object v5
            invoke-virtual { v5 }, $point->${latLngOf.name}()$latLng
            move-result-object v5
            iget-wide v6, v5, $latLng->${lat.name}:D
            mul-int/lit8 v8, v4, 0x2
            aput-wide v6, v3, v8
            iget-wide v6, v5, $latLng->${lng.name}:D
            add-int/lit8 v8, v8, 0x1
            aput-wide v6, v3, v8
            add-int/lit8 v4, v4, 0x1
            goto :loop
            :done
            return-object v3
        """,
    )
    if (segments != null) with(segments) {
        fun defaultOf(type: String) = classDefBy(type).fields.singleOrNull { isStatic(it.accessFlags) && it.type == type }?.name
            ?: missing("the default $type")
        val rangeDefault = defaultOf(range)
        val holderDefault = defaultOf(holder)
        val segmentDefault = defaultOf(segment)
        // The holder's presence bit for its style: what Maps tests (and-int/lit8 1) after reading it.
        val counts = HashMap<String, Int>()
        classDefForEach { cd ->
            if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            for (m in cd.methods) {
                val c = m.implementation?.instructions?.toList() ?: continue
                for (k in 0 until c.size - 1) {
                    val f = c[k].fieldOf() ?: continue
                    if (c[k].opcode != Opcode.IGET || f.definingClass != holder || f.type != "I") continue
                    val next = c[k + 1]
                    if (next.opcode == Opcode.AND_INT_LIT8 && (next as NarrowLiteralInstruction).narrowLiteral == 1) counts.merge(f.name, 1, Int::plus)
                }
            }
        }
        val holderBits = counts.maxByOrNull { it.value }?.key ?: missing("a style holder's presence bits")
        for (t in listOf(segment, range, holder)) {
            val cd = classDefBy(t)
            if (!isPublic(cd.accessFlags) || cd.fields.any { !isStatic(it.accessFlags) && !isPublic(it.accessFlags) && it.name in setOf(caseField, valueField, holderField, rangeStart, rangeLength, holderStyle, holderBits) }) {
                missing("public access to styled segments")
            }
        }
        replaceStub(
            ROUTE, "segment", listOf("I", "I", "I"), "Ljava/lang/Object;", 7,
            """
                sget-object v0, $range->$rangeDefault:$range
                invoke-virtual { v0 }, ${toBuilder.definingClass}->${toBuilder.name}()${toBuilder.returnType}
                move-result-object v0
                invoke-virtual { v0 }, ${build.definingClass}->${build.name}()${build.returnType}
                move-result-object v0
                check-cast v0, $range
                sget-object v1, $range->$rangeDefault:$range
                if-eq v0, v1, :none
                iput p0, v0, $range->$rangeStart:I
                iput p1, v0, $range->$rangeLength:I
                sget-object v1, $holder->$holderDefault:$holder
                invoke-virtual { v1 }, ${toBuilder.definingClass}->${toBuilder.name}()${toBuilder.returnType}
                move-result-object v1
                invoke-virtual { v1 }, ${build.definingClass}->${build.name}()${build.returnType}
                move-result-object v1
                check-cast v1, $holder
                sget-object v2, $holder->$holderDefault:$holder
                if-eq v1, v2, :none
                iput p2, v1, $holder->$holderStyle:I
                iget v2, v1, $holder->$holderBits:I
                or-int/lit8 v2, v2, 0x1
                iput v2, v1, $holder->$holderBits:I
                sget-object v2, $segment->$segmentDefault:$segment
                invoke-virtual { v2 }, ${toBuilder.definingClass}->${toBuilder.name}()${toBuilder.returnType}
                move-result-object v2
                invoke-virtual { v2 }, ${build.definingClass}->${build.name}()${build.returnType}
                move-result-object v2
                check-cast v2, $segment
                sget-object v3, $segment->$segmentDefault:$segment
                if-eq v2, v3, :none
                const v3, $caseValue
                iput v3, v2, $segment->$caseField:I
                iput-object v0, v2, $segment->$valueField:Ljava/lang/Object;
                iput-object v1, v2, $segment->$holderField:$holder
                return-object v2
                :none
                const/4 v0, 0x0
                return-object v0
            """,
        )
        replaceStub(
            ROUTE, "segmentStyle", listOf("Ljava/lang/Object;"), "I", 2,
            """
                check-cast p0, $segment
                iget-object v0, p0, $segment->$holderField:$holder
                if-eqz v0, :none
                iget v0, v0, $holder->$holderStyle:I
                return v0
                :none
                const/4 v0, -0x1
                return v0
            """,
        )
    }

    // The hook: before each return of the constructor, the lists BlitzerRoute hands back replace its own.
    // Straight-line code (no labels); the list goes first, the polyline second.
    val ctor = mutableClassDefBy(renderable).methods.single { it.name == "<init>" && it.parameterNames() == ctorRef.parameterNames() }
    val implementation = ctor.implementation!!
    val self = implementation.registerCount - (1 + ctor.parameterNames().sumOf { if (it == "J" || it == "D") 2 else 1 })
    fun pass(field: String, to: String) = if (self >= 1) {
        """
            iget-object v${self - 1}, v$self, $renderable->$field:Ljava/util/List;
            invoke-static/range { v${self - 1} .. v$self }, $ROUTE->$to(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;
            move-result-object v${self - 1}
            iput-object v${self - 1}, v$self, $renderable->$field:Ljava/util/List;
        """
    } else {
        """
            iget-object v1, v0, $renderable->$field:Ljava/util/List;
            invoke-static { v1, v0 }, $ROUTE->$to(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;
            move-result-object v1
            iput-object v1, v0, $renderable->$field:Ljava/util/List;
        """
    }
    val smali = pass(stretchesField.name, "stretches") + (segments?.let { pass(it.stylesField, "segments") } ?: "")
    val returns = implementation.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }.sortedDescending()
    if (returns.isEmpty()) missing("the route line constructor's return")
    for (at in returns) ctor.addInstructionsAtLabel(at, smali)

    // Last: the Blitzer.de page offers the setting only when all of it is in.
    replaceStub(ROUTE, "hooked", emptyList(), "Z", 1, "const/4 v0, 0x1\nreturn v0")
    logger.info(
        "Blitzer.de: route colour through $renderable (stretches ${stretchesField.name}, line ${lineField.name}, mode ${modeField.name}); " +
            "stretch $stretch (start ${startField.name}, length ${metersField.name}, style ${styleField.name}, bits ${bitsField.name}); " +
            "slower $slower, jam $jam; segments ${segments?.let { "${it.stylesField}: ${it.segment} case ${it.caseValue}, range ${it.range}, holder ${it.holder}.${it.holderStyle}" } ?: "none"}",
    )
    return segments
}

/**
 * BlitzerRoute's own colours: Maps turns a styled segment's style into a style id (BlitzerRoute.styleId gives
 * ours for our segments), and its route style lookup turns each piece's style id into a style: for ours,
 * BlitzerRoute.resolve answers with a style of the colour chosen, made by Maps' own builder of coloured transit
 * lines -- carrying its whole description when Maps' drawing engine draws the route (the engine knows only the
 * style ids of Maps' server; a style id of ours drew as a gap), made by the style table when Maps' code does.
 * That is how Maps draws its transit routes' coloured lines. Stubs: the style id and its number, the builder,
 * the table's maker and the default style maker.
 */
private fun BytecodePatchContext.hookRouteStyle(segments: Segments) {
    fun missing(what: String): Nothing = throw PatchException("$what not found")
    val renderable = RenderablePolylineFingerprint.method.definingClass

    // Segment -> style id: the method taking a styled segment and returning a style id (a class built from an int).
    val idOf = run {
        var found: Pair<String, Method>? = null
        classDefForEach { cd ->
            if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            for (m in cd.methods) {
                if (isStatic(m.accessFlags) || m.implementation == null || m.parameterNames() != listOf(segments.segment)) continue
                if (m.returnType == segments.segment || !m.returnType.startsWith("L") || m.returnType.startsWith("Ljava/")) continue
                if (found != null) throw PatchException("more than one style id of a styled segment")
                found = cd.type to m
            }
        }
        found ?: missing("the style id of a styled segment")
    }
    val idType = idOf.second.returnType
    val idCtor = classDefBy(idType).methods.singleOrNull { it.name == "<init>" && it.parameterNames() == listOf("I") } ?: missing("a style id's constructor")
    if (!isPublic(idCtor.accessFlags) || !isPublic(classDefBy(idType).accessFlags)) missing("public style ids")
    val idNumber = classDefBy(idType).methods.firstOrNull {
        it.name == "getNumber" && it.parameterTypes.isEmpty() && it.returnType == "I" && !isStatic(it.accessFlags) && isPublic(it.accessFlags)
    } ?: missing("a style id's number")

    // The style table: createStyle makes a style of a style message; the table holds that maker and offers the
    // same (Maps' code draws with the table's styles).
    var create: Method? = null
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in cd.methods) {
            val c = m.implementation?.instructions ?: continue
            if (m.parameterTypes.size == 1 && c.any { i -> i.opcode == Opcode.CONST_STRING && ((i as ReferenceInstruction).reference as StringReference).string == "createStyle" }) create = m
        }
    }
    val maker = create ?: missing("createStyle")
    val proto = maker.parameterNames().single()
    val made = maker.returnType
    var table: ClassDef? = null
    classDefForEach { cd ->
        if (cd.fields.any { !isStatic(it.accessFlags) && it.type == maker.definingClass } &&
            cd.methods.any { isPublic(it.accessFlags) && it.parameterNames() == listOf(proto) && it.returnType == made }
        ) table = cd
    }
    val tableClass = table ?: missing("the style table")
    val tableAdd = tableClass.methods.first { isPublic(it.accessFlags) && it.parameterNames() == listOf(proto) && it.returnType == made }
    if (!isPublic(tableClass.accessFlags) || !isPublic(classDefBy(proto).accessFlags)) missing("a public style table")

    // Maps' maker of coloured lines: (I I I List layer String [I [I [I [I) -> style message; its layer POLYLINE.
    var builderRef: Method? = null
    classDefForEach { cd ->
        for (m in cd.methods) {
            val p = m.parameterNames()
            if (!isStatic(m.accessFlags) || m.returnType != proto || p.size != 10) continue
            if (p.take(4) == listOf("I", "I", "I", "Ljava/util/List;") && p[5] == "Ljava/lang/String;" && p.drop(6).all { it == "[I" }) builderRef = m
        }
    }
    val lineMaker = builderRef ?: missing("the maker of coloured lines")
    val layer = lineMaker.parameterNames()[4]
    val polylineLayer = enumField(classDefBy(layer), "POLYLINE") ?: missing("the POLYLINE layer")
    if (!isPublic(lineMaker.accessFlags) || !isPublic(classDefBy(lineMaker.definingClass).accessFlags) || !isPublic(classDefBy(layer).accessFlags)) {
        missing("public access to the maker of coloured lines")
    }

    // Maps' default style maker: an abstract class keeping an instance of itself, which makes a style of a style
    // description (one carrying it whole, for the drawing engine) or of a style id.
    var factory: Pair<ClassDef, Method>? = null
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/") || !AccessFlags.ABSTRACT.isSet(cd.accessFlags) || AccessFlags.INTERFACE.isSet(cd.accessFlags)) return@classDefForEach
        if (cd.fields.none { isStatic(it.accessFlags) && it.type == cd.type }) return@classDefForEach
        val abstract = cd.methods.filter { !isStatic(it.accessFlags) && it.implementation == null && it.returnType == "Ljava/lang/Object;" }
        val ofDescription = abstract.singleOrNull { it.parameterNames() == listOf(proto) } ?: return@classDefForEach
        if (abstract.none { it.parameterNames() == listOf(idType) }) return@classDefForEach
        if (factory != null) throw PatchException("more than one default style maker")
        factory = cd to ofDescription
    }
    val (factoryClass, factoryMake) = factory ?: missing("Maps' default style maker")
    val factoryField = factoryClass.fields.first { isStatic(it.accessFlags) && it.type == factoryClass.type }
    if (!isPublic(factoryClass.accessFlags) || !isPublic(factoryField.accessFlags) || !isPublic(factoryMake.accessFlags)) {
        missing("public access to Maps' default style maker")
    }

    // The route style lookup: (key, renderable polyline, boolean) -> style. It reads the key's style id and makes
    // a style of it: an id-only one (a static maker taking the id) for the drawing engine, or the style table's
    // (an interface taking the id) for Maps' code -- which, by an int of its own.
    var lookupRef: Pair<String, Method>? = null
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in cd.methods) {
            val p = m.parameterNames()
            if (isStatic(m.accessFlags) || p.size != 3 || p[1] != renderable || p[2] != "Z" || m.returnType != "Ljava/lang/Object;") continue
            val c = m.implementation?.instructions ?: continue
            if (c.none { i -> i.opcode == Opcode.IGET_OBJECT && i.fieldOf()?.let { it.definingClass == p[0] && it.type == idType } == true }) continue
            if (c.none { i -> i.opcode == Opcode.INVOKE_INTERFACE && i.methodOf()?.parameterNames() == listOf(idType) }) continue
            if (c.none { i -> i.opcode == Opcode.INVOKE_STATIC && i.methodOf()?.parameterNames() == listOf(idType) }) continue
            if (lookupRef != null) throw PatchException("more than one route style lookup")
            lookupRef = cd.type to m
        }
    }
    val (lookupType, lookupMethod) = lookupRef ?: missing("the route style lookup")
    val key = lookupMethod.parameterNames()[0]
    val lookupCode = lookupMethod.implementation!!.instructions.toList()
    val keyId = lookupCode.firstNotNullOfOrNull { i -> i.fieldOf()?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == key && it.type == idType } }
        ?: missing("the route style key's style id")
    val way = lookupCode.firstNotNullOfOrNull { i -> i.fieldOf()?.takeIf { i.opcode == Opcode.IGET && it.definingClass == lookupType && it.type == "I" } }
        ?: missing("the route style lookup's way")
    val tableAsk = lookupCode.indexOfFirst { i -> i.opcode == Opcode.INVOKE_INTERFACE && i.methodOf()?.parameterNames() == listOf(idType) }
    val tableRead = lookupCode.getOrNull(tableAsk - 1)?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldOf()
        ?: missing("the route style lookup's table")
    val holderRead = lookupCode.firstNotNullOfOrNull { i ->
        i.fieldOf()?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == lookupType && it.type == tableRead.definingClass }
    } ?: missing("the route style lookup's table holder")

    // The stubs.
    replaceStub(
        ROUTE, "newMarker", listOf("I"), "Ljava/lang/Object;", 2,
        """
            new-instance v0, $idType
            invoke-direct { v0, p0 }, $idType-><init>(I)V
            return-object v0
        """,
    )
    replaceStub(
        ROUTE, "idNumber", listOf("Ljava/lang/Object;"), "I", 1,
        """
            check-cast p0, $idType
            invoke-virtual { p0 }, $idType->${idNumber.name}()I
            move-result p0
            return p0
        """,
    )
    replaceStub(
        ROUTE, "inline", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 2,
        """
            sget-object v0, ${factoryClass.type}->${factoryField.name}:${factoryClass.type}
            check-cast p0, $proto
            invoke-virtual { v0, p0 }, ${factoryClass.type}->${factoryMake.name}($proto)Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """,
    )
    replaceStub(
        ROUTE, "register", listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), "Ljava/lang/Object;", 3,
        """
            check-cast p0, ${tableClass.type}
            check-cast p1, $proto
            invoke-virtual { p0, p1 }, ${tableClass.type}->${tableAdd.name}($proto)$made
            move-result-object v0
            return-object v0
        """,
    )
    replaceStub(
        ROUTE, "build", listOf("I", "I", "[I", "[I", "[I"), "Ljava/lang/Object;", 15,
        """
            const/4 v0, 0x0
            move v1, p0
            move v2, p1
            invoke-static {}, Ljava/util/Collections;->emptyList()Ljava/util/List;
            move-result-object v3
            sget-object v4, $layer->$polylineLayer:$layer
            const/4 v5, 0x0
            move-object v6, p2
            move-object v7, p3
            array-length v8, p4
            new-array v8, v8, [I
            move-object v9, p4
            invoke-static/range { v0 .. v9 }, ${lineMaker.definingClass}->${lineMaker.name}(IIILjava/util/List;${layer}Ljava/lang/String;[I[I[I[I)$proto
            move-result-object v0
            return-object v0
        """,
    )

    // Segment -> style id: our id for our segments, before Maps' own lookup.
    val idMethod = mutableClassDefBy(idOf.first).methods.single { it.name == idOf.second.name && it.parameterNames() == idOf.second.parameterNames() }
    val idCode = idMethod.implementation!!
    val idParams = 1 + idMethod.parameterNames().sumOf { if (it == "J" || it == "D") 2 else 1 }
    val idSelf = idCode.registerCount - idParams
    val scratch = if (idCode.registerCount > idParams) 0 else {
        // No register of its own: `this`, when its first instruction writes it without reading it.
        val first = idCode.instructions.first()
        val writes = first is TwoRegisterInstruction && first.registerA == idSelf && first.registerB != idSelf && first.opcode in FIELD_READS
        if (!writes) missing("a register for the style id hook")
        idSelf
    }
    idMethod.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { v${idSelf + 1} .. v${idSelf + 1} }, $ROUTE->styleId(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v$scratch
            if-eqz v$scratch, :blitzer_original
            check-cast v$scratch, $idType
            return-object v$scratch
        """,
        ExternalLabel("blitzer_original", idCode.instructions.first()),
    )

    // The route style lookup asked for a piece of ours: our style, before Maps makes one of the id. Its two free
    // registers (this, key, polyline, boolean after them); the key's style id read first, then the way and the
    // table, as the lookup itself reads them.
    val lookup = mutableClassDefBy(lookupType).methods.single {
        it.name == lookupMethod.name && it.parameterNames() == lookupMethod.parameterNames() && it.returnType == lookupMethod.returnType
    }
    val lookupImpl = lookup.implementation!!
    val lookupSelf = lookupImpl.registerCount - 4
    if (lookupSelf < 2 || lookupSelf + 1 > 15) missing("registers for the route style hook")
    lookup.addInstructionsWithLabels(
        0,
        """
            iget-object v0, v${lookupSelf + 1}, $key->${keyId.name}:$idType
            invoke-static { v0 }, $ROUTE->ours(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :blitzer_original
            iget v0, v$lookupSelf, $lookupType->${way.name}:I
            iget-object v1, v$lookupSelf, $lookupType->${holderRead.name}:${holderRead.type}
            iget-object v1, v1, ${tableRead.definingClass}->${tableRead.name}:${tableRead.type}
            invoke-static { v0, v1 }, $ROUTE->resolve(ILjava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            if-eqz v0, :blitzer_original
            return-object v0
        """,
        ExternalLabel("blitzer_original", lookupImpl.instructions.first()),
    )

    replaceStub(ROUTE, "paintable", emptyList(), "Z", 1, "const/4 v0, 0x1\nreturn v0")
    logger.info(
        "Blitzer.de: own route colours through ${idOf.first}->${idOf.second.name} (id $idType), lookup $lookupType->${lookupMethod.name} " +
            "(way ${way.name}, table ${holderRead.name}.${tableRead.name}), engine ${factoryClass.type}->${factoryMake.name}, " +
            "table ${tableClass.type}->${tableAdd.name}, lines ${lineMaker.definingClass}->${lineMaker.name} on $layer.$polylineLayer",
    )
}

/** The pin label builder's smallest zoom for a list's pins, handed to BlitzerDe.pinZoom with the pin. */
private const val LINES = "Lorg/ungoogled/ui/BlitzerLines;"

private val INVOKES = setOf(
    Opcode.INVOKE_STATIC, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_DIRECT, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_SUPER,
    Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_DIRECT_RANGE, Opcode.INVOKE_INTERFACE_RANGE, Opcode.INVOKE_SUPER_RANGE,
)

/**
 * Closures as lines (BlitzerLines), drawn by Maps' simple-line helper: an abstract class turning a number into a
 * line style (abstract, (I) -> style) with a method drawing a polyline in it ((polyline, I) -> drawn line). Two of
 * its kinds take the number as the colour (their style method hands it straight to the line builder); Maps makes
 * them through the base constructor, whose two arguments BlitzerLines.made is handed, and so does newHelper. Maps'
 * point from degrees is what the polyline maker from a point list casts to; a drawn line is taken off by the pair of
 * no-argument calls Maps makes on the ones it removes.
 */
private fun BytecodePatchContext.hookClosureLines() {
    fun missing(what: String): Nothing = throw PatchException("closure lines: $what not found")
    val polyline = LinePolylineFingerprint.method.definingClass

    var baseRef: ClassDef? = null
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/") || !AccessFlags.ABSTRACT.isSet(cd.accessFlags) || AccessFlags.INTERFACE.isSet(cd.accessFlags)) return@classDefForEach
        val styleOf = cd.methods.any { it.implementation == null && !isStatic(it.accessFlags) && it.parameterNames() == listOf("I") && it.returnType.startsWith("L") }
        val drawsLine = cd.methods.any { it.implementation != null && !isStatic(it.accessFlags) && it.parameterNames() == listOf(polyline, "I") && it.returnType.startsWith("L") }
        if (!styleOf || !drawsLine) return@classDefForEach
        if (baseRef != null) throw PatchException("closure lines: more than one line helper")
        baseRef = cd
    }
    val base = baseRef ?: missing("Maps' line helper")
    val drawRef = base.methods.single { it.implementation != null && !isStatic(it.accessFlags) && it.parameterNames() == listOf(polyline, "I") }
    val handle = drawRef.returnType
    val ctor = base.methods.singleOrNull { it.name == "<init>" && it.parameterNames().size == 2 } ?: missing("the line helper's constructor")
    val ctorParams = ctor.parameterNames()

    // The colour kind: its style method hands the number (its one parameter) straight to a static line builder.
    var kindRef: ClassDef? = null
    classDefForEach { cd ->
        if (cd.superclass != base.type || kindRef != null || !isPublic(cd.accessFlags)) return@classDefForEach
        val styleOf = cd.methods.firstOrNull { it.implementation != null && !isStatic(it.accessFlags) && it.parameterNames() == listOf("I") } ?: return@classDefForEach
        val impl = styleOf.implementation!!
        val first = impl.instructions.firstOrNull { it.opcode in INVOKES } ?: return@classDefForEach
        if (first.opcode != Opcode.INVOKE_STATIC) return@classDefForEach
        val five = first as FiveRegisterInstruction
        if (five.registerCount >= 5 && five.registerC == impl.registerCount - 1) kindRef = cd
    }
    val kind = kindRef ?: missing("a colour line helper")

    // Maps' point: what the polyline maker from a point list casts its items to; made from degrees.
    val polylineClass = classDefBy(polyline)
    var pointType: String? = null
    val lineOf = polylineClass.methods.firstOrNull { m ->
        if (!isStatic(m.accessFlags) || m.parameterNames() != listOf("Ljava/util/List;") || m.returnType != polyline) return@firstOrNull false
        val cast = m.implementation?.instructions?.firstNotNullOfOrNull { i ->
            if (i.opcode == Opcode.CHECK_CAST) ((i as ReferenceInstruction).reference as TypeReference).type else null
        }
        if (cast != null) pointType = cast
        cast != null
    } ?: missing("Maps' polyline from points")
    val point = pointType!!
    val pointOf = classDefBy(point).methods.singleOrNull { isStatic(it.accessFlags) && it.parameterNames() == listOf("D", "D") && it.returnType == point }
        ?: missing("Maps' point from degrees")

    // Taking a drawn line off: check-cast to the handle, then two no-argument interface calls on it.
    val removals = mutableSetOf<Pair<String, String>>()
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in cd.methods) {
            val c = m.implementation?.instructions?.toList() ?: continue
            for (k in 0 until c.size - 2) {
                if (c[k].opcode != Opcode.CHECK_CAST || ((c[k] as ReferenceInstruction).reference as TypeReference).type != handle) continue
                val r = (c[k] as OneRegisterInstruction).registerA
                val x = c[k + 1].methodOf()?.takeIf { c[k + 1].opcode == Opcode.INVOKE_INTERFACE && it.definingClass == handle && it.parameterTypes.isEmpty() && it.returnType == "V" } ?: continue
                val y = c[k + 2].methodOf()?.takeIf { c[k + 2].opcode == Opcode.INVOKE_INTERFACE && it.definingClass == handle && it.parameterTypes.isEmpty() && it.returnType == "V" } ?: continue
                if ((c[k + 1] as FiveRegisterInstruction).registerC != r || (c[k + 2] as FiveRegisterInstruction).registerC != r) continue
                removals += x.name to y.name
            }
        }
    }
    val (removeFirst, removeThen) = removals.singleOrNull() ?: missing("removing a drawn line")

    if (!isPublic(base.accessFlags) || !isPublic(ctor.accessFlags) || !isPublic(drawRef.accessFlags) || !isPublic(polylineClass.accessFlags) ||
        !isPublic(lineOf.accessFlags) || !isPublic(classDefBy(point).accessFlags) || !isPublic(pointOf.accessFlags) || !isPublic(classDefBy(handle).accessFlags)
    ) missing("public access to Maps' lines")

    replaceStub(
        LINES, "newHelper", listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), "Ljava/lang/Object;", 3,
        """
            new-instance v0, ${kind.type}
            check-cast p0, ${ctorParams[0]}
            check-cast p1, ${ctorParams[1]}
            invoke-direct { v0, p0, p1 }, ${base.type}-><init>(${ctorParams[0]}${ctorParams[1]})V
            return-object v0
        """,
    )
    replaceStub(
        LINES, "point", listOf("D", "D"), "Ljava/lang/Object;", 5,
        """
            invoke-static { p0, p1, p2, p3 }, $point->${pointOf.name}(DD)$point
            move-result-object v0
            return-object v0
        """,
    )
    replaceStub(
        LINES, "line", listOf("Ljava/util/List;"), "Ljava/lang/Object;", 2,
        """
            invoke-static { p0 }, $polyline->${lineOf.name}(Ljava/util/List;)$polyline
            move-result-object v0
            return-object v0
        """,
    )
    replaceStub(
        LINES, "draw", listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "I"), "Ljava/lang/Object;", 4,
        """
            check-cast p0, ${base.type}
            check-cast p1, $polyline
            invoke-virtual { p0, p1, p2 }, ${base.type}->${drawRef.name}(${polyline}I)$handle
            move-result-object v0
            return-object v0
        """,
    )
    replaceStub(
        LINES, "erase", listOf("Ljava/lang/Object;"), "V", 1,
        """
            check-cast p0, $handle
            invoke-interface { p0 }, $handle->$removeFirst()V
            invoke-interface { p0 }, $handle->$removeThen()V
            return-void
        """,
    )
    // Whenever Maps makes a line helper: what it is made of, for ours.
    val made = mutableClassDefBy(base.type).methods.single { it.name == "<init>" && it.parameterNames() == ctorParams }
    val regs = made.implementation!!.registerCount
    made.addInstructions(0, "invoke-static/range { v${regs - 2} .. v${regs - 1} }, $LINES->made(Ljava/lang/Object;Ljava/lang/Object;)V")
    replaceStub(LINES, "hooked", emptyList(), "Z", 1, "const/4 v0, 0x1\nreturn v0")
    logger.info(
        "Blitzer.de: closure lines through ${kind.type} (${base.type}->${drawRef.name}), points $point->${pointOf.name}, " +
            "line $polyline->${lineOf.name}, removal $handle->$removeFirst/$removeThen",
    )
}

private fun BytecodePatchContext.hookPinZoom() {
    var found: Pair<String, Method>? = null
    var at = -1
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in cd.methods) {
            val c = m.implementation?.instructions?.toList() ?: continue
            for (k in 0 until c.size - 4) {
                val a = c[k]
                if (a.opcode != Opcode.CONST_16 || (a as NarrowLiteralInstruction).narrowLiteral != 14) continue
                val r = (a as OneRegisterInstruction).registerA
                val zero = c[k + 2]
                val three = c[k + 3]
                val shl = c[k + 4]
                if (c[k + 1].opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)) continue
                if (zero.opcode != Opcode.CONST_4 || (zero as NarrowLiteralInstruction).narrowLiteral != 0 || (zero as OneRegisterInstruction).registerA != r) continue
                if (three.opcode != Opcode.CONST_4 || (three as NarrowLiteralInstruction).narrowLiteral != 3) continue
                if (shl.opcode != Opcode.SHL_INT_2ADDR || (shl as TwoRegisterInstruction).registerA != r) continue
                if (found != null) throw PatchException("more than one pin zoom")
                found = cd.type to m
                at = k + 4
            }
        }
    }
    val (owner, ref) = found ?: throw PatchException("the pin zoom not found")
    val method = mutableClassDefBy(owner).methods.single { it.name == ref.name && it.parameterNames() == ref.parameterNames() }
    val code = method.implementation!!.instructions.toList()
    val zoom = (code[at] as TwoRegisterInstruction).registerA
    // The pin: the receiver of the last no-argument boolean getter before the 14.
    val item = code.subList(maxOf(0, at - 12), at).lastOrNull { i ->
        i.opcode == Opcode.INVOKE_VIRTUAL && i.methodOf()?.let { it.returnType == "Z" && it.parameterTypes.isEmpty() } == true
    }?.let { (it as FiveRegisterInstruction).registerC } ?: throw PatchException("the pin of the pin zoom not found")
    if (item > 15 || zoom > 15) throw PatchException("pin zoom registers out of reach")

    // Maps hands the builder a copy of each pin (its visibility filter makes one: a new object, not equal to
    // ours), but the copy keeps the position object the pin was made with. BlitzerDe knows its pins by that:
    // the pin class's field of the type its factory takes as the position (feature id, position, title, text).
    val itemType = code.subList(maxOf(0, at - 12), at).last { i ->
        i.opcode == Opcode.INVOKE_VIRTUAL && i.methodOf()?.let { it.returnType == "Z" && it.parameterTypes.isEmpty() } == true
    }.methodOf()!!.definingClass
    val itemClass = classDefBy(itemType)
    val factory = itemClass.methods.firstOrNull { m ->
        val p = m.parameterNames()
        isStatic(m.accessFlags) && p.size == 4 && p[2] == "Ljava/lang/String;" && p[3] == "Ljava/lang/String;" &&
            classDefByOrNull(m.returnType)?.methods?.any { it.parameterTypes.isEmpty() && it.returnType == itemType } == true
    } ?: throw PatchException("the pin's factory not found")
    val positionType = factory.parameterNames()[1]
    val position = itemClass.fields.singleOrNull { !isStatic(it.accessFlags) && it.type == positionType }
        ?: throw PatchException("the pin's position not found")
    if (!isPublic(itemClass.accessFlags) || !isPublic(position.accessFlags)) throw PatchException("the pin's position is not public")

    method.addInstructionsAtLabel(
        at,
        """
            invoke-static { v$item, v$zoom }, Lorg/ungoogled/ui/BlitzerDe;->pinZoom(Ljava/lang/Object;I)I
            move-result v$zoom
        """,
    )
    replaceStub(
        "Lorg/ungoogled/ui/BlitzerDe;", "pinKey", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 1,
        """
            check-cast p0, $itemType
            iget-object p0, p0, $itemType->${position.name}:${position.type}
            return-object p0
        """,
    )
    replaceStub("Lorg/ungoogled/ui/BlitzerDe;", "pinZoomHooked", emptyList(), "Z", 1, "const/4 v0, 0x1\nreturn v0")
    logger.info("Blitzer.de: pin zoom through $owner->${ref.name}, pins known by $itemType->${position.name}")

    // Maps' cap on personal place labels per square of the map: zoomed out, a square holds many of our pins.
    // Best effort; without it the pins still show, as many as the cap leaves.
    try {
        hookLabelCap(owner)
    } catch (e: Exception) {
        logger.warning("Blitzer.de: label cap kept: $e")
    }
}

/**
 * The personal place label generator's per-square cap: in its tile method, the builder's settings give an int
 * (`iget-object vR, vX, BUILDER->f:C; invoke-virtual {vR}, C->m()I; move-result vN`) that ends its label loop.
 * BlitzerDe.labelCap raises it by our pins, so Maps' own places keep their share.
 */
private fun BytecodePatchContext.hookLabelCap(builder: String) {
    val sites = mutableListOf<Triple<String, Method, Int>>()
    classDefForEach { cd ->
        if (cd.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in cd.methods) {
            val c = m.implementation?.instructions?.toList() ?: continue
            if (c.none { i -> i.opcode == Opcode.CONST_STRING && ((i as ReferenceInstruction).reference as StringReference).string == "PersonalPlaceLabelGenerator.getPoisForTile" }) continue
            for (k in 0 until c.size - 2) {
                val read = c[k].fieldOf()?.takeIf { c[k].opcode == Opcode.IGET_OBJECT && it.definingClass == builder } ?: continue
                val call = c[k + 1]
                val callee = call.methodOf() ?: continue
                if (call.opcode != Opcode.INVOKE_VIRTUAL || callee.definingClass != read.type || callee.returnType != "I" || callee.parameterTypes.isNotEmpty()) continue
                if ((call as FiveRegisterInstruction).registerC != (c[k] as TwoRegisterInstruction).registerA) continue
                if (c[k + 2].opcode != Opcode.MOVE_RESULT) continue
                sites += Triple(cd.type, m, k + 3)
            }
        }
    }
    if (sites.isEmpty()) throw PatchException("the label cap not found")
    // Later sites first, so the earlier indices stay right.
    for ((type, ref, at) in sites.sortedByDescending { it.third }) {
        val method = mutableClassDefBy(type).methods.single { it.name == ref.name && it.parameterNames() == ref.parameterNames() }
        val code = method.implementation!!.instructions.toList()
        val r = (code[at - 1] as OneRegisterInstruction).registerA
        if (r > 15) throw PatchException("label cap register out of reach")
        method.addInstructionsAtLabel(
            at,
            """
                invoke-static { v$r }, Lorg/ungoogled/ui/BlitzerDe;->labelCap(I)I
                move-result v$r
            """,
        )
    }
    logger.info("Blitzer.de: label cap raised at ${sites.size} places")
}

/** The names of an enum's constants, from its <clinit>. */
private fun enumNames(classDef: ClassDef): List<String> =
    classDef.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions
        ?.mapNotNull { ((it.takeIf { i -> i.opcode == Opcode.CONST_STRING } as? ReferenceInstruction)?.reference as? StringReference)?.string }
        ?: emptyList()

@Suppress("unused")
val blitzerCamerasPatch = bytecodePatch(
    name = "Blitzer.de cameras",
    description = "Blitzer.de in Maps: live mobile speed traps, trailers, police checks, fixed cameras and hazards " +
        "(tailback ends, accidents, obstacles ...) on the map -- around you, wherever you scroll, along your route " +
        "and around places you open, also while navigating -- with warnings ahead (a card counting down, chime, " +
        "voice, vibration, flashing edges), only-when-speeding, section control averages, routes around mobile " +
        "traps, fixed cameras kept offline, a badge with the metres to the next camera, the last metres before it " +
        "coloured on Maps' own route line, a Blitzer button on the map and its own page and account sheet row " +
        "with a switch for everything. Off until turned on there, because it downloads from blitzer.de's map.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // Location and pins are the speed cameras' (SpeedCameras); BlitzerDe is their Blitzer.de part.
    dependsOn(speedCamerasPatch)
    // Google's routes reach Blitzer.de through the directions hook (cameras along the route, warnings on it),
    // whether or not Avoid Flock cameras is chosen.
    dependsOn(steerHookPatch)

    execute {
        markPatched("blitzerCamerasPatched")

        // Pins further out: Maps' pin label builder gives a list's pins the smallest zoom 14 (const/16 14;
        // goto; const/4 0; const/4 3; shl-int/2addr): BlitzerDe.pinZoom picks ours. Best effort.
        try {
            hookPinZoom()
        } catch (e: Exception) {
            logger.warning("Blitzer.de: pins keep Maps' zoom: $e")
        }

        // The last metres before a camera on Maps' own route line: best effort, like following the map. What
        // is not found is written where the Blitzer.de page shows it.
        val segments = try {
            hookRouteColour()
        } catch (e: Exception) {
            logger.warning("Blitzer.de: route line not coloured: $e")
            runCatching { replaceStub(ROUTE, "problem", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(e.message ?: e.toString())}\"\nreturn-object v0") }
            null
        }
        if (segments != null) {
            try {
                hookRouteStyle(segments)
            } catch (e: Exception) {
                logger.warning("Blitzer.de: no own route colours: $e")
                runCatching { replaceStub(ROUTE, "paintProblem", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(e.message ?: e.toString())}\"\nreturn-object v0") }
            }
        } else {
            runCatching { replaceStub(ROUTE, "paintProblem", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"styled segments not found\"\nreturn-object v0") }
        }

        // Closures as lines, drawn by Maps' simple-line helper: best effort (the settings say when not found).
        try {
            hookClosureLines()
        } catch (e: Exception) {
            logger.warning("Blitzer.de: no closure lines: $e")
        }

        // Following the map: best effort. When Maps' camera position cannot be found, Blitzer.de still
        // loads around you, along your route and around places you open, and the patch still applies.
        try {
            // Static float clamps holding both zoom limits, for a constructor that clamps through one.
            val clamps = mutableSetOf<String>()
            classDefForEach { c ->
                if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
                for (m in c.methods) {
                    if (!isStatic(m.accessFlags) || m.returnType != "F" || m.parameterTypes.isEmpty()) continue
                    if (m.parameterTypes.any { it.toString() != "F" }) continue
                    if (hasZoomLimits(m)) clamps += "${c.type}->${m.name}"
                }
            }
            val shapes = mutableListOf<CameraShape>()
            classDefForEach { c -> cameraShape(c, clamps)?.let { shapes += it } }
            shapes.forEach { rate(it) }
            val chosen = shapes.sortedByDescending { it.score }.take(SLOTS)
            logger.info(
                "Blitzer.de: ${clamps.size} zoom clamps; camera candidates " +
                    shapes.sortedByDescending { it.score }.joinToString {
                        "${it.type} (zoom ${it.zoomField}, target ${it.targetField}, bearing ${it.bearingField}, tilt ${it.tiltField}, score ${it.score})"
                    },
            )
            if (chosen.isEmpty()) {
                logger.warning("Blitzer.de: map camera not found; not following the map")
                return@execute
            }
            chosen.forEachIndexed { slot, shape -> hookCamera(shape, slot) }
            val spec = chosen.joinToString("|") { "${it.type},${it.zoomField},${it.targetField},${it.bearingField},${it.tiltField}" }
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

    // A "Blitzer.de" row on the account sheet, under Waze & external data source, opening its page.
    // In finalize, after the other rows of ours are in place (see wazeFeaturesRowPatch).
    finalize {
        try {
            val icon = ROW_ICONS.firstOrNull { hasResourceId(ResourceType.DRAWABLE, it) }
                ?: throw PatchException("none of the row icons is in Maps")
            accountSheet().apply {
                addRowBuilder("uaBlitzerRow", "Blitzer.de", mapsId(ResourceType.DRAWABLE, icon), OPEN_BLITZER, listenerTakesContext = true)
                placeRow("uaBlitzerRow", after = listOf("uaWazeRow", "uaPowerRow", "uaCustomizationRow"))
            }
        } catch (e: Exception) {
            logger.warning("Blitzer.de: no account sheet row: $e")
        }
    }
}

/** Declares the Quick Settings tile and the background warnings' service, with the permissions they need. */
private val blitzerManifestPatch = resourcePatch(description = "Declares Blitzer.de's Quick Settings tile and background service.") {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val application = manifest.getElementsByTagName("application").item(0) as Element
            val permissions = manifest.getElementsByTagName("uses-permission")
            val have = (0 until permissions.length).map { (permissions.item(it) as Element).getAttribute("android:name") }.toSet()
            for (p in listOf("android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_LOCATION", "android.permission.VIBRATE")) {
                if (p in have) continue
                val e = manifest.createElement("uses-permission")
                e.setAttribute("android:name", p)
                root.insertBefore(e, application)
            }
            val tile = manifest.createElement("service")
            tile.setAttribute("android:name", "org.ungoogled.ui.BlitzerTile")
            tile.setAttribute("android:exported", "true")
            tile.setAttribute("android:label", "Blitzer")
            tile.setAttribute("android:icon", "@android:drawable/ic_menu_camera")
            tile.setAttribute("android:permission", "android.permission.BIND_QUICK_SETTINGS_TILE")
            val filter = manifest.createElement("intent-filter")
            val action = manifest.createElement("action")
            action.setAttribute("android:name", "android.service.quicksettings.action.QS_TILE")
            filter.appendChild(action)
            tile.appendChild(filter)
            application.appendChild(tile)
            val service = manifest.createElement("service")
            service.setAttribute("android:name", "org.ungoogled.ui.BlitzerService")
            service.setAttribute("android:exported", "false")
            service.setAttribute("android:foregroundServiceType", "location")
            application.appendChild(service)
        }
    }
}

@Suppress("unused")
val blitzerExtrasPatch = bytecodePatch(
    name = "Blitzer.de tile and background warnings",
    description = "Adds a \"Blitzer\" tile to Quick Settings, which shows or hides Blitzer.de's cameras on the map with one " +
        "tap, and lets Blitzer.de keep warning in the background after you leave Maps (switched on on its page). " +
        "Separate from Blitzer.de cameras, so it can be left out.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    dependsOn(blitzerCamerasPatch, blitzerManifestPatch)

    execute { }
}
