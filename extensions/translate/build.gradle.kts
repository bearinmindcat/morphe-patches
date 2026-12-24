extension {
    name = "extensions/translate.mpe"
}

android {
    namespace = "org.ungoogled.translate"

    defaultConfig {
        // Matches Google Translate's own minSdk (docs/APK-SOURCES.md: "8+").
        minSdk = 26
    }
}

// Plain Java, like the other extensions: keep the Kotlin stdlib out of the dex.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}
