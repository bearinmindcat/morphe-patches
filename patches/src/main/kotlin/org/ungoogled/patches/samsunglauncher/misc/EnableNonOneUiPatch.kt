package org.ungoogled.patches.samsunglauncher.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.ungoogled.patches.coloroslauncher.misc.redirectHiddenMembers
import org.ungoogled.patches.samsung.convertSprDrawables
import org.ungoogled.patches.samsung.redirectCalls
import org.ungoogled.patches.samsung.redirectOneUiMembers
import org.ungoogled.patches.samsung.redirectSystemServices
import org.ungoogled.patches.samsunglauncher.HIDDEN_CONSTRUCTORS
import org.ungoogled.patches.samsunglauncher.HIDDEN_CONSTRUCTORS_16_17
import org.ungoogled.patches.samsunglauncher.HIDDEN_MEMBERS
import org.ungoogled.patches.samsunglauncher.HIDDEN_MEMBERS_16_17
import org.ungoogled.patches.samsunglauncher.SamsungLauncherConstants.COMPATIBILITY_SAMSUNG_LAUNCHER
import org.ungoogled.patches.samsunglauncher.v16.HIDDEN_CONSTRUCTORS as V16_HIDDEN_CONSTRUCTORS
import org.ungoogled.patches.samsunglauncher.v16.HIDDEN_MEMBERS as V16_HIDDEN_MEMBERS
import org.ungoogled.patches.samsunglauncher.v16.HIDDEN_SUPERCLASSES as V16_HIDDEN_SUPERCLASSES
import org.ungoogled.patches.samsunglauncher.v151.HIDDEN_CONSTRUCTORS as V151_HIDDEN_CONSTRUCTORS
import org.ungoogled.patches.samsunglauncher.v151.HIDDEN_MEMBERS as V151_HIDDEN_MEMBERS
import org.ungoogled.patches.samsunglauncher.v151.HIDDEN_SUPERCLASSES as V151_HIDDEN_SUPERCLASSES
import org.ungoogled.patches.shared.redirectNewerJavaCalls
import org.ungoogled.patches.shared.supportedVersionCheck
import org.w3c.dom.Element

internal const val SAMSUNG_LAUNCHER_EXTENSION = "extensions/samsunglauncher.mpe"

private const val EXT = "Lorg/ungoogled/samsunglauncher"
private const val ACTIVITY_OPTIONS = "Landroid/app/ActivityOptions;"

private val log = java.util.logging.Logger.getLogger("OneUiHome")

/**
 * 16.0.09.35 and 15.1.03.75 are the Android 13 builds (One UI 6/7's and One UI 6.1.1's home screens): their lists are
 * generated against Android 13, 15, 16 and 17 (v16/SamsungLauncher16Members.kt, v151/SamsungLauncher151Members.kt),
 * and a few of their own classes have an older shape.
 */
private fun isAndroid13Build(version: String?) = version?.startsWith("16.") == true || isOneUi61Build(version)

/** 15.1.03.75, One UI 6.1.1's home screen: older still than 16.0 in a few places (see the hooks below). */
private fun isOneUi61Build(version: String?) = version?.startsWith("15.") == true

private val SETTINGS_SHAPES = listOf(
    "getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;" to "GetString",
    "getInt(Landroid/content/ContentResolver;Ljava/lang/String;I)I" to "GetInt",
    "getInt(Landroid/content/ContentResolver;Ljava/lang/String;)I" to "GetInt",
    "getLong(Landroid/content/ContentResolver;Ljava/lang/String;J)J" to "GetLong",
    "getLong(Landroid/content/ContentResolver;Ljava/lang/String;)J" to "GetLong",
    "getFloat(Landroid/content/ContentResolver;Ljava/lang/String;F)F" to "GetFloat",
    "getFloat(Landroid/content/ContentResolver;Ljava/lang/String;)F" to "GetFloat",
    "putString(Landroid/content/ContentResolver;Ljava/lang/String;Ljava/lang/String;)Z" to "PutString",
    "putInt(Landroid/content/ContentResolver;Ljava/lang/String;I)Z" to "PutInt",
    "putLong(Landroid/content/ContentResolver;Ljava/lang/String;J)Z" to "PutLong",
    "putFloat(Landroid/content/ContentResolver;Ljava/lang/String;F)Z" to "PutFloat",
)

