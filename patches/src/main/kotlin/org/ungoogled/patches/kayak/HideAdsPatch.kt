package org.ungoogled.patches.kayak

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_KAYAK
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_MOMONDO
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val ADS = "Lorg/ungoogled/kayak/Ads;"

/** The ad items in KAYAK's search results, by the start of their toString. */
private val AD_ITEMS = listOf(
    // Flights: inline ad cards and sponsored results ("fsr").
    "ApiFlightInlineAdItem(resultId=",
    "ApiFlightSponsoredResultItem(resultId=",
    // Stays: sponsored destinations, inline ads (text, display, "smart" and vacation rental ones).
    "SponsoredDestinationAd(resultId=",
    "StayInlineAd(debugLink=",
    "StayInlineDisplayAd(resultId=",
    "StaySmartAd(resultId=",
    "StaySpecificInlineAd(resultId=",
    "RentalSpecificInline(resultId=",
    // Cars: inline ad cards.
    "IrisInlineAdItem(adType=",
)

/** The search responses (and ad containers) whose lists lose those items, when built and when read. */
private val RESPONSES = listOf(
    "ApiFlightPollResponse(",
    "DynamicStayPollResponse(cachedResults=",
    "IrisCarPollResponse(sharingPath=",
    "IrisInlineAdData(inlineAdsConfiguration=",
    "IrisInlineAdDetails(repeat=",
)

@Suppress("unused")
val hideAdsPatch = bytecodePatch(
    name = "Hide ads",
    description = "Hides sponsored results and ads in flight, stay and car results.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_KAYAK, COMPATIBILITY_MOMONDO)
    extendWith(KAYAK_EXTENSION)

    execute {
        // The ad classes' runtime names go into Ads.adClasses().
        val names = AD_ITEMS.flatMap { prefix ->
            dataClasses(prefix).ifEmpty { throw PatchException("no class whose toString starts with \"$prefix\"") }
        }.map { it.type.removePrefix("L").removeSuffix(";").replace('/', '.') }
        val adClasses = mutableClassDefBy(ADS).methods.singleOrNull { it.name == "adClasses" && it.parameterTypes.isEmpty() }
            ?: throw PatchException("Ads.adClasses() not found")
        adClasses.replaceInstructions(0, "const-string v0, \"${names.joinToString("|")}\"\nreturn-object v0")

        // Every list a response is built with, and every list getter it has, passes through Ads.strip.
        fun strip(type: String) = "$ADS->strip($type)$type"
        val listTypes = setOf("Ljava/util/List;", "Ljava/util/ArrayList;")
        for (prefix in RESPONSES) {
            val response = mutableClassDefBy(dataClass(prefix).type)
            var wrapped = 0
            for (method in response.methods) {
                if (method.implementation == null) continue
                if (method.name == "<init>") {
                    // p0 is the object; each parameter takes one register, long and double two.
                    var register = 1
                    val lists = mutableListOf<Pair<Int, String>>()
                    for (type in method.parameterTypes.map(CharSequence::toString)) {
                        if (type in listTypes) lists += register to type
                        register += if (type == "J" || type == "D") 2 else 1
                    }
                    if (lists.isEmpty()) continue
                    method.addInstructionsAtLabel(
                        0,
                        lists.joinToString("\n") { (p, type) -> "invoke-static/range { p$p .. p$p }, ${strip(type)}\nmove-result-object p$p" },
                    )
                    wrapped++
                    continue
                }
                if (AccessFlags.STATIC.isSet(method.accessFlags) || method.parameterTypes.isNotEmpty() ||
                    method.returnType !in listTypes
                ) continue
                val returns = method.implementation!!.instructions.withIndex()
                    .filter { it.value.opcode == Opcode.RETURN_OBJECT }.map { it.index }
                for (index in returns.reversed()) {
                    val register = (method.implementation!!.instructions[index] as OneRegisterInstruction).registerA
                    method.addInstructionsAtLabel(
                        index,
                        "invoke-static/range { v$register .. v$register }, ${strip(method.returnType)}\nmove-result-object v$register",
                    )
                }
                wrapped++
            }
            if (wrapped == 0) throw PatchException("\"$prefix\" response has no lists")
        }
    }
}
