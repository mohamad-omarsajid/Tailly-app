// settings.gradle.kts
// The FIRST file Gradle reads. It answers two questions:
//   1. Where do I download plugins and libraries from? (repositories)
//   2. Which modules make up this project? (include)

pluginManagement {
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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()       // Android libraries (AndroidX, Material, Google sign-in)
        mavenCentral() // Everything else (Kotlin coroutines, etc.)
    }
}

rootProject.name = "Tailly"
include(":app")
