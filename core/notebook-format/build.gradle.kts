plugins {
    alias(libs.plugins.tratto.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:ink-codec"))
    implementation(libs.kotlinx.serialization.json)

}
