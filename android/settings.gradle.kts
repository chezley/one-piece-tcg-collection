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
        // Robolectric's runtime jars are 150-200 MB each and Maven Central answers
        // "429 Too Many Requests" for them on CI; Google's mirror of Maven Central
        // serves the same files (same checksums). Everything else: mavenCentral().
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content { includeGroup("org.robolectric") }
        }
        mavenCentral()
    }
}

rootProject.name = "OnePieceTCG"
include(":app")
