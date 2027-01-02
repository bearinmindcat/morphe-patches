package org.ungoogled.patches.waze

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object WazeConstants {
    /**
     * Waze from the Play Store: `base.apk` plus ABI, density and language splits. The
     * patches find what they touch by strings, JNI names and shapes, since every build
     * renames the obfuscated classes; each listed version has been checked.
     */
    val COMPATIBILITY_WAZE = Compatibility(
        name = "Waze",
        packageName = "com.waze",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0x33CCFF,
        targets = listOf(
            AppTarget(version = "5.27.5.0"),
            AppTarget(version = "5.27.0.1"),
            AppTarget(version = "5.26.90.901"),
            AppTarget(version = "5.26.5.0"),
            AppTarget(version = "5.24.5.0"),
        ),
    )

    /**
     * The drive-time floating button column ("ButtonPack": share, audio player, sound, ...) is new in 5.27.5.0 --
     * it does not exist yet in any older target (checked: 5.24.5.0, 5.26.5.0, 5.26.90.901, 5.27.0.1 have no
     * `com.waze.main_screen.button_pack` package at all). Patches that touch it only target this one version.
     */
    val COMPATIBILITY_WAZE_BUTTON_PACK = Compatibility(
        name = "Waze",
        packageName = "com.waze",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0x33CCFF,
        targets = listOf(
            AppTarget(version = "5.27.5.0"),
        ),
    )
}
