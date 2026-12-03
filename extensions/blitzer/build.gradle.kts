extension {
    // A name of its own: patch bundles loaded together share one class loader, so an extension called like another
    // bundle's (extensions/extension.mpe) could be read from that bundle instead.
    name = "extensions/tro123n-blitzer.mpe"
}

android {
    namespace = "io.github.tro123n.blitzer"

    defaultConfig {
        minSdk = 26
    }
}

// The extension is plain Java. Without this the Kotlin Gradle plugin's default stdlib dependency gets dexed into the
// extension -- about 1,100 kotlin.* classes merged into Maps for nothing.
configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    exclude(group = "org.jetbrains", module = "annotations")
}

dependencies {
    implementation("io.grpc:grpc-okhttp:1.62.2")
    implementation("io.grpc:grpc-protobuf:1.62.2")
    implementation("io.grpc:grpc-stub:1.62.2")
    implementation("javax.annotation:javax.annotation-api:1.3.2")
}