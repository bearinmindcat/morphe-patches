package org.ungoogled.patches.samsungkeyboard.sboard

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import org.ungoogled.patches.samsungkeyboard.SamsungKeyboardConstants.COMPATIBILITY_SAMSUNG_KEYBOARD
import org.ungoogled.patches.samsungkeyboard.misc.SAMSUNG_KEYBOARD_EXTENSION

private const val LOCAL_AI = "Lorg/ungoogled/samsungkeyboard/localai/LocalAi;"
private const val KEYBOARD_SERVICE = "Lcom/samsung/android/honeyboard/service/HoneyBoardService;"
private const val IME = "Landroid/inputmethodservice/InputMethodService;"

/** Translate's view models (names kept in every build). */
private const val TRANSLATION_VIEW_MODEL = "Lcom/samsung/android/honeyboard/textboard/translate/viewmodel/TranslationViewModel;"
private const val ABS_TRANSLATION_VIEW_MODEL = "Lcom/samsung/android/honeyboard/textboard/translate/viewmodel/AbsTranslationViewModel;"

/** Translate's "is it on the device?" check asks the chat translation's room whether it is translating. */
private const val CHAT_TRANSLATING = "Lcom/samsung/android/honeyboard/base/chattranslate/ChatRoomConfig;->isTranslateRunning()Z"

/**
 * Local AI (idea: JohninNL's Gboard Local AI in Dutch App Patches, GPLv3; host: Local Model Host, Apache-2.0; no code of
 * theirs is used). Samsung's Translate bar translates with the model Local Model Host runs on the phone.
 *
 * Translate: the keyboard's Google Cloud Translation client (its Retrofit service, the interface with Google's paths)
 * is handed to LocalAi, which returns a stand-in answering the language list and translations on the phone. On One UI
 * 6.1+ (Galaxy AI) the bar would ask Samsung's AI service instead: there the bar's reads of the Galaxy AI flag (the one
 * getProcessDataMethods reads: "Server" / "Server only") answer no, so it takes the same Google path, which is the
 * stand-in. Off One UI 6.1 those reads already say no.
 */
@Suppress("unused")
val localAiPatch = bytecodePatch(
    name = "Local AI",
    description = "Translates with the Local Model Host app's on-device AI model.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYBOARD)
    category(SBOARD)
    extendWith(SAMSUNG_KEYBOARD_EXTENSION)

    execute {
        mutableClassDefBy(KEYBOARD_SERVICE).methods.firstOrNull { it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V" }
            ?.addInstructions(0, "invoke-static/range { p0 .. p0 }, $LOCAL_AI->keyboardCreated($IME)V")
            ?: throw PatchException("the keyboard service's onCreate was not found")

        replaceTranslationService()
        val reads = answerGalaxyAiForTranslate()
        skipGooglePrivacyNotice()
        sboardLog.info("Local AI: Translate service replaced, $reads Galaxy AI flag reads answered")
    }
}

private val INVOKES = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)

/** Google Cloud Translation's language list, the path of one of the Translate service interface's Retrofit calls. */
private const val LANGUAGES_PATH = "v2/languages?"

/**
 * Where the keyboard creates its Translate service (Retrofit's create(Class) with the service interface, the interface
 * whose calls carry Google's API paths): the result goes through LocalAi.translationService first.
 */
