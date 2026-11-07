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

**Never show wrong numbers**
- Balance, debt and installment math lives in small functions with **unit tests**.
- Totals are always calculated from saved entries, never typed in by hand.

**Values**
- **No interest (sood).** A debt is the principal only. Repayable amount = amount lent or borrowed.

---

## 2. Features

### Login and storage (required screen)
- **Sign in with Google** (Credential Manager). Your Google account name and photo appear in the app.
- **Continue without account**: data stays on the phone only.
- Signed-in users can turn on **Google Drive backup** (hidden app folder in your Drive).
- Optional **PIN or fingerprint lock**.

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
- **Drive auto-backup** for signed-in users.

### Voice entry
- Android `SpeechRecognizer` (free, no API key) turns speech into text.
- Our own rule-based parser finds the type, person, amount, date and due date.
- The result opens a pre-filled Add screen. Nothing saves until you tap Save.
- English first, plus common Roman Urdu keywords later ("diye", "liye", "wapas").

---

## 3. Screens

```
Splash → Welcome → Login (Google / Continue without account)
       → Storage (Drive backup on/off) → Quick setup (currency, Cash + Bank opening balance) → Home

Bottom navigation (4 tabs):
  Home    balance, this month in/out, owed to me / I owe, due soon, recent
  Money   all income and expenses by month, Insights at the top
  People  list + net balance, filter; person detail with debts, installments, timeline
  Tasks   lists, tasks, completed section

"+" button: adds an entry (Money, Home, People) or a task (Tasks tab)
Mic button: voice entry
Settings (from your profile photo on Home): accounts, categories, backup, export, currency, app lock, sign out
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
| 1 | Theme + app shell (4 tabs, compact design tokens) | Themes, styles, Fragments, Navigation |
| 2 | Splash, Welcome, **Login** (Google), Storage, Setup | Credential Manager, DataStore, first-run flow |
| 3 | Database: all tables, DAOs, repository, migrations | Room, SQL, coroutines, Flow |
| 4 | Add entry, Money tab, accounts, Home | Forms, validation, RecyclerView, live totals |
| 5 | People, debts, installments, partial repayments | Relations, business logic, unit tests |
| 6 | Reminders for debts | Notifications, WorkManager, permissions |
| 7 | Tasks module + task reminders | Reusing patterns, AlarmManager |
| 8 | Insights | Grouping queries |
| 9 | Backup / restore, CSV export, Drive backup | Files, JSON, Google Drive API |
| 10 | Voice entry | SpeechRecognizer, text parsing, tests |
| 11 | Release APK | Keystore, signing, release build |
| 12 | Class presentation | Telling the story: problem → solution → build |

---

## 6. Setup you will need to do yourself (before Phase 2)

Google sign-in needs your Google account, so these steps are yours. I'll walk you through them when we get there:
1. Create a free project in Google Cloud Console.
2. Set up the OAuth consent screen (app name Tailly, your email).
3. Create an **Android** OAuth client: package `com.umar.tailly` + the SHA-1 fingerprint of the debug key (and later the release key).
4. Create a **Web** OAuth client (Credential Manager needs its ID).
5. Enable the Google Drive API.
