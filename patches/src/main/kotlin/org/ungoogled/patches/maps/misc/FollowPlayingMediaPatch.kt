package org.ungoogled.patches.maps.misc

import org.ungoogled.patches.maps.ui.mapsId
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.ungoogled.patches.maps.ui.markPatched
import org.ungoogled.patches.maps.ui.sharedExtensionPatch
import org.ungoogled.patches.shared.Constants.COMPATIBILITY_MAPS
import org.w3c.dom.Element

private const val PLAYING_MEDIA = "Lorg/ungoogled/ui/PlayingMedia;"
// string/EXPAND_ and MINIMIZE_MEDIA_REMOTE_CONTROL_CONTENT_DESCRIPTION: the media button's two labels.
private val EXPAND_MEDIA_CONTROLS get() = mapsId(ResourceType.STRING, "EXPAND_MEDIA_REMOTE_CONTROL_CONTENT_DESCRIPTION")
private val MINIMIZE_MEDIA_CONTROLS get() = mapsId(ResourceType.STRING, "MINIMIZE_MEDIA_REMOTE_CONTROL_CONTENT_DESCRIPTION")
// string/DEFAULT_MEDIA_APP_DIALOG_TITLE: the Default media app list (also shown by Show media playback controls).
private val DEFAULT_MEDIA_APP_TITLE get() = mapsId(ResourceType.STRING, "DEFAULT_MEDIA_APP_DIALOG_TITLE")
private const val COMPAT_TOKEN = "Landroid/support/v4/media/session/MediaSessionCompat\$Token;"
private const val IMMUTABLE_LIST = "Lcom/google/common/collect/ImmutableList;"

/**
 * Android lists the active media sessions only to an app with notification access, which only a declared
 * notification listener can be given. A root mount install keeps the stock manifest, so it never has one.
 */
private val mediaListenerManifestPatch = resourcePatch(description = "Declares the listener notification access is given to.") {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            application.appendChild(
                manifest.createElement("service").apply {
                    setAttribute("android:name", "org.ungoogled.ui.MediaListener")
                    setAttribute("android:exported", "true")
                    setAttribute("android:permission", "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE")
                    appendChild(
                        manifest.createElement("intent-filter").apply {
                            appendChild(
                                manifest.createElement("action").apply {
                                    setAttribute("android:name", "android.service.notification.NotificationListenerService")
                                },
                            )
                        },
                    )
                },
            )
        }
    }
}

