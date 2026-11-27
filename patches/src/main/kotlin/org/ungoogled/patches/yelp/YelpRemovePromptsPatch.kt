package org.ungoogled.patches.yelp

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import org.ungoogled.patches.yelp.YelpConstants.COMPATIBILITY_YELP

/** AppRatingPromptTriggerCondition: may the "rate Yelp" prompt show now. */
private object RatingPromptConditionFingerprint : Fingerprint(
    returnType = "Z",
    parameters = emptyList(),
    strings = listOf("app_rating_prompt_last_three_shown_ms", "days_until_rate_prompt"),
)

/** InAppUpdate's check: asks Play for an update, then shows Yelp's "update available" prompt. */
private object InAppUpdateCheckFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("appUpdateManager"),
    custom = { method, _ ->
        method.parameterTypes.size == 2 && method.parameterTypes[0].toString() == "Landroidx/fragment/app/FragmentActivity;"
    },
)

/**
 * Yelp asks for a Play Store rating after some actions (saving a review, sharing, adding to a collection...),
 * and checks Play for updates to offer one. The rating condition now always answers no and the update check
 * does nothing. Apps updated through a patch manager do not take Play's update anyway.
 */
@Suppress("unused")
val yelpRemovePromptsPatch = bytecodePatch(
    name = "Remove rating and update prompts",
    description = "No \"rate Yelp\" or \"update available\" prompts.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_YELP)

    execute {
        RatingPromptConditionFingerprint.method.apply {
            if (!AccessFlags.STATIC.isSet(accessFlags)) throw PatchException("the rating prompt condition is no longer static")
            addInstructions(0, "const/4 v0, 0x0\nreturn v0")
        }
        InAppUpdateCheckFingerprint.method.addInstructions(0, "return-void")
    }
}
