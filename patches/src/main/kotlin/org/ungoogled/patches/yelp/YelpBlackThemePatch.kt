package org.ungoogled.patches.yelp

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import org.ungoogled.patches.yelp.YelpConstants.COMPATIBILITY_YELP
import org.w3c.dom.Element

/** Yelp's dark ground, grey 1400 (#0f0f0f): the default background and surface in dark mode. */
private const val DARK_GROUND = 0xFF0F0F0FL
private const val DARK_GROUND_RESOURCE = "@color/ref_color_gray_1400"

/** The Compose palettes that paint dark mode: its colours and its gradients. */
private val DARK_PALETTES = setOf("DarkColors.kt", "DarkGradients.kt")

/** The view screens: the night values of Yelp's semantic colours. */
private val blackNightColorsPatch = resourcePatch(
    description = "Paints the night ground colours black.",
) {
    execute {
        decode("res/values*/colors.xml")
        var colours = 0
        for (dir in this["res"].listFiles()!!.filter { it.isDirectory && it.name.startsWith("values") && "night" in it.name }) {
            if (!java.io.File(dir, "colors.xml").isFile) continue
            document("res/${dir.name}/colors.xml").use { xml ->
                val list = xml.getElementsByTagName("color")
                for (i in 0 until list.length) {
                    val colour = list.item(i) as Element
                    if (colour.textContent.trim() != DARK_GROUND_RESOURCE) continue
                    colour.textContent = "#ff000000"
                    colours++
                }
            }
        }
        // Measured against this Yelp version: the default background and the default surface.
        if (colours < 2) throw PatchException("only $colours night colours use Yelp's dark ground")
    }
}

/**
 * Yelp's dark mode paints its ground #0f0f0f, both in its view screens (night colour resources) and in its
 * Compose screens (the DarkColors palette and its gradients). That one grey becomes black; raised surfaces (sheets,
 * menus, cards on a stage) keep their lighter greys, so they still stand apart. Light mode is untouched.
 */
@Suppress("unused")
val yelpBlackThemePatch = bytecodePatch(
    name = "Black theme",
    description = "Pure black dark mode.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_YELP)
    dependsOn(blackNightColorsPatch)

    execute {
        val palettes = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.sourceFile !in DARK_PALETTES || !classDef.type.startsWith("Lcom/yelp/")) return@classDefForEach
            if (classDef.methods.any { m -> m.implementation?.instructions?.any { it.isDarkGround() } == true }) palettes += classDef.type
        }
        var literals = 0
        for (type in palettes) {
            mutableClassDefBy(type).methods.forEach { method ->
                val code = method.implementation?.instructions?.toList() ?: return@forEach
                code.withIndex().filter { it.value.isDarkGround() }.forEach { (index, insn) ->
                    method.replaceInstruction(index, "const-wide v${(insn as OneRegisterInstruction).registerA}, 0xff000000L")
                    literals++
                }
            }
        }
        // Measured against this Yelp version: one load in the colour palette, one in the gradients.
        if (palettes.size != DARK_PALETTES.size || literals < 2) {
            throw PatchException("Yelp's dark palettes: expected ${DARK_PALETTES.size} with the dark ground, found $palettes ($literals loads)")
        }
    }
}

private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.isDarkGround() =
    opcode == Opcode.CONST_WIDE && (this as WideLiteralInstruction).wideLiteral == DARK_GROUND
