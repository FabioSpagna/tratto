plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.android.compose)
    alias(libs.plugins.tratto.hilt)
}

android {
    namespace = "it.tratto.notes.feature.settings"
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:ai"))
    implementation(project(":core:sync"))
    implementation(libs.play.services.auth)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
}
