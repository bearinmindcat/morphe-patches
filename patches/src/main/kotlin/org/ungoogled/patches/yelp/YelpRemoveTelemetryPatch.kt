package org.ungoogled.patches.yelp

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.shared.addInstructionsAtLabel
import org.ungoogled.patches.yelp.YelpConstants.COMPATIBILITY_YELP
import org.ungoogled.patches.yelp.YelpConstants.YELP_EXTENSION
import org.w3c.dom.Element

private const val TELEMETRY = "Lorg/ungoogled/yelp/Telemetry;"
private const val APPLICATION = "Lcom/yelp/android/YelpConsumerApplication;"
private const val ADJUST = "Lcom/adjust/sdk/Adjust;"
private const val COMSCORE = "Lcom/comscore/Analytics;"
private const val BRAZE_COMPANION = "Lcom/braze/Braze\$Companion;"
private const val DELIVERY_STATUS = "Lcom/bugsnag/android/DeliveryStatus;"
private const val BUNSEN = "Lcom/yelp/bunsen/BunsenInterfacer;"
private val BUNSEN_LOG = setOf("bunsen_log_event", "bunsen_log_event_with_custom_context")

/** Firebase Analytics off for good (Yelp turns it on in code), and without the advertising ID. */
private val FIREBASE_OFF = mapOf(
    "firebase_analytics_collection_deactivated" to "true",
    "google_analytics_adid_collection_enabled" to "false",
)

/** The advertising ID, Android's ad attribution APIs and Adjust's read of preinstall campaigns. */
private val AD_TRACKING_PERMISSIONS = setOf(
    "com.google.android.gms.permission.AD_ID",
    "android.permission.ACCESS_ADSERVICES_AD_ID",
    "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
    "com.adjust.preinstall.READ_PERMISSION",
)

private val telemetryManifestPatch = resourcePatch(
    description = "Turns Firebase Analytics off and drops the advertising ID permissions.",
) {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            fun all(tag: String) = manifest.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
            val application = all("application").single()
            for ((name, value) in FIREBASE_OFF) {
                val meta = all("meta-data").firstOrNull { it.parentNode == application && it.getAttribute("android:name") == name }
                    ?: manifest.createElement("meta-data").also {
                        it.setAttribute("android:name", name)
                        application.appendChild(it)
                    }
                meta.setAttribute("android:value", value)
            }
            val removed = all("uses-permission").filter { it.getAttribute("android:name") in AD_TRACKING_PERMISSIONS }
            if (removed.size != AD_TRACKING_PERMISSIONS.size) {
                throw PatchException("expected ${AD_TRACKING_PERMISSIONS.size} ad tracking permissions, found ${removed.size}")
            }
            removed.forEach { it.parentNode.removeChild(it) }
        }
    }
}

/** YelpConsumerApplication.onCreate. */
private object ApplicationOnCreateFingerprint : Fingerprint(
    name = "onCreate",
    returnType = "V",
    parameters = emptyList(),
    custom = { _, classDef -> classDef.type == APPLICATION },
)

/** Yelp's MetricsManager: every view, event and timing "IRI" goes through this one method. */
private object MetricsManagerLogFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("ViewIri ", "EventIri ", "TimingIri "),
)

/** Snowplow's SQLite event store, which queues events for Yelp's collector (sp.yelp.com). */
private object SnowplowEventStoreFingerprint : Fingerprint(
    strings = listOf("Added event to database: %s"),
)

