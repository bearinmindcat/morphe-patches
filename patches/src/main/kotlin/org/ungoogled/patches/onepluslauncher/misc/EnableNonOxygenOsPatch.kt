package org.ungoogled.patches.onepluslauncher.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.coloros.exportDynamicReceivers
import org.ungoogled.patches.coloros.privateFrameworkClassesPatch
import org.ungoogled.patches.coloros.treatRefusedComponentsAsMissing
import org.ungoogled.patches.coloroslauncher.misc.redirectHiddenMembers
import org.ungoogled.patches.onepluslauncher.HIDDEN_CONSTRUCTORS
import org.ungoogled.patches.onepluslauncher.HIDDEN_CONSTRUCTORS_16_17
import org.ungoogled.patches.onepluslauncher.HIDDEN_CONSTRUCTORS_CANARY
import org.ungoogled.patches.onepluslauncher.HIDDEN_MEMBERS
import org.ungoogled.patches.onepluslauncher.HIDDEN_MEMBERS_16_17
import org.ungoogled.patches.onepluslauncher.HIDDEN_MEMBERS_CANARY
import org.ungoogled.patches.onepluslauncher.OnePlusLauncherConstants.COMPATIBILITY_ONEPLUS_LAUNCHER
import org.ungoogled.patches.samsung.redirectCalls
import org.ungoogled.patches.shared.enablePageSizeCompat
import org.ungoogled.patches.shared.supportedVersionCheck

internal const val ONEPLUS_LAUNCHER_EXTENSION = "extensions/onepluslauncher.mpe"

private const val EXT = "Lorg/ungoogled/onepluslauncher"
private const val RUNTIME = "$EXT/ColorOS;"

private val log = java.util.logging.Logger.getLogger("OnePlusLauncher")

private const val BINDER = "Landroid/os/Binder;"
private const val OBJECT = "Ljava/lang/Object;"

/**
 * Android classes the launcher extends whose constructor an installed app may not call: the public class each subclass
 * is rebased onto, and the interfaces it keeps.
 */
private val REBASES = mapOf(
    "Landroid/app/ITaskStackListener\$Stub;" to (BINDER to listOf("Landroid/app/ITaskStackListener;")),
    "Landroid/view/ISystemGestureExclusionListener\$Stub;" to (BINDER to listOf("Landroid/view/ISystemGestureExclusionListener;")),
    "Landroid/app/AppOpsManager\$OnOpChangedInternalListener;" to (OBJECT to listOf("Landroid/app/AppOpsManager\$OnOpChangedListener;")),
    "Landroid/view/InputEventSender;" to (OBJECT to emptyList()),
)

private val SETTINGS_SHAPES = listOf(
    "getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;" to "GetString",
    "getInt(Landroid/content/ContentResolver;Ljava/lang/String;I)I" to "GetInt",
    "getInt(Landroid/content/ContentResolver;Ljava/lang/String;)I" to "GetInt",
    "getLong(Landroid/content/ContentResolver;Ljava/lang/String;J)J" to "GetLong",
    "getLong(Landroid/content/ContentResolver;Ljava/lang/String;)J" to "GetLong",
    "getFloat(Landroid/content/ContentResolver;Ljava/lang/String;F)F" to "GetFloat",
    "getFloat(Landroid/content/ContentResolver;Ljava/lang/String;)F" to "GetFloat",
    "putString(Landroid/content/ContentResolver;Ljava/lang/String;Ljava/lang/String;)Z" to "PutString",
    "putInt(Landroid/content/ContentResolver;Ljava/lang/String;I)Z" to "PutInt",
    "putLong(Landroid/content/ContentResolver;Ljava/lang/String;J)Z" to "PutLong",
    "putFloat(Landroid/content/ContentResolver;Ljava/lang/String;F)Z" to "PutFloat",
    "getIntForUser(Landroid/content/ContentResolver;Ljava/lang/String;II)I" to "GetIntForUser",
    "getStringForUser(Landroid/content/ContentResolver;Ljava/lang/String;I)Ljava/lang/String;" to "GetStringForUser",
    "putIntForUser(Landroid/content/ContentResolver;Ljava/lang/String;II)Z" to "PutIntForUser",
    "putStringForUser(Landroid/content/ContentResolver;Ljava/lang/String;Ljava/lang/String;I)Z" to "PutStringForUser",
)

