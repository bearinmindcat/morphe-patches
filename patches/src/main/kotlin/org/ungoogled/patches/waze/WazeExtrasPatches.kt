package org.ungoogled.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.floatOption
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import org.ungoogled.patches.waze.WazeConstants.COMPATIBILITY_WAZE

// Waze's own server decides these per country and per experiment; each patch keeps its values
// after every sync (see wazeConfigOverridesPatch). They are the settings the old "Waze mod"
// preferences files changed -- those files are no longer read by Waze 5.24.

/** Waze's own ad server ("Advil") is asked for ads with the page they are for. */
private const val ADVIL_REQUEST = "Lcom/waze/jni/protos/AdvilRequest;"

@Suppress("unused")
val wazeHideAdsPatch = bytecodePatch(
    name = "Hide ads",
    description = "Removes sponsored pins, stop ads and ad tracking.",
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        // The page an ad is requested for is blank while Hide ads is switched on, so Waze's ad server has
        // nothing to answer. The getter is `iget-object p0, p0, ->pageUrl_; return-object p0` on one
        // register; the field's value goes through Customization.pageUrl on its way out.
        val pageUrl = mutableClassDefBy(ADVIL_REQUEST).methods.singleOrNull {
            it.name == "getPageUrl" && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;"
        } ?: throw PatchException("$ADVIL_REQUEST.getPageUrl() not found")
        val getter = pageUrl.implementation!!.instructions.toList()
        if (getter.size != 2 || getter[0].opcode != Opcode.IGET_OBJECT || getter[1].opcode != Opcode.RETURN_OBJECT) {
            throw PatchException("$ADVIL_REQUEST.getPageUrl() is not a plain getter any more")
        }
        val url = (getter[1] as OneRegisterInstruction).registerA
        pageUrl.addInstructions(
            1,
            """
                invoke-static { v$url }, $WAZE_CUSTOMIZATION->pageUrl(Ljava/lang/String;)Ljava/lang/String;
                move-result-object v$url
            """,
        )

        keepWazeConfig("hideAds", "CONFIG_VALUE_GOOGLE_ADS_FEATURE_ENABLED", false)
        keepWazeConfig("hideAds", "CONFIG_VALUE_GOOGLE_ADS_IN_CAR_ENABLED", false)
        keepWazeConfig("hideAds", "CONFIG_VALUE_GOOGLE_ADS_DISCOVERY_PINS_ENABLED", false)
        keepWazeConfig("hideAds", "CONFIG_VALUE_GOOGLE_ADS_MAX_CONCURRENT_PINS", 0)
        keepWazeConfig("hideAds", "CONFIG_VALUE_GOOGLE_ADS_IN_CAR_MAX_CONCURRENT_PINS", 0)
        // A stopped car is shown a "takeover" ad at most this often: about once a lifetime.
        keepWazeConfig("hideAds", "CONFIG_VALUE_ZSPEED_MIN_TAKEOVER_REQUEST_INTERVAL_SEC", 2_000_000_000)
        keepWazeConfig("hideAds", "CONFIG_VALUE_ADS_INVENTORY_PREDICTION_ENABLED", false)
        keepWazeConfig("hideAds", "CONFIG_VALUE_AD_EVENTS_FEATURE_ENABLED", false)
        keepWazeConfig("hideAds", "CONFIG_VALUE_ADS_ALLOW_PROFILE_TARGETING_DEFAULT", false)
        keepWazeConfig("hideAds", "CONFIG_VALUE_ADS_ALLOW_PROFILE_TARGETING", false)
        // Partner pins and coupons ("external POIs"), and the promotional splash screens Waze's
        // server can switch on at start (OFF, EVERY_COLD_START or DAILY).
        keepWazeConfig("hideAds", "CONFIG_VALUE_EXTERNALPOI_MAX_POIS_DISPLAY", 0)
        keepWazeConfig("hideAds", "CONFIG_VALUE_APP_LAUNCH_DYNAMIC_SPLASH_SCREEN_SHOW_FREQUENCY", "OFF")
    }
}

@Suppress("unused")
val wazeNoGoogleAssistantPatch = bytecodePatch(
    name = "No Google Assistant",
    description = "Removes Google Assistant from Waze.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        keepWazeConfig("noAssistant", "CONFIG_VALUE_GOOGLE_ASSISTANT_WAZE_FEATURE_ENABLED", false)
    }
}

