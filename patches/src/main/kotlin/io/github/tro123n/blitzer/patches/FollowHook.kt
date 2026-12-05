package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private val logger = java.util.logging.Logger.getLogger("BlitzerPatch")

/** The constants an enum's <clinit> names. */
private fun constantNames(c: ClassDef): List<String> =
    c.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions
        ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string } ?: emptyList()

/**
 * Maps' my-location tracking: the enum of its modes (exactly OFF, TRACKING, COMPASS), and the controller that keeps
 * one -- an instance field of that enum, a getter for it, and the setter taking (mode, a camera target or null,
 * animate). The location button calls that setter with TRACKING; Follow.track does the same, without the button.
 */
internal fun BytecodePatchContext.hookFollow() {
    val enums = mutableListOf<ClassDef>()
    mapsClassForEach { c ->
        if (c.superclass == "Ljava/lang/Enum;" && constantNames(c).filter { it.all { ch -> ch.isUpperCase() || ch == '_' } } == listOf("OFF", "TRACKING", "COMPASS")) enums += c
    }
    data class Found(val controller: ClassDef, val getter: String, val setter: String, val second: String, val target: String)
    val found = mutableListOf<Found>()
    for (e in enums) {
        mapsClassForEach { c ->
            if (c.fields.none { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == e.type }) return@mapsClassForEach
            val getter = c.methods.firstOrNull { !isStatic(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == e.type } ?: return@mapsClassForEach
            val setters = c.methods.filter { m ->
                !isStatic(m.accessFlags) && m.returnType == "V" && m.parameterTypes.size == 3 && m.parameterTypes[0].toString() == e.type &&
                    m.parameterTypes[1].toString().startsWith("L") && m.parameterTypes[2].toString() == "Z" &&
                    // it keeps the mode it is given
                    m.code().any { i -> i.opcode == Opcode.IPUT_OBJECT && (i as ReferenceInstruction).reference.let { r -> r is FieldReference && r.type == e.type && r.definingClass == c.type } }
            }
            val s = setters.singleOrNull() ?: return@mapsClassForEach
            found += Found(c, getter.name, s.name, s.parameterTypes[1].toString(), e.type)
        }
    }
    val f = found.singleOrNull()
        ?: throw PatchException("my-location tracking: found ${found.size} controllers (${found.map { it.controller.type }}) for ${enums.size} mode enums, expected 1")
    fun constantField(name: String) = classDefBy(f.target).let { e ->
        val code = e.methods.first { it.name == "<clinit>" }.code()
        val at = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == name }
        code.drop(at).firstNotNullOfOrNull { i -> ((i as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf { i.opcode == Opcode.SPUT_OBJECT && it.definingClass == e.type } }?.name
    }
    val trackingField = constantField("TRACKING") ?: throw PatchException("my-location tracking: TRACKING's field not found")
    val offField = constantField("OFF")

    val controller = f.controller.type
    replaceStub(
        FOLLOW, "mode", listOf("Ljava/lang/Object;"), "Ljava/lang/String;", 2,
        """
            check-cast p0, $controller
            invoke-virtual { p0 }, $controller->${f.getter}()${f.target}
            move-result-object v0
            if-nez v0, :named
            const/4 v0, 0x0
            return-object v0
            :named
            invoke-virtual { v0 }, Ljava/lang/Enum;->name()Ljava/lang/String;
            move-result-object v0
            return-object v0
        """,
    )
    val target = f.second
    replaceStub(
        FOLLOW, "track", listOf("Ljava/lang/Object;"), "V", 4,
        """
            check-cast p0, $controller
            sget-object v0, ${f.target}->$trackingField:${f.target}
            const/4 v1, 0x0
            const/4 v2, 0x1
            invoke-virtual { p0, v0, v1, v2 }, $controller->${f.setter}(${f.target}${target}Z)V
            return-void
        """,
    )
    // Every controller made reports itself, right after its super constructor.
    reportMade(controller, "onController", "my-location tracking controller")
    logger.info("Blitzer.de: my-location tracking through $controller (${f.getter}, ${f.setter}, TRACKING = $trackingField)")

    // The location button's own handler, where there is exactly one: a class keeping that controller, with a method
    // that reads its mode and, on OFF only, goes on to its own start -- the way the button starts following you (the
    // location settings checked, the camera put on your position first). The setter alone does nothing while Maps'
    // own location layer has no position for it. Without it found, the setter stays the way.
    if (offField == null) {
        logger.warning("Blitzer.de: my-location button not looked for (OFF's field not found)")
        return
    }
    data class Button(val type: String, val method: String, val field: String)
    val buttons = mutableListOf<Button>()
    mapsClassForEach { c ->
        if (c.fields.none { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == controller }) return@mapsClassForEach
        for (m in c.methods) {
            if (isStatic(m.accessFlags) || m.parameterTypes.isNotEmpty() || m.returnType != "V") continue
            val code = m.implementation?.instructions?.toList() ?: continue
            if (code.size > 8) continue
            val field = code.firstNotNullOfOrNull { i ->
                if (i.opcode != Opcode.IGET_OBJECT) null
                else ((i as ReferenceInstruction).reference as? FieldReference)?.takeIf { r -> r.definingClass == c.type && r.type == controller }?.name
            } ?: continue
            val readsMode = code.any { i ->
                i.opcode == Opcode.INVOKE_VIRTUAL && ((i as ReferenceInstruction).reference as? MethodReference)
                    ?.let { r -> r.definingClass == controller && r.name == f.getter && r.parameterTypes.isEmpty() } == true
            }
            val onOff = code.any { i ->
                i.opcode == Opcode.SGET_OBJECT && ((i as ReferenceInstruction).reference as? FieldReference)
                    ?.let { r -> r.definingClass == f.target && r.name == offField } == true
            }
            val goesOn = code.any { i ->
                i.opcode == Opcode.INVOKE_VIRTUAL && ((i as ReferenceInstruction).reference as? MethodReference)
                    ?.let { r -> r.definingClass == c.type && r.parameterTypes.isEmpty() && r.returnType == "V" } == true
            }
            if (readsMode && onOff && goesOn) buttons += Button(c.type, m.name, field)
        }
    }
    val b = buttons.singleOrNull()
    if (b == null) {
        logger.warning("Blitzer.de: my-location button: found ${buttons.size} (${buttons.map { it.type }}), the setter is used")
        return
    }
    replaceStub(
        FOLLOW, "start", listOf("Ljava/lang/Object;"), "Z", 2,
        """
            check-cast p0, ${b.type}
            invoke-virtual { p0 }, ${b.type}->${b.method}()V
            const/4 v0, 0x1
            return v0
        """,
    )
    replaceStub(
        FOLLOW, "controllerOf", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 2,
        """
            check-cast p0, ${b.type}
            iget-object v0, p0, ${b.type}->${b.field}:$controller
            return-object v0
        """,
    )
    reportMade(b.type, "onButton", "my-location button")
    logger.info("Blitzer.de: my-location button through ${b.type}->${b.method} (${b.field})")
}

/** Every [type] made calls Follow.[report] with itself, right after its super constructor. */
private fun BytecodePatchContext.reportMade(type: String, report: String, what: String) {
    val mutable = mutableClassDefBy(type)
    val inits = mutable.methods.filter { it.name == "<init>" }
    if (inits.isEmpty()) throw PatchException("$what has no constructor")
    for (init in inits) {
        val impl = init.implementation!!
        val self = impl.registerCount - init.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } - 1
        val superInit = impl.instructions.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_DIRECT && (insn as? Instruction35c)?.registerC == self &&
                ((insn as ReferenceInstruction).reference as MethodReference).name == "<init>"
        }
        if (superInit < 0) throw PatchException("$what's constructor no longer calls its super constructor")
        init.addInstruction(superInit + 1, "invoke-static/range { p0 .. p0 }, $FOLLOW->$report(Ljava/lang/Object;)V")
    }
}
