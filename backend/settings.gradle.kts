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
    ":libs:service-kit",
    ":services:gateway",
    ":services:auth-service",
    ":services:user-service",
    ":services:notice-service",
    ":services:shop-service",
    ":services:finance-service",
    ":services:staff-service",
    ":services:products-service",
    ":tools:seeder",
)
