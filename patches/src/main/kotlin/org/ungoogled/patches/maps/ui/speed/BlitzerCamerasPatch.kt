package org.ungoogled.patches.maps.ui.speed

import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS

@Suppress("unused")
val blitzerCamerasPatch = bytecodePatch(
    name = "Blitzer.de cameras",
    description = "Puts live mobile speed traps, police checks and (optionally) fixed cameras from Blitzer.de on the " +
        "map, and chimes and shows a note when one is coming up ahead, while navigating or just driving with Maps " +
        "open. Off until turned on in Waze & external data source, a row on the account sheet, because it downloads " +
        "the cameras near you from Blitzer.de's server (Atudo), over the same area as the speed cameras, every 10 minutes.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // Downloads, location, alerts and pins are the speed cameras' (SpeedCameras), as a third layer.
    dependsOn(speedCamerasPatch)

    execute {
        markPatched("blitzerCamerasPatched")
    }
}
