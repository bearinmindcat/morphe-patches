package org.ungoogled.patches.gmail

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.AvailabilityResolver
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.InstallerType
import app.morphe.patcher.patch.PatchAvailability
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatch
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION
import org.ungoogled.patches.shared.MicrogRe
import org.ungoogled.patches.shared.keepIconAndNameOption
import org.ungoogled.patches.shared.keepsIconAndName
import org.ungoogled.patches.shared.microgBadge
import org.ungoogled.patches.shared.microgPackageName
import org.ungoogled.patches.shared.microgPackageNameOption
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.util.logging.Logger

private const val STOCK_PACKAGE = "com.google.android.gm"
/** microG Gmail's own package, so it installs beside stock Gmail (usually built into the phone). */
private const val MICROG_GMAIL_DEFAULT = "org.ungoogled.android.gm.microg"
/** The package of this run: MICROG_GMAIL_DEFAULT unless the patch option names another (issue #244). */
private var microgGmail = MICROG_GMAIL_DEFAULT
/** Gmail's signing certificate (SHA-1, the legacy signer, the same as Maps'), which microG reports to Google for this app. */
private const val STOCK_CERT_SHA1 = "38918a453d07199354f8b19af05ec6562ced5788"
private const val APP_NAME = "microG Gmail"
private const val STOCK_LABEL = "@string/ag_app_name"
private const val NEW_LABEL = "@string/ungoogled_app_name"
private const val ICON = "ungoogled_microg_icon"

/**
 * Gmail's own names that must move with the package, or the two Gmails collide (Android refuses a second app
 * with the same provider authority or permission) or share accounts they cannot open: every provider
 * authority, every permission Gmail declares, and the account types of its Exchange, IMAP and POP3 accounts,
 * whose authenticators belong to whichever Gmail was installed first. Measured against this Gmail version; the
 * manifest half checks the manifest still holds exactly these.
 */
private val AUTHORITIES = listOf(
    "com.google.android.gmail.provider", "com.google.android.gm.email.provider", "com.google.android.gm.tasks.provider",
    "com.google.android.gm.email.notifier", "com.google.android.gmail.conversation.provider", "gmail-ls", "com.google.android.gm",
    "com.google.android.gm.combinedaccounts", "com.google.android.gm.hub.features", "com.google.android.gm.email.uinotifications",
    "com.android.gmail.uiinternal", "com.android.gmail.ui", "com.google.android.gm.fileprovider", "com.google.android.gm2.accountcache",
    "com.google.android.gm.provider.eml.attachment", "com.google.android.gmail.attachmentprovider",
    "com.google.android.gm.email.attachmentprovider", "com.google.android.gm.exchange.bundled.directory.provider",
    "com.google.android.gm.sapi", "com.google.android.gm.composeimagefileprovider", "com.google.android.gm.generativeaiimagefileprovider",
    "com.google.android.gm.androidx-startup",
    "com.google.android.libraries.hub.media.viewer.data.storage.filesystem.fileprovider.com.google.android.gm",
    "com.google.android.gm.tracing", "com.google.android.gm.chime_sdk_file_provider", "com.google.android.gm.lifecycle-process",
)
private val PERMISSIONS = listOf(
    "com.google.android.gm.email.permission.READ_ATTACHMENT", "com.google.android.gm.email.permission.ACCESS_PROVIDER",
    "com.google.android.gm.email.permission.UPDATE_AUTH_NOTIFICATION", "com.google.android.gm.email.permission.GET_WIDGET_UPDATE",
    "com.google.android.gm.permission.READ_GMAIL", "com.google.android.gm.permission.WRITE_GMAIL",
    "com.google.android.gm.permission.AUTO_SEND", "com.google.android.gm.permission.READ_CONTENT_PROVIDER",
    "com.google.android.gm.permission.BROADCAST_INTERNAL", "com.google.android.gm.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
    "com.google.android.gm.permission.READ_HUB_FEATURE_STATUS",
)
/** The account types of Gmail's Exchange, IMAP and POP3 accounts. */
private val ACCOUNT_TYPES = listOf("com.google.android.gm.exchange", "com.google.android.gm.legacyimap", "com.google.android.gm.pop3")

