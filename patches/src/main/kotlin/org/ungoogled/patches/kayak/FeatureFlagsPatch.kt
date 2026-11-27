package org.ungoogled.patches.kayak

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val FEATURE_FLAG = "Lcom/kayak/android/core/features/FeatureFlag;"
internal const val FEATURES = "Lorg/ungoogled/kayak/Features;"

/** KAYAK's switch reader logs this when a switch has no server value; it is the reader of every boolean switch. */
private const val NO_SERVER_VALUE = " doesn't have a matching KAPI property"

/**
 * KAYAK's switches (the AppConfig interface, a proxy over the server's values) are all read by one method
 * taking the switch's @FeatureFlag annotation. It now asks Features.override(overrideName) first, so a patch
 * can set a switch the way KAYAK's own debug overrides do.
 */
internal val featureFlagsHookPatch = bytecodePatch(
    description = "Lets the patches answer some of KAYAK's feature switches.",
) {
    extendWith(KAYAK_EXTENSION)

    execute {
        val (classDef, method) = methodUsing(NO_SERVER_VALUE, "feature switch reader")
        if (method.parameterTypes.map(CharSequence::toString) != listOf(FEATURE_FLAG) || method.returnType != "Ljava/lang/Object;") {
            throw PatchException("feature switch reader is no longer (FeatureFlag)Object")
        }
        mutable(classDef, method).returnEarlyIfNotNull(
            "invoke-interface/range { p1 .. p1 }, $FEATURE_FLAG->overrideName()Ljava/lang/String;\nmove-result-object v0",
            "$FEATURES->override(Ljava/lang/String;)Ljava/lang/Object;",
        )
    }
}

/** Switches on one of Features' groups (a static ()V method) when the app starts. */
internal fun BytecodePatchContext.overrideFeatures(group: String) {
    val features = mutableClassDefBy(FEATURES)
    if (features.methods.none { it.name == group && it.parameterTypes.isEmpty() }) throw PatchException("Features.$group() not found")
    val clinit = features.methods.single { it.name == "<clinit>" }
    val end = clinit.implementation!!.instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
    if (end < 0) throw PatchException("Features.<clinit> has no return")
    clinit.addInstructionsAtLabel(end, "invoke-static { }, $FEATURES->$group()V")
}
