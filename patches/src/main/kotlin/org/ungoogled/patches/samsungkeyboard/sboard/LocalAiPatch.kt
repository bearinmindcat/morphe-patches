package org.ungoogled.patches.samsungkeyboard.sboard

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element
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
import org.ungoogled.patches.shared.addInstructionsAtLabel

private const val LOCAL_AI = "Lorg/ungoogled/samsungkeyboard/localai/LocalAi;"
private const val SCAN_TEXT = "Lorg/ungoogled/samsungkeyboard/localai/ScanText;"
private const val KEYBOARD_SERVICE = "Lcom/samsung/android/honeyboard/service/HoneyBoardService;"
private const val IME = "Landroid/inputmethodservice/InputMethodService;"

/** Translate's view models (names kept in every build). */
private const val TRANSLATION_VIEW_MODEL = "Lcom/samsung/android/honeyboard/textboard/translate/viewmodel/TranslationViewModel;"
private const val ABS_TRANSLATION_VIEW_MODEL = "Lcom/samsung/android/honeyboard/textboard/translate/viewmodel/AbsTranslationViewModel;"

/** Translate's "is it on the device?" check asks the chat translation's room whether it is translating. */
private const val CHAT_TRANSLATING = "Lcom/samsung/android/honeyboard/base/chattranslate/ChatRoomConfig;->isTranslateRunning()Z"

/** Scan text's screen (translucent: only Android's photo picker and its dialogs show). */
private const val SCAN_ACTIVITY = "org.ungoogled.samsungkeyboard.localai.ScanTextActivity"

/** Samsung Gallery's Extract text engine (ncnn + PP-OCRv5 glue), which the patches already carry for Gallery. */
private const val ABI = "arm64-v8a"
private const val OCR_LIBRARY = "libgallerynn.so"

/** A toolbar button as the toolbar holds it (name kept in every build). */
private const val BEE_ITEM = "Lcom/samsung/android/honeyboard/beehive/data/BeeItem;"

/** Sogou's text scan camera (China), which the keyboard's "Text scan" button opens. */
private const val SOGOU_OCR = "Lcom/samsung/android/honeyboard/friends/ocr/SogouOcrActivity;"

private val scanTextResourcesPatch = resourcePatch(
    description = "Adds the Scan text screen and the text reader's runtime.",
) {
    execute {
        // Same file as Samsung Gallery's Extract text (its JNI names are bound to the engine's class, which the keyboard's
        // extension carries unchanged). 64-bit ARM only, like the keyboard on phones.
        if (listApkEntries("lib/").none { it.startsWith("lib/$ABI/") }) throw PatchException("the keyboard has no $ABI libraries")
        val library = ScanTextResources::class.java.classLoader.getResourceAsStream("samsunggallery/lib/$ABI/$OCR_LIBRARY")
            ?: throw PatchException("$OCR_LIBRARY is missing from the patches")
        get("lib/$ABI/$OCR_LIBRARY").apply {
            parentFile.mkdirs()
            outputStream().use { out -> library.use { it.copyTo(out) } }
        }
        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            // An added library is stored compressed: it has to be unpacked at install.
            application.setAttribute("android:extractNativeLibs", "true")
            application.appendChild(manifest.createElement("activity").apply {
                setAttribute("android:name", SCAN_ACTIVITY)
                setAttribute("android:exported", "false")
                setAttribute("android:excludeFromRecents", "true")
                setAttribute("android:taskAffinity", "")
                setAttribute("android:theme", "@android:style/Theme.Translucent.NoTitleBar")
                setAttribute("android:configChanges", "orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode")
            })
        }
    }
}

private object ScanTextResources

/**
 * Local AI (idea: JohninNL's Gboard Local AI in Dutch App Patches, GPLv3; host: Local Model Host, Apache-2.0; no code of
 * theirs is used). Samsung's Translate bar translates with the model Local Model Host runs on the phone, and the
 * toolbar's "Text scan" button reads text from a picture on the phone.
 *
 * Translate: the keyboard's Google Cloud Translation client (its Retrofit service, the interface with Google's paths)
 * is handed to LocalAi, which returns a stand-in answering the language list and translations on the phone. On One UI
 * 6.1+ (Galaxy AI) the bar would ask Samsung's AI service instead: there the bar's reads of the Galaxy AI flag (the one
 * getProcessDataMethods reads: "Server" / "Server only") answer no, so it takes the same Google path, which is the
 * stand-in. Off One UI 6.1 those reads already say no.
 *
 * Scan text: Samsung's "Text scan" toolbar button (Sogou's camera, China only) is offered everywhere and opens
 * ScanTextActivity: a picture from Android's photo picker, read by Samsung Gallery's Extract text engine (PP-OCRv5 on
 * the phone; its model downloaded once after Allow), reviewed, then inserted where the user was typing.
 */