/** Every settings call goes through LocalSettings, which keeps a refused write in the app's own preferences. */
private val SETTINGS_CALLS: Map<String, String> = buildMap {
    for (table in listOf("Global", "Secure", "System")) {
        for ((shape, suffix) in SETTINGS_SHAPES) {
            if (table == "Global" && suffix.endsWith("ForUser")) continue
            put(
                "Landroid/provider/Settings\$$table;->$shape",
                "$EXT/LocalSettings;->${table.lowercase()}$suffix${shape.substring(shape.indexOf('('))}",
            )
        }
    }
}

/**
 * System service calls that need a permission only the system holds; Members answers the SecurityException with
 * "absent". getCurrentUser (INTERACT_ACROSS_USERS) stopped the launcher whenever an app was installed or updated.
 */
private val REFUSED_CALLS = setOf(
    "Landroid/app/IActivityManager;->getCurrentUser()Landroid/content/pm/UserInfo;",
    "Landroid/app/ActivityManager;->getCurrentUser()I",
)

/**
 * The launcher refuses to start anywhere but a OnePlus phone (the "com.oneplus.software.oos" system feature or
 * OxygenOS 11.3): it shows "not compatible", skips its set-up and then crashes. Here it starts on any phone.
 */
private val deviceCheckPatch = bytecodePatch(
    description = "Lets the launcher start on phones that are not OnePlus.",
) {
    execute {
        val check = mutableClassDefBy("Lnet/oneplus/launcher/util/DeviceCompatible;").methods.firstOrNull {
            it.name == "getCompatible" && it.returnType == "Z"
        } ?: throw PatchException("DeviceCompatible.getCompatible not found")
        check.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
    }
}

/** The launcher's own entry points into Firebase Crashlytics / Analytics. */
private val QUIET_METHODS = listOf(
    "Lnet/oneplus/launcher/LauncherApplication;" to "setCrashlyticsEnabled",
    "Lnet/oneplus/launcher/LauncherApplication;" to "setGaAnalyticsEnable",
    "Lnet/oneplus/launcher/LauncherApplication;" to "logGAEvent",
    "Lnet/oneplus/launcher/util/FirebaseUtils;" to "log",
)

/**
 * Off OxygenOS nobody agreed to OnePlus's network access, yet the launcher's Firebase start-up (Crashlytics, Analytics,
 * Firebase Installations) went online at every start even with collection off. Firebase is no longer started, the
 * launcher's calls into it do nothing, and the weather card no longer sends the phone's location to OnePlus's server.
 */
private val telemetryPatch = bytecodePatch(
    description = "Keeps the launcher offline: no Firebase, no weather card requests.",
) {
    dependsOn(
        resourcePatch {
            execute {
                document("AndroidManifest.xml").use { manifest ->
                    val drop = setOf(
                        "com.google.firebase.provider.FirebaseInitProvider",
                        "com.google.firebase.components.ComponentDiscoveryService",
                        "com.google.android.gms.measurement.AppMeasurementReceiver",
                        "com.google.android.gms.measurement.AppMeasurementService",
                        "com.google.android.gms.measurement.AppMeasurementJobService",
                        "com.google.android.gms.analytics.AnalyticsReceiver",
                        "com.google.android.gms.analytics.AnalyticsService",
                        "com.google.android.gms.analytics.AnalyticsJobService",
                    )
                    val application = manifest.getElementsByTagName("application").item(0)
                    var removed = 0
                    for (tag in listOf("provider", "service", "receiver")) {
                        val nodes = manifest.getElementsByTagName(tag)
                        for (i in nodes.length - 1 downTo 0) {
                            val node = nodes.item(i) as org.w3c.dom.Element
                            if (node.getAttribute("android:name") in drop) {
                                application.removeChild(node)
                                removed++
                            }
                        }
                    }
                    if (removed != drop.size) throw PatchException("removed $removed of ${drop.size} Firebase/GA components")
                }
            }
        },
    )

    execute {
        for ((type, name) in QUIET_METHODS) {
            val methods = mutableClassDefBy(type).methods.filter { it.name == name && it.returnType == "V" }
            if (methods.isEmpty()) throw PatchException("$type.$name not found")
            methods.forEach { it.addInstructions(0, "return-void") }
        }
        val weather = mutableClassDefBy("Lnet/oneplus/launcher/quickpage/weatherassistant/WeatherUpdateService;").methods
            .firstOrNull { it.name == "onStartJob" && it.returnType == "Z" }
            ?: throw PatchException("WeatherUpdateService.onStartJob not found")
        weather.addInstructions(
            0,
            """
                const/4 v0, 0x0
                return v0
            """,
        )
    }
}

