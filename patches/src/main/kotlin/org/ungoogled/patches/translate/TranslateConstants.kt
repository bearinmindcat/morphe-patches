package org.ungoogled.patches.translate

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object TranslateConstants {
    const val TRANSLATE_EXTENSION = "extensions/translate.mpe"

    /**
     * Google Translate from the Play Store: one APK per ABI (APKMirror's arm64-v8a / x86_64 variants share the same
     * code). The patches find what they touch by strings, un-obfuscated names and shapes, since every build renames
     * the obfuscated classes; each listed version has been checked.
     */
    val COMPATIBILITY_TRANSLATE = Compatibility(
        name = "Google Translate",
        packageName = "com.google.android.apps.translate",
        apkFileType = ApkFileType.APK,
        // The launcher icon's background plate is white.
        appIconColor = 0xFFFFFF,
        targets = listOf(
            AppTarget(version = "10.44.66.1019099605.2-release"),
        ),
    )
}
