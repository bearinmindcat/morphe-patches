package org.ungoogled.patches.hostelworld.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOSTELWORLD
import org.w3c.dom.Element

private const val CONTEXT = "Landroid/content/Context;"
private const val APPSFLYER_INITIALIZER = "Lcom/hostelworld/app/application/startup/AppsFlyerInitializer;"
private const val SEGMENT_INITIALIZER = "Lcom/hostelworld/app/application/startup/SegmentInitializer;"
private const val ITERABLE_INITIALIZER = "Lcom/hostelworld/app/application/startup/IterableInitializer;"
private const val UXCAM_INITIALIZER = "Lcom/hostelworld/app/application/startup/UXCameraInitializer;"
private const val TRACKER_INITIALIZER = "Lcom/hostelworld/app/application/startup/TrackerInitializer;"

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
            if (removed.isEmpty()) throw PatchException("Hostelworld no longer asks for the advertising ID")
            removed.forEach { it.parentNode.removeChild(it) }
        }
    }
}

/**
 * Hostelworld starts five trackers at launch through AndroidX App Startup
 * (`com.hostelworld.app.application.startup.*Initializer`, each a plain
 * `(Context)` worker method wrapped by a tiny bridge the framework calls):
 *
 * - Firebase Analytics/Crashlytics/Performance/Sessions: the manifest switches above.
 * - AppsFlyer (install attribution): its initializer's worker never runs, so the SDK is
 *   never started (it otherwise calls `setCollectAndroidID`/`init` unconditionally before
 *   any consent check).
 * - Segment (a customer-data pipeline that itself fans out to Firebase *and* Sprig/UserLeap,
 *   an in-app survey SDK): never started.
 * - Iterable (push/email marketing automation and its own device-level tracking, the likely
 *   vehicle for the "deals and promotions" push notifications Settings mentions): never
 *   started.
 * - UXCam (full session-replay screen recording, with its own text-field/sensitive-screen
 *   occlusion already on, which only limits what gets recorded): never started.
 * - A generic "Startup" event that a small custom tracker abstraction fans out to
 *   `Segment`/`Iterable` on process start: never fired.
 *
 * Left alone: Firebase Cloud Messaging's own initializer (push delivery is a feature, not
 * tracking) and a separate "Monitors" initializer whose bound implementations could not be
 * identified from the obfuscated marker interfaces alone.
 */
@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics, AppsFlyer attribution, Segment, Iterable push tracking or UXCam " +
        "session recording; drops the advertising ID permissions.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOSTELWORLD)
    dependsOn(telemetryManifestPatch)

    execute {
        listOf(
            APPSFLYER_INITIALIZER,
            SEGMENT_INITIALIZER,
            ITERABLE_INITIALIZER,
            UXCAM_INITIALIZER,
            TRACKER_INITIALIZER,
        ).forEach { initializer ->
            val method = mutableClassDefByOrNull(initializer)?.methods?.firstOrNull {
                it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(CONTEXT)
            } ?: throw PatchException("$initializer: its (Context)V worker method was not found")
            method.returnEarly()
        }
    }
}
