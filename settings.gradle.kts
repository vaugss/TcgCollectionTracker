pluginManagement {
    repositories {
        google()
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

rootProject.name = "TcgCollectionTracker"

include(":app")
include(":core:domain")
include(":core:data")
include(":core:ui")
include(":game:common")
include(":game:mtg")
include(":game:lorcana")
include(":game:pokemon")
include(":game:fab")
include(":backend:firebase")
