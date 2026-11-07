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
- Offline-first, optional Google login for Drive backup.
- No interest on debts (sood): principal only, by design.
- Voice entry with a confirm step, so speech mistakes never save silently.

## 4. Implementation log
- **Phase 0:** project set up with Kotlin, XML, Room. Built the first APK from the command line.
- **Phase 1:** design tokens (colors for light and dark, compact type scale, spacing) and the app shell: one Activity, 4 tabs as Fragments, Navigation component. Solved the "oversized" problem by tuning Material's sizes, not replacing it.
