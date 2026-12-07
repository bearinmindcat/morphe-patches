package io.github.tro123n.blitzer.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.logging.Logger

private val logger = Logger.getLogger("BlitzerPatch")

/** Google Maps, any version: every hook into Maps' own code is found by what it does, not by its name. */
internal val COMPATIBILITY_MAPS = Compatibility(
    name = "Google Maps",
    packageName = "com.google.android.apps.maps",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0xFFFFFF,
)

/** Maps already patched by bearinmind under its default new package name ("Change package name"), any version. */
internal val COMPATIBILITY_UNGOOGLED_MAPS = Compatibility(
    name = "Ungoogled Maps",
    packageName = "org.ungoogled.android.apps.maps",
    apkFileType = ApkFileType.APK,
    appIconColor = 0xFFFFFF,
)

private const val INIT = "io.github.tro123n.blitzer.Init"
private const val SETTINGS = "io.github.tro123n.blitzer.BlitzerSettings"
private const val TILE = "io.github.tro123n.blitzer.BlitzerTile"
private const val SERVICE = "io.github.tro123n.blitzer.BlitzerService"

/** What the manifest names, read by the manifest patch for the start and screen hooks. */
private var applicationClass: String? = null
private var componentFactory: String? = null

private fun Document.application() = getElementsByTagName("application").item(0) as Element

/** Why a hook was left out, on one line for the log and the settings' Diagnose ("NavCameraUpdate not found"). */
private fun reason(e: Throwable): String {
    val text = (e.message ?: e.toString()).lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    return Regex("""Failed to match the fingerprint: (?:[\w.]+\.)?(\w+?)Fingerprint(?:@\w+)?""")
        .replace(text) { "${it.groupValues[1]} not found" }
}

private fun Element.hasChildNamed(tag: String, name: String): Boolean {
    val nodes = getElementsByTagName(tag)
    return (0 until nodes.length).any { (nodes.item(it) as Element).getAttribute("android:name") == name }
}

/**
 * Declares what Blitzer.de brings into Maps' manifest: the provider that starts it as Maps starts, its settings
 * screen (also opened by a long press on the Quick Settings tile), the tile, and the service that keeps warning in
 * the background. Names of our own package only; permissions Maps lacks are added.
 */
