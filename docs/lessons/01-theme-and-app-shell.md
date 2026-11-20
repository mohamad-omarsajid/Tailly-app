# Lesson 1: Theme and app shell

**Goal:** a compact look, and 4 tabs (Home, Money, People, Tasks) you can switch between.

## Part A: Design tokens (why the app looks consistent)

A **token** is a named design decision. Screens use the name, never the raw value.

| Token file | Holds | Example |
|---|---|---|
| `values/colors.xml` | Light-mode colors | `money_out = #C0352B` |
| `values-night/colors.xml` | Same names, dark-mode colors | `money_out = #FF8A80` |
| `values/type.xml` | Text sizes | Title 20sp instead of Material's 22sp |
| `values/dimens.xml` | Spacing | `space_lg = 16dp` |
| `values/styles.xml` | Component tweaks | Toolbar 56dp tall |
| `values/themes.xml` | Connects tokens to Material roles | `colorPrimary = @color/primary` |

**The chain:** layout → theme role → token → actual value

```xml
android:textColor="?attr/colorOnSurfaceVariant"   <!-- layout asks the THEME -->
<item name="colorOnSurfaceVariant">@color/on_surface_variant</item>  <!-- theme points to a TOKEN -->
<color name="on_surface_variant">#3F4946</color>  <!-- token holds the value -->
```

`?attr/` means "ask the current theme". That's why dark mode works without touching a single layout.

**Why we set every color role:** Material 3's default palette is purple. Any role we forget
shows up purple somewhere, often in a snackbar or dialog you only see later.

**Why the app feels less "extra large":** Material isn't the problem, its default sizes are.
We kept the components and changed four numbers: title text, body text, toolbar height and bottom bar padding.
Tap areas stay at 48dp minimum, so smaller never means harder to tap.

## Part B: One Activity, many Fragments

```
MainActivity (the shell: top bar + bottom tabs, always on screen)
   └── NavHostFragment (the empty frame in the middle)
         └── HomeFragment / MoneyFragment / PeopleFragment / TasksFragment (swapped in)
```

- **Activity** = the window. We have only one.
- **Fragment** = a piece of screen that lives inside the Activity. Each tab is one.
- **Navigation graph** (`res/navigation/nav_graph.xml`) = a map of all screens.
- **NavController** = the driver that moves between screens on that map.

### The 3 lines that make tabs work

```kotlin
val navController = navHost.navController
binding.bottomNav.setupWithNavController(navController)
binding.toolbar.setupWithNavController(navController, topLevelScreens)
```

The rule that connects them: **the menu item id must equal the fragment id.**
`@+id/peopleFragment` in `menu/bottom_nav.xml` opens `@+id/peopleFragment` in `nav_graph.xml`.
Get it wrong and tapping the tab does nothing. No crash, no error, just silence.

## Part C: Reuse with `<include>` and an extension function

All 4 tabs show the same empty-state block, so it's written once in `view_empty_state.xml`:

```xml
<include android:id="@+id/emptyState" layout="@layout/view_empty_state" ... />
```

And filled in with one helper (`ui/common/EmptyState.kt`):

```kotlin
binding.emptyState.show(R.drawable.ic_people, R.string.people_empty_title, R.string.people_empty_message)
```

A Kotlin **extension function** adds a new function to a class you didn't write.

## Part D: Edge-to-edge

New Android versions draw apps behind the status bar and gesture bar.
`enableEdgeToEdge()` turns it on. Two things stop content from hiding behind the bars:
- `android:fitsSystemWindows="true"` on the top AppBarLayout adds status bar padding.
- BottomNavigationView adds gesture-bar padding by itself.

### A real bug we found while testing (order matters)

First version:
```kotlin
enableEdgeToEdge()                 // reads light/dark mode...
super.onCreate(savedInstanceState) // ...but AppCompat applies light/dark mode HERE
```
Opening the app in dark mode looked fine. But switching the phone to dark mode **while the app was open**
left dark status bar icons on a dark background: the clock and battery disappeared.
`enableEdgeToEdge()` was reading the old mode because it ran before `super.onCreate()`.
Fix: call it after `super.onCreate()`. Lesson: test the paths users actually take, not just a fresh launch.

## Try it
1. Change `primary` in `values/colors.xml` to `#6A1B9A`, rebuild. Every teal thing turns purple.
2. Change a menu item id to something wrong, tap that tab and notice nothing happens. Change it back.
