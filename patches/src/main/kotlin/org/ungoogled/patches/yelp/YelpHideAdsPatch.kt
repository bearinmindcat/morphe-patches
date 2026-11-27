package org.ungoogled.patches.yelp

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.ungoogled.patches.yelp.YelpConstants.COMPATIBILITY_YELP
import org.ungoogled.patches.yelp.YelpConstants.YELP_EXTENSION

private const val ADS = "Lorg/ungoogled/yelp/Ads;"
private const val SEARCH_RESPONSE = "Lcom/yelp/android/model/search/network/BusinessSearchResponse;"
private const val BIZ_COMPONENT_ID = "Lcom/yelp/android/businesspage/cosmo/BizPageCosmoLibrary\$BizPageComponentIdentifier;"
private const val EMPTY_COMPONENT = "Lcom/yelp/android/bento/components/EmptyComponent;"
private const val HOME_COMPONENT = "Lcom/yelp/android/apis/mobileapi/models/HomeComponent;"
private const val HOME_MAPPER = "Lcom/yelp/android/home/model/app/HomeComponentsV2ModelMapper;"
private val ID_GETTER_CALLS = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)

/** The search answer's parser: BusinessSearchResponse's JSON reader, which reads the sponsored results list. */
private object SearchResponseParserFingerprint : Fingerprint(
    returnType = SEARCH_RESPONSE,
    strings = listOf("ad_business_search_results", "local_ads", "screen_configurations"),
    custom = { method, _ -> method.parameterTypes.firstOrNull()?.toString() == "Lorg/json/JSONObject;" },
)

/** The business page's component factory: one switch over the page's component ids, ads included. */
private object BizPageComponentFactoryFingerprint : Fingerprint(
    strings = listOf("top_ads", "bottom_ads", "Received unknown ID: "),
    custom = { method, _ ->
        method.parameterTypes.size == 2 && method.implementation?.instructions?.any {
            ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type == BIZ_COMPONENT_ID
        } == true
    },
)

/** HomeComponentsV2ModelMapper's per-component mapper: one home component in, its app model (or null) out. */
private object HomeComponentMapperFingerprint : Fingerprint(
    custom = { method, classDef ->
        classDef.type == HOME_MAPPER && AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.firstOrNull()?.toString() == HOME_COMPONENT && method.returnType.startsWith("L")
    },
)

/**
 * Yelp's sponsored listings in search (the list and its map) and on business pages.
 *
 * - Search: the answer is JSON; before Yelp parses it, Ads.cleanSearch takes out the sponsored results, local and
 *   brand ads, their id maps, results flagged as ads and the ad slots of the layout. Organic results, their order
 *   and paging are untouched.
 * - Business pages: the component factory returns Yelp's own empty component for its three ad components
 *   (sponsored businesses above and below the reviews, sponsored gems, offer ads).
 * - Home: the mapper skips (answers null for, as it does for unknown components) every home component whose
 *   type or identifier names an ad, such as sponsored posts and video ads in the feed.
 */
@Suppress("unused")
val yelpHideAdsPatch = bytecodePatch(
    name = "Hide ads",
    description = "Removes sponsored results from search, the map, business pages and the home feed.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_YELP)
    extendWith(YELP_EXTENSION)

    execute {
        SearchResponseParserFingerprint.method.apply {
            if (AccessFlags.STATIC.isSet(accessFlags)) throw PatchException("the search answer's parser is now static")
            // A range call: in a method this big, p1 is past v15.
            addInstructions(0, "invoke-static/range { p1 .. p1 }, $ADS->cleanSearch(Lorg/json/JSONObject;)V")
        }

        BizPageComponentFactoryFingerprint.method.apply {
            if (AccessFlags.STATIC.isSet(accessFlags)) throw PatchException("the business page factory is now static")
            val code = implementation!!.instructions.toList()
            if (code.none { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == EMPTY_COMPONENT }) {
                throw PatchException("the business page factory no longer returns Yelp's empty component")
            }
            // The factory first asks its first parameter (the component's id holder) for the id.
            val holder = parameterTypes[0].toString()
            val idGetter = code.firstOrNull {
                it.opcode in ID_GETTER_CALLS && ((it as ReferenceInstruction).reference as MethodReference).let { ref ->
                    ref.definingClass == holder && ref.parameterTypes.isEmpty() && ref.returnType.startsWith("L")
                }
            } ?: throw PatchException("the business page factory no longer reads the component id from $holder")
            val invoke = if (idGetter.opcode == Opcode.INVOKE_VIRTUAL || idGetter.opcode == Opcode.INVOKE_VIRTUAL_RANGE) "invoke-virtual" else "invoke-interface"
            // v0 is a local: the method keeps this and its two parameters at the top of its registers.
            if (implementation!!.registerCount < 4) throw PatchException("the business page factory has no free register")
            addInstructionsWithLabels(
                0,
                """
                    $invoke/range { p1 .. p1 }, ${(idGetter as ReferenceInstruction).reference}
                    move-result-object v0
                    invoke-static { v0 }, $ADS->isBizAd(Ljava/lang/Object;)Z
                    move-result v0
                    if-eqz v0, :stock
                    new-instance v0, $EMPTY_COMPONENT
                    invoke-direct { v0 }, $EMPTY_COMPONENT-><init>()V
                    return-object v0
                """,
                ExternalLabel("stock", getInstruction(0)),
            )
        }

        // The home component's identifier and type: the fields its constructor stores its first two parameters in.
        val fields = classDefBy(HOME_COMPONENT).methods.filter {
            it.name == "<init>" && it.parameterTypes.size >= 2 && it.parameterTypes.take(2).all { p -> p.toString() == "Ljava/lang/String;" }
        }.firstNotNullOfOrNull { constructor ->
            val code = constructor.implementation ?: return@firstNotNullOfOrNull null
            // p1 (the identifier) sits right after this, at the top of the registers.
            val identifier = code.registerCount - constructor.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
            fun storedFrom(register: Int) = code.instructions.firstOrNull {
                it.opcode == Opcode.IPUT_OBJECT && (it as TwoRegisterInstruction).registerA == register
            }?.let { ((it as ReferenceInstruction).reference as FieldReference).name }
            val identifierField = storedFrom(identifier) ?: return@firstNotNullOfOrNull null
            val typeField = storedFrom(identifier + 1) ?: return@firstNotNullOfOrNull null
            identifierField to typeField
        } ?: throw PatchException("HomeComponent's constructor no longer stores its identifier and type")
        val (identifierField, typeField) = fields

        HomeComponentMapperFingerprint.method.apply {
            val parameterRegisters = parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
            if (implementation!!.registerCount - parameterRegisters < 2) throw PatchException("the home mapper has no free registers")
            addInstructionsWithLabels(
                0,
                """
                    move-object/from16 v0, p0
                    iget-object v1, v0, $HOME_COMPONENT->$identifierField:Ljava/lang/String;
                    iget-object v0, v0, $HOME_COMPONENT->$typeField:Ljava/lang/String;
                    invoke-static { v1, v0 }, $ADS->isHomeAd(Ljava/lang/String;Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :stock
                    const/4 v0, 0x0
                    return-object v0
                """,
                ExternalLabel("stock", getInstruction(0)),
            )
        }
    }
}
