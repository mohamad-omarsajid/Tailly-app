# Lesson 2: Login, PIN and lock screen

**Goal:** a login that protects real financial data, with no internet and no server.

## The decision: why a local login

| Option | Needs | Gives |
|---|---|---|
| Google sign-in | Google Cloud project, OAuth client, signing fingerprints | Real Google account, Drive auto-backup |
| **Local profile + PIN** ✅ | Nothing | Works offline, zero setup, private by design |

We chose local: it's a personal app installed from an APK, and nothing should leave the phone.
The email is just a label on the profile. Nothing checks it, because nothing is ever sent.

## The flow

```
                    ┌─ no profile ─→ Welcome → About you → Create PIN → (fingerprint?) → Home
App icon → Splash ──┤
                    └─ profile ────→ Home (hidden) + Lock screen on top → correct PIN → Home shown
```

| Screen | File | Job |
|---|---|---|
| Splash | `MainActivity` + `Theme.Tailly.Starting` | Show the logo while we read the saved profile |
| Welcome | `WelcomeActivity` | What the app does, one button |
| About you | `ProfileActivity` | Name + email, checked before continuing |
| Create PIN | `CreatePinActivity` | PIN twice; also reused for "Set a new PIN" |
| Lock | `LockActivity` | PIN or fingerprint, wrong-PIN waits, Forgot PIN |

## Concept 1: Activities and Intents

Each login screen is its own **Activity**. An **Intent** opens the next one, and can carry data:

```kotlin
// ProfileActivity → CreatePinActivity, carrying name and email
Intent(context, CreatePinActivity::class.java)
    .putExtra("name", name)
    .putExtra("email", email)
```

When setup finishes, `FLAG_ACTIVITY_CLEAR_TASK` wipes the login screens from history,
so pressing Back on Home closes the app instead of going back to "Create PIN".

## Concept 2: Never store the PIN (hashing + salt)

```
PIN "2580" + random salt ──PBKDF2 × 60,000──→ "q8Zr...=" (hash, saved)
```

- **Hash** = a one-way scramble. Same input, same output, but you can't reverse it.
- **Salt** = random bytes added first, so two people with PIN 2580 get different hashes.
- **60,000 rounds** = deliberately slow, so guessing all 10,000 PINs takes far longer.
- To check a PIN: hash what was typed, compare with the saved hash (`PinHasher.verify`).

## Concept 3: DataStore (saving small things)

`ProfileStore` saves name, email, PIN hash, salt, fingerprint on/off, wrong-try count, wait-until time.

- **DataStore** = small key-value file, private to the app. For settings.
- **Room** (Phase 3) = a real database with tables. For transactions.
- `dataStore.edit { ... }` saves **everything inside it, or nothing**. That's why the profile and PIN are saved
  in ONE edit: a crash can never leave a profile without a PIN.

## Concept 4: Coroutines (not freezing the screen)

Reading files and hashing take time. If the main thread waits, the app freezes and Android may close it.

```kotlin
lifecycleScope.launch {                       // run in the background
    app.profileStore.createProfile(name, email, pin)
    openHome()                                // continue when saving is done
}
```
`suspend` functions can pause without blocking the screen. `lifecycleScope` cancels the work if the screen closes.

## Concept 5: Brute-force protection that survives restarts

5 free wrong tries, then 30 s, 1 min, 2 min... up to 15 min. The count and the "wait until" time
are **saved**, not kept in memory. Otherwise closing and reopening the app would reset the counter,
and someone could try all 10,000 PINs.

## Concept 6: Forgot PIN without losing data

There's no server to email a reset link. Instead we ask the **phone's own screen lock**:

```kotlin
setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)  // fingerprint OR phone PIN/pattern
```
If you can unlock the phone, you're the owner, so you may set a new Tailly PIN. The money data is untouched.
If the phone has no screen lock, the app explains how to add one. It never offers to erase data.

## Concept 7: When to lock

`AppLock` uses `ProcessLifecycleOwner` to know when the *whole app* goes to the background.
- Fresh start → locked.
- Away more than 1 minute → locked. Shorter trips (reply to a message) → not locked.
- While locked, the main screen is `INVISIBLE`, so balances never flash before the lock screen appears.

## Concept 8: Keyboard and edge-to-edge

On new Android the keyboard no longer pushes the screen up by itself.
`padForSystemBarsAndKeyboard()` (in `ui/common/Insets.kt`) adds padding equal to the keyboard height,
so the Continue button sits just above the keyboard.

## Concept 9: Reuse

The 4 dots + keypad are one layout (`view_pin_entry.xml`) and one class (`PinPad.kt`),
used by both Create PIN and Lock. Fix a bug once, fixed everywhere.

## A bug we caught: disabled keys that didn't look disabled

During a wrong-PIN wait we first faded the whole PIN area, which also faded the "Try again in 00:25" message,
the one thing the user needs to read. So we disabled only the keys instead. But the keys still LOOKED normal,
because our style set one fixed text color, which overrides Material's "faded when disabled" color.

Fix: a **color state list** (`res/color/pin_key_text.xml`), a color that changes with the state:
```xml
<item android:alpha="0.38" android:color="?attr/colorOnSurface" android:state_enabled="false" />
<item android:color="?attr/colorOnSurface" />
```
Same idea as the PIN dots' selector, applied to a color.

## How we tested it
- 12 unit tests: hashing, wrong-PIN waits, email/name/PIN rules (`SecurityRulesTest.kt`).
- On the emulator: full first-time setup, wrong email, PIN mismatch, cold start → lock screen,
  5 wrong PINs → wait, force-stop → wait continues, Forgot PIN with and without a phone screen lock,
  old PIN rejected after reset, away 10 s (no lock) vs 65 s (locks).

## Try it
1. Change `TIMEOUT_MILLIS` in `AppLock.kt` to `10_000L`. Leave the app for 15 seconds. It locks.
2. Change `FREE_ATTEMPTS` to 3 in `PinAttemptPolicy.kt`, run the unit tests, and see which ones fail. Why?
