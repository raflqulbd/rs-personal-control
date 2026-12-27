plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.rstailors.personalcontrol"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.rstailors.personalcontrol.test2"
        minSdk = 29
        targetSdk = 35
        versionCode = 6
        versionName = "0.6.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    // WebRTC engine for encrypted real-time camera transport.
    implementation("io.github.webrtc-sdk:android:150.7871.10")
}
