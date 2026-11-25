# Tailly UI conventions (read before building a screen)

The Figma file is the spec: https://www.figma.com/design/Dj1K0peBiX4tkHQr630dfp/Tailly (page "Screens", 149:1541).
Target: the screen must look **identical** to its Figma frame at 402dp wide (the emulator is 411dp; same layout).

## Stack
Kotlin, XML Views + ViewBinding, Fragments + Navigation component, Room (`app.database`, repositories on `requireContext().app`),
DataStore (`app.profileStore`), coroutines/Flow, ViewModels via `viewModelFactory { initializer { ... } }`. No Compose, no DI.
Money is always `Long` paisa. Format with `MoneyFormat.amount(paisa)` ("120,334"; `MoneyFormat.HIDDEN` when amounts are hidden).
Strings: `money_plain` "PKR %1$s", `money_in` "+PKR %1$s", `money_out` "−PKR %1$s" (real minus sign). Use a non-breaking space between PKR and the number when you build it yourself.

## Tokens (never hard-code colours or sizes that have a token)
- Colours: `res/values/colors.xml` — bg_canvas, bg_surface, bg_subtle/bg_tint, bg_tint_strong, bg_brand, bg_brand_subtle, bg_highlight,
  text_primary, text_secondary, text_tertiary, text_inverse, text_brand/text_link, text_on_brand, border_default, border_strong, status_error_text, card_*.
- Text: `res/values/type.xml` — TextAppearance.Tailly.{DisplayBalance, DisplayXl, DisplayCardName, HeadingH3/H4/H5, BodyLg, BodyMd, BodySm (+ .Medium), LabelMd, ButtonMd}.
  Figma "body/md" → BodyMd, "body/sm-medium" → BodySm.Medium, "heading/h4" → HeadingH4, etc.
- Components: `res/values/styles.xml` — Tailly.SectionCard, SectionHeader, SectionTitle, CountBadge, IconButton.*, Button.Primary/Secondary/Ghost, GroupLabel, Segment, KeyDigit...
- Icons: `res/drawable/ic_<phosphor_name>.xml` (+ `_fill`), white 24dp, tint with `app:tint`. Figma "fork-knife" → `ic_fork_knife`. If an icon is missing, download it from Figma with get_design_context assets and convert the SVG to a vector drawable (see existing ones for the format).

## Fidelity rules that bit us before
1. `lineHeight` from a TextAppearance is NOT applied by AppCompat when set via `android:textAppearance` on some views — also set `app:lineHeight` on the TextView when exact height matters.
2. Always `android:includeFontPadding="false"` (the base TextAppearance sets it; custom views must too).
3. Large single-line numbers (balances) use `trimToLineHeight()` / `figmaLeadingTrim()` from `ui/common/Insets.kt` so they sit like Figma.
4. Never let "PKR 1,234" wrap — NBSP between, `maxLines=1`.
5. Screens are edge-to-edge: pad the top with the status bar inset (see TasksFragment `setOnApplyWindowInsetsListener`), call `scroll.driveStatusScrim()` on the NestedScrollView, pad the bottom for the nav bar. Non-tab screens hide the bottom bar automatically (MainActivity).
6. Dark only. No Material default purple anywhere: check ripples, switches (`MaterialSwitch` thumb/track tinted to tokens), text cursors, EditText underlines (use `@null` background + our own field drawable).
7. Snackbars: use `TaillySnackbar.show(...)` (ui/common). It draws the white pill and sits above the tab bar by itself. A snackbar with "Undo" must really undo: pass the undo to `TaillySnackbar.runUndo`, which also tells the user if the undo failed.

## Shared kit (use it, don't fork it)
- `TaillySheet` (ui/common) — base for every bottom sheet: grabber + SheetHeader + your content. `title`, `description`, `showBack{}`, `headerAction()`.
- `AmountKeypad` + `view_amount_keypad.xml` + `view_amount_display.xml` — the Add entry keypad (operators, 4 field keys, number pad, Save) and the big amount. Logic in `AmountExpression` (unit-tested).
- `Chips.make(...)` — Figma Chip. `TaskRows`, `EntryRows`, `AccountCards`, `TaskTick`, `RelativeDays`, `Icons`, `EmptyState`.
- `TaillySnackbar` (message + Undo), `CategoryBar` (name, amount and a bar), `Icons.forCategory` / `Icons.forEntry` (the ONLY place that picks an icon), `MoneyFormat`, `DateText`, `Names`.
- `Routes` (ui/common/Routes.kt) — the ONLY way to open another area's screen. Argument names match res/navigation/nav_*.xml.
- `MoneyPickers` / `TaskPickers` (ui/pickers) — fixed APIs for pickers; owners replace the placeholder dialogs with the Figma sheets.

## Where code goes
Each area of the app has its own folder and file prefix, so it is always clear where a thing belongs:
- Kotlin: `ui/<area>/...` (home, money, people, tasks, cards, entry, settings, auth, balance, voice).
- Layouts: `res/layout/<area>_*.xml`. Drawables: `res/drawable/<area>_*.xml`. Icons are `ic_<phosphor_name>.xml`.
- Strings: `res/values/strings_<area>.xml`. Shared words (Undo, Cancel) stay in `strings.xml`.
- Navigation: one `res/navigation/nav_*.xml` per flow.

**Screens never touch the database.** A Fragment, sheet, ViewModel, reminder or widget asks a repository in `data/`
(`MoneyRepository`, `PeopleRepository`, `TaskRepository`, `EntrySaver`). If the function you need is missing,
ADD it to the repository. Do not work around it inside the screen: that is how one rule ends up written three
slightly different ways, in places no unit test can reach. `ArchitectureTest` fails the build if a screen breaks this.

**Something used by two areas goes in `ui/common`.** Before you write a helper, look there first. If you copy a block
from another screen, stop and move it to `ui/common` instead.

## Building
From the project folder (PowerShell). Set `JAVA_HOME` to Android Studio's `jbr` folder if Java is not on your path.

    .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug

Device tests need an emulator. Never run them on a phone that holds real data:

    .\gradlew.bat :app:connectedDebugAndroidTest

On Windows, do not write XML files with PowerShell `Set-Content` or `Out-File`: they add a BOM that breaks XML.
