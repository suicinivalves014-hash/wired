plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.wired.scripture"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.wired.scripture"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 21
        versionName = "3.0.0"
    }
    signingConfigs {
        create("wiredPermanent") {
            storeFile = file(System.getenv("WIRED_KEYSTORE_PATH") ?: error("WIRED_KEYSTORE_PATH is required"))
            storePassword = System.getenv("WIRED_KEYSTORE_PASSWORD") ?: error("WIRED_KEYSTORE_PASSWORD is required")
            keyAlias = System.getenv("WIRED_KEY_ALIAS") ?: error("WIRED_KEY_ALIAS is required")
            keyPassword = System.getenv("WIRED_KEY_PASSWORD") ?: error("WIRED_KEY_PASSWORD is required")
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("wiredPermanent")
        }
        getByName("release") {
            signingConfig = signingConfigs.getByName("wiredPermanent")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance:1.2.0")
    implementation("androidx.work:work-runtime-ktx:2.11.0")
    implementation("androidx.biometric:biometric:1.1.0")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

