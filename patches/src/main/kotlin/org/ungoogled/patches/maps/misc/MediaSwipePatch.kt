package org.ungoogled.patches.maps.misc

import org.ungoogled.patches.maps.ui.mapsId
import org.ungoogled.patches.maps.ui.markPatched
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.ungoogled.patches.maps.ui.activityContextHookPatch
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS

/** org.ungoogled.ui.SwipeCard: the media card's own view class, swapped in for its plain RelativeLayout. */
private const val SWIPE_CARD = "Lorg/ungoogled/ui/SwipeCard;"

/**
 * Navigation's media controls card: a horizontal swipe switches to the next or previous app in its row of other
 * apps (issue #330), by clicking that app's row icon -- the same tap Maps' own row already offers, so the switch
 * runs through Maps' own code, never reimplemented. Tap-to-open and the close button are untouched (the card's
 * own buttons keep their clicks, the swipe only intercepts a clearly horizontal drag), and vertical drags of the
 * sheet are left alone. On by default, with a Customization switch.
 *
 * The card is one method's own view DSL literal: `new bhjo(RelativeLayout.class, ..., id(media_app_remote_control),
 * ...)`, found (like the row's own swap in "Media panel can be closed") as the one method naming the card's id
 * whose only `RelativeLayout.class` literal builds that exact node -- replacing it with the extension's own
 * subclass needs no other change, since the DSL instantiates it with `Class.newInstance()`-style reflection the
 * same way regardless of which RelativeLayout subclass it is given.
 */
@Suppress("unused")
val mediaSwipePatch = bytecodePatch(
    name = "Swipe to switch media app",
    description = "Swipe left/right on navigation's media controls to switch to the next/previous app.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    dependsOn(sharedExtensionPatch, activityContextHookPatch, mediaPanelClosePatch)

    execute {
        markPatched("mediaSwipePatched")

        fun Method.hasLiteral(id: Int) = implementation?.instructions?.any { (it as? WideLiteralInstruction)?.wideLiteral == id.toLong() } == true

        val card = mapsId(ResourceType.ID, "media_app_remote_control")
        data class Hit(val owner: String, val method: Method, val at: Int, val register: Int)
        val hits = mutableListOf<Hit>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            for (m in c.methods) {
                if (m.parameterTypes.isNotEmpty() || !m.returnType.startsWith("L") || !m.hasLiteral(card)) continue
                val relLayouts = m.implementation?.instructions?.withIndex()?.filter { (_, insn) ->
                    insn.opcode == Opcode.CONST_CLASS && ((insn as ReferenceInstruction).reference as TypeReference).type == "Landroid/widget/RelativeLayout;"
                }.orEmpty()
                if (relLayouts.size == 1) {
                    val (at, insn) = relLayouts[0]
                    hits += Hit(c.type, m, at, (insn as OneRegisterInstruction).registerA)
                }
            }
        }
        val hit = hits.singleOrNull() ?: throw PatchException("media card layout: found ${hits.size}")
        val method = mutableClassDefBy(hit.owner).methods.single {
            it.name == hit.method.name && it.parameterTypes == hit.method.parameterTypes && it.returnType == hit.method.returnType
        }
        method.replaceInstruction(hit.at, "const-class v${hit.register}, $SWIPE_CARD")
    }
}