/** Bugsnag's DefaultDelivery: the one method that posts crash reports and sessions. */
private object BugsnagDeliveryFingerprint : Fingerprint(
    returnType = DELIVERY_STATUS,
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;", "Ljava/util/Map;", "[B"),
)

/** Makes a void method return at once. */
private fun MutableMethod.returnVoidAtEntry() {
    if (returnType != "V") throw PatchException("$definingClass.$name returns $returnType")
    addInstructions(0, "return-void")
}

/** The methods with code of [type] called [name] whose parameters [match]; at least one, or the patch fails. */
private fun BytecodePatchContext.methods(type: String, name: String, match: (List<String>) -> Boolean): List<MutableMethod> =
    (mutableClassDefByOrNull(type)?.methods?.filter {
        it.name == name && it.implementation != null && match(it.parameterTypes.map(CharSequence::toString))
    } ?: emptyList()).ifEmpty { throw PatchException("$type.$name not found") }

/**
 * Yelp starts Adjust, Bugsnag, Braze, comScore, Snowplow, Firebase Analytics and its own event logging (MetricsManager
 * and Bunsen) as it opens, signed in or not. This switches them off in the app:
 *
 * - Adjust (install attribution): never initialised.
 * - Bugsnag (crash reports and sessions): its delivery answers "failed, discard", so nothing is posted or kept.
 * - Braze (marketing messages): held offline.
 * - comScore (audience measurement): never started.
 * - Snowplow (Yelp's search analytics, sp.yelp.com): events are not queued, so nothing is sent.
 * - MetricsManager (Yelp's view/event/timing log): nothing is logged, which also feeds nothing to Adjust and Bunsen.
 * - Bunsen: experiments still load (they decide how the app behaves); its event log stays empty.
 * - Firebase Analytics: deactivated in the manifest; the advertising ID permissions are removed.
 *
 * DataDome and hCaptcha (Yelp's anti-bot checks) are left alone.
 */
@Suppress("unused")
val yelpRemoveTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics, attribution, crash reports or advertising ID.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_YELP)
    dependsOn(telemetryManifestPatch)
    extendWith(YELP_EXTENSION)

    execute {
        // Braze offline from the start; the switch can only be set to offline.
        ApplicationOnCreateFingerprint.method.apply {
            val superCall = implementation!!.instructions.indexOfFirst {
                (it.opcode == Opcode.INVOKE_SUPER || it.opcode == Opcode.INVOKE_SUPER_RANGE) && ((it as ReferenceInstruction).reference as MethodReference).name == "onCreate"
            }
            if (superCall < 0) throw PatchException("YelpConsumerApplication.onCreate no longer calls super.onCreate")
            addInstructionsAtLabel(superCall + 1, "invoke-static/range { p0 .. p0 }, $TELEMETRY->start(Landroid/content/Context;)V")
        }
        methods(BRAZE_COMPANION, "setOutboundNetworkRequestsOffline") { it == listOf("Z") }
            .forEach { it.addInstructions(0, "const/16 p1, 0x1") }

        // Adjust and comScore: never started.
        methods(ADJUST, "initSdk") { it.size == 1 }.forEach { it.returnVoidAtEntry() }
        methods(COMSCORE, "start") { it == listOf("Landroid/content/Context;") }.forEach { it.returnVoidAtEntry() }

        // Bugsnag: every delivery fails for good, so reports are dropped instead of retried.
        BugsnagDeliveryFingerprint.method.addInstructions(
            0,
            """
                sget-object p1, $DELIVERY_STATUS->FAILURE:$DELIVERY_STATUS
                return-object p1
            """,
        )

        // Yelp's own event log.
        MetricsManagerLogFingerprint.method.apply {
            if (parameterTypes.size != 1) throw PatchException("MetricsManager's log method no longer takes one event")
            returnVoidAtEntry()
        }

        // Snowplow: the store's add methods (the public one and the private writer) keep nothing.
        SnowplowEventStoreFingerprint.classDef.let { store ->
            val adds = mutableClassDefBy(store.type).methods.filter { m ->
                m.returnType == "V" && m.parameterTypes.size == 1 && m.parameterTypes[0].startsWith("L") &&
                    !AccessFlags.STATIC.isSet(m.accessFlags) && m.name != "<init>" &&
                    m.parameterTypes[0].toString() != "Ljava/util/ArrayList;"
            }
            if (adds.size != 2) throw PatchException("Snowplow's event store: expected 2 add methods, found ${adds.size}")
            adds.forEach { it.returnVoidAtEntry() }
        }

        // Bunsen: the two Java methods that hand an event to the native logger.
        var bunsen = 0
        classDefForEach { classDef ->
            if (!classDef.type.startsWith("Lcom/yelp/")) return@classDefForEach
            classDef.methods.filter { m ->
                m.implementation?.instructions?.any { insn ->
                    (insn.opcode == Opcode.INVOKE_STATIC || insn.opcode == Opcode.INVOKE_STATIC_RANGE) && ((insn as ReferenceInstruction).reference as MethodReference).let {
                        it.definingClass == BUNSEN && it.name in BUNSEN_LOG
                    }
                } == true
            }.forEach { m ->
                mutableClassDefBy(classDef.type).methods.single { it.name == m.name && it.parameterTypes == m.parameterTypes && it.returnType == m.returnType }
                    .returnVoidAtEntry()
                bunsen++
            }
        }
        if (bunsen != 2) throw PatchException("Bunsen: expected 2 event loggers, found $bunsen")
    }
}
