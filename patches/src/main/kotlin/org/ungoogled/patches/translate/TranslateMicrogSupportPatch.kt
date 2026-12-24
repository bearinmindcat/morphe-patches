package org.ungoogled.patches.translate

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.AvailabilityResolver
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.InstallerType
import app.morphe.patcher.patch.PatchAvailability
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import org.ungoogled.patches.gmail.methodsUsing
import org.ungoogled.patches.gmail.mutable
import org.ungoogled.patches.gmail.single
import org.ungoogled.patches.gmail.stringOrNull
import org.ungoogled.patches.shared.MicrogRe
import org.ungoogled.patches.shared.keepIconAndNameOption
import org.ungoogled.patches.shared.keepsIconAndName
import org.ungoogled.patches.shared.microgBadge
import org.ungoogled.patches.shared.microgPackageName
import org.ungoogled.patches.shared.microgPackageNameOption
import org.ungoogled.patches.translate.TranslateConstants.COMPATIBILITY_TRANSLATE
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File

private const val STOCK_PACKAGE = "com.google.android.apps.translate"
/** microG Translate's own package, so it installs beside stock Translate. */
private const val MICROG_TRANSLATE_DEFAULT = "org.ungoogled.android.apps.translate.microg"
/** The package of this run: MICROG_TRANSLATE_DEFAULT unless the patch option names another. */
private var microgTranslate = MICROG_TRANSLATE_DEFAULT
/** Translate's signing certificate (SHA-1; the same legacy signer as Photos'), which microG reports to Google for this app. */
private const val STOCK_CERT_SHA1 = "24bb24c05e47e0aefa68a58a766179d9b613a600"
private const val APP_NAME = "microG Translate"
private const val STOCK_LABEL = "@string/app_name"
private const val NEW_LABEL = "@string/ungoogled_app_name"
private const val STOCK_ICON = "@mipmap/adaptiveproduct_translate"
private const val ICON = "ungoogled_microg_icon"

/**
 * Translate's own names that must move with the package, or the two Translates collide (Android refuses a second
 * app with the same provider authority or permission): every provider authority and every permission Translate
 * declares. Measured against this Translate version; the manifest half checks the manifest still holds exactly these.
 */
private val AUTHORITIES = listOf(
    "com.google.android.apps.translate.offline.fileprovider", "com.google.android.apps.translate.androidx-startup",
    "com.google.android.apps.translate.mlkitinitprovider", "com.google.android.apps.translate.chime_sdk_file_provider",
    "com.google.android.apps.translate.lifecycle-process",
)
private val PERMISSIONS = listOf("com.google.android.apps.translate.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")

/** A name of Translate's own, moved under microG Translate's package. */
private fun moved(name: String): String = when {
    name == STOCK_PACKAGE -> microgTranslate
    name.startsWith("$STOCK_PACKAGE.") -> microgTranslate + name.substring(STOCK_PACKAGE.length)
    else -> "$microgTranslate.$name"
}

/** Every name of Translate's own the patch moves, old to new: its package (its own intents), authorities, permissions. */
private var ownNamesFor: String? = null
private var ownNamesCache: Map<String, String> = emptyMap()
private val OWN_NAMES: Map<String, String>
    get() {
        if (ownNamesFor != microgTranslate) {
            ownNamesCache = (listOf(STOCK_PACKAGE) + AUTHORITIES + PERMISSIONS).associateWith(::moved)
            ownNamesFor = microgTranslate
        }
        return ownNamesCache
    }

/** microG Translate's name for one of Translate's own names, or a content URI of Translate's own; null if neither. */
private fun ownName(value: String): String? {
    OWN_NAMES[value]?.let { return it }
    if (value.startsWith("content://")) {
        val rest = value.removePrefix("content://")
        val authority = rest.substringBefore('/')
        if (authority in AUTHORITIES || authority == STOCK_PACKAGE) return "content://" + moved(authority) + rest.substring(authority.length)
    }
    return null
}

