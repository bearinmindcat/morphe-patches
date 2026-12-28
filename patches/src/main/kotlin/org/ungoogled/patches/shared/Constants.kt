package org.ungoogled.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    /**
     * Google Maps ships as an App Bundle — `base.apk` plus `split_config.<abi>`,
     * `split_config.<density>` and language splits — so the file users need from
     * ApkMirror is an APKM, not a bare APK. The splits are not optional: native
     * code and most resources live in them, not in `base.apk`.
     *
     * Every patch here is pinned to one exact version. The classes these patches
     * target are R8-obfuscated, and R8 renames them on every build, so a patch
     * derived against one build cannot be assumed to work on anything else.
     * Fingerprints are written to survive that where possible, but the version
     * is still declared explicitly rather than as `null`.
     */
    val COMPATIBILITY_MAPS = Compatibility(
        name = "Google Maps",
        packageName = "com.google.android.apps.maps",
        apkFileType = ApkFileType.APKM,
        // The launcher icon's background plate is white.
        appIconColor = 0xFFFFFF,
        targets = listOf(
            AppTarget(version = "26.44.06.1006895251", minSdk = 29),
            AppTarget(version = "26.49.01.1032234246", minSdk = 29),
        ),
    )

    /**
     * AllTrails also ships as an App Bundle (`base.apk` plus ABI, density and
     * language splits); its native libraries live in the ABI split. Pinned to one
     * version for the same reason as Maps: R8 renames the classes every build.
     */
    val COMPATIBILITY_ALLTRAILS = Compatibility(
        name = "AllTrails",
        packageName = "com.alltrails.alltrails",
        apkFileType = ApkFileType.APKM,
        // The launcher icon's background plate is Denali's brand onyx.
        appIconColor = 0x161F13,
        targets = listOf(
            AppTarget(version = "26.3.20"),
        ),
    )

    /**
     * Tripadvisor ships as a split bundle (base plus an ABI and a density split); APKMirror's own
     * page is Cloudflare-blocked, so this is pinned to the APKPure XAPK build. Most of the app
     * keeps readable `com.tripadvisor.android.*` package and class names (no R8 renaming at the
     * class level), but some modules -- the ad SDK glue among them -- are merged/renamed into
     * `defpackage`, so those patches still fingerprint by string rather than by class name.
     */
    val COMPATIBILITY_TRIPADVISOR = Compatibility(
        name = "Tripadvisor",
        packageName = "com.tripadvisor.tripadvisor",
        apkFileType = ApkFileType.XAPK,
        // The launcher icon's background plate is Tripadvisor's owl green.
        appIconColor = 0x00EB5B,
        targets = listOf(
            AppTarget(version = "70.6", minSdk = 32),
        ),
    )

    /**
     * Hotels.com ships as a split bundle (base plus an ABI and a density split). It is built from
     * the same Expedia Group codebase as Expedia, Vrbo, Orbitz and Travelocity -- its classes are
     * `com.expedia.bookings.*` / `com.eg.shareduicomponents.*` throughout, repackaged under
     * `com.hcom.android` -- but only this app's APK could be obtained and verified, so patches are
     * only declared compatible with it.
     */
    val COMPATIBILITY_HOTELSCOM = Compatibility(
        name = "Hotels.com",
        packageName = "com.hcom.android",
        apkFileType = ApkFileType.XAPK,
        // The launcher icon's background plate is Hotels.com's brand red.
        appIconColor = 0xE91401,
        targets = listOf(
            AppTarget(version = "2026.47.1", minSdk = 32),
        ),
    )

    /**
     * Hostelworld ships as an App Bundle (base.apk plus density splits only — a single
     * base.apk already carries every ABI's native libraries). Its own `com.hostelworld.app.*`
     * classes keep real names (not R8-renamed at the class level, likely to keep Moshi's
     * reflection-based JSON adapters working); the few helper/presenter classes this bundle
     * touches (`hy.j`, `za0.*`, `ab0.b0`, `sb0.q`, ...) are still short-package R8 output and
     * are fingerprinted by parameter/return-type structure or by a call to a stable, real
     * domain-model getter, not by their one-letter names.
     */
    val COMPATIBILITY_HOSTELWORLD = Compatibility(
        name = "Hostelworld",
        packageName = "com.hostelworld.app",
        apkFileType = ApkFileType.APKM,
        // The launcher icon's background plate is Hostelworld's brand orange.
        appIconColor = 0xF05420,
        targets = listOf(
            AppTarget(version = "9.112.1", minSdk = 23),
        ),
    )
}
