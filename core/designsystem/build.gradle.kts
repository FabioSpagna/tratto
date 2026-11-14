plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.android.compose)
}

android {
    namespace = "it.tratto.notes.core.designsystem"
}

dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.ui.graphics)

    testImplementation(libs.junit)
}
