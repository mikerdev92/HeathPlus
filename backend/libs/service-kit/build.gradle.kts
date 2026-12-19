// Shared Kotlin plumbing of the shop-side services: who is calling, the shop the gateway resolved for the call,
// paged Criteria queries and the error mapping. Services add their own Spring starters; this library only compiles
// against them.
plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
}

dependencies {
    api(project(":libs:common"))
    compileOnly("org.springframework.boot:spring-boot-autoconfigure")
    compileOnly("org.springframework.boot:spring-boot-starter-web")
    compileOnly("org.springframework.boot:spring-boot-starter-validation")
    compileOnly("org.springframework.boot:spring-boot-starter-data-jpa")
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib")
}
