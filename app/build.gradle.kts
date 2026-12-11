plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Accounts use Firebase once its config file is here (see docs/firebase-setup.md). Without it the
// app still builds: debug builds get test accounts kept in memory, release builds hide accounts.
val firebaseConfigured = file("google-services.json").exists()
if (firebaseConfigured) apply(plugin = libs.plugins.google.services.get().pluginId)

android {
    namespace = "app.tcgcollectiontracker"
    // Compose 1.13 and Coil 3.7 require the 37.1+ minor SDK.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.tcgcollectiontracker"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "FIREBASE", "$firebaseConfigured")
    }

    androidResources {
        generateLocaleConfig = false
        // The image model is memory-mapped straight from the APK.
        noCompress += "tflite"
    }

    lint {
        // Security findings fail the build instead of being warnings.
        error += setOf(
            "TrustAllX509TrustManager", "BadHostnameVerifier", "SetJavaScriptEnabled",
            "UnsafeDynamicallyLoadedCode", "HardcodedDebugMode", "ExportedService",
            "ExportedContentProvider", "ExportedReceiver", "WorldReadableFiles",
            "WorldWriteableFiles", "InsecureBaseConfiguration", "AllowBackup",
            "PackagedPrivateKey", "UnsafeProtectedBroadcastReceiver", "UseCheckPermission",
        )
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "ACCOUNTS", "true")
        }
        release {
            buildConfigField("boolean", "ACCOUNTS", "$firebaseConfigured")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(project(":game:mtg"))
    implementation(project(":game:lorcana"))
    implementation(project(":game:pokemon"))
    implementation(project(":game:fab"))
    implementation(project(":backend:firebase"))
    // App Check: Play Integrity proves requests come from this app; debug builds use a debug token.
    implementation(platform(libs.firebase.bom))
    releaseImplementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Newer metadata reader for Hilt's processors, which run in both KSP and hiltJavaCompile.
    ksp(libs.kotlin.metadata.jvm)
    annotationProcessor(libs.kotlin.metadata.jvm)

    implementation(libs.ktor.client.okhttp)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.svg)

    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mediapipe.tasks.vision)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
