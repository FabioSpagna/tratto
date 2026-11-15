plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.android.compose)
    alias(libs.plugins.tratto.hilt)
}

android {
    // android.util.Log (conversion debug logs) returns defaults in JVM unit tests
    testOptions.unitTests.isReturnDefaultValues = true
    namespace = "it.tratto.notes.feature.editor"
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(project(":core:ink-codec"))
    implementation(project(":core:data"))
    implementation(project(":core:recognition"))
    implementation(project(":core:export"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.ink.authoring)
    implementation(libs.androidx.ink.brush)
    implementation(libs.androidx.ink.strokes)
    implementation(libs.androidx.ink.rendering)
    implementation(libs.androidx.input.motionprediction)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
