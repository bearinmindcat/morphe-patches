extension {
    name = "extensions/tiktok.mpe"
}

android {
    namespace = "org.ungoogled.tiktok"

    defaultConfig {
        // TikTok 48.3.3 itself requires Android 6.0 (API 23).
        minSdk = 23
    }
}

// Plain Java, like the other extensions: keep the Kotlin stdlib out of the dex.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}
