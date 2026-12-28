package org.ungoogled.patches.tiktok.grid

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.ungoogled.patches.tiktok.TikTokConstants.COMPATIBILITY_TIKTOK

private const val EXTENSION = "extensions/tiktok.mpe"
private const val GRID_CLASS = "Lorg/ungoogled/tiktok/grid/ForYouGrid;"

private const val APP_CLASS = "Lcom/ss/android/ugc/aweme/app/host/AwemeHostApplication;"
private const val RECOMMEND_PANEL = "Lcom/ss/android/ugc/aweme/feed/panel/RecommendFeedFragmentPanel;"
private const val BASE_PANEL = "Lcom/ss/android/ugc/aweme/feed/panel/BaseListFragmentPanel;"
private const val FULL_PANEL = "Lcom/ss/android/ugc/aweme/feed/panel/FullFeedFragmentPanel;"

/** The string a const-string (or /jumbo) instruction loads, or null. */
private fun Instruction.literalStringOrNull(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) {
        ((this as ReferenceInstruction).reference as StringReference).string
    } else {
        null
    }

/** The method an invoke-* instruction targets, or null. */
private fun Instruction.methodReferenceOrNull(): MethodReference? =
    (this as? ReferenceInstruction)?.reference as? MethodReference

/*
 * "For You grid": a grid of the videos the For You feed already has, for a quicker overview than
 * scrolling one at a time. Tap a cover to jump the feed's own pager there; Load more asks the
 * feed's own guarded pager dispatcher for another page. Off by default.
 *
 * Designed to apply TOGETHER with HushFeed's patches (github.com/SysAdminDoc/HushFeed, GPL-3.0),
 * in the same Morphe run, targeting the exact TikTok version HushFeed's own patches pin
 * (TikTokConstants.COMPATIBILITY_TIKTOK): own namespace (org.ungoogled.tiktok), own hooks, calls
 * none of HushFeed's classes. The three hook points below -- the refresh/append deliveries on
 * RecommendFeedFragmentPanel (told apart by the log line each starts with), the pager move on
 * BaseListFragmentPanel (told apart the same way) and the guarded pager dispatcher inside
 * FullFeedFragmentPanel.checkLoadMore() (which, like checkLoadMore() itself, keeps its real name,
 * and is the call right after checkLoadMore() loads the string "default_prefetch") -- are the same
 * three HushFeed's own "Keep the For You list" and "Custom offline videos limit" patches use; the
 * approach (and, for checkLoadMore, the English description of where the dispatcher sits) is
 * borrowed from HushFeed with credit, independently re-derived against TikTok 48.3.3 and
 * implemented here with this patch's own fingerprints, own extension and own code.
 *
 * Unlike those two patches, this one needs no scratch register in the hooked methods at all: the
 * refresh/append hooks are a plain `invoke-static {p0, p1, p2}` right after the handoff those
 * methods already make to FullFeedFragmentPanel, passing the panel, the list and the "has more"
 * flag straight through, and the one-time setup (the pager-move and dispatcher method NAMES, which
 * differ every build) is written once into the host Application's own onCreate(), which has
 * locals to spare at its very first instruction.
 */
