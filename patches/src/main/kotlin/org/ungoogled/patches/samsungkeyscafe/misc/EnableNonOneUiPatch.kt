package org.ungoogled.patches.samsungkeyscafe.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.ungoogled.patches.coloros.exportDynamicReceivers
import org.ungoogled.patches.coloros.redirectContextCalls
import org.ungoogled.patches.samsung.redirectOneUiMembers
import org.ungoogled.patches.samsung.rewriteStringLiterals
import org.ungoogled.patches.samsungkeyscafe.SamsungKeysCafeConstants.COMPATIBILITY_SAMSUNG_KEYS_CAFE
import org.w3c.dom.Element

private const val ONE_UI = "Lorg/ungoogled/samsungkeyscafe/OneUi;"
private const val SEM = "Lorg/ungoogled/samsungkeyscafe/Sem;"
private const val RECEIVERS = "Lorg/ungoogled/samsungkeyscafe/Receivers;"
private const val DRAWABLES = "Lorg/ungoogled/samsungkeyscafe/Drawables;"
internal const val SAMSUNG_KEYS_CAFE_EXTENSION = "extensions/samsungkeyscafe.mpe"

private val log = java.util.logging.Logger.getLogger("SamsungKeysCafe")

private const val HONEYBOARD_STOCK_PACKAGE = "com.samsung.android.honeyboard"

/**
 * Matches samsungkeyboard/misc/KeysCafeSupportPatch.kt's KEYS_CAFE_SHARED_UID (kept in sync by hand, since the two
 * apps are patched separately): not Samsung's own "android.uid.honeyboard", so Keys Cafe still installs next to a
 * real, Samsung-signed stock Samsung Keyboard on an actual Galaxy phone.
 */
private const val KEYS_CAFE_SHARED_UID = "org.ungoogled.keyscafe.plugin.uid"

/** The five plugin services Keys Cafe hosts for Samsung Keyboard to load, by the class name each one's intent-filter resolves from. */
private val PLUGIN_SERVICES = setOf(
    "com.samsung.android.keyscafe.honeytea.service.PluginHoneyTeaService",
    "com.samsung.android.keyscafe.bubbletea.plugin.ThemePlugin",
    "com.samsung.android.keyscafe.memecafe.plugin.MemePlugin",
    "com.samsung.android.keyscafe.memecafe.plugin.MemeRtsPlugin",
    "com.samsung.android.keyscafe.herb.service.PluginHerbService",
)

/**
 * On a Galaxy phone Keys Cafe shares Samsung Keyboard's user id (android.uid.honeyboard), so the keyboard's process
 * has Linux permission to read and write Keys Cafe's own data directory -- which the loaded plugin code needs for
 * its SQLite databases (key sounds, colors, the "Herb" diet settings): without a shared uid, the services still
 * load (see below) but their settings silently fail to read or save. Our Samsung Keyboard port always moves off
 * "android.uid.honeyboard" (it belongs to Samsung's signature, not ours; see its "Enable non-One UI ROM support"),
 * so Keys Cafe instead declares a user id of its own that cannot collide with anything real
 * (KEYS_CAFE_SHARED_UID) -- harmless alone, and shared once the keyboard's own opt-in "Keys Cafe support" patch
 * claims the same one. Either way, its five plugin services also get exported="true" plus the keyboard's own
 * "PLUGIN" permission (signatureOrSystem -- granted to Keys Cafe automatically, since Morphe signs both with the
 * same key), exactly how Home Up reaches One UI Home: that alone is enough for the keyboard to find and load them,
 * with or without the shared uid.
 */
