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
        google()
        mavenCentral()
    }
}

rootProject.name = "ClipStack"
include(":app")
include(":core-media")
include(":core-renderer")
include(":core-opengl")
include(":core-player")
include(":core-timeline")
include(":core-export")
include(":core-subtitle")
include(":domain")
include(":data")
include(":feature-home")
include(":feature-editor")
include(":feature-project")
include(":feature-export")
include(":feature-settings")
include(":common-ui")
