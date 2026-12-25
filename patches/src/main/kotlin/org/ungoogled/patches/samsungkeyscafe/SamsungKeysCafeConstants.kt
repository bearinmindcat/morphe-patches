package org.ungoogled.patches.samsungkeyscafe

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object SamsungKeysCafeConstants {
    /**
     * Keys Cafe, the Good Lock module that adds custom key sounds, key colors, layouts and effects to Samsung
     * Keyboard. It shares Samsung Keyboard's user id (android.uid.honeyboard) on a Galaxy phone and loads its
     * plugin services the same way Home Up loads into One UI Home: the host queries for them by intent action,
     * checked against its own package allow list (config_pluginAllowList already names
     * com.samsung.android.keyscafe), and binds in-process. From the Galaxy Store stub API (issue #170).
     */
    val COMPATIBILITY_SAMSUNG_KEYS_CAFE = Compatibility(
        name = "Keys Cafe",
        packageName = "com.samsung.android.keyscafe",
        apkFileType = ApkFileType.APK,
        appIconColor = 0x3E91FF,
        targets = listOf(
            AppTarget(version = "1.7.00.13"),
        ),
    )
}
