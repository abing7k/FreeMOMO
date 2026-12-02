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

rootProject.name = "FreeMOMO"

include(":algorithm")
project(":algorithm").projectDir = file("algorithm")

include(
    ":app",
    ":core",
    ":domain",
    ":database",
    ":data",
    ":ui",
    ":learning",
    ":review",
    ":wordbook",
    ":statistics",
    ":backup",
    ":sync"
)
