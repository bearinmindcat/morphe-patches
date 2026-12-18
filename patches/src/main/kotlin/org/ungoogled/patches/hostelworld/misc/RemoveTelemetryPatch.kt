package org.ungoogled.patches.hostelworld.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOSTELWORLD
import org.w3c.dom.Element

private const val CONTEXT = "Landroid/content/Context;"
private const val APPSFLYER_INITIALIZER = "Lcom/hostelworld/app/application/startup/AppsFlyerInitializer;"
private const val SEGMENT_INITIALIZER = "Lcom/hostelworld/app/application/startup/SegmentInitializer;"
private const val ITERABLE_INITIALIZER = "Lcom/hostelworld/app/application/startup/IterableInitializer;"
private const val UXCAM_INITIALIZER = "Lcom/hostelworld/app/application/startup/UXCameraInitializer;"
private const val TRACKER_INITIALIZER = "Lcom/hostelworld/app/application/startup/TrackerInitializer;"

/**
 * Usebutton's own affiliate-attribution SDK (`app-0d59b0ff1c810795.mobileapi.usebutton.com`).
 * Structurally identical to the other five `(Context)V` startup workers below.
 */
private const val BUTTON_INITIALIZER = "Lcom/hostelworld/app/application/startup/ButtonInitializer;"

/** Segment analytics-kotlin's own settings fetcher: the one call that reaches `cdn-settings.segment.com`. */
private const val SETTINGS_KT = "Lcom/segment/analytics/kotlin/core/SettingsKt;"

/**
 * Hostelworld's own `Analytics(writeKey, context) { ... }` builder (its `.source` is
 * `SegmentModule.kt`'s companion, decompiled as a top-level `object` -- the Dagger-generated static
 * factory for this type is `lr0.c`). This is the REAL, always-reachable construction site: `kr0.a`
 * (the app-wide tracker wrapper used by `op0.c`, the tracking sink injected into every feature's
 * ViewModel) depends on this `Analytics` singleton directly, so it gets built the first time ANY
 * screen fires a tracking event -- entirely independent of `SegmentInitializer`/`TrackerInitializer`
 * above, which only cover the ones-shot startup ping.
 */
private const val SEGMENT_MODULE = "Llr0/b;"
private const val CONFIGURATION = "Lcom/segment/analytics/kotlin/core/Configuration;"

/** The UserLeap SDK's own entry point; `Sprig.configure(..)` is a thin delegate to this. */
private const val USER_LEAP = "Lcom/userleap/UserLeap;"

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
 * Hostelworld starts six trackers at launch through AndroidX App Startup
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
 * - Usebutton (affiliate-attribution SDK, `ButtonMerchant.configure(context, "app-...")`):
 *   never started. `ButtonMerchant`'s other entry points (`reportOrder`, `reportCustomEvent`,
 *   `handlePostInstallIntent`) all gate on `ButtonRepository.getApplicationId() == null` and
 *   fall back to a local no-op callback instead of touching the network, so leaving
 *   `configure(..)` uncalled is sufficient -- confirmed by reading
 *   `ButtonInternalImpl`'s own guards, not just by never seeing the call made.
 * - A generic "Startup" event that a small custom tracker abstraction fans out to
 *   `Segment`/`Iterable` on process start: never fired.
 *
 * Left alone: Firebase Cloud Messaging's own initializer (push delivery is a feature, not
 * tracking) and a separate "Monitors" initializer, now read in full -- its seven getters are
 * app-feature observers (push registration, check-in, profile load, bookings/threePi sync,
 * a feature-flag cache, social-pass purchase flow), not trackers; nothing to patch there.
 *
 * `QuantumMetric` (`cdn.quantummetric.com`) does NOT belong to this app: exhaustively grepped
 * for across all 7 raw dex files, every resource/asset and every native lib in this APK with
 * zero hits (no `com.quantummetric` class of any kind, no manifest meta-data, no `.version`/
 * `.kotlin_module` marker -- contrast with Usebutton above, whose exact app id string IS
 * present). The DNS capture that attributed it to Hostelworld (`hostel-apps.md`,
 * 2026-12-18) was a combined multi-app session sharing one `travelverify` scratch dir with
 * Tripadvisor and Hotels.com; `cdn.quantummetric.com`/`ingest.quantummetric.com` are
 * Hotels.com's (`com.expedia.bookings.appstartup.QuantumInitializer`, 59 matches incl. the
 * literal CDN URL, confirmed by grepping that app's own dex), not Hostelworld's -- Tripadvisor's
 * dex has zero matches either. No patch added for it here; it is not this app's tracker.
 *
 * None of the above actually stops Segment or Sprig, because `SegmentInitializer`/
 * `TrackerInitializer` only cover a one-shot startup ping -- the real `Analytics` singleton
 * ([SEGMENT_MODULE]) is built the first time ANY screen's ViewModel fires a tracking event
 * through the app-wide `op0.c`/`kr0.a` sink, via normal Dagger injection, with no dependency on
 * either Initializer. So instead of chasing every call site, three choke points in the actual
 * network/SDK plumbing are closed:
 * - [SEGMENT_MODULE]'s `Analytics(writeKey, context) { .. }` builder is the one place that sets
 *   up the `Configuration` Hostelworld's `Analytics` is built with; it now also turns off
 *   `autoAddSegmentDestination`, so even a built `Analytics` never gets a default HTTP
 *   destination to post events to (`api.segment.io` / the EU host a remote config can redirect
 *   it to).
 * - [SETTINGS_KT]'s `fetchSettings(..)` is the Segment SDK's own (shared, not Hostelworld's)
 *   single call to `cdn-settings.segment.com`; forced to return null, the same outcome the SDK
 *   already produces on a plain network failure, so every destination update this drives is a
 *   no-op.
 * - [USER_LEAP]'s `configure(..)` (both overloads; `Sprig.configure(..)` is a thin delegate to
 *   it) is UserLeap/Sprig's only entry point into its own network client -- its sole current
 *   caller, `SprigDestination.update(..)`, needs a `SegmentInitializer`-added destination AND a
 *   real settings fetch to ever run, both already closed above, but this closes the SDK's own
 *   door too.
 */
