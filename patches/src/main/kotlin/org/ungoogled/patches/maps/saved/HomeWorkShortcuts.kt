package org.ungoogled.patches.maps.saved

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val SAVED_PLACES = "Lorg/ungoogled/ui/SavedPlaces;"
private const val IMMUTABLE_LIST = "Lcom/google/common/collect/ImmutableList;"

/**
 * Home and Work as quick buttons (issue #252). With the search box empty -- on the home screen and when
 * picking a start or destination in directions -- Maps shows its "Home" and "Work" shortcuts, read off the
 * Google account's personal places; signed out both said "Set location" and asked to sign in. The alias
 * card's update now goes through SavedPlaces.withLocalAliases, which adds Local saved's Home and Work as
 * Maps' own personal places when the account has none, so a tap starts directions or fills the waypoint
 * as it does for an account's. With [setFlow] (Ungoogled Maps, no account at all) Maps' "set Home / Work"
 * opens Maps' own "Add a place" search instead, and the place picked there becomes Local saved's Home or Work.
 */
internal fun BytecodePatchContext.homeWorkShortcuts(featureType: String, positionType: String, setFlow: Boolean) {
    fun Instruction.ref() = (this as? ReferenceInstruction)?.reference
    fun params(m: Method) = m.parameterTypes.map(CharSequence::toString)
    fun enumField(type: String, name: String): String {
        val code = classDefByOrNull(type)?.methods?.firstOrNull { it.name == "<clinit>" }?.implementation?.instructions?.toList()
            ?: throw PatchException("$type has no static initializer")
        val at = code.indexOfFirst { (it.ref() as? StringReference)?.string == name }
        if (at < 0) throw PatchException("$type has no $name")
        return code.drop(at).firstNotNullOfOrNull { insn ->
            (insn.ref() as? FieldReference)?.takeIf { insn.opcode == Opcode.SPUT_OBJECT && it.type == type && it.definingClass == type }?.name
        } ?: throw PatchException("$type's $name constant not found")
    }

    // ---- the alias card: Home and Work, looked up in the account's personal places -----------
    val updates = mutableListOf<Pair<String, Method>>()
    classDefForEach { c ->
        if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in c.methods) {
            if (m.implementation?.instructions?.any { (it.ref() as? StringReference)?.string == "AliasCardViewModelManager.backgroundUpdate" } == true) {
                updates += c.type to m
            }
        }
    }
    val (updateType, found) = updates.singleOrNull()
        ?: throw PatchException("expected one alias card update, found ${updates.map { "${it.first}->${it.second.name}" }}")
    val update = mutableClassDefBy(updateType).methods.single { it.name == found.name && it.parameterTypes == found.parameterTypes }
    val code = update.implementation!!.instructions.toList()
    // The first lookup: sget <alias enum>.HOME, then a static (List, enum) -> personal place.
    class Lookup(val sget: Int, val call: MethodReference, val list: Int)
    val lookup = code.indices.firstNotNullOfOrNull { i ->
        if (code[i].opcode != Opcode.SGET_OBJECT) return@firstNotNullOfOrNull null
        val enumType = (code[i].ref() as FieldReference).type
        val next = code.getOrNull(i + 1) as? Instruction35c ?: return@firstNotNullOfOrNull null
        val call = next.reference as? MethodReference ?: return@firstNotNullOfOrNull null
        if (next.opcode != Opcode.INVOKE_STATIC || call.parameterTypes.map(CharSequence::toString) != listOf("Ljava/util/List;", enumType)) {
            return@firstNotNullOfOrNull null
        }
        if (classDefByOrNull(enumType)?.superclass != "Ljava/lang/Enum;" || next.registerD != (code[i] as OneRegisterInstruction).registerA) {
            return@firstNotNullOfOrNull null
        }
        Lookup(i, call, next.registerC)
    } ?: throw PatchException("alias card no longer looks Home up in a list")
    val aliasEnum = lookup.call.parameterTypes[1].toString()
    val aliasType = lookup.call.returnType
    val home = enumField(aliasEnum, "HOME")
    val work = enumField(aliasEnum, "WORK")
    if ((code[lookup.sget].ref() as FieldReference).name != home) throw PatchException("alias card's first lookup is not Home")
    // The list it looks in is the personal places, an ImmutableList (read off the controller's field).
    if (code.none { it.opcode == Opcode.IGET_OBJECT && (it.ref() as FieldReference).type == IMMUTABLE_LIST }) {
        throw PatchException("alias card no longer reads the personal places list")
    }
    if (lookup.list > 15) throw PatchException("alias card's list register is out of range")
    // At the lookup's label: both ways of building the list end there.
    update.addInstructionsAtLabel(
        lookup.sget,
        """
            invoke-static { v${lookup.list} }, $SAVED_PLACES->withLocalAliases(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v${lookup.list}
            check-cast v${lookup.list}, $IMMUTABLE_LIST
        """,
    )

    // ---- the card's update, asked again when Local saved's Home or Work changes ---------------
    // Maps reworks the card when the page opens or the account's places change; a Home set from the card
    // itself would otherwise keep saying "Set location" until the page is opened again.
    val managers = mutableListOf<Pair<String, Method>>()
    classDefForEach { c ->
        if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in c.methods) {
            if (AccessFlags.STATIC.isSet(m.accessFlags) || m.parameterTypes.isNotEmpty() || m.returnType == "V") continue
            if (m.implementation?.instructions?.any { (it.ref() as? StringReference)?.string == "AliasCardViewModelManager.asyncUpdate" } == true) {
                managers += c.type to m
            }
        }
    }
    val (managerType, asyncFound) = managers.singleOrNull()
        ?: throw PatchException("expected one alias card manager update, found ${managers.map { "${it.first}->${it.second.name}" }}")
    mutableClassDefBy(managerType).methods.single { it.name == asyncFound.name && it.parameterTypes.isEmpty() }
        .addInstructions(0, "invoke-static { p0 }, $SAVED_PLACES->aliasCardManager(Ljava/lang/Object;)V")
    if (!AccessFlags.PUBLIC.isSet(classDefBy(managerType).accessFlags)) {
        mutableClassDefBy(managerType).apply { accessFlags = accessFlags or AccessFlags.PUBLIC.value }
    }
    val asyncPublic = AccessFlags.PUBLIC.isSet(asyncFound.accessFlags)
    if (!asyncPublic) throw PatchException("$managerType->${asyncFound.name} is not public")

    // ---- the card is on the page only for an account (with its personal places on) ---------------
    // The search page adds the alias card after two checks: signed in, then the account's personal places
    // (or a server flag) on. Each answer goes through SavedPlaces.aliasCard, which also says yes when Local
    // saved has Home or Work, and always in Ungoogled Maps (whose "Set location" sets them).
    val cardTypes = mutableListOf<String>()
    classDefForEach { c ->
        if (c.methods.any { m -> m.implementation?.instructions?.any { (it.ref() as? StringReference)?.string == "AliasCardViewModelImpl.update" } == true }) {
            cardTypes += c.type
        }
    }
    val cardType = cardTypes.singleOrNull() ?: throw PatchException("expected one alias card, found $cardTypes")
    val pages = mutableListOf<Pair<String, Method>>()
    classDefForEach { c ->
        if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in c.methods) {
            val code = m.implementation?.instructions ?: continue
            val reads = code.any {
                it.opcode == Opcode.IGET_OBJECT && (it.ref() as FieldReference).let { f -> f.type == cardType && f.definingClass != c.type }
            }
            // (The card's own update reads it too; the page is the one that asks about the account.)
            val asks = code.any {
                (it.ref() as? MethodReference)?.let { r -> r.returnType == "Z" && r.parameterTypes.map(CharSequence::toString) == listOf("Landroid/accounts/Account;") } == true
            }
            if (reads && asks) pages += c.type to m
        }
    }
    val (pageType, pageFound) = pages.singleOrNull()
        ?: throw PatchException("expected one search page adding the alias card, found ${pages.map { "${it.first}->${it.second.name}" }}")
    val page = mutableClassDefBy(pageType).methods.single { it.name == pageFound.name && it.parameterTypes == pageFound.parameterTypes }
    val pageCode = page.implementation!!.instructions.toList()
    val cardRead = pageCode.indexOfFirst { it.opcode == Opcode.IGET_OBJECT && (it.ref() as FieldReference).type == cardType }
    fun isTest(i: Int) = pageCode[i].opcode == Opcode.MOVE_RESULT && pageCode.getOrNull(i + 1)?.let {
        (it.opcode == Opcode.IF_EQZ || it.opcode == Opcode.IF_NEZ) &&
            (it as OneRegisterInstruction).registerA == (pageCode[i] as OneRegisterInstruction).registerA
    } == true
    // Signed in: the last no-argument boolean call tested before the card is read.
    val signedIn = (cardRead - 1 downTo maxOf(0, cardRead - 6)).firstOrNull { i ->
        isTest(i) && (pageCode[i - 1].ref() as? MethodReference)?.let { it.returnType == "Z" && it.parameterTypes.isEmpty() } == true
    } ?: throw PatchException("search page no longer checks the account before the alias card")
    // Personal places on: the account test after it.
    val placesOn = (cardRead + 1 until minOf(pageCode.size, cardRead + 20)).firstOrNull { i ->
        isTest(i) && (pageCode[i - 1].ref() as? MethodReference)?.let {
            it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/accounts/Account;")
        } == true
    } ?: throw PatchException("search page no longer checks the account's personal places")
    // Later first, so the earlier index stays put.
    for (i in listOf(placesOn, signedIn)) {
        val register = (pageCode[i] as OneRegisterInstruction).registerA
        if (pageCode[i + 1].location.labels.isNotEmpty() || register > 15) throw PatchException("search page's alias card test changed shape")
        page.addInstructions(
            i + 1,
            """
                invoke-static { v$register }, $SAVED_PLACES->aliasCard(Z)Z
                move-result v$register
            """,
        )
    }

    // ---- Maps' personal place, made for Local saved's Home or Work ---------------------------
    val alias = classDefByOrNull(aliasType) ?: throw PatchException("$aliasType not found")
    val string = "Ljava/lang/String;"
    val ctor = alias.methods.singleOrNull { m ->
        m.name == "<init>" && params(m).let { p ->
            p.size == 11 && p[0] == string && p[1] == "J" && p[2] == "J" && p[3] == aliasEnum && p[4] == "Ljava/lang/Long;" &&
                p[5] == featureType && p[6] == string && p[7] == positionType && p[8] == string
        }
    } ?: throw PatchException("$aliasType has no (id, times, kind, server id, feature id, address, position, nickname, ...) constructor")
    val kindField = alias.fields.singleOrNull { it.type == aliasEnum && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: throw PatchException("$aliasType keeps no single kind")
    // The extension uses them directly (an R8 update can make any of them package-private).
    listOf(aliasType, aliasEnum, featureType, positionType).forEach {
        val c = mutableClassDefBy(it)
        if (!AccessFlags.PUBLIC.isSet(c.accessFlags)) c.accessFlags = c.accessFlags or AccessFlags.PUBLIC.value
    }
    mutableClassDefBy(aliasType).apply {
        val hidden = AccessFlags.PRIVATE.value or AccessFlags.PROTECTED.value
        fun open(flags: Int) = if (AccessFlags.PUBLIC.isSet(flags)) flags else (flags and hidden.inv()) or AccessFlags.PUBLIC.value
        methods.filter { it.name == "<init>" && it.parameterTypes == ctor.parameterTypes }.forEach { it.accessFlags = open(it.accessFlags) }
        fields.filter { it.name == kindField.name && it.type == aliasEnum }.forEach { it.accessFlags = open(it.accessFlags) }
    }
    val extension = mutableClassDefBy(SAVED_PLACES)
    fun replace(name: String, parameters: List<String>, returnType: String, registers: Int, smali: String) {
        extension.methods.remove(extension.methods.singleOrNull { it.name == name } ?: throw PatchException("SavedPlaces.$name stub missing"))
        extension.methods.add(
            ImmutableMethod(
                SAVED_PLACES, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returnType,
                AccessFlags.STATIC.value, null, null, MutableMethodImplementation(registers),
            ).toMutable().apply { addInstructions(0, smali) },
        )
    }
    replace(
        "aliasType", listOf("Ljava/lang/Object;"), "I", 3,
        """
            instance-of v0, p0, $aliasType
            if-eqz v0, :other
            check-cast p0, $aliasType
            iget-object v0, p0, $aliasType->${kindField.name}:$aliasEnum
            sget-object v1, $aliasEnum->$home:$aliasEnum
            if-ne v0, v1, :not_home
            const/4 v0, 0x1
            return v0
            :not_home
            sget-object v1, $aliasEnum->$work:$aliasEnum
            if-ne v0, v1, :other
            const/4 v0, 0x2
            return v0
            :other
            const/4 v0, 0x0
            return v0
        """,
    )
    // (kind, feature id high, low, lat, lng, address): 16 locals, then the 10 parameter registers.
    replace(
        "newAlias", listOf("I", "J", "J", "D", "D", string), "Ljava/lang/Object;", 26,
        """
            new-instance v0, $aliasType
            const-string v1, ""
            const-wide/16 v2, 0x0
            const-wide/16 v4, 0x0
            sget-object v6, $aliasEnum->$home:$aliasEnum
            move/from16 v14, p0
            const/4 v15, 0x2
            if-ne v14, v15, :kind_done
            sget-object v6, $aliasEnum->$work:$aliasEnum
            :kind_done
            const-wide/16 v14, 0x0
            invoke-static { v14, v15 }, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;
            move-result-object v7
            new-instance v8, $featureType
            move-wide/from16 v10, p1
            move-wide/from16 v12, p3
            invoke-direct { v8, v10, v11, v12, v13 }, $featureType-><init>(JJ)V
            move-object/from16 v9, p9
            new-instance v10, $positionType
            move-wide/from16 v12, p5
            move-wide/from16 v14, p7
            invoke-direct { v10, v12, v13, v14, v15 }, $positionType-><init>(DD)V
            const/4 v11, 0x0
            const/4 v12, 0x0
            const/4 v13, 0x0
            invoke-direct/range { v0 .. v13 }, $aliasType-><init>(${params(ctor).joinToString("")})V
            return-object v0
        """,
    )

    // ---- the waypoint made from a personal place --------------------------------------------
    // Maps' Home waypoint carries the Home entity type, which Google's server answers from the account
    // ("Something went wrong" signed out); one made from Local saved's goes as a plain place named Home.
    fun enumNames(type: String) = classDefByOrNull(type)?.methods?.firstOrNull { it.name == "<clinit>" }?.implementation
        ?.instructions?.mapNotNull { (it.ref() as? StringReference)?.string }?.toSet().orEmpty()
    val converters = mutableListOf<Pair<String, Method>>()
    classDefForEach { c ->
        if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in c.methods) {
            if (params(m) != listOf(aliasType) || m.returnType == "V") continue
            val typed = m.implementation?.instructions?.any { insn ->
                insn.opcode == Opcode.INVOKE_STATIC && (insn.ref() as MethodReference).let { r ->
                    r.parameterTypes.map(CharSequence::toString) == listOf(aliasEnum) && "ENTITY_TYPE_DEFAULT" in enumNames(r.returnType)
                }
            } == true
            if (typed) converters += c.type to m
        }
    }
    val (converterType, converterFound) = converters.singleOrNull()
        ?: throw PatchException("expected one personal place -> waypoint conversion, found ${converters.map { "${it.first}->${it.second.name}" }}")
    mutableClassDefBy(converterType).methods.single { it.name == converterFound.name && it.parameterTypes == converterFound.parameterTypes }.apply {
        val insns = implementation!!.instructions.toList()
        val call = insns.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_STATIC && (insn.ref() as MethodReference).parameterTypes.map(CharSequence::toString) == listOf(aliasEnum)
        }
        val entityType = (insns[call].ref() as MethodReference).returnType
        val result = insns.getOrNull(call + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
            ?: throw PatchException("waypoint conversion no longer keeps its entity type")
        val alias = implementation!!.registerCount - 1
        if (result.registerA > 15 || alias > 15 || insns[call + 2].location.labels.isNotEmpty()) {
            throw PatchException("waypoint conversion changed shape")
        }
        addInstructions(
            call + 2,
            """
                invoke-static { p1, v${result.registerA} }, $SAVED_PLACES->waypointType(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v${result.registerA}
                check-cast v${result.registerA}, $entityType
            """,
        )
    }

    replace(
        "updateAliasCard",listOf("Ljava/lang/Object;"), "V", 1,
        """
            check-cast p0, $managerType
            invoke-virtual { p0 }, $managerType->${asyncFound.name}()${asyncFound.returnType}
            return-void
        """,
    )

    if (!setFlow) return

    // ---- "Set location": Maps' Home / Work setter opens the extension's instead -------------
    // Its one way in for Home and Work, the method that sends Home and Work to the Google account's own
    // settings page (or Maps' address search): the only method naming both of these.
    val setters = mutableListOf<Pair<String, Method>>()
    classDefForEach { c ->
        if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in c.methods) {
            val strings = m.implementation?.instructions?.mapNotNull { (it.ref() as? StringReference)?.string }?.toSet() ?: continue
            if ("com.google.android.gms.accountsettings.action.VIEW_SETTINGS" in strings && "serializableAliasFlowData" in strings) setters += c.type to m
        }
    }
    val (setterType, setterFound) = setters.singleOrNull()
        ?: throw PatchException("expected one Home / Work setter, found ${setters.map { "${it.first}->${it.second.name}" }}")
    val setter = mutableClassDefBy(setterType).methods.single { it.name == setterFound.name && it.parameterTypes == setterFound.parameterTypes }
    val request = setter.parameterTypes.firstOrNull()?.toString() ?: throw PatchException("Home / Work setter takes no request")
    if (setter.returnType != "V") throw PatchException("Home / Work setter no longer returns void")
    val requestKind = classDefByOrNull(request)?.fields?.singleOrNull { it.type == aliasEnum && !AccessFlags.STATIC.isSet(it.accessFlags) }
        ?: throw PatchException("$request keeps no single personal place kind")
    if (setter.implementation!!.registerCount - setter.parameterTypes.size - 1 < 1) throw PatchException("Home / Work setter has no room for the hook")
    setter.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p1
            iget-object v0, v0, $request->${requestKind.name}:$aliasEnum
            invoke-static { v0 }, $SAVED_PLACES->setAlias(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :maps_set_alias
            return-void
        """,
        ExternalLabel("maps_set_alias", setter.implementation!!.instructions.first()),
    )
}
