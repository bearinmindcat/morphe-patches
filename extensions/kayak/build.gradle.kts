extension {
    name = "extensions/kayak.mpe"
}

android {
    namespace = "org.ungoogled.kayak"

    defaultConfig {
        // KAYAK and momondo 268.1: the universal builds need Android 12L, momondo's arm64 build Android 10.
        minSdk = 29
    }
}

// Plain Java, like the other extensions: keep the Kotlin stdlib out of the dex.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}
