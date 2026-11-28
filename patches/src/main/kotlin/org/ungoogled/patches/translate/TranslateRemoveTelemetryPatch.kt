package org.ungoogled.patches.translate

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.ungoogled.patches.gmail.methodsUsing
import org.ungoogled.patches.gmail.mutable
import org.ungoogled.patches.gmail.single
import org.ungoogled.patches.gmail.stringOrNull
import org.ungoogled.patches.translate.TranslateConstants.COMPATIBILITY_TRANSLATE
import org.w3c.dom.Element

/**
 * Google libraries bundled into Translate that register with Play services' flag service (Phenotype) and exist only
 * to report back: logging (Clearcut), performance monitoring (Primes) and surveys -- the Maps, Gmail and Photos method.
 */
private val PHENOTYPE_PACKAGES = listOf(
    "com.google.android.gms.clearcut_client",
    "com.google.android.libraries.performance.primes",
    "com.google.android.libraries.surveys",
)

private val PHENOTYPE_KEY = Regex(
    """com\.google\.android\.gms\.phenotype\.(?:heterodyne_info\.binarypb|registration\.binarypb|registration\.xml):(.+)""",
)

/** Primes' crash and memory report sender. */
private const val PRIMES_RECEIVER = "com.google.android.libraries.performance.primes.transmitter.LifeboatReceiver"
private const val CRONET_TELEMETRY = "android.net.http.EnableTelemetry"

private val telemetryManifestPatch = resourcePatch(
    description = "Deregisters Translate's logging, performance and survey libraries and turns Cronet's telemetry off.",
) {
    execute {
        var keys = 0
        var receivers = 0
        var cronet = 0
        document("AndroidManifest.xml").use { manifest ->
            fun all(tag: String) = manifest.getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
            val doomed = all("meta-data").filter { element ->
                PHENOTYPE_KEY.matchEntire(element.getAttribute("android:name"))?.groupValues?.get(1) in PHENOTYPE_PACKAGES
            } + all("receiver").filter { it.getAttribute("android:name") == PRIMES_RECEIVER }
            for (element in doomed) {
                if (element.tagName == "receiver") receivers++ else keys++
                element.parentNode.removeChild(element)
            }
            // Cronet reports its own usage while this is true.
            for (element in all("meta-data").filter { it.getAttribute("android:name") == CRONET_TELEMETRY }) {
                element.setAttribute("android:value", "false")
                cronet++
            }
        }

        var assets = 0
        for (pkg in PHENOTYPE_PACKAGES) {
            val path = "assets/phenotype/${pkg.replace('.', '_')}_package_metadata.binarypb"
            if (!get(path).exists()) continue
            delete(path)
            assets++
        }

        // Measured against this Translate version: three keys each for Clearcut and Primes, two for surveys (no
        // heterodyne key), one asset per package, one receiver and one Cronet switch.
        if (keys != 8 || assets != PHENOTYPE_PACKAGES.size || receivers != 1 || cronet != 1) {
            throw PatchException(
                "expected 8 registration keys, ${PHENOTYPE_PACKAGES.size} assets, 1 receiver and 1 Cronet switch; " +
                    "found $keys, $assets, $receivers and $cronet",
            )
        }
    }
}

/** Clearcut's own drop path, in the method that hands a log event to Play services. */
private const val NOT_LOGGED_SAMPLING = "The event was not logged due to sampling."
/** The survey service's host (HaTS), and the feedback host it switches to. */
private const val SURVEY_HOST = "scone-pa.googleapis.com"
private const val SURVEY_FEEDBACK_HOST = "feedback-pa.googleapis.com"
/** GrowthKit, the in-app promo library: the line it logs when its start-up fails. */
private const val GROWTHKIT_FAILED = "GrowthKit failed to start."
/** Guava's ImmediateFuture, by the logger name it keeps. */
private const val IMMEDIATE_FUTURE = "com.google.common.util.concurrent.ImmediateFuture"
/** Google's notification library (GNP / Chime): the line it logs when the server config disables a sign-up reason. */
private const val REGISTRATION_DISABLED = "Registration is disabled for %s."

