package org.ungoogled.patches.coloroslauncher.misc

import org.ungoogled.patches.coloros.colorOsChangePackageNamePatch
import org.ungoogled.patches.coloroslauncher.ColorOsLauncherConstants.COMPATIBILITY_COLOROS_LAUNCHER

/**
 * Installs the port next to the phone's own system launcher on an OPPO, realme or OnePlus phone, where it is also
 * "com.android.launcher" (issue #344); see colorOsChangePackageNamePatch.
 */
@Suppress("unused")
val changePackageNamePatch = colorOsChangePackageNamePatch(
    compatibility = COMPATIBILITY_COLOROS_LAUNCHER,
    stock = "com.android.launcher",
    defaultName = "org.ungoogled.coloroslauncher",
    appName = "OnePlus System Launcher",
    dependencies = listOf(enableNonColorOsPatch),
    // Measured against 15.6.24: 17 provider authorities of its own.
    minimumAuthorities = 10,
)
