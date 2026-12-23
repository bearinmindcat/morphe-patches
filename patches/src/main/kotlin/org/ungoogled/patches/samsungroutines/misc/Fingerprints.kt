package org.ungoogled.patches.samsungroutines.misc

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags

/** The app's Application.onCreate (com.samsung.android.app.routines.Routine), run in each of its processes. */
internal object ApplicationOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/samsung/android/app/routines/Routine;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(string("onCreate: start >>> ")),
)

/** Shows or hides the launcher icon (and the One UI Finder entry, the other way round), from a setting off by default. */
internal object LauncherIconToggleFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Landroid/content/Context;", "Z"),
    filters = listOf(
        string("com.samsung.android.app.routines.ui.main.RoutineLaunchActivityDummy"),
        string("com.samsung.android.app.routines.ui.main.RoutineFinderActivity"),
    ),
)

/** The main screen (Modes / Routines / Discover tabs). */
internal object MainScreenOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/samsung/android/app/routines/ui/main/RoutineMainTabActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

/** The "Wi-Fi network" condition's check: is the phone on (or off) one of the chosen networks. */
internal object WifiNetworkConditionFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(string("getActiveNetworkWifiInfo: WiFi manager connection info is null")),
)

/**
 * SupportStateChecker's launcher for a condition's "is this supported on this phone" check (the only method
 * anywhere taking exactly a Context and a ConditionMeta and returning an int).
 */
internal object ConditionSupportCheckFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "Lcom/samsung/android/app/routines/datamodel/data/ConditionMeta;"),
)

/** The action counterpart of ConditionSupportCheckFingerprint. */
internal object ActionSupportCheckFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "Lcom/samsung/android/app/routines/datamodel/data/ActionMeta;"),
)
