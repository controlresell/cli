rootProject.name = "cli"
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
include(":cli")
