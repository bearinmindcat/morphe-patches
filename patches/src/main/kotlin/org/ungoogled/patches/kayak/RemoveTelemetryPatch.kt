package org.ungoogled.patches.kayak

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_KAYAK
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_MOMONDO
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION
import org.ungoogled.patches.shared.replaceBlockAtLabel
import org.w3c.dom.Element

/** Firebase's own switches: Analytics, Performance and Sessions off, no advertising ID, consent defaults denied. */
private val FIREBASE_SWITCHES = listOf(
    "firebase_analytics_collection_deactivated" to "true",
    "firebase_performance_collection_enabled" to "false",
    "firebase_performance_collection_deactivated" to "true",
    "firebase_sessions_enabled" to "false",
    "google_analytics_adid_collection_enabled" to "false",
    "google_analytics_default_allow_analytics_storage" to "false",
    "google_analytics_default_allow_ad_storage" to "false",
    "google_analytics_default_allow_ad_user_data" to "false",
    "google_analytics_default_allow_ad_personalization_signals" to "false",
)

/** The advertising ID and Android's ad attribution. */
private val AD_ID_PERMISSIONS = setOf(
    "com.google.android.gms.permission.AD_ID",
    "android.permission.ACCESS_ADSERVICES_AD_ID",
    "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
)

private val telemetryManifestPatch = resourcePatch(
    description = "Turns Firebase Analytics, Performance and Sessions off and removes the advertising ID permissions.",
) {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            val metas = manifest.getElementsByTagName("meta-data").let { list -> (0 until list.length).map { list.item(it) as Element } }
                .filter { it.parentNode == application }
            for ((name, value) in FIREBASE_SWITCHES) {
                val meta = metas.firstOrNull { it.getAttribute("android:name") == name }
                    ?: manifest.createElement("meta-data").also {
                        it.setAttribute("android:name", name)
                        application.appendChild(it)
                    }
                meta.setAttribute("android:value", value)
            }
            val permissions = manifest.getElementsByTagName("uses-permission").let { list -> (0 until list.length).map { list.item(it) as Element } }
            val removed = permissions.filter { it.getAttribute("android:name") in AD_ID_PERMISSIONS }
            if (removed.size != AD_ID_PERMISSIONS.size) {
                throw PatchException("expected ${AD_ID_PERMISSIONS.size} advertising ID permissions, found ${removed.size}")
            }
            removed.forEach { it.parentNode.removeChild(it) }
        }
    }
}

private const val ADJUST = "Lcom/adjust/sdk/AdjustInstance;"
private const val DEEPLINK_RESOLVED = "Lcom/adjust/sdk/OnDeeplinkResolvedListener;"
private const val AD_ID_CLIENT = "Lcom/google/android/gms/ads/identifier/AdvertisingIdClient;"
private const val AD_ID_INFO = "Lcom/google/android/gms/ads/identifier/AdvertisingIdClient\$Info;"

/** MoEngage's SDK start (obfuscated), by the error it throws without a workspace. */
private const val MOENGAGE_INIT = "Workspace-Id is empty, MoEngage SDK cannot be initialised."
/** FullStory's loader of its recorder (fsstub), which returns null on devices it doesn't support. */
private const val FULLSTORY_BRIDGE = "com.fullstory.instrumentation.InstrumentInjectorBridgeImpl"
/** SentryAndroid.init (obfuscated). */
private const val SENTRY_INIT = "Failed to initialize Sentry's SDK"
/** KAYAK's metric recorder (/i/api/metric/v1/record), by the line it logs for a metric of the wrong kind. */
private const val METRIC_RECORDER = " is not a counter"

private fun BytecodePatchContext.sdkMethod(type: String, name: String, parameters: List<String>): MutableMethod =
    mutableClassDefByOrNull(type)?.methods?.singleOrNull {
        it.name == name && it.parameterTypes.map(CharSequence::toString) == parameters && it.implementation != null
    } ?: throw PatchException("$type->$name not found")

