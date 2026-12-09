package org.ungoogled.patches.samsunggallery.misc

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** Gallery's "Set as wallpaper" command, unobfuscated. */
private const val SET_WALLPAPER_CMD = "Lcom/samsung/android/gallery/app/controller/externals/SetWallpaperCmd;"
private const val DRESSROOM_ACTION = "com.samsung.android.app.dressroom.action.SET_AS_WALLPAPER"

/**
 * "Set as wallpaper" showed its Home/Lock/Both menu then did nothing (issue #277): SetWallpaperCmd.createIntent()
 * picks the action by Samsung's own SEM platform version (SdkConfig.SEM, 0 off One UI), so both its One-UI-only
 * branches (SEM.R_MR5's DeX action, SEM.Q_MR5's "android.intent.action.SET_WALLPAPER") are skipped and every phone
 * falls to "com.samsung.android.app.dressroom.action.SET_AS_WALLPAPER", Samsung's own wallpaper-picker app's
 * action -- not installed off One UI, so the chosen screen's startActivity() throws and the catch in
 * startWallpaperChooserCompatQ only logs it. The standard Android equivalent of "crop and set this image as
 * wallpaper" is ACTION_ATTACH_DATA with the same data/type the caller already sets on this Intent, which resolves
 * to the system's own wallpaper cropper (or any other app offering to use an image this way) instead.
 */
internal val wallpaperPatch = bytecodePatch(
    description = "\"Set as wallpaper\" opens Android's own crop-and-set flow off One UI.",
) {
    execute {
        val createIntent = mutableClassDefBy(SET_WALLPAPER_CMD).methods.firstOrNull {
            it.name == "createIntent" && it.parameterTypes.isEmpty()
        } ?: throw PatchException("Gallery's SetWallpaperCmd has no no-argument createIntent()")
        val instructions = createIntent.implementation?.instructions
            ?: throw PatchException("Gallery's SetWallpaperCmd.createIntent() has no implementation")
        val index = instructions.indexOfFirst {
            it.opcode == Opcode.CONST_STRING && ((it as ReferenceInstruction).reference as StringReference).string == DRESSROOM_ACTION
        }
        if (index < 0) throw PatchException("Gallery's SetWallpaperCmd.createIntent() no longer builds the dressroom action")
        val register = (instructions[index] as OneRegisterInstruction).registerA
        createIntent.replaceInstruction(index, "const-string v$register, \"android.intent.action.ATTACH_DATA\"")
    }
}
