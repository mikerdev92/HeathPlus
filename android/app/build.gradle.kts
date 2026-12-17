import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Dev API address: override per machine in local.properties (not committed), e.g.
//   healthplus.devApiUrl=http://127.0.0.1:8080/   (with `adb reverse tcp:8080 tcp:8080`, for real phones / LDPlayer;
//                                                  an IP, as "localhost" lookups can hang on some emulators)
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
// 10.0.2.2 is the host machine as seen from the standard Android emulator (gateway on :8080).
val devApiUrl = localProps.getProperty("healthplus.devApiUrl") ?: "http://10.0.2.2:8080/"

/** A setting from `-Pname=value` on the command line, else local.properties. */
fun setting(name: String): String? = (findProperty(name) as String?)?.trim()?.ifEmpty { null } ?: localProps.getProperty(name)?.trim()?.ifEmpty { null }

/** Base URL with exactly one trailing slash (Retrofit needs it). */
fun apiUrl(name: String, default: String): String = (setting(name) ?: default).trimEnd('/') + "/"

// Server addresses of the installable builds, per machine in local.properties, e.g.
//   healthplus.prodApiUrl=https://api.your-domain.com/      (recommended: HTTPS)
//   healthplus.prodApiUrl=http://192.168.1.50:8080/         (your server's gateway on the LAN; plain HTTP is
//                                                            then allowed for that one host only)
val stagingApiUrl = apiUrl("healthplus.stagingApiUrl", "https://api-staging.healthplus.example.com/")
val prodApiUrl = apiUrl("healthplus.prodApiUrl", "https://api.healthplus.example.com/")

/**
 * staging/prod allow HTTPS only. When their configured address is plain HTTP (a server on your own network), this
 * generates a network security config that allows HTTP to that host alone; it overrides the main one for that flavor.
 */
fun cleartextConfigFor(flavor: String, url: String): File? {
    if (!url.startsWith("http://")) return null
    val host = URI(url).host ?: error("healthplus.${flavor}ApiUrl is not a valid URL: $url")
    val dir = layout.buildDirectory.dir("generated/netsec/$flavor/res").get().asFile
    File(dir, "xml").apply { mkdirs() }.resolve("network_security_config.xml").writeText(
        """<?xml version="1.0" encoding="utf-8"?>
<!-- Generated from healthplus.${flavor}ApiUrl: plain HTTP only to the configured server; HTTPS everywhere else. -->
<network-security-config>
    <base-config cleartextTrafficPermitted="false" />
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">$host</domain>
    </domain-config>
</network-security-config>
""",
    )
    return dir
}

android {
    namespace = "com.healthplus.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.healthplus.app"
        // Android 4.4 (API 19). The UI is Android Views (Compose needs API 21). See docs/architecture.md.
        minSdk = 19
        // API 19 has no native multidex; the debug build is over 64K methods.
        multiDexEnabled = true
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    flavorDimensions += "env"
    productFlavors {
        create("dev") {
            dimension = "env"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "API_BASE_URL", "\"$devApiUrl\"")
            resValue("string", "app_name_env", "HealthPlus Dev")
        }
        create("staging") {
            dimension = "env"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField("String", "API_BASE_URL", "\"$stagingApiUrl\"")
            resValue("string", "app_name_env", "HealthPlus Staging")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "API_BASE_URL", "\"$prodApiUrl\"")
            resValue("string", "app_name_env", "HealthPlus")
        }
    }

    // Notice data comes from the API in every flavor (src/remote); offline, the app shows the notices cached in Room.
    sourceSets {
        getByName("dev").java.srcDir("src/remote/java")
        getByName("staging").java.srcDir("src/remote/java")
        getByName("prod").java.srcDir("src/remote/java")
        cleartextConfigFor("staging", stagingApiUrl)?.let { getByName("staging").res.srcDir(it) }
        cleartextConfigFor("prod", prodApiUrl)?.let { getByName("prod").res.srcDir(it) }
    }

    // Release signing, per machine in local.properties (the keystore and its passwords are never committed):
    //   healthplus.keystore=C:/keys/healthplus-release.jks
    //   healthplus.keystorePassword=…   healthplus.keyAlias=healthplus   healthplus.keyPassword=…
    // Without it, release builds are unsigned and cannot be installed; prodDebug installs as is.
    val keystore = setting("healthplus.keystore")
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = setting("healthplus.keystorePassword") ?: error("healthplus.keystorePassword is missing")
            keyAlias = setting("healthplus.keyAlias") ?: "healthplus"
            keyPassword = setting("healthplus.keyPassword") ?: storePassword
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    androidResources {
        // Keep only the languages the app ships (smaller APK for low-end devices).
        localeFilters += listOf("en", "zh")
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.multidex)
    implementation(libs.material)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.retrofit)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.glide)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
