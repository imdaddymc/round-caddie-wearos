import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "caddie.mobile"
    compileSdk = 36

    defaultConfig {
        // Same id as the watch app: the Wear OS data layer only connects apps that share it.
        applicationId = "com.roundcaddie"
        minSdk = 28
        // Google Play requires new phone apps and updates to target Android 16 (API 36).
        targetSdk = 36
        // Unique across form factors: target SDK, then the version.
        versionCode = 360_10_000
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            val props = Properties()
            val f = rootProject.file("keystore.properties")
            if (f.exists()) f.inputStream().use { props.load(it) }
            fun v(k: String, env: String) = props.getProperty(k) ?: System.getenv(env)
            v("storeFile", "RC_KEYSTORE")?.let { storeFile = rootProject.file(it) }
            storePassword = v("storePassword", "RC_KEYSTORE_PASSWORD")
            keyAlias = v("keyAlias", "RC_KEY_ALIAS")
            keyPassword = v("keyPassword", "RC_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "../wear/proguard-rules.pro")
            val rel = signingConfigs.getByName("release")
            if (rel.storeFile?.exists() == true) signingConfig = rel
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Health Connect pulls in an old Fragment; registerForActivityResult needs 1.3+.
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("androidx.health.connect:connect-client:1.1.0-alpha10")
}