private fun MutableMethod.returnNothing() {
    if (returnType == "V") {
        replaceBlockAtLabel(0, "return-void")
    } else if (returnType.startsWith("L") || returnType.startsWith("[")) {
        if (localRegisters() < 1) throw PatchException("$definingClass->$name has no local register")
        replaceBlockAtLabel(0, "const/4 v0, 0x0\nreturn-object v0")
    } else {
        throw PatchException("$definingClass->$name returns $returnType")
    }
}

/**
 * KAYAK starts Adjust (install attribution), MoEngage (marketing messages), FullStory (session replay),
 * Sentry, Firebase Analytics and Performance, and its own Vestigo analytics, most of them before any consent.
 *
 * - Adjust is never started; its link resolution answers at once instead of after a 10 s timeout.
 * - MoEngage is never started. KAYAK's own pushes (price alerts, trips, flight status) come through
 *   Firebase Messaging and KAYAK's push service, not MoEngage, so they still arrive.
 * - FullStory's loader reports "unsupported device", which turns the whole recorder off.
 * - Sentry is never started; KAYAK's metric recorder records nothing.
 * - Firebase Analytics is deactivated, Performance and Sessions off, consent defaults denied.
 * - The advertising ID reads as zeros with "limit ad tracking" on, and its permissions are removed.
 * - KAYAK's switches for Vestigo tracking, screen snapshots, journey logging and booking-page scraping are off.
 */
@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics, attribution, session replay, crash reports or advertising ID.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_KAYAK, COMPATIBILITY_MOMONDO)
    dependsOn(telemetryManifestPatch, featureFlagsHookPatch)
    extendWith(KAYAK_EXTENSION)

    execute {
        // Adjust: never started; queued calls are never sent.
        sdkMethod(ADJUST, "initSdk", listOf("Lcom/adjust/sdk/AdjustConfig;")).returnNothing()
        // Adjust short links: answered at once with no result, which the app treats like its 10 s resolution timeout.
        sdkMethod(
            ADJUST, "processAndResolveDeeplink",
            listOf("Lcom/adjust/sdk/AdjustDeeplink;", "Landroid/content/Context;", DEEPLINK_RESOLVED),
        ).apply {
            if (localRegisters() < 2) throw PatchException("Adjust link resolution has too few registers")
            addInstructionsWithLabels(
                0,
                """
                    move-object/from16 v1, p3
                    if-eqz v1, :ungoogled_original
                    const/4 v0, 0x0
                    invoke-interface { v1, v0 }, $DEEPLINK_RESOLVED->onDeeplinkResolved(Ljava/lang/String;)V
                    return-void
                """,
                ExternalLabel("ungoogled_original", implementation!!.instructions.first()),
            )
        }

        // MoEngage, FullStory's recorder, Sentry, KAYAK's metrics.
        for ((string, what) in listOf(
            MOENGAGE_INIT to "MoEngage start",
            FULLSTORY_BRIDGE to "FullStory loader",
            SENTRY_INIT to "Sentry start",
            METRIC_RECORDER to "metric recorder",
        )) {
            val (classDef, method) = methodUsing(string, what)
            mutable(classDef, method).returnNothing()
        }

        // The advertising ID: zeros, limit ad tracking on (what Android reports once the ID is deleted).
        sdkMethod(AD_ID_CLIENT, "getAdvertisingIdInfo", listOf("Landroid/content/Context;")).apply {
            if (returnType != AD_ID_INFO) throw PatchException("getAdvertisingIdInfo no longer returns Info")
            if (localRegisters() < 3) throw PatchException("getAdvertisingIdInfo has too few registers")
            if (mutableClassDefBy(AD_ID_INFO).methods.none { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;", "Z") }) {
                throw PatchException("AdvertisingIdClient.Info(String, boolean) not found")
            }
            replaceBlockAtLabel(
                0,
                """
                    new-instance v0, $AD_ID_INFO
                    const-string v1, "00000000-0000-0000-0000-000000000000"
                    const/4 v2, 0x1
                    invoke-direct { v0, v1, v2 }, $AD_ID_INFO-><init>(Ljava/lang/String;Z)V
                    return-object v0
                """,
            )
        }

        // KAYAK's own analytics and logging switches.
        overrideFeatures("noTracking")
    }
}