@Suppress("unused")
val wazeNoAiReportingPatch = bytecodePatch(
    name = "No AI reporting",
    description = "Turns off Gemini voice reporting.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        for (name in listOf(
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_IN_CAR_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_AGENT_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_ACTIVATION_DIALOG_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_FTE_TOOLTIP_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_BUTTON_EDUCATION_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_REPORT_MENU_ONBOARDING_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_NON_FTE_HINT_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_REPORT_BUTTON_FTE_HINT_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_REPORT_MENU_FTE_HINT_ENABLED",
            "CONFIG_VALUE_REPORTING_CONVERSATIONAL_REPORTING_AGENT_FTE_HINT_ENABLED",
        )) keepWazeConfig("noAiReporting", name, false)
    }
}

/**
 * MoodManager.canSetMood(Context, String): whether the user has earned a mood -- MoodManager's only method
 * taking a Context and a mood name and answering yes or no. Waze 5.26 renamed it.
 */
private object CanSetMoodFingerprint : Fingerprint(
    definingClass = "Lcom/waze/MoodManager;",
    returnType = "Z",
    parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;"),
)

@Suppress("unused")
val wazeAllMoodsPatch = bytecodePatch(
    name = "All moods",
    description = "Unlocks every mood, beta ones too.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        keepWazeConfig("allMoods", "CONFIG_VALUE_MOODS_BETA_ENABLED", true)
        // Every mood may be set while All moods is switched on; Waze's own check otherwise.
        CanSetMoodFingerprint.method.apply {
            addInstructionsWithLabels(
                0,
                """
                    const-string v0, "allMoods"
                    invoke-static { v0 }, $WAZE_CUSTOMIZATION->on(Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :waze_check
                    return v0
                """,
                ExternalLabel("waze_check", implementation!!.instructions.first()),
            )
        }
    }
}

@Suppress("unused")
val wazeReportSpeedLimitPatch = bytecodePatch(
    name = "Report speed limit",
    description = "Lets you correct speed limits from the speedometer (unverified).",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        keepWazeConfig("reportSpeedLimit", "CONFIG_VALUE_MAP_SPEEDOMETER_SPEED_LIMIT_OVERRIDE_ENABLED", true)
    }
}

@Suppress("unused")
val wazeSpeedCamerasEverywherePatch = bytecodePatch(
    name = "Speed cameras everywhere",
    description = "Camera and police alerts in every country. Camera warnings are illegal in some.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        keepWazeConfig("camerasEverywhere", "CONFIG_VALUE_ALERTS_ENABLE_ENFORCEMENT_ALERTS", true)
        keepWazeConfig("camerasEverywhere", "CONFIG_VALUE_ALERTS_ENABLE_ENFORCEMENT_POLICE", "yes")
    }
}

@Suppress("unused")
val wazeCameraSoundAnySpeedPatch = bytecodePatch(
    name = "Speed camera sound at any speed",
    description = "Plays the camera sound even when you are not speeding.",
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    execute {
        keepWazeConfig("cameraSoundAnySpeed", "CONFIG_VALUE_ALERTS_PLAY_SPEED_CAMERA_SOUND_BELOW_SPEED_LIMIT", true)
    }
}

