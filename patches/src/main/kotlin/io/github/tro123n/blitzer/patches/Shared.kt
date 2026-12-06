package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.toInstructions
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

/** The extension's package, where every class of ours lives (apart from any other bundle's). */
internal const val PKG = "Lio/github/tro123n/blitzer/"
internal const val BLITZER_DE = "${PKG}BlitzerDe;"
internal const val VIEW = "${PKG}BlitzerView;"
internal const val ROUTE = "${PKG}BlitzerRoute;"
internal const val LINES = "${PKG}BlitzerLines;"
internal const val PINS = "${PKG}Pins;"
internal const val STEER = "${PKG}Steer;"
internal const val NAV = "${PKG}Nav;"
internal const val MUTE = "${PKG}Mute;"
internal const val HOOKS = "${PKG}Hooks;"
internal const val FOLLOW = "${PKG}Follow;"
internal const val PERF = "${PKG}Perf;"
internal const val UPDATE = "${PKG}Update;"
internal const val LIMITS = "${PKG}Limits;"
internal const val IMMUTABLE_LIST = "Lcom/google/common/collect/ImmutableList;"

/**
 * Packages of patch extensions -- ours and other bundles' (ReVanced's, Morphe's, bearinmind's) -- merged into the
 * same app. Searches for Maps' own classes skip them: their code is not Maps', and another bundle's extension
 * could otherwise be taken for the class sought.
 */
private val FOREIGN = listOf(PKG, "Lorg/ungoogled/", "Lapp/revanced/", "Lapp/morphe/", "Lcom/google/android/apps/maps/morphe/")

internal fun foreign(type: String) = FOREIGN.any { type.startsWith(it) }

/** Every class of Maps itself (none of a patch extension). */
internal fun BytecodePatchContext.mapsClassForEach(block: (ClassDef) -> Unit) {
    classDefForEach { c -> if (!foreign(c.type)) block(c) }
}

/** The invoke opcodes, by set: dexlib2's Opcode has a `name` field of its own ("invoke-static"). */
internal val INVOKES = setOf(
    Opcode.INVOKE_STATIC, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_DIRECT, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_SUPER,
    Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_DIRECT_RANGE, Opcode.INVOKE_INTERFACE_RANGE,
    Opcode.INVOKE_SUPER_RANGE,
)

internal fun Instruction.fieldRef() = (this as? ReferenceInstruction)?.reference as? FieldReference
internal fun Instruction.methodRef() = (this as? ReferenceInstruction)?.reference as? MethodReference
internal fun Method.params() = parameterTypes.map { it.toString() }
internal fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()
internal fun isStatic(flags: Int) = AccessFlags.STATIC.isSet(flags)
internal fun isPublic(flags: Int) = AccessFlags.PUBLIC.isSet(flags)

/** The register of parameter [index] (0 = this) of an instance method. */
internal fun MutableMethod.parameterRegister(index: Int): Int {
    val sizes = listOf(1) + parameterTypes.map { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
    return implementation!!.registerCount - sizes.sum() + sizes.take(index).sum()
}

/**
 * Where code of ours goes at the start of [this] method so that it runs after what other bundles' patches put there:
 * past a leading run of their calls into their extensions (or into methods they added to Maps' classes, named
 * "ua..."), each with the move-result and check-cast that follow it. A hook of theirs that hands on a changed
 * value -- a list, a boolean -- thus hands it to ours, and ours has the last word.
 */
internal fun Method.afterForeignHooks(): Int {
    val code = code()
    var i = 0
    while (i < code.size) {
        val call = code[i].methodRef()
        val theirs = call != null && code[i].opcode in INVOKES &&
            (foreign(call.definingClass) && !call.definingClass.startsWith(PKG) || call.name.startsWith("ua"))
        if (!theirs) break
        i++
        while (i < code.size && (code[i].opcode == Opcode.MOVE_RESULT || code[i].opcode == Opcode.MOVE_RESULT_OBJECT ||
                code[i].opcode == Opcode.MOVE_RESULT_WIDE || code[i].opcode == Opcode.CHECK_CAST)
        ) i++
    }
    return i
}

/**
 * Replaces the stub [name] of [owner] (one of ours) with [smali]. Static, and public when the stub was: a stub Maps'
 * own code calls (Steer.viasIterator) must stay reachable from Maps' packages, or Maps throws IllegalAccessError.
 */
internal fun BytecodePatchContext.replaceStub(owner: String, name: String, parameters: List<String>, returnType: String, registers: Int, smali: String) {
    val cls = mutableClassDefBy(owner)
    val stub = cls.methods.singleOrNull { it.name == name } ?: throw PatchException("$owner->$name not found")
    val access = AccessFlags.STATIC.value or (stub.accessFlags and AccessFlags.PUBLIC.value)
    cls.methods.remove(stub)
    cls.methods.add(
        ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returnType,
            access, null, null, MutableMethodImplementation(registers),
        ).toMutable().apply { addInstructions(0, smali) },
    )
}

/** A text for a smali const-string: quotes, backslashes and line breaks escaped, kept short. */
internal fun smaliText(text: String, max: Int = 160) =
    text.take(max).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", " ")

/**
 * Inserts [smali] so it runs on every path that reaches the instruction at [index], branches to a label on it
 * included. Plain addInstructions puts new code in front of the instruction and leaves its labels on it, so a
 * branch there would jump past the new code; a replace keeps a location's labels. Straight-line code only.
 */
internal fun MutableMethod.addInstructionsAtLabel(index: Int, smali: String) {
    val displaced = implementation!!.instructions[index]
    when (displaced.opcode) {
        Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_WIDE, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_EXCEPTION ->
            throw PatchException("cannot insert in front of ${displaced.opcode}: it has to stay where it is")
        else -> Unit
    }
    if (smali.lines().any { it.trim().startsWith(":") || Regex(",\\s*:\\w+\\s*$").containsMatchIn(it) }) {
        throw PatchException("addInstructionsAtLabel takes straight-line code only")
    }
    val compiled = smali.toInstructions(this)
    if (compiled.isEmpty()) throw PatchException("nothing to insert")
    replaceInstruction(index, compiled.first())
    addInstructions(index + 1, compiled.drop(1) + displaced)
}
