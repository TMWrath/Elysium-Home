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
        versionCode = 4
        versionName = "0.1.2-lava"
    }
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