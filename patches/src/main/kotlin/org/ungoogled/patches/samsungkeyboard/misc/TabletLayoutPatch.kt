package org.ungoogled.patches.samsungkeyboard.misc

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.ungoogled.patches.samsungkeyboard.SamsungKeyboardConstants.COMPATIBILITY_SAMSUNG_KEYBOARD
import org.w3c.dom.Element

private const val FEATURE = "com.samsung.feature.device_category_tablet"
private const val HAS_FEATURE = "Landroid/content/pm/PackageManager;->hasSystemFeature(Ljava/lang/String;)Z"
private const val TABLET_LAYOUT = "Lorg/ungoogled/samsungkeyboard/TabletLayout;"
private const val PICKER_ACTIVITY = "org.ungoogled.samsungkeyboard.TabletLayoutActivity"
private const val SIZE_AND_TRANSPARENCY_KEY = "settings_keyboard_size_and_transparency"

private val tabletLayoutResourcePatch = resourcePatch(
    description = "Adds the keyboard's \"Layout\" setting (Auto / Tablet / Phone) and its picker screen.",
) {
    execute {
        var packageName = "com.samsung.android.honeyboard"
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.getElementsByTagName("manifest").item(0) as Element
            // Read whatever "Change package name" already wrote (patches run in name order, "Change package name"
            // ahead of "Tablet layout off Galaxy"): android.content.Intent.parseIntent only sets a <intent> tag's
            // component when BOTH targetPackage and targetClass are given, so the row's target has to name the
            // keyboard's actual, possibly renamed, package explicitly.
            packageName = root.getAttribute("package").ifEmpty { packageName }
            val application = manifest.getElementsByTagName("application").item(0) as Element
            application.appendChild(
                manifest.createElement("activity").apply {
                    setAttribute("android:name", PICKER_ACTIVITY)
                    setAttribute("android:exported", "false")
                    setAttribute("android:excludeFromRecents", "true")
                    setAttribute("android:taskAffinity", "")
                    setAttribute("android:theme", "@android:style/Theme.Translucent.NoTitleBar")
                },
            )
        }
        document("res/xml/settings_main_layout.xml").use { xml ->
            val preferences = xml.getElementsByTagName("Preference")
            val anchor = (0 until preferences.length)
                .map { preferences.item(it) as Element }
                .firstOrNull { it.getAttribute("android:key") == SIZE_AND_TRANSPARENCY_KEY }
                ?: throw PatchException("the Style and layout category's $SIZE_AND_TRANSPARENCY_KEY row was not found")
            val row = xml.createElement("Preference").apply {
                setAttribute("android:title", "Layout: Auto / Tablet / Phone")
                setAttribute("android:key", "org_ungoogled_tablet_layout_mode")
                appendChild(
                    xml.createElement("intent").apply {
                        setAttribute("android:targetPackage", packageName)
                        setAttribute("android:targetClass", PICKER_ACTIVITY)
                    },
                )
            }
            anchor.parentNode.insertBefore(row, anchor.nextSibling)
        }
    }
}

/**
 * Issue #333: the keyboard decides phone vs tablet layout only by
 * {@code hasSystemFeature("com.samsung.feature.device_category_tablet")} -- a feature no non-Galaxy device
 * declares, so a tablet without it always gets the narrower phone layout and size range. In 5.9.40.75 that check
 * sits in three places (a7.f, Tt.a, CategoryLayout) whose names move every build (5.9.40.48 has the same checks
 * under p459q7.f / Mt.a), so every call site is found by the feature string rather than by class name and
 * redirected through [TabletLayout.isTablet][org.ungoogled.samsungkeyboard.TabletLayout]: a Galaxy device still
 * answers from the real check first, "Auto" (default) goes by smallestScreenWidthDp off Galaxy, and the keyboard's
 * own new "Layout" row can force Tablet or Phone (for a small tablet that falls under the 600dp line either way).
 */
@Suppress("unused")
val tabletLayoutPatch = bytecodePatch(
    name = "Tablet layout off Galaxy",
    description = "Lets a non-Galaxy tablet use the keyboard's tablet layout; adds a Layout (Auto/Tablet/Phone) setting.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYBOARD)
    dependsOn(tabletLayoutResourcePatch)
    extendWith(SAMSUNG_KEYBOARD_EXTENSION)

    execute {
        var redirected = 0
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            for (method in c.methods) {
                val namesFeature = method.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == FEATURE
                } == true
                if (!namesFeature) continue

                val mutable = mutableClassDefBy(c.type).methods.first {
                    it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                }
                val instructions = mutable.implementation!!.instructions
                for (index in instructions.indices) {
                    val insn = instructions[index]
                    val five = insn as? FiveRegisterInstruction ?: continue
                    val reference = (insn as ReferenceInstruction).reference as? MethodReference ?: continue
                    if ("${reference.definingClass}->${reference.name}(${reference.parameterTypes.joinToString("")})${reference.returnType}" != HAS_FEATURE) continue
                    mutable.replaceInstruction(
                        index,
                        "invoke-static { v${five.registerC}, v${five.registerD} }, " +
                            "$TABLET_LAYOUT->isTablet(Landroid/content/pm/PackageManager;Ljava/lang/String;)Z",
                    )
                    redirected++
                }
            }
        }
        if (redirected < 3) throw PatchException(
            "only $redirected hasSystemFeature($FEATURE) call sites found (expected at least 3: the category " +
                "layout, the device-type label and the settings category)",
        )
    }
}
