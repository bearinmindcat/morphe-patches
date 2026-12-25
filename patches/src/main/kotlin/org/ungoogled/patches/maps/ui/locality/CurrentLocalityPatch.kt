package org.ungoogled.patches.maps.ui.locality

import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.maps.ui.navzoom.navigationCameraHookPatch
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS

@Suppress("unused")
val currentLocalityPatch = bytecodePatch(
    name = "Current locality",
    description = "Shows the city, county & state near the speedometer while navigating, reverse-geocoded " +
        "from GPS with Android's own Geocoder; off until turned on in Customization.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // Guidance start/end come from the navigation camera hook; the label (Locality, in the
    // extension) is drawn above the speed badge the same way the nav zoom tiles are.
    dependsOn(sharedExtensionPatch, navigationCameraHookPatch)

    execute {
        markPatched("localityPatched")
    }
}
