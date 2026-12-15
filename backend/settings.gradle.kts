rootProject.name = "healthplus-backend"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(
    ":libs:common",
    ":services:gateway",
    ":services:auth-service",
    ":services:user-service",
    ":services:translation-service",
    ":services:notice-service",
    ":services:shop-service",
    ":tools:seeder",
)