private fun manifestPatch(keyboardPackage: () -> String) = resourcePatch(
    description = "Lets the keyboard's plugin host reach and use Keys Cafe's plugin services.",
) {
    execute {
        val pkg = keyboardPackage()
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            if (root.getAttribute("package") != "com.samsung.android.keyscafe") throw PatchException("not Keys Cafe's manifest")
            root.setAttribute("android:sharedUserId", KEYS_CAFE_SHARED_UID)

            val services = manifest.getElementsByTagName("service")
            var found = 0
            for (i in 0 until services.length) {
                val service = services.item(i) as Element
                if (service.getAttribute("android:name") !in PLUGIN_SERVICES) continue
                service.setAttribute("android:exported", "true")
                service.setAttribute("android:permission", "$pkg.permission.PLUGIN")
                found++
            }
            if (found < PLUGIN_SERVICES.size) throw PatchException("found $found of ${PLUGIN_SERVICES.size} plugin services")

            val usesPermissions = manifest.getElementsByTagName("uses-permission")
            for (i in 0 until usesPermissions.length) {
                val element = usesPermissions.item(i) as Element
                when (element.getAttribute("android:name")) {
                    "$HONEYBOARD_STOCK_PACKAGE.permission.PLUGIN" -> element.setAttribute("android:name", "$pkg.permission.PLUGIN")
                    "$HONEYBOARD_STOCK_PACKAGE.permission.KEYBOARD_SETTING" ->
                        element.setAttribute("android:name", "$pkg.permission.KEYBOARD_SETTING")
                }
            }
        }
    }
}

/**
 * Keys Cafe's own literals of the keyboard's identity: its bare package (building a ComponentName or looking up
 * the keyboard's own app/meta-data), the keyboard's default-input-method id as Settings.Secure reports it (Keys
 * Cafe compares this directly to know the keyboard is the active IME -- see HoneyBoardColorHelper; the class name
 * half never moves, since a renamed app's classes keep their original names), its KeyboardSettingsProvider content
 * URI and its KEYBOARD_SETTING permission name. The keyboard's own plugin action strings
 * (PLUGIN_HONEY_BOARD / PLUGIN_KEYS_CAFE_HERB / PLUGIN_KEYS_CAFE_HONEY_TEA / PLUGIN_RTS) and meta-data keys
 * (KEYS_CAFE_VERSION, HERB_TEA) are untouched by the keyboard's own renaming (they are not manifest-declared
 * names), so they need no matching change here.
 */
private fun literalsPatch(keyboardPackage: () -> String) = bytecodePatch(
    description = "Moves Keys Cafe's literals of the keyboard's identity to the keyboard's own package.",
) {
    execute {
        val pkg = keyboardPackage()
        val rewritten = rewriteStringLiterals { value ->
            when (value) {
                HONEYBOARD_STOCK_PACKAGE -> pkg
                "$HONEYBOARD_STOCK_PACKAGE/.service.HoneyBoardService" -> "$pkg/$HONEYBOARD_STOCK_PACKAGE.service.HoneyBoardService"
                "$HONEYBOARD_STOCK_PACKAGE.permission.KEYBOARD_SETTING" -> "$pkg.permission.KEYBOARD_SETTING"
                "content://$HONEYBOARD_STOCK_PACKAGE.provider.KeyboardSettingsProvider" -> "content://$pkg.provider.KeyboardSettingsProvider"
                else -> null
            }
        }
        log.info("Keyboard identity literals moved: $rewritten")
        // Measured against 1.7.00.13: 17 sites across the four literals.
        if (rewritten < 10) throw PatchException("only $rewritten keyboard identity literals found")
    }
}