@Suppress("unused")
val followPlayingMediaPatch = bytecodePatch(
    name = "Follow playing media",
    description = "Navigation's media controls show what any app is playing (needs notification access).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MAPS)
    dependsOn(sharedExtensionPatch, mediaListenerManifestPatch)

    execute {
        markPatched("playingMediaPatched")

        fun Method.refs() = implementation!!.instructions.toList()
        fun mutable(m: Method) = mutableClassDefBy(m.definingClass).methods.single {
            it.name == m.name && it.parameterTypes == m.parameterTypes && it.returnType == m.returnType
        }

        // The media browser's connection callback: onConnected wraps the browser's session in Maps' controller,
        // or reports "sessionToken is null"; onConnectionFailed reports the app as unavailable. The settings'
        // Default media app list keeps only the apps whose connection succeeds, the media panel controls the
        // session it hands over.
        val connected = mutableListOf<Method>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            c.methods.filterTo(connected) { m ->
                m.returnType == "V" && m.parameterTypes.isEmpty() && m.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "sessionToken is null"
                } == true
            }
        }
        val onConnected = mutable(connected.singleOrNull() ?: throw PatchException("media browser callback: found ${connected.size}"))
        val callback = onConnected.definingClass
        val ins = onConnected.refs()

        // this.browserConnection, its MediaBrowserCompat (Object), and the report "unavailable" both callbacks make.
        val connectionField = ins.firstNotNullOfOrNull { i ->
            ((i as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf { i.opcode == Opcode.IGET_OBJECT && it.definingClass == callback }
        } ?: throw PatchException("media browser callback keeps no connection")
        val browserField = ins.firstNotNullOfOrNull { i ->
            ((i as? ReferenceInstruction)?.reference as? FieldReference)?.takeIf {
                i.opcode == Opcode.IGET_OBJECT && it.definingClass == connectionField.type && it.type == "Ljava/lang/Object;"
            }
        } ?: throw PatchException("media browser connection keeps no browser")
        val browserType = ins.firstNotNullOfOrNull { i ->
            ((i as? ReferenceInstruction)?.reference as? TypeReference)?.type?.takeIf { i.opcode == Opcode.CHECK_CAST }
        } ?: throw PatchException("media browser is no longer cast in onConnected")
        val unavailable = ins.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "sessionToken is null" }
            .let { i -> (ins[i + 1] as? ReferenceInstruction)?.reference as? MethodReference }
            ?: throw PatchException("\"sessionToken is null\" is no longer reported right away")

        // 1. Connected: the controller is made from the browser's session; take the app's playing one when that is
        //    another (Jellyfin's Android Auto library has a player of its own, so its idle session showed the
        //    library's suggestions instead of the song playing).
        val controllerInit = ins.indexOfFirst { i ->
            val r = (i as? ReferenceInstruction)?.reference as? MethodReference
            i.opcode == Opcode.INVOKE_DIRECT && r?.name == "<init>" &&
                r.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;", COMPAT_TOKEN)
        }
        if (controllerInit < 0) throw PatchException("the media controller is no longer made from the browser's session")
        val controller = ins[controllerInit] as Instruction35c
        val token = controller.registerE
        val made = (controllerInit downTo 0).firstOrNull { i ->
            ins[i].opcode == Opcode.NEW_INSTANCE && (ins[i] as com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction).registerA == controller.registerC
        } ?: throw PatchException("the media controller's new-instance is not in onConnected")
        (made until controllerInit).forEach { i ->
            if (ins[i].opcode != Opcode.NEW_INSTANCE && ins[i].opcode != Opcode.CHECK_CAST) throw PatchException("unexpected ${ins[i].opcode} before the media controller")
            if ((ins[i] as com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction).registerA == token) throw PatchException("session token register reused")
        }
        if (token > 15) throw PatchException("session token in v$token, out of invoke range")
        onConnected.addInstructions(
            made,
            """
                invoke-static { v$token }, $PLAYING_MEDIA->follow(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v$token
                check-cast v$token, $COMPAT_TOKEN
            """,
        )

        // 2. Connection failed (Pocket Casts, TIDAL, YouTube Music: "No root for client"): when the app has a
        //    session open, it becomes the browser's and Maps goes on as connected -- the app is listed, the panel
        //    controls it.
        val onFailed = mutableClassDefBy(callback).methods.filter { m ->
            m.name != onConnected.name && m.returnType == "V" && m.parameterTypes.isEmpty() &&
                m.implementation?.instructions?.any { ((it as? ReferenceInstruction)?.reference as? MethodReference) == unavailable } == true
        }.singleOrNull() ?: throw PatchException("media browser's onConnectionFailed not found")
        val failedImpl = onFailed.implementation!!
        if (failedImpl.registerCount - 1 < 1) throw PatchException("onConnectionFailed has no register to spare")
        onFailed.addInstructionsWithLabels(
            0,
            """
                iget-object v0, p0, $connectionField
                invoke-static { v0 }, $PLAYING_MEDIA->adopt(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :refused
                invoke-virtual { p0 }, $callback->${onConnected.name}()V
                return-void
            """,
            ExternalLabel("refused", failedImpl.instructions[0]),
        )

        // 3. Such a browser never connected, and MediaBrowser.getRoot() throws then: the helper both browsing and
        //    the panel's suggestions start with leaves it alone, and answers with nothing at once -- left unanswered,
        //    the panel's list spun until it gave up with "Could not load content" (YouTube Music, issue #78).
        val roots = mutableListOf<Method>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            c.methods.filterTo(roots) { m ->
                AccessFlags.STATIC.isSet(m.accessFlags) && m.parameterTypes.firstOrNull()?.toString() == browserType &&
                    m.implementation?.instructions?.any {
                        ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r ->
                            r.definingClass == "Landroid/media/browse/MediaBrowser;" && r.name == "getRoot"
                        } == true
                    } == true
            }
        }
        val browse = mutable(roots.singleOrNull() ?: throw PatchException("media browsing helper: found ${roots.size}"))
        val browseImpl = browse.implementation!!
        val params = browse.parameterTypes.map { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }.sum()
        if (browseImpl.registerCount - params < 1) throw PatchException("media browsing helper has no register to spare")
        // The answer: the helper's callback, the one-method interface it is handed, taking Guava's ImmutableList.
        val answerType = browse.parameterTypes.getOrNull(1)?.toString()
            ?: throw PatchException("media browsing helper takes no callback")
        val answer = classDefByOrNull(answerType)?.takeIf { AccessFlags.INTERFACE.isSet(it.accessFlags) }?.methods?.singleOrNull()
            ?.takeIf { it.returnType == "V" && it.parameterTypes.map { p -> p.toString() } == listOf(IMMUTABLE_LIST) }
            ?: throw PatchException("media browsing helper's callback $answerType is not a one-method list callback")
        browse.addInstructionsWithLabels(
            0,
            """
                invoke-static { p0 }, $PLAYING_MEDIA->browsable(Ljava/lang/Object;)Z
                move-result v0
                if-nez v0, :browse
                invoke-static { }, $IMMUTABLE_LIST->of()$IMMUTABLE_LIST
                move-result-object v0
                invoke-interface { p1, v0 }, $answerType->${answer.name}($IMMUTABLE_LIST)V
                return-void
            """,
            ExternalLabel("browse", browseImpl.instructions[0]),
        )

        // 4. The panel's Browse for such an app opens the app instead (as the browser's own "Open" does).
        val panelBrowse = mutableListOf<Pair<Method, Method>>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            if (c.fields.none { it.type == connectionField.type && !AccessFlags.STATIC.isSet(it.accessFlags) }) return@classDefForEach
            val open = c.methods.firstOrNull { m ->
                val strings = m.implementation?.instructions?.mapNotNull {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
                }.orEmpty()
                "android.intent.action.MAIN" in strings && "android-app://" in strings
            } ?: return@classDefForEach
            c.methods.filter { m ->
                m.returnType == "V" && m.parameterTypes.isEmpty() && m.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r ->
                        r.definingClass == browse.definingClass && r.name == browse.name && r.parameterTypes == browse.parameterTypes
                    } == true
                } == true
            }.forEach { panelBrowse += it to open }
        }
        // Browse is the one that empties the list it fills (the other call loads suggestions when nothing plays).
        val (browseFound, open) = panelBrowse.singleOrNull() ?: throw PatchException("media panel's Browse: found ${panelBrowse.size}")
        val panel = browseFound.definingClass
        if (open.parameterTypes.isNotEmpty()) throw PatchException("the media app is no longer opened without arguments")
        val panelConnection = classDefBy(panel).fields.first { it.type == connectionField.type && !AccessFlags.STATIC.isSet(it.accessFlags) }
        val browseButton = mutable(browseFound)
        val buttonImpl = browseButton.implementation!!
        if (buttonImpl.registerCount - 1 < 1) throw PatchException("media panel's Browse has no register to spare")
        browseButton.addInstructionsWithLabels(
            0,
            """
                iget-object v0, p0, $panel->${panelConnection.name}:${panelConnection.type}
                iget-object v0, v0, $browserField
                invoke-static { v0 }, $PLAYING_MEDIA->browsable(Ljava/lang/Object;)Z
                move-result v0
                if-nez v0, :browse
                invoke-virtual { p0 }, $panel->${open.name}()${open.returnType}
                return-void
            """,
            ExternalLabel("browse", buttonImpl.instructions[0]),
        )

        // 4b. The panel's "loading" flag is raised whenever it (re)connects and lowered only by a browse answer, which
        //     for such an app only comes when its list is opened through Maps' own expand: reconnected while folded
        //     (following the app's playing session), its list showed loading tiles for good. It reads false for such
        //     an app. The flag is the panel's Boolean getter of the field the browse callback clears.
        val cleared = mutableSetOf<String>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/") || answerType !in c.interfaces) return@classDefForEach
            c.methods.forEach { m ->
                m.implementation?.instructions?.forEach { insn ->
                    if (insn.opcode == Opcode.IPUT_BOOLEAN) {
                        val f = (insn as ReferenceInstruction).reference as FieldReference
                        if (f.definingClass == panel) cleared += f.name
                    }
                }
            }
        }
        val loadingName = cleared.singleOrNull() ?: throw PatchException("media panel's loading flag: found $cleared")
        val loading = mutable(
            classDefBy(panel).methods.singleOrNull { m ->
                (m.returnType == "Ljava/lang/Boolean;" || m.returnType == "Z") && m.parameterTypes.isEmpty() &&
                    m.implementation?.instructions?.any {
                        it.opcode == Opcode.IGET_BOOLEAN && ((it as ReferenceInstruction).reference as FieldReference).name == loadingName
                    } == true
            } ?: throw PatchException("media panel's loading getter not found"),
        )
        // Its only register holds `this`: the extension reads the flag (and the panel's browser) by name.
        // 26.49's panel getter returns the flag as a primitive boolean instead of a boxed Boolean.
        if (loading.returnType == "Ljava/lang/Boolean;") {
            loading.addInstructions(
                0,
                """
                    invoke-static { p0 }, $PLAYING_MEDIA->loading(Ljava/lang/Object;)Ljava/lang/Boolean;
                    move-result-object p0
                    return-object p0
                """,
            )
        } else {
            loading.addInstructions(
                0,
                """
                    invoke-static { p0 }, $PLAYING_MEDIA->loadingPrimitive(Ljava/lang/Object;)Z
                    move-result p0
                    return p0
                """,
            )
        }
        val loadingNames = listOf(loadingName, panelConnection.name, browserField.name)

        // 5. The panel follows its app while connected (issue #78): it connects with the connection's connect method
        //    (the one asking for suggested media) and disconnects with the one disconnecting the MediaBrowser; the
        //    extension reconnects it when the app plays in a session other than the one the panel controls.
        val connection = classDefBy(connectionField.type)
        val connect = connection.methods.singleOrNull { m ->
            m.returnType == "V" && m.parameterTypes.size == 1 && m.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "android.service.media.extra.SUGGESTED"
            } == true
        } ?: throw PatchException("media browser connection's connect method not found")
        val disconnect = connection.methods.singleOrNull { m ->
            m.returnType == "V" && m.parameterTypes.isEmpty() && m.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r ->
                    r.definingClass == "Landroid/media/browse/MediaBrowser;" && r.name == "disconnect"
                } == true
            } == true
        } ?: throw PatchException("media browser connection's disconnect method not found")
        fun panelCalling(target: Method) = classDefBy(panel).methods.filter { m ->
            m.returnType == "V" && m.parameterTypes.isEmpty() && m.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r ->
                    r.definingClass == connection.type && r.name == target.name && r.parameterTypes == target.parameterTypes
                } == true
            } == true
        }
        val panelConnect = mutable(panelCalling(connect).singleOrNull() ?: throw PatchException("media panel's connect: found ${panelCalling(connect).size}"))
        val panelDisconnect = mutable(panelCalling(disconnect).singleOrNull() ?: throw PatchException("media panel's disconnect: found ${panelCalling(disconnect).size}"))
        if (panelConnect.implementation!!.registerCount - 1 < 1) throw PatchException("media panel's connect has no register to spare")
        panelConnect.addInstructions(
            0,
            """
                iget-object v0, p0, $panel->${panelConnection.name}:${panelConnection.type}
                invoke-static { p0, v0 }, $PLAYING_MEDIA->panel(Ljava/lang/Object;Ljava/lang/Object;)V
            """,
        )
        panelDisconnect.addInstructions(0, "invoke-static { p0 }, $PLAYING_MEDIA->panelGone(Ljava/lang/Object;)V")

        fun answer(name: String, value: String) {
            val getter = mutableClassDefBy(PLAYING_MEDIA).methods.singleOrNull {
                it.name == name && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;"
            } ?: throw PatchException("$PLAYING_MEDIA->$name() not found")
            val first = getter.implementation!!.instructions.first()
            if (first.opcode != Opcode.CONST_STRING) throw PatchException("$name() no longer starts with const-string")
            getter.replaceInstruction(0, "const-string v${(first as com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction).registerA}, \"$value\"")
        }
        answer("connectMethod", panelConnect.name)
        answer("disconnectMethod", panelDisconnect.name)
        answer("loadingFields", loadingNames.joinToString(","))

        // 6. Notification access has no runtime prompt: ask once, where it matters -- when the media panel opens
        //    (its button's click, right after it toggles the panel) and when the Default media app list opens (the
        //    dialog, as it is handed back to be shown).
        fun Method.hasLiteral(id: Int) = implementation?.instructions?.any { (it as? WideLiteralInstruction)?.wideLiteral == id.toLong() } == true
        val buttons = mutableListOf<String>()
        val expand = EXPAND_MEDIA_CONTROLS
        val minimize = MINIMIZE_MEDIA_CONTROLS
        val defaultAppTitle = DEFAULT_MEDIA_APP_TITLE
        val lists = mutableListOf<Method>()
        classDefForEach { c ->
            if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
            if (c.methods.any { it.hasLiteral(expand) } && c.methods.any { it.hasLiteral(minimize) }) buttons += c.type
            c.methods.filterTo(lists) { it.returnType.startsWith("L") && it.hasLiteral(defaultAppTitle) }
        }
        val button = classDefBy(buttons.singleOrNull() ?: throw PatchException("media button: found ${buttons.size}"))
        val relabel = button.methods.singleOrNull { it.name != "<init>" && it.hasLiteral(minimize) }
            ?: throw PatchException("media button's relabelling method not found")
        val context = button.fields.singleOrNull { it.type == "Landroid/content/Context;" && !AccessFlags.STATIC.isSet(it.accessFlags) }
            ?: throw PatchException("media button keeps no Context")
        fun Method.relabelAt() = implementation?.instructions?.indexOfFirst {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.let { r ->
                r.definingClass == button.type && r.name == relabel.name && r.parameterTypes.isEmpty()
            } == true
        } ?: -1
        val click = mutable(
            button.methods.singleOrNull { m ->
                // (it returned a click result up to 26.36, nothing since 26.43)
                !AccessFlags.STATIC.isSet(m.accessFlags) && m.parameterTypes.size == 1 && m.relabelAt() >= 0
            } ?: throw PatchException("media button's click not found"),
        )
        val clickIns = click.refs()
        val toggled = click.relabelAt()
        // The register the toggled state went through is free once the panel has been relabelled.
        val toggle = clickIns.getOrNull(toggled - 1)
        if (toggle?.opcode != Opcode.IPUT_BOOLEAN) throw PatchException("media button's click no longer toggles the panel right before relabelling")
        val free = (toggle as TwoRegisterInstruction).registerA
        if (free > 15) throw PatchException("media button's toggle in v$free, out of invoke range")
        if (clickIns.drop(toggled + 1).any { it.opcode !in setOf(Opcode.SGET_OBJECT, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID) }) {
            throw PatchException("media button's click does more after relabelling")
        }
        click.addInstructions(
            toggled + 1,
            """
                iget-object v$free, p0, $context
                invoke-static { v$free }, $PLAYING_MEDIA->askAccess(Ljava/lang/Object;)V
            """,
        )

        val list = mutable(lists.singleOrNull() ?: throw PatchException("Default media app list: found ${lists.size}"))
        val returned = list.refs().withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }
        val dialog = returned.singleOrNull() ?: throw PatchException("Default media app list returns its dialog ${returned.size} times")
        val dialogReg = (dialog.value as OneRegisterInstruction).registerA
        if (dialogReg > 15) throw PatchException("Default media app dialog in v$dialogReg, out of invoke range")
        list.addInstructions(
            dialog.index,
            "invoke-static { v$dialogReg }, $PLAYING_MEDIA->askAccess(Ljava/lang/Object;)V",
        )
    }
}
