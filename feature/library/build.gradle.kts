plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.android.compose)
    alias(libs.plugins.tratto.hilt)
    id("kotlin-parcelize")
}

android {
    namespace = "it.tratto.notes.feature.library"
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:export"))

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    testImplementation(libs.junit)
}