/**
 * Sends Keys Cafe's uses of One UI's additions to Android classes through OneUi (see redirectOneUiMembers), its
 * two run-time registerReceiver calls through Receivers (see exportDynamicReceivers), and every Context.getDrawable
 * call through Drawables (see redirectContextCalls): the HoneyTea plugin's own setting-change notice and the GTS
 * cell provider's Sticker Center listener both pass no RECEIVER_EXPORTED / RECEIVER_NOT_EXPORTED flag on a stock
 * Samsung Keyboard (a system app there), which throws a SecurityException on an installed app once Android 13+
 * applies. Not-exported is correct for both here: HoneyTea's is Keys Cafe's own broadcast to its plugin copy loaded
 * in the keyboard's process, and the two now share a user id (see manifestPatch), so Android already treats it as
 * the same app; the GTS one is a real other app's broadcast, but that provider needs WRITE_SECURE_SETTINGS and
 * never starts here anyway. getDrawable needs the same kind of safety net for a different reason: several of its
 * own keyboard-preview icons (e.g. drawable/textinput_qwerty_ic_space) are not PNG/XML but a Samsung-proprietary
 * "SPR\0" sprite format with no codec outside One UI, so Context.getDrawable(int) genuinely returns null for them
 * here, which a Kotlin "!!" a few lines later turns into a crash the moment a preset keyboard (Simple, Dvorak, ...)
 * is first previewed (H4.i.<clinit>, SpaceKeyUtilsWrapper, via H4.g's constructor building the preview's
 * PresenterContext) -- see Drawables' doc for the fuller account.
 */
private val oneUiMembersPatch = bytecodePatch(
    description = "Answers One UI's additions to Android classes where the phone has none.",
) {
    extendWith(SAMSUNG_KEYS_CAFE_EXTENSION)

    execute {
        val (calls, fields) = redirectOneUiMembers(ONE_UI, SEM)
        log.info("One UI members: $calls calls, $fields fields")
        // Measured against 1.7.00.13: 9 calls (SemSystemProperties/SemFloatingFeature/SemPersonaManager/
        // SemExtendedFormat are undefined classes, covered by the extension's generated stand-ins instead), 1 field.
        if (calls < 5) throw PatchException("only $calls One UI calls found")

        val receivers = exportDynamicReceivers(RECEIVERS)
        log.info("registerReceiver calls moved: $receivers")
        // Measured against 1.7.00.13: 2 calls (HoneyTea's setting-change receiver, the GTS cell provider's).
        if (receivers < 2) throw PatchException("only $receivers registerReceiver calls found")

        val drawables = redirectContextCalls(
            DRAWABLES,
            mapOf("getDrawable(I)Landroid/graphics/drawable/Drawable;" to "getDrawable(Landroid/content/Context;I)Landroid/graphics/drawable/Drawable;"),
        )
        log.info("Context.getDrawable calls moved: $drawables")
        // Measured against 1.7.00.13: 67 call sites across the app (incl. bundled libraries); the undecodable
        // "SPR\0" ones are only a handful of them.
        if (drawables < 20) throw PatchException("only $drawables Context.getDrawable calls found")
    }
}

/**
 * Off One UI Keys Cafe dies at once, on SemSystemProperties. The extension carries stand-ins for the four One UI
 * classes it calls (none of which it needs for real: Samsung's Knox persona check, floating feature flags and
 * device-local theme storage all answer "off/absent" sensibly), and its plugin services reach our ported Samsung
 * Keyboard the way Home Up reaches One UI Home (see manifestPatch).
 */
@Suppress("unused")
val enableNonOneUiPatch = bytecodePatch(
    name = "Enable non-One UI ROM support",
    description = "Makes Keys Cafe usable on non-One UI ROMs, next to a non-Samsung Samsung Keyboard.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYS_CAFE)

    val keyboardPackageName = stringOption(
        key = "keyboardPackageName",
        default = "org.ungoogled.honeyboard",
        title = "Samsung Keyboard package name",
        description = "The package name given to the paired Samsung Keyboard (or SBoard) build's own " +
            "\"Change package name\"/\"Build SBoard\" option.",
        required = true,
    ) { it != null && it != HONEYBOARD_STOCK_PACKAGE && it.matches(Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")) }

    dependsOn(
        manifestPatch { keyboardPackageName.value!! },
        literalsPatch { keyboardPackageName.value!! },
        oneUiMembersPatch,
        localSettingsPatch,
    )
    extendWith(SAMSUNG_KEYS_CAFE_EXTENSION)
}
