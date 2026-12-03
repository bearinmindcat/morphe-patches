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

internal const val FOLLOW = "${PKG}Follow;"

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
    val trackingField = classDefBy(f.target).let { e ->
        val code = e.methods.first { it.name == "<clinit>" }.code()
        val at = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "TRACKING" }
        code.drop(at).firstNotNullOfOrNull { i -> ((i as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf { i.opcode == Opcode.SPUT_OBJECT && it.definingClass == e.type } }?.name
    } ?: throw PatchException("my-location tracking: TRACKING's field not found")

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
    val mutable = mutableClassDefBy(controller)
    val inits = mutable.methods.filter { it.name == "<init>" }
    if (inits.isEmpty()) throw PatchException("my-location tracking controller has no constructor")
    for (init in inits) {
        val impl = init.implementation!!
        val self = impl.registerCount - init.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } - 1
        val superInit = impl.instructions.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_DIRECT && (insn as? Instruction35c)?.registerC == self &&
                ((insn as ReferenceInstruction).reference as MethodReference).name == "<init>"
        }
        if (superInit < 0) throw PatchException("my-location tracking controller's constructor no longer calls its super constructor")
        init.addInstruction(superInit + 1, "invoke-static/range { p0 .. p0 }, $FOLLOW->onController(Ljava/lang/Object;)V")
    }
    logger.info("Blitzer.de: my-location tracking through $controller (${f.getter}, ${f.setter}, TRACKING = $trackingField)")
}
