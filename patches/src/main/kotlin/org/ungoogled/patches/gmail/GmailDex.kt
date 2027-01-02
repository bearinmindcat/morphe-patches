package org.ungoogled.patches.gmail

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** The string a const-string (or /jumbo) loads, or null. */
internal fun Instruction.stringOrNull(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) {
        ((this as ReferenceInstruction).reference as StringReference).string
    } else {
        null
    }

/** One method and the class it is in. */
internal class Found(val classDef: ClassDef, val method: Method) {
    val type: String get() = classDef.type
}

/**
 * Every method of Gmail's own code (not the extension's) that loads one of [wanted]: string to the methods
 * using it. Uses the patcher's index of string literals, so it does not walk the whole app.
 */
internal fun BytecodePatchContext.methodsUsing(wanted: Set<String>): Map<String, List<Found>> {
    val found = HashMap<String, MutableList<Found>>()
    for (string in wanted) {
        for (classDef in classDefByStrings(string, StringComparisonType.EQUALS)) {
            if (classDef.type.startsWith("Lorg/ungoogled/")) continue
            for (method in classDef.methods) {
                if (method.implementation?.instructions?.any { it.stringOrNull() == string } == true) {
                    found.getOrPut(string) { mutableListOf() } += Found(classDef, method)
                }
            }
        }
    }
    return found
}

/** The classes of Gmail's own code whose static initializer loads [string] (a class's own logger name). */
internal fun BytecodePatchContext.classesLogging(string: String): List<ClassDef> =
    classDefByStrings(string, StringComparisonType.EQUALS).filter { c ->
        !c.type.startsWith("Lorg/ungoogled/") &&
            c.methods.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions?.any { it.stringOrNull() == string } == true
    }

/** The single method that loads [string], or a PatchException naming [what]. */
internal fun Map<String, List<Found>>.single(string: String, what: String): Found {
    val all = this[string].orEmpty()
    return all.singleOrNull() ?: throw PatchException("$what: expected one method using \"$string\", found ${all.size}")
}

/** The mutable copy of [found]'s method. */
internal fun BytecodePatchContext.mutable(found: Found) =
    mutableClassDefBy(found.type).methods.single {
        it.name == found.method.name && it.parameterTypes == found.method.parameterTypes && it.returnType == found.method.returnType
    }

/**
 * [type] itself, or its superclass if Gmail turned [type] into an empty shim subclass -- no methods of its own,
 * just the old class name kept (for a Parcelable CREATOR field whose name is part of the serialized format) while
 * every real method and field moved to a renamed/repackaged superclass. Seen in the 2026.12.07 release for
 * `com/android/mail/providers/Settings` and `com/android/mail/utils/NonGoogleAccountNotificationActionUtils$NotificationAction`.
 */
internal fun BytecodePatchContext.unshim(type: String): String {
    val shim = classDefByOrNull(type) ?: throw PatchException("$type not found")
    // A plain shim still gets a <clinit> if its kept CREATOR field is copied from the superclass's (a non-constant
    // initializer), so "has any method at all" is not a safe test; compare method counts against the superclass
    // instead -- the real holder has far more (constructors, writeToParcel, ...) than an empty shim's 0-1.
    val superType = shim.superclass ?: return type
    val superDef = classDefByOrNull(superType) ?: return type
    return if (superDef.methods.count() > shim.methods.count()) superType else type
}

private const val MULTILINE_CHECKBOX_PREFERENCE_2611 = "Lcom/android/mail/ui/settings/preference/MultilineCheckboxPreference;"
private const val MULTILINE_CHECKBOX_PREFERENCE_2612 = "Lcom/google/android/apps/gmail/libraries/settings/preference/MultilineCheckboxPreference;"

/**
 * com.android.mail.ui.settings.preference.MultilineCheckboxPreference, dotted, as a `<Preference>` XML tag name --
 * used by several General-settings rows. 2026.12.07 repackaged the class (no shim left behind, unlike the classes
 * [unshim] covers), so a resourcePatch alone cannot tell which path is real; [gmailResolveMultilineCheckboxPreferencePatch]
 * (a bytecodePatch, which can) fills this in before any resourcePatch that reads it runs.
 */
internal var multilineCheckboxPreferenceClass: String = "com.android.mail.ui.settings.preference.MultilineCheckboxPreference"
    private set

internal val gmailResolveMultilineCheckboxPreferencePatch = bytecodePatch(
    description = "Finds the General-settings checkbox row's class, wherever Gmail's build moved it.",
) {
    execute {
        val type = when {
            classDefByOrNull(MULTILINE_CHECKBOX_PREFERENCE_2611) != null -> MULTILINE_CHECKBOX_PREFERENCE_2611
            classDefByOrNull(MULTILINE_CHECKBOX_PREFERENCE_2612) != null -> MULTILINE_CHECKBOX_PREFERENCE_2612
            else -> throw PatchException("MultilineCheckboxPreference not found at either known path")
        }
        multilineCheckboxPreferenceClass = type.removePrefix("L").removeSuffix(";").replace('/', '.')
    }
}
