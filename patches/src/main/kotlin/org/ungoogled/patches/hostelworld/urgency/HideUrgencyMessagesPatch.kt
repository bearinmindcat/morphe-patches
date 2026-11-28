package org.ungoogled.patches.hostelworld.urgency

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_HOSTELWORLD
import org.ungoogled.patches.shared.replaceBlockAtLabel

private const val ROOM_MAPPER = "Lhy/j;"
private const val PROPERTY_PRESENTER = "Lsb0/q;"
private const val ROOM_DORM = "Lcom/hostelworld/app/domain/models/Room\$Dorm;"
private const val ROOM_PRIVATE_ROOM = "Lcom/hostelworld/app/domain/models/Room\$PrivateRoom;"
private const val PROPERTY_VIEW = "Lfb0/k;"
private const val PROPERTY_STRINGS = "Llb0/b;"
private const val PROPERTY = "Lcom/hostelworld/app/domain/models/Property;"

/**
 * Hostelworld has no paid/sponsored property placements (unlike Booking.com) and shows the
 * same "Total" price with a factual "taxes included"/"taxes not included" disclaimer either
 * way (a fact about that property's own pricing, not a client-side toggle) -- neither is a
 * dark pattern here. What it does have, same family as Booking.com's urgency messages:
 *
 * - "Only N beds/rooms left" on dorm/private-room rows. The room-list mapper computes a
 *   tiered "is scarce" flag per room (thresholds of 2, 3 or 5 depending on the room's own
 *   size) that gates the red badge in the room's UI model (the model's own field is named
 *   `isScarce`); the two methods that compute it take the room and return only that boolean,
 *   so returning false unconditionally removes the badge without touching the count or the
 *   room data itself ("Fully booked" style facts elsewhere are untouched).
 * - "This property has been booked N times today", shown once the property's own
 *   (server-reported) booking count reaches 5. `Property`'s own Kotlin names (including its
 *   getter for this count) are only recovered for display by tools reading its `@Metadata` --
 *   the compiled member names are just as R8-renamed as everywhere else in this bundle, so the
 *   method that decides this is found structurally instead: the one (Property)V method that
 *   formats the badge's text through the one method of the property-strings interface typed
 *   (Int) -> CharSequence (its own name changes too, but that signature is unique to it).
 */
@Suppress("unused")
val hideUrgencyMessagesPatch = bytecodePatch(
    name = "Hide urgency messages",
    description = "Hides the \"Only N beds/rooms left\" and \"Booked N times today\" badges.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_HOSTELWORLD)

    execute {
        val roomMapper = mutableClassDefByOrNull(ROOM_MAPPER) ?: throw PatchException("$ROOM_MAPPER not found")
        listOf(ROOM_DORM to "dorm", ROOM_PRIVATE_ROOM to "private room").forEach { (roomType, what) ->
            val matches = roomMapper.methods.filter {
                it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf(roomType)
            }
            val method = matches.singleOrNull()
                ?: throw PatchException("Hostelworld's $what scarcity check: expected one ($roomType)Z method, found ${matches.size}")
            method.replaceBlockAtLabel(0, "const/4 v0, 0x0\nreturn v0")
        }

        val propertyPresenter = mutableClassDefByOrNull(PROPERTY_PRESENTER) ?: throw PatchException("$PROPERTY_PRESENTER not found")
        val booked = propertyPresenter.methods.firstOrNull { method ->
            method.returnType == "V" &&
                method.parameterTypes.map(CharSequence::toString) == listOf(PROPERTY) &&
                method.implementation?.instructions?.any { ins ->
                    val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
                    ref?.definingClass == PROPERTY_STRINGS &&
                        ref.parameterTypes.map { it.toString() } == listOf("I") &&
                        ref.returnType == "Ljava/lang/CharSequence;"
                } == true
        } ?: throw PatchException("Hostelworld's 'booked N times today' check ($PROPERTY)V calling $PROPERTY_STRINGS->(I)Ljava/lang/CharSequence; not found")
        val viewField = propertyPresenter.fields.firstOrNull { it.type == PROPERTY_VIEW }
            ?: throw PatchException("$PROPERTY_PRESENTER no longer keeps its view as a field of type $PROPERTY_VIEW")
        booked.replaceBlockAtLabel(
            0,
            """
                iget-object v0, p0, $PROPERTY_PRESENTER->${viewField.name}:$PROPERTY_VIEW
                invoke-interface { v0 }, $PROPERTY_VIEW->Wf()V
                return-void
            """,
        )
    }
}
