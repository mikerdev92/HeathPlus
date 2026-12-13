import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Dev API address: override per machine in local.properties (not committed), e.g.
//   healthplus.devApiUrl=http://localhost:8080/   (with `adb reverse tcp:8080 tcp:8080`, for real phones / LDPlayer)
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
// 10.0.2.2 is the host machine as seen from the standard Android emulator (gateway on :8080).
val devApiUrl = localProps.getProperty("healthplus.devApiUrl") ?: "http://10.0.2.2:8080/"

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
            buildConfigField("String", "API_BASE_URL", "\"https://api-staging.healthplus.example.com/\"")
            resValue("string", "app_name_env", "HealthPlus Staging")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "API_BASE_URL", "\"https://api.healthplus.example.com/\"")
            resValue("string", "app_name_env", "HealthPlus")
        }
    }

    // Notice data: dev uses built-in sample notices (src/dev); staging/prod call the API (src/remote).
    sourceSets {
        getByName("staging").java.srcDir("src/remote/java")
        getByName("prod").java.srcDir("src/remote/java")
    }

    buildTypes {
        release {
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
