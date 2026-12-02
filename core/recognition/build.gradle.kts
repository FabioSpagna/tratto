plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.hilt)
}

android {
    namespace = "it.tratto.notes.core.recognition"
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:ink-codec"))
    implementation(project(":core:data"))
    implementation(project(":core:ai"))
    implementation(libs.mlkit.digital.ink)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.junit)
}
