# Lesson 0: Project setup

**Goal:** an empty app that builds into an APK and opens on a phone.

## What an Android project is made of

```
Tailly/
├── settings.gradle.kts      Which modules exist + where to download libraries
├── build.gradle.kts         Plugins shared by all modules
├── gradle/libs.versions.toml  Every library version in ONE place
├── gradlew / gradlew.bat    Runs the exact Gradle version this project needs
└── app/
    ├── build.gradle.kts     App id, Android versions, libraries
    └── src/main/
        ├── AndroidManifest.xml   The app's ID card: screens, permissions, icon
        ├── java/com/umar/tailly/ Kotlin code
        └── res/                  Resources: layouts, colors, text, icons
```

## Key ideas

**1. Gradle builds the app.** It downloads libraries, compiles Kotlin, packs everything into an APK.
Run it from the project folder: `gradlew assembleDebug` produces `app/build/outputs/apk/debug/app-debug.apk`.

**2. `applicationId` is permanent.** `com.umar.tailly` is how Android and Google recognise the app.
Change it and the phone treats it as a different app, and Google sign-in stops working.

**3. `minSdk = 26`** means Android 8.0 or newer. Older phones can't install it.

**4. Activity + layout.** An Activity is a screen. Its look lives in an XML layout:

```kotlin
binding = ActivityMainBinding.inflate(layoutInflater)  // load activity_main.xml
setContentView(binding.root)                           // put it on screen
binding.versionText.text = "..."                       // talk to a view by its id
```

**5. ViewBinding** turns each layout into a class. `android:id="@+id/versionText"` in XML becomes
`binding.versionText` in Kotlin. A typo is a compile error instead of a crash.

**6. Theme attributes, not raw colors.** The layout says `?attr/colorPrimary`, not `#0F6E63`.
The theme decides the actual color, so dark mode (`values-night/`) works automatically.

**7. Money in paisa.** Already in the first database file: `openingBalancePaisa: Long`.
Decimals (`Double`) can't store 0.1 exactly, so money math drifts. Whole paisa never does.

## Try it
1. Change `tagline` in `res/values/strings.xml`, rebuild, reinstall. You changed the app without touching Kotlin.
2. Switch your phone to dark mode and reopen the app. The colors come from `values-night/themes.xml`.
