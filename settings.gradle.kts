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

rootProject.name = "SWingRDP"
include(":host")
project(":host").projectDir = file("release-tools/host-gradle")
includeBuild("input-runtime")
// Pinned W2IN source snapshot. Upstream is developed separately; update the
// commit and re-run both its Core tests and the Host tests when changing it.
includeBuild("third-party/w2in")