private val blitzerManifestPatch = resourcePatch(description = "Declares Blitzer.de's start, settings screen, tile and background service.") {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val application = manifest.application()
            val pkg = root.getAttribute("package").ifEmpty { "com.google.android.apps.maps" }
            applicationClass = application.getAttribute("android:name").takeIf { it.isNotEmpty() }
                ?.let { if (it.startsWith(".")) pkg + it else it }
            componentFactory = application.getAttribute("android:appComponentFactory").takeIf { it.isNotEmpty() }

            val permissions = manifest.getElementsByTagName("uses-permission")
            val have = (0 until permissions.length).map { (permissions.item(it) as Element).getAttribute("android:name") }.toSet()
            for (p in listOf(
                "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_LOCATION", "android.permission.VIBRATE",
                "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.INTERNET",
                // Asked again at once when the network is back (out of a tunnel).
                "android.permission.ACCESS_NETWORK_STATE",
                // The screen-off guard keeps the phone awake for its warnings while driving.
                "android.permission.WAKE_LOCK",
            )) {
                if (p in have) continue
                val e = manifest.createElement("uses-permission")
                e.setAttribute("android:name", p)
                root.insertBefore(e, application)
            }

            // Android 11 and later show Maps only the apps its manifest names: Blitzer.de's own app (the report and
            // "open at the spot" buttons look for it) and the messengers beyond the two Maps names itself.
            val queries = (manifest.getElementsByTagName("queries").item(0) as? Element)
                ?: manifest.createElement("queries").also { root.insertBefore(it, application) }
            val listed = queries.getElementsByTagName("package")
                .let { l -> (0 until l.length).map { (l.item(it) as Element).getAttribute("android:name") }.toSet() }
            for (p in listOf(
                "de.blitzer", "de.blitzer.plus", "com.whatsapp", "com.whatsapp.w4b",
                "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
            )) {
                if (p in listed) continue
                val e = manifest.createElement("package")
                e.setAttribute("android:name", p)
                queries.appendChild(e)
            }

            if (!application.hasChildNamed("provider", INIT)) {
                val provider = manifest.createElement("provider")
                provider.setAttribute("android:name", INIT)
                // The package in it: two patched copies of Maps on one phone must not claim the same authority.
                provider.setAttribute("android:authorities", "$pkg.tro123n.blitzer")
                provider.setAttribute("android:exported", "false")
                application.appendChild(provider)
            }
            if (!application.hasChildNamed("activity", SETTINGS)) {
                val activity = manifest.createElement("activity")
                activity.setAttribute("android:name", SETTINGS)
                activity.setAttribute("android:label", "Blitzer.de")
                activity.setAttribute("android:theme", "@android:style/Theme.DeviceDefault.DayNight")
                activity.setAttribute("android:exported", "true")
                activity.setAttribute("android:configChanges", "orientation|screenSize|screenLayout|keyboardHidden")
                val filter = manifest.createElement("intent-filter")
                val action = manifest.createElement("action")
                action.setAttribute("android:name", "android.service.quicksettings.action.QS_TILE_PREFERENCES")
                filter.appendChild(action)
                activity.appendChild(filter)
                application.appendChild(activity)
            }
            if (!application.hasChildNamed("service", TILE)) {
                val tile = manifest.createElement("service")
                tile.setAttribute("android:name", TILE)
                tile.setAttribute("android:exported", "true")
                tile.setAttribute("android:label", "Blitzer")
                tile.setAttribute("android:icon", "@android:drawable/ic_menu_camera")
                tile.setAttribute("android:permission", "android.permission.BIND_QUICK_SETTINGS_TILE")
                val filter = manifest.createElement("intent-filter")
                val action = manifest.createElement("action")
                action.setAttribute("android:name", "android.service.quicksettings.action.QS_TILE")
                filter.appendChild(action)
                tile.appendChild(filter)
                application.appendChild(tile)
            }
            if (!application.hasChildNamed("service", SERVICE)) {
                val service = manifest.createElement("service")
                service.setAttribute("android:name", SERVICE)
                service.setAttribute("android:exported", "false")
                service.setAttribute("android:foregroundServiceType", "location")
                application.appendChild(service)
            }
        }
    }
}

/**
 * Maps' Application.onCreate starts Blitzer.de too: on root mount installs the provider is not there. The onCreate
 * Maps' Application runs is the nearest one up its class chain (GoogleMapsApplication inherits it); when none of Maps'
 * classes has one, the Application gets one that calls Android's first.
 */
