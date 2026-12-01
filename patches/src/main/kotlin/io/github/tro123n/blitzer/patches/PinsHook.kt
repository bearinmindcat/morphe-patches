package io.github.tro123n.blitzer.patches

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
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import java.util.logging.Logger

/** What Maps' "lat/lng: (" toString belongs to: its LatLng. */
private fun BytecodePatchContext.latLngType(): String {
    val found = mutableSetOf<String>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (m.name != "toString" || m.parameterTypes.isNotEmpty()) continue
            if (m.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "lat/lng: (" }) found += c.type
        }
    }
    return found.singleOrNull() ?: throw PatchException("expected one LatLng, found $found")
}

/**
 * Blitzer.de's and Waze's pins on Maps' own map, as its personal places (Pins). Signed in, Maps draws the account's
 * personal places through PersonalPlaceLabelGenerator; its place setter now goes through Pins.withPins, which adds the
 * pins, built as Maps builds its own places (the personal place factory and builder, the saved list description).
 * Maps hides the generator whenever a route is drawn; its visibility toggle asks Pins.visible first, which keeps it
 * shown while pins can be drawn. Everything is found by trace labels, toString texts, enum names and shapes; nothing
 * is changed until all of it is found.
 *
 * Other bundles may hook the same three methods (bearinmind's Local saved and speed cameras do): ours go after theirs
 * where a value is handed on (afterForeignHooks), and the methods added to Maps' classes have names of our own.
 */
private val logger = Logger.getLogger("BlitzerPatch")