@Suppress("unused")
val forYouGridPatch = bytecodePatch(
    name = "For You grid",
    description = "A grid of the videos your For You feed already has, with a Load more button for another page. Off by default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TIKTOK)
    extendWith(EXTENSION)

    val openOnStart = booleanOption(
        key = "openOnStart",
        default = false,
        title = "Open the grid when TikTok starts",
        description = "Shows the For You grid as soon as the feed has its first page, instead of waiting for a tap on the Grid button.",
    )

    execute {
        // 1. The host Application, for the one-time install call.
        val hostApp = classDefByOrNull(APP_CLASS)
            ?: throw PatchException("For You grid: $APP_CLASS is not in this build of TikTok.")
        val onCreate = hostApp.methods.singleOrNull { it.name == "onCreate" && it.parameterTypes.isEmpty() }
            ?: throw PatchException("For You grid: expected exactly one onCreate() on $APP_CLASS.")

        // 2. For You's own refresh and append deliveries, told apart by the log line each starts with.
        val recommendPanel = classDefByOrNull(RECOMMEND_PANEL)
            ?: throw PatchException("For You grid: $RECOMMEND_PANEL is not in this build of TikTok.")
        val refresh = recommendPanel.methods.singleOrNull { method ->
            method.parameterTypes.map { it.toString() } == listOf("Ljava/util/List;", "Z") &&
                method.implementation?.instructions?.any { it.literalStringOrNull() == "[onRefreshResultStart] hasMore=" } == true
        } ?: throw PatchException("For You grid: could not find the For You refresh delivery on $RECOMMEND_PANEL.")
        val append = recommendPanel.methods.singleOrNull { method ->
            method.parameterTypes.map { it.toString() } == listOf("Ljava/util/List;", "Z") &&
                method.implementation?.instructions?.any { it.literalStringOrNull() == "[onLoadMoreResult] small result, size=" } == true
        } ?: throw PatchException("For You grid: could not find the For You append delivery on $RECOMMEND_PANEL.")

        // 3. The panel's own (position, smooth) pager move.
        val basePanel = classDefByOrNull(BASE_PANEL)
            ?: throw PatchException("For You grid: $BASE_PANEL is not in this build of TikTok.")
        val move = basePanel.methods.singleOrNull { method ->
            method.parameterTypes.map { it.toString() } == listOf("I", "Z") &&
                method.implementation?.instructions?.any { it.literalStringOrNull() == "[setCurrentItem] " } == true
        } ?: throw PatchException("For You grid: could not find the panel's own pager move on $BASE_PANEL.")

        // 4. The guarded pager dispatcher: checkLoadMore() keeps its real name, and calls the
        //    dispatcher (one String argument, same class) right after loading "default_prefetch".
        val fullPanel = classDefByOrNull(FULL_PANEL)
            ?: throw PatchException("For You grid: $FULL_PANEL is not in this build of TikTok.")
        val checkLoadMore = fullPanel.methods.singleOrNull { it.name == "checkLoadMore" && it.parameterTypes.isEmpty() }
            ?: throw PatchException("For You grid: expected exactly one checkLoadMore() on $FULL_PANEL.")
        val checkLoadMoreCode = checkLoadMore.implementation?.instructions?.toList()
            ?: throw PatchException("For You grid: checkLoadMore() has no body.")
        val markerIndex = checkLoadMoreCode.indexOfFirst { it.literalStringOrNull() == "default_prefetch" }
        if (markerIndex < 0) throw PatchException("For You grid: checkLoadMore() no longer asks for \"default_prefetch\".")
        val dispatcherCall = checkLoadMoreCode.getOrNull(markerIndex + 1)
            ?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL }
            ?.methodReferenceOrNull()
            ?.takeIf {
                it.definingClass == FULL_PANEL && it.returnType == "V" &&
                    it.parameterTypes.map { p -> p.toString() } == listOf("Ljava/lang/String;")
            } ?: throw PatchException("For You grid: could not find the guarded pager dispatcher right after \"default_prefetch\".")

        // 5. Each delivery's own handoff to FullFeedFragmentPanel (an invoke-super of the same
        //    name): our own call goes right after it, with that same call's own p0/p1/p2 (the
        //    panel, the list and the "has more" flag).
        fun handoffIndex(method: com.android.tools.smali.dexlib2.iface.Method, what: String): Int {
            val code = method.implementation?.instructions?.toList()
                ?: throw PatchException("For You grid: $what has no body.")
            val index = code.indexOfFirst { instruction ->
                instruction.opcode == Opcode.INVOKE_SUPER &&
                    instruction.methodReferenceOrNull()?.let { it.definingClass == FULL_PANEL && it.name == method.name } == true
            }
            if (index < 0) throw PatchException("For You grid: $what has no handoff to $FULL_PANEL.")
            return index
        }
        val refreshHandoff = handoffIndex(refresh, "the For You refresh delivery")
        val appendHandoff = handoffIndex(append, "the For You append delivery")

        // Everything above is found and checked before any write, so a failure here never leaves
        // a half-applied patch.

        val mutableOnCreate = mutableClassDefBy(APP_CLASS).methods.single {
            it.name == onCreate.name && it.parameterTypes == onCreate.parameterTypes && it.returnType == onCreate.returnType
        }
        val openOnStartLiteral = if (openOnStart.value == true) "0x1" else "0x0"
        mutableOnCreate.addInstructions(
            0,
            """
                const-string v0, "${move.name}"
                const-string v1, "${dispatcherCall.name}"
                const/4 v2, $openOnStartLiteral
                invoke-static {p0, v0, v1, v2}, $GRID_CLASS->install(Landroid/app/Application;Ljava/lang/String;Ljava/lang/String;Z)V
            """,
        )

        val mutableRecommendPanel = mutableClassDefBy(RECOMMEND_PANEL)
        val mutableRefresh = mutableRecommendPanel.methods.single {
            it.name == refresh.name && it.parameterTypes == refresh.parameterTypes && it.returnType == refresh.returnType
        }
        mutableRefresh.addInstructions(
            refreshHandoff + 1,
            "invoke-static {p0, p1, p2}, $GRID_CLASS->refreshed(Ljava/lang/Object;Ljava/util/List;Z)V",
        )

        val mutableAppend = mutableRecommendPanel.methods.single {
            it.name == append.name && it.parameterTypes == append.parameterTypes && it.returnType == append.returnType
        }
        mutableAppend.addInstructions(
            appendHandoff + 1,
            "invoke-static {p0, p1, p2}, $GRID_CLASS->appended(Ljava/lang/Object;Ljava/util/List;Z)V",
        )

        println(
            "[For You grid] move=${move.name}, dispatcher=${dispatcherCall.name}, " +
                "refresh handoff@$refreshHandoff, append handoff@$appendHandoff",
        )
    }
}
