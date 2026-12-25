extension {
    name = "extensions/samsungkeyscafe.mpe"
}

android {
    namespace = "org.ungoogled.samsungkeyscafe"

    defaultConfig {
        // Keys Cafe 1.7.00.13 itself requires Android 12 (API 31).
        minSdk = 31
    }
}

// Plain Java, like the other extensions: keep the Kotlin stdlib out of the dex.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}
