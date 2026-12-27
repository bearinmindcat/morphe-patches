package org.ungoogled.patches.tiktok

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.ungoogled.patches.samsung.rewriteStringLiterals
import org.ungoogled.patches.tiktok.TikTokConstants.COMPATIBILITY_TIKTOK
import org.w3c.dom.Document
import org.w3c.dom.Element

/*
 * "Change package name": a phone that already has TikTok installed from the Play Store refuses a second, re-signed
 * copy under the same package (and HushFeed's patches, applied together with these in one Morphe run, re-sign the
 * same way). Renamed, the patched copy installs beside the store app. Android refuses a second app that declares a
 * permission or provider authority another app already has (INSTALL_FAILED_DUPLICATE_PERMISSION,
 * INSTALL_FAILED_CONFLICTING_PROVIDER), so everything the manifest declares moves with the package, and the code's
 * literals of them follow. HushFeed's own "Run beside the store app" patch is the piece that lets a renamed copy sign
 * in; this patch only does the install-time rename.
 */

private const val STOCK_PACKAGE = "com.zhiliaoapp.musically"
private val PACKAGE_NAME = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
private val DECLARATIONS = setOf("permission", "permission-group", "permission-tree")
private val GUARD_ATTRIBUTES = listOf("android:permission", "android:readPermission", "android:writePermission")

private val log = java.util.logging.Logger.getLogger("TikTokChangePackageName")

/** A name of the app's own moved under [new]: one under the package keeps its suffix, any other gets it in front. */
private fun moved(value: String, new: String): String = when {
    value == STOCK_PACKAGE -> new
    value.startsWith("$STOCK_PACKAGE.") -> new + value.removePrefix(STOCK_PACKAGE)
    else -> "$new.$value"
}

private fun Document.elements(tag: String): List<Element> =
    getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

/** Authorities and permission names the manifest moved; the code's literals of them follow in the second pass. */
private val renamed = mutableMapOf<String, String>()

/**
 * Installs TikTok under a package name of your choosing, alongside the store app.
 *
 * Moves: the package itself; the six permissions it declares (WRITE_OTL_TOKEN, PRF_INTERNAL, the wallpaper
 * permission, the attribution-info permission, RECEIVE_ADM_MESSAGE and AndroidX's own
 * DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION, which guards the app's own unexported broadcast receivers -- left
 * behind, the renamed app would no longer hold the permission guarding its own receivers) and every use of one as a
 * uses-permission or a component/provider guard; every authority of its own <provider>s (not the <queries> entries
 * naming other apps' providers) -- most already sit under the package, two do not (ByteDance's shared
 * multi-process provider and the Facebook Content Provider's app-id authority) and still move, since an identical
 * authority on two installed apps is as much a conflict as a shared permission; the Facebook login redirect host
 * (fbconnect://cct.<package>, which the Facebook SDK builds from getPackageName()); and in code, every literal of a
 * moved authority or permission (also as a content:// URI).
 *
 * Deliberately left alone: component class names (real classes, which do not move), the app's http(s) deep-link
 * hosts (tiktok.com and its short-link domains), the musicsdk:// OAuth callback whose host happens to equal the
 * stock package (built by OTHER apps' TikTok SDK integrations against the real TikTok, not by this app), and any literal that
 * sends the app's identity to TikTok's own servers -- HushFeed's "Run beside the store app" is what makes a renamed
 * copy's sign-in work, not this patch.
 */