/** Every settings call goes through LocalSettings, which keeps a refused write in the app's own preferences. */
private val SETTINGS_CALLS: Map<String, String> = buildMap {
    for (table in listOf("Global", "Secure", "System")) {
        for ((shape, suffix) in SETTINGS_SHAPES) {
            put(
                "Landroid/provider/Settings\$$table;->$shape",
                "$EXT/LocalSettings;->${table.lowercase()}$suffix${shape.substring(shape.indexOf('('))}",
            )
        }
    }
}

/** Window contexts and windows of types only the system may use (see Windows). */
private val WINDOW_CALLS = listOf(
    "Landroid/content/Context;" to "createWindowContext(ILandroid/os/Bundle;)Landroid/content/Context;",
    "Landroid/content/Context;" to "createWindowContext(Landroid/view/Display;ILandroid/os/Bundle;)Landroid/content/Context;",
    "Landroid/view/ViewManager;" to "addView(Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V",
    "Landroid/view/ViewManager;" to "updateViewLayout(Landroid/view/View;Landroid/view/ViewGroup\$LayoutParams;)V",
    "Landroid/view/ViewManager;" to "removeView(Landroid/view/View;)V",
    "Landroid/view/WindowManager;" to "removeViewImmediate(Landroid/view/View;)V",
    "Landroid/content/Context;" to "getDisplay()Landroid/view/Display;",
    "Landroid/window/OnBackInvokedDispatcher;" to "registerOnBackInvokedCallback(ILandroid/window/OnBackInvokedCallback;)V",
    "Landroid/content/ContextWrapper;" to "getDisplay()Landroid/view/Display;",
).associate { (owner, shape) ->
    "$owner->$shape" to "$EXT/Windows;->${shape.substringBefore('(')}($owner${shape.substringAfter('(')}"
}

/** Reflection on Android's hidden parts (see Reflect). */
private val REFLECTION_CALLS = listOf(
    "getField(Ljava/lang/String;)Ljava/lang/reflect/Field;",
    "getDeclaredField(Ljava/lang/String;)Ljava/lang/reflect/Field;",
    "getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
    "getDeclaredMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
).associate { shape ->
    "Ljava/lang/Class;->$shape" to "$EXT/Reflect;->${shape.substringBefore('(')}(Ljava/lang/Class;${shape.substringAfter('(')}"
}

/** Widget binds: refused ones open Android's widget permission dialog (see Widgets). */
private val WIDGET_BINDS = listOf(
    "(ILandroid/content/ComponentName;)Z",
    "(ILandroid/content/ComponentName;Landroid/os/Bundle;)Z",
    "(ILandroid/os/UserHandle;Landroid/content/ComponentName;Landroid/os/Bundle;)Z",
).associate { shape ->
    "Landroid/appwidget/AppWidgetManager;->bindAppWidgetIdIfAllowed$shape" to
        "$EXT/Widgets;->bind(Landroid/appwidget/AppWidgetManager;${shape.substring(1)}"
}

/** The wallpaper picture, refused to an installed app (see Wallpapers): Home Up's backups read it. */
private val WALLPAPER_CALLS = mapOf(
    "Landroid/app/WallpaperManager;->getDrawable()Landroid/graphics/drawable/Drawable;" to
        "$EXT/Wallpapers;->getDrawable(Landroid/app/WallpaperManager;)Landroid/graphics/drawable/Drawable;",
)

/**
 * The widget permission dialog's host activity. Some icons are SPR files, Samsung's vector format that only One UI
 * can draw: they become vector drawables.
 */
