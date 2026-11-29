pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Tratto"

include(":app")
include(":core:designsystem")
include(":core:model")
include(":core:ink-codec")
include(":core:database")
include(":core:data")
include(":core:recognition")
include(":feature:editor")
include(":feature:library")
include(":feature:settings")
include(":feature:search")
include(":core:export")
include(":core:ai")
include(":core:sync")
include(":core:notebook-format")
