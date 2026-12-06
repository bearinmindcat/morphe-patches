group = "io.github.tro123n"

patches {
    about {
        name = "Blitzer.de Morphe patch"
        description = "Blitzer.de in Google Maps: Live-Blitzer, Gefahren, Staus und Sperrungen auf der Karte, Warnungen auf der Route, Sperrungen umfahren, optional Waze-Meldungen. Fuer jede Maps-Version, auch zusammen mit den bearinmind-Patches."
        source = "git@github.com:tro123N/morphe-patches.git"
        author = "tro123N"
        contact = "https://github.com/tro123N/morphe-patches/issues"
        website = "https://github.com/tro123N/morphe-patches"
        license = "GPLv3"
    }
}

// Separate configuration so gson is available at runtime for the
// generatePatchesList task but never bundled into the APK.
val patchListGeneratorClasspath = configurations.create("patchListGeneratorClasspath")

dependencies {
    compileOnly(libs.gson)
    patchListGeneratorClasspath(libs.gson)
}

tasks {
    register<JavaExec>("generatePatchesList") {
        description = "Build patch with patch list"

        dependsOn(build)

        classpath = sourceSets["main"].runtimeClasspath + patchListGeneratorClasspath
        mainClass.set("io.github.tro123n.blitzer.util.PatchListGeneratorKt")
    }

    // Used by gradle-semantic-release-plugin.
    publish {
        dependsOn("generatePatchesList")
    }
}

// The release's version, known to the patch: the extension compares it with the newest release (Update.java).
val generatePatchVersion = tasks.register("generatePatchVersion") {
    val out = layout.buildDirectory.dir("generated/patchVersion")
    val v = project.version.toString()
    inputs.property("version", v)
    outputs.dir(out)
    doLast {
        val f = out.get().file("io/github/tro123n/blitzer/patches/PatchVersion.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package io.github.tro123n.blitzer.patches\n\ninternal const val PATCH_VERSION = \"$v\"\n")
    }
}

kotlin.sourceSets.named("main") { kotlin.srcDir(generatePatchVersion) }
