plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.hilt)
}

android {
    namespace = "it.tratto.notes.core.ai"
    ndkVersion = "30.0.16248370"
    buildFeatures { aidl = true }
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
    defaultConfig {
        // llama.cpp is built for ARM64 only (every Android tablet able to run the model is ARM64);
        // elsewhere the library is missing and the local AI is reported as unsupported.
        ndk { abiFilters += "arm64-v8a" }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.1.2"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
}
