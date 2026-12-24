package org.ungoogled.patches.shared

import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * The names microG-RE (MicroG-RE / ReVanced GmsCore, also called Morphe MicroG) serves Google Play services
 * under, shared by every app's "Add microG-RE support": microG-RE installs as its own package with its own
 * authorities and permissions, so each Play services name an app uses is pointed at microG-RE's. Bind actions
 * stay as they are: microG-RE answers Google's own actions, except for push ([PUSH_ACTION_ROUTES]).
 *
 * MicroG-RE 8.0.0-dev.1 renamed its basePackageName from "app.revanced" to "app.morphe" (issue #324); both are
 * in real use (7.6.x still ships as app.revanced), so a patched app looks for either at runtime -- app.morphe
 * first -- instead of one baked in at patch time. [route]/[PERMISSION_ROUTES]/[PUSH_ACTION_ROUTES] stay keyed
 * by the compatibility default [VENDOR] for call sites that only need to know whether a string is a Play
 * services name at all (its target vendor is decided at runtime, in each app's extension); [permissionRoutes]/
 * [pushActionRoutes] take an explicit vendor, for the manifest, which must declare both -- a <uses-permission>
 * or push <action> naming a permission nobody holds is simply never granted or matched, not a parse error.
 */
object MicrogRe {
    /** basePackageName values microG-RE has shipped under, preferred (newest) first. */
    val VENDORS = listOf("app.morphe", "app.revanced")

    /** [VENDORS]' installed package names. */
    val PACKAGES = VENDORS.map { "$it.android.gms" }

    /** The package microG installs as under the compatibility default; MicroG-RE and ReVanced GmsCore both
     * used it through 7.6.x. Kept for code that only needs one vendor's shape of a name (detecting whether a
     * string is a Play services name at all, say); the manifest and each app's runtime extension cover both. */
    const val PACKAGE = "app.revanced.android.gms"
    const val VENDOR = "app.revanced"
    const val C2DM = "$VENDOR.android.c2dm"

    /** Play services permissions microG declares under its own names, for [vendor]. */
    fun permissionRoutes(vendor: String) = mapOf(
        "com.google.android.c2dm.permission.RECEIVE" to "$vendor.android.c2dm.permission.RECEIVE",
        "com.google.android.c2dm.permission.SEND" to "$vendor.android.c2dm.permission.SEND",
        "com.google.android.providers.gsf.permission.READ_GSERVICES" to "$vendor.android.providers.gsf.permission.READ_GSERVICES",
        "com.google.android.gms.permission.CAR_SPEED" to "$vendor.android.gms.permission.CAR_SPEED",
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
     * Adds Android 11+ package-visibility <queries> entries and the manifest meta-data telling microG-RE whom
     * to vouch for ([stockPackage]/[stockCertSha1]), for every vendor in [PACKAGES] (issue #324): a build
     * declares both, so whichever microG-RE the person has installed finds the keys it reads under its own
     * basePackageName.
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
            meta("$pkg.MICROG_PACKAGE_NAME", pkg)
        }
        for (vendor in VENDORS) meta("$vendor.MICROG_PACKAGE_NAME", "$vendor.android.gms")
    }
}