/** A name of Gmail's own, moved under microG Gmail's package. */
private fun moved(name: String): String = when {
    name == STOCK_PACKAGE -> microgGmail
    name.startsWith("$STOCK_PACKAGE.") -> microgGmail + name.substring(STOCK_PACKAGE.length)
    name.endsWith(".$STOCK_PACKAGE") -> name.removeSuffix(STOCK_PACKAGE) + microgGmail
    name.startsWith("com.google.android.") -> "$microgGmail." + name.removePrefix("com.google.android.")
    name.startsWith("com.android.") -> "$microgGmail." + name.removePrefix("com.")
    else -> "$microgGmail.$name"
}

/** Every name of Gmail's own the patch moves, old to new. */
private var ownNamesFor: String? = null
private var ownNamesCache: Map<String, String> = emptyMap()
private val OWN_NAMES: Map<String, String>
    get() {
        if (ownNamesFor != microgGmail) { ownNamesCache = (AUTHORITIES + PERMISSIONS + ACCOUNT_TYPES).associateWith(::moved); ownNamesFor = microgGmail }
        return ownNamesCache
    }

/** microG Gmail's name for one of Gmail's own names, or a content URI with one of its authorities; null if neither. */
private fun ownName(value: String): String? {
    OWN_NAMES[value]?.let { return it }
    if (value.startsWith("content://")) {
        val rest = value.removePrefix("content://")
        val authority = rest.substringBefore('/')
        if (authority in AUTHORITIES) return "content://" + moved(authority) + rest.substring(authority.length)
    }
    return null
}

/** microG-RE's name for a Play services name in Gmail's code, its push actions included; null if it is none. */
private fun playServicesName(value: String): String? = MicrogRe.route(value) ?: MicrogRe.PUSH_ACTION_ROUTES[value]

/** microG Gmail's name for a whole string in Gmail's code: Play services' (microG-RE's) or Gmail's own; null if neither. */
private fun rename(value: String): String? = playServicesName(value) ?: ownName(value)

/** The push actions Gmail's FCM client uses: without microG-RE's names it gets no token and no new-mail pushes. */
private val PUSH_ACTIONS_USED = listOf(
    "com.google.android.c2dm.intent.REGISTER", "com.google.android.c2dm.intent.REGISTRATION",
    "com.google.android.c2dm.intent.RECEIVE", "com.google.iid.TOKEN_REQUEST",
)

private fun Document.elements(tag: String): List<Element> =
    getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

/**
 * Resource names whose real value is a single control character (issue #357). The resource decoder's own XML
 * sanitizer strips such bytes -- invalid in plain XML -- from every strings.xml *before* any resourcePatch ever
 * sees the file, so the value is already gone by the time this patch opens it; the correct character is supplied
 * here instead of being read back. Written out as the Android string-resource escape (\uXXXX, plain ASCII text,
 * valid XML), which the resource encoder turns back into the exact same character when it recompiles the file --
 * the same convention `aapt2`/apktool use. Add an entry here for any other string found to have the same problem.
 */
private val CONTROL_CHARACTER_STRINGS = mapOf(
    // Delete's keyboard-shortcut char; an empty value crashed MenuInflater.readItem's charAt(0) on every menu.
    "trigger_delete_char" to '\b',
)

private fun androidUnicodeEscape(ch: Char): String = "\\u%04x".format(ch.code)

