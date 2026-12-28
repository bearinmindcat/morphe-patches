package org.ungoogled.patches.maps.search.ads

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.ungoogled.patches.maps.ui.SHAPES
import org.ungoogled.patches.maps.ui.activityContextHookPatch
import org.ungoogled.patches.maps.ui.mapsId
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS
import org.ungoogled.patches.shared.addInstructionsAtLabel

/** The unified row oneof case of a sponsored placemark. */
private const val AD_CASE = 5

/** The data element number the params of a sponsored search result card carry (every other card has its own). */
private const val AD_DATA_ELEMENT = 239189

internal val hideAdsPatch = bytecodePatch(
    description = "Hides promoted map pins -- on the map, in search results and along a route, in directions and navigation -- " +
        "and \"Sponsored\" rows in search results and search suggestions.",
) {
    compatibleWith(COMPATIBILITY_MAPS)
    // Every edit below reads Shapes.HIDE_ADS, so the Customization screen's
    // "Hide sponsored content" switch can turn all of them off again; the
    // extension has to be merged in for that field to exist at all.
    dependsOn(sharedExtensionPatch, activityContextHookPatch)

    execute {
        markPatched("hideAdsPatched")
        val is2649 = packageMetadata.versionName == "26.49.01.1032234246"
        fun Instruction.field() = (this as? ReferenceInstruction)?.reference as? FieldReference
        fun Instruction.method() = (this as? ReferenceInstruction)?.reference as? MethodReference

        /** Returns at once while hiding ads; v0 must be a local, not a parameter. */
        fun app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.leaveEarlyWhenHidingAds(leave: String) {
            val parameters = parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 } + if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
            if (implementation!!.registerCount - parameters < 1) throw PatchException("$definingClass->$name has no local register")
            addInstructionsWithLabels(
                0,
                """
                    sget-boolean v0, $SHAPES->HIDE_ADS:Z
                    if-eqz v0, :ads_on
                    $leave
                """,
                ExternalLabel("ads_on", implementation!!.instructions.first()),
            )
        }

        // Promoted map pins: never request them. Their impression beacons (www.google.com/adview) are fired by
        // the native engine when a pin is drawn, so not requesting the pins also stops those. Every
        // ListPromotedPinAds request is built by one sender (two callers since 26.43): the one method that starts
        // a builder of the request proto, named in Maps' table of request protos by RPC.
        run {
            val request = RpcNamesFingerprint.matchAll().firstNotNullOfOrNull { match ->
                val code = match.method.implementation!!.instructions
                val at = match.instructionMatches.first().index
                // (the gRPC stub names its service the same way; only the table's key is a class)
                ((code.getOrNull(at - 1) as? ReferenceInstruction)?.reference as? StringReference)?.string
                    ?.takeIf { code[at - 1].opcode == Opcode.CONST_STRING && classDefByOrNull("L$it;") != null }
            }?.let { "L$it;" } ?: throw PatchException("ListPromotedPinAds request proto not found")
            val senders = mutableListOf<Pair<String, Method>>()
            classDefForEach { c ->
                if (c.type == request || c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
                for (m in c.methods) {
                    val code = m.implementation?.instructions?.toList() ?: continue
                    val builds = code.indices.any { i ->
                        code[i].opcode == Opcode.SGET_OBJECT && ((code[i] as ReferenceInstruction).reference as FieldReference).let {
                            it.definingClass == request && it.type == request
                        } && ((code.getOrNull(i + 1) as? ReferenceInstruction)?.reference as? MethodReference)?.name == "createBuilder"
                    }
                    if (builds) senders += c.type to m
                }
            }
            val (owner, sender) = senders.singleOrNull() ?: throw PatchException("ListPromotedPinAds sender: found ${senders.size}")
            if (sender.returnType != "V") throw PatchException("ListPromotedPinAds sender returns ${sender.returnType}")
            mutableClassDefBy(owner).methods.single { it.name == sender.name && it.parameterTypes == sender.parameterTypes && it.returnType == "V" }
                .leaveEarlyWhenHidingAds("return-void")
        }

        // Promoted pins along a route (issue #64). Every directions request asks for them (its
        // promotedPinAdsRequestOptions), and the answer's promoted-pin list goes, apart from the map's own
        // request above, to two label drawers: the directions screen's and navigation's. Each takes that
        // list alone and hands it to the same label factory (which builds the promoted labels from it);
        // they return at once when hiding ads, as each already does for an empty list. The factory is
        // read off navigation's drawer, the one with a trace label; the directions one is the other
        // method of the same shape that calls it.
        run {
            val navigation = mutableClassDefBy(NavigationAdsLabelControllerFingerprint.method.definingClass)
            fun factoryCall(m: Method) = m.implementation?.instructions
                ?.filter { it.opcode == Opcode.INVOKE_STATIC }
                ?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                ?.firstOrNull { r ->
                    m.parameterTypes.size == 1 && r.parameterTypes.size == 5 &&
                        r.parameterTypes[0].toString() == m.parameterTypes[0].toString() &&
                        r.parameterTypes[1].toString() == "I" && r.parameterTypes[2].toString() == "Z"
                }
            val navDrawer = navigation.methods.singleOrNull { it.returnType == "V" && factoryCall(it) != null }
                ?: throw PatchException("navigation's promoted-pin drawer not found")
            val factory = factoryCall(navDrawer)!!
            val listType = navDrawer.parameterTypes[0].toString()
            val drawers = mutableListOf<Pair<String, String>>()
            classDefForEach { c ->
                for (m in c.methods) {
                    if (m.returnType != "V" || m.parameterTypes.map { it.toString() } != listOf(listType)) continue
                    val call = factoryCall(m) ?: continue
                    if (call.definingClass == factory.definingClass && call.name == factory.name) drawers += c.type to m.name
                }
            }
            if (drawers.size != 2) throw PatchException("expected the directions and navigation promoted-pin drawers, found $drawers")
            for ((owner, name) in drawers) {
                val drawer = mutableClassDefBy(owner).methods.single {
                    it.name == name && it.returnType == "V" && it.parameterTypes.map { t -> t.toString() } == listOf(listType)
                }
                if (drawer.implementation!!.registerCount - 2 < 1) throw PatchException("$owner.$name has no free register")
                drawer.leaveEarlyWhenHidingAds("return-void")
            }
        }

        // Promoted pins in search results (issue #71): the search list and the place sheet hand the search
        // response's ad pins, with their prepared labels, to one drawer -- the square pins carrying the ad's
        // tagline. It returns at once when hiding ads, as it already does for an empty list; the callout that
        // points at an off-screen ad pin answers "none", as it does for an empty list too. The ad proto is what
        // the ad POI is made from; the callout walks a list of them, the drawer takes that list.
        val adPoi = AdPoiFingerprint.classDef
        val adPoiFactory = adPoi.methods.singleOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == adPoi.type && it.parameterTypes.size == 1
        } ?: throw PatchException("the ad POI's factory not found")
        val adType = adPoiFactory.parameterTypes[0].toString()
        val callouts = mutableListOf<Pair<String, Method>>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            for (m in c.methods) {
                if (m.parameterTypes.size != 1 || !m.returnType.startsWith("L") || m.parameterTypes[0].toString() == adType) continue
                val code = m.implementation?.instructions ?: continue
                val empty = code.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "isEmpty" }
                val walksAds = code.any { it.opcode == Opcode.CHECK_CAST && ((it as ReferenceInstruction).reference as TypeReference).type == adType }
                if (empty && walksAds && code.first().opcode == Opcode.IGET_OBJECT) callouts += c.type to m
            }
        }
        val (calloutOwner, calloutFound) = callouts.singleOrNull() ?: throw PatchException("ad pin callout: found ${callouts.size}")
        val adList = calloutFound.parameterTypes[0].toString()
        val callout = mutableClassDefBy(calloutOwner).methods.single {
            it.name == calloutFound.name && it.parameterTypes == calloutFound.parameterTypes && it.returnType == calloutFound.returnType
        }
        val none = callout.implementation!!.instructions.let { code ->
            val ret = code.indexOfFirst { it.opcode == Opcode.RETURN_OBJECT }
            (ret - 1 downTo 0).firstNotNullOfOrNull { i -> ((code[i] as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf { code[i].opcode == Opcode.SGET_OBJECT } }
        } ?: throw PatchException("ad pin callout no longer answers a constant for no ads")
        val drawers = mutableListOf<Pair<String, Method>>()
        classDefForEach { c ->
            for (m in c.methods) {
                val p = m.parameterTypes.map { it.toString() }
                if (m.returnType == "V" && p.size == 3 && p[0] == adList && p[1] == "I" && p[2].startsWith("L")) drawers += c.type to m
            }
        }
        val (drawerOwner, drawer) = drawers.singleOrNull() ?: throw PatchException("search ad pin drawer: found ${drawers.size}")
        mutableClassDefBy(drawerOwner).methods.single { it.name == drawer.name && it.parameterTypes == drawer.parameterTypes && it.returnType == "V" }
            .leaveEarlyWhenHidingAds("return-void")
        callout.leaveEarlyWhenHidingAds("sget-object v0, $none\nreturn-object v0")

        // Sponsored-pin placemark objects: the factory returns null instead of building one. Its callers already
        // skip a null result.
        mutableClassDefBy(adPoi.type).methods.single { it.name == adPoiFactory.name && it.parameterTypes == adPoiFactory.parameterTypes }
            .leaveEarlyWhenHidingAds("const/4 v0, 0x0\nreturn-object v0")

        // The search result: its sponsored placemarks, built from the response's unified rows (`row.case == 5`, the
        // ad oneof case), the gate that merges them into the results, the unified results list and the rows the
        // results screen shows ("Sponsored" cards).
        val result = mutableClassDefBy(SearchResultFingerprint.classDef.type)
        fun Method.refs() = implementation?.instructions?.mapNotNull { (it as? ReferenceInstruction)?.reference }.orEmpty()
        val adsList = result.methods.singleOrNull { m ->
            !AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType == "Ljava/util/List;" && m.parameterTypes.size == 2 &&
                m.refs().any { it is MethodReference && it.definingClass == "Lcom/google/common/collect/ImmutableList;" && it.name == "builder" }
        } ?: throw PatchException("search result's sponsored placemark list not found")
        val listCode = adsList.implementation!!.instructions.toList()
        val next = listCode.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r -> r.definingClass == "Ljava/util/Iterator;" && r.name == "next" } == true }
        val row = listCode.drop(next).firstOrNull { it.opcode == Opcode.CHECK_CAST }?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
            ?: throw PatchException("sponsored placemark list no longer walks the unified rows")
        val rowsField = (next downTo 0).firstNotNullOfOrNull { i ->
            ((listCode[i] as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf { listCode[i].opcode == Opcode.IGET_OBJECT && it.definingClass == adsList.parameterTypes[0].toString() }
        } ?: throw PatchException("sponsored placemark list no longer reads the response's rows")
        // The oneof case: the row's int field compared with case numbers (the other int field, the presence bits, is masked).
        val caseField = listCode.indices.mapNotNull { i ->
            val f = (listCode[i] as? ReferenceInstruction)?.reference as? FieldReference
            if (listCode[i].opcode != Opcode.IGET || f?.definingClass != row || f.type != "I") null
            else f.takeIf { listCode.getOrNull(i + 1)?.opcode !in setOf(Opcode.AND_INT_LIT8, Opcode.AND_INT_LIT16, Opcode.AND_INT_2ADDR, Opcode.AND_INT) }
        }.map { it.name }.distinct().singleOrNull() ?: throw PatchException("unified row's oneof case not found")

        // The merge gate: `ads = sponsoredPlacemarks(); if (service == null || !service.params().flag) none else ...`.
        // The flag's value goes through HIDE_ADS (false stays false, true becomes !HIDE_ADS) on its way to the test.
        // 26.49 dropped this separate gate (sponsored placemarks are merged unconditionally through as()); it is
        // handled below by clearing the ad-placemark list and by suppressing the list builder itself.
        if (!is2649) run {
            val sites = result.methods.flatMap { m ->
                val code = m.implementation?.instructions?.toList() ?: return@flatMap emptyList()
                code.indices.filter { i ->
                    code[i].opcode == Opcode.INVOKE_DIRECT && ((code[i] as ReferenceInstruction).reference as MethodReference).name == adsList.name &&
                        code.getOrNull(i + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT && code.getOrNull(i + 2)?.opcode == Opcode.IF_EQZ
                }.map { m to it }
            }
            val (gate, call) = sites.singleOrNull() ?: throw PatchException("sponsored placemark merge gate: found ${sites.size}")
            val code = gate.implementation!!.instructions
            val skip = (code[call + 2] as BuilderOffsetInstruction).target.location.index
            val flagTest = (call + 3 until minOf(code.size, call + 12)).firstOrNull { i ->
                code[i].opcode == Opcode.IF_EQZ && code[i - 1].opcode == Opcode.IGET_BOOLEAN &&
                    (code[i] as BuilderOffsetInstruction).target.location.index == skip
            } ?: throw PatchException("sponsored placemark merge gate no longer tests a flag")
            if (code[flagTest].location.labels.isNotEmpty()) throw PatchException("sponsored placemark flag test is a branch target")
            val flag = (code[flagTest] as OneRegisterInstruction).registerA
            gate.addInstructionsWithLabels(
                flagTest,
                """
                    if-eqz v$flag, :flag_off
                    sget-boolean v$flag, $SHAPES->HIDE_ADS:Z
                    xor-int/lit8 v$flag, v$flag, 0x1
                """,
                ExternalLabel("flag_off", code[flagTest]),
            )
        }
        adsList.leaveEarlyWhenHidingAds("sget-object v0, Ljava/util/Collections;->EMPTY_LIST:Ljava/util/List;\nreturn-object v0")

        // The unified results list: a place the rows turned into that is itself an ad (promoted hotels and the
        // like) is left out. The place type and its is-ad check are read off promoted-hotel logging.
        val (place, isAd) = PromotedHotelLogFingerprint.method.implementation!!.instructions.toList().let { code ->
            val nextAt = code.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r -> r.definingClass == "Ljava/util/Iterator;" && r.name == "next" } == true }
            val cast = code.drop(nextAt).firstOrNull { it.opcode == Opcode.CHECK_CAST }?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
            val check = code.drop(nextAt).firstNotNullOfOrNull { insn ->
                ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
                    insn.opcode == Opcode.INVOKE_VIRTUAL && it.definingClass == cast && it.returnType == "Z" && it.parameterTypes.isEmpty()
                }
            }
            (cast ?: throw PatchException("promoted hotel logging no longer walks places")) to
                (check ?: throw PatchException("promoted hotel logging no longer asks a place whether it is an ad")).name
        }
        val placeClass = mutableClassDefBy(place)
        if (placeClass.methods.none { it.name == "uaUnlessAd" }) {
            placeClass.methods.add(
                ImmutableMethod(
                    place, "uaUnlessAd", listOf(ImmutableMethodParameter(place, null, null)), place,
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(2),
                ).toMutable().apply {
                    addInstructions(
                        0,
                        """
                            sget-boolean v0, $SHAPES->HIDE_ADS:Z
                            if-eqz v0, :keep
                            invoke-virtual { p0 }, $place->$isAd()Z
                            move-result v0
                            if-eqz v0, :keep
                            const/4 p0, 0x0
                            :keep
                            return-object p0
                        """,
                    )
                },
            )
        }
        run {
            // In the unified list's loop: `place = builder.build(); all.add(place); ...`, back to the loop's hasNext.
            val sites = result.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }.flatMap { m ->
                val code = m.implementation?.instructions?.toList() ?: return@flatMap emptyList()
                if (code.none { it.opcode == Opcode.CHECK_CAST && ((it as ReferenceInstruction).reference as TypeReference).type == row }) return@flatMap emptyList()
                code.indices.filter { i ->
                    code[i].opcode == Opcode.INVOKE_VIRTUAL && ((code[i] as ReferenceInstruction).reference as MethodReference).let {
                        it.returnType == place && it.parameterTypes.isEmpty()
                    } && code.getOrNull(i + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT &&
                        ((code.getOrNull(i + 2) as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.name == "add" } == true
                }.map { m to it }
            }
            val (loop, build) = sites.singleOrNull() ?: throw PatchException("unified results list: found ${sites.size} places built")
            val code = loop.implementation!!.instructions
            val head = (build downTo 0).firstOrNull { i ->
                ((code[i] as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.definingClass == "Ljava/util/Iterator;" && it.name == "hasNext" } == true
            } ?: throw PatchException("unified results list is no longer a loop")
            val built = (code[build + 1] as OneRegisterInstruction).registerA
            loop.addInstructionsWithLabels(
                build + 2,
                """
                    invoke-static/range { v$built .. v$built }, $place->uaUnlessAd($place)$place
                    move-result-object v$built
                    if-eqz v$built, :next_row
                """,
                ExternalLabel("next_row", code[head]),
            )
        }

        // The rows the results screen shows, sponsored cards among them: the getter that reads the rows kept from
        // the response hands them through a filter that drops the ad case while hiding ads.
        run {
            val keptFields = result.methods.flatMap { m ->
                val code = m.implementation?.instructions?.toList() ?: return@flatMap emptyList()
                code.indices.filter { i ->
                    code[i].opcode == Opcode.IGET_OBJECT && ((code[i] as ReferenceInstruction).reference as FieldReference).let {
                        it.definingClass == rowsField.definingClass && it.name == rowsField.name
                    }
                }.mapNotNull { i ->
                    (i + 1 until minOf(code.size, i + 25)).firstNotNullOfOrNull { j ->
                        ((code[j] as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf {
                            code[j].opcode == Opcode.IPUT_OBJECT && it.definingClass == result.type && it.type == "Ljava/util/List;"
                        }
                    }
                }
            }.distinctBy { it.name }
            val kept = keptFields.singleOrNull() ?: throw PatchException("the search result's kept rows: found ${keptFields.size}")
            val getters = result.methods.filter { m ->
                m.parameterTypes.isEmpty() && m.returnType == "Ljava/util/List;" && m.implementation?.instructions?.any { insn ->
                    insn.opcode == Opcode.IGET_OBJECT && ((insn as ReferenceInstruction).reference as FieldReference).name == kept.name &&
                        (insn.reference as FieldReference).definingClass == result.type
                } == true
            }
            val getter = getters.singleOrNull() ?: throw PatchException("the search result's rows getter: found ${getters.size}")
            result.methods.add(
                ImmutableMethod(
                    result.type, "uaDropAds", listOf(ImmutableMethodParameter("Ljava/util/List;", null, null)), "Ljava/util/List;",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(6),
                ).toMutable().apply {
                    addInstructions(
                        0,
                        """
                            sget-boolean v0, $SHAPES->HIDE_ADS:Z
                            if-eqz v0, :keep
                            if-eqz p0, :keep
                            new-instance v1, Ljava/util/ArrayList;
                            invoke-direct { v1 }, Ljava/util/ArrayList;-><init>()V
                            invoke-interface { p0 }, Ljava/util/List;->iterator()Ljava/util/Iterator;
                            move-result-object v2
                            :loop
                            invoke-interface { v2 }, Ljava/util/Iterator;->hasNext()Z
                            move-result v0
                            if-eqz v0, :done
                            invoke-interface { v2 }, Ljava/util/Iterator;->next()Ljava/lang/Object;
                            move-result-object v3
                            instance-of v0, v3, $row
                            if-eqz v0, :add
                            move-object v4, v3
                            check-cast v4, $row
                            iget v0, v4, $row->$caseField:I
                            const/4 v4, 0x$AD_CASE
                            if-eq v0, v4, :loop
                            :add
                            invoke-interface { v1, v3 }, Ljava/util/List;->add(Ljava/lang/Object;)Z
                            goto :loop
                            :done
                            invoke-static { v1 }, Lcom/google/common/collect/ImmutableList;->copyOf(Ljava/util/Collection;)Lcom/google/common/collect/ImmutableList;
                            move-result-object v1
                            return-object v1
                            :keep
                            return-object p0
                        """,
                    )
                },
            )
            val returns = getter.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }.map { it.index }
            for (r in returns.reversed()) {
                val reg = (getter.implementation!!.instructions[r] as OneRegisterInstruction).registerA
                getter.addInstructionsAtLabel(
                    r,
                    """
                        invoke-static/range { v$reg .. v$reg }, ${result.type}->uaDropAds(Ljava/util/List;)Ljava/util/List;
                        move-result-object v$reg
                    """,
                )
            }
        }

        // 26.49 keeps sponsored/promoted placemark rows in a separate list (`Lawms.ag`) and inserts them into the
        // displayed rows (`Lawms.ae`) right after the response is parsed. Clearing that ad list while hiding ads
        // keeps both the displayed results and every later merge free of them.
        if (is2649) {
            val agName = result.methods.filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) && m.parameterTypes.size >= 5 &&
                    m.implementation?.instructions?.any { insn ->
                        val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        r != null && r.definingClass == result.type && r.name == adsList.name &&
                            r.parameterTypes.map(CharSequence::toString) == adsList.parameterTypes.map(CharSequence::toString)
                    } == true
            }.flatMap { m ->
                val code = m.implementation?.instructions?.toList() ?: return@flatMap emptyList()
                code.indices.filter { i ->
                    val f = code[i].field()
                    val next = code.getOrNull(i + 1)
                    code[i].opcode == Opcode.IGET_OBJECT && f?.definingClass == result.type && f.type == "Ljava/util/List;" &&
                        next?.opcode == Opcode.INVOKE_INTERFACE &&
                        next.method()?.let { it.definingClass == "Ljava/util/List;" && it.name == "iterator" && it.parameterTypes.isEmpty() } == true
                }.map { m to it }
            }.also {
                if (it.size != 1) throw PatchException("26.49 ad-placemark list insertion: found ${it.size}")
            }.single()
            val (loader, at) = agName
            val code = loader.implementation!!.instructions
            val load = code[at] as TwoRegisterInstruction
            val agField = code[at].field()!!
            val objectRegister = load.registerB
            result.methods.add(
                ImmutableMethod(
                    result.type, "uaClearAds", listOf(ImmutableMethodParameter(result.type, null, null)), "V",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(2),
                ).toMutable().apply {
                    addInstructions(
                        0,
                        """
                            sget-boolean v0, $SHAPES->HIDE_ADS:Z
                            if-eqz v0, :done
                            iget-object v0, p0, ${result.type}->${agField.name}:${agField.type}
                            if-eqz v0, :done
                            invoke-interface { v0 }, Ljava/util/List;->clear()V
                            :done
                            return-void
                        """,
                    )
                },
            )
            loader.addInstructions(at, "invoke-static { v$objectRegister }, ${result.type}->uaClearAds(${result.type})V")
        }

        // "Sponsored" rows in the search suggestions, the list under the search box while typing (issue #230). The
        // list is built in one method (the one that also words Ask Maps' "Try Ask Maps" row), which leaves a
        // suggestion of the ad kind out unless a server flag allows ads there: `if (kind == AD && !flags.ads) skip`.
        // That flag goes through HIDE_ADS (false stays false, true becomes !HIDE_ADS), so the ad is left out the
        // way it is where Google shows none.
        if (is2649) {
            val handlers = mutableListOf<Pair<String, Method>>()
            classDefForEach { c ->
                if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
                for (m in c.methods) {
                    if (m.implementation?.instructions?.any { insn ->
                            ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string ==
                                "ZeroSuggestAdCardViewModelImpl.handleUpdateResult"
                        } == true) handlers += c.type to m
                }
            }
            val (owner, found) = handlers.singleOrNull()
                ?: throw PatchException("26.49 zero-suggest ad card handler: found ${handlers.size}")
            val handler = mutableClassDefBy(owner).methods.single {
                it.name == found.name && it.returnType == found.returnType &&
                    it.parameterTypes.map(CharSequence::toString) == found.parameterTypes.map(CharSequence::toString)
            }
            val code = handler.implementation!!.instructions
            val emptyAt = code.indices.firstOrNull { i ->
                code[i].opcode == Opcode.INVOKE_INTERFACE && code[i].method()?.let {
                    it.definingClass == "Ljava/util/List;" && it.name == "isEmpty" &&
                        it.returnType == "Z" && it.parameterTypes.isEmpty()
                } == true
            } ?: throw PatchException("26.49 zero-suggest ad card: list check not found")
            val branchAt = (emptyAt + 1 until minOf(code.size, emptyAt + 6)).firstOrNull { i ->
                val ins = code[i]
                (ins.opcode == Opcode.IF_EQZ || ins.opcode == Opcode.IF_NEZ) &&
                    (ins as? BuilderOffsetInstruction)?.target?.location?.index?.let { it > i + 2 } == true
            } ?: throw PatchException("26.49 zero-suggest ad card: list branch not found")
            val branch = code[branchAt] as BuilderOffsetInstruction
            val skipTo = branch.target.location.instruction
                ?: throw PatchException("26.49 zero-suggest ad card: branch target missing")
            val bodyStart = code[branchAt + 1]
            val flagReg = (branch as OneRegisterInstruction).registerA
            handler.addInstructionsWithLabels(
                branchAt + 1,
                """
                    sget-boolean v$flagReg, $SHAPES->HIDE_ADS:Z
                    if-eqz v$flagReg, :ads_on
                    goto :hide_ad_card
                """,
                ExternalLabel("ads_on", bodyStart),
                ExternalLabel("hide_ad_card", skipTo),
            )
        } else run {
            val prefix = mapsId(ResourceType.STRING, "ASK_MAPS_SUGGESTION_PREFIX").toLong()
            val builders = mutableListOf<Pair<String, Method>>()
            classDefForEach { c ->
                if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
                for (m in c.methods) {
                    val code = m.implementation?.instructions ?: continue
                    if (code.any { (it as? NarrowLiteralInstruction)?.narrowLiteral?.toLong() == prefix } &&
                        code.any { it.opcode == Opcode.IPUT_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).type == "Lcom/google/common/collect/ImmutableList;" }
                    ) builders += c.type to m
                }
            }
            val (owner, found) = builders.singleOrNull() ?: throw PatchException("search suggestion list: found ${builders.size} builders")
            val builder = mutableClassDefBy(owner).methods.single {
                it.name == found.name && it.returnType == found.returnType &&
                    it.parameterTypes.map(CharSequence::toString) == found.parameterTypes.map(CharSequence::toString)
            }
            val code = builder.implementation!!.instructions
            // `const/16 vK, KIND; if-ne vT, vK, :keep; ...; iget-boolean vF, vFlags, flags.ads; if-eqz vF, :skip`
            val sites = code.indices.filter { i ->
                code[i].opcode == Opcode.IGET_BOOLEAN && code.getOrNull(i + 1)?.opcode == Opcode.IF_EQZ &&
                    (code[i + 1] as OneRegisterInstruction).registerA == (code[i] as TwoRegisterInstruction).registerA &&
                    (maxOf(1, i - 8) until i).any { j -> code[j].opcode == Opcode.IF_NE && code[j - 1].opcode == Opcode.CONST_16 }
            }
            val at = sites.singleOrNull() ?: throw PatchException("search suggestion ad gate: found ${sites.size}")
            val compare = (maxOf(1, at - 8) until at).last { j -> code[j].opcode == Opcode.IF_NE && code[j - 1].opcode == Opcode.CONST_16 }
            val kind = (code[compare - 1] as NarrowLiteralInstruction).narrowLiteral
            // The kind is the ad kind: the suggestion row's own "is it an ad" test -- the one its "About this ad" getter
            // asks -- compares with the same number.
            val about = mapsId(ResourceType.STRING, "ABOUT_THIS_AD_CONTENT_DESCRIPTION").toLong()
            val aboutTypes = mutableSetOf<String>()
            classDefForEach { c ->
                if (c.methods.any { m -> m.implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral?.toLong() == about } == true }) aboutTypes += c.type
            }
            val rows = code.filter { it.opcode == Opcode.INSTANCE_OF }.map { ((it as ReferenceInstruction).reference as TypeReference).type }.distinct()
            val confirmed = rows.any { row ->
                val rowClass = classDefByOrNull(row) ?: return@any false
                rowClass.methods.filter { it.returnType in aboutTypes && it.parameterTypes.isEmpty() }.any { getter ->
                    getter.implementation?.instructions?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                        ?.filter { it.definingClass == row && it.returnType == "Z" }?.any { test ->
                            rowClass.methods.firstOrNull { it.name == test.name && it.parameterTypes.map(CharSequence::toString) == test.parameterTypes.map(CharSequence::toString) }
                                ?.implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == kind } == true
                        } == true
                }
            }
            if (!confirmed) throw PatchException("search suggestion gate compares with kind $kind, not the suggestion rows' ad kind")
            if (code[at + 1].location.labels.isNotEmpty()) throw PatchException("search suggestion ad flag test is a branch target")
            val flag = (code[at] as TwoRegisterInstruction).registerA
            builder.addInstructionsWithLabels(
                at + 1,
                """
                    if-eqz v$flag, :suggestion_ads_off
                    sget-boolean v$flag, $SHAPES->HIDE_ADS:Z
                    xor-int/lit8 v$flag, v$flag, 0x1
                """,
                ExternalLabel("suggestion_ads_off", code[at + 1]),
            )
        }

        // Sponsored cards in the search results list (26.44: the card is no longer built from a unified row of the ad
        // case). The list's items are "layout items" (a layout, a view model, an enabled flag), collected one by one
        // into a snapshot list that the list's adapter is then filled from (and told about by item counts). Every item
        // is added through one small method of the snapshot; a card that is an ad has an Elements view model (the
        // server-drawn card) whose UserEvent3Params carry the ad card's data element number, read off the same
        // "ved" string the params' toString decodes. While hiding ads that method adds nothing for such an item, so the
        // adapter never holds, creates, binds or measures it. Items that are not ads are added unchanged.
        run {
            val item = LayoutItemFingerprint.classDef
            val itemClass = mutableClassDefBy(item.type)
            fun Method.code() = implementation?.instructions?.toList().orEmpty()
            fun Method.sameAs(o: Method) = name == o.name && returnType == o.returnType &&
                parameterTypes.map(CharSequence::toString) == o.parameterTypes.map(CharSequence::toString)

            // The eager wrapper the item's view model is built into (the constructor taking the model itself), the lazy
            // interface it implements and the item's getter that asks that interface: the model is only read when it
            // is already there.
            val eager = item.methods.single {
                it.name == "<init>" && it.parameterTypes.size == 3 && it.parameterTypes[2].toString() == "Z" &&
                    it.code().any { insn -> insn.opcode == Opcode.NEW_INSTANCE }
            }.code().first { it.opcode == Opcode.NEW_INSTANCE }.let { ((it as ReferenceInstruction).reference as TypeReference).type }
            val lazyType = classDefByOrNull(eager)!!.interfaces.single().toString()
            val lazyField = item.instanceFields.single { it.type == lazyType }.name
            val modelGetter = item.methods.singleOrNull { m ->
                m.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(m.accessFlags) && m.returnType.startsWith("L") &&
                    m.code().any { insn -> insn.opcode == Opcode.INVOKE_INTERFACE && ((insn as ReferenceInstruction).reference as MethodReference).definingClass == lazyType }
            } ?: throw PatchException("layout item's view model getter not found")

            // The Elements view model interface: one getter hands out the element holder, another the event params.
            val params = Ue3ParamsFingerprint.classDef
            val holder = ElementHolderFingerprint.classDef.type
            val models = mutableListOf<Pair<String, String>>()
            classDefForEach { c ->
                if (!AccessFlags.INTERFACE.isSet(c.accessFlags)) return@classDefForEach
                val ofParams = c.methods.filter { it.parameterTypes.isEmpty() && it.returnType == params.type }
                if (ofParams.size == 1 && c.methods.any { it.parameterTypes.isEmpty() && it.returnType == holder }) models += c.type to ofParams[0].name
            }
            val (model, paramsGetter) = models.singleOrNull() ?: throw PatchException("Elements view model interface: found ${models.size}")

            // The data element number, as the params' toString reads it: `ved = this.<String field>; p = decode(ved);
            // number = p.<int field>`, just before its "dataElement" label.
            val toString = params.methods.single { it.name == "toString" && it.parameterTypes.isEmpty() }.code()
            val label = toString.indexOfFirst { it.opcode == Opcode.CONST_STRING && ((it as ReferenceInstruction).reference as StringReference).string == "dataElement" }
            if (label < 0) throw PatchException("event params no longer name a dataElement")
            fun <T> before(from: Int, test: (Instruction) -> T?): T? = (from downTo 0).firstNotNullOfOrNull { test(toString[it]) }
            val number = before(label) { insn -> ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf { insn.opcode == Opcode.IGET && it.type == "I" } }
                ?: throw PatchException("dataElement number field not found")
            val decode = before(label) { insn ->
                ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
                    insn.opcode == Opcode.INVOKE_STATIC && it.returnType == number.definingClass && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;")
                }
            } ?: throw PatchException("dataElement decoder not found")
            val ved = before(label) { insn ->
                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf {
                    insn.opcode == Opcode.IGET_OBJECT && it.definingClass == params.type && it.type == "Ljava/lang/String;"
                }
            } ?: throw PatchException("ved string field not found")

            itemClass.methods.add(
                ImmutableMethod(
                    item.type, "uaKeep", listOf(ImmutableMethodParameter(item.type, null, null)), item.type,
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, MutableMethodImplementation(3),
                ).toMutable().apply {
                    addInstructions(
                        0,
                        """
                            sget-boolean v0, $SHAPES->HIDE_ADS:Z
                            if-eqz v0, :keep
                            iget-object v0, p0, ${item.type}->$lazyField:$lazyType
                            instance-of v1, v0, $eager
                            if-eqz v1, :keep
                            invoke-virtual { p0 }, ${item.type}->${modelGetter.name}()${modelGetter.returnType}
                            move-result-object v0
                            instance-of v1, v0, $model
                            if-eqz v1, :keep
                            check-cast v0, $model
                            invoke-interface { v0 }, $model->$paramsGetter()${params.type}
                            move-result-object v0
                            if-eqz v0, :keep
                            iget-object v0, v0, ${ved.definingClass}->${ved.name}:Ljava/lang/String;
                            invoke-static { v0 }, ${decode.definingClass}->${decode.name}(Ljava/lang/String;)${decode.returnType}
                            move-result-object v0
                            if-eqz v0, :keep
                            iget v0, v0, ${number.definingClass}->${number.name}:I
                            const v1, $AD_DATA_ELEMENT
                            if-ne v0, v1, :keep
                            const/4 p0, 0x0
                            :keep
                            return-object p0
                        """,
                    )
                },
            )

            // The snapshot's add method: the one small non-static method taking a layout item that adds it to a list.
            val adders = mutableListOf<Pair<String, Method>>()
            classDefForEach { c ->
                if (c.type == item.type) return@classDefForEach
                for (m in c.methods) {
                    if (AccessFlags.STATIC.isSet(m.accessFlags) || m.returnType != "V" || m.parameterTypes.map(CharSequence::toString) != listOf(item.type)) continue
                    val code = m.code()
                    if (code.size <= 8 && code.any { insn -> ((insn as? ReferenceInstruction)?.reference as? MethodReference).let { it?.definingClass == "Ljava/util/List;" && it.name == "add" } }) {
                        adders += c.type to m
                    }
                }
            }
            val (adderOwner, adderFound) = adders.singleOrNull() ?: throw PatchException("results snapshot's add method: found ${adders.size}")
            val adder = mutableClassDefBy(adderOwner).methods.single { it.sameAs(adderFound) }
            val end = adder.implementation!!.instructions.last()
            adder.addInstructionsWithLabels(
                0,
                """
                    invoke-static { p1 }, ${item.type}->uaKeep(${item.type})${item.type}
                    move-result-object p1
                    if-eqz p1, :ad_dropped
                """,
                ExternalLabel("ad_dropped", end),
            )
        }
    }
}