/**
 * OnePlus Launcher is a system app built against the full Android framework: an installed app may not link to its
 * hidden parts. Each hidden member it uses goes through Members (used where Android allows it, "absent" elsewhere),
 * each `new` of a class an app may not construct through Members.construct, and subclasses of such classes are
 * rebased. The OPLUS SDK stubs it carries answer "absent" instead of throwing. Its broadcast receivers registered at run time get the export flag Android 14+ demands, and its settings
 * (first-boot state, its own options) are kept locally where Android refuses the write.
 */
/** The bundled SQLite libraries are 4 KB aligned: page size compatibility mode on 16 KB phones (see enablePageSizeCompat). */
private val pageSizePatch = resourcePatch {
    execute { enablePageSizeCompat() }
}

private val hiddenApisPatch = bytecodePatch(
    description = "Answers Android's hidden parts where an installed app may not use them.",
) {
    extendWith(ONEPLUS_LAUNCHER_EXTENSION)

    execute {
        // The OPLUS SDK compile-time stubs the APK carries (846 classes) answer "absent" instead of throwing.
        val stubs = neutralizeStubs()
        log.info("stub methods: $stubs")
        // Measured against 5.2.66: 7,320 stub methods.
        if (stubs < 1000) throw PatchException("only $stubs stub methods found")
        // Settings first: some of its calls are hidden per-user ones, which LocalSettings answers for the app's user.
        val settings = redirectCalls(SETTINGS_CALLS)
        log.info("settings calls: $settings")
        // Measured against 5.2.66: 113 settings calls.
        if (settings < 50) throw PatchException("only $settings settings calls found")
        val (calls, fields) = redirectHiddenMembers(
            "$EXT/Members;", "$EXT/Hidden;", HIDDEN_MEMBERS + HIDDEN_MEMBERS_16_17 + HIDDEN_MEMBERS_CANARY + REFUSED_CALLS,
        )
        val constructors = redirectConstructors(
            "$EXT/Members;", "$EXT/Hidden;", HIDDEN_CONSTRUCTORS + HIDDEN_CONSTRUCTORS_16_17 + HIDDEN_CONSTRUCTORS_CANARY,
        )
        val rebased = rebaseSubclasses(REBASES)
        skipCastOfNull("$EXT/Hidden;")
        val receivers = exportDynamicReceivers(RUNTIME)
        // On a real OnePlus / OPPO / realme phone the launcher's own OPLUS system apps (dispatch, phone manager, ...)
        // are installed and refuse one OPPO didn't sign (issue #329, same class as coloroslauncher/My Files #113):
        // a refusal reads as "not there".
        val (services, providers) = treatRefusedComponentsAsMissing(RUNTIME)
        log.info(
            "hidden members: $calls calls, $fields fields; constructors: $constructors; rebased: $rebased; " +
                "receivers: $receivers; service calls: $services; provider calls: $providers",
        )
        // Measured against 5.2.66: 208 calls, 26 field accesses, 12 constructors, 4 rebased classes, 51 receivers.
        if (calls < 50) throw PatchException("only $calls hidden member calls found")

        // The launcher's "running task" lookups find none (an installed home app sees no other app's task): reading the
        // top activity of none is null instead of a crash.
        val taskTypes = setOf(
            "Landroid/app/TaskInfo;",
            "Landroid/app/ActivityManager\$RunningTaskInfo;",
            "Landroid/app/ActivityManager\$RecentTaskInfo;",
        )
        val topReads = mutableListOf<Pair<String, String>>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            for (m in c.methods) {
                if (m.implementation?.instructions?.any { insn ->
                        insn.opcode == Opcode.IGET_OBJECT &&
                            ((insn as ReferenceInstruction).reference as FieldReference)
                                .let { it.name == "topActivity" && it.definingClass in taskTypes }
                    } == true
                ) topReads += c.type to "${m.name}${m.parameterTypes.joinToString("", "(", ")")}${m.returnType}"
            }
        }
        var tops = 0
        for ((type, signature) in topReads) {
            val method = mutableClassDefBy(type).methods.first {
                "${it.name}${it.parameterTypes.joinToString("", "(", ")")}${it.returnType}" == signature
            }
            val instructions = method.implementation!!.instructions
            for (index in instructions.indices.reversed()) {
                val insn = instructions[index]
                if (insn.opcode != Opcode.IGET_OBJECT) continue
                val f = (insn as ReferenceInstruction).reference as FieldReference
                if (f.name != "topActivity" || f.definingClass !in taskTypes) continue
                val i = insn as TwoRegisterInstruction
                method.replaceInstruction(
                    index,
                    "invoke-static/range { v${i.registerB} .. v${i.registerB} }, " +
                        "$EXT/Tasks;->topActivity(Landroid/app/TaskInfo;)Landroid/content/ComponentName;",
                )
                method.addInstruction(index + 1, "move-result-object v${i.registerA}")
                tops++
            }
        }
        log.info("top activity reads: $tops")
        // Measured against 5.2.66: 12 reads (the wallpaper-changed receiver's among them).
        if (tops == 0) throw PatchException("no running-task top activity reads found")

        // Android 11's ParcelableColorSpace was a ColorSpace; later ones are not, and the recents screenshot helper
        // passing one to Bitmap.wrapHardwareBuffer made its class fail verification: it now passes its ColorSpace.
        val bitmapUtil = mutableClassDefBy("Lcom/android/systemui/shared/recents/utilities/BitmapUtil;").methods
            .firstOrNull { it.name == "bundleToHardwareBitmap" }
            ?: throw PatchException("BitmapUtil.bundleToHardwareBitmap not found")
        val wrap = bitmapUtil.implementation!!.instructions.indexOfFirst {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "wrapHardwareBuffer"
        }
        if (wrap < 0) throw PatchException("wrapHardwareBuffer call not found")
        val colorSpace = (bitmapUtil.implementation!!.instructions[wrap] as FiveRegisterInstruction).registerD
        bitmapUtil.addInstructions(
            wrap,
            """
                invoke-virtual { v$colorSpace }, Landroid/graphics/ParcelableColorSpace;->getColorSpace()Landroid/graphics/ColorSpace;
                move-result-object v$colorSpace
            """,
        )
    }
}