private val gmailMicrogResourcesPatch: ResourcePatch = resourcePatch(
    description = "Moves Gmail's package, providers, permissions and account types under microG Gmail's own, points its " +
        "Play services permissions at microG and tells microG which app to vouch for.",
) {
    execute {
        // Option of gmailMicrogSupportPatch: the launcher icon and name stay Gmail's own (issue #205).
        val keep = keepsIconAndName(gmailMicrogSupportPatch)
        // Gmail's own package too, for phones without Gmail (issue #249): it then simply is Gmail, signing in through microG-RE.
        microgGmail = microgPackageName(gmailMicrogSupportPatch, MICROG_GMAIL_DEFAULT, STOCK_PACKAGE, stockAllowed = true)
        val counts = linkedMapOf<String, Int>()
        fun count(what: String) { counts[what] = (counts[what] ?: 0) + 1 }

        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            if (root.getAttribute("package") != STOCK_PACKAGE) throw PatchException("not Gmail's manifest")
            root.setAttribute("package", microgGmail)

            // Gmail's own permissions: their declarations, the ones it holds, and the components they guard.
            val declared = manifest.elements("permission").map { it.getAttribute("android:name") }.toSet()
            if (declared != PERMISSIONS.toSet()) throw PatchException("Gmail's own permissions changed: ${declared - PERMISSIONS.toSet()} / ${PERMISSIONS.toSet() - declared}")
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
                // A task affinity naming Gmail's package would put microG Gmail's screens into stock Gmail's tasks.
                val affinity = element.getAttribute("android:taskAffinity")
                if (affinity == STOCK_PACKAGE || affinity.startsWith("$STOCK_PACKAGE.")) {
                    element.setAttribute("android:taskAffinity", moved(affinity))
                    count("task affinity")
                }
            }

            // Push messages: microG-RE delivers them only with its own RECEIVE action, under either vendor.
            for (action in manifest.elements("action")) {
                val targets = MicrogRe.vendorTargets(action.getAttribute("android:name"), MicrogRe::pushActionRoutes)
                if (targets.isEmpty()) continue
                MicrogRe.fanOutAttribute(action, "android:name", targets)
                count("push action")
            }

            // Every provider of Gmail's own: authorities are unique on a phone.
            val application = manifest.elements("application").single()
            val authorities = mutableListOf<String>()
            for (provider in manifest.elements("provider").filter { it.parentNode == application }) {
                val list = provider.getAttribute("android:authorities").split(';')
                authorities += list
                provider.setAttribute("android:authorities", list.joinToString(";") { moved(it) })
            }
            if (authorities.toSet() != AUTHORITIES.toSet()) {
                throw PatchException("Gmail's providers changed: ${authorities.toSet() - AUTHORITIES.toSet()} / ${AUTHORITIES.toSet() - authorities.toSet()}")
            }

            // Android 11+ package visibility, and whom microG vouches for: every vendor microG-RE has
            // shipped under, so whichever is installed finds the keys it reads under its own
            // basePackageName (issue #324).
            val queries = manifest.elements("queries").firstOrNull { it.parentNode == root }
                ?: manifest.createElement("queries").also { root.insertBefore(it, root.firstChild) }
            MicrogRe.addVendorManifestEntries(manifest, queries, application, STOCK_PACKAGE, STOCK_CERT_SHA1)

            // The launcher and app-switcher name and icon.
            for (element in manifest.elements("*")) {
                // NEW_LABEL already: Change app name ran first and keeps its own name.
                if (!keep && element.getAttribute("android:label") in setOf(STOCK_LABEL, NEW_LABEL)) {
                    element.setAttribute("android:label", NEW_LABEL)
                    count("label")
                }
                if (keep) continue
                for (attribute in listOf("android:icon", "android:roundIcon")) {
                    if (element.getAttribute(attribute) in setOf("@mipmap/ic_launcher", "@mipmap/ic_launcher_round")) {
                        element.setAttribute(attribute, "@mipmap/$ICON")
                        count("icon")
                    }
                }
            }
        }

        // The string resources naming Gmail's own account types, authorities and account-list URIs (the account
        // list is read from content://<authority>/... strings, so a stock-named one opens stock Gmail's provider and
        // is refused), and the app name.
        document("res/values/strings.xml").use { strings ->
            val byName = strings.elements("string").associateBy { it.getAttribute("name") }
            for (string in strings.elements("string")) {
                val to = ownName(string.textContent) ?: continue
                string.textContent = to
                count("own name in strings")
            }
            // Restore any control character the resource decoder's sanitizer dropped (issue #357). Best-effort:
            // a future Gmail version may not declare one of these names at all, which is not itself a problem.
            for ((name, ch) in CONTROL_CHARACTER_STRINGS) {
                val element = byName[name] ?: continue
                val escaped = androidUnicodeEscape(ch)
                if (element.textContent != escaped) {
                    element.textContent = escaped
                    count("control character")
                }
            }
            if (!keep && strings.elements("string").none { it.getAttribute("name") == NEW_LABEL.removePrefix("@string/") }) {
                strings.documentElement.appendChild(strings.createElement("string").apply {
                    setAttribute("name", NEW_LABEL.removePrefix("@string/"))
                    textContent = APP_NAME
                })
            }
        }

        // Sync adapters for Google accounts (microG's account type) and the launcher shortcuts' target package.
        decode("res/xml", "res/xml-*")
        val res = this["res"]
        for (dir in res.listFiles()!!.filter { it.isDirectory && (it.name == "xml" || it.name.startsWith("xml-")) }) {
            for (file in dir.listFiles()!!.filter { it.name.endsWith(".xml") }) {
                val text = file.readText()
                if ("\"com.google\"" !in text && "\"$STOCK_PACKAGE\"" !in text) continue
                document("res/${dir.name}/${file.name}").use { xml ->
                    for (element in xml.elements("*")) {
                        if (element.tagName == "sync-adapter" && element.getAttribute("android:accountType") == "com.google") {
                            // A single-valued attribute: the preferred vendor only (issue #324) -- Android
                            // sync needs the whole adapter duplicated to cover both, not just this name.
                            element.setAttribute("android:accountType", MicrogRe.VENDORS.first())
                            count("Google sync adapter")
                        }
                        if (element.getAttribute("android:targetPackage") == STOCK_PACKAGE) {
                            element.setAttribute("android:targetPackage", microgGmail)
                            count("shortcut package")
                        }
                    }
                }
            }
        }

        if (!keep) {
            // microG Gmail's icon: Gmail's own, with microG's C as a badge.
            File(res, "drawable").mkdirs()
            File(res, "drawable/ungoogled_microg_badge.xml").writeText(microgBadge())
            File(res, "drawable/ungoogled_microg_foreground.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <layer-list xmlns:android="http://schemas.android.com/apk/res/android">
                    <item android:drawable="@mipmap/adaptiveproduct_gmail_2026_foreground_color_108" />
                    <item android:drawable="@drawable/ungoogled_microg_badge" />
                </layer-list>
                """.trimIndent() + "\n",
            )
            // 2026.12.07 dropped the per-year background mipmap for a plain, unversioned color resource; prefer
            // the still-present year-named one (every other version has it) and fall back to the new one.
            val background = when {
                hasResourceId(ResourceType.MIPMAP, "adaptiveproduct_gmail_2026_background_color_108") ->
                    "@mipmap/adaptiveproduct_gmail_2026_background_color_108"
                hasResourceId(ResourceType.COLOR, "ic_launcher_adaptive_background") -> "@color/ic_launcher_adaptive_background"
                else -> throw PatchException("Gmail's launcher icon background color resource not found")
            }
            File(res, "mipmap-anydpi").mkdirs()
            File(res, "mipmap-anydpi/$ICON.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="$background" />
                    <foreground android:drawable="@drawable/ungoogled_microg_foreground" />
                    <monochrome android:drawable="@drawable/ic_launcher_monochrome_release" />
                </adaptive-icon>
                """.trimIndent() + "\n",
            )
        }

        // Measured against this Gmail version.
        val expected = mapOf(
            // 3 account types (+1 Exchange package string of the same name), 3 sync authorities, 2 account-list URIs.
            "own permission" to 11, "Play services permission" to 4, "own name in strings" to 9,
            "Google sync adapter" to 1, "shortcut package" to 1, "label" to 1, "icon" to 2, "push action" to 1,
        )
        val checked = if (keep) expected - setOf("label", "icon") else expected
        val short = checked.filter { (k, v) -> (counts[k] ?: 0) < v }
        if (short.isNotEmpty()) throw PatchException("microG Gmail found less than expected: " + short.keys.joinToString { "$it ${counts[it] ?: 0}/${checked[it]}" })
    }
}

