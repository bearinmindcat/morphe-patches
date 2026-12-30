package org.ungoogled.patches.coloros

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatch
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.ungoogled.patches.samsung.rewriteStringLiterals
import org.w3c.dom.Document
import org.w3c.dom.Element

/*
 * "Change package name" for ColorOS/OxygenOS-family launcher ports (issue #344): on an OPPO, realme or OnePlus phone
 * the stock system launcher already IS the port's own package ("com.android.launcher" for the unified ColorOS /
 * OxygenOS 16 launcher, "net.oneplus.launcher" for the old OxygenOS 11 one), a system app signed by the vendor, so the
 * patched (re-signed) copy cannot install under the same name. Renamed, it installs next to it. Same pattern as
 * coloroscontacts' and the Samsung ports' "Change package name" (issue #212): the package itself, every permission
 * and provider authority the manifest declares (and every use of one) move with it, and the code's literals follow.
 */

private val log = java.util.logging.Logger.getLogger("ChangePackageName")

private val PACKAGE_NAME = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

private fun Document.elements(tag: String): List<Element> =
    getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

private val DECLARATIONS = setOf("permission", "permission-group", "permission-tree")
private val PERMISSION_ATTRIBUTES = listOf("android:permission", "android:readPermission", "android:writePermission")

/** Permissions Android itself declares: an app's redeclaration of them is ignored, not refused. */
private val FRAMEWORK_PERMISSIONS = setOf(
    "com.android.launcher.permission.INSTALL_SHORTCUT",
    "com.android.launcher.permission.UNINSTALL_SHORTCUT",
)

private val CONST_STRING = setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO)
private fun Instruction.literal(): String? =
    if (this is ReferenceInstruction && opcode in CONST_STRING) (reference as? StringReference)?.string else null
