package org.ungoogled.patches.tiktok

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.ungoogled.patches.tiktok.TikTokConstants.COMPATIBILITY_TIKTOK
import org.w3c.dom.Element

private const val STOCK_LABEL = "@string/m9g"
private const val NEW_STRING = "ungoogled_tiktok_app_name"

/** A name as an Android string resource: backslashes, quotes and apostrophes escaped, a leading @ or ? too. */
private fun resourceText(name: String): String {
    val escaped = name.replace("\\", "\\\\").replace("\"", "\\\"").replace("'", "\\'")
    return if (escaped.startsWith("@") || escaped.startsWith("?")) "\\$escaped" else escaped
}

/**
 * The launcher name. TikTok's own label points at @string/m9g ("TikTok", translated into every language); it is
 * repointed at a new string the base module defines without translations, so no language split can shadow it and
 * every language shows the chosen name. The package name is unaffected; combine with Change package name to install
 * beside stock TikTok.
 */
@Suppress("unused")
val tikTokChangeAppNamePatch = resourcePatch(
    name = "Change app name",
    description = "Renames TikTok on the home screen.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TIKTOK)

    val appName = stringOption(
        key = "appName",
        default = "TikTok+",
        title = "App name",
        description = "Shown on the home screen and in App info.",
        required = true,
    ) { !it.isNullOrBlank() }

    execute {
        var relabeled = 0
        document("AndroidManifest.xml").use { manifest ->
            val elements = manifest.getElementsByTagName("*")
            for (i in 0 until elements.length) {
                val element = elements.item(i) as Element
                if (element.getAttribute("android:label") == STOCK_LABEL) {
                    element.setAttribute("android:label", "@string/$NEW_STRING")
                    relabeled++
                }
            }
        }
        if (relabeled == 0) throw PatchException("no manifest labels reference $STOCK_LABEL")

        document("res/values/strings.xml").use { strings ->
            strings.documentElement.appendChild(
                strings.createElement("string").apply {
                    setAttribute("name", NEW_STRING)
                    textContent = resourceText(appName.value!!.trim())
                },
            )
        }
    }
}
