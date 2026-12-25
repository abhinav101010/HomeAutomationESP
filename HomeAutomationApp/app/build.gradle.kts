plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.freeutils.homeautomation"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.freeutils.homeautomation"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // Default for Android emulator connecting to backend on host machine.
        // Override for a real device, e.g. http://192.168.1.10:8080/
        buildConfigField("String", "BASE_URL", "\"https://64.227.137.101/\"")

        // HTTPS host/path used by emailed reset links (Android App Links). Must match backend PASSWORD_RESET_BASE_URL.
        manifestPlaceholders["resetPasswordHost"] = "64.227.137.101"
        manifestPlaceholders["resetPasswordPathPrefix"] = "/reset-password"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.recyclerview)
    implementation(libs.swiperefreshlayout)
    implementation(libs.security.crypto)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}