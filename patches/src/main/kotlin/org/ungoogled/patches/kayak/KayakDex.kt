package org.ungoogled.patches.kayak

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** The string a const-string (or /jumbo) loads, or null. */
internal fun Instruction.stringOrNull(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) {
        ((this as ReferenceInstruction).reference as StringReference).string
    } else {
        null
    }

internal fun Method.usesString(string: String) = implementation?.instructions?.any { it.stringOrNull() == string } == true

internal fun Method.usesStringStartingWith(prefix: String) =
    implementation?.instructions?.any { it.stringOrNull()?.startsWith(prefix) == true } == true

private fun ClassDef.isOurs() = type.startsWith("Lorg/ungoogled/")

/** The app's classes (not the extension's) with a method that loads exactly [string]. */
internal fun BytecodePatchContext.classesUsing(string: String): List<ClassDef> =
    classDefByStrings(string, StringComparisonType.EQUALS).filter { c -> !c.isOurs() && c.methods.any { it.usesString(string) } }

/** The app's methods that load exactly [string]. */
internal fun BytecodePatchContext.methodsUsing(string: String): List<Pair<ClassDef, Method>> =
    classesUsing(string).flatMap { c -> c.methods.filter { it.usesString(string) }.map { c to it } }

/** The one app method that loads [string], or a PatchException naming [what]. */
internal fun BytecodePatchContext.methodUsing(string: String, what: String): Pair<ClassDef, Method> {
    val all = methodsUsing(string)
    return all.singleOrNull() ?: throw PatchException("$what: expected one method using \"$string\", found ${all.size}")
}

/**
 * The Kotlin data class whose toString() starts with [prefix] (for example `"StaySmartAd(resultId="`). R8
 * renames the classes but keeps these strings, and each one is unique to its class.
 */
internal fun BytecodePatchContext.dataClass(prefix: String): ClassDef {
    val all = dataClasses(prefix)
    return all.singleOrNull() ?: throw PatchException("expected one class whose toString starts with \"$prefix\", found ${all.size}")
}

/** Every class whose toString() starts with [prefix] (an API model and its app-side copy can share one). */
internal fun BytecodePatchContext.dataClasses(prefix: String): List<ClassDef> =
    classDefByStrings(prefix, StringComparisonType.STARTS_WITH).filter { c ->
        !c.isOurs() && c.methods.any { m ->
            m.name == "toString" && m.parameterTypes.isEmpty() && m.usesStringStartingWith(prefix)
        }
    }

/** The mutable copy of [method] in [classDef]. */
internal fun BytecodePatchContext.mutable(classDef: ClassDef, method: Method): MutableMethod =
    mutableClassDefBy(classDef.type).methods.single {
        it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
    }

/**
 * Makes this method (returning an object) first ask [hook], a static extension method taking v0 and returning
 * Object: a non-null answer is returned, null runs the method as it was. [prelude] loads the hook's argument
 * into v0; it must not use labels.
 */
internal fun MutableMethod.returnEarlyIfNotNull(prelude: String, hook: String, castTo: String? = null) {
    val code = implementation!!.instructions.toList()
    if (code.isEmpty()) throw PatchException("$name has no code")
    if (localRegisters() < 1) throw PatchException("$definingClass->$name has no local register")
    val cast = castTo?.let { "check-cast v0, $it\n" } ?: ""
    addInstructionsWithLabels(
        0,
        """
            $prelude
            invoke-static { v0 }, $hook
            move-result-object v0
            if-eqz v0, :ungoogled_original
            $cast
            return-object v0
        """,
        ExternalLabel("ungoogled_original", code.first()),
    )
}

/** The registers of [this] method that are not its parameters (v0..). */
internal fun Method.localRegisters(): Int {
    val parameters = parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 as Int } +
        if (com.android.tools.smali.dexlib2.AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return implementation!!.registerCount - parameters
}
