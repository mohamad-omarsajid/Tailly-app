# Presentation notes (built up as we go, turned into slides in Phase 12)

Story: **Problem → How I found it → How I thought about the solution → How I built it, step by step.**
Login screens in detail; everything else short.

## 1. The problem
- I used two apps every day: Google Tasks for tasks, Tally for expenses.
- Switching between them for daily life was the friction.
- Both are built on Material Design but feel oversized and not beginner friendly. Too many taps, large UI.
- Neither tracks money between people (lending, borrowing, installments) the way I actually live.

## 2. How I identified it
- Listed what I actually do every day: log spending, log payments from clients, track who owes whom, keep a to-do list.
- Wrote requirements: income, people ledger, expenses, balance, voice entry, tasks. Free, no ads, no bank linking.
- Key insight: the size problem isn't the Material library itself, it's the default sizes and the number of steps. So we tune the theme instead of replacing the components.

## 3. Solution thinking
- One app, four tabs: Home, Money, People, Tasks.
- Offline-first. Login is a local profile with a PIN: no internet, no Google Cloud setup, nothing leaves the phone.
- No interest on debts (sood): principal only, by design.
- Voice entry with a confirm step, so speech mistakes never save silently.

## 4. Implementation log
- **Phase 0:** project set up with Kotlin, XML, Room. Built the first APK from the command line.
- **Phase 1:** design tokens (colors for light and dark, compact type scale, spacing) and the app shell: one Activity, 4 tabs as Fragments, Navigation component. Solved the "oversized" problem by tuning Material's sizes, not replacing it.
- **Phase 2 (present in detail):** the login. Full write-up in `docs/lessons/02-login-and-lock.md`. Screenshots in `screens/`.
  - **Decision:** Google sign-in needs a Google Cloud project even for a local APK. Chose a local profile + PIN instead: no setup, nothing leaves the phone.
  - **Flow:** Splash → Welcome (01) → About you (02, 03) → Create PIN (04) → Confirm (05, mismatch 06) → Home. Later opens: Lock (07).
  - **Security choices, each with a reason:**
    - PIN never stored, only a salted PBKDF2 hash.
    - 5 free tries then growing waits (08, 09), saved so restarting the app doesn't reset them.
    - Forgot PIN uses the phone's own screen lock (10, 11, 12), so no data is ever lost.
    - Locks after 1 minute away, and Home is hidden until unlocked so balances never flash.
  - **Planned ahead:** on new Android the keyboard can cover the Continue button. Handled it up front with keyboard insets, then verified on the emulator (03).
  - **Bug caught by testing:** the "Try again in 00:25" message was faded along with the disabled keypad. Fixed by disabling only the keys, plus a color state list so disabled keys visibly fade (09, 13).
- **Phase 3:** the database. 8 tables (Room/SQLite). Key choices: money in paisa, balances and "paid so far" always calculated (never stored), every debt has installments, no interest, all-or-nothing saves, the database refuses to delete people with history. 35 unit tests + 13 tests on a real database. Found that device tests uninstall the app (wiping data) and switched that off.