@Suppress("unused")
val tikTokChangePackageNamePatch = bytecodePatch(
    name = "Change package name",
    description = "Installs alongside the store TikTok under its own package name.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TIKTOK)

    val packageName = stringOption(
        key = "packageName",
        default = "org.ungoogled.tiktok",
        title = "Package name",
        description = "Must be a valid Android package name.",
        required = true,
    ) { it != null && it != STOCK_PACKAGE && it.matches(PACKAGE_NAME) }

    dependsOn(
        resourcePatch(description = "Moves the manifest to the new package name.") {
            execute {
                renamed.clear()
                val old = STOCK_PACKAGE
                val new = packageName.value!!
                var permissions = 0
                var authorities = 0
                var guards = 0
                var usesPermissions = 0
                var facebookHost = 0

                document("AndroidManifest.xml").use { manifest ->
                    val root = manifest.documentElement
                    if (root.getAttribute("package") != old) throw PatchException("not TikTok's manifest")
                    root.setAttribute("package", new)

                    // The app's own declared permissions; permission/permission-group/permission-tree may only
                    // appear as direct children of <manifest>, so there is no risk of catching another app's.
                    val declarations = manifest.elements("*").filter { it.tagName in DECLARATIONS }
                    for (declaration in declarations) {
                        val name = declaration.getAttribute("android:name")
                        if (name.isBlank() || name.startsWith("@")) continue
                        renamed[name] = moved(name, new)
                        declaration.setAttribute("android:name", renamed.getValue(name))
                        permissions++
                    }

                    // Only the app's own providers (not <queries> entries naming other apps', e.g. the ByteDance
                    // family's identifierprovider lookup): every authority is unique on a device.
                    val application = manifest.elements("application").single()
                    for (provider in manifest.elements("provider").filter { it.parentNode == application }) {
                        val names = provider.getAttribute("android:authorities").split(';').filter { it.isNotBlank() }
                        if (names.isEmpty()) continue
                        names.forEach { renamed[it] = moved(it, new); authorities++ }
                        provider.setAttribute("android:authorities", names.joinToString(";") { renamed.getValue(it) })
                    }

                    for (element in manifest.elements("*")) {
                        val name = element.getAttribute("android:name")
                        if (element.tagName == "uses-permission" && renamed.containsKey(name)) {
                            element.setAttribute("android:name", renamed.getValue(name))
                            usesPermissions++
                        }
                        for (attribute in GUARD_ATTRIBUTES) {
                            val value = element.getAttribute(attribute)
                            if (renamed.containsKey(value)) {
                                element.setAttribute(attribute, renamed.getValue(value))
                                guards++
                            }
                        }
                    }

                    // The Facebook SDK's login redirect: fbconnect://cct.<getPackageName()>.
                    for (data in manifest.elements("data")) {
                        if (data.getAttribute("android:host") == "cct.$old") {
                            data.setAttribute("android:host", "cct.$new")
                            facebookHost++
                        }
                    }
                }

                log.info(
                    "$old -> $new: $permissions permissions, $authorities authorities, $usesPermissions " +
                        "uses-permission, $guards guard attributes, $facebookHost Facebook redirect host moved",
                )
                // Measured against TikTok 48.3.3 (6 permissions, 23 authorities, 1 Facebook redirect host); anything
                // less means the manifest changed shape.
                if (permissions < 6) throw PatchException("package rename found only $permissions permissions")
                if (authorities < 23) throw PatchException("package rename found only $authorities provider authorities")
                if (facebookHost == 0) throw PatchException("the Facebook login redirect host did not move")
            }
        },
    )

    execute {
        // HushFeed's own "Run beside the store app" (applied together with these patches in one Morphe run) finds
        // and moves this one authority literal itself, by its own fingerprint in WallPaperDataProvider.<clinit> --
        // left in the map, this rewrite would get there first and HushFeed's would then find nothing to move.
        val codeRenamed = renamed.filterKeys { !it.endsWith(".wallpapercaller") }
        fun rename(s: String): String? {
            codeRenamed[s]?.let { return it }
            if (!s.startsWith("content://")) return null
            val rest = s.removePrefix("content://")
            val hit = codeRenamed.keys.filter { rest == it || rest.startsWith("$it/") }.maxByOrNull { it.length } ?: return null
            return "content://" + codeRenamed.getValue(hit) + rest.substring(hit.length)
        }
        // TikTok's providers mostly take their authority from ProviderInfo at bind time, not a literal of their own
        // in code; the wallpaper authority (excluded above) was the one exception found in 48.3.3, so 0 here (with
        // HushFeed applied) is expected, not a sign the rename missed something.
        val literals = rewriteStringLiterals(::rename)
        log.info("Package rename: $literals authority and permission literals moved in code")
    }
}