internal fun BytecodePatchContext.hookPins() {
    fun Instruction.ref() = (this as? ReferenceInstruction)?.reference
    fun params(m: Method) = m.parameterTypes.map(CharSequence::toString)
    fun isEnum(type: String) = classDefByOrNull(type)?.superclass == "Ljava/lang/Enum;"
    fun enumNames(type: String) = classDefByOrNull(type)?.methods?.firstOrNull { it.name == "<clinit>" }?.implementation
        ?.instructions?.mapNotNull { (it.ref() as? StringReference)?.string }?.toSet().orEmpty()
    val string = "Ljava/lang/String;"

    // ---- found first --------------------------------------------------------------------------------------------

    // The label generator, its place setter (and the list it keeps), and its on/off switch.
    val generators = mutableListOf<String>()
    mapsClassForEach { c ->
        if (c.methods.any { m -> m.code().any { (it.ref() as? StringReference)?.string == "PersonalPlaceLabelGenerator.onUpdateLabels" } }) {
            generators += c.type
        }
    }
    val generatorType = generators.singleOrNull() ?: throw PatchException("expected one personal place label generator, found $generators")
    val generatorDef = classDefBy(generatorType)
    val setterRef = generatorDef.methods.singleOrNull { it.returnType == "V" && params(it) == listOf(IMMUTABLE_LIST) }
        ?: throw PatchException("$generatorType has no single place setter")
    val placesField = setterRef.code().firstNotNullOfOrNull { insn ->
        (insn.ref() as? FieldReference)?.takeIf { insn.opcode == Opcode.IPUT_OBJECT && it.definingClass == generatorType && it.type == IMMUTABLE_LIST }
    } ?: throw PatchException("$generatorType's place setter keeps no list")
    val switchRef = generatorDef.methods.singleOrNull { it.returnType == "Z" && params(it) == listOf("Z") }
        ?: throw PatchException("$generatorType has no single on/off switch")
    // Its "places changed" flag: Maps' own update sets it just before the setter, or the labels already drawn on each
    // tile stay as they were. Other bundles' redraws do the same, with the same flag.
    val changed = mutableSetOf<String>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            val code = m.code()
            for (i in code.indices) {
                val call = code[i].ref() as? MethodReference ?: continue
                if (call.definingClass != generatorType || call.name != setterRef.name || code[i].opcode != Opcode.INVOKE_VIRTUAL) continue
                (i - 1 downTo maxOf(0, i - 6)).mapNotNull { code[it].ref() as? MethodReference }.firstOrNull {
                    it.definingClass == generatorType && it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf("Z")
                }?.let { changed += it.name }
            }
        }
    }
    val changedFlag = changed.singleOrNull() ?: throw PatchException("$generatorType's changed flag is not clear: $changed")

    // A personal place: a static factory (feature id, position, title, subtitle) gives its builder. The position is
    // Maps' LatLng; the feature id, two longs.
    val positionType = latLngType()
    class Factory(val owner: String, val name: String, val builder: String, val feature: String)
    val factories = mutableListOf<Factory>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (!isStatic(m.accessFlags) || !isPublic(m.accessFlags)) continue
            val p = params(m)
            if (p.size != 4 || p[1] != positionType || p[2] != string || p[3] != string || !p[0].startsWith("L")) continue
            if (classDefByOrNull(m.returnType)?.methods?.any { it.parameterTypes.isEmpty() && it.returnType == c.type } == true) {
                factories += Factory(c.type, m.name, m.returnType, p[0])
            }
        }
    }
    val factory = factories.singleOrNull() ?: throw PatchException("expected one personal place factory, found ${factories.map { "${it.owner}->${it.name}" }}")
    val featureType = factory.feature
    if (classDefByOrNull(featureType)?.methods?.any { it.name == "<init>" && params(it) == listOf("J", "J") } != true) {
        throw PatchException("$featureType is no feature id (no (long, long) constructor)")
    }
    if (classDefByOrNull(positionType)?.methods?.any { it.name == "<init>" && params(it) == listOf("D", "D") } != true) {
        throw PatchException("$positionType has no (double, double) constructor")
    }
    val itemType = factory.owner
    val builderType = factory.builder
    val builderClass = classDefBy(builderType)
    val build = builderClass.methods.single { it.parameterTypes.isEmpty() && it.returnType == itemType }
    val listSetter = builderClass.methods.singleOrNull { it.returnType == "V" && params(it) == listOf("Ljava/util/Set;") }
        ?: throw PatchException("$builderType has no single list setter")
    // The starred flag: the one boolean setter the factory itself calls.
    val factoryCode = classDefBy(itemType).methods.single {
        it.name == factory.name && params(it) == listOf(featureType, positionType, string, string)
    }.code()
    val starred = factoryCode.mapNotNull { it.ref() as? MethodReference }
        .filter { it.definingClass == builderType && it.parameterTypes.map(CharSequence::toString) == listOf("Z") }
        .map { it.name }.distinct().singleOrNull() ?: throw PatchException("$builderType's starred setter not found")
    // Home, Work or a label: the place's one enum field, kept by the builder in a plain field.
    val aliasType = classDefBy(itemType).fields.map { it.type }.filter { isEnum(it) }.distinct().singleOrNull()
        ?: throw PatchException("$itemType has no single alias enum")
    if (!enumNames(aliasType).containsAll(listOf("HOME", "WORK", "NICKNAME"))) throw PatchException("$aliasType is not the personal place alias")
    val buildCode = build.code()
    // What last wrote [register] before [at], through register moves.
    fun source(at: Int, register: Int): Instruction? {
        var reg = register
        for (j in at - 1 downTo 0) {
            val insn = buildCode[j]
            if (!insn.opcode.setsRegister() || (insn as? OneRegisterInstruction)?.registerA != reg) continue
            if (insn.opcode != Opcode.MOVE_OBJECT && insn.opcode != Opcode.MOVE_OBJECT_FROM16 && insn.opcode != Opcode.MOVE_OBJECT_16) return insn
            reg = (insn as TwoRegisterInstruction).registerB
        }
        return null
    }
    val aliasField = buildCode.indices.firstNotNullOfOrNull { i ->
        val cast = buildCode[i]
        if (cast.opcode != Opcode.CHECK_CAST || (cast.ref() as TypeReference).type != aliasType) return@firstNotNullOfOrNull null
        source(i, (cast as OneRegisterInstruction).registerA)
            ?.takeIf { it.opcode == Opcode.IGET_OBJECT }
            ?.let { (it.ref() as FieldReference).takeIf { f -> f.definingClass == builderType } }
    } ?: throw PatchException("$builderType's alias field not found")

    // A saved list, as Maps describes it to the generator: (id, kind, 4, name, 4 flags, time, -, 4 strings, flag, list).
    class ListInfo(val type: String, val kind: String, val descriptor: String)
    val infos = mutableListOf<ListInfo>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (m.name != "<init>" || !isPublic(m.accessFlags)) continue
            val p = params(m)
            if (p.size != 16 || p[0] != string || p[2] != "I" || p[3] != string || p.subList(4, 8).any { it != "Z" } || p[8] != "J") continue
            if (p.subList(10, 14).any { it != string } || p[14] != "Z" || p[15] != IMMUTABLE_LIST || !isEnum(p[1])) continue
            infos += ListInfo(c.type, p[1], p.joinToString(""))
        }
    }
    val info = infos.singleOrNull() ?: throw PatchException("expected one saved list description, found ${infos.map { it.type }}")
    if (!enumNames(info.kind).containsAll(listOf("FAVORITES", "WANT_TO_GO", "TRAVEL_PLANS", "JUST_SAVE", "CUSTOM"))) {
        throw PatchException("${info.kind} is not the saved list kind")
    }

    // The route visibility toggle: the generator's owner (its one constructor parameter) turns it on and off, and a
    // controller's (Z)V toggle picks which.
    val ownerType = generatorDef.methods.filter { it.name == "<init>" }.singleOrNull()?.let { params(it) }?.singleOrNull()
        ?.takeIf { it.startsWith("L") } ?: throw PatchException("$generatorType's constructor no longer takes its owner alone")
    val owner = classDefBy(ownerType)
    val ownerGenerator = owner.fields.singleOrNull { !isStatic(it.accessFlags) && it.type == generatorType }
        ?: throw PatchException("$ownerType keeps no single $generatorType")
    // The owner's on and off: its ()V methods passing a literal 1 or 0 to the generator's switch.
    fun switchesTo(m: Method): Set<Int> {
        val code = m.code()
        return code.indices.mapNotNull { i ->
            val call = code[i].ref() as? MethodReference ?: return@mapNotNull null
            if (code[i].opcode != Opcode.INVOKE_VIRTUAL || call.definingClass != generatorType || call.name != switchRef.name) return@mapNotNull null
            val register = (code[i] as Instruction35c).registerD
            (i - 1 downTo 0).map { code[it] }.firstOrNull { (it as? OneRegisterInstruction)?.registerA == register && it.opcode.setsRegister() }
                ?.let { (it as? NarrowLiteralInstruction)?.narrowLiteral }
        }.toSet()
    }
    fun ownerSwitch(on: Int) = owner.methods.singleOrNull { it.returnType == "V" && it.parameterTypes.isEmpty() && switchesTo(it) == setOf(on) }
        ?: throw PatchException("$ownerType has no single method turning $generatorType ${if (on == 1) "on" else "off"}")
    val enable = ownerSwitch(1)
    val disable = ownerSwitch(0)
    class Toggle(val type: String, val method: String, val created: FieldReference, val holder: FieldReference)
    val toggles = mutableListOf<Toggle>()
    mapsClassForEach { c ->
        for (m in c.methods) {
            if (isStatic(m.accessFlags) || m.returnType != "V" || params(m) != listOf("Z")) continue
            val code = m.code()
            val calls = code.mapNotNull { (it.ref() as? MethodReference)?.takeIf { r -> r.definingClass == ownerType }?.name }.toSet()
            if (calls != setOf(enable.name, disable.name)) continue
            if (code.none { it.opcode == Opcode.CHECK_CAST && (it.ref() as TypeReference).type == ownerType }) continue
            val created = code.mapNotNull { i -> (i.ref() as? FieldReference)?.takeIf { i.opcode == Opcode.IGET_BOOLEAN && it.definingClass == c.type } }
                .distinct().singleOrNull() ?: continue
            val holder = code.mapNotNull { i -> (i.ref() as? FieldReference)?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == c.type } }
                .distinct().singleOrNull() ?: continue
            toggles += Toggle(c.type, m.name, created, holder)
        }
    }
    val toggle = toggles.singleOrNull()
        ?: throw PatchException("expected one $ownerType visibility toggle, found ${toggles.map { "${it.type}->${it.method}" }}")
    val toggleRef = classDefBy(toggle.type).methods.single { it.name == toggle.method && params(it) == listOf("Z") && it.returnType == "V" }
    toggleRef.implementation!!.let {
        if (it.registerCount - 2 < 1 || it.registerCount > 16) throw PatchException("${toggle.type}->${toggle.method} has no room for the hook")
    }
    if (classDefBy(generatorType).methods.any { it.name == REDRAW } || classDefBy(toggle.type).methods.any { it.name == GENERATOR }) {
        throw PatchException("the pins hook is in already")
    }

    // ---- then changed -------------------------------------------------------------------------------------------

    // The extension's stubs first (they only touch our own class), written against those classes.
    replaceStub(
        PINS, "redraw", listOf("Ljava/lang/Object;"), "V", 1,
        """
            check-cast p0, $generatorType
            invoke-virtual { p0 }, $generatorType->$REDRAW()V
            return-void
        """,
    )
    replaceStub(
        PINS, "immutable", listOf("Ljava/util/List;"), "Ljava/lang/Object;", 1,
        """
            invoke-static { p0 }, $IMMUTABLE_LIST->copyOf(Ljava/util/Collection;)$IMMUTABLE_LIST
            move-result-object p0
            return-object p0
        """,
    )
    // (id, kind's name, title, emoji): a CUSTOM list with an emoji is drawn with it.
    replaceStub(
        PINS, "listInfo", listOf(string, string, string, string), "Ljava/lang/Object;", 22,
        """
            move-object/from16 v1, p1
            const-class v2, ${info.kind}
            invoke-static { v2, v1 }, Ljava/lang/Enum;->valueOf(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;
            move-result-object v2
            check-cast v2, ${info.kind}
            new-instance v0, ${info.type}
            move-object/from16 v1, p0
            const/4 v3, 0x4
            move-object/from16 v4, p2
            const/4 v5, 0x1
            const/4 v6, 0x0
            const/4 v7, 0x0
            const/4 v8, 0x0
            const-wide/16 v9, 0x0
            const/4 v11, 0x0
            const/4 v12, 0x0
            const/4 v13, 0x0
            const/4 v14, 0x0
            move-object/from16 v15, p3
            const/16 v16, 0x0
            invoke-static { }, $IMMUTABLE_LIST->of()$IMMUTABLE_LIST
            move-result-object v17
            invoke-direct/range { v0 .. v17 }, ${info.type}-><init>(${info.descriptor})V
            return-object v0
        """,
    )
    replaceStub(
        PINS, "item", listOf("J", "J", "D", "D", string, string, "I", "Ljava/lang/Object;", "Z"), "Ljava/lang/Object;", 17,
        """
            new-instance v0, $featureType
            invoke-direct { v0, p0, p1, p2, p3 }, $featureType-><init>(JJ)V
            new-instance v1, $positionType
            invoke-direct { v1, p4, p5, p6, p7 }, $positionType-><init>(DD)V
            invoke-static { v0, v1, p8, p9 }, $itemType->${factory.name}($featureType$positionType$string$string)$builderType
            move-result-object v2
            if-eqz p10, :alias_done
            const-string v3, "NICKNAME"
            const/4 v1, 0x1
            if-ne p10, v1, :not_home
            const-string v3, "HOME"
            :not_home
            const/4 v1, 0x2
            if-ne p10, v1, :not_work
            const-string v3, "WORK"
            :not_work
            const-class v1, $aliasType
            invoke-static { v1, v3 }, Ljava/lang/Enum;->valueOf(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;
            move-result-object v3
            iput-object v3, v2, $builderType->${aliasField.name}:${aliasField.type}
            :alias_done
            if-eqz p11, :list_done
            invoke-static { p11 }, Ljava/util/Collections;->singleton(Ljava/lang/Object;)Ljava/util/Set;
            move-result-object v3
            invoke-virtual { v2, v3 }, $builderType->${listSetter.name}(Ljava/util/Set;)V
            :list_done
            move/from16 v3, p12
            invoke-virtual { v2, v3 }, $builderType->$starred(Z)V
            invoke-virtual { v2 }, $builderType->${build.name}()$itemType
            move-result-object v0
            return-object v0
        """,
    )

    // The extension's stubs use these classes directly; 26.43 made the generator package-private, so every one is
    // made public (other bundles may have done so already).
    listOf(generatorType, itemType, builderType, info.type, info.kind, aliasType, featureType, positionType).distinct().forEach {
        val c = mutableClassDefBy(it)
        if (!AccessFlags.PUBLIC.isSet(c.accessFlags)) c.accessFlags = c.accessFlags or AccessFlags.PUBLIC.value
    }
    mutableClassDefBy(builderType).fields.single { it.name == aliasField.name && it.type == aliasField.type }.apply {
        val hidden = AccessFlags.PRIVATE.value or AccessFlags.PROTECTED.value
        if (!AccessFlags.PUBLIC.isSet(accessFlags)) accessFlags = (accessFlags and hidden.inv()) or AccessFlags.PUBLIC.value
    }

    val generator = mutableClassDefBy(generatorType)
    val setter = generator.methods.single { it.name == setterRef.name && params(it) == listOf(IMMUTABLE_LIST) && it.returnType == "V" }
    val switch = generator.methods.single { it.name == switchRef.name && params(it) == listOf("Z") && it.returnType == "Z" }
    // The setter: after any other bundle's hook there, the pins go in last.
    setter.addInstructions(
        setter.afterForeignHooks(),
        """
            invoke-static { p0, p1 }, $PINS->withPins(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object p1
            check-cast p1, $IMMUTABLE_LIST
        """,
    )
    switch.addInstructions(0, "invoke-static { p0, p1 }, $PINS->shown(Ljava/lang/Object;Z)V")
    generator.methods.add(
        ImmutableMethod(generatorType, REDRAW, emptyList(), "V", AccessFlags.PUBLIC.value, null, null, MutableMethodImplementation(3))
            .toMutable().apply {
                addInstructions(
                    0,
                    """
                        const/4 v1, 0x1
                        invoke-virtual { p0, v1 }, $generatorType->$changedFlag(Z)V
                        iget-object v0, p0, $generatorType->${placesField.name}:$IMMUTABLE_LIST
                        invoke-static { p0, v0 }, $PINS->placesFor(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
                        move-result-object v0
                        check-cast v0, $IMMUTABLE_LIST
                        invoke-virtual { p0, v0 }, $generatorType->${setter.name}($IMMUTABLE_LIST)V
                        return-void
                    """,
                )
            },
    )

    val toggleClass = mutableClassDefBy(toggle.type)
    toggleClass.methods.add(
        ImmutableMethod(toggle.type, GENERATOR, emptyList(), "Ljava/lang/Object;", AccessFlags.PUBLIC.value, null, null, MutableMethodImplementation(3))
            .toMutable().apply {
                addInstructions(
                    0,
                    """
                        iget-boolean v0, p0, ${toggle.created.definingClass}->${toggle.created.name}:Z
                        if-eqz v0, :none
                        iget-object v0, p0, ${toggle.holder.definingClass}->${toggle.holder.name}:${toggle.holder.type}
                        instance-of v1, v0, $ownerType
                        if-eqz v1, :none
                        check-cast v0, $ownerType
                        iget-object v0, v0, $ownerType->${ownerGenerator.name}:$generatorType
                        return-object v0
                        :none
                        const/4 v0, 0x0
                        return-object v0
                    """,
                )
            },
    )
    val toggleMethod = toggleClass.methods.single { it.name == toggle.method && params(it) == listOf("Z") && it.returnType == "V" }
    // Before Maps' own code reads anything (after other bundles' hooks), every local is free; p1 becomes our answer.
    toggleMethod.addInstructions(
        toggleMethod.afterForeignHooks(),
        """
            invoke-virtual { p0 }, ${toggle.type}->$GENERATOR()Ljava/lang/Object;
            move-result-object v0
            invoke-static { v0, p1 }, $PINS->visible(Ljava/lang/Object;Z)Z
            move-result p1
        """,
    )

    // A place sheet (a search result, a list) has the generator label only "its" places -- the (Z, list) filter
    // switch. With Blitzer.de's pins on the map, PINS.filtered keeps the filter off so the pins stay.
    try {
        val filters = classDefBy(generatorType).methods.filter {
            it.returnType == "V" && params(it) == listOf("Z", IMMUTABLE_LIST) && it.implementation != null
        }
        val filter = filters.singleOrNull() ?: throw PatchException("found ${filters.size} place filters")
        val method = mutableClassDefBy(generatorType).methods.single { it.name == filter.name && params(it) == listOf("Z", IMMUTABLE_LIST) }
        if (method.implementation!!.registerCount > 16) throw PatchException("the place filter has no room")
        method.addInstructions(
            method.afterForeignHooks(),
            """
                invoke-static { p1 }, $PINS->filtered(Z)Z
                move-result p1
            """,
        )
        logger.info("Blitzer.de: place sheets keep the pins ($generatorType->${filter.name})")
    } catch (e: Throwable) {
        logger.info("Blitzer.de: place sheets keep the pins: not found (${e.message})")
    }
    // While a route is shown (navigation), the generator labels its places in a route style -- a (Z)V setter that
    // only stores its flag and asks for new labels. Ours would be the first left out when zoomed out; PINS.routeStyle
    // keeps the normal style while Blitzer.de's pins are on the map.
    try {
        val styles = classDefBy(generatorType).methods.filter { m ->
            m.returnType == "V" && params(m) == listOf("Z") && m.implementation != null &&
                m.code().any { it.opcode == Opcode.IPUT_BOOLEAN && (it.ref() as? FieldReference)?.definingClass == generatorType } &&
                m.code().none { it.opcode.name.startsWith("IF_") }
        }
        // The route style is read in the generator's run() right before the route itself (a boolean, then an object).
        val run = classDefBy(generatorType).methods.single { it.name == "run" && params(it).isEmpty() }.code()
        val readBeforeObject = run.indices.filter { i ->
            run[i].opcode == Opcode.IGET_BOOLEAN && i + 1 < run.size && run[i + 1].opcode == Opcode.IGET_OBJECT &&
                (run[i + 1].ref() as? FieldReference)?.let { f -> f.definingClass == generatorType && !f.type.startsWith("Ljava/") && !f.type.startsWith("Lcom/google/common/") } == true
        }.mapNotNull { (run[it].ref() as? FieldReference)?.name }.toSet()
        val written = { m: Method -> m.code().mapNotNull { i -> (i.ref() as? FieldReference)?.takeIf { i.opcode == Opcode.IPUT_BOOLEAN }?.name }.toSet() }
        val style = styles.filter { (written(it) intersect readBeforeObject).isNotEmpty() }.singleOrNull()
            ?: throw PatchException("found ${styles.size} route style setters ${styles.map { it.name + written(it) }}, read before the route: $readBeforeObject")
        val method = mutableClassDefBy(generatorType).methods.single { it.name == style.name && params(it) == listOf("Z") && it.returnType == "V" }
        if (method.implementation!!.registerCount > 16) throw PatchException("the route style setter has no room")
        method.addInstructions(
            method.afterForeignHooks(),
            """
                invoke-static { p1 }, $PINS->routeStyle(Z)Z
                move-result p1
            """,
        )
        logger.info("Blitzer.de: pins keep their style along a route ($generatorType->${style.name})")
    } catch (e: Throwable) {
        logger.info("Blitzer.de: pins keep their style along a route: not found (${e.message})")
    }
    // The generator asks for its places per map tile, at a tile zoom from a table (14 for zoom 14 to 16.9, ...).
    // While navigating, Maps' tilted map draws the places of other tiles from zoom 16.9 down: ours were made but
    // never drawn. PINS.tileZoom then asks at the camera's own zoom; at 17 and more nothing changes.
    var tileSource: Pair<String, Method>? = null
    try {
        var found: Triple<String, Method, Int>? = null
        mapsClassForEach { c ->
            for (m in c.methods) {
                val code = m.code()
                for (i in 0 until code.size - 4) {
                    if (code[i].opcode != Opcode.CONST_16 || (code[i] as NarrowLiteralInstruction).narrowLiteral != 22) continue
                    val min = code[i + 1].methodRef() ?: continue
                    if (min.definingClass != "Ljava/lang/Math;" || min.name != "min" || code[i + 1].opcode != Opcode.INVOKE_STATIC) continue
                    if (code[i + 2].opcode != Opcode.MOVE_RESULT || code[i + 3].opcode != Opcode.SGET_OBJECT || code[i + 4].opcode != Opcode.AGET) continue
                    if ((code[i + 3].ref() as? FieldReference)?.type != "[I") continue
                    if (found != null && found!!.first != c.type) throw PatchException("more than one tile zoom table")
                    found = Triple(c.type, m, i + 4)
                }
            }
        }
        val (owner, ref, at) = found ?: throw PatchException("the tile zoom table not found")
        tileSource = owner to ref
        val code = ref.code()
        val tile = (code[at] as OneRegisterInstruction).registerA
        // The camera's zoom: the float turned into an int just before.
        val toInt = (at - 1 downTo maxOf(0, at - 12)).firstOrNull { code[it].opcode == Opcode.FLOAT_TO_INT }
            ?: throw PatchException("the camera's zoom before the tile zoom not found")
        val zoom = (code[toInt] as TwoRegisterInstruction).registerB
        if (tile > 15 || zoom > 15) throw PatchException("tile zoom registers out of reach")
        val method = mutableClassDefBy(owner).methods.single { it.name == ref.name && params(it) == params(ref) }
        method.addInstructions(
            at + 1,
            """
                invoke-static { v$tile, v$zoom }, $PINS->tileZoom(IF)I
                move-result v$tile
            """,
        )
        logger.info("Blitzer.de: pins at the camera's zoom while navigating ($owner->${ref.name})")
    } catch (e: Throwable) {
        logger.info("Blitzer.de: pins at the camera's zoom while navigating: not found (${e.message})")
    }
    // The map's camera comes with each call of the tile source. NavPins draws the pins over the navigation map with
    // its projection (Maps' own, so they sit where Maps would draw them): Maps' navigation map no longer draws
    // personal places once zoomed out past the building outlines. Found by shape: the camera's getter of an
    // interface with a (point)screen-point method, the screen point a class of two floats, the point a class with a
    // static factory from Maps' LatLng.
    try {
        val (owner, ref) = tileSource ?: throw PatchException("no tile source")
        val cameraType = params(ref).firstOrNull()?.takeIf { it.startsWith("L") } ?: throw PatchException("the tile source takes no camera")
        val cameraDef = classDefBy(cameraType)
        val isInterface = { t: String -> classDefByOrNull(t)?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } == true }
        class Projection(val getter: Method, val type: String, val toScreen: Method, val point: String, val factory: Method,
                         val screen: String, val x: String, val y: String, val sizes: List<Method>)
        val candidates = cameraDef.methods.filter { it.parameterTypes.isEmpty() && it.returnType.startsWith("L") && isInterface(it.returnType) }.mapNotNull { getter ->
            val projDef = classDefBy(getter.returnType)
            projDef.methods.mapNotNull { m ->
                if (m.parameterTypes.size != 1 || !m.returnType.startsWith("L")) return@mapNotNull null
                val point = params(m)[0]
                if (!point.startsWith("L") || point.startsWith("Ljava/")) return@mapNotNull null
                val screenDef = classDefByOrNull(m.returnType) ?: return@mapNotNull null
                val floats = screenDef.fields.filter { !isStatic(it.accessFlags) && it.type == "F" }
                if (floats.size != 2) return@mapNotNull null
                // Which float is x: the one the (float, float) constructor stores its first argument in.
                val ctor = screenDef.methods.firstOrNull { it.name == "<init>" && params(it) == listOf("F", "F") } ?: return@mapNotNull null
                val ctorCode = ctor.code()
                val regs = ctor.implementation!!.registerCount
                val first = regs - 2
                val stores = ctorCode.mapNotNull { i ->
                    val f = (i as? ReferenceInstruction)?.reference as? FieldReference
                    if (i.opcode == Opcode.IPUT && f != null && f.definingClass == screenDef.type && f.type == "F") (i as TwoRegisterInstruction).registerA to f.name else null
                }
                val x = stores.firstOrNull { it.first == first }?.second ?: return@mapNotNull null
                val y = stores.firstOrNull { it.first == first + 1 }?.second ?: return@mapNotNull null
                val factory = classDefByOrNull(point)?.methods?.singleOrNull {
                    isStatic(it.accessFlags) && it.returnType == point && params(it) == listOf(positionType)
                } ?: return@mapNotNull null
                val sizes = projDef.methods.filter { it.parameterTypes.isEmpty() && it.returnType == "I" }
                if (sizes.size != 2) return@mapNotNull null
                Projection(getter, projDef.type, m, point, factory, screenDef.type, x, y, sizes)
            }.singleOrNull()
        }
        val proj = candidates.singleOrNull() ?: throw PatchException("found ${candidates.size} projections of $cameraType")
        listOf(cameraType, proj.type, proj.point, proj.screen).distinct().forEach {
            val c = mutableClassDefBy(it)
            if (!AccessFlags.PUBLIC.isSet(c.accessFlags)) c.accessFlags = c.accessFlags or AccessFlags.PUBLIC.value
        }
        val cameraCall = if (isInterface(cameraType)) "invoke-interface" else "invoke-virtual"
        val projCall = if (isInterface(proj.type)) "invoke-interface" else "invoke-virtual"
        replaceStub(
            PINS, "projection", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 1,
            """
                check-cast p0, $cameraType
                $cameraCall { p0 }, $cameraType->${proj.getter.name}()${proj.type}
                move-result-object p0
                return-object p0
            """,
        )
        replaceStub(
            PINS, "screen", listOf("Ljava/lang/Object;", "D", "D", "[F"), "Z", 9,
            """
                new-instance v0, $positionType
                invoke-direct { v0, p1, p2, p3, p4 }, $positionType-><init>(DD)V
                invoke-static { v0 }, ${proj.point}->${proj.factory.name}($positionType)${proj.point}
                move-result-object v0
                check-cast p0, ${proj.type}
                $projCall { p0, v0 }, ${proj.type}->${proj.toScreen.name}(${proj.point})${proj.screen}
                move-result-object v0
                if-eqz v0, :blitzer_none
                iget v1, v0, ${proj.screen}->${proj.x}:F
                const/4 v2, 0x0
                aput v1, p5, v2
                iget v1, v0, ${proj.screen}->${proj.y}:F
                const/4 v2, 0x1
                aput v1, p5, v2
                const/4 v0, 0x1
                return v0
                :blitzer_none
                const/4 v0, 0x0
                return v0
            """,
        )
        replaceStub(
            PINS, "sizes", listOf("Ljava/lang/Object;", "[I"), "V", 4,
            """
                check-cast p0, ${proj.type}
                $projCall { p0 }, ${proj.type}->${proj.sizes[0].name}()I
                move-result v0
                const/4 v1, 0x0
                aput v0, p1, v1
                $projCall { p0 }, ${proj.type}->${proj.sizes[1].name}()I
                move-result v0
                const/4 v1, 0x1
                aput v0, p1, v1
                return-void
            """,
        )
        val method = mutableClassDefBy(owner).methods.single { it.name == ref.name && params(it) == params(ref) }
        method.addInstructions(0, "invoke-static/range { p1 .. p1 }, $PINS->camera(Ljava/lang/Object;)V")
        logger.info(
            "Blitzer.de: pins over the navigation map ($owner->${ref.name}, camera $cameraType->${proj.getter.name}, " +
                "projection ${proj.type}->${proj.toScreen.name}, point ${proj.point}->${proj.factory.name})",
        )
    } catch (e: Throwable) {
        logger.info("Blitzer.de: pins over the navigation map: not found (${e.message})")
    }
    // Before labelling, the generator hands each place through Maps' visibility filter (made in run(), its failure
    // logged as "Failed to instantiate visibility filter"): a Function taking and giving back a place. While
    // navigating it strips each place and drops what has no reason left to show -- all of ours, so the pins were
    // gone once zoomed out. PINS.ours: one of ours goes on unchanged; everything else is filtered as before.
    try {
        val runDef = classDefBy(generatorType).methods.single { it.name == "run" && params(it).isEmpty() }
        val made = runDef.code().filter { it.opcode == Opcode.NEW_INSTANCE || it.opcode == Opcode.INVOKE_DIRECT || it.opcode == Opcode.INVOKE_DIRECT_RANGE }
            .mapNotNull { (it.ref() as? TypeReference)?.type ?: it.methodRef()?.takeIf { r -> r.name == "<init>" }?.definingClass }
            .distinct()
        // A function (its apply(Object) bridge) with one method taking a place and giving one back. The function
        // interface is Guava's, renamed, so it is known by that bridge, not by its name.
        val filters = made.mapNotNull { type ->
            val def = classDefByOrNull(type) ?: return@mapNotNull null
            if (def.methods.none { it.name == "apply" && params(it) == listOf("Ljava/lang/Object;") && it.returnType == "Ljava/lang/Object;" }) return@mapNotNull null
            def.methods.singleOrNull { m ->
                m.implementation != null && m.name != "apply" && params(m).size == 1 && m.returnType == params(m)[0] && m.returnType.startsWith("L") &&
                    !m.returnType.startsWith("Ljava/")
            }?.let { type to it }
        }
        val (owner, ref) = (filters.filter { it.second.returnType == itemType }.singleOrNull() ?: filters.singleOrNull())
            ?: throw PatchException("found ${filters.size} visibility filters ${filters.map { it.first + "->" + it.second.name + it.second.returnType }} (place $itemType)")
        val place = ref.returnType
        val method = mutableClassDefBy(owner).methods.single { it.name == ref.name && params(it) == listOf(place) && it.returnType == place }
        val impl = method.implementation!!
        val self = impl.registerCount - 2
        if (self < 1 || self + 1 > 15) throw PatchException("the visibility filter has no room")
        val at = method.afterForeignHooks()
        method.addInstructionsWithLabels(
            at,
            """
                invoke-static { p1 }, $PINS->ours(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :blitzer_filter
                return-object p1
            """,
            ExternalLabel("blitzer_filter", impl.instructions.elementAt(at)),
        )
        logger.info("Blitzer.de: navigation keeps the pins ($owner->${ref.name}, place $place, ours $itemType)")
    } catch (e: Throwable) {
        logger.info("Blitzer.de: navigation keeps the pins: not found (${e.message})")
    }
    // In a list or navigation context the generator labels only places with a list or a star (a static check right
    // before it asks the place for its lists). PINS.context: ours are labelled anyway.
    try {
        val run = mutableClassDefBy(generatorType).methods.single { it.name == "run" && params(it).isEmpty() }
        val code = run.implementation!!.instructions.toList()
        val sites = (0 until code.size - 3).filter { i ->
            val call = code[i].methodRef()
            code[i].opcode == Opcode.INVOKE_STATIC && call != null && call.parameterTypes.isEmpty() && call.returnType == "Z" &&
                code[i + 1].opcode == Opcode.MOVE_RESULT && code[i + 2].opcode == Opcode.IF_EQZ &&
                (code[i + 2] as OneRegisterInstruction).registerA == (code[i + 1] as OneRegisterInstruction).registerA &&
                code[i + 3].opcode == Opcode.INVOKE_VIRTUAL && code[i + 3].methodRef()?.let { it.definingClass == itemType && it.returnType == "Z" && it.parameterTypes.isEmpty() } == true
        }
        if (sites.isEmpty()) throw PatchException("no context check before a place's lists")
        // From the last, so the earlier indices stay right.
        for (i in sites.reversed()) {
            val flag = (code[i + 1] as OneRegisterInstruction).registerA
            val item = (code[i + 3] as Instruction35c).registerC
            if (item > 15) throw PatchException("the place of a context check is out of reach")
            run.addInstructionsWithLabels(
                i + 2,
                """
                    if-eqz v$flag, :blitzer_context
                    invoke-static { v$item }, $PINS->mine(Ljava/lang/Object;)Z
                    move-result v$flag
                    xor-int/lit8 v$flag, v$flag, 0x1
                """,
                ExternalLabel("blitzer_context", code[i + 2]),
            )
        }
        logger.info("Blitzer.de: pins labelled in navigation context ($generatorType->run, ${sites.size} checks)")
    } catch (e: Throwable) {
        logger.info("Blitzer.de: pins labelled in navigation context: not found (${e.message})")
    }
}

/** What the patch adds to Maps' generator and toggle classes: names no other bundle uses. */
private const val REDRAW = "tro123nBlitzerRedraw"
private const val GENERATOR = "tro123nBlitzerGenerator"
