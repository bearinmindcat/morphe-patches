package org.ungoogled.patches.maps.ui.speed

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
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

@Suppress("unused")
val blitzerCamerasPatch = bytecodePatch(
    name = "Blitzer.de cameras",
    description = "Blitzer.de in Maps: live mobile speed traps, trailers, police checks, fixed cameras and hazards " +
        "(tailback ends, accidents, obstacles ...) on the map -- around you, wherever you scroll, along your route " +
        "and around places you open, also while navigating -- with warnings ahead (a card counting down, chime, " +
        "voice, vibration, flashing edges), only-when-speeding, section control averages, routes around mobile " +
        "traps, fixed cameras kept offline, a Blitzer button on the map and its own page and account sheet row " +
        "with a switch for everything. Off until turned on there, because it downloads from blitzer.de's map.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // Location and pins are the speed cameras' (SpeedCameras); BlitzerDe is their Blitzer.de part.
    dependsOn(speedCamerasPatch)

    execute {
        markPatched("blitzerCamerasPatched")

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