@Suppress("unused")
val localAiPatch = bytecodePatch(
    name = "Local AI",
    description = "Translates with the Local Model Host app's on-device AI model and scans text from pictures.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_SAMSUNG_KEYBOARD)
    category(SBOARD)
    dependsOn(scanTextResourcesPatch)
    extendWith(SAMSUNG_KEYBOARD_EXTENSION)

    execute {
        mutableClassDefBy(KEYBOARD_SERVICE).methods.firstOrNull { it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V" }
            ?.addInstructions(
                0,
                "invoke-static/range { p0 .. p0 }, $LOCAL_AI->keyboardCreated($IME)V\n" +
                    "invoke-static/range { p0 .. p0 }, $SCAN_TEXT->keyboardCreated(Landroid/content/Context;)V",
            )
            ?: throw PatchException("the keyboard service's onCreate was not found")

        replaceTranslationService()
        val reads = answerGalaxyAiForTranslate()
        skipGooglePrivacyNotice()
        val scan = offerScanText()
        sboardLog.info("Local AI: Translate service replaced, $reads Galaxy AI flag reads answered, Text scan button $scan")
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
 * The "Text scan" button (its class names it "ocr" and opens Sogou's camera): alive on every phone (isDead), no
 * network notice (isUsingNetwork) and a tap opens Scan text (execute). The class also serves other buttons (it switches
 * on a type), so each check asks LocalAi with the button's id first. Returns the button's class.
 */
private fun BytecodePatchContext.offerScanText(): String {
    val classes = methodsWhere { m ->
        m.name == "execute" && m.parameterTypes.isEmpty() && m.returnType == "V" &&
            m.instructions().any { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type == SOGOU_OCR }
    }.map { it.definingClass }.distinct().filter { type ->
        classDefBy(type).methods.any { it.name == "<init>" && "ocr" in it.strings() }
    }
    val button = classes.singleOrNull() ?: throw PatchException("expected one Text scan button class, found $classes")
    // The ...400 builds give the button a class of its own (with one-register methods), the ...300 builds share it.
    val ownClass = classDefBy(button).methods.filter { it.name == "<init>" }.none { "mushroom" in it.strings() || "kbd_setting" in it.strings() }
    fun hook(name: String, returnType: String, check: String, answer: String) {
        val method = classDefBy(button).methods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returnType }
            ?: throw PatchException("the Text scan button has no $name()")
        mutable(method).apply {
            val smali = if (implementation!!.registerCount >= 2) {
                "invoke-virtual {p0}, $definingClass->getBeeId()Ljava/lang/String;\nmove-result-object v0\n" +
                    "invoke-static {v0}, $SCAN_TEXT->$check(Ljava/lang/String;)Z\nmove-result v0\n" +
                    "if-eqz v0, :sboard_orig\n$answer"
            } else if (ownClass && check == "scanButton") {
                // Only "this" in a register: the button's own class answers outright (v0 is p0 here).
                answer
            } else {
                throw PatchException("the Text scan button's $name() has no spare register")
            }
            val before = countReal()
            if (smali.contains(":sboard_orig")) {
                addInstructionsWithLabels(0, smali, ExternalLabel("sboard_orig", implementation!!.instructions.first()))
            } else {
                addInstructions(0, smali)
            }
            checkInserted(before, smali)
        }
    }
    hook("isDead", "Z", "scanButton", "const/4 v0, 0x0\nreturn v0")
    // Shown (Samsung shows it only with China's text scan): visibility 0, as the button sets it there.
    val update = classDefBy(button).methods.firstOrNull { it.name == "updateBeeVisibility" && it.parameterTypes.isEmpty() && it.returnType == "V" }
        ?: throw PatchException("the Text scan button has no updateBeeVisibility()")
    val setVisibility = update.instructions().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .firstOrNull { it.name == "setBeeVisibility" && it.parameterTypes.map(CharSequence::toString) == listOf("I") }
        ?: throw PatchException("the Text scan button doesn't set its visibility")
    hook("updateBeeVisibility", "V", "scanButton",
        "const/4 v0, 0x0\ninvoke-virtual {p0, v0}, ${setVisibility.definingClass}->setBeeVisibility(I)V\nreturn-void")
    if (classDefBy(button).methods.any { it.name == "isUsingNetwork" && it.parameterTypes.isEmpty() && it.returnType == "Z" }) {
        hook("isUsingNetwork", "Z", "scanButton", "const/4 v0, 0x0\nreturn v0")
    }
    hook("execute", "V", "scanText", "return-void")

    // Samsung lists the button in the toolbar order only on Chinese phones: both orders (Samsung's preset, the user's
    // saved one) get it under "..." through their list getter (d()List of the toolbar set interface).
    /** The ()List method a toolbar set interface declares, or null. */
    fun String.listMethod() = classDefByOrNull(this)?.takeIf { com.android.tools.smali.dexlib2.AccessFlags.INTERFACE.isSet(it.accessFlags) }
        ?.methods?.filter { it.parameterTypes.isEmpty() && it.returnType == "Ljava/util/List;" && it.implementation == null }
        ?.singleOrNull()?.name
    /** Every interface of a class and its superclasses. */
    fun String.allInterfaces(): Set<String> {
        val found = mutableSetOf<String>()
        var type: String? = this
        while (type != null) {
            val c = classDefByOrNull(type) ?: break
            found += c.interfaces
            type = c.superclass
        }
        return found
    }
    val interfaces = methodsWithString("bee_user_set_main").map { it.definingClass }.distinct()
        .flatMap { it.allInterfaces().filter { i -> i.listMethod() != null } }.distinct()
    val setInterface = interfaces.singleOrNull()
        ?: throw PatchException("expected one toolbar set interface beside bee_user_set_main, found $interfaces")
    val listName = setInterface.listMethod()!!
    val getters = mutableListOf<Method>()
    classDefForEach { c ->
        if (setInterface !in c.type.allInterfaces()) return@classDefForEach
        val getter = c.methods.firstOrNull { it.name == listName && it.parameterTypes.isEmpty() && it.returnType == "Ljava/util/List;" }
            ?: return@classDefForEach
        // Only the sets that hold their list (the manager in between asks its current set).
        if (getter.instructions().none { it.opcode == Opcode.IGET_OBJECT } || getter.instructions().any { it.opcode in INVOKES }) {
            return@classDefForEach
        }
        getters += getter
    }
    for (getter in getters) mutable(getter).apply {
        val code = implementation!!.instructions
        for (i in code.indices.reversed().filter { code[it].opcode == Opcode.RETURN_OBJECT }) {
            val r = (code[i] as OneRegisterInstruction).registerA
            val smali = "invoke-static/range { v$r .. v$r }, $SCAN_TEXT->withScanButton(Ljava/util/List;)Ljava/util/List;\n" +
                "move-result-object v$r"
            val before = countReal()
            addInstructionsAtLabel(i, smali)
            checkInserted(before, smali)
        }
    }
    if (getters.size < 2) throw PatchException("expected the toolbar's preset and saved orders, found ${getters.size}")

    // Where the toolbar may show which button (field types, work-profile rules): "Text scan" follows the rules of
    // Samsung's own text extraction button (Smart select's), which the policy knows; it otherwise only lets it show on
    // Chinese phones.
    // The policy is what a toolbar button's getBeeVisibility asks with the button's id: a (String)I call.
    val itemVisibility = classDefByOrNull(BEE_ITEM)?.methods?.firstOrNull { it.name == "getBeeVisibility" && it.returnType == "I" && it.parameterTypes.isEmpty() }
        ?: throw PatchException("the toolbar's $BEE_ITEM.getBeeVisibility was not found")
    val policyCall = itemVisibility.instructions().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .singleOrNull { it.returnType == "I" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;") }
        ?: throw PatchException("the toolbar's visibility policy call was not found")
    val policy = classDefByOrNull(policyCall.definingClass)?.methods?.firstOrNull {
        it.name == policyCall.name && it.returnType == "I" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;")
    } ?: throw PatchException("the toolbar's visibility policy ${policyCall.definingClass}->${policyCall.name} was not found")
    mutable(policy).apply {
        val id = "p${if (policy.isStatic) 0 else 1}"
        val smali = "invoke-static/range { $id .. $id }, $SCAN_TEXT->visibilityId(Ljava/lang/String;)Ljava/lang/String;\n" +
            "move-result-object $id"
        val before = countReal()
        addInstructions(0, smali)
        checkInserted(before, smali)
    }
    return button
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

