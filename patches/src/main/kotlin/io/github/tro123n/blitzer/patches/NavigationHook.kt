package io.github.tro123n.blitzer.patches

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c

/**
 * NavigationCameraControllerImpl.updateSharedCameraMode -- Maps names it in its own trace label. Runs about once a
 * second while guidance is live.
 */
private object NavCameraUpdateFingerprint : Fingerprint(
    returnType = "Lj\$/util/Optional;",
    filters = listOf(string("NavigationCameraControllerImpl.updateSharedCameraMode")),
    custom = { _, classDef -> !foreign(classDef.type) },
)

/**
 * Tells the extension that turn-by-turn is live (Nav.navCam, about once a second) and when it ends (Nav.navEnded):
 * the update's start, and the controller's teardown -- its no-argument method that unregisters it, passing `this` as
 * the one argument, typed as one of the controller's own interfaces.
 */
internal fun BytecodePatchContext.hookNavigation() {
    val updateRef = NavCameraUpdateFingerprint.method
    val controllerDef = classDefBy(updateRef.definingClass)
    val interfaces = controllerDef.interfaces.toSet()
    val teardowns = controllerDef.methods.filter { m ->
        m.returnType == "V" && m.parameterTypes.isEmpty() && m.implementation?.instructions?.any { insn ->
            if (insn.opcode != Opcode.INVOKE_VIRTUAL) return@any false
            val ref = insn.methodRef() ?: return@any false
            val p0 = m.implementation!!.registerCount - 1
            ref.parameterTypes.size == 1 && ref.parameterTypes[0].toString() in interfaces && (insn as Instruction35c).registerD == p0
        } == true
    }
    val teardownRef = teardowns.singleOrNull()
        ?: throw PatchException("navigation camera teardown: found ${teardowns.size} (${teardowns.map { it.name }}), expected 1")

    val controller = mutableClassDefBy(updateRef.definingClass)
    val update = controller.methods.single { it.name == updateRef.name && it.params() == updateRef.params() && it.returnType == updateRef.returnType }
    val teardown = controller.methods.single { it.name == teardownRef.name && it.parameterTypes.isEmpty() && it.returnType == "V" }
    // `this` may sit above v15, out of reach of the short invoke form.
    update.addInstruction(0, "invoke-static/range { p0 .. p0 }, $NAV->navCam(Ljava/lang/Object;)V")
    teardown.addInstruction(0, "invoke-static {}, $NAV->navEnded()V")
}
