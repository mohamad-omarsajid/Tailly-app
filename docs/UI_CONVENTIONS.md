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
7. Snackbars: `Snackbar.make(...)` gets the app style automatically; anchor above the nav when on a tab (`setAnchorView(requireActivity().findViewById(R.id.nav))`). Figma snackbars with "Undo" must really undo.

## Shared kit (use it, don't fork it)
- `TaillySheet` (ui/common) — base for every bottom sheet: grabber + SheetHeader + your content. `title`, `description`, `showBack{}`, `headerAction()`.
- `AmountKeypad` + `view_amount_keypad.xml` + `view_amount_display.xml` — the Add entry keypad (operators, 4 field keys, number pad, Save) and the big amount. Logic in `AmountExpression` (unit-tested).
- `Chips.make(...)` — Figma Chip. `TaskRows`, `EntryRows`, `AccountCards`, `TaskTick`, `RelativeDays`, `Icons`, `EmptyState`.
- `Routes` (ui/common/Routes.kt) — the ONLY way to open another area's screen. Argument names match res/navigation/nav_*.xml.
- `MoneyPickers` / `TaskPickers` (ui/pickers) — fixed APIs for pickers; owners replace the placeholder dialogs with the Figma sheets.

## Ownership (parallel work — stay in your lane)
Each area has a code prefix. Only create/edit files in your area:
- Kotlin: `ui/<area>/...` (and your picker file if you own one).
- Layouts: `res/layout/<area>_*.xml`. Drawables: `res/drawable/<area>_*.xml` (icons `ic_*` may be added by anyone, never edited).
- Strings: your own `res/values/strings_<area>.xml` — never edit `strings.xml`.
- Navigation: your own `res/navigation/nav_*.xml` files listed in your brief (you may add destinations inside them).
Do NOT edit: data/ (entities, DAOs, repositories, ProfileStore), MainActivity, nav_graph.xml, styles/colors/type/strings.xml, ui/common/*, other areas.
If you need something there, note it in your final report and work around it locally (e.g. a small helper in your own package).

## Building
Shared working copy: other agents edit other files at the same time. Compile with
`$env:JAVA_HOME="D:\android emolator\jbr"; .\gradlew.bat :app:compileDebugKotlin -q` from `D:\Tailly-main\Tailly-main` (PowerShell).
If errors are only in another area's files, ignore them. Never run `clean`. Never use the emulator/adb (the lead tests on device).
Never write files with PowerShell `Set-Content`/`Out-File` (adds a BOM that breaks XML) — use the Write/Edit tools.
