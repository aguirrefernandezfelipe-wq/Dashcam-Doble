plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.felipe.dashcam"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.felipe.dashcam"
        minSdk = 28
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }
    signingConfigs {
        // Firma fija (clave de uso personal) para que cada versión se instale encima de la anterior
        create("fija") {
            storeFile = file("dashcam.keystore")
            storePassword = "android"
            keyAlias = "dashcam"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("fija") }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val camerax = "1.3.4"
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.lifecycle:lifecycle-service:2.7.0")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
}