private fun BytecodePatchContext.replaceTranslationService() {
    val apis = mutableListOf<String>()
    classDefForEach { c ->
        if (!com.android.tools.smali.dexlib2.AccessFlags.INTERFACE.isSet(c.accessFlags)) return@classDefForEach
        val paths = c.methods.flatMap { m -> m.annotations.flatMap { a -> a.elements.mapNotNull { (it.value as? StringEncodedValue)?.value } } }
        if (LANGUAGES_PATH in paths) apis += c.type
    }
    val api = apis.singleOrNull() ?: throw PatchException("expected one Translate service interface ($LANGUAGES_PATH), found $apis")
    val sites = methodsWhere { m -> m.instructions().any { it.opcode == Opcode.CONST_CLASS && ((it as ReferenceInstruction).reference as TypeReference).type == api } }
    var created = 0
    for (site in sites) mutable(site).apply {
        val code = implementation!!.instructions
        val at = code.indices.filter { i ->
            val r = (code[i] as? ReferenceInstruction)?.reference as? MethodReference
            r != null && code[i].opcode in INVOKES && r.definingClass == "Lretrofit2/Retrofit;" && r.returnType == "Ljava/lang/Object;" &&
                r.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Class;") &&
                code.getOrNull(i + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
        }
        for (i in at.reversed()) {
            val service = (code[i + 1] as OneRegisterInstruction).registerA
            val smali = "invoke-static/range { v$service .. v$service }, $LOCAL_AI->translationService(Ljava/lang/Object;)Ljava/lang/Object;\n" +
                "move-result-object v$service"
            val before = countReal()
            addInstructions(i + 2, smali)
            checkInserted(before, smali)
            created++
        }
    }
    if (created == 0) throw PatchException("the keyboard doesn't create its Translate service ($api) with Retrofit")
}

/**
 * "Use Translation? By continuing, you agree to the Google Privacy Policy": the Translate button's privacy notice (its
 * isExistingPrivacyPolicy) no longer applies -- nothing goes to Google. The button's class is the one whose constructor
 * names it "translation" (it also serves "sogou_translation", which keeps its notice).
 */
private fun BytecodePatchContext.skipGooglePrivacyNotice() {
    // The ...300 builds serve both buttons from one class (it switches on a type), the ...400 builds have one class each.
    val classes = methodsWhere { it.name == "<init>" && "translation" in it.strings() }.map { it.definingClass }.distinct()
    val notices = classes.mapNotNull { type ->
        classDefBy(type).methods.firstOrNull { it.name == "isExistingPrivacyPolicy" && it.parameterTypes.isEmpty() && it.returnType == "Z" }
    }
    val notice = notices.singleOrNull() ?: throw PatchException("expected one Translate button with a privacy notice, found ${notices.size}")
    mutable(notice).apply {
        if (implementation!!.registerCount < 2) throw PatchException("the Translate button's privacy check has no spare register")
        val smali = "invoke-virtual {p0}, $definingClass->getBeeId()Ljava/lang/String;\nmove-result-object v0\n" +
            "invoke-static {v0}, $LOCAL_AI->googlePrivacyNotice(Ljava/lang/String;)Z\nmove-result v0\n" +
            "if-nez v0, :sboard_keep\nconst/4 v0, 0x0\nreturn v0"
        val before = countReal()
        addInstructionsWithLabels(0, smali, ExternalLabel("sboard_keep", implementation!!.instructions.first()))
        checkInserted(before, smali)
    }
}

/**
 * Translate's reads of the Galaxy AI flag answer LocalAi.galaxyAi (no): in both view models, where the bar is built
 * (the method creating TranslationViewModel) and in its "on the device?" check. Returns how many reads.
 */
private fun BytecodePatchContext.answerGalaxyAiForTranslate(): Int {
    val processData = methodsWhere { m ->
        m.definingClass == TRANSLATION_VIEW_MODEL && m.returnType == "Ljava/lang/String;" &&
            m.strings().containsAll(listOf("On-device", "Server only"))
    }.singleOrNull() ?: throw PatchException("Translate's data processing method (\"On-device\" / \"Server only\") was not found")
    // The flag is a static boolean in the ...300 builds, a ()Z getter of the flags' singleton in the ...400 builds.
    fun Instruction.flagKey(): String? = when {
        opcode == Opcode.SGET_BOOLEAN -> ((this as ReferenceInstruction).reference as FieldReference).toString()
        opcode in INVOKES || opcode == Opcode.INVOKE_STATIC -> ((this as ReferenceInstruction).reference as MethodReference)
            .takeIf { it.returnType == "Z" && it.parameterTypes.isEmpty() }?.let { "$it" }
        else -> null
    }
    val flag = processData.instructions().mapNotNull { it.flagKey() }.distinct().singleOrNull()
        ?: throw PatchException("Translate's Galaxy AI flag was not found")
    /** Where each read of the flag leaves its value: (index to insert at, register). */
    fun List<Instruction>.flagReads(): List<Pair<Int, Int>> = indices.mapNotNull { i ->
        if (this[i].flagKey() != flag) return@mapNotNull null
        if (this[i].opcode == Opcode.SGET_BOOLEAN) return@mapNotNull i + 1 to (this[i] as OneRegisterInstruction).registerA
        val result = getOrNull(i + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction ?: return@mapNotNull null
        i + 2 to result.registerA
    }

    fun Method.readsFlag() = instructions().flagReads().isNotEmpty()
    fun Method.buildsBar() = instructions().any {
        it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == TRANSLATION_VIEW_MODEL
    }
    val builders = methodsWhere { it.buildsBar() && it.readsFlag() }
    val onDevice = methodsWhere { it.readsFlag() && CHAT_TRANSLATING in it.calls() && it.returnType == "Z" }
    if (builders.isEmpty()) throw PatchException("the Translate bar's builder does not read the Galaxy AI flag")
    if (onDevice.isEmpty()) throw PatchException("Translate's on-device check was not found")
    val methods = methodsWhere { it.definingClass in setOf(TRANSLATION_VIEW_MODEL, ABS_TRANSLATION_VIEW_MODEL) && it.readsFlag() } +
        builders + onDevice

    var reads = 0
    for (method in methods.distinctBy { it.key() }) mutable(method).apply {
        for ((at, r) in implementation!!.instructions.toList().flagReads().reversed()) {
            val smali = "invoke-static/range { v$r .. v$r }, $LOCAL_AI->galaxyAi(Z)Z\nmove-result v$r"
            val before = countReal()
            // Plain insert: only the read's own path is answered (branches to the next instruction keep skipping it).
            addInstructions(at, smali)
            checkInserted(before, smali)
            reads++
        }
    }
    return reads
}

