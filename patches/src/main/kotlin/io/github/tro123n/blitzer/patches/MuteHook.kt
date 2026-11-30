package io.github.tro123n.blitzer.patches

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/**
 * MuteControllerImpl's dump: Maps names the class in it and prints its mute level right after "  muteLevel: " -- the
 * level every navigation sound of Maps' own goes by (Settings > Navigation > Mute state, the speaker button).
 */
private object MuteControllerDumpFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(string("MuteControllerImpl:"), string("  muteLevel: ")),
    custom = { _, classDef -> !foreign(classDef.type) },
)

/**
 * Hands Maps' navigation mute controller to the extension (Mute), so Blitzer.de's chime and voice keep quiet while
 * navigation is Muted, as Maps' own sounds do. Without it Mute reads Maps' stored setting instead.
 */
internal fun BytecodePatchContext.hookMute() {
    val dump = MuteControllerDumpFingerprint.method
    val controller = dump.definingClass
    val code = dump.code()
    // The level: the call on the controller itself, taking nothing and giving the enum, whose result is appended right
    // after "  muteLevel: " (it is made before the label).
    val label = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "  muteLevel: " }
    val appended = code.drop(label + 1).firstOrNull { insn ->
        ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let {
            it.name == "append" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } == true
    }?.let { (it as Instruction35c).registerD } ?: throw PatchException("the mute level is no longer appended after its label")
    val level = (label downTo 1).firstNotNullOfOrNull { i ->
        if (code[i].opcode != Opcode.MOVE_RESULT_OBJECT || (code[i] as OneRegisterInstruction).registerA != appended) return@firstNotNullOfOrNull null
        ((code[i - 1] as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
            code[i - 1].opcode == Opcode.INVOKE_VIRTUAL && it.definingClass == controller &&
                it.parameterTypes.isEmpty() && it.returnType.startsWith("L")
        }
    } ?: throw PatchException("MuteControllerImpl's mute level getter not found")
    // Read by name: the enum must still carry MUTED.
    val names = classDefBy(level.returnType).methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions?.mapNotNull {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
    }.orEmpty()
    if ("MUTED" !in names || "UNMUTED" !in names) throw PatchException("${level.returnType} is no longer the mute level enum")

    // Every controller made reports itself, right after its super constructor (`this` is reused at the end).
    val inits = classDefBy(controller).methods.filter { it.name == "<init>" }
    if (inits.isEmpty()) throw PatchException("MuteControllerImpl has no constructor")
    val sites = inits.map { init ->
        val impl = init.implementation!!
        val self = impl.registerCount - init.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } - 1
        val superInit = impl.instructions.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_DIRECT && (insn as? Instruction35c)?.registerC == self &&
                ((insn as ReferenceInstruction).reference as MethodReference).name == "<init>"
        }
        if (superInit < 0) throw PatchException("MuteControllerImpl's constructor no longer calls its super constructor")
        init.params() to superInit
    }

    // Mute.level(controller): the level's name. Ours first, then Maps'.
    replaceStub(
        MUTE, "level", listOf("Ljava/lang/Object;"), "Ljava/lang/String;", 2,
        """
            check-cast p0, $controller
            invoke-virtual { p0 }, $controller->${level.name}()${level.returnType}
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
    val mutable = mutableClassDefBy(controller)
    for ((parameters, superInit) in sites) {
        val init = mutable.methods.single { it.name == "<init>" && it.params() == parameters }
        init.addInstruction(superInit + 1, "invoke-static/range { p0 .. p0 }, $MUTE->onController(Ljava/lang/Object;)V")
    }
}
