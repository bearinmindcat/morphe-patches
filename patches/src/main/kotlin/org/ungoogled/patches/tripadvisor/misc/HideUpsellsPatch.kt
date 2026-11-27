package org.ungoogled.patches.tripadvisor.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_TRIPADVISOR
import org.ungoogled.patches.shared.replaceBlockAtLabel

private const val ROUTE_USE_CASE = "Lcom/tripadvisor/android/ui/membership/nav/SmsVerificationInterstitialRouteUseCase;"

/**
 * SmsVerificationInterstitialRouteUseCase.Q() asks a membership/rewards service whether to interrupt navigation
 * with the SMS-verification sign-up interstitial (Tripadvisor's membership/rewards upsell); its own "no" path
 * already builds an empty nav transaction. The method is rewritten to always take that "no" path directly, without
 * asking the service at all -- no network call, no interstitial, everything else about navigation is unaffected.
 */
@Suppress("unused")
val hideUpsellsPatch = bytecodePatch(
    name = "Hide membership upsell",
    description = "Removes the sign-up interstitial Tripadvisor sometimes shows for its Plus/rewards membership while navigating.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRIPADVISOR)

    execute {
        val method = mutableClassDefByOrNull(ROUTE_USE_CASE)?.methods?.firstOrNull { it.name == "Q" && it.parameterTypes.size == 3 }
            ?: throw PatchException("$ROUTE_USE_CASE->Q(..) not found")
        val locals = (method.implementation?.registerCount ?: 0) - method.parameterTypes.size - 1
        if (locals < 2) throw PatchException("$ROUTE_USE_CASE->Q(..) has too few free registers")

        method.replaceBlockAtLabel(
            0,
            """
                new-instance v0, Ljava/util/ArrayList;
                invoke-direct { v0 }, Ljava/util/ArrayList;-><init>()V
                sget-object v1, Ldefpackage/eaa;->a:Ldefpackage/eaa;
                invoke-virtual { v0, v1 }, Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z
                new-instance v1, Ldefpackage/tuj;
                invoke-direct { v1, v0 }, Ldefpackage/tuj;-><init>(Ljava/util/ArrayList;)V
                return-object v1
            """,
        )
    }
}
