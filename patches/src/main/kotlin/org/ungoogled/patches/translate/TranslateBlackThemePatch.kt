package org.ungoogled.patches.translate

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import org.ungoogled.patches.translate.TranslateConstants.COMPATIBILITY_TRANSLATE
import org.w3c.dom.Element

/**
 * Translate's dark theme, as Material 3 colour roles (its screens, Compose ones included, read them from the theme):
 * the ground goes pure black and the raised levels keep a small step above it, so the input card, sheets and menus
 * stay apart from the ground -- the same idea as Gmail's Black theme.
 */
private val BLACK = linkedMapOf(
    "background" to "000000",
    "surface" to "000000",
    "surface_dim" to "000000",
    "surface_container_lowest" to "000000",
    "surface_container_low" to "000000",
    "surface_container" to "111111",
    "surface_container_high" to "1a1a1a",
    "surface_container_highest" to "222222",
    "surface_bright" to "2a2a2a",
)

/** The colour families Translate's dark screens draw with: Google Material 3 (static and wallpaper colours), Material 3. */
private val FAMILIES = listOf("gm3_sys_color_dark_", "gm3_sys_color_dynamic_dark_", "m3_sys_color_dark_", "m3_sys_color_dynamic_dark_")

/** Older surfaces: Material 2's dark defaults. */
private val OTHERS = mapOf(
    "design_dark_default_color_background" to "000000",
    "design_dark_default_color_surface" to "000000",
)

private fun black(name: String): String? {
    OTHERS[name]?.let { return it }
    for (family in FAMILIES) {
        if (name.startsWith(family)) return BLACK[name.removePrefix(family)]
    }
    return null
}

@Suppress("unused")
val translateBlackThemePatch = resourcePatch(
    name = "Black theme",
    description = "Pure black dark mode.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TRANSLATE)

    execute {
        decode("res/values*/colors.xml")
        var colours = 0
        val res = this["res"]
        for (dir in res.listFiles()!!.filter { it.isDirectory && it.name.startsWith("values") }) {
            if (!java.io.File(dir, "colors.xml").isFile) continue
            document("res/${dir.name}/colors.xml").use { xml ->
                val list = xml.getElementsByTagName("color")
                for (i in 0 until list.length) {
                    val colour = list.item(i) as Element
                    val value = black(colour.getAttribute("name")) ?: continue
                    colour.textContent = "#ff$value"
                    colours++
                }
            }
        }
        // Measured against this Translate version: 56 colour definitions across values, -v31 and -v34.
        if (colours < 45) throw PatchException("only $colours dark colours to blacken")
    }
}
