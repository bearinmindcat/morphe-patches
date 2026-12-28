package org.ungoogled.patches.shared

import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * The names Morphe MicroG (MicroG-RE 8+, package app.morphe.android.gms) serves Google Play services
 * under, shared by every app's "Add microG-RE support": MicroG-RE installs as its own package with its own
 * authorities and permissions, so each Play services name an app uses is pointed at MicroG-RE's. Bind actions
 * stay as they are: MicroG-RE answers Google's own actions, except for push ([PUSH_ACTION_ROUTES]).
 *
 * Official Morphe MicroG (https://github.com/MorpheApp/MicroG-RE) uses basePackageName "app.morphe" since
 * 8.0. Legacy "app.revanced" permissions/actions must not be left in the manifest -- MicroG can treat them
 * as a sign the app still needs the old version.
 */
object MicrogRe {
    /** basePackageName Morphe MicroG 8+ ships under. */
    val VENDORS = listOf("app.morphe")

    /** [VENDORS]' installed package names. */
    val PACKAGES = VENDORS.map { "$it.android.gms" }

    /** The official Morphe MicroG package name. */
    const val PACKAGE = "app.morphe.android.gms"
    const val VENDOR = "app.morphe"
    const val C2DM = "$VENDOR.android.c2dm"

    /** Play services permissions microG declares under its own names, for [vendor]. */
    fun permissionRoutes(vendor: String) = mapOf(
        "com.google.android.c2dm.permission.RECEIVE" to "$vendor.android.c2dm.permission.RECEIVE",
        "com.google.android.c2dm.permission.SEND" to "$vendor.android.c2dm.permission.SEND",
        "com.google.android.providers.gsf.permission.READ_GSERVICES" to "$vendor.android.providers.gsf.permission.READ_GSERVICES",
        "com.google.android.gms.permission.CAR_SPEED" to "$vendor.android.gms.permission.CAR_SPEED",
        "com.google.android.gms.permission.ACTIVITY_RECOGNITION" to "$vendor.android.gms.permission.ACTIVITY_RECOGNITION",
        "com.google.android.gms.permission.AD_ID" to "$vendor.android.gms.permission.AD_ID",
    )

    /** [permissionRoutes] for the compatibility default [VENDOR]. */
    val PERMISSION_ROUTES = permissionRoutes(VENDOR)

    /**
     * Push (C2DM / GCM / FCM) actions for [vendor], the exception to Google's own names: microG-RE takes
     * registrations only under its own REGISTER / TOKEN_REQUEST actions and delivers every message with its
     * own RECEIVE action, so an app keeping Google's gets no token and no messages.
     */
    fun pushActionRoutes(vendor: String) = mapOf(
        "com.google.android.c2dm.intent.REGISTER" to "$vendor.android.c2dm.intent.REGISTER",
        "com.google.android.c2dm.intent.REGISTRATION" to "$vendor.android.c2dm.intent.REGISTRATION",
        "com.google.android.c2dm.intent.UNREGISTER" to "$vendor.android.c2dm.intent.UNREGISTER",
        "com.google.android.c2dm.intent.RECEIVE" to "$vendor.android.c2dm.intent.RECEIVE",
        "com.google.android.gcm.intent.SEND" to "$vendor.android.gcm.intent.SEND",
        "com.google.iid.TOKEN_REQUEST" to "$vendor.iid.TOKEN_REQUEST",
    )

    /** [pushActionRoutes] for the compatibility default [VENDOR]. */
    val PUSH_ACTION_ROUTES = pushActionRoutes(VENDOR)

    /** Whole strings in an app's code: the account type, Play services' package, its providers and permissions. */
    val STRING_ROUTES = PERMISSION_ROUTES + mapOf(
        "com.google" to VENDOR,
        "subscribedfeeds" to "$VENDOR.subscribedfeeds",
        "com.google.android.gms" to PACKAGE,
        "com.google.android.gms.auth.accounts" to "$PACKAGE.auth.accounts",
        "com.google.android.gms.chimera" to "$PACKAGE.chimera",
        "com.google.android.gms.fonts" to "$PACKAGE.fonts",
        "com.google.android.gms.phenotype" to "$PACKAGE.phenotype",
    )

    /** Content URIs, by prefix. */
    val URI_ROUTES = listOf(
        "content://com.google.android.gms.phenotype" to "content://$PACKAGE.phenotype",
        "content://com.google.android.gsf.gservices" to "content://$VENDOR.android.gsf.gservices",
        "content://com.google.settings" to "content://$VENDOR.settings",
        "content://subscribedfeeds" to "content://$VENDOR.subscribedfeeds",
    )

    /**
     * microG-RE's name for [value] under the compatibility default vendor, or null when it is not a Play
     * services name at all. Classifies a string; does not pick its final value -- each app's bytecode patch
     * resolves the real installed vendor at runtime (its extension's playServicesName), since this name may
     * need to be app.morphe's instead.
     */
    fun route(value: String): String? {
        STRING_ROUTES[value]?.let { return it }
        for ((from, to) in URI_ROUTES) if (value.startsWith(from)) return to + value.substring(from.length)
        return null
    }

    /** [value]'s name under every vendor in [VENDORS] that has one via [routesFor], preferred vendor first. */
    fun vendorTargets(value: String, routesFor: (String) -> Map<String, String>): List<String> =
        VENDORS.mapNotNull { routesFor(it)[value] }

    /**
     * Sets [element]'s [attribute] to [targets]' first value, and -- unless [guardSingle] -- inserts one
     * cloned sibling per remaining target right after it: a <uses-permission> or push <action> element can
     * name every vendor, but a single-valued guard attribute (android:permission et al.) can only take one,
     * so the manifest's half of issue #324 passes [guardSingle] true for those (the preferred vendor's only;
     * the other vendor's microG-RE then simply cannot reach the guarded component -- a hard Android limit).
     * No-op if [targets] is empty.
     */
    fun fanOutAttribute(element: Element, attribute: String, targets: List<String>, guardSingle: Boolean = false) {
        if (targets.isEmpty()) return
        element.setAttribute(attribute, targets.first())
        if (guardSingle) return
        for (extra in targets.drop(1)) {
            val clone = element.cloneNode(false) as Element
            clone.setAttribute(attribute, extra)
            element.parentNode.insertBefore(clone, element.nextSibling)
        }
    }

    /**
     * Adds the official Morphe MicroG manifest entries from the MicroG-RE README: Android 11+ package
     * visibility <queries> for app.morphe.android.gms, and the spoofed original package/signature meta-data
     * inside <application> so MicroG-RE vouches for a renamed/re-signed build.
     */
    fun addVendorManifestEntries(manifest: Document, queries: Element, application: Element, stockPackage: String, stockCertSha1: String) {
        for (pkg in PACKAGES) queries.appendChild(manifest.createElement("package").apply { setAttribute("android:name", pkg) })
        fun meta(name: String, value: String) = application.appendChild(manifest.createElement("meta-data").apply {
            setAttribute("android:name", name)
            setAttribute("android:value", value)
        })
        for (pkg in PACKAGES) {
            meta("$pkg.SPOOFED_PACKAGE_NAME", stockPackage)
            meta("$pkg.SPOOFED_PACKAGE_SIGNATURE", stockCertSha1)
        }
    }
}