private fun Instruction.callee(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
private fun MethodReference.key() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** Calls whose first argument after the receiver is a package name: there the app means itself. */
private val PACKAGE_ARGUMENT = setOf(
    "Landroid/content/Intent;->setPackage(Ljava/lang/String;)Landroid/content/Intent;",
    "Landroid/content/Intent;->setClassName(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;",
    "Landroid/content/ComponentName;-><init>(Ljava/lang/String;Ljava/lang/String;)V",
)
private const val CALLING_PACKAGE = "getCallingPackage()Ljava/lang/String;"

/** A name under [stock] keeps its suffix under [new]; any other declared name gets [new] in front. */
private fun moved(value: String, stock: String, new: String): String = when {
    value.startsWith("$stock.") -> new + value.substring(stock.length)
    value.startsWith("com.android.") -> "$new." + value.removePrefix("com.")
    else -> "$new.$value"
}

/**
 * The few literals that name the app itself (not an authority or permission): those passed as the package of an
 * Intent or ComponentName within the next instructions, and those in a method that compares them with the calling
 * package (a provider that only answers its own app).
 */
private fun BytecodePatchContext.moveOwnPackageLiterals(stock: String, new: String): Int {
    val sites = mutableListOf<Pair<String, Method>>()
    classDefForEach { c ->
        if (c.type.startsWith("Lorg/ungoogled/")) return@classDefForEach
        for (m in c.methods) {
            if (m.implementation?.instructions?.any { it.literal() == stock } == true) sites += c.type to m
        }
    }
    var moved = 0
    for ((type, method) in sites) {
        val instructions = method.implementation!!.instructions.toList()
        val comparesCaller = instructions.any {
            it.callee()?.let { r -> "${r.name}(${r.parameterTypes.joinToString("")})${r.returnType}" } == CALLING_PACKAGE
        }
        val indices = instructions.indices.filter { index ->
            if (instructions[index].literal() != stock) return@filter false
            if (comparesCaller) return@filter true
            val register = (instructions[index] as OneRegisterInstruction).registerA
            // The package of an Intent / ComponentName built right after (until the register is reused).
            for (next in instructions.subList(index + 1, minOf(instructions.size, index + 12))) {
                val callee = next.callee()
                if (callee != null && callee.key() in PACKAGE_ARGUMENT && next is FiveRegisterInstruction &&
                    next.registerCount >= 2 && next.registerD == register
                ) {
                    return@filter true
                }
                if (next is OneRegisterInstruction && next.registerA == register && next.opcode.setsRegister()) break
            }
            false
        }
        if (indices.isEmpty()) continue
        val mutable = mutableClassDefBy(type).methods.first {
            it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
        }
        for (index in indices) {
            val register = (instructions[index] as OneRegisterInstruction).registerA
            mutable.replaceInstruction(index, "const-string v$register, \"$new\"")
            moved++
        }
    }
    return moved
}

/**
 * Builds a ColorOS/OxygenOS-family launcher port's "Change package name" patch (default off, issue #344). [stock] is
 * the app's real package name; [dependencies] are the port's main patches (including the shared
 * launcherCoexistencePatch from issue #144, which runs first), which run before the rename: issue #144 already moved
 * authorities and permissions that are OUTSIDE the package to "<stock>.ungoogled..." for a shared AOSP namespace like
 * "com.android.launcher" -- those still start with [stock] and move the same way as everything else. [minimumAuthorities]
 * is the fewest provider authorities the manifest must move (fewer means it changed shape).
 *
 * Moves: the package itself (original-package dropped; sharedUserId is already stripped by the port's own manifest
 * patch); every permission, permission group and permission tree the manifest declares (except the two Android
 * itself tolerates redeclared, see FRAMEWORK_PERMISSIONS), with every use of them (requests, component and provider
 * guards); every provider authority of the app; in code, every literal naming one of those (also as content:// URIs),
 * and the package itself, which there means the app itself (component names, "is this my own call" checks).
 */
internal fun colorOsChangePackageNamePatch(
    compatibility: Compatibility,
    stock: String,
    defaultName: String,
    appName: String,
    dependencies: List<Patch<*>>,
    minimumAuthorities: Int,
    description: String = "Installs next to the phone's own $appName on OPPO, realme and OnePlus phones (their system launcher is also \"$stock\").",
): BytecodePatch = bytecodePatch(
    name = "Change package name",
    description = description,
    default = false,
) {
    compatibleWith(compatibility)

    val packageName = stringOption(
        key = "packageName",
        default = defaultName,
        title = "Package name",
        description = "Must be a valid Android package name.",
        required = true,
    ) { it != null && it != stock && it.matches(PACKAGE_NAME) }

    val renamed = mutableMapOf<String, String>()

    dependsOn(
        *dependencies.toTypedArray(),
        resourcePatch(description = "Moves the manifest to the new package name.") {
            execute {
                val new = packageName.value!!
                renamed.clear()
                var authorities = 0
                var permissions = 0

                document("AndroidManifest.xml").use { manifest ->
                    val root = manifest.documentElement
                    if (root.getAttribute("package") != stock) throw PatchException("not $appName's manifest")
                    root.setAttribute("package", new)
                    // Only a system app may take over another package's data under a new name.
                    manifest.elements("original-package").forEach { it.parentNode.removeChild(it) }

                    val own = manifest.elements("*").filter { it.tagName in DECLARATIONS }
                        .map { it.getAttribute("android:name") }
                        .filter { it.isNotBlank() && it !in FRAMEWORK_PERMISSIONS }
                        .toSet()
                    if (own.isEmpty()) throw PatchException("no permission of its own in the manifest")
                    own.forEach { renamed[it] = moved(it, stock, new) }
                    permissions = own.size
                    for (element in manifest.elements("*")) {
                        val attributes = when (element.tagName) {
                            in DECLARATIONS, "uses-permission", "uses-permission-sdk-23" -> listOf("android:name", "android:permissionGroup")
                            else -> PERMISSION_ATTRIBUTES
                        }
                        for (attribute in attributes) {
                            val value = element.getAttribute(attribute)
                            if (value in own) element.setAttribute(attribute, renamed.getValue(value))
                        }
                    }

                    // Every provider of the app's own (not <queries> entries naming other apps' ones): authorities
                    // are unique on a phone.
                    val application = manifest.elements("application").single()
                    for (provider in manifest.elements("provider").filter { it.parentNode == application }) {
                        val list = provider.getAttribute("android:authorities").split(';').filter { it.isNotBlank() }
                        list.forEach { renamed[it] = moved(it, stock, new); authorities++ }
                        provider.setAttribute("android:authorities", list.joinToString(";") { renamed.getValue(it) })
                    }
                    if (renamed.values.any { it == stock }) throw PatchException("a declared name did not move")
                }

                // Static app shortcuts (res/xml), when the app has any that name itself.
                var shortcuts = 0
                decode("res/xml", "res/xml-*")
                val res = this["res"]
                for (dir in res.listFiles()!!.filter { it.isDirectory && (it.name == "xml" || it.name.startsWith("xml-")) }) {
                    for (file in dir.listFiles()!!.filter { it.name.endsWith(".xml") }) {
                        if ("\"$stock\"" !in file.readText()) continue
                        document("res/${dir.name}/${file.name}").use { xml ->
                            for (element in xml.elements("*")) {
                                if (element.getAttribute("android:targetPackage") == stock) {
                                    element.setAttribute("android:targetPackage", new)
                                    shortcuts++
                                }
                            }
                        }
                    }
                }

                log.info("$stock -> $new: $authorities authorities, $permissions permissions, $shortcuts shortcut targets")
                if (authorities < minimumAuthorities) throw PatchException("package rename found only $authorities authorities")
            }
        },
    )

    execute {
        val new = packageName.value!!
        // Exact authorities and permissions, and content:// URIs built on the authorities.
        fun rename(s: String): String? {
            renamed[s]?.let { return it }
            if (s.startsWith("content://")) {
                val rest = s.removePrefix("content://")
                val hit = renamed.keys.filter { rest == it || rest.startsWith("$it/") }.maxByOrNull { it.length } ?: return null
                return "content://" + renamed.getValue(hit) + rest.substring(hit.length)
            }
            return null
        }
        val literals = rewriteStringLiterals(::rename)
        val own = moveOwnPackageLiterals(stock, new)
        log.info("$stock -> $new: $literals authority and permission literals, $own own package literals moved")
        if (literals == 0) throw PatchException("no authority literals found to move")
        if (own == 0) throw PatchException("no literal naming the app itself found")
    }
}
