plugins {
    alias(libs.plugins.tratto.android.library)
    alias(libs.plugins.tratto.hilt)
    alias(libs.plugins.androidx.room)
}

android {
    namespace = "it.tratto.notes.core.database"
}

room {
    schemaDirectory("$projectDir/schemas")
}

android {
    // MigrationTestHelper reads the exported schemas from the test assets.
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
}

dependencies {
    api(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
