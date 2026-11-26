# Tailly

One calm, free, ad-free Android app for **money and tasks**, so you stop switching between an expense app and a task app.

- **Money without the snooping.** No bank login, no SMS reading, no unnecessary permissions. You type or say what you spent.
- **Tasks in the same app**, connected to money.

Everything is stored on the phone. The app works fully offline and sends nothing anywhere.
The one exception is voice entry: when the phone has internet, the phone's own speech service may use it to understand you better. Without internet, voice uses offline speech.

## Why this project exists

Tailly started as a university Android assignment and is built to be used every day with real money. It has three jobs:

1. **A real app.** It has to be reliable enough to trust with your own accounts.
2. **A teaching example.** The code is kept plain so a beginner can read any file and follow it.
3. **A case study.** The design was done in Figma first, and every screen is built to match its Figma frame.

## What it does

- **Money**: log income, expenses and transfers across your own named accounts (cash, bank, wallets). Balances are always calculated from the saved entries.
- **People**: track what you lent and borrowed, with one-time or installment paybacks. No interest, principal only.
- **Tasks**: lists, due dates, reminders and repeating tasks.
- **Money tasks**: a task can carry an amount. A repeating one is a bill or salary, and ticking it offers to log the money.
- **Balance check**: compare the app's balance with your real one and fix the difference with an adjustment entry.
- **Insights**: monthly totals by category, source and person.
- **Voice entry**: say an entry, review the pre-filled form, then save.
- **Hide amounts**: one switch hides every number on screen.
- **Home screen widgets** and reminders.
- **Safety**: optional app lock (PIN and fingerprint), backup and restore to a JSON file, CSV export.

## Tech stack

| Part | Choice |
|---|---|
| Language | Kotlin |
| Screens | XML layouts with ViewBinding, Fragments, Navigation component |
| Data | Room (SQLite) with real migrations, DataStore for the profile |
| Async | Coroutines and Flow |
| Pattern | Fragment, ViewModel, Repository, Room. No Compose, no dependency injection framework |
| Build | Gradle 9.6 (wrapper included), Android Gradle Plugin 9.4, min SDK 26, target SDK 37 |

The stack is kept plain on purpose. The project is also a teaching example, so a beginner should be able to read any file and follow it.

## Run it

You need [Android Studio](https://developer.android.com/studio). It brings its own JDK and the Android SDK.

1. Clone the repository.
2. Open the folder in Android Studio and wait for the Gradle sync to finish.
3. Pick an emulator or a phone and press Run.

From a terminal (set `JAVA_HOME` to Android Studio's `jbr` folder if Java is not on your path):

```powershell
.\gradlew.bat :app:assembleDebug
```

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

On macOS and Linux use `./gradlew` instead of `.\gradlew.bat`.

## Tests

| Kind | Where | Runs on | Command |
|---|---|---|---|
| Unit tests | `app/src/test` | Your computer, fast | `:app:testDebugUnitTest` |
| Device tests | `app/src/androidTest` | Emulator | `:app:connectedDebugAndroidTest` |

Unit tests cover the logic that must never be wrong: money and debt maths, the amount keypad, the voice parser, reminders, backup files and the lock rules.

Device tests cover the real database, including upgrades from older versions.

> **Run device tests on an emulator only.** Never run them on a phone that holds real data.

## Project layout

```
app/src/main/java/com/umar/tailly/
  data/        Room tables, DAOs and repositories (money, people, tasks, profile, backup)
  ui/<area>/   One folder per area: home, money, people, tasks, cards, entry, settings, auth, voice
  ui/common/   Shared building blocks every area reuses (sheets, rows, keypad, formatting, routes)
  notify/      Reminders and notifications
  security/    PIN hashing and lock rules
  widget/      Home screen widget
app/src/main/res/   Layouts, drawables, and the design tokens (colors, type, styles)
app/schemas/        A saved copy of every database version, used to test upgrades
docs/               Plan, UI conventions, lesson notes, presentation material
```

How data flows through a screen:

```
XML layout + Fragment   what you see and tap
        |
ViewModel               holds screen data, survives rotation
        |
Repository              the one place that reads and writes data
        |
Room (SQLite)           tables on the phone
```

## Rules the code follows

These are the reasons the app can be trusted with real money. Keep them when you add code.

1. **Money is whole paisa in a `Long`, never a `Double`.** Rs 150.50 is stored as `15050`.
2. **Totals are calculated, never stored.** A balance is always the sum of its entries.
3. **Database changes need a migration and a migration test.** Never use `fallbackToDestructiveMigration`. It deletes user data on update.
4. **Use the design tokens.** No hard-coded colors or sizes where a token exists.
5. **Reuse the shared kit in `ui/common`.** Do not copy a component into your own area.
6. **Screens never touch the database.** They ask a repository in `data/`. A test (`ArchitectureTest`) fails the build if one does.
7. **Maths lives in small functions with unit tests.** Money sums use `Long` paisa or `BigDecimal`, never `Double`.

## Where to read next

- [CONTRIBUTING.md](CONTRIBUTING.md): how to make a change, from branch to merge.
- [docs/UI_CONVENTIONS.md](docs/UI_CONVENTIONS.md): tokens, shared components and the rules for building a screen.
- [docs/PLAN.md](docs/PLAN.md): the first plan and its decisions log. The app has moved on since it was written, so treat the code and the Figma file as the current truth.
- [docs/lessons](docs/lessons): a short lesson note for each early phase, written for beginners.