/**
 * On OnePlus / OPPO phones and on custom ROMs made for them (their oplus-fwk.jar), the phone's own OPLUS classes load
 * before the launcher's stubs and stand-ins, and an installed app may not use their members: opening any app stopped
 * the launcher (OplusResourceManager.getInstance, issue #155). The launcher now uses copies of its own under other
 * names (see privatizeFrameworkClasses).
 */
// Measured against 5.2.66: 1,591 classes (stubs, their interfaces and nested classes, and the extension's stand-ins).
private val privateClassesPatch = privateFrameworkClassesPatch(
    "OnePlusLauncher", ONEPLUS_LAUNCHER_EXTENSION, minimum = 1000, extra = { sdkStubClasses() },
)

/** Another version of the app or too old an Android stops here with a clear message (see supportedVersionCheck). */
private val versionCheckPatch = supportedVersionCheck(COMPATIBILITY_ONEPLUS_LAUNCHER)

/**
 * Off OxygenOS the launcher stops at once (it is the OxygenOS 11 launcher of 2021, net.oneplus.launcher 5.2.66).
 * The extension carries stand-ins for the OnePlus / ColorOS framework classes it calls; on a OnePlus phone the
 * framework's own classes load first, so they never run there. Recents and navigation gestures stay the phone's own:
 * Android gives them only to the system's home app.
 */
@Suppress("unused")
val enableNonOxygenOsPatch = bytecodePatch(
    name = "Enable non-OxygenOS ROM support",
    description = "Makes the old OxygenOS 11 OnePlus Launcher usable as a home screen on non-OxygenOS ROMs.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_ONEPLUS_LAUNCHER)
    dependsOn(versionCheckPatch, privateClassesPatch, deviceCheckPatch, hiddenApisPatch, telemetryPatch, pageSizePatch)
    extendWith(ONEPLUS_LAUNCHER_EXTENSION)
    dependsOn(org.ungoogled.patches.shared.launcherCoexistencePatch())
}