private fun BytecodePatchContext.hookStart() {
    val name = applicationClass ?: throw PatchException("the manifest names no Application class")
    val type = "L" + name.replace('.', '/') + ";"
    var owner: String? = type
    while (owner != null) {
        val cls = classDefByOrNull(owner) ?: break
        val found = cls.methods.firstOrNull { it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V" }
        if (found != null) {
            if (found.implementation == null) throw PatchException("$owner->onCreate() has no code")
            val onCreate = mutableClassDefBy(owner).methods.single { it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V" }
            onCreate.addInstructions(
                onCreate.afterForeignHooks(),
                "invoke-static/range { p0 .. p0 }, ${PKG}Init;->application(Landroid/content/Context;)V",
            )
            return
        }
        owner = cls.superclass
    }
    // Only Android's own Application.onCreate: one of ours on Maps' Application, calling it first.
    val app = mutableClassDefByOrNull(type) ?: throw PatchException("$type not found")
    val parent = app.superclass ?: throw PatchException("$type has no superclass")
    app.methods.add(
        ImmutableMethod(type, "onCreate", emptyList(), "V", AccessFlags.PUBLIC.value, null, null, MutableMethodImplementation(1))
            .toMutable().apply {
                addInstructions(
                    0,
                    """
                        invoke-super { p0 }, $parent->onCreate()V
                        invoke-static { p0 }, ${PKG}Init;->application(Landroid/content/Context;)V
                        return-void
                    """,
                )
            },
    )
}

/**
 * Maps' component factory makes every Activity: asked for the licences screen with our action, it makes the settings
 * instead -- how they open on root mount installs, where the manifest entry of ours does not exist.
 */
private fun BytecodePatchContext.hookScreen() {
    val name = componentFactory ?: throw PatchException("the manifest names no component factory")
    val type = "L" + name.replace('.', '/') + ";"
    val factory = mutableClassDefByOrNull(type) ?: throw PatchException("$type not found")
    val instantiate = factory.methods.singleOrNull {
        it.name == "instantiateActivity" && it.returnType == "Landroid/app/Activity;" &&
            it.params() == listOf("Ljava/lang/ClassLoader;", "Ljava/lang/String;", "Landroid/content/Intent;")
    } ?: throw PatchException("$type->instantiateActivity not found")
    instantiate.addInstructions(
        0,
        """
            invoke-static { p2, p3 }, ${PKG}Init;->activityFor(Ljava/lang/String;Landroid/content/Intent;)Ljava/lang/String;
            move-result-object p2
        """,
    )
}

@Suppress("unused")
val blitzerPatch = bytecodePatch(
    name = "Blitzer.de Morphe patch",
    description = "Blitzer.de in Google Maps: Live-Blitzer, Kontrollen, feste Blitzer, Staus, Baustellen, Sperrungen und " +
        "Gefahren als Pins auf Maps' eigener Karte, Warnungen auf der Route (Kästchen oben rechts mit Countdown, Ton, " +
        "Ansage, Vibration), Fahrmodus ohne Route (warnt auf dem Weg, den du wahrscheinlich fährst), Sperrungen " +
        "umfahren, optional Waze-Meldungen (blau markiert). Alles in den eigenen Einstellungen schaltbar (Deutsch, " +
        "Englisch, Französisch). Für die Google-Maps-Patches von bearinmind (github.com/bearinmindcat/morphe-patches): " +
        "zusammen mit ihnen patchen. Ohne feste Versionsliste: was eine Maps-Version nicht hergibt, fällt einzeln weg " +
        "(Einstellungen > Diagnose).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS, COMPATIBILITY_UNGOOGLED_MAPS)
    dependsOn(blitzerManifestPatch)
    extendWith("extensions/tro123n-blitzer.mpe")

    execute {
        // Each hook on its own: one that does not find its place in this Maps version is left out, and what it
        // serves is switched off in the settings (Diagnose says which); the patch itself always applies.
        val results = LinkedHashMap<String, String?>()
        fun hook(name: String, block: () -> Unit) {
            try {
                block()
                results[name] = null
                logger.info("Blitzer.de: hook $name: ok")
            } catch (e: Throwable) {
                val why = reason(e)
                results[name] = why
                logger.warning("Blitzer.de: hook $name: not found: $why")
            }
        }
        hook("start") { hookStart() }
        hook("screen") { hookScreen() }
        hook("pins") { hookPins() }
        hook("zoom") { hookPinZoom() }
        hook("camera") { hookCamera() }
        hook("directions") { hookDirections() }
        hook("navigation") { hookNavigation() }
        hook("mute") { hookMute() }
        hook("follow") { hookFollow() }
        hook("trip") { hookPrimaryTrip() }
        hook("powersave") { hookPowerSave() }
        hook("limits") { hookSpeedLimits() }
        hook("route") {
            val segments = try {
                hookRouteColour()
            } catch (e: Throwable) {
                runCatching {
                    replaceStub(ROUTE, "problem", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(e.message ?: e.toString())}\"\nreturn-object v0")
                }
                throw e
            }
            if (segments != null) {
                try {
                    hookRouteStyle(segments)
                } catch (e: Throwable) {
                    logger.warning("Blitzer.de: no own route colours: $e")
                    runCatching {
                        replaceStub(ROUTE, "paintProblem", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(e.message ?: e.toString())}\"\nreturn-object v0")
                    }
                }
            } else {
                runCatching { replaceStub(ROUTE, "paintProblem", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"styled segments not found\"\nreturn-object v0") }
            }
        }
        hook("lines") { hookClosureLines() }

        val applied = results.entries.joinToString(" ") { (name, why) -> name + if (why == null) "+" else "-" }
        val problems = results.entries.filter { it.value != null }.joinToString("\n") { "${it.key}: ${it.value}" }
        val version = runCatching { packageMetadata.versionName }.getOrDefault("?")
        val patched = "Maps $version · " + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        replaceStub(HOOKS, "applied", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(applied, 400)}\"\nreturn-object v0")
        replaceStub(HOOKS, "problems", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(problems, 2000)}\"\nreturn-object v0")
        replaceStub(HOOKS, "patched", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"${smaliText(patched)}\"\nreturn-object v0")
        logger.info("Blitzer.de: hooks $applied ($patched)")
    }

    // After every patch of every bundle: bearinmind's settings classes are in the APK by then, when they are at all.
    finalize {
        // The patch's own version, for the extension's look for a newer release.
        replaceStub(UPDATE, "installed", emptyList(), "Ljava/lang/String;", 1, "const-string v0, \"$PATCH_VERSION\"\nreturn-object v0")
        try {
            hookCustomizationMain()
            logger.info("Blitzer.de: bearinmind's Customization screen: ok")
        } catch (e: Throwable) {
            logger.info("Blitzer.de: bearinmind's Customization screen: ${reason(e)}")
        }
        try {
            hookWazePage()
            logger.info("Blitzer.de: bearinmind's Waze page: ok")
        } catch (e: Throwable) {
            logger.info("Blitzer.de: bearinmind's Waze page: ${reason(e)}")
        }
    }
}