/** microG-RE's name for a Play services name in Translate's code, its push actions included; null if it is none. */
private fun playServicesName(value: String): String? = MicrogRe.route(value) ?: MicrogRe.PUSH_ACTION_ROUTES[value]

/** microG Translate's name for a whole string in Translate's code: Play services' (microG-RE's) or Translate's own; null if neither. */
private fun rename(value: String): String? = playServicesName(value) ?: ownName(value)

/** The push actions Translate's FCM client uses: without microG-RE's names it gets no token and no notifications. */
private val PUSH_ACTIONS_USED = listOf(
    "com.google.android.c2dm.intent.REGISTER", "com.google.android.c2dm.intent.REGISTRATION",
    "com.google.android.c2dm.intent.RECEIVE", "com.google.iid.TOKEN_REQUEST",
)

private fun Document.elements(tag: String): List<Element> =
    getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

private val translateMicrogResourcesPatch: ResourcePatch = resourcePatch(
    description = "Moves Translate's package, providers and permissions under microG Translate's own, points its Play " +
        "services permissions and push actions at microG and tells microG which app to vouch for.",
) {
    execute {
        val keep = keepsIconAndName(translateMicrogSupportPatch)
        microgTranslate = microgPackageName(translateMicrogSupportPatch, MICROG_TRANSLATE_DEFAULT, STOCK_PACKAGE)
        val counts = linkedMapOf<String, Int>()
        fun count(what: String) { counts[what] = (counts[what] ?: 0) + 1 }

        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            if (root.getAttribute("package") != STOCK_PACKAGE) throw PatchException("not Translate's manifest")
            root.setAttribute("package", microgTranslate)

            // Translate's own permissions: their declarations, the ones it holds, and the components they guard.
            val declared = manifest.elements("permission").map { it.getAttribute("android:name") }.toSet()
            if (declared != PERMISSIONS.toSet()) throw PatchException("Translate's own permissions changed: ${declared - PERMISSIONS.toSet()} / ${PERMISSIONS.toSet() - declared}")
            // A <uses-permission>/<permission> can name every vendor (an unknown permission is just never
            // granted, not a parse error); a single-valued guard attribute (android:permission et al.) can
            // only name one, so that one is the preferred vendor's (issue #324).
            for (element in manifest.elements("*")) {
                if (element.tagName == "permission" || element.tagName == "uses-permission") {
                    val value = element.getAttribute("android:name")
                    if (value in declared) {
                        element.setAttribute("android:name", moved(value))
                        count("own permission")
                    } else {
                        val targets = MicrogRe.vendorTargets(value, MicrogRe::permissionRoutes)
                        if (targets.isNotEmpty()) {
                            MicrogRe.fanOutAttribute(element, "android:name", targets)
                            count("Play services permission")
                        }
                    }
                } else {
                    for (attribute in listOf("android:permission", "android:readPermission", "android:writePermission")) {
                        val value = element.getAttribute(attribute)
                        val to = if (value in declared) moved(value)
                            else MicrogRe.permissionRoutes(MicrogRe.VENDORS.first())[value] ?: continue
                        element.setAttribute(attribute, to)
                        count(if (value in declared) "own permission" else "Play services permission")
                    }
                }
            }

            // Push messages: microG-RE delivers them only with its own RECEIVE action, under either vendor.
            for (action in manifest.elements("action")) {
                val targets = MicrogRe.vendorTargets(action.getAttribute("android:name"), MicrogRe::pushActionRoutes)
                if (targets.isEmpty()) continue
                MicrogRe.fanOutAttribute(action, "android:name", targets)
                count("push action")
            }

            // Every provider of Translate's own: authorities are unique on a phone.
            val application = manifest.elements("application").single()
            val authorities = mutableListOf<String>()
            for (provider in manifest.elements("provider").filter { it.parentNode == application }) {
                val list = provider.getAttribute("android:authorities").split(';')
                authorities += list
                provider.setAttribute("android:authorities", list.joinToString(";") { moved(it) })
            }
            if (authorities.toSet() != AUTHORITIES.toSet()) {
                throw PatchException("Translate's providers changed: ${authorities.toSet() - AUTHORITIES.toSet()} / ${AUTHORITIES.toSet() - authorities.toSet()}")
            }

            // Android 11+ package visibility, and whom microG vouches for: every vendor microG-RE has
            // shipped under, so whichever is installed finds the keys it reads under its own
            // basePackageName (issue #324).
            val queries = manifest.elements("queries").firstOrNull { it.parentNode == root }
                ?: manifest.createElement("queries").also { root.insertBefore(it, root.firstChild) }
            MicrogRe.addVendorManifestEntries(manifest, queries, application, STOCK_PACKAGE, STOCK_CERT_SHA1)

            // The launcher, share sheet and app-switcher name, and the launcher icon.
            if (!keep) {
                for (element in manifest.elements("*")) {
                    if (element.getAttribute("android:label") == STOCK_LABEL) {
                        element.setAttribute("android:label", NEW_LABEL)
                        count("label")
                    }
                    if (element.getAttribute("android:icon") == STOCK_ICON) {
                        element.setAttribute("android:icon", "@mipmap/$ICON")
                        count("icon")
                    }
                }
            }
        }

        if (!keep) {
            // The app name.
            document("res/values/strings.xml").use { strings ->
                if (strings.elements("string").none { it.getAttribute("name") == NEW_LABEL.removePrefix("@string/") }) {
                    strings.documentElement.appendChild(strings.createElement("string").apply {
                        setAttribute("name", NEW_LABEL.removePrefix("@string/"))
                        textContent = APP_NAME
                    })
                }
            }

            // microG Translate's icon: Translate's own, with microG's C as a badge.
            val res = this["res"]
            File(res, "drawable").mkdirs()
            File(res, "drawable/ungoogled_microg_badge.xml").writeText(microgBadge())
            File(res, "drawable/ungoogled_microg_foreground.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <layer-list xmlns:android="http://schemas.android.com/apk/res/android">
                    <item android:drawable="@mipmap/adaptiveproduct_translate_foreground_color_108" />
                    <item android:drawable="@drawable/ungoogled_microg_badge" />
                </layer-list>
                """.trimIndent() + "\n",
            )
            File(res, "mipmap-anydpi").mkdirs()
            File(res, "mipmap-anydpi/$ICON.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="@mipmap/adaptiveproduct_translate_background_color_108" />
                    <foreground android:drawable="@drawable/ungoogled_microg_foreground" />
                </adaptive-icon>
                """.trimIndent() + "\n",
            )
        }

        // Measured against this Translate version.
        val expected = mapOf("own permission" to 2, "Play services permission" to 3, "push action" to 1, "label" to 2, "icon" to 1)
        val checked = if (keep) expected - setOf("label", "icon") else expected
        val short = checked.filter { (k, v) -> (counts[k] ?: 0) < v }
        if (short.isNotEmpty()) throw PatchException("microG Translate found less than expected: " + short.keys.joinToString { "$it ${counts[it] ?: 0}/${checked[it]}" })
    }
}

