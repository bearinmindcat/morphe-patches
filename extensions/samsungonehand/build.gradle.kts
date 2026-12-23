extension {
    name = "extensions/samsungonehand.mpe"
}

android {
    namespace = "org.ungoogled.samsungonehand"

    defaultConfig {
        // One Hand Operation + 9.3 asks for Android 14; the patch lets it run down to Android 11 (API 30, issue
        // #289). Not higher: the dexer drops SDK_INT checks below minSdk, which silently ate the Insets/Windows
        // Android-11 branch (always took the Android-13 AttachedSurfaceControl path -> NoSuchMethodError).
        minSdk = 30
    }
}

// Plain Java, like the other extensions: keep the Kotlin stdlib out of the dex.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}
