plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    // Built-in role permissions and enums come from shops-service itself, so seeded roles match the API's.
    implementation(project(":services:shops-service"))
    implementation(project(":libs:service-kit"))
    implementation("org.flywaydb:flyway-core")
    implementation("com.fasterxml.jackson.core:jackson-databind") // reads resources/catalog/catalog.json
    implementation("org.springframework.security:spring-security-crypto")
    implementation("com.oracle.database.jdbc:ojdbc8")
    implementation("org.slf4j:slf4j-simple:1.7.36")
}

configurations.all {
    // shops-service brings Logback through Spring Boot; the seeder logs with slf4j-simple.
    exclude(group = "ch.qos.logback")
    exclude(group = "org.apache.logging.log4j", module = "log4j-to-slf4j")
}

application {
    mainClass.set("com.healthplus.seeder.SeederKt")
}

tasks.named<JavaExec>("run") {
    // Migrations are read from each service's source folder, so run from the backend directory.
    workingDir = rootProject.projectDir
    systemProperty("healthplus.backend", rootProject.projectDir.absolutePath)
    standardInput = System.`in`
}
