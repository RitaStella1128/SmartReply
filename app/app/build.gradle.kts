plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "app.rei.smartreply"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.rei.smartreply"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        versionName = "1.7-style"
    }
    signingConfigs {
        // Pinned debug key (cert SHA-256 9fd72301...) so update-installs survive VM/debug.keystore regeneration.
        create("pinned") {
            storeFile = rootProject.file("../tools/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("pinned") }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // litertlm 0.18.0 is compiled with Kotlin 2.4 (metadata 2.4.0); Kotlin 1.9.24 (fixed) needs this to read it.
        freeCompilerArgs += listOf("-Xskip-metadata-version-check")
    }
    packaging {
        // LiteRT-LM ships native .so files; keep them uncompressed/extractable as the AAR expects.
        jniLibs { useLegacyPackaging = true }
    }
}
dependencies {
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
}
