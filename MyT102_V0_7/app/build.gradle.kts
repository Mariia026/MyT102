plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mariat102.myt102"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mariat102.myt102"
        minSdk = 23
        targetSdk = 35
        versionCode = 5
        versionName = "0.7"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