/** Gmail's Application base class logs its start under this name (attachBaseContext, onCreate). */
private const val APPLICATION_TRACE = "HubTikTokApplication"
/** Gmail's notification client (GNP / Chime): its registration token getter throws this. */
private const val GNP_TOKEN_GETTER = "Project ID must not be null when trying to get registration token"
private const val GET_PACKAGE_NAME = "Landroid/content/Context;->getPackageName()Ljava/lang/String;"

/** Gmail's helper that connects its Play services clients and shows Play services' error dialog when one fails. */
private const val PLAY_SERVICES_HELPER = "com/google/android/apps/gmail/libraries/gmscore/AbstractPlayServicesHelper"
private const val CONNECTION_RESULT = "Lcom/google/android/gms/common/ConnectionResult;"
/** ConnectionResult.API_UNAVAILABLE: microG-RE has no such service (first-party People API, for one). */
private const val API_UNAVAILABLE = 16
/**
 * The connection-failure handler's own log message: 2026.11.02 logged a Flogger call site that embedded the
 * literal method name "onConnectionFailed"; 2026.12.07's Flogger calls use a numeric log-site id instead, so the
 * method name is gone from the bytecode -- this format string (unrelated to that change) is in both.
 */
private const val CONNECTION_FAILURE_LOG = "%s Client connection failure: %s"

