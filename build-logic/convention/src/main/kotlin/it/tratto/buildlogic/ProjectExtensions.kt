package it.tratto.buildlogic

import com.android.build.api.dsl.CompileOptions
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.intVersion(alias: String): Int =
    findVersion(alias).get().requiredVersion.toInt()

internal fun VersionCatalog.library(alias: String) = findLibrary(alias).get()

private fun Project.javaVersion(): JavaVersion = JavaVersion.toVersion(libs.intVersion("jvmTarget"))

/** Java and Kotlin target the same JVM bytecode level in every Android module. */
internal fun Project.configureJvmTarget(compileOptions: CompileOptions) {
    compileOptions.sourceCompatibility = javaVersion()
    compileOptions.targetCompatibility = javaVersion()
    extensions.configure<KotlinAndroidProjectExtension> {
        compilerOptions.jvmTarget.set(JvmTarget.fromTarget(libs.intVersion("jvmTarget").toString()))
    }
}
