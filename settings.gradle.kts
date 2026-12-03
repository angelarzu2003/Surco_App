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
        // Solo NewPipe Extractor (y su nanojson) y TrueTime (lo usa el SDK de TIDAL) se publican en JitPack.
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.TeamNewPipe")
                includeGroup("com.github.instacart.truetime-android")
                includeGroup("com.github.instacart")
            }
        }
    }
}

rootProject.name = "Surco"

include(":app")
include(":core:domain")
include(":core:security")
include(":core:database")
include(":core:data")
include(":core:ui")
include(":core:testing")
include(":engine:playback")
include(":engine:streaming")
include(":engine:youtube")
include(":engine:audio-analysis")
include(":engine:recommender")
include(":engine:video")
include(":feature:home")
include(":feature:library")
include(":feature:search")
include(":feature:playlists")
include(":feature:player")
include(":feature:settings")
include(":feature:explore")
include(":feature:downloads")
include(":feature:video")
include(":feature:tidal")
include(":feature:report")
include(":baselineprofile")
