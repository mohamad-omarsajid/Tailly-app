# Lesson 3: The database

**Goal:** a safe place on the phone for every rupee, person and task, with rules that stop bad data
and numbers you can trust.

Nothing new appears on screen in this phase. Everything after this builds on it.

## The layers

```
Screen (Phase 4+)
   ↓ asks
Repository          MoneyRepository, PeopleRepository, TaskRepository
   ↓ checks rules (EntryRules), does the maths (MoneyMath, DebtMath)
DAO                 the SQL questions we're allowed to ask (Daos.kt)
   ↓
Room → SQLite       the actual file on the phone: tailly.db
```

Screens never touch DAOs directly. If storage changes one day, only the repository changes.

## The 8 tables

| Table | One row is... | Key columns |
|---|---|---|
| `accounts` | Cash or Bank | opening balance |
| `categories` | Food, Salary... | kind: income or expense |
| `entries` | **one money movement** | type, amount, date, account, (category / person / debt) |
| `people` | Ahmed, a client... | name, phone |
| `debts` | money lent or borrowed | person, direction, principal |
| `installments` | one scheduled part of a debt | number, due date, amount |
| `task_lists` | "My tasks" | name |
| `tasks` | one to-do | title, due date, done?, parent (subtasks) |

The starter rows (Cash, Bank, 12 categories, "My tasks") are added the first time the database is created
(`StarterData` in `AppDatabase.kt`).

## Design decisions (and why)

**1. Money as whole paisa (`Long`).** `0.1 + 0.2` is `0.30000000000000004` as a Double. Paisa never drift.

**2. One `entries` table for every movement.** The `type` decides the direction:

| Type | Balance |
|---|---|
| INCOME, BORROWED, GOT_BACK | + |
| EXPENSE, LENT, PAID_BACK | − |
| TRANSFER | − from one account, + to the other |

**3. Balances are calculated, never stored.** A stored balance can drift out of sync with the entries.
A calculated one can't: `balance = opening + sum of every entry's effect` (`MoneyMath.balanceOf`).

**4. Every debt has installments.** "Ahmed returns Rs 3,000 on 20 Nov" = a debt with **1** installment.
"Rs 9,000 over 3 months" = 3 installments. One rule handles both.

**5. "Paid so far" is calculated too.** Repayments fill installments **oldest first**:
3 × Rs 1,000 and Rs 1,500 repaid → #1 paid, #2 half paid, #3 nothing yet (`DebtMath.statuses`).

**6. No interest.** The amount to repay is always exactly the amount lent or borrowed.

**7. Splitting is exact.** Rs 10,000 in 3 → 3,333 + 3,333 + **3,334**. The last installment takes the leftover.

**8. Transfers.** Not in the original requirements, but real life has ATM withdrawals.
Without them, Cash and Bank balances would be wrong.

## Safety nets

| Risk | Protection |
|---|---|
| A crash halfway through saving a loan | `db.withTransaction { }`: debt + installments + entry are saved together or not at all |
| Deleting a person who still has money history | Foreign key `RESTRICT`: the database itself refuses |
| Repaying more than is owed | `OverpaymentException` |
| Amount of 0, or a typo like Rs 1,00,00,00,000 | `EntryRules.check` refuses before saving |
| An app update wiping data | No `fallbackToDestructiveMigration`. Each version's design is saved in `app/schemas/` |
| Device tests deleting the app | `leaveApksInstalledAfterRun=true`, and **only run device tests on the emulator** |

## Key code

**An entity (table):**
```kotlin
@Entity(tableName = "people")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)
```

**A DAO query that updates the screen by itself:**
```kotlin
@Query("SELECT * FROM people WHERE isArchived = 0 ORDER BY name")
fun observeActive(): Flow<List<Person>>   // a new list every time the table changes
```

**A TypeConverter (SQLite has no date type):**
```kotlin
@TypeConverter fun dateToNumber(date: LocalDate?): Long? = date?.toEpochDay()
```

**All-or-nothing save:**
```kotlin
db.withTransaction {
    val debtId = debts.insertDebt(debt)
    debts.insertInstallments(plan)
    entries.insert(lentEntry)
}
```

## Two kinds of tests

| | Unit tests (`src/test`) | Device tests (`src/androidTest`) |
|---|---|---|
| Runs on | Your computer | Emulator |
| Speed | Under 2 seconds | About a minute (installs first) |
| Checks | Maths and rules | Real SQLite: saving, foreign keys, transactions |
| Command | `gradlew testDebugUnitTest` | `gradlew connectedDebugAndroidTest` |
| Count now | 35 | 13 |

## Try it
1. In `DebtMathTest`, change the expected split to `3_334_00, 3_333_00, 3_333_00` (leftover first). Run the tests. Which fails, and why did we choose "last takes the leftover"?
2. Remove `db.withTransaction` from `createDebt` and run `failedSaveLeavesNothingHalfDone`. What gets left behind?