/** Play services' own checks in Gmail: is this package signed by Google, and is Play services there. */
private const val SIGNATURE_HISTORY = "Unable to obtain package certificate history."
private const val GMS_VERSION_KEY = "com.google.android.gms.version"
/** The manifest's app component factory: it makes Gmail's Application and every screen. */
private const val COMPONENT_FACTORY = "Landroidx/core/app/CoreComponentFactory;"

@Suppress("unused")
val gmailMicrogSupportPatch: BytecodePatch = bytecodePatch(
    name = "Add microG-RE support",
    description = "Builds microG Gmail, a separate app next to the built-in Gmail that signs in through microG-RE. Not for root installs.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GMAIL)
    keepIconAndNameOption("Gmail")
    microgPackageNameOption("Gmail", MICROG_GMAIL_DEFAULT, STOCK_PACKAGE)
    // Google accounts get new mail by push; without it Gmail only synced when opened (issue #216).
    val syncMinutes = intOption(
        key = "syncMinutes",
        default = 15,
        title = "Background sync (minutes)",
        description = "Extra mail check besides push (push needs MicroG-RE 7.4.0+). 0 = off.",
        required = true,
    ) { it != null && it >= 0 }
    category("microG-RE")
    // A mount install keeps stock Gmail's manifest, so microG never learns whom to vouch for. On any other
    // install the default (stock-package) build is root/mount-only (issue #249: it crashes once an account is
    // added, GMS or not) -- on by default so Simple mode produces something installable, including beside a
    // phone's built-in Gmail (issue #258), which a same-package re-signed APK can never replace or sit next to.
    availability(AvailabilityResolver { installer, _ ->
        if (installer == InstallerType.MOUNT) PatchAvailability.UNAVAILABLE else PatchAvailability.ENABLED
    })
    // Google's "isn't Play Protect certified" verdict shut microG Gmail down (issue #70).
    dependsOn(gmailMicrogResourcesPatch, gmailPlayProtectScreenCorePatch)
    extendWith(GMAIL_EXTENSION)

    execute {
        // Play services' client library in Gmail checks that Play services is installed and signed by Google
        // before it binds; microG is neither, so both checks report success, as in microG Maps.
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

        // Rewriting strings.xml round-trips every string through XML, which cannot hold a backspace: the Delete
        // menu item's keyboard shortcut came back empty, and the menu inflater's charAt(0) crashed every
        // conversation. Its two shortcut reads now treat an empty string as no shortcut. The resources patch
        // above now restores the real character (issue #357's root cause), so this is belt-and-braces: keep it
        // for any shortcut string it doesn't cover, and for an input where the count genuinely isn't 2 (an
        // unreproduced report had the rewrite itself crash the patch here) just warn and move on instead of
        // failing the whole patch -- a menu inflater whose charAt calls we didn't find is no worse off than stock.
        var shortcuts = 0
        val inflaters = mutableListOf<String>()
        classDefForEach { c -> if (c.superclass == "Landroid/view/MenuInflater;") inflaters += c.type }
        for (type in inflaters) {
            for (m in mutableClassDefBy(type).methods) {
                val instructions = m.implementation?.instructions?.toList() ?: continue
                for ((index, insn) in instructions.withIndex()) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (insn.opcode != Opcode.INVOKE_VIRTUAL || ref.definingClass != "Ljava/lang/String;" || ref.name != "charAt") continue
                    val call = insn as Instruction35c
                    m.replaceInstruction(index, "invoke-static { v${call.registerC}, v${call.registerD} }, Lorg/ungoogled/gmail/Safe;->charAt(Ljava/lang/String;I)C")
                    shortcuts++
                }
            }
        }
        if (shortcuts != 2) {
            Logger.getLogger("Gmail").warning("menu inflater: expected 2 shortcut keys, found $shortcuts; continuing anyway")
        }

        // A Play services API microG-RE does not have (Gmail's account list asks for the first-party People API)
        // fails its connection with API_UNAVAILABLE, and Gmail answered that with "having trouble with Google Play
        // services" on every screen. Gmail already lets network and internal errors pass quietly; this one too.
        val helper = classesLogging(PLAY_SERVICES_HELPER).singleOrNull() ?: throw PatchException("Play services helper not found")
        val failed = helper.methods.singleOrNull { m ->
            m.returnType == "V" && m.parameterTypes.map(CharSequence::toString) == listOf(CONNECTION_RESULT) &&
                m.implementation?.instructions?.any { it.stringOrNull() == CONNECTION_FAILURE_LOG } == true
        } ?: throw PatchException("Play services helper no longer has one onConnectionFailed handler")
        mutableClassDefBy(helper.type).methods.single { it.name == failed.name && it.parameterTypes.size == 1 && it.returnType == "V" }.apply {
            val code = implementation!!.instructions.firstNotNullOfOrNull { insn ->
                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf {
                    insn.opcode == Opcode.IGET && it.definingClass == CONNECTION_RESULT && it.type == "I"
                }
            } ?: throw PatchException("connection-failure handler no longer reads the error code")
            if (implementation!!.registerCount < 4) throw PatchException("connection-failure handler has no free registers")
            addInstructionsWithLabels(
                0,
                """
                    iget v0, p1, $CONNECTION_RESULT->${code.name}:I
                    const/16 v1, $API_UNAVAILABLE
                    if-ne v0, v1, :report
                    return-void
                """,
                ExternalLabel("report", implementation!!.instructions.first()),
            )
        }

        // Without microG-RE, microG Gmail crashed at every start once any account existed (issue #187): Gmail asks
        // Play services for the id of every account, Exchange/IMAP/POP3 ones too. While microG-RE is missing, every
        // screen opens as one that says so (NeedsMicrog in the extension), through the manifest's component factory.
        val factory = mutableClassDefBy(COMPONENT_FACTORY)
        factory.methods.singleOrNull { it.name == "instantiateApplication" && it.returnType == "Landroid/app/Application;" }?.apply {
            val returns = implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }
            val ret = returns.singleOrNull() ?: throw PatchException("app component factory: expected one return, found ${returns.size}")
            val register = (ret.value as OneRegisterInstruction).registerA
            // (ClassLoader, String) -> Application: the parameters are dead at the return, p1 holds the interval.
            if (register == 1 || parameterTypes.size != 2) throw PatchException("app component factory changed shape")
            addInstructions(
                ret.index,
                """
                    invoke-static { v$register }, Lorg/ungoogled/gmail/NeedsMicrog;->app(Landroid/app/Application;)V
                    const p1, ${syncMinutes.value!!.coerceAtLeast(0)}
                    invoke-static { v$register, p1 }, Lorg/ungoogled/gmail/BackgroundSync;->start(Landroid/app/Application;I)V
                """,
            )
        } ?: throw PatchException("app component factory ($COMPONENT_FACTORY) no longer makes the Application")
        factory.methods.singleOrNull {
            it.name == "instantiateActivity" && it.parameterTypes.map(CharSequence::toString) ==
                listOf("Ljava/lang/ClassLoader;", "Ljava/lang/String;", "Landroid/content/Intent;")
        }?.addInstructions(
            0,
            """
                invoke-static { p2 }, Lorg/ungoogled/gmail/NeedsMicrog;->activity(Ljava/lang/String;)Ljava/lang/String;
                move-result-object p2
            """,
        ) ?: throw PatchException("app component factory ($COMPONENT_FACTORY) no longer makes the screens")

        // Push (issue #216): MicroG-RE 7.4.0 registers microG Gmail for push as Gmail and routes Gmail's pushes back
        // through an alias recorded at that registration. Gmail registers again once whenever MicroG-RE changed (a
        // token from an older one has no alias), before Firebase reads its token store...
        val application = methodsUsing(setOf(APPLICATION_TRACE))[APPLICATION_TRACE].orEmpty().singleOrNull {
            it.method.name == "attachBaseContext" && it.method.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;")
        } ?: throw PatchException("Gmail's Application no longer logs its attachBaseContext")
        mutable(application).addInstructions(0, "invoke-static { p1 }, Lorg/ungoogled/gmail/Push;->prepare(Landroid/content/Context;)V")

        // ...and the push target Gmail registers with Google names Gmail, the app the token now belongs to, not
        // microG Gmail's package. The target's package comes from Context.getPackageName() straight into its setter,
        // in the two methods that build a target (they also read the registration token).
        val tokenGetter = methodsUsing(setOf(GNP_TOKEN_GETTER)).single(GNP_TOKEN_GETTER, "GNP registration token")
        val tokenStore = tokenGetter.classDef.interfaces.singleOrNull()
            ?: throw PatchException("GNP token store no longer implements one interface")
        fun Instruction.isTokenCall() = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
            it.definingClass == tokenStore && it.name == tokenGetter.method.name && it.parameterTypes.isEmpty() &&
                it.returnType == "Ljava/lang/String;"
        } == true
        val builders = mutableListOf<String>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            if (c.methods.any { m -> m.implementation?.instructions?.any { it.isTokenCall() } == true }) builders += c.type
        }
        var targets = 0
        for (type in builders) {
            for (m in mutableClassDefBy(type).methods) {
                val code = m.implementation?.instructions?.toList() ?: continue
                if (code.none { it.isTokenCall() }) continue
                val sites = code.indices.filter { i ->
                    val ref = (code[i] as? ReferenceInstruction)?.reference as? MethodReference ?: return@filter false
                    if (code[i].opcode != Opcode.INVOKE_VIRTUAL || "${ref.definingClass}->${ref.name}(${ref.parameterTypes.joinToString("")})${ref.returnType}" != GET_PACKAGE_NAME) return@filter false
                    val result = code.getOrNull(i + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction ?: return@filter false
                    // Into a static (String, builder) setter within a few instructions (after a null check).
                    code.subList(i + 2, minOf(code.size, i + 5)).any { next ->
                        val setter = (next as? ReferenceInstruction)?.reference as? MethodReference
                        next.opcode == Opcode.INVOKE_STATIC && setter != null && setter.returnType == "V" &&
                            setter.parameterTypes.size == 2 && setter.parameterTypes[0] == "Ljava/lang/String;" &&
                            (next as Instruction35c).registerC == result.registerA
                    }
                }
                for (i in sites.sortedDescending()) {
                    val register = (code[i + 1] as OneRegisterInstruction).registerA
                    if (register > 15) throw PatchException("GNP target builder uses a high register")
                    m.addInstructions(
                        i + 2,
                        """
                            invoke-static { v$register }, Lorg/ungoogled/gmail/Push;->targetPackage(Ljava/lang/String;)Ljava/lang/String;
                            move-result-object v$register
                        """,
                    )
                    targets++
                }
            }
        }
        // Measured on this Gmail version: the registration target and the per-device target.
        if (targets != 2) throw PatchException("expected 2 GNP push targets naming Gmail's package, found $targets")
    }

    // Every Play services name and every name of Gmail's own in Gmail's code: in finalize, after every other
    // patch has run, so code they add is covered too. Not in the extension.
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
                // runtime, issue #324), shifting every later index in the live method; a Gmail-own name is
                // still replaced in place, which does not shift anything. Earlier indices are unaffected
                // until their own turn either way.
                for (index in instructions.indices.reversed()) {
                    val insn = instructions[index]
                    val value = insn.stringOrNull() ?: continue
                    rename(value) ?: continue
                    val register = (insn as OneRegisterInstruction).registerA
                    if (playServicesName(value) != null) {
                        method.addInstructions(
                            index + 1,
                            """
                                invoke-static/range { v$register .. v$register }, Lorg/ungoogled/gmail/MicrogVendor;->playServicesName(Ljava/lang/String;)Ljava/lang/String;
                                move-result-object v$register
                            """,
                        )
                        rewritten["Play services"] = (rewritten["Play services"] ?: 0) + 1
                        if (value in MicrogRe.PUSH_ACTION_ROUTES) pushActions += value
                    } else {
                        val to = ownName(value) ?: continue
                        val opcode = if (insn.opcode == Opcode.CONST_STRING) "const-string" else "const-string/jumbo"
                        method.replaceInstruction(index, "$opcode v$register, \"$to\"")
                        rewritten["Gmail"] = (rewritten["Gmail"] ?: 0) + 1
                    }
                }
            }
        }
        // Measured on this Gmail version.
        if ((rewritten["Play services"] ?: 0) < 100 || (rewritten["Gmail"] ?: 0) < 20) {
            throw PatchException("rewrote only $rewritten names; Gmail changed shape")
        }
        val missing = PUSH_ACTIONS_USED - pushActions
        if (missing.isNotEmpty()) throw PatchException("Gmail's FCM client no longer uses $missing; new-mail push not routed to microG-RE")
    }
}
