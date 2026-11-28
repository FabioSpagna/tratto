plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.hilt)
}

android {
    namespace = "it.tratto.notes.core.sync"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.core.ktx)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}