@Suppress("unused")
val wazeAlertDistancesPatch = bytecodePatch(
    name = "Alert distances",
    description = "How early each alert is announced.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    val police by intOption(key = "police", default = 1000, title = "Police", description = "Waze: 600 to 900 m.")
    val cameras by intOption(key = "cameras", default = 1000, title = "Speed cameras", description = "Every kind of camera. Waze: 400 to 900 m.")
    val hazard by intOption(key = "hazard", default = 500, title = "Hazards", description = "Waze: 600 to 900 m.")
    val accident by intOption(key = "accident", default = 2000, title = "Crashes", description = "Waze: 600 m.")
    val traffic by intOption(key = "traffic", default = 3000, title = "Traffic jams", description = "Waze: 600 m.")
    val streets by intOption(key = "streets", default = 700, title = "Enforcement zones on streets", description = "Where Waze shows zones, not cameras. Waze: 500 m.")
    val highways by intOption(key = "highways", default = 900, title = "Enforcement zones on highways", description = "Where Waze shows zones, not cameras. Waze: 1000 m.")
    val freeways by intOption(key = "freeways", default = 1200, title = "Enforcement zones on freeways", description = "Where Waze shows zones, not cameras. Waze: 2000 m.")
    val blockedLane by intOption(key = "blockedLane", default = 1000, title = "Blocked lanes", description = "Waze: 400 m.")
    val between by intOption(key = "between", default = 200, title = "Least distance between two alerts", description = "Waze: 300 m.")
    val speedDecrease by intOption(key = "speedDecrease", default = 1000, title = "Reduced speed ahead", description = "Waze: 1000 m.")
    val averageSpeedZones by intOption(key = "averageSpeedZones", default = 600, title = "Average speed zones", description = "Waze: 600 m.")
    // Issue #305: scale Waze's own distance for every alert instead of replacing it with one of the fixed
    // numbers above -- Customization.effectiveValue reads this mode and multiplies Customization.wazeDefault
    // (Waze's compile-time default, the same number the "off" path already gives back) by the factor below.
    val distanceMode by stringOption(
        key = "distanceMode",
        default = "fixed",
        values = mapOf("Fixed distance" to "fixed", "Multiplier" to "multiplier"),
        title = "Distance mode",
        description = "Multiplier scales Waze's own distance for every alert; fixed uses the numbers above.",
        required = true,
    )
    val multiplier by floatOption(
        key = "multiplier",
        default = 1.5f,
        title = "Multiplier",
        description = "Only used in Multiplier mode. 1.0 leaves Waze's own distance unchanged.",
        required = true,
    )

    execute {
        val multiplierHundredths = Math.round(multiplier!! * 100)
        if (multiplierHundredths !in 10..1000) throw PatchException("the multiplier must be 0.1 to 10.0")
        // Issue #328: declareWazeToggle must run before any declareWazeValue for this feature -- it detects
        // "already declared" by scanning uaDeclared() for a matching const-string, and these two value
        // declarations run before any keepWazeConfig() call below (keepWazeConfig calls declareWazeToggle
        // itself, but only after its own declareWazeValue), so without this line Customization never saw
        // "alertDistances" as declared: the whole Alert distances row (switch and all its sub-values)
        // silently vanished from the Customization screen, even though the values kept applying underneath.
        declareWazeToggle("alertDistances")
        declareWazeValue("alertDistances", "ALERT_DISTANCE_MODE", distanceMode!!)
        declareWazeValue("alertDistances", "ALERT_DISTANCE_MULTIPLIER", multiplierHundredths)
        police?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_POLICE_ALERT_DISTANCE_METERS", it) }
        // Waze's camera alerts (speed, red light, average speed, ...) all use its general alert distance; the
        // three enforcement distances below are only for countries where Waze turns cameras into zones.
        cameras?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_ALERTER_ALERT_DISTANCE", it) }
        blockedLane?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_BLOCKED_LANE_ALERT_DISTANCE", it) }
        between?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_DISTANCE_BETWEEN_ALERTS", it) }
        hazard?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_HAZARD_ALERT_DISTANCE_METERS", it) }
        accident?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_ACCIDENT_ALERT_DISTANCE_METERS", it) }
        traffic?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_HEAVY_TRAFFIC_ALERT_DISTANCE_METERS", it) }
        streets?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_ENFORCEMENT_ALERTS_DISTANCE_STREETS", it) }
        highways?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_ENFORCEMENT_ALERTS_DISTANCE_HIGHWAY", it) }
        freeways?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_ENFORCEMENT_ALERTS_DISTANCE_FREEWAY", it) }
        // Issue #157: "Reduced speed ahead" (speed limit decrease alerts) and average speed zones (enforcement zones
        // of Waze's insights) have distances of their own, apart from the camera distance above.
        speedDecrease?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_SPEED_LIMIT_DECREASE_ALERT_DISTANCE_METERS", it) }
        // Issue #339: this used to keep CONFIG_VALUE_INSIGHTS_INFRA_ENFORCEMENT_ZONE_APPROACH_DISTANCE (compile
        // default 200, per lambda$static$1614 in ConfigValues) -- that id has no Java reader anywhere but a debug
        // config dump (com.waze.config.cw's diagnostic list), so it never did anything. The real gate is
        // com.waze.ao.b.n.i(): a segment insight (com.waze.ao.a.a.e, which average-speed/"enforcement" zones are)
        // only leaves its "detected but held off" state once its remaining distance is <= the approaching distance
        // read by com.waze.main_screen.j.b.a() -- CONFIG_VALUE_INSIGHTS_INFRA_SEGMENT_APPROACHING_DISTANCE_METERS
        // (compile default 600, lambda$static$1585 -- the exact number the zone alert always stayed at).
        averageSpeedZones?.let { keepWazeConfig("alertDistances", "CONFIG_VALUE_INSIGHTS_INFRA_SEGMENT_APPROACHING_DISTANCE_METERS", it) }
        // Waze's server turns this on (issue #157): then an alert comes only as far ahead as the car drives in
        // 22 s (30 s for police; at least 200 m), so longer distances never showed. Off, the distances hold.
        keepWazeConfig("alertDistances", "CONFIG_VALUE_ALERTS_MAX_TRIGGER_TIME_ENABLED", false)
    }
}

