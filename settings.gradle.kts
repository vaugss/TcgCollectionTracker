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

// Kept as CardVault: Android Studio names the modules after it (CardVault.app.main), and the
// shared run configuration in .run/ points at that module. The app's visible name is in strings.xml.
rootProject.name = "CardVault"

include(":app")
include(":core:domain")
include(":core:data")
include(":core:ui")
include(":game:mtg")
