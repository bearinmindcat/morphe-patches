package org.ungoogled.patches.samsunggallery.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

/** Gallery's permission-group table, unobfuscated. */
private const val RUNTIME_PERMISSION_UTIL = "Lcom/samsung/android/gallery/support/utils/RuntimePermissionUtil;"
private const val BACKUP_RESTORE_GROUP_FIELD = "$RUNTIME_PERMISSION_UTIL->BACKUP_RESTORE_PERMISSION_GROUP:[Ljava/lang/String;"
private const val DEFAULT_GROUP_T_FIELD = "$RUNTIME_PERMISSION_UTIL->DEFAULT_PERMISSION_GROUP_T:[Ljava/lang/String;"
private const val DEFAULT_GROUP_FIELD = "$RUNTIME_PERMISSION_UTIL->DEFAULT_PERMISSION_GROUP:[Ljava/lang/String;"
private const val LAUNCH_GROUP_FIELD = "$RUNTIME_PERMISSION_UTIL->LAUNCH_PERMISSION_GROUP:[Ljava/lang/String;"

/**
 * Gallery's launch-time permission request (ActivityPermissionDelegate.acquireMandatoryPermission) asks for
 * RuntimePermissionUtil.LAUNCH_PERMISSION_GROUP, which includes ACCESS_MEDIA_LOCATION only on API 33+
 * (RuntimePermissionUtil.<clinit>: below that it falls back to the pre-scoped-storage READ/WRITE_EXTERNAL_STORAGE
 * pair). Gallery's own minimum is API 30, where the permission already exists, so on API 30-32 the normal
 * onboarding flow never asked for it and MediaMirror's real GPS data (see MediaMirror.originalLocationUri) stayed
 * unreachable there -- issue #270. <clinit> already builds the three-permission array unconditionally
 * (DEFAULT_PERMISSION_GROUP_T) before the API-33 check; this just makes every group that copies from it keep that
 * value regardless of API level.
 */
internal val locationMetadataPatch = bytecodePatch(
    description = "Gallery's own launch permission request also asks for photo and video locations on API 30-32.",
) {
    execute {
        val clinit = mutableClassDefBy(RUNTIME_PERMISSION_UTIL).methods.firstOrNull { it.name == "<clinit>" }
            ?: throw PatchException("Gallery's RuntimePermissionUtil has no <clinit>")
        val instructions = clinit.implementation?.instructions
            ?: throw PatchException("Gallery's RuntimePermissionUtil.<clinit> has no implementation")
        val backupSput = instructions.indexOfLast {
            it.opcode == Opcode.SPUT_OBJECT && (it as ReferenceInstruction).reference.toString() == BACKUP_RESTORE_GROUP_FIELD
        }
        if (backupSput < 0) {
            throw PatchException("Gallery's RuntimePermissionUtil.<clinit> no longer sets BACKUP_RESTORE_PERMISSION_GROUP")
        }
        val register = (instructions[backupSput] as OneRegisterInstruction).registerA
        clinit.addInstructions(
            backupSput + 1,
            """
                sget-object v$register, $DEFAULT_GROUP_T_FIELD
                sput-object v$register, $DEFAULT_GROUP_FIELD
                sput-object v$register, $LAUNCH_GROUP_FIELD
                sput-object v$register, $BACKUP_RESTORE_GROUP_FIELD
            """,
        )
    }
}
