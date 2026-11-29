import java.util.Properties

plugins {
    alias(libs.plugins.tratto.android.application)
    alias(libs.plugins.tratto.android.compose)
    alias(libs.plugins.tratto.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "it.tratto.notes"

    defaultConfig {
        applicationId = "it.tratto.notes"
        // The release workflow passes -PversionCode/-PversionName (from the run number and the tag).
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 2
        versionName = providers.gradleProperty("versionName").orNull ?: "0.5.0"
    }

    buildFeatures {
        buildConfig = true
    }

    // Per-app language (Android 13+ settings): locales generated from the values-<lang> folders.
    androidResources {
        generateLocaleConfig = true
    }

    // Release signing from keystore.properties (never committed): storeFile, storePassword, keyAlias, keyPassword.
    val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
        Properties().apply { file.inputStream().use { load(it) } }
    }
    signingConfigs {
        // The shared debug key (never committed: CI writes it from a repository secret, a computer copies it
        // there) makes a debug build from anywhere install over the app on the tablet and keep its data.
        // Without it the usual per-computer debug key is used.
        rootProject.file("signing/debug.keystore").takeIf { it.exists() }?.let { shared ->
            getByName("debug") { storeFile = shared }
        }
        if (keystore != null) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    // The local AI loads the CPU variant of llama.cpp that fits the device from the native library folder,
    // so native libraries are extracted at install time.
    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // Native symbol tables for readable crash reports in the Play Console.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:sync"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:library"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:search"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
