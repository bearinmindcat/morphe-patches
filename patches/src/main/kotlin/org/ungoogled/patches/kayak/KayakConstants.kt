package org.ungoogled.patches.kayak

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

/**
 * KAYAK and momondo are one codebase (KAYAK.com's app, `com.kayak.android.*` inside both); each store build is
 * a separate R8 run, so the patches find their way by strings and shapes, never by the obfuscated names.
 * Both ship as App Bundles (base plus ABI, density and language splits).
 */
object KayakConstants {
    val COMPATIBILITY_KAYAK = Compatibility(
        name = "KAYAK",
        packageName = "com.kayak.android",
        apkFileType = ApkFileType.APKM,
        // The launcher icon's background plate is KAYAK orange.
        appIconColor = 0xFF6421,
        targets = listOf(
            AppTarget(version = "268.1", minSdk = 32),
        ),
    )

    val COMPATIBILITY_MOMONDO = Compatibility(
        name = "momondo",
        packageName = "com.momondo.flightsearch",
        apkFileType = ApkFileType.APKM,
        // The launcher icon's background plate is momondo purple.
        appIconColor = 0x2E095E,
        targets = listOf(
            AppTarget(version = "268.1", minSdk = 29),
        ),
    )

    /** org.ungoogled.kayak, the runtime half (extensions/kayak). */
    const val KAYAK_EXTENSION = "extensions/kayak.mpe"
}
