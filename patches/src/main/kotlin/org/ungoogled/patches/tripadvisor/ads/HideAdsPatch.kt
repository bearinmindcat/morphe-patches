package org.ungoogled.patches.tripadvisor.ads

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import com.android.tools.smali.dexlib2.AccessFlags
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_TRIPADVISOR
import org.ungoogled.patches.shared.replaceBlockAtLabel

private const val AD_LISTENER = "Lcom/google/android/gms/ads/AdListener;"
private const val LOAD_AD_ERROR = "Lcom/google/android/gms/ads/LoadAdError;"

/**
 * The banner ad slot's load step: builds an AdManagerAdRequest and calls
 * AdManagerAdView.loadAd(request). Its own log line names it; the class around
 * it (an R8-merged `defpackage` class, renamed every build) is found from here.
 */
private object BannerAdLoadFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("BannerAdType loadAd ("),
)

/**
 * Tripadvisor's own ad slot (feeds, lists, trip details) is a Google Ad Manager banner
 * (`AdManagerAdView`) built once per slot with an `AdListener` wired to it; a method whose only
 * string constant is "BannerAdType loadAd (" calls `AdManagerAdView.loadAd(request)`. That method
 * is rewritten to never touch the ad SDK at all: instead it builds a `LoadAdError` (the same "no
 * fill" code Tripadvisor's own listener already maps to its "ad failed to load" case) and hands it
 * straight to the slot's `AdListener`, so the slot resolves exactly as if Google had answered with
 * no ad -- no request is made, and nothing waits on a callback that would otherwise never come.
 * Native/sponsored content cards in feeds are a separate, GraphQL/REST-driven mechanism and are not
 * touched by this patch.
 */
@Suppress("unused")
val hideAdsPatch = bytecodePatch(
    name = "Hide ads",
    description = "Removes the banner ad unit from feeds, lists and trip details.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRIPADVISOR)

    execute {
        val method = BannerAdLoadFingerprint.method
        val adClass: MutableClass = BannerAdLoadFingerprint.classDef

        val listenerField = adClass.fields.firstOrNull { field ->
            classDefByOrNull(field.type)?.superclass == AD_LISTENER
        } ?: throw PatchException("Tripadvisor's banner ad slot no longer keeps an AdListener field")

        val parameterRegisters = method.parameterTypes.size + if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
        val locals = (method.implementation?.registerCount ?: 0) - parameterRegisters
        if (locals < 5) throw PatchException("Tripadvisor's banner ad load step has too few free registers")

        method.replaceBlockAtLabel(
            0,
            """
                new-instance v0, $LOAD_AD_ERROR
                const/4 v1, 0x3
                const-string v2, "ads disabled"
                const-string v3, "org.ungoogled"
                const/4 v4, 0x0
                invoke-direct { v0, v1, v2, v3, v4, v4 }, $LOAD_AD_ERROR-><init>(ILjava/lang/String;Ljava/lang/String;Lcom/google/android/gms/ads/AdError;Lcom/google/android/gms/ads/ResponseInfo;)V
                iget-object v1, p0, ${adClass.type}->${listenerField.name}:${listenerField.type}
                invoke-virtual { v1, v0 }, $AD_LISTENER->onAdFailedToLoad($LOAD_AD_ERROR)V
                return-void
            """,
        )
    }
}
