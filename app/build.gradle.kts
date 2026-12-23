plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ir.javademorady.daftarche"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.javademorady.daftarche"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
}

kotlin { jvmToolchain(17) }
