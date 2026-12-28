package org.ungoogled.patches.maps.search

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS

internal val removeSignInPromoPatch = bytecodePatch(
    description = "Removes the \"Tired of typing?\" sign-in card from the search screen.",
) {
    compatibleWith(COMPATIBILITY_MAPS)

    execute {
        // microG Maps too (issue #80): the card only promotes signing in, which stays on the account sheet.
        // Maps has two independent builders for this card; either alone shows it.

        // 1. The appender the search screen actually uses: never append.
        promoCardItemType = PromoCardItemFingerprint.originalClassDef.type
        AppendSignInPromoFingerprint.method.addInstructions(0, "return-void")

        // 2. The gate the other builder consults: always "no". v0 is a free
        //    local (the method takes no arguments beyond `this`).
        // 26.47/26.49 folded the gate into the appender above, so there is no second
        // Boolean gate left to answer.
        if (packageMetadata.versionName != "26.47.00.1022347503" &&
            packageMetadata.versionName != "26.49.01.1032234246"
        ) {
            SignInPromoGateFingerprint.method.addInstructions(
                0,
                """
                    sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;
                    return-object v0
                """,
            )
        }
    }
}
