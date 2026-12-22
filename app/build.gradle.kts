plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.jellyfinauto.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.jellyfinauto.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            // Signed with the debug key for easy local sideloading; use a dedicated keystore before publishing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { generateLocaleConfig = true }
}

// APK named jellyfin-auto-<version>-<buildType>.apk
base.archivesName = "jellyfin-auto-" + android.defaultConfig.versionName

tasks.withType<Test>().configureEach {
    testLogging { events("passed", "failed", "skipped") }
}

dependencies {
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.webkit:webkit:1.12.1")
    testImplementation("junit:junit:4.13.2")
    // android.jar's org.json is a throwing stub on the JVM; the real one runs JSON parsers in tests.
    testImplementation("org.json:json:20240303")
}
