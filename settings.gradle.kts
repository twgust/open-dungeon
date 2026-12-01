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
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "open-dungeon"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:model")
include(":core:mvi")
include(":core:network")
include(":core:auth")
include(":core:credentials")
include(":core:database")
include(":core:designsystem")
include(":core:datastore")
include(":core:ui")
include(":domain:drafting")
include(":domain:generation")
include(":domain:ledger")
include(":domain:backup")
include(":domain:sync")
include(":domain:assistant")
include(":domain:context")
include(":domain:continuity")
include(":domain:openrouter")
include(":domain:story")
include(":domain:cover")
include(":data:generation")
include(":data:models")
include(":data:openrouter")
include(":data:story")
include(":data:ledger")
include(":data:backup")
include(":data:sync")
include(":data:cover")
include(":feature:cast:domain")
include(":feature:cast:ui")
include(":feature:connect:domain")
include(":feature:connect:ui")
include(":feature:library:domain")
include(":feature:library:ui")
include(":feature:models:domain")
include(":feature:models:ui")
include(":feature:newstory:domain")
include(":feature:newstory:ui")
include(":feature:play:domain")
include(":feature:play:ui")
include(":tools:continuity")
include(":tools:drift")
include(":tools:detekt-rules")
