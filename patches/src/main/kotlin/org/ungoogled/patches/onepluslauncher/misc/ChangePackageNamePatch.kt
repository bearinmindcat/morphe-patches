package org.ungoogled.patches.onepluslauncher.misc

import org.ungoogled.patches.coloros.colorOsChangePackageNamePatch
import org.ungoogled.patches.onepluslauncher.OnePlusLauncherConstants.COMPATIBILITY_ONEPLUS_LAUNCHER

/**
 * Installs the port next to a real OnePlus phone's own OxygenOS 11 launcher, which is also "net.oneplus.launcher"
 * (issue #344); see colorOsChangePackageNamePatch.
 */
@Suppress("unused")
val changePackageNamePatch = colorOsChangePackageNamePatch(
    compatibility = COMPATIBILITY_ONEPLUS_LAUNCHER,
    stock = "net.oneplus.launcher",
    defaultName = "org.ungoogled.onepluslauncher",
    appName = "OnePlus Launcher (OxygenOS 11)",
    dependencies = listOf(enableNonOxygenOsPatch),
    // Measured against 5.2.66: 23 provider authorities of its own.
    minimumAuthorities = 15,
)
