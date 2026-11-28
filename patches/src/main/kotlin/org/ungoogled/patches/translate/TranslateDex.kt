package org.ungoogled.patches.translate

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import org.ungoogled.patches.gmail.stringOrNull

/**
 * Pins one of Translate's server-controlled switches (Phenotype flags, named "<Group>__<flag>"): every getter that
 * reads the switch [name] returns [value] -- a Boolean, a String, or 0L for a numeric experiment arm. A getter either
 * names the switch itself (`flags.f(3, "SpeakEasy__enabled", false).m(null)`) or reads the static field its class
 * initializer stored the switch in. Returns the number of getters pinned; none is a PatchException.
 */
internal fun BytecodePatchContext.pinSwitch(name: String, value: Any): Int {
    val type = when (value) {
        is Boolean -> "Z"
        is String -> "Ljava/lang/String;"
        0L -> "J"
        else -> throw PatchException("switch $name: cannot pin to $value")
    }
    var pinned = 0
    for (classDef in classDefByStrings(name, StringComparisonType.EQUALS)) {
        if (classDef.type.startsWith("Lorg/ungoogled/")) continue
        fun getter(method: com.android.tools.smali.dexlib2.iface.Method) =
            method.name != "<clinit>" && method.returnType == type && method.parameterTypes.isEmpty()
        val getters = mutableSetOf<String>()
        // 1. Getters that name the switch.
        for (method in classDef.methods) {
            if (getter(method) && method.implementation?.instructions?.any { it.stringOrNull() == name } == true) getters += method.name
        }
        // 2. Getters of a switch the class initializer created and kept in a static field.
        val init = classDef.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions?.toList().orEmpty()
        val at = init.indexOfFirst { it.stringOrNull() == name }
        if (at >= 0) {
            val stored = init.drop(at + 1).firstOrNull { it.opcode == Opcode.SPUT_OBJECT || it.stringOrNull() != null }
            val field = (stored as? ReferenceInstruction)?.reference as? FieldReference
            if (stored?.opcode == Opcode.SPUT_OBJECT && field != null && field.definingClass == classDef.type) {
                for (method in classDef.methods) {
                    if (getter(method) && method.implementation?.instructions?.any { insn ->
                            insn.opcode == Opcode.SGET_OBJECT && ((insn as ReferenceInstruction).reference as FieldReference).let {
                                it.definingClass == field.definingClass && it.name == field.name
                            }
                        } == true
                    ) getters += method.name
                }
            }
        }
        for (getter in getters) {
            mutableClassDefBy(classDef.type).methods.single { it.name == getter && it.returnType == type && it.parameterTypes.isEmpty() }.apply {
                val registers = implementation!!.registerCount
                if (registers < (if (type == "J") 2 else 1)) throw PatchException("switch $name: getter has no free register")
                addInstructions(
                    0,
                    when (value) {
                        is Boolean -> "const/4 v0, 0x${if (value) 1 else 0}\nreturn v0"
                        is String -> "const-string v0, \"$value\"\nreturn-object v0"
                        else -> "const-wide/16 v0, 0x0\nreturn-wide v0"
                    },
                )
            }
            pinned++
        }
    }
    if (pinned == 0) throw PatchException("switch $name: no getter found")
    return pinned
}
