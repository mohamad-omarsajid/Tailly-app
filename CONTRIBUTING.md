# How we work on Tailly

One rule holds everything together: **`main` always builds and always works.** Anything on `main` should be safe to install on a real phone.

## The flow for every change

1. **Start from the latest `main`.**

   ```powershell
   git switch main
   git pull
   ```

2. **Create a short-lived branch** named after what it does.

   ```powershell
   git switch -c feature/task-search
   ```

   | Prefix | Use it for |
   |---|---|
   | `feature/` | Something new for the user |
   | `fix/` | A bug fix |
   | `refactor/` | Cleaner code, same behaviour |
   | `docs/` | Documentation only |

3. **Make the change.** Keep it to one topic. A branch that does one thing is easy to review and easy to undo.

4. **Check it before you push.**

   ```powershell
   .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
   ```

   Then run the app and try the screen you changed. Tests do not prove that a screen looks right.

5. **Push the branch and open a pull request into `main`.** GitHub runs the same build and tests automatically. Wait for the green check.

6. **Merge, then delete the branch.** The repository keeps one long-lived branch, `main`. Finished branches are removed so nobody builds on old code.

## Commit messages

Start with a short summary line that says what changed, in plain words. Add bullets below when there is more than one thing to explain.

```
Tasks: search by title

- Search box on the Tasks tab, filters as you type
- Empty state when nothing matches
```

Good summary lines from this project:

- `Phase 3: Room database, repositories, money and debt maths`
- `Refactor: DRY shared helpers, remove unused code, faster data reads`

## Before you open a pull request

- [ ] Unit tests pass and the debug build succeeds.
- [ ] New maths or parsing has a unit test.
- [ ] A changed database table has a new version, a migration, and a migration test. The new schema file in `app/schemas` is committed.
- [ ] Money is `Long` paisa everywhere. No `Double`, no stored totals.
- [ ] The screen reads and writes through a repository, never a DAO. A missing function is added to the repository.
- [ ] The screen uses design tokens and the shared kit. See [docs/UI_CONVENTIONS.md](docs/UI_CONVENTIONS.md).
- [ ] User-facing text is in a strings file, not in Kotlin or layout code.
- [ ] No leftover unused code, drawables or strings.

## Never commit

These are already in `.gitignore`. Do not force them in.

- `local.properties` (paths on your own computer)
- Signing keys: `*.jks`, `*.keystore`, `keystore.properties`. Back them up somewhere safe instead. If the release key is lost, the app can no longer be updated in place.
- Build output: `build/`, `.gradle/`, `*.apk`

## Device tests

Device tests use a real database on the device. Run them on an **emulator only**, never on a phone that holds real data.

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

The automatic GitHub check does not run device tests. If you changed the database, run them yourself before you open the pull request.
