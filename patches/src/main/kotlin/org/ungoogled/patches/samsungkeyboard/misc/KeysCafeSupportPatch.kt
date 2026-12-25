package org.ungoogled.patches.samsungkeyboard.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import org.ungoogled.patches.samsungkeyboard.SamsungKeyboardConstants.COMPATIBILITY_SAMSUNG_KEYBOARD

/**
 * The user id Keys Cafe's own "Enable non-One UI ROM support" patch gives it (see
 * samsungkeyscafe/misc/EnableNonOneUiPatch.kt); kept in sync by hand, since the two apps are patched separately.
 */
internal const val KEYS_CAFE_SHARED_UID = "org.ungoogled.keyscafe.plugin.uid"

/**
 * Keys Cafe loads its plugin services into the keyboard's own process (see Keys Cafe's "Enable non-One UI ROM
 * support"), which finds and starts them regardless of this patch (they are exported, guarded by the keyboard's
 * own PLUGIN permission, which Morphe's shared signing key grants automatically). But the loaded plugin code then
 * opens its own SQLite databases (key sounds, colors, the "Herb" diet settings) under Keys Cafe's private data
 * directory, and without a shared user id the keyboard's process has no Linux permission to read or write there --
 * the settings fail to load or save, silently (Keys Cafe logs the failure and the keyboard falls back to not
 * using it). Sharing a user id with Keys Cafe fixes that, the same way the keyboard's own system build always has.
 * The same shared user id is also what lets SystemAccess's Settings.Global reads here see the switches Keys Cafe's
 * own LocalSettings had to keep in a file instead of Android's table (WRITE_SECURE_SETTINGS; see
 * samsungkeyscafe/misc/LocalSettingsPatch.kt) -- without it the keyboard would read Android's table, which that
 * write never actually reached, and never see the layout the user picked.
 * Off by default (it only matters once Keys Cafe is installed too, and every other app keeps this APK's own,
 * dedicated user id), and listed with a key so it is only offered where it can do anything.
 */
@Suppress("unused")
val keysCafeSupportPatch = resourcePatch(
    name = "Keys Cafe support",
    description = "Keys Cafe needs this for its key sounds, colors and effects; changes the keyboard's user id, " +
        "so uninstall it first if it's already installed (losing its data).",
    default = false,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYBOARD)
    dependsOn(enableNonOneUiPatch, changePackageNamePatch)

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            if (root.hasAttribute("android:sharedUserId")) throw PatchException("the keyboard already has a shared user id")
            root.setAttribute("android:sharedUserId", KEYS_CAFE_SHARED_UID)
        }
    }
}
