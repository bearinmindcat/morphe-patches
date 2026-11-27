package org.ungoogled.patches.hotelscom.misc

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOTELSCOM
import org.ungoogled.patches.shared.addInstructionsAtLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val STOREFRONT_ITEM_FACTORY = "Lcom/expedia/bookings/storefront/StorefrontItemFactoryImpl;"
private const val SRP_BOTTOM_SHEET_MANAGER =
    "Lcom/expedia/bookings/androidcommon/onekeyloyalty/srpbottomsheet/OneKeySRPBottomSheetVisibilityManager;"

/**
 * The GraphQL response adapter for the "androidOneKeyLoyaltyBanner" query (its `.source` is
 * `AndroidOneKeyLoyaltyBannerQuery_ResponseAdapter.kt`). Always wraps whatever it parsed (or null, when the server
 * sent nothing) into one data class; forcing that inner value to null makes every banner this query feeds answer
 * "no banner", the same way a nullable field with nothing in it already does further down the pipeline. The
 * "oneKeyLoyaltyBanner" selection-name string it carries also appears in a couple of unrelated GraphQL classes
 * (the query/selections builders), so the class is found by name and double-checked for the string, rather than
 * found by the string alone.
 */
private const val ONE_KEY_BANNER_ADAPTER = "Lol8;"

/**
 * Hotels.com's One Key promos: the home screen's credit-card ad and loyalty banner placements
 * (`StorefrontItemFactoryImpl`, two private "add this item to the list" methods -- just never add them), the
 * GraphQL-fed One Key banner on search results/property pages/home (see [ONE_KEY_BANNER_ADAPTER]), and the
 * search-results sign-up sheet (`OneKeySRPBottomSheetVisibilityManager.shouldShowSheet()`). None of this touches
 * One Key's actual loyalty currency (OneKeyCash) or checkout -- only promotional placements that don't change what
 * a signed-in member is entitled to.
 */
@Suppress("unused")
val hideOneKeyPromosPatch = bytecodePatch(
    name = "Hide One Key promos",
    description = "Removes the One Key loyalty banner and credit-card promo on the home screen, search results and property pages.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOTELSCOM)

    execute {
        // Home screen: never add the credit-card ad or the loyalty banner to the list of storefront items.
        listOf("addCreditCardPlacementItem", "addOneKeyLoyaltyBanner").forEach { name ->
            val method = mutableClassDefByOrNull(STOREFRONT_ITEM_FACTORY)?.methods?.firstOrNull { it.name == name }
                ?: throw PatchException("$STOREFRONT_ITEM_FACTORY->$name(..) not found")
            method.returnEarly()
        }

        // Search-results sign-up sheet: never show it.
        val shouldShowSheet = mutableClassDefByOrNull(SRP_BOTTOM_SHEET_MANAGER)?.methods?.firstOrNull {
            it.name == "shouldShowSheet" && it.parameterTypes.isEmpty()
        } ?: throw PatchException("$SRP_BOTTOM_SHEET_MANAGER->shouldShowSheet() not found")
        shouldShowSheet.returnEarly(false)

        // The One Key banner GraphQL response adapter: force the parsed banner (or its absence) to null.
        val bannerAdapter = mutableClassDefByOrNull(ONE_KEY_BANNER_ADAPTER)
            ?: throw PatchException("$ONE_KEY_BANNER_ADAPTER not found")
        val fromJson = bannerAdapter.methods.firstOrNull { it.name == "fromJson" && it.parameterTypes.size == 2 }
            ?: throw PatchException("$ONE_KEY_BANNER_ADAPTER->fromJson(..) not found")
        val instructions = fromJson.implementation?.instructions?.toList()
            ?: throw PatchException("$ONE_KEY_BANNER_ADAPTER->fromJson(..) has no code")
        val hasBannerString = bannerAdapter.methods.any { method ->
            method.implementation?.instructions?.any { insn ->
                ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "oneKeyLoyaltyBanner"
            } == true
        }
        if (!hasBannerString) throw PatchException("$ONE_KEY_BANNER_ADAPTER no longer reads the oneKeyLoyaltyBanner field")
        val newInstanceIndex = instructions.indexOfLast { it.opcode == Opcode.NEW_INSTANCE }
        if (newInstanceIndex < 0) throw PatchException("One Key loyalty banner fromJson(..) no longer builds a result")
        val init = instructions.getOrNull(newInstanceIndex + 1)
        if (init?.opcode != Opcode.INVOKE_DIRECT) {
            throw PatchException("One Key loyalty banner fromJson(..) result is no longer built right after construction")
        }
        val bannerRegister = (init as FiveRegisterInstruction).registerD
        fromJson.addInstructionsAtLabel(newInstanceIndex, "const/4 v$bannerRegister, 0x0")
    }
}