private val resourcesPatch = resourcePatch(
    description = "Adds the widget permission screen, converts Samsung's SPR icons to vector drawables and keeps a private space hidden.",
) {
    execute {
        val converted = convertSprDrawables()
        log.info("SPR drawables: $converted")
        // Measured against 18.0.07.59: 9 files; 16.0.09.35: 10; 15.1.03.75: 10.
        if (converted == 0) throw PatchException("no SPR drawables found")

        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0)
                ?: throw PatchException("no <application> in the manifest")
            val activity = manifest.createElement("activity")
            activity.setAttribute("android:name", "org.ungoogled.samsunglauncher.WidgetPermissionActivity")
            activity.setAttribute("android:exported", "false")
            activity.setAttribute("android:excludeFromRecents", "true")
            activity.setAttribute("android:theme", "@android:style/Theme.Translucent.NoTitleBar")
            application.appendChild(activity)

            // Normal-level, auto-granted once declared: StatusBar's fallback for the swipe-down-for-notifications
            // gesture (see StatusBar.expand) needs it off One UI, where the live SystemUiProxy never connects.
            val expandStatusBar = "android.permission.EXPAND_STATUS_BAR"
            val permissionList = manifest.getElementsByTagName("uses-permission")
            val hasExpandStatusBar = (0 until permissionList.length).any {
                (permissionList.item(it) as Element).getAttribute("android:name") == expandStatusBar
            }
            if (!hasExpandStatusBar) {
                manifest.documentElement.insertBefore(
                    manifest.createElement("uses-permission").apply { setAttribute("android:name", expandStatusBar) },
                    application,
                )
            }

            // A Pixel's private space is a hidden profile that only a home app holding ACCESS_HIDDEN_PROFILES sees.
            // 18.x asks for it, but has no private space screen: its apps were listed in the Work tab, also while the
            // private space was locked. Without it the private space stays hidden, as with other installed launchers.
            // (16.x asks for ACCESS_HIDDEN_PROFILES_FULL, which only system apps get.)
            if (!isAndroid13Build(packageMetadata.versionName)) {
                val permissions = manifest.getElementsByTagName("uses-permission")
                val hiddenProfiles = (0 until permissions.length).map { permissions.item(it) as Element }.filter {
                    it.getAttribute("android:name") == "android.permission.ACCESS_HIDDEN_PROFILES"
                }
                if (hiddenProfiles.isEmpty()) throw PatchException("no ACCESS_HIDDEN_PROFILES permission in the manifest")
                hiddenProfiles.forEach { it.parentNode.removeChild(it) }
            }
        }
    }
}

/**
 * System service calls that need a permission only the system holds (INTERACT_ACROSS_USERS); the member helper answers
 * the SecurityException with "absent" (user 0).
 */
private val REFUSED_CALLS = setOf(
    "Landroid/app/IActivityManager;->getCurrentUser()Landroid/content/pm/UserInfo;",
    "Landroid/app/ActivityManager;->getCurrentUser()I",
)

/** Sends One UI Home's uses of One UI's additions to Android classes through OneUi (see redirectOneUiMembers). */
private val oneUiMembersPatch = bytecodePatch(
    description = "Answers One UI's additions to Android classes where the phone has none.",
) {
    extendWith(SAMSUNG_LAUNCHER_EXTENSION)

    execute {
        val (calls, fields) = redirectOneUiMembers("$EXT/OneUi;", "$EXT/Sem;")
        log.info("One UI members: $calls calls, $fields fields")
        // Measured against 18.0.07.59: 314 calls, 81 field accesses; 16.0.09.35: 217 calls, 67 field accesses;
        // 15.1.03.75: 378 calls, 77 field accesses.
        if (calls < 50) throw PatchException("only $calls One UI calls found")
    }
}

private const val BINDER = "Landroid/os/Binder;"
private const val OBJECT = "Ljava/lang/Object;"

/**
 * Android classes One UI Home extends whose constructor an installed app may not call, or that Android 15 lacks: the
 * public class each subclass is rebased onto, and the interfaces it keeps.
 */
