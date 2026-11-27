package org.ungoogled.patches.kayak

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_KAYAK
import org.ungoogled.patches.kayak.KayakConstants.COMPATIBILITY_MOMONDO
import org.ungoogled.patches.kayak.KayakConstants.KAYAK_EXTENSION
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val SORT = "Lorg/ungoogled/kayak/Sort;"

/** Every vertical's sort enum has a constant with this key: its "Cheapest" sort. */
private const val CHEAPEST_KEY = "price-cheapest"

/** Flights: the sort enum ("Best" is "recommended-best"), the search request holding it, the enum-to-API mapper. */
private const val FLIGHTS_BEST_KEY = "recommended-best"
private const val FLIGHT_REQUEST = "Lcom/kayak/android/search/flight/data/model/StreamingFlightSearchRequest;"
private const val FLIGHTS_BEST_API = "bestflight_a"

/** Stays: the sort enum ("Recommended" is "best-valued"), the sorting a search carries, the poll parameter builder. */
private const val STAYS_BEST_KEY = "best-valued"
private const val STAYS_SORTING = "StaySearchRequestSorting(sortMode="
private const val STAYS_REQUEST = "Lcom/kayak/android/stays/api/search/model/StaysSearchRequest;"
private const val STAYS_FILTERS = "Lcom/kayak/android/search/hotels/data/remote/model/filter/StaysFilterSelections;"

/** Cars: the sort enum (it also has "distance-city-center") and the search state holding it. */
private const val CARS_OTHER_KEY = "distance-city-center"
private const val CAR_STATE = "CarSearchState(currentResults="

/** The enum whose static initializer loads both keys. */
private fun BytecodePatchContext.sortEnum(other: String, what: String): ClassDef =
    classesUsing(CHEAPEST_KEY).singleOrNull { c ->
        c.methods.any { it.name == "<clinit>" && it.usesString(CHEAPEST_KEY) && it.usesString(other) }
    } ?: throw PatchException("$what sort enum not found")

/** Replaces the body of the extension's stub [name]() with [smali] (two instructions, like the stub's). */
private fun BytecodePatchContext.replaceStub(name: String, smali: String) {
    val stub = mutableClassDefBy(SORT).methods.singleOrNull { it.name == name && it.parameterTypes.isEmpty() }
        ?: throw PatchException("Sort.$name() not found")
    val count = stub.implementation!!.instructions.size
    stub.replaceInstructions(0, smali)
    if (stub.implementation!!.instructions.size != count) throw PatchException("Sort.$name() is not a two-instruction stub")
}

/** The one ()[enum] getter of [type], each return passed through the static [hook] (Object) -> Object. */
private fun BytecodePatchContext.wrapSortGetter(type: String, enum: String, hook: String, what: String) {
    val getters = mutableClassDefBy(type).methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.isEmpty() && it.returnType == enum && it.implementation != null
    }
    val getter = getters.singleOrNull() ?: throw PatchException("$what: expected one sort getter, found ${getters.size}")
    val returns = getter.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }.map { it.index }
    if (returns.isEmpty()) throw PatchException("$what: sort getter has no return")
    for (index in returns.reversed()) {
        val value = (getter.implementation!!.instructions[index] as OneRegisterInstruction).registerA
        getter.addInstructionsAtLabel(
            index,
            """
                invoke-static/range { v$value .. v$value }, $SORT->$hook(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v$value
                check-cast v$value, $enum
            """,
        )
    }
}

/** The parameter register (pN) of [method]'s parameter number [index]. */
private fun MutableMethod.parameterRegister(index: Int): Int =
    (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1) +
        parameterTypes.take(index).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }

/**
 * New searches ask KAYAK for the sort last picked in that vertical (flights, stays, cars), cheapest first
 * until one is picked; KAYAK otherwise leaves it to its server's "Best" / "Recommended" ranking. The sort can
 * still be changed on the results screen, and the change is what the next search starts with.
 */
@Suppress("unused")
val sortByPricePatch = bytecodePatch(
    name = "Sort by price",
    description = "Results open sorted cheapest first, or by the sort you last picked.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_KAYAK, COMPATIBILITY_MOMONDO)
    extendWith(KAYAK_EXTENSION)

    val remember = booleanOption(
        key = "rememberSort",
        default = true,
        title = "Remember sort",
        description = "New searches use the sort you last picked instead of cheapest first.",
        required = true,
    )

    execute {
        if (remember.value != true) replaceStub("remember", "const/4 v0, 0x0\nreturn v0")

        // Flights: the search request's sort (null unless one was carried over) becomes the remembered or
        // cheapest one; the sort sent to KAYAK's flight API (first page and every change) is remembered.
        val flightSort = sortEnum(FLIGHTS_BEST_KEY, "flight")
        replaceStub("flightSortType", "const-class v0, ${flightSort.type}\nreturn-object v0")
        wrapSortGetter(FLIGHT_REQUEST, flightSort.type, "flights", "flight search request")
        val mappers = methodsUsing(FLIGHTS_BEST_API).filter { (_, m) ->
            AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "Ljava/lang/String;" &&
                m.parameterTypes.map(CharSequence::toString) == listOf(flightSort.type)
        }
        val mapper = mappers.singleOrNull() ?: throw PatchException("flight sort API mapper: expected one, found ${mappers.size}")
        mutable(mapper.first, mapper.second).addInstructionsAtLabel(0, "invoke-static/range { p0 .. p0 }, $SORT->flightsPicked(Ljava/lang/Object;)V")

        // Stays: the poll parameters are built from the search's sorting (null: KAYAK's "Recommended"), which
        // becomes the remembered or cheapest one; a sorting the search has is remembered.
        sortEnum(STAYS_BEST_KEY, "stay")
        val sorting = dataClass(STAYS_SORTING).type
        val builders = mutableListOf<Pair<ClassDef, com.android.tools.smali.dexlib2.iface.Method>>()
        classDefForEach { c ->
            for (m in c.methods) {
                if (m.parameterTypes.map(CharSequence::toString) == listOf("J", STAYS_REQUEST, sorting, STAYS_FILTERS)) builders += c to m
            }
        }
        val builder = builders.singleOrNull() ?: throw PatchException("stays poll parameter builder: expected one, found ${builders.size}")
        mutable(builder.first, builder.second).apply {
            if (localRegisters() < 2) throw PatchException("stays poll parameter builder has too few registers")
            val p = parameterRegister(2)
            addInstructionsAtLabel(
                0,
                """
                    move-object/from16 v0, p$p
                    const-class v1, $sorting
                    invoke-static { v0, v1 }, $SORT->stays(Ljava/lang/Object;Ljava/lang/Class;)Ljava/lang/Object;
                    move-result-object v0
                    check-cast v0, $sorting
                    move-object/from16 p$p, v0
                """,
            )
        }

        // Cars: the search state's sort (null: KAYAK's "Recommended") becomes the remembered or cheapest one.
        val carSort = sortEnum(CARS_OTHER_KEY, "car")
        replaceStub("carSortType", "const-class v0, ${carSort.type}\nreturn-object v0")
        wrapSortGetter(dataClass(CAR_STATE).type, carSort.type, "cars", "car search state")
    }
}
