// app/build.gradle.kts
// Settings for the app module: its id, which Android versions it supports,
// and which libraries it uses.

plugins {
    alias(libs.plugins.android.application) // Builds an installable Android app (AGP 9 includes Kotlin support)
    alias(libs.plugins.ksp)                 // Code generator that Room uses to write database code for us
}

android {
    namespace = "com.umar.tailly"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // The app's permanent identity on a phone and on Google. Never change it after release:
        // Google sign-in is registered against this exact id.
        applicationId = "com.umar.tailly"
        minSdk = 26          // Android 8.0 and newer (about 97% of phones)
        targetSdk = 37
        versionCode = 1      // Whole number, goes up with every release you install
        versionName = "0.1"  // What people see in Settings > Apps

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        // ViewBinding generates a class for every XML layout, so we can write
        // binding.balanceText instead of findViewById(R.id.balanceText)
        viewBinding = true
    }
}

dependencies {
    // Android basics
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)

    // MVVM: ViewModel + lifecycle-aware coroutines
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.process) // tells us when the whole app goes to the background

    // Login (Phase 2)
    implementation(libs.androidx.core.splashscreen)    // splash screen on all Android versions
    implementation(libs.androidx.datastore.preferences) // saves the profile and PIN hash
    implementation(libs.androidx.biometric)            // fingerprint + phone screen lock prompts

    // Moving between screens
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // Room: our on-phone database (SQLite underneath)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
}
