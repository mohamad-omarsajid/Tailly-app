// Top-level build file. We only DECLARE plugins here (apply false);
// each module (just :app for us) decides which ones it actually uses.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}
