package org.ungoogled.patches.kayak

import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_KAYAK
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_MOMONDO
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION

/**
 * KAYAK's own switch for this: partner sites ("View deal", "Go to site") open in a browser tab (Custom Tab)
 * instead of KAYAK's web view, which injects KAYAK's page-reading script into them. Sign-in, KAYAK's own
 * checkout and KAYAK's account pages stay in the app.
 */
@Suppress("unused")
val openLinksInBrowserPatch = bytecodePatch(
    name = "Open links in browser",
    description = "Opens partner sites in a browser tab instead of the in-app web view.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_KAYAK, COMPATIBILITY_MOMONDO)
    dependsOn(featureFlagsHookPatch)
    extendWith(KAYAK_EXTENSION)

    execute {
        overrideFeatures("browserTabs")
    }
}
