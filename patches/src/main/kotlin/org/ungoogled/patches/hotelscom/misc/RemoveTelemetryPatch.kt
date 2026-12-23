package org.ungoogled.patches.hotelscom.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOTELSCOM
import org.w3c.dom.Element

private const val APPSFLYER_INITIALIZER = "Lcom/expedia/analytics/appsflyer/AppsFlyerInitializer;"
private const val QUANTUM_INITIALIZER = "Lcom/expedia/bookings/appstartup/QuantumInitializer;"

/**
 * QuantumMetric's own bundled SDK (not Hotels.com's code), its public API, unobfuscated. This is
 * the ONE place that actually opens a session against `cdn.quantummetric.com`/
 * `ingest.quantummetric.com`: traced by grepping every dex file for the SDK's internal engine
 * entry point (`internal/gm`'s `Builder`-consuming method) -- `Builder.start()` is its ONLY
 * caller anywhere in the APK. That makes it the choke point for every way the SDK gets started,
 * not just [QUANTUM_INITIALIZER] above: the SDK also has its own internal reinit path (an
 * internal class holding a cached Application/subscription-id/uid that calls the public
 * `QuantumMetric.initialize(...)` again on its own, independent of the app's wrapper) which
 * chains straight into this same `start()`. The `initialize(...)` builder-factory overloads are
 * deliberately left alone: they just set fields on a `Builder` with no network effect of their
 * own, and nulling their return (the plain `returnEarly()` default for an object return type)
 * would NPE that internal reinit caller, which uses the result without a null check.
 */
private const val QUANTUM_METRIC_BUILDER = "Lcom/quantummetric/instrument/QuantumMetric\$Builder;"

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
 * Firebase Analytics, Crashlytics, Performance and Sessions, AppsFlyer (install attribution) and
 * QuantumMetric (session-replay screen recording), as it opens. This turns them off in the app
 * (their servers are not blocked by name):
 *
 * - Firebase: the manifest switches above.
 * - AppsFlyer: `AppsFlyerInitializer.initialize()` -- the app's own wrapper around the SDK's
 *   `start()` call, run once at start-up -- never runs, so the SDK is never started.
 * - QuantumMetric: `QuantumInitializer.initialize()` -- same shape, the app's own `Initializer`
 *   wrapper that both calls `QuantumMetric.Builder.start()` synchronously and schedules a second,
 *   coroutine-deferred `startQuantum()` for after the first frame -- never runs either. But the
 *   bundled SDK re-starts itself anyway through its own internal reinit path even with the app's
 *   wrapper disabled, so `QuantumMetric.Builder.start()` itself -- the SDK's own public entry
 *   point, and the only place anywhere in the APK that actually opens a session -- is also
 *   stopped directly, closing every path into it at once.
 */
@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics, crash reports or session replay; no AppsFlyer attribution; drops the advertising ID permissions.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOTELSCOM)
    dependsOn(telemetryManifestPatch)

    execute {
        for (initializer in listOf(APPSFLYER_INITIALIZER, QUANTUM_INITIALIZER)) {
            val initialize = mutableClassDefByOrNull(initializer)?.methods?.firstOrNull {
                it.name == "initialize" && it.parameterTypes.isEmpty() && it.returnType == "V"
            } ?: throw PatchException("$initializer->initialize() not found")
            initialize.returnEarly()
        }

        // QuantumMetric SDK's own start() -- the real choke point, see QUANTUM_METRIC_BUILDER above.
        val start = mutableClassDefByOrNull(QUANTUM_METRIC_BUILDER)?.methods?.firstOrNull {
            it.name == "start" && it.parameterTypes.isEmpty() && it.returnType == "V"
        } ?: throw PatchException("$QUANTUM_METRIC_BUILDER->start() not found")
        start.returnEarly()
    }
}
