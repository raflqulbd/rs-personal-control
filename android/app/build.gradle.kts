plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.rstailors.personalcontrol"
    compileSdk = 35
    defaultConfig {
        // Restore the original package ID used by the first RS Companion builds.
        // The user will uninstall the test2 package before installing this clean build.
        applicationId = "com.rstailors.personalcontrol"
        minSdk = 29
        targetSdk = 35
        versionCode = 8
        versionName = "0.8.0"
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
