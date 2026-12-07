plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.consola.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.consola.tv"
        minSdk = 21
        // 28 a propósito: permite ejecutar binarios propios y el almacenamiento clásico
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}
