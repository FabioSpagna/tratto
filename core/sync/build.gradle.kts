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
    implementation(project(":core:database"))
    implementation(project(":core:notebook-format"))
    implementation(project(":core:data"))
    implementation(libs.okhttp)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