@Suppress("unused")
val translateRemoveTelemetryPatch = bytecodePatch(
    name = "Remove telemetry",
    description = "Stops usage logging, performance reports, surveys, promo fetches and Google's push sign-up.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TRANSLATE)
    dependsOn(telemetryManifestPatch)

    execute {
        val anchors = methodsUsing(setOf(NOT_LOGGED_SAMPLING, SURVEY_HOST, GROWTHKIT_FAILED, IMMEDIATE_FUTURE, REGISTRATION_DISABLED))

        // 1. Clearcut, the logger every part of Translate reports through (taps, screens, translations' metadata,
        //    Primes' performance and crash data, the notification and account libraries): the step that hands an
        //    event to Play services takes its own "dropped by sampling" path for every event, so nothing is sent and
        //    each caller sees a normal result.
        val send = anchors.single(NOT_LOGGED_SAMPLING, "Clearcut send step")
        mutable(send).apply {
            val code = implementation!!.instructions.toList()
            val dropped = code.indexOfFirst { it.stringOrNull() == NOT_LOGGED_SAMPLING }
            // `if (!sampler.shouldLog()) { ... "not logged due to sampling" }`: the boolean test that jumps there.
            val test = code.indices.singleOrNull { i ->
                code[i].opcode == Opcode.IF_EQZ && (code[i] as BuilderOffsetInstruction).target.location.index <= dropped &&
                    (code[i] as BuilderOffsetInstruction).target.location.index >= dropped - 1 &&
                    code.getOrNull(i - 1)?.opcode == Opcode.MOVE_RESULT &&
                    ((code.getOrNull(i - 2) as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                        it.returnType == "Z" && it.parameterTypes.isEmpty()
                    } == true
            } ?: throw PatchException("Clearcut send step no longer tests its sampler before the sampling drop")
            val register = (code[test - 1] as OneRegisterInstruction).registerA
            replaceInstruction(test - 1, "const/4 v$register, 0x0")
        }

        // 2. Surveys: the survey service's host, picked in one place, now never resolves (RFC 2606 .invalid), so
        //    every survey request fails the way it does offline, and no survey is fetched or shown.
        val surveyHost = anchors.single(SURVEY_HOST, "survey host")
        mutable(surveyHost).apply {
            if (returnType != "Ljava/lang/String;" || parameterTypes.isNotEmpty()) throw PatchException("survey host is no longer a ()String getter")
            val instructions = implementation!!.instructions.toList()
            var hosts = 0
            for ((index, insn) in instructions.withIndex()) {
                val string = insn.stringOrNull() ?: continue
                if (string != SURVEY_HOST && string != SURVEY_FEEDBACK_HOST) continue
                replaceInstruction(index, "const-string v${(insn as OneRegisterInstruction).registerA}, \"scone-pa.invalid\"")
                hosts++
            }
            if (hosts != 2) throw PatchException("survey host getter no longer picks between two hosts ($hosts)")
        }

        // 3. Push sign-up: Google's notification library registers the phone (signed out: an anonymous ID, the push
        //    token, locale, app and Android version) with notifications-pa.googleapis.com at start-up and on every
        //    locale, time-zone or app change, for promo pushes ("product updates", Practice reminders). Its own
        //    "disabled by the server for this reason" test now always says disabled, so it never signs up.
        val register = anchors.single(REGISTRATION_DISABLED, "push sign-up")
        mutable(register).apply {
            val code = implementation!!.instructions.toList()
            val disabled = code.indexOfFirst { it.stringOrNull() == REGISTRATION_DISABLED }
            // `if (disabledReasons.contains(reason)) { log ...; return "disabled" }`: the contains() test that leads into
            // that block, by a branch to it (if-nez) or by falling through into it (if-eqz past it).
            val test = code.indices.filter { i ->
                (code[i].opcode == Opcode.IF_NEZ || code[i].opcode == Opcode.IF_EQZ) && i >= 2 && code[i - 1].opcode == Opcode.MOVE_RESULT &&
                    ((code[i - 2] as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                        it.name == "contains" && it.returnType == "Z"
                    } == true
            }.singleOrNull { i ->
                val target = (code[i] as BuilderOffsetInstruction).target.location.index
                if (code[i].opcode == Opcode.IF_NEZ) target in disabled - 6..disabled
                else i < disabled && disabled - i <= 8 && target > disabled
            } ?: throw PatchException("push sign-up no longer tests its disabled reasons before \"$REGISTRATION_DISABLED\"")
            replaceInstruction(test - 1, "const/4 v${(code[test - 1] as OneRegisterInstruction).registerA}, 0x1")
        }

        // 4. GrowthKit, which syncs and shows Google's in-app promos and records the events that trigger them: its
        //    start-up is reported done without starting, so it never syncs a promo and shows none.
        val failed = anchors.single(GROWTHKIT_FAILED, "GrowthKit start-up")
        val code = failed.method.implementation!!.instructions.toList()
        val at = code.indexOfFirst { it.stringOrNull() == GROWTHKIT_FAILED }
        val starter = code.subList(0, at).lastOrNull { it.opcode == Opcode.SGET_OBJECT }
            ?.let { ((it as ReferenceInstruction).reference as FieldReference).definingClass }
            ?: throw PatchException("GrowthKit start-up: its logger is no longer read before the failure line")
        val immediate = anchors[IMMEDIATE_FUTURE].orEmpty().map { it.classDef }.distinctBy { it.type }.singleOrNull()
            ?: throw PatchException("Guava's ImmediateFuture not found")
        val starts = classDefBy(starter).methods.filter {
            it.parameterTypes.isEmpty() && it.returnType.startsWith("L") && !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.returnType.toString() in immediate.interfaces
        }
        if (starts.size != 1) throw PatchException("GrowthKit start-up: expected one start method in $starter, found ${starts.size}")
        val future = starts.single().returnType.toString()
        val done = immediate.fields.singleOrNull { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == future }
            ?: throw PatchException("ImmediateFuture no longer keeps its done-with-null instance")
        mutableClassDefBy(starter).methods.single { it.name == starts.single().name && it.parameterTypes.isEmpty() && it.returnType == future }.apply {
            if (implementation!!.registerCount < 2) throw PatchException("GrowthKit start has no free register")
            addInstructions(0, "sget-object v0, ${immediate.type}->${done.name}:$future\nreturn-object v0")
        }
    }
}