/** Play services' own checks in Translate: is this package signed by Google, and is Play services there. */
private const val SIGNATURE_HISTORY = "Unable to obtain package certificate history."
private const val GMS_VERSION_KEY = "com.google.android.gms.version"

@Suppress("unused")
val translateMicrogSupportPatch: BytecodePatch = bytecodePatch(
    name = "Add microG-RE support",
    description = "Builds microG Translate, a separate app next to Google Translate that signs in through microG-RE. Not for root installs.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TRANSLATE)
    keepIconAndNameOption("Translate")
    microgPackageNameOption("Translate", MICROG_TRANSLATE_DEFAULT)
    category("microG-RE")
    // A mount install keeps stock Translate's manifest, so microG never learns whom to vouch for.
    availability(AvailabilityResolver { installer, _ ->
        if (installer == InstallerType.MOUNT) PatchAvailability.UNAVAILABLE else PatchAvailability.DISABLED
    })
    dependsOn(translateMicrogResourcesPatch)
    extendWith(TranslateConstants.TRANSLATE_EXTENSION)

    execute {
        // Play services' client library in Translate checks that Play services is installed and signed by Google
        // before it binds; microG is neither, so both checks report success, as in microG Maps, Gmail and Photos.
        val anchors = methodsUsing(setOf(SIGNATURE_HISTORY, GMS_VERSION_KEY))
        mutable(anchors.single(SIGNATURE_HISTORY, "Play services signature check")).apply {
            if (returnType != "Z" || parameterTypes.map(CharSequence::toString) != listOf("Landroid/content/pm/PackageInfo;", "Z")) {
                throw PatchException("Play services signature check changed shape")
            }
            addInstructions(0, "const/4 v0, 0x1\nreturn v0")
        }
        val availability = anchors[GMS_VERSION_KEY].orEmpty().filter {
            it.method.returnType == "I" && it.method.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;", "I")
        }.singleOrNull() ?: throw PatchException("Play services availability check not found")
        mutable(availability).addInstructions(0, "const/4 v0, 0x0\nreturn v0")
    }

    // Every Play services name and every name of Translate's own in Translate's code: in finalize, after every
    // other patch has run, so code they add is covered too.
    finalize {
        val holders = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            if (classDef.methods.any { m -> m.implementation?.instructions?.any { it.stringOrNull()?.let(::rename) != null } == true }) {
                holders += classDef.type
            }
        }
        val rewritten = linkedMapOf<String, Int>()
        val pushActions = mutableSetOf<String>()
        for (type in holders) {
            for (method in mutableClassDefBy(type).methods) {
                val instructions = method.implementation?.instructions?.toList() ?: continue
                // Reversed: a Play services name adds two instructions right after the const-string it
                // leaves alone (the original Google string -- MicrogVendor.playServicesName resolves it at
                // runtime, issue #324), shifting every later index in the live method; a Translate-own name
                // is still replaced in place, which does not shift anything. Earlier indices are
                // unaffected until their own turn either way.
                for (index in instructions.indices.reversed()) {
                    val insn = instructions[index]
                    val value = insn.stringOrNull() ?: continue
                    rename(value) ?: continue
                    val register = (insn as OneRegisterInstruction).registerA
                    if (playServicesName(value) != null) {
                        method.addInstructions(
                            index + 1,
                            """
                                invoke-static/range { v$register .. v$register }, Lorg/ungoogled/translate/MicrogVendor;->playServicesName(Ljava/lang/String;)Ljava/lang/String;
                                move-result-object v$register
                            """,
                        )
                        rewritten["Play services"] = (rewritten["Play services"] ?: 0) + 1
                        if (value in MicrogRe.PUSH_ACTION_ROUTES) pushActions += value
                    } else {
                        val to = ownName(value) ?: continue
                        val opcode = if (insn.opcode == Opcode.CONST_STRING) "const-string" else "const-string/jumbo"
                        method.replaceInstruction(index, "$opcode v$register, \"$to\"")
                        rewritten["Translate"] = (rewritten["Translate"] ?: 0) + 1
                    }
                }
            }
        }
        // Measured on this Translate version: 100 and 6.
        if ((rewritten["Play services"] ?: 0) < 80 || (rewritten["Translate"] ?: 0) < 5) {
            throw PatchException("rewrote only $rewritten names; Translate changed shape")
        }
        val missing = PUSH_ACTIONS_USED - pushActions
        if (missing.isNotEmpty()) throw PatchException("Translate's FCM client no longer uses $missing; push not routed to microG-RE")
    }
}