@Suppress("unused")
val removeTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "No analytics, AppsFlyer/Usebutton attribution, Segment, Iterable push tracking " +
        "or UXCam session recording; drops the advertising ID permissions.",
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
            BUTTON_INITIALIZER,
        ).forEach { initializer ->
            val method = mutableClassDefByOrNull(initializer)?.methods?.firstOrNull {
                it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(CONTEXT)
            } ?: throw PatchException("$initializer: its (Context)V worker method was not found")
            method.returnEarly()
        }

        // The real Analytics() builder: also turn off the default Segment.io destination, so a
        // built Analytics has nowhere to send events (api.segment.io / its EU redirect). `lr0.b`
        // has TWO methods taking a single Configuration: this one and a public synthetic bridge
        // to it -- found by its actual body, not just its signature, to never patch the bridge.
        val segmentModule = mutableClassDefByOrNull(SEGMENT_MODULE)
            ?: throw PatchException("$SEGMENT_MODULE not found")
        fun methodRefName(insn: com.android.tools.smali.dexlib2.iface.instruction.Instruction) =
            ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.name
        val configure = segmentModule.methods.firstOrNull { method ->
            method.parameterTypes.size == 1 && method.parameterTypes[0] == CONFIGURATION &&
                method.implementation?.instructions?.any { methodRefName(it) == "setTrackDeepLinks" } == true
        } ?: throw PatchException("$SEGMENT_MODULE->(Configuration) builder (setting trackDeepLinks) not found")
        val configureInstructions = configure.implementation!!.instructions.toList()
        val setTrackDeepLinksIndex = configureInstructions.indexOfLast { methodRefName(it) == "setTrackDeepLinks" }
        configure.addInstructions(
            setTrackDeepLinksIndex + 1,
            """
                const/4 v0, 0x0
                invoke-virtual {p0, v0}, $CONFIGURATION->setAutoAddSegmentDestination(Z)V
            """,
        )

        // The Segment SDK's own cdn-settings.segment.com fetch: force the same outcome as a
        // network failure, which the SDK already handles as a no-op settings update.
        val fetchSettings = mutableClassDefByOrNull(SETTINGS_KT)?.methods?.firstOrNull {
            it.name == "fetchSettings" && it.parameterTypes.size == 3
        } ?: throw PatchException("$SETTINGS_KT->fetchSettings(..) not found")
        fetchSettings.returnEarly(null as Void?)

        // UserLeap/Sprig's own configure(..): both overloads, its only door to the network.
        val userLeap = mutableClassDefByOrNull(USER_LEAP) ?: throw PatchException("$USER_LEAP not found")
        val configureOverloads = userLeap.methods.filter { it.name == "configure" }
        if (configureOverloads.size != 2) {
            throw PatchException("$USER_LEAP->configure(..) overloads: expected 2, found ${configureOverloads.size}")
        }
        configureOverloads.forEach { it.returnEarly() }
    }
}
