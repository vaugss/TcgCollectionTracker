// Firebase behind the domain's account interfaces. Only this module knows about Firebase: another
// backend would be a sibling module implementing the same interfaces.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.tcgcollectiontracker.backend.firebase"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:domain"))
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.kotlinx.coroutines.play.services)
}
