package org.ungoogled.patches.hostelworld.sort

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableField.Companion.toMutable
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOSTELWORLD
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val SORT_ORDER = "Lza0/q;"
private const val SORT_PICKER_ACTIVITY = "Lcom/hostelworld/app/features/properties/view/SortOrderPickerActivity;"
private const val SEARCH_BY_DESTINATION = "Lza0/l;"
private const val SEARCH_BY_MAP_AREA = "Lla0/f;"
private const val SORT_PRESENTER = "Lab0/b0;"

private const val LAST_SORT_FIELD = "ungoogledLastSort"
private const val RECOMMENDED = "RECOMMENDED"

/** Replaces the single `sget-object vX, SortOrder->RECOMMENDED` read in [method] with a read of [LAST_SORT_FIELD]. */
private fun redirectDefaultSort(method: MutableMethod) {
    val instructions = method.implementation?.instructions ?: throw PatchException("${method.name}: no implementation")
    val index = instructions.indexOfFirst { ins ->
        ins.opcode == Opcode.SGET_OBJECT &&
            ((ins as ReferenceInstruction).reference as? FieldReference)?.let { it.definingClass == SORT_ORDER && it.name == RECOMMENDED } == true
    }
    if (index < 0) throw PatchException("${method.name}: no longer defaults its sort to $SORT_ORDER->$RECOMMENDED")
    val register = (instructions[index] as OneRegisterInstruction).registerA
    method.replaceInstruction(index, "sget-object v$register, $SORT_ORDER->$LAST_SORT_FIELD:$SORT_ORDER")
}

/**
 * A fresh property search (by destination or by map area) and the sort sheet's own presenter
 * (what it pre-selects the first time it opens on a screen) each default an unspecified sort
 * to Recommended -- a Kotlin default-argument constructor in the first two cases, a plain
 * field initializer in the third. Each has exactly one static read of
 * `SortOrder.RECOMMENDED` doing that; redirecting it to a new field that starts as
 * Recommended and is overwritten with whatever the sort picker's own confirm step hands back
 * keeps the last sort you actually picked (lowest price, best rated, ...) for new searches
 * instead. In-memory only: it resets to Recommended on the next app start, same as
 * Booking.com's equivalent patch.
 */
@Suppress("unused")
val rememberSortPatch = bytecodePatch(
    name = "Remember result sort",
    description = "New searches keep the sort order you last picked instead of resetting to Recommended.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOSTELWORLD)

    execute {
        val sortOrderEnum = mutableClassDefByOrNull(SORT_ORDER) ?: throw PatchException("$SORT_ORDER not found")

        // 1. A new static field holding the last sort the user actually picked.
        sortOrderEnum.fields.add(
            ImmutableField(SORT_ORDER, LAST_SORT_FIELD, SORT_ORDER, (AccessFlags.PUBLIC.value or AccessFlags.STATIC.value), null, null, null).toMutable(),
        )

        // 2. Starts out as Recommended: seeded at the end of the enum's own <clinit>, after
        // every constant (RECOMMENDED among them) is already assigned.
        val clinit = sortOrderEnum.methods.firstOrNull { it.name == "<clinit>" } ?: throw PatchException("$SORT_ORDER: no <clinit>")
        val returnIndex = clinit.implementation!!.instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
        if (returnIndex < 0) throw PatchException("$SORT_ORDER: <clinit> has no return-void")
        clinit.addInstructionsAtLabel(
            returnIndex,
            """
                sget-object v0, $SORT_ORDER->$RECOMMENDED:$SORT_ORDER
                sput-object v0, $SORT_ORDER->$LAST_SORT_FIELD:$SORT_ORDER
            """,
        )

        // 3. The three defaults.
        val destinationCtor = mutableClassDefBy(SEARCH_BY_DESTINATION).methods.filter { it.name == "<init>" }.maxByOrNull { it.parameterTypes.size }
            ?: throw PatchException("$SEARCH_BY_DESTINATION: no constructor")
        redirectDefaultSort(destinationCtor)

        val mapAreaCtor = mutableClassDefBy(SEARCH_BY_MAP_AREA).methods.filter { it.name == "<init>" }.maxByOrNull { it.parameterTypes.size }
            ?: throw PatchException("$SEARCH_BY_MAP_AREA: no constructor")
        redirectDefaultSort(mapAreaCtor)

        val presenterCtor = mutableClassDefBy(SORT_PRESENTER).methods.firstOrNull { it.name == "<init>" }
            ?: throw PatchException("$SORT_PRESENTER: no constructor")
        redirectDefaultSort(presenterCtor)

        // 4. Remembers it: the sort picker's own confirm step hands the picked value straight
        // to this (SortOrder)V method, right before the screen closes with it as the result.
        val commit = mutableClassDefBy(SORT_PICKER_ACTIVITY).methods.firstOrNull {
            it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(SORT_ORDER)
        } ?: throw PatchException("$SORT_PICKER_ACTIVITY: its ($SORT_ORDER)V commit method was not found")
        commit.addInstructionsAtLabel(0, "sput-object p1, $SORT_ORDER->$LAST_SORT_FIELD:$SORT_ORDER")
    }
}
