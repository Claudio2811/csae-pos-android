// **Sprint Mobile 1 (2026-08-16):** Settings del proyecto Android.
// Single-module por ahora (app). En Sprint 2 podemos dividir en
// :app, :data, :domain, :ui si crece.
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

rootProject.name = "CSAE Mobile"
include(":app")
