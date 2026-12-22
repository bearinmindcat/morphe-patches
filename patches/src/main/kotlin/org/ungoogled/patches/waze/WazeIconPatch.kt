package org.ungoogled.patches.waze

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.ungoogled.patches.waze.WazeConstants.COMPATIBILITY_WAZE
import org.w3c.dom.Element
import java.io.File

private const val ICON = "ungoogled_waze_icon"
private const val FOREGROUND = "ungoogled_waze_icon_foreground"
private const val BACKGROUND = "ungoogled_waze_icon_background"
private const val IMAGE = "ungoogled_waze_icon_image"
private const val CAR_APP_SERVICE = "com.waze.car_lib.WazeCarAppService"
private val COLOUR = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
private val IMAGE_TYPES = mapOf("png" to "png", "jpg" to "jpg", "jpeg" to "jpg", "webp" to "webp")

/**
 * Issue #304: a distinct icon for this build, on the phone AND in the Android Auto car launcher -- changing
 * only the phone one would not do, since Android Auto reads its own, separate declaration. Today both point
 * at the exact same resource: the manifest's <application> android:icon, and WazeCarAppService's -- the
 * <service> Waze's Car App Library NAVIGATION entry is declared on -- OWN android:icon (a service can declare
 * one independently of the application's), are both @mipmap/launch_icon. Repointing only <application>'s, the
 * way Custom icon patches elsewhere in this bundle do for a plain launcher icon, would leave
 * WazeCarAppService's at the old icon, so Android Auto would still show stock Waze's. This patch builds one
 * new adaptive icon from the user's image and points both at it; nothing on Android Auto's own side needs
 * changing, since gearhead's nav-app allowlist matches on package name, not on how an app draws its icon.
 */
@Suppress("unused")
val wazeCustomIconPatch = resourcePatch(
    name = "Custom icon",
    description = "Replaces the launcher icon, on the phone and in Android Auto, with your own image.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    val image = stringOption(
        key = "image",
        default = null,
        title = "Your own image",
        description = "Path to a square PNG, JPG or WebP.",
        required = false,
    ) { it.isNullOrBlank() || it.substringAfterLast('.', "").lowercase() in IMAGE_TYPES }

    val background = stringOption(
        key = "background",
        default = "#33CCFF",
        title = "Background",
        description = "Colour behind the image. Waze's own blue by default.",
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
            ?: throw PatchException("Custom icon needs an image: set the 'image' option")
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

            val services = manifest.getElementsByTagName("service")
            var carService: Element? = null
            for (i in 0 until services.length) {
                val service = services.item(i) as Element
                if (service.getAttribute("android:name") == CAR_APP_SERVICE) {
                    carService = service
                    break
                }
            }
            carService?.setAttribute("android:icon", "@mipmap/$ICON")
                ?: throw PatchException("$CAR_APP_SERVICE not found: Android Auto would keep the stock icon")
        }
    }
}
