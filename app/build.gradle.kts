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
        versionCode = 10
        versionName = "1.3.2"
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
}
