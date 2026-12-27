package org.ungoogled.patches.tiktok

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.ungoogled.patches.tiktok.TikTokConstants.COMPATIBILITY_TIKTOK
import org.w3c.dom.Element
import java.io.File

private const val ICON = "ungoogled_tiktok_icon"
private const val FOREGROUND = "ungoogled_tiktok_icon_foreground"
private const val BACKGROUND = "ungoogled_tiktok_icon_background"
private const val IMAGE = "ungoogled_tiktok_icon_image"
private val COLOUR = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
private val IMAGE_TYPES = mapOf("png" to "png", "jpg" to "jpg", "jpeg" to "jpg", "webp" to "webp")

/**
 * TikTok's own launcher icon (one adaptive icon) replaced by your own image, so a renamed copy is also visually
 * distinct from stock TikTok on the home screen. Only <application>'s icon and round icon point at the stock
 * adaptive icon -- no activity-alias or service declares its own -- so repointing those two attributes is enough.
 */
@Suppress("unused")
val tikTokChangeAppIconPatch = resourcePatch(
    name = "Change app icon",
    description = "Replaces the launcher icon with your own image.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TIKTOK)

    val image = stringOption(
        key = "image",
        default = null,
        title = "Your own image",
        description = "Path to a square PNG, JPG or WebP.",
        required = false,
    ) { it.isNullOrBlank() || it.substringAfterLast('.', "").lowercase() in IMAGE_TYPES }

    val background = stringOption(
        key = "background",
        default = "#000000",
        title = "Background",
        description = "Colour behind the image.",
        required = true,
    ) { it != null && COLOUR.matches(it) }

    val fill = booleanOption(
        key = "fill",
        default = false,
        title = "Fill the whole icon",
        description = "The image covers the icon edge to edge instead of sitting inside it.",
        required = true,
    )

    execute {
        val path = image.value?.takeIf { it.isNotBlank() }
            ?: throw PatchException("Change app icon needs an image: set the 'image' option")
        val ownImage = File(path)
        if (!ownImage.isFile) throw PatchException("the image was not found: ${ownImage.path}")
        val type = IMAGE_TYPES[ownImage.extension.lowercase()]
            ?: throw PatchException("the image must be a PNG, JPG or WebP: ${ownImage.name}")

        decode("res/mipmap*")
        val res = this["res"]
        File(res, "drawable-nodpi").mkdirs()
        ownImage.copyTo(File(res, "drawable-nodpi/$IMAGE.$type"), overwrite = true)
        // The adaptive icon's safe zone is the middle 66 of its 108 dp: 18 dp in from the edge.
        val inset = if (fill.value == true) "0dp" else "18dp"
        File(res, "drawable/$FOREGROUND.xml").apply { parentFile.mkdirs() }.writeText(
            """
                <?xml version="1.0" encoding="utf-8"?>
                <inset xmlns:android="http://schemas.android.com/apk/res/android"
                    android:drawable="@drawable/$IMAGE" android:inset="$inset" />
            """.trimIndent() + "\n",
        )

        document("res/values/colors.xml").use { xml ->
            xml.documentElement.appendChild(
                xml.createElement("color").apply {
                    setAttribute("name", BACKGROUND)
                    textContent = background.value!!
                },
            )
        }

        File(res, "mipmap-anydpi").mkdirs()
        File(res, "mipmap-anydpi/$ICON.xml").writeText(
            """
                <?xml version="1.0" encoding="utf-8"?>
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="@color/$BACKGROUND" />
                    <foreground android:drawable="@drawable/$FOREGROUND" />
                </adaptive-icon>
            """.trimIndent() + "\n",
        )

        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("no application element in the manifest")
            application.setAttribute("android:icon", "@mipmap/$ICON")
            application.setAttribute("android:roundIcon", "@mipmap/$ICON")
        }
    }
}