private val REBASES = mapOf(
    "Landroid/view/IDisplayWindowListener\$Stub;" to (BINDER to listOf("Landroid/view/IDisplayWindowListener;")),
    "Landroid/view/IRemoteAnimationFinishedCallback\$Stub;" to (BINDER to listOf("Landroid/view/IRemoteAnimationFinishedCallback;")),
    "Landroid/window/RemoteTransitionStub;" to (BINDER to listOf("Landroid/window/IRemoteTransition;")),
    "Landroid/window/IRemoteTransitionFinishedCallback\$Stub;" to (BINDER to listOf("Landroid/window/IRemoteTransitionFinishedCallback;")),
    "Landroid/window/IRemoteTransition\$Stub;" to (BINDER to listOf("Landroid/window/IRemoteTransition;")),
    "Landroid/media/IVolumeController\$Stub;" to (BINDER to listOf("Landroid/media/IVolumeController;")),
    "Lcom/android/internal/os/IResultReceiver\$Stub;" to (BINDER to listOf("Lcom/android/internal/os/IResultReceiver;")),
    "Landroid/window/IOnBackInvokedCallback\$Stub;" to (BINDER to listOf("Landroid/window/IOnBackInvokedCallback;")),
    "Landroid/view/IRemoteAnimationTargetAppearedCallback\$Stub;" to (BINDER to emptyList()),
    "Landroid/sec/enterprise/adapterlayer/ISystemUIAdapterCallback\$Stub;" to
        (BINDER to listOf("Landroid/sec/enterprise/adapterlayer/ISystemUIAdapterCallback;")),
    "Landroid/hardware/devicestate/DeviceStateManager\$FoldStateListener;" to
        (OBJECT to listOf("Landroid/hardware/devicestate/DeviceStateManager\$DeviceStateCallback;")),
    "Landroid/view/CompositionSamplingListener;" to (OBJECT to emptyList()),
    "Landroid/window/TaskSnapshotListener;" to (OBJECT to emptyList()),
    "Landroid/view/WindowManagerWrapper;" to (OBJECT to emptyList()),
    "Landroid/view/HardwareCanvas;" to ("Landroid/graphics/Canvas;" to emptyList()),
)

/**
 * One UI Home is a system app built against the full Android framework; an installed app may not link to its hidden
 * parts. Each hidden member it uses goes through OneUi (used where Android allows it, "absent" elsewhere), each
 * `new` of a class an app may not construct through OneUi.construct, and subclasses of such classes are rebased.
 * The lists cover Android 15, 16 and 17 (16.0's also Android 13), and the generated helpers take objects untyped: on
 * Android 16+ a rebased listener (TaskSnapshotListener) no longer verified as the class the call named, and the
 * launcher did not start.
 *
 * A rebased object (TaskSnapshotListener, CompositionSamplingListener, ...) can never satisfy the real method's
 * parameter type again -- register/unregisterTaskSnapshotListener resolved but crashed with IllegalArgumentException
 * on Android 17/18 (issue #281), the same call having simply been refused to reflection (member() -> MISSING, no
 * invoke attempted) on the Android 16/17 builds this was first verified against. OneUi.call/get/set now treat that
 * exception the same as a missing member (see OneUi): whichever framework build answers the lookup, a rebased
 * argument degrades instead of crashing.
 */
private val hiddenApisPatch = bytecodePatch(
    description = "Answers Android's hidden parts where an installed app may not use them.",
) {
    extendWith(SAMSUNG_LAUNCHER_EXTENSION)

    execute {
        val version = packageMetadata.versionName
        val android13Build = isAndroid13Build(version)
        val oneUi61Build = isOneUi61Build(version)
        // Java 21 library calls first (see Java21): Android 13 has none of them, and the member helper could only answer
        // them "absent". 18.0 needs Android 15, which has them.
        val java = if (android13Build) redirectNewerJavaCalls("$EXT/Java21;") else 0
        val (calls, fields) = redirectHiddenMembers(
            "$EXT/OneUi;", "$EXT/Hidden;",
            when {
                oneUi61Build -> V151_HIDDEN_MEMBERS
                android13Build -> V16_HIDDEN_MEMBERS
                else -> HIDDEN_MEMBERS + HIDDEN_MEMBERS_16_17
            } + REFUSED_CALLS,
        )
        val constructors = redirectConstructors(
            "$EXT/OneUi;", "$EXT/Hidden;",
            when {
                oneUi61Build -> V151_HIDDEN_CONSTRUCTORS
                android13Build -> V16_HIDDEN_CONSTRUCTORS
                else -> HIDDEN_CONSTRUCTORS + HIDDEN_CONSTRUCTORS_16_17
            },
        )
        val rebased = rebaseSubclasses(
            when {
                oneUi61Build -> REBASES + V151_HIDDEN_SUPERCLASSES
                android13Build -> REBASES + V16_HIDDEN_SUPERCLASSES
                else -> REBASES
            },
        )
        skipCastOfNull("$EXT/Hidden;")
        log.info(
            "java calls: $java; hidden members: $calls calls, $fields fields; constructors: $constructors; " +
                "rebased classes: $rebased",
        )

        // Fold state listeners are made with a constructor only system apps may call: off a foldable there is no fold
        // state to follow, so registering the missing listener is skipped. (16.0 follows the fold state elsewhere,
        // through a rebased listener.)
        if (!android13Build) {
            val deviceState = mutableClassDefBy("Lcom/honeyspace/common/wrapper/DeviceStateManagerWrapper;")
            for ((name, callback) in listOf("registerCallback" to "p2", "unregisterCallback" to "p1")) {
                val method = deviceState.methods.firstOrNull { it.name == name }
                    ?: throw PatchException("DeviceStateManagerWrapper.$name not found")
                method.addInstructionsWithLabels(
                    0,
                    """
                        if-nez $callback, :callback
                        return-void
                    """,
                    ExternalLabel("callback", method.implementation!!.instructions.first()),
                )
            }
        }
        // Measured against 18.0.07.59: 947 calls, 359 field accesses, 63 constructors, 24 rebased classes; 16.0.09.35: one
        // Java call, 775 calls, 293 field accesses, 49 constructors, 9 rebased classes; 15.1.03.75: no
        // Java call, 740 calls, 251 field accesses, 37 constructors, 10 rebased classes.
        if (android13Build && !oneUi61Build && java == 0) throw PatchException("no newer Java library calls found")
        if (calls < 100) throw PatchException("only $calls hidden member calls found")
        if (constructors == 0 || rebased == 0) throw PatchException("hidden constructors not found")
    }
}

