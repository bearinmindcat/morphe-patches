package org.ungoogled.patches.tripadvisor.misc

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_TRIPADVISOR
import org.ungoogled.patches.shared.replaceBlockAtLabel
import org.w3c.dom.Element

private const val APPSFLYER = "Lcom/appsflyer/AppsFlyerLib;"

/** Firebase's own switches: Analytics, Crashlytics, Performance and Sessions off; no advertising ID. */
private val TELEMETRY_METADATA = listOf(
    "firebase_analytics_collection_deactivated" to "true",
    "google_analytics_adid_collection_enabled" to "false",
    "firebase_crashlytics_collection_enabled" to "false",
    "firebase_performance_collection_deactivated" to "true",
    "firebase_sessions_enabled" to "false",
)

/** The advertising ID and Android's ad-attribution APIs. Ads themselves have their own patch. */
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
            if (removed.isEmpty()) throw PatchException("Tripadvisor no longer asks for the advertising ID")
            removed.forEach { it.parentNode.removeChild(it) }
        }
    }
}

/** The methods with code of [type] called [name] whose parameters [match]; none when the class is missing. */
private fun BytecodePatchContext.methodsOrNone(type: String, name: String, match: (List<String>) -> Boolean): List<MutableMethod> =
    mutableClassDefByOrNull(type)?.methods?.filter {
        it.name == name && it.implementation != null && match(it.parameterTypes.map(CharSequence::toString))
    } ?: emptyList()

/** As [methodsOrNone], but at least one, or the patch fails. */
private fun BytecodePatchContext.methods(type: String, name: String, match: (List<String>) -> Boolean): List<MutableMethod> =
    methodsOrNone(type, name, match).ifEmpty { throw PatchException("$type.$name not found") }

private fun MutableMethod.returnAtEntry() = replaceBlockAtLabel(0, if (returnType == "V") "return-void" else throw PatchException("$name returns $returnType"))

/**
 * Tripadvisor starts AppsFlyer (install attribution) and Firebase Analytics, Crashlytics,
 * Performance and Sessions as it opens. This turns them off in the app (their servers are not
 * blocked by name):
 *
 * - Firebase: the manifest switches above. OneTrust's consent choice is left alone -- this
 *   switches the defaults themselves off, the same way Booking.com and AllTrails do it.
 * - AppsFlyer: never initialised or started; it attributes nothing and logs no event.
 * - The advertising ID permissions are removed.
 */
@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics, attribution or crash reports; drops the advertising ID permissions.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRIPADVISOR)
    dependsOn(telemetryManifestPatch)

    execute {
        // AppsFlyer's bundled SDK ships one concrete (non-abstract) implementation of its public
        // AppsFlyerLib; R8 renames it differently on every build, so it is found by its supertype.
        val appsFlyer = mutableListOf<String>()
        classDefForEach { if (it.superclass == APPSFLYER && !AccessFlags.ABSTRACT.isSet(it.accessFlags)) appsFlyer += it.type }
        val appsFlyerImpl = appsFlyer.singleOrNull() ?: throw PatchException("AppsFlyer's implementation not found: $appsFlyer")
        methods(appsFlyerImpl, "init") { it.size == 3 && it[0] == "Ljava/lang/String;" && it[2] == "Landroid/content/Context;" }
            .forEach { it.replaceBlockAtLabel(0, "return-object p0") }
        methods(appsFlyerImpl, "start") { it.firstOrNull() == "Landroid/content/Context;" }.forEach { it.returnAtEntry() }
        listOf("logEvent", "logLocation", "logSession", "performOnAppAttribution", "performOnDeepLinking", "sendPushNotificationData")
            .flatMap { name -> methodsOrNone(appsFlyerImpl, name) { true }.filter { it.returnType == "V" } }
            .forEach { it.returnAtEntry() }
    }
}
