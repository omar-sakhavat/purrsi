pluginManagement {
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "io.github.takahirom.roborazzi") {
                useModule("io.github.takahirom.roborazzi:roborazzi-gradle-plugin:${requested.version}")
            }
        }
    }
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

rootProject.name = "Purrsi"
include(":app")
include(":tester")
