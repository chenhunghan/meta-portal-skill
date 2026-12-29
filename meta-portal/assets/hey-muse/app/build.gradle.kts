plugins { id("com.android.application") }
android {
    namespace = "local.portal.muse"
    compileSdk = 35
    defaultConfig {
        applicationId = "local.portal.muse"
        minSdk = 28
        targetSdk = 28 // The first Portals are Android 9.
        versionCode = (System.currentTimeMillis() / 60000).toInt()
        versionName = "0.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    // The home app's key. Android only lets two apps be one user, and share the microphone, with the same key.
    signingConfigs { create("own") {
        storeFile = rootProject.file("../home-launcher/signing.keystore"); storePassword = "android"; keyAlias = "portal"; keyPassword = "android"
    } }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("own") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { disable += "ExpiredTargetSdkVersion"; checkReleaseBuilds = false }
}
dependencies {
    implementation("com.github.muserooms.muse-gadget-android:core:local")
    implementation("com.github.muserooms.muse-gadget-android:media-rtc:local")
    implementation("com.github.muserooms.muse-gadget-android:wakeword:local")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
