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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "pulp-pdf"

// Pulp v2 module graph (docs/plan/01-architecture.md).
// feature:studio and the remaining 0.6 feature modules return in stages 08-11 on the Rust core.
include(":app")
include(":core:common")
include(":core:pdf")
include(":core:data")
include(":core:rust")
include(":core:ui")
include(":feature:library")
include(":feature:reader")
