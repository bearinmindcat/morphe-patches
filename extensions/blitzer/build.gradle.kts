extension {
    name = "extensions/tro123n-blitzer.mpe"
}

android {
    namespace = "io.github.tro123n.blitzer"

    defaultConfig {
        minSdk = 26
    }

    lint {
        abortOnError = false
    }
}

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

tasks.named<Sync>("syncExtension") {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
