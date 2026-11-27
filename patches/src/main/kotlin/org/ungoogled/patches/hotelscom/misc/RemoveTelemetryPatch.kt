package org.ungoogled.patches.hotelscom.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOTELSCOM
import org.w3c.dom.Element

private const val APPSFLYER_INITIALIZER = "Lcom/expedia/analytics/appsflyer/AppsFlyerInitializer;"

/** Firebase's own switches: Analytics, Crashlytics, Performance and Sessions off; no advertising ID. */
private val TELEMETRY_METADATA = listOf(
    "firebase_analytics_collection_deactivated" to "true",
    "google_analytics_adid_collection_enabled" to "false",
    "firebase_crashlytics_collection_enabled" to "false",
    "firebase_performance_collection_deactivated" to "true",
    "firebase_sessions_enabled" to "false",
)

/** The advertising ID and Android's ad-attribution APIs. */
private val AD_TRACKING_PERMISSIONS = setOf(
    "com.google.android.gms.permission.AD_ID",
    "android.permission.ACCESS_ADSERVICES_AD_ID",
    "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
    "android.permission.ACCESS_ADSERVICES_TOPICS",
)

private val telemetryManifestPatch = resourcePatch(
    description = "Turns Firebase's collection off and drops the advertising ID permissions.",
) {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            val metas = manifest.getElementsByTagName("meta-data").let { list -> (0 until list.length).map { list.item(it) as Element } }
                .filter { it.parentNode == application }
            for ((name, value) in TELEMETRY_METADATA) {
                val meta = metas.firstOrNull { it.getAttribute("android:name") == name }
                    ?: manifest.createElement("meta-data").also {
                        it.setAttribute("android:name", name)
                        application.appendChild(it)
                    }
                meta.setAttribute("android:value", value)
            }

            val permissions = manifest.getElementsByTagName("uses-permission").let { list -> (0 until list.length).map { list.item(it) as Element } }
            val removed = permissions.filter { it.getAttribute("android:name") in AD_TRACKING_PERMISSIONS }
            if (removed.isEmpty()) throw PatchException("Hotels.com no longer asks for the advertising ID")
            removed.forEach { it.parentNode.removeChild(it) }
        }
    }
}

/**
 * Hotels.com (the same Expedia Group codebase as Expedia, Vrbo, Orbitz and Travelocity) starts
 * Firebase Analytics, Crashlytics, Performance and Sessions, and AppsFlyer (install attribution),
 * as it opens. This turns them off in the app (their servers are not blocked by name):
 *
 * - Firebase: the manifest switches above.
 * - AppsFlyer: `AppsFlyerInitializer.initialize()` -- the app's own wrapper around the SDK's
 *   `start()` call, run once at start-up -- never runs, so the SDK is never started.
 */
@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics or crash reports, no AppsFlyer attribution; drops the advertising ID permissions.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOTELSCOM)
    dependsOn(telemetryManifestPatch)

    execute {
        val initialize = mutableClassDefByOrNull(APPSFLYER_INITIALIZER)?.methods?.firstOrNull {
            it.name == "initialize" && it.parameterTypes.isEmpty() && it.returnType == "V"
        } ?: throw PatchException("$APPSFLYER_INITIALIZER->initialize() not found")
        initialize.returnEarly()
    }
}
