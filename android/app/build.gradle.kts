plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.blockcomet.shell"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.blockcomet.shell"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // The engine is the code of the repository root, compiled as it is: no copy.
    sourceSets["main"].java.srcDir("../../src/main/kotlin")
}

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
}
