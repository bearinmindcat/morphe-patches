package org.ungoogled.patches.tiktok

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object TikTokConstants {
    /**
     * TikTok (musical.ly). Pinned to the exact version HushFeed's patches target, so both bundles can be applied to
     * the same APK in one Morphe run.
     */
    val COMPATIBILITY_TIKTOK = Compatibility(
        name = "TikTok",
        packageName = "com.zhiliaoapp.musically",
        apkFileType = ApkFileType.APK,
        appIconColor = 0xFE2C55,
        targets = listOf(
            AppTarget(version = "48.3.3"),
        ),
    )
}
