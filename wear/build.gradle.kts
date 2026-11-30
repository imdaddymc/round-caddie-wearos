import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "caddie.wear"
    compileSdk = 35

    defaultConfig {
        // Same id as the phone app: the Wear OS data layer only connects apps that share it.
        applicationId = "com.roundcaddie"
        // Wear OS 3 and later: every watch sold since 2021 (Pixel Watch, Galaxy Watch 4+, TicWatch, Fossil Gen 6).
        minSdk = 30
        // Google Play requires new Wear OS apps and updates to target Android 15 (API 35).
        targetSdk = 35
        // Watch version codes must be unique across form factors: target SDK, then the version.
        versionCode = 350_10_000
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            // Filled from environment variables in CI or a local keystore.properties; never committed.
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.wear.compose:compose-material:1.4.1")
    implementation("androidx.wear.compose:compose-foundation:1.4.1")
    implementation("androidx.wear.compose:compose-navigation:1.4.1")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.wear:wear:1.3.0")
    // androidx.wear pulls in an old Fragment; 1.3+ is needed for the permission request API.
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.wear:wear-ongoing:1.0.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")

    // Tile and watch-face complication.
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation("androidx.concurrent:concurrent-futures:1.2.0")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")
    // Golf workout tracking (heart rate, calories, steps).
    implementation("androidx.health:health-services-client:1.0.0")
    // Health Services brings Guava at runtime, which empties the standalone listenablefuture
    // artifact; depend on Guava directly so ListenableFuture stays on the compile classpath.
    implementation("com.google.guava:guava:33.3.1-android")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