@Suppress("unused")
val wazeSpeedLimitSignPatch = bytecodePatch(
    name = "Speed limit sign",
    description = "One speed limit sign style in every country.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    val style by stringOption(
        key = "style",
        default = "us",
        values = mapOf("US (white rectangle)" to "us", "World (red circle)" to "world"),
        title = "Sign style",
        description = "Waze picks by country.",
        required = true,
    )

    execute {
        keepWazeConfig("speedLimitSign", "CONFIG_VALUE_MAP_SPEEDOMETER_STYLE", style!!)
    }
}

@Suppress("unused")
val wazeNavigationDistancesPatch = bytecodePatch(
    name = "Navigation distances",
    description = "Android Auto heads-up distances and the traffic bar threshold.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeConfigOverridesPatch)

    val headsUp by intOption(key = "headsUp", default = 1200, title = "Android Auto heads-up, normal roads (m)", description = "Waze: 200 m.")
    val headsUpFreeway by intOption(key = "headsUpFreeway", default = 1300, title = "Android Auto heads-up, freeways (m)", description = "Waze: 500 m.")
    val trafficBar by intOption(key = "trafficBar", default = 180, title = "Traffic bar: time in traffic (s)", description = "Waze: 360 s.")

    execute {
        headsUp?.let { keepWazeConfig("navigationDistances", "CONFIG_VALUE_ANDROID_AUTO_HEADS_UP_DISTANCE_NORMAL", it) }
        headsUpFreeway?.let { keepWazeConfig("navigationDistances", "CONFIG_VALUE_ANDROID_AUTO_HEADS_UP_DISTANCE_FREEWAY", it) }
        trafficBar?.let { keepWazeConfig("navigationDistances", "CONFIG_VALUE_TRAFFIC_BAR_MIN_TIME_IN_TRAFFIC_SECONDS", it) }
    }
}

/**
 * LocationSensorListener.canUseLocation(Context): the location permission AND the phone's location switch. Waze
 * asks it as it starts, when the map is up and after its location screen, and stops at "To use Waze, turn on
 * device location" while it says no. A JNI class, so the names survive.
 */
private object CanUseLocationFingerprint : Fingerprint(
    definingClass = "Lcom/waze/location/LocationSensorListener;",
    name = "canUseLocation",
    returnType = "Z",
    parameters = listOf("Landroid/content/Context;"),
)

@Suppress("unused")
val wazeNoLocationGatePatch = bytecodePatch(
    name = "Open without device location",
    description = "Opens Waze with location off and uses it once it is on. Still needs the location permission.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    dependsOn(wazeCustomizationPatch)

    execute {
        declareWazeToggle("noLocationGate")
        // While switched on, only the permission counts; Waze's own check otherwise.
        CanUseLocationFingerprint.method.apply {
            if (implementation!!.registerCount - 1 < 1) throw PatchException("canUseLocation has no free register")
            addInstructionsWithLabels(
                0,
                """
                    const-string v0, "noLocationGate"
                    invoke-static { v0 }, $WAZE_CUSTOMIZATION->on(Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :waze_check
                    invoke-static { p0 }, Lcom/waze/location/LocationSensorListener;->permissionsMissing(Landroid/content/Context;)Z
                    move-result v0
                    xor-int/lit8 v0, v0, 0x1
                    return v0
                """,
                ExternalLabel("waze_check", implementation!!.instructions.first()),
            )
        }
    }
}
