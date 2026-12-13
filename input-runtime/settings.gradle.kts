// Modified by the SWingRDP project for the Input Runtime.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    @Suppress("UnstableApiUsage")
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    @Suppress("UnstableApiUsage")
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "input-runtime"

// App module
include(":app")

// Core modules
include(":core:virtualization")
include(":core:model")
include(":core:hook")
include(":core:binder")
include(":core:apk")
include(":core:sandbox")
include(":core:common")
include(":core:framework")
include(":core:services")
