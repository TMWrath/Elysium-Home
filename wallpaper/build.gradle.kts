plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.tmwrath.tmw"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.tmwrath.tmw"
        minSdk = 24
        targetSdk = 35
        versionCode = 6
        versionName = "0.1.4-beta.1"
    }
    providers.environmentVariable("TMW_DEBUG_KEYSTORE").orNull?.let { path ->
        signingConfigs.getByName("debug") { storeFile = file(path) }
    }
    // The gallery ships full-resolution artwork; preserve its original PNG encoding.
    buildTypes.getByName("release") { isCrunchPngs = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
}