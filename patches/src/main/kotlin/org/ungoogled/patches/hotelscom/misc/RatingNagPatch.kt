package org.ungoogled.patches.hotelscom.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOTELSCOM

private const val IN_APP_REVIEW_FACTORY_IMPL = "Lcom/expedia/bookings/androidcommon/inappreview/InAppReviewFactoryImpl;"

/**
 * `InAppReviewFactoryImpl.create(callback)` is the one place Hotels.com asks Play Core's
 * ReviewManager for a `ReviewInfo` and, once it gets one, calls back into the screen that shows
 * Google's "Rate this app" sheet. With `create()` never doing either, the prompt never appears;
 * nothing else about the screen that would have shown it changes.
 */
@Suppress("unused")
val ratingNagPatch = bytecodePatch(
    name = "No rating prompts",
    description = "Hides the in-app \"Rate this app\" prompt.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOTELSCOM)

    execute {
        val create = mutableClassDefByOrNull(IN_APP_REVIEW_FACTORY_IMPL)?.methods?.firstOrNull {
            it.name == "create" && it.parameterTypes.size == 1 && it.returnType == "V"
        } ?: throw PatchException("$IN_APP_REVIEW_FACTORY_IMPL->create(..) not found")
        create.returnEarly()
    }
}
