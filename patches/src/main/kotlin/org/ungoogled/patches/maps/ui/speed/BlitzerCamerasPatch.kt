package org.ungoogled.patches.maps.ui.speed

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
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

/** A protobuf enum's numbers by name, from its <clinit>: each constant is <init>(name, ordinal, number). */
private fun enumNumbers(classDef: ClassDef): Map<String, Int> {
    val code = classDef.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions ?: return emptyMap()
    val literals = HashMap<Int, Int>()
    val strings = HashMap<Int, String>()
    val out = HashMap<String, Int>()
    for (i in code) {
        if (i is NarrowLiteralInstruction && i is OneRegisterInstruction && i.opcode.name.startsWith("CONST")) {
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

/**
 * The route line hook: every renderable route polyline, as its constructor ends, hands itself to
 * BlitzerRoute.stretches and keeps the road stretches that come back (null: its own). The extension's stubs
 * read the polyline's stretches, line and travel mode, a line's points, and make road stretches through the
 * message's own builder. Everything is found from toString texts, an enum's names and shapes.
 */
private fun BytecodePatchContext.hookRouteColour() {
    fun missing(what: String): Nothing = throw PatchException("$what not found")
    val toString = RenderablePolylineFingerprint.method
    val renderable = toString.definingClass
    val code = toString.implementation!!.instructions.toList()

    // The road stretches: the list its toString walks first, each element cast to the stretch message. Of
    // that, three ints: the one handed to the style enum's forNumber is the style, the others start and length.
    val cast = code.indexOfFirst { it.opcode == Opcode.CHECK_CAST }
    if (cast < 0) missing("the road stretch")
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

    // The stubs.
    replaceStub(ROUTE, "slower", emptyList(), "I", 1, "const v0, $slower\nreturn v0")
    replaceStub(ROUTE, "jam", emptyList(), "I", 1, "const v0, $jam\nreturn v0")
    for ((stub, field) in listOf("list" to stretchesField, "line" to lineField, "mode" to modeField)) {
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

    // The hook: before each return of the constructor, the stretches BlitzerRoute hands back replace its own.
    val ctor = mutableClassDefBy(renderable).methods.single { it.name == "<init>" && it.parameterNames() == ctorRef.parameterNames() }
    val implementation = ctor.implementation!!
    val self = implementation.registerCount - (1 + ctor.parameterNames().sumOf { if (it == "J" || it == "D") 2 else 1 })
    val result = if (self == 0) 1 else 0
    val returns = implementation.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }.sortedDescending()
    if (returns.isEmpty()) missing("the route line constructor's return")
    for (at in returns) {
        ctor.addInstructions(
            at,
            """
                invoke-static/range { v$self .. v$self }, $ROUTE->stretches(Ljava/lang/Object;)Ljava/util/List;
                move-result-object v$result
                if-eqz v$result, :blitzer_keep_$at
                iput-object v$result, v$self, $renderable->${stretchesField.name}:Ljava/util/List;
                :blitzer_keep_$at
                nop
            """,
        )
    }
    // Last: the Blitzer.de page offers the setting only when all of it is in.
    replaceStub(ROUTE, "hooked", emptyList(), "Z", 1, "const/4 v0, 0x1\nreturn v0")
    logger.info(
        "Blitzer.de: route colour through $renderable (stretches ${stretchesField.name}, line ${lineField.name}, mode ${modeField.name}); " +
            "stretch $stretch (start ${startField.name}, length ${metersField.name}, style ${styleField.name}, bits ${bitsField.name}); " +
            "slower $slower, jam $jam",
    )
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

    execute {
        markPatched("blitzerCamerasPatched")

        // The last metres before a camera on Maps' own route line: best effort, like following the map.
        try {
            hookRouteColour()
        } catch (e: Exception) {
            logger.warning("Blitzer.de: route line not coloured: $e")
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
