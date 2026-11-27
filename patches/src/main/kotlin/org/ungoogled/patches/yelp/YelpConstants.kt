package org.ungoogled.patches.yelp

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object YelpConstants {
    /**
     * Yelp from the Play Store: `base.apk` plus ABI, density and language splits. R8 renames most of Yelp's
     * classes every build, so the patches find what they touch by JSON keys, log lines, native method names and
     * the class names Yelp keeps; each listed version has been checked.
     */
    val COMPATIBILITY_YELP = Compatibility(
        name = "Yelp",
        packageName = "com.yelp.android",
        apkFileType = ApkFileType.APKM,
        // The launcher icon's background plate is a red gradient.
        appIconColor = 0xFE2E4C,
        targets = listOf(
            AppTarget(version = "26.47.0-28264703"),
        ),
    )

    /** org.ungoogled.yelp, the runtime half (extensions/yelp). */
    const val YELP_EXTENSION = "extensions/yelp.mpe"
}
