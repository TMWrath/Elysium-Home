plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val checkAbandonedFeatures by tasks.registering {
    group = "verification"
    description = "Fails if abandoned Elysium features are restored from stale history or build mirrors."

    val guardedTree = fileTree("src") {
        include("**/*.kt", "**/*.xml")
    }
    inputs.files(guardedTree)

    doLast {
        val forbiddenMarkers = listOf(
            "FirstStartEntrance",
            "OnboardingPathPreset",
        )
        val violations = guardedTree.files.flatMap { source ->
            val text = source.readText()
            forbiddenMarkers
                .filter(text::contains)
                .map { marker -> "${source.relativeTo(projectDir)} contains $marker" }
        }
        check(violations.isEmpty()) {
            "Abandoned first-start entrance code must not ship:\n${violations.joinToString("\n")}"
        }
    }
}

tasks.configureEach {
    if (name == "preBuild") dependsOn(checkAbandonedFeatures)
}

android {
    namespace = "com.tmwrath.elysiumhome"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tmwrath.elysiumhome"
        minSdk = 24
        targetSdk = 35
        versionCode = 65
        versionName = "1.0.22-beta.1"
    }

    buildTypes {
        debug {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            // Built-in icon-pack resources are resolved dynamically from appfilter/component mappings;
            // keep resource shrinking off until this path has explicit shrinker-safe coverage.
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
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
    // Real org.json impl for JVM unit tests — android.jar's bundled org.json classes are stripped
    // stubs on the unit-test classpath and throw if actually called (JSONObject/JSONArray parsing
    // is exactly what IconForgeModels/FolderStudioModels tests need to exercise for real).
    testImplementation("org.json:json:20231013")
    // Real XmlPullParser impl for JVM unit tests — android.jar's org.xmlpull classes are stubs on
    // the unit-test classpath; IconPackAppFilterParser tests need to actually pull-parse fixture
    // XML. Test-only: on device the parser comes from Resources.getXml()/android.util.Xml.
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}