/**
 * What a system home screen may do and an installed app may not: launch apps with its own remote animation, bind
 * widgets without asking, keep its options in system settings, use One UI's status bar service.
 */
private val systemPrivilegesPatch = bytecodePatch(
    description = "Uses Android's own launch animation, asks for the widget permission and keeps its options locally.",
) {
    extendWith(SAMSUNG_LAUNCHER_EXTENSION)

    execute {
        val oneUi61Build = isOneUi61Build(packageMetadata.versionName)
        val services = redirectSystemServices("$EXT/Services;")
        val settings = redirectCalls(SETTINGS_CALLS)
        val widgets = redirectCalls(WIDGET_BINDS)
        val windows = redirectCalls(WINDOW_CALLS)
        val wallpapers = redirectCalls(WALLPAPER_CALLS)
        val reflection = redirectCalls(REFLECTION_CALLS)
        log.info("reflection lookups: $reflection")

        // The Kotlin reflection helper asks Reflect.invoke first (a drag event's display, so icons can be moved). 15.1 has
        // no such helper and does not ask a drag event for its display.
        val reflectionHelper = mutableClassDefByOrNull("Lcom/honeyspace/common/reflection/ReflectionUtilsKt;")
        if (reflectionHelper == null && !oneUi61Build) throw PatchException("ReflectionUtilsKt not found")
        if (reflectionHelper != null) {
            val invoke = reflectionHelper.methods.firstOrNull {
                it.name == "invokeReflection" && it.parameterTypes.size == 3
            } ?: throw PatchException("ReflectionUtilsKt.invokeReflection not found")
            invoke.addInstructionsWithLabels(
                0,
                """
                    invoke-static { p0, p1, p2 }, $EXT/Reflect;->invoke(Ljava/lang/Object;Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v0
                    sget-object v1, $EXT/Reflect;->NONE:Ljava/lang/Object;
                    if-eq v0, v1, :own
                    return-object v0
                """,
                ExternalLabel("own", invoke.implementation!!.instructions.first()),
            )
        }
        log.info("system services: $services, settings calls: $settings, widget binds: $widgets, windows: $windows, wallpaper reads: $wallpapers")
        // Measured against 18.0.07.59: 168 settings calls; 16.0.09.35: 117; 15.1.03.75: 159.
        if (settings < 50) throw PatchException("only $settings settings calls found")
        if (widgets == 0) throw PatchException("no widget binds found")
        // Measured against 18.0.07.59: 1 (the Home Up backup picture); 15.1.03.75: 1.
        if (wallpapers == 0) throw PatchException("the wallpaper read of Home Up backups was not found")

        // App launches: without the remote animation permission, Android's own launch (the path One UI Home itself
        // takes in DeX). 15.1's method takes one argument, the newer ones two.
        val launchOptions = mutableClassDefBy("Lcom/honeyspace/transition/ShellTransitionManager;").methods.firstOrNull {
            it.name == "getActivityLaunchOptions" && it.parameterTypes.size in 1..2 &&
                it.returnType == "Lcom/honeyspace/transition/utils/ActivityOptionsWrapper;"
        } ?: throw PatchException("ShellTransitionManager.getActivityLaunchOptions not found")
        // 15.1's wrapper also takes the callbacks to run when the launch ends (none here).
        val wrapper = "Lcom/honeyspace/transition/utils/ActivityOptionsWrapper;"
        val wrap = if (oneUi61Build) {
            """
                new-instance v2, Lcom/honeyspace/transition/utils/RunnableList;
                invoke-direct { v2 }, Lcom/honeyspace/transition/utils/RunnableList;-><init>()V
                invoke-direct { v1, v0, v2 }, $wrapper-><init>(${ACTIVITY_OPTIONS}Lcom/honeyspace/transition/utils/RunnableList;)V
            """
        } else {
            "invoke-direct { v1, v0 }, $wrapper-><init>($ACTIVITY_OPTIONS)V"
        }
        launchOptions.addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $EXT/Launch;->remoteAnimations()Z
                move-result v0
                if-nez v0, :remote
                invoke-static { }, $ACTIVITY_OPTIONS->makeBasic()$ACTIVITY_OPTIONS
                move-result-object v0
                new-instance v1, $wrapper
                $wrap
                return-object v1
            """,
            ExternalLabel("remote", launchOptions.implementation!!.instructions.first()),
        )

        // A widget view's mode is read from a hidden field: 16.0 and 15.1 cast the refused answer (null) to int, and 15.1
        // died adding a widget (see Widgets.viewMode). 18.0 takes null itself.
        val viewMode = mutableClassDefBy("Lcom/honeyspace/ui/common/reflection/AppWidgetHostViewReflection;").methods.firstOrNull {
            it.name == "getRemoteViewMode" && it.parameterTypes.size == 1
        } ?: throw PatchException("AppWidgetHostViewReflection.getRemoteViewMode not found")
        if (viewMode.returnType == "I") {
            viewMode.addInstructions(
                0,
                """
                    invoke-static { p1 }, $EXT/Widgets;->viewMode(Landroid/appwidget/AppWidgetHostView;)I
                    move-result p1
                    return p1
                """,
            )
        }

        // Suggested apps come from Android's app prediction service, which only answers a caller with usage access
        // (PACKAGE_USAGE_STATS); without it there are no suggestions instead of a crash.
        val predictions = mutableClassDefBy("Lcom/honeyspace/core/repository/PredictionDataSourceImpl;").methods
            .firstOrNull { it.name == "initPredicationData" && it.parameterTypes.size == 1 }
            ?: throw PatchException("PredictionDataSourceImpl.initPredicationData not found")
        predictions.addInstructionsWithLabels(
            0,
            """
                invoke-static { }, $EXT/Launch;->predictions()Z
                move-result v0
                if-nez v0, :allowed
                return-void
            """,
            ExternalLabel("allowed", predictions.implementation!!.instructions.first()),
        )

        // The home screen's own close/recents transitions are registered with the shell as remote transitions, which
        // likewise needs the permission: without it they are not registered (Android's own animations play). 15.1
        // registers them all in registerRemoteTransitions.
        val shell = mutableClassDefBy("Lcom/honeyspace/transition/ShellTransitionManager;")
        val transitions = listOf("registerRemoteTransitions", "unregisterRemoteTransitions") + if (oneUi61Build) emptyList() else
            listOf("setAppCloseRemoteTransition", "setRecentCloseRemoteTransition", "unregisterRecentsRemoteTransitions")
        for (name in transitions) {
            val method = shell.methods.firstOrNull { it.name == name && it.returnType == "V" }
                ?: throw PatchException("ShellTransitionManager.$name not found")
            method.addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, $EXT/Launch;->remoteAnimations()Z
                    move-result v0
                    if-nez v0, :remote
                    return-void
                """,
                ExternalLabel("remote", method.implementation!!.instructions.first()),
            )
        }

        // While an icon is dragged One UI hides the status bar; elsewhere Android then shows its "Viewing full screen"
        // hint, a full-screen window that takes the drop, and the icon cannot be moved. The bars stay shown here. (15.1
        // does not hide them while dragging: its SystemUIControlUtils has only show/hide helpers nothing calls.)
        val systemUi = mutableClassDefBy("Lcom/honeyspace/ui/common/util/SystemUIControlUtils;")
        if (!oneUi61Build) {
            val update = systemUi.methods.firstOrNull {
                it.name == "updateSystemUI" && it.parameterTypes.map { t -> t.toString() } == listOf("Landroid/view/Window;", "Z", "I", "Z")
            } ?: throw PatchException("SystemUIControlUtils.updateSystemUI not found")
            update.addInstructionsWithLabels(
                0,
                """
                    if-nez p2, :show
                    return-void
                """,
                ExternalLabel("show", update.implementation!!.instructions.first()),
            )
            if (isAndroid13Build(packageMetadata.versionName)) {
                // 16.0 works out the bars to keep hidden for the home screen in a helper of its own.
                val exceptions = systemUi.methods.firstOrNull {
                    it.name == "getShowExceptionTypes" && it.returnType == "I" &&
                        it.parameterTypes.map { t -> t.toString() } == listOf("I", "Landroid/view/Window;")
                } ?: throw PatchException("SystemUIControlUtils.getShowExceptionTypes not found")
                exceptions.addInstructions(0, "const/4 v0, 0x0\nreturn v0")
            } else {
                val hideExceptions = systemUi.methods.firstOrNull {
                    it.name.startsWith("updateSystemUI\$lambda") && it.parameterTypes.map { t -> t.toString() } ==
                        listOf("I", "Landroid/view/WindowInsetsController;", "I")
                } ?: throw PatchException("SystemUIControlUtils.updateSystemUI lambda not found")
                hideExceptions.addInstructions(0, "const/4 p2, 0x0")
            }
        }

        // Another user's content providers (a work profile's app timers) need INTERACT_ACROSS_USERS: 16.x queries them
        // unguarded and died at start on a phone with a work profile. A provider address in another user is "none"
        // (null), which every caller already skips. (15.1 reads its own user's provider only.)
        if (!oneUi61Build) {
            val userUri = mutableClassDefBy("Lcom/honeyspace/common/reflection/UserManagerReflection;").methods.firstOrNull {
                it.name == "getUserUri" && it.returnType == "Landroid/net/Uri;" &&
                    it.parameterTypes.map { t -> t.toString() } == listOf("Landroid/net/Uri;", "Landroid/os/UserHandle;")
            } ?: throw PatchException("UserManagerReflection.getUserUri not found")
            userUri.addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, Landroid/os/Process;->myUserHandle()Landroid/os/UserHandle;
                    move-result-object v0
                    invoke-virtual { v0, p2 }, Landroid/os/UserHandle;->equals(Ljava/lang/Object;)Z
                    move-result v0
                    if-nez v0, :own
                    const/4 v0, 0x0
                    return-object v0
                """,
                ExternalLabel("own", userUri.implementation!!.instructions.first()),
            )
        }

        // Everything else that asks for a remote animation (widget and recents launches). The method has no spare
        // register, so it is rebuilt with one.
        val compat = mutableClassDefBy(ACTIVITY_OPTIONS_COMPAT)
        val adapterOnly = listOf("Landroid/view/RemoteAnimationAdapter;", "Landroid/window/RemoteTransition;")
        val remote = compat.methods.firstOrNull {
            it.name == "makeRemoteAnimation" && it.returnType == ACTIVITY_OPTIONS && it.parameterTypes.map { t -> t.toString() } == adapterOnly
        } ?: throw PatchException("ActivityOptionsCompat.makeRemoteAnimation not found")
        compat.methods.remove(remote)
        compat.methods.add(
            rebuilt(
                remote, 3,
                """
                    invoke-static { }, $EXT/Launch;->remoteAnimations()Z
                    move-result v0
                    if-eqz v0, :basic
                    invoke-static { p0, p1 }, $ACTIVITY_OPTIONS->makeRemoteAnimation(${adapterOnly.joinToString("")})$ACTIVITY_OPTIONS
                    move-result-object v0
                    return-object v0
                    :basic
                    invoke-static { }, $ACTIVITY_OPTIONS->makeBasic()$ACTIVITY_OPTIONS
                    move-result-object v0
                    return-object v0
                """,
            ),
        )
        // 15.1 also has overloads that take its RemoteAnimationAdapterCompat and ask Android themselves: the two-argument
        // one now goes through the method above, the other asks Launch first.
        val others = compat.methods.filter {
            it.name == "makeRemoteAnimation" && it.returnType == ACTIVITY_OPTIONS && it.parameterTypes.map { t -> t.toString() } != adapterOnly
        }
        if (others.isNotEmpty() != oneUi61Build) throw PatchException("unexpected ActivityOptionsCompat.makeRemoteAnimation overloads: ${others.size}")
        for (overload in others) {
            val types = overload.parameterTypes.map { it.toString() }
            if (types == listOf("$REMOTE_ADAPTER_COMPAT", "Landroid/window/RemoteTransition;")) {
                compat.methods.remove(overload)
                compat.methods.add(
                    rebuilt(
                        overload, 3,
                        """
                            invoke-virtual { p0 }, $REMOTE_ADAPTER_COMPAT->getWrapped()Landroid/view/RemoteAnimationAdapter;
                            move-result-object v0
                            invoke-static { v0, p1 }, $ACTIVITY_OPTIONS_COMPAT->makeRemoteAnimation(${adapterOnly.joinToString("")})$ACTIVITY_OPTIONS
                            move-result-object v0
                            return-object v0
                        """,
                    ),
                )
            } else {
                val implementation = overload.implementation!!
                if (implementation.registerCount - types.size < 1) throw PatchException("makeRemoteAnimation$types has no spare register")
                overload.addInstructionsWithLabels(
                    0,
                    """
                        invoke-static { }, $EXT/Launch;->remoteAnimations()Z
                        move-result v0
                        if-nez v0, :remote
                        invoke-static { }, $ACTIVITY_OPTIONS->makeBasic()$ACTIVITY_OPTIONS
                        move-result-object v0
                        return-object v0
                    """,
                    ExternalLabel("remote", implementation.instructions.first()),
                )
            }
        }
    }
}

private const val ACTIVITY_OPTIONS_COMPAT = "Lcom/android/systemui/shared/launcher/ActivityOptionsCompat;"
private const val REMOTE_ADAPTER_COMPAT = "Lcom/android/systemui/shared/launcher/RemoteAnimationAdapterCompat;"

/** [method] with a new body of [registers] registers (the parameters last). */
private fun rebuilt(method: com.android.tools.smali.dexlib2.iface.Method, registers: Int, body: String) =
    ImmutableMethod(
        method.definingClass, method.name, method.parameterTypes.map { ImmutableMethodParameter(it.toString(), null, null) },
        method.returnType, method.accessFlags, null, null, MutableMethodImplementation(registers),
    ).toMutable().apply { addInstructionsWithLabels(0, body) }

/** Another version of the app or too old an Android stops here with a clear message (see supportedVersionCheck). */
private val versionCheckPatch = supportedVersionCheck(COMPATIBILITY_SAMSUNG_LAUNCHER)

/**
 * Off One UI the home screen dies at once on SemFloatingFeature (a One UI class). The extension carries stand-ins for
 * the One UI classes it calls; on a Samsung phone the framework's own classes load first, so they never run there.
 * Recents and navigation gestures stay the phone's own: Android gives them only to the system's home app.
 */
@Suppress("unused")
val enableNonOneUiPatch = bytecodePatch(
    name = "Enable non-One UI ROM support",
    description = "Makes One UI Home usable as a home screen on non-One UI ROMs.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_LAUNCHER)
    dependsOn(versionCheckPatch, resourcesPatch, oneUiMembersPatch, hiddenApisPatch, systemPrivilegesPatch, statusBarGesturePatch)
    extendWith(SAMSUNG_LAUNCHER_EXTENSION)
    // Samsung's names exist only on Samsung phones, which have this package themselves; Home Up uses them.
    dependsOn(org.ungoogled.patches.shared.launcherCoexistencePatch(keep = setOf("com.samsung.", "com.sec.", "com.honeyspace.")))
}
