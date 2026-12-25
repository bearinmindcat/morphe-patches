package org.ungoogled.patches.samsungkeyscafe.misc

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val LOCAL_SETTINGS = "Lorg/ungoogled/samsungkeyscafe/LocalSettings;"
private const val SETTINGS_GLOBAL = "Landroid/provider/Settings\$Global;"

/**
 * Keys Cafe writes several of its own switches to Settings.Global ("keys_cafe_layout_setting", the "Make your own
 * keyboard" master switch; "keys_cafe_theme_setting", its key-colour theme) with no try/catch at all, assuming the
 * system-app privilege a real Samsung Keyboard install gives it. An ordinary install gets WRITE_SECURE_SETTINGS
 * refused and the switch crashed Keys Cafe the moment it was flipped. Every Settings.Global call in the whole app
 * (not only the two keys above -- Keys Cafe's own backup/restore and its "GTS" Good Lock cell both read and write
 * this table generically, by name, through a shared internal framework, so there is no single call site to patch
 * instead) moves to LocalSettings, which answers exactly as Android's table would when the real call succeeds, and
 * keeps a refused one in a file instead -- see its own doc for why that file, not SharedPreferences, is load-bearing
 * for the Samsung Keyboard side of this (SystemAccess there reads the same file).
 */
internal val localSettingsPatch = bytecodePatch(
    description = "Lets Keys Cafe keep its own Settings.Global switches without a system app's privileges.",
) {
    extendWith(SAMSUNG_KEYS_CAFE_EXTENSION)

    execute {
        val shims = mutableClassDefBy(LOCAL_SETTINGS).methods
            .map { Triple(it.name, it.parameterTypes.joinToString(""), it.returnType) }.toSet()

        val virtual = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)
        val invokes = virtual + setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

        /** The shim's name and parameters for a call, or null when LocalSettings does not take it (e.g. getUriFor). */
        fun shim(opcode: Opcode, r: MethodReference): Pair<String, String>? {
            if (r.definingClass != SETTINGS_GLOBAL) return null
            val name = "global" + r.name.replaceFirstChar(Char::uppercaseChar)
            val parameters = r.parameterTypes.joinToString("")
            return (name to parameters).takeIf { Triple(name, parameters, r.returnType) in shims }
        }

        fun calls(m: Method) = m.implementation?.instructions?.any { insn ->
            insn.opcode in invokes && shim(insn.opcode, (insn as ReferenceInstruction).reference as MethodReference) != null
        } ?: false

        val sites = mutableListOf<Pair<String, Method>>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            classDef.methods.filter(::calls).forEach { sites += classDef.type to it }
        }

        var moved = 0
        for ((type, method) in sites) {
            val mutableMethod = mutableClassDefBy(type).methods.first {
                it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
            }
            val instructions = mutableMethod.implementation!!.instructions
            for (index in instructions.indices) {
                val insn = instructions[index]
                if (insn.opcode !in invokes) continue
                val r = (insn as ReferenceInstruction).reference as MethodReference
                val (name, parameters) = shim(insn.opcode, r) ?: continue
                val target = "$LOCAL_SETTINGS->$name($parameters)${r.returnType}"
                val call = when (insn) {
                    is FiveRegisterInstruction -> listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                        .take(insn.registerCount).joinToString(", ", "invoke-static {", "}, $target") { "v$it" }
                    is RegisterRangeInstruction ->
                        "invoke-static/range {v${insn.startRegister} .. v${insn.startRegister + insn.registerCount - 1}}, $target"
                    else -> continue
                }
                mutableMethod.replaceInstruction(index, call)
                moved++
            }
        }
        // Measured against 1.7.00.13: 27 calls (5 putInt, 3 putString, 9 getInt incl. the throwing overload,
        // 4 getString, 6 getFloat; getUriFor is left alone, it is not security-gated).
        if (moved < 20) throw PatchException("only $moved Settings.Global calls found to move")
        java.util.logging.Logger.getLogger("SamsungKeysCafe").info("Settings.Global calls moved: $moved")
    }
}
