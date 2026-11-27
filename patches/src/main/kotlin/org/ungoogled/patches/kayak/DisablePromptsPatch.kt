package org.ungoogled.patches.kayak

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_KAYAK
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_MOMONDO
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION
import org.ungoogled.patches.shared.replaceBlockAtLabel

/** The rating prompt's "should it show" check reads these from its settings file. */
private const val SCREEN_TIME = "userScreenTime"
private const val LAST_SHOWN = "dialogLastShownDate"

/** The recurring sign-in prompt's check (static Boolean(boolean)) reads this flag. */
private const val SIGN_IN_PROMPT_SHOWN = "com.kayak.android.preferences.KEY_SIGNIN_PROMPT_SHOWN"

/**
 * - The rating prompt: KAYAK's own "Are you enjoying KAYAK?" dialog and Google Play's review card share one
 *   "should it show" check, which now always says no. "Send feedback" in Profile and Help still works.
 * - Play's in-app update prompt (on the front door) and the new-features sheet are switched off.
 * - The sign-in prompt KAYAK shows signed-out users every 30 days. Signing in from Profile still works.
 *
 * KAYAK's "version too old" splash screen is left alone: KAYAK only turns it on for a build that must not
 * be used any more.
 */
@Suppress("unused")
val disablePromptsPatch = bytecodePatch(
    name = "Disable rating and update prompts",
    description = "No rating, app update, sign-in or new-feature prompts.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_KAYAK, COMPATIBILITY_MOMONDO)
    dependsOn(featureFlagsHookPatch)
    extendWith(KAYAK_EXTENSION)

    execute {
        val rating = methodsUsing(LAST_SHOWN).filter { (_, m) ->
            m.returnType == "Z" && m.parameterTypes.isEmpty() && m.usesString(SCREEN_TIME)
        }.singleOrNull() ?: throw PatchException("rating prompt check not found")
        mutable(rating.first, rating.second).apply {
            if (localRegisters() < 1) throw PatchException("rating prompt check has no local register")
            replaceBlockAtLabel(0, "const/4 v0, 0x0\nreturn v0")
        }

        val signIn = methodsUsing(SIGN_IN_PROMPT_SHOWN).filter { (_, m) ->
            AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "Ljava/lang/Boolean;" &&
                m.parameterTypes.map(CharSequence::toString) == listOf("Z")
        }.singleOrNull() ?: throw PatchException("sign-in prompt check not found")
        mutable(signIn.first, signIn.second).apply {
            if (localRegisters() < 1) throw PatchException("sign-in prompt check has no local register")
            replaceBlockAtLabel(0, "sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;\nreturn-object v0")
        }

        overrideFeatures("noNags")
    }
}
