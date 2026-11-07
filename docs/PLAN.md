# Tailly: Project Plan

One simple, free, ad-free Android app for **money, people (debts) and tasks**, so I stop switching between a task app and an expense app.

Built with **Kotlin + XML layouts**. Offline-first: everything works without internet.

---

## 1. Ground rules (because I use this app in real life)

**Keep the code simple**
- One idea per file. Plain Kotlin, no clever tricks.
- No dependency injection framework. One `AppContainer` class creates everything.
- Every phase ends with a working app plus a short lesson note.

**Never lose data**
- Money is stored as whole **paisa** (`Long`), never `Double`. Rs 150.50 = `15050`.
- Database updates use proper migrations. We **never** use `fallbackToDestructiveMigration` (it wipes your data on update).
- Deleting asks for confirmation or offers Undo.
- Restoring a backup first saves a backup of the current data.
- Every release APK is signed with the **same keystore**. Lose it and you can't update the app in place.
- Device tests (`connectedDebugAndroidTest`) run on the **emulator only**, never on the phone with real data.

**Never show wrong numbers**
- Balance, debt and installment math lives in small functions with **unit tests**.
- Totals are always calculated from saved entries, never typed in by hand.

**Values**
- **No interest (sood).** A debt is the principal only. Repayable amount = amount lent or borrowed.

---

## 2. Features

### Login (required screen): local profile + PIN
Decided 7 Nov 2026: **no Google Cloud, no internet login.** Everything stays on the phone.
- First launch: Welcome → **About you** (name, email) → **Create a 4-digit PIN** (enter + confirm) → optional fingerprint.
- Later launches: **Lock screen** with "Welcome back, <name>", PIN keypad, fingerprint button.
- Locks again after the app has been in the background for more than 1 minute.
- **Wrong PIN protection:** 5 free tries, then a wait (30 s, doubling up to 15 min). Survives closing the app.
- **Forgot PIN:** confirm it's you with the phone's own screen lock, then set a new PIN. No data is lost.
  If the phone has no screen lock, the app explains how to add one. It never offers to erase your data.
- The PIN is never stored. Only a salted hash (PBKDF2) is saved.
- The email is a label on your profile. It is not verified and nothing is sent anywhere.
- Backups go to Google Drive manually, by picking Drive in the file picker (Phase 9).

### Money
| Entry | Balance | Person's balance |
|---|---|---|
| Income | up | none |
| Expense | down | none |
| I lent | down | they owe you more |
| I borrowed | up | you owe them more |
| I got back | up | they owe you less |
| I paid back | down | you owe them less |

- Income: amount, date, source type (Salary, Freelance, Teaching, Other), payer (optional person), Cash or Bank, note.
- Expense: name, category, amount, date, Cash or Bank.
- "Money I receive from someone" = **Got back** (repayment). Payment for work = **Income** with that person as payer.

### People and debts
- A person profile with a full timeline.
- A debt is either a **one-time** payback (one due date) or **installments** (count + weekly or monthly, starting date).
  - Installment amount = principal ÷ count. The last installment absorbs any leftover paisa so the total is exact.
- **Partial repayments**: a payment is applied to the oldest unpaid installment first.
- Outstanding = principal − repayments. Overdue = due date passed and something is still unpaid.
- **Reminders** per debt: None, On the due date, 1 day before, 1 week before, Monthly (for long-term debts).

### Tasks (Google Tasks, but compact)
- Lists (e.g. Personal, University, Work).
- Task: title, notes, due date, optional time, star, subtasks (one level).
- Reminders: same options as debts, plus "At a set time".
- Completed tasks go into a collapsed "Completed" section and can be restored.

### Insights
- Month picker. Income total, by source type, by person. Expense total, by category. Simple bar lists.

### Backup and export
- **Backup / Restore**: one JSON file holding everything. Save it anywhere, including Google Drive via the file picker.
- **Export CSV**: for opening in Excel or Sheets.

### Voice entry
- Android `SpeechRecognizer` (free, no API key) turns speech into text.
- Our own rule-based parser finds the type, person, amount, date and due date.
- The result opens a pre-filled Add screen. Nothing saves until you tap Save.
- English first, plus common Roman Urdu keywords later ("diye", "liye", "wapas").

---

## 3. Screens

```
First launch:  Splash → Welcome → About you (name, email) → Create PIN → Fingerprint? → Home
Later:         Splash → Lock screen (PIN / fingerprint, Forgot PIN) → Home
First money entry (Phase 4): quick setup of Cash + Bank opening balances

Bottom navigation (4 tabs):
  Home    balance, this month in/out, owed to me / I owe, due soon, recent
  Money   all income and expenses by month, Insights at the top
  People  list + net balance, filter; person detail with debts, installments, timeline
  Tasks   lists, tasks, completed section

"+" button: adds an entry (Money, Home, People) or a task (Tasks tab)
Mic button: voice entry
Settings (profile icon on Home): accounts, categories, backup, export, currency, change PIN, fingerprint on/off
```

---

## 4. Architecture

```
XML layout + Fragment   what you see and tap
        ↓
ViewModel               holds screen data, survives rotation
        ↓
Repository              one place that reads and writes data
        ↓
Room (SQLite)           tables on the phone
```

Tables: `accounts`, `categories`, `people`, `transactions`, `debts`, `installments`, `task_lists`, `tasks`.

---

## 5. Phases

| # | Phase | You learn |
|---|---|---|
| 0 | Project setup, builds from command line ✅ | Project structure, Gradle, Activity, XML, APK |
| 1 | Theme + app shell (4 tabs, compact design tokens) ✅ | Themes, styles, Fragments, Navigation |
| 2 | Splash, Welcome, About you, Create PIN, Lock screen, Forgot PIN ✅ | Activities + Intents, DataStore, hashing, BiometricPrompt, unit tests |
| 3 | Database: all tables, DAOs, repositories, money + debt maths ✅ | Room, SQL, coroutines, Flow |
| 4 | Accounts quick setup, Add entry, Money tab, Home | Forms, validation, RecyclerView, live totals |
| 5 | People, debts, installments, partial repayments | Relations, business logic, unit tests |
| 6 | Reminders for debts | Notifications, WorkManager, permissions |
| 7 | Tasks module + task reminders | Reusing patterns, AlarmManager |
| 8 | Insights | Grouping queries |
| 9 | Backup / restore (save to Drive via file picker), CSV export | Files, JSON, Storage Access Framework |
| 10 | Voice entry | SpeechRecognizer, text parsing, tests |
| 11 | Release APK | Keystore, signing, release build |
| 12 | Class presentation | Telling the story: problem → solution → build |

---

## 6. Decisions log

| Date | Decision | Why |
|---|---|---|
| 7 Nov 2026 | Tasks are in scope | The problem is switching between two apps |
| 7 Nov 2026 | No interest fields on debts | Sood is haram; principal only |
| 7 Nov 2026 | Local profile + PIN login, no Google Cloud | Local APK, zero setup; Drive backup stays possible through the file picker |
| 7 Nov 2026 | Opening balances set up in Phase 4, not Phase 2 | They need the accounts table from Phase 3 |
| 7 Nov 2026 | Added Transfer (e.g. Bank → Cash) | ATM withdrawals would otherwise make Cash/Bank balances wrong |
| 7 Nov 2026 | Every debt has ≥1 installment; paid amounts calculated, never stored | One rule for one-time and installment debts; numbers can't drift |
