// app/build.gradle.kts
// Settings for the app module: its id, which Android versions it supports,
// and which libraries it uses.

import java.util.Properties

plugins {
    alias(libs.plugins.android.application) // Builds an installable Android app (AGP 9 includes Kotlin support)
    alias(libs.plugins.ksp)                 // Code generator that Room uses to write database code for us
    alias(libs.plugins.room)                // Saves a copy of the database design (schema) for safe upgrades
}

// Every version of the database design is saved as JSON in app/schemas/ and committed to git.
// When we change a table later, Room compares versions so we can write a migration that KEEPS user data.
room {
    schemaDirectory("$projectDir/schemas")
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
        versionCode = 3      // Whole number, goes up with every release you install
        versionName = "1.0"  // What people see in Settings > Apps

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing: the real key when keystore.properties exists (never in git), otherwise this computer's
    // debug key, so a release build can still be installed on test phones. Play uploads need the real key.
    val keystoreProps = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreProps.exists()) {
            create("release") {
                val p = Properties().apply { keystoreProps.inputStream().use { load(it) } }
                storeFile = rootProject.file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 over everything, Tailly's own code included: unused code removed, small functions inlined,
            // classes merged. Libraries ship their own keep rules (Room, kotlinx.serialization, Navigation);
            // app/proguard-rules.pro holds Tailly's.
            optimization {
                enable = true
                // No packageScope: R8 must see ALL code at once. With only some packages in scope it moved a class
                // away from a package-private Kotlin class it extends, and the app crashed on start (IllegalAccessError)
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
    implementation(libs.androidx.profileinstaller)     // installs baseline-prof.txt: the app's code is pre-compiled, fast from the first launch
    implementation(libs.androidx.datastore.preferences) // saves the profile and PIN hash
    implementation(libs.androidx.biometric)            // fingerprint + phone screen lock prompts

    // Moving between screens
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // Room: our on-phone database (SQLite underneath)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Tests that run on the computer (fast, no phone)
    testImplementation(libs.junit)
    // Real org.json for JVM unit tests (Android ships its own on devices)
    testImplementation("org.json:json:20240303")

    // Tests that run on a phone/emulator (real database)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.room.testing) // MigrationTestHelper: opens old database versions
    // room-testing reads schema JSON with kotlinx-serialization 1.8; the app otherwise resolves 1.7.3, so align both
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1")
}
