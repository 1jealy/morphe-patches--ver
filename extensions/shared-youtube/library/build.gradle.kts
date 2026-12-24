import com.android.build.api.dsl.LibraryExtension

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.protobuf)
}

configure<LibraryExtension> {
    namespace = "app.morphe.extension.shared.youtube"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Logger calls android.util.Log, which throws in local unit tests unless stubbed.
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(libs.androidx.javascriptengine)
    implementation(libs.gson)
    implementation(libs.hiddenapi)
    implementation(libs.protobuf.javalite)
    implementation(libs.quackjs.java)
    testImplementation(libs.junit)
    // The shared extension is always added along with this one.
    compileOnly(libs.morphe.extensions.library)
    compileOnly(project(":extensions:shared:library"))
    compileOnly(project(":extensions:shared-youtube:stub"))
    testImplementation(libs.morphe.extensions.library)
    testImplementation(project(":extensions:shared:library"))
}

// Boundary tests compile the production sources against isolated host stubs.
// Reading those sources at test runtime must invalidate a cached test result.
tasks.withType<Test>().configureEach {
    inputs.files(
        fileTree("src/main/java/app/morphe/extension/shared/wireguard"),
        file("src/main/java/app/morphe/extension/shared/patches/NetworkProxyPatch.java"),
    )
        .withPropertyName("wireguardBoundarySources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

protobuf {
    protoc {
        artifact = libs.protobuf.protoc.get().toString()
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
            }
        }
    }
}