private const val WAZE_HOST = "Lio/github/tro123n/blitzer/WazeHost;"

/**
 * Blitzer.de's rows on bearinmind's "Waze & external data source" page (org.ungoogled.ui.CustomizationActivity's
 * buildWazePage): its settings, and Waze's alerts only through Blitzer.de. Nothing when bearinmind's settings are not
 * in this Maps.
 */
/**
 * A "Blitzer.de" row at the top of bearinmind's Customization screen (buildMainPage): the settings stay reachable
 * there with the card switched off.
 */
private fun BytecodePatchContext.hookCustomizationMain() {
    val screen = mutableClassDefByOrNull("Lorg/ungoogled/ui/CustomizationActivity;")
        ?: throw PatchException("bearinmind's settings are not in this Maps")
    val page = screen.methods.firstOrNull {
        it.name == "buildMainPage" && it.returnType == "V" && it.parameterTypes.map { p -> p.toString() } == listOf("Landroid/widget/LinearLayout;")
    } ?: throw PatchException("its main page not found")
    if (page.implementation?.instructions?.any { it.methodRef()?.definingClass == WAZE_HOST && it.methodRef()?.name == "mainPage" } == true) return
    page.addInstructions(0, "invoke-static/range {p0 .. p1}, $WAZE_HOST->mainPage(Landroid/app/Activity;Landroid/widget/LinearLayout;)V")
}

private fun BytecodePatchContext.hookWazePage() {
    val screen = mutableClassDefByOrNull("Lorg/ungoogled/ui/CustomizationActivity;")
        ?: throw PatchException("bearinmind's settings are not in this Maps")
    val page = screen.methods.firstOrNull {
        it.name == "buildWazePage" && it.returnType == "V" && it.parameterTypes.map { p -> p.toString() } == listOf("Landroid/widget/LinearLayout;")
    } ?: throw PatchException("its Waze page not found")
    if (page.implementation?.instructions?.any { it.methodRef()?.definingClass == WAZE_HOST } == true) return
    page.addInstructions(0, "invoke-static/range {p0 .. p1}, $WAZE_HOST->page(Landroid/app/Activity;Landroid/widget/LinearLayout;)V")
}
