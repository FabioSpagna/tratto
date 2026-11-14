plugins {
    alias(libs.plugins.tratto.jvm.library)
}

dependencies {
    api(project(":core:model"))
}
