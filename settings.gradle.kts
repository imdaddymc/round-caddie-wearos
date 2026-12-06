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

rootProject.name = "round-caddie-wearos"
include(":core")
// The watch app needs the Android SDK. `-PcoreOnly` builds and tests just the course maths.
if (!providers.gradleProperty("coreOnly").isPresent) include(":wear", ":mobile")
