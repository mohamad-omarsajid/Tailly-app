package com.umar.tailly

import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.SwipeRightWatcher
import com.umar.tailly.ui.common.ScreenPrivacy
import android.content.Intent
import android.os.Bundle
import android.view.View
import com.umar.tailly.ui.common.edgeToEdgeDark
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import com.umar.tailly.databinding.ActivityMainBinding
import com.umar.tailly.ui.common.TaillyNav
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.pressFeedback
import com.umar.tailly.ui.common.showAnimated
import com.umar.tailly.ui.voice.SmartAdd
import com.umar.tailly.notify.TaillyLaunch
import com.umar.tailly.security.AppLock
import com.umar.tailly.ui.auth.LockActivity
import com.umar.tailly.ui.auth.WelcomeActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The app's front door AND its main screen.
 *
 * On launch:
 *   no profile yet  → Welcome (first-time setup)
 *   profile exists  → main screen, with the Lock screen on top until the PIN is entered
 *
 * It also holds the "shell" (top bar + bottom tabs); each tab is a Fragment.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    /** Becomes true once we've read the saved profile. Until then the splash stays up. */
    private var profileChecked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must come before super.onCreate(): shows the splash while the app starts
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Draw behind the status and gesture bars, keeping their icons light (Tailly is dark only)
        edgeToEdgeDark()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        followAppLockForScreenshots()
        // Each screen paints its own background: the window's fill underneath was a wasted full-screen layer
        // on every frame (overdraw). Dropped once the screens are in place.
        binding.root.post { window.setBackgroundDrawable(null) }
        // Build the Add entry sheet's views once the app is idle, so the first + or Quick add opens fast
        binding.root.post { com.umar.tailly.ui.entry.EntrySheetPrewarm.schedule(this) }
        // If this phone struggles with full animations, offer (once) to make them lighter
        com.umar.tailly.ui.common.LagTip.watch(this)
        setUpTabs()

        // Keep the splash on screen until we know where to go
        splash.setKeepOnScreenCondition { !profileChecked }

        // Reading saved data takes a moment, so it runs in the background (never freeze the screen)
        lifecycleScope.launch {
            // Debug builds only, and only when launched with --ez seed_demo true: add the Figma sample data
            DemoData.seedIfRequested(app, intent)
            val profile = app.profileStore.profile.first()
            if (profile == null) {
                // First time: go to setup and close this screen so Back doesn't return here
                startActivity(Intent(this@MainActivity, WelcomeActivity::class.java))
                finish()
                return@launch
            }
            showLockIfNeeded()
            profileChecked = true
        }
    }

    /**
     * With App lock on, the app stays out of screenshots and the recent-apps preview (see ScreenPrivacy).
     * It follows the switch live, so turning the lock on or off in Settings takes effect at once.
     */
    private fun followAppLockForScreenshots() {
        lifecycleScope.launch {
            app.profileStore.lockRequired.collect { locked -> ScreenPrivacy.apply(window, secure = locked) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Coming back after more than a minute away? AppLock will say we're locked.
        if (profileChecked) {
            // Hide right away (before the async check) so balances never flash
            if (AppLock.isLocked) binding.root.visibility = View.INVISIBLE
            lifecycleScope.launch { showLockIfNeeded() }
        }
    }

    /**
     * App lock is optional: the lock screen shows only when it's turned on in Settings and a PIN exists.
     * While locked, the main screen is hidden (INVISIBLE), so balances never flash on screen
     * for a moment before the lock screen appears.
     */
    private suspend fun showLockIfNeeded() {
        if (AppLock.isLocked && !app.profileStore.lockRequired.first()) AppLock.unlock()
        if (AppLock.isLocked) {
            binding.root.visibility = View.INVISIBLE
            startActivity(Intent(this, LockActivity::class.java))
        } else {
            binding.root.visibility = View.VISIBLE
            handleLaunch()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (profileChecked && !AppLock.isLocked) handleLaunch()
    }

    override fun onStop() {
        super.onStop()
        // (Amounts are NOT hidden again here: the eye stays as the user left it until they tap it.)
        // Keep home-screen widgets and scheduled reminders in step with whatever changed
        com.umar.tailly.widget.Widgets.refresh(this)
        com.umar.tailly.notify.Reminders.rescheduleAllAsync(this)
        // Leaving the app is a good moment for today's automatic backup, if it hasn't happened yet.
        // App-wide scope: it finishes even though this screen is going away.
        val appContext = applicationContext
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycleScope.launch {
            runCatching { com.umar.tailly.data.backup.AutoBackup.runIfDue(appContext) }
        }
    }

    /** Opened from a widget or a reminder: go where it points (after the lock, never around it). */
    private fun handleLaunch() {
        val (open, id, dueDay) = TaillyLaunch.consume(intent) ?: return
        when (open) {
            TaillyLaunch.Open.HOME -> findViewById<View>(R.id.tabHome)?.performClick()
            TaillyLaunch.Open.TASKS -> findViewById<View>(R.id.tabTasks)?.performClick()
            else -> binding.root.post {
                val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment
                navHost.childFragmentManager.primaryNavigationFragment?.let { TaillyLaunch.route(it, open, id, dueDay) }
            }
        }
    }

    /**
     * Home: a swipe from left to right opens the sidebar, the same as tapping the profile photo.
     * Only on Home itself (not with a sheet open, not on Money or Tasks), and not when the swipe starts
     * on the card stack, which has its own sideways drag to open Cards.
     */
    private val sidebarSwipe by lazy {
        SwipeRightWatcher(
            minDistancePx = 96 * resources.displayMetrics.density,
            isBlocked = { x, y -> SwipeRightWatcher.isOn(findViewById(R.id.cardStack), x, y) },
            onSwipe = {
                val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as? NavHostFragment
                val onHome = navHost?.navController?.currentDestination?.id == R.id.homeFragment
                val home = navHost?.childFragmentManager?.primaryNavigationFragment
                if (onHome && home != null && !AppLock.isLocked) Routes.drawer(home)
            },
        )
    }

    /** Every touch passes through here first. The watcher only looks; the views still get the touch. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        sidebarSwipe.watch(ev)
        return super.dispatchTouchEvent(ev)
    }

    /** False until the first screen is shown: the bottom bar appears at once, then animates after. */
    private var barReady = false

    private fun setUpTabs() {
        // The NavController is the "driver" that moves between screens in nav_graph.xml
        val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment
        val navController = navHost.navController
        val nav = TaillyNav(binding.nav)

        val tabDestinations = mapOf(
            TaillyNav.Tab.HOME to R.id.homeFragment,
            TaillyNav.Tab.MONEY to R.id.moneyFragment,
            TaillyNav.Tab.TASKS to R.id.tasksFragment,
        )

        // Tapping a tab opens its screen. Going back to Home pops everything in between,
        // and each tab remembers where you were inside it (saveState / restoreState).
        nav.setOnTabClick { tab ->
            val destination = tabDestinations.getValue(tab)
            if (navController.currentDestination?.id == destination) return@setOnTabClick
            val builder = NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setRestoreState(true)
                .setPopUpTo(navController.graph.findStartDestination().id, inclusive = false, saveState = true)
            // Fade through: the old tab fades out quickly, then the new one fades in and settles (not with
            // Settings › Animations off)
            if (!com.umar.tailly.ui.common.Motion.off) builder
                .setEnterAnim(R.anim.tab_enter).setExitAnim(R.anim.tab_exit)
                .setPopEnterAnim(R.anim.tab_enter).setPopExitAnim(R.anim.tab_exit)
            val options = builder.build()
            navController.navigate(destination, null, options)
        }

        // Keep the white pill on the open tab; SmartAddBox only shows on Home (as in Figma)
        navController.addOnDestinationChangedListener { _, destination, _ ->
            // Sheets and the drawer float over the screen: keep the tab bar behind them (Figma)
            if (destination is androidx.navigation.FloatingWindow) return@addOnDestinationChangedListener
            val tab = tabDestinations.entries.firstOrNull { it.value == destination.id }?.key
            if (tab != null) nav.select(tab)
            // Slide/fade instead of popping in and out (not on the very first screen)
            // The typing box is gone from Home: voice (the round mic) and Quick add replace it
            binding.bottomBar.showAnimated(tab != null, animate = barReady)
            barReady = true
        }

        // The bottom bar sits above the phone's gesture bar; the top scrim covers the status bar
        val scrimExtra = dp(16)
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomBar) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(bottom = bars.bottom)
            binding.statusScrim.layoutParams.height = bars.top + scrimExtra
            binding.statusScrim.requestLayout()
            insets
        }
        binding.statusScrim.alpha = 0f

        // Typing never hides the field: drawing edge to edge turns off Android's own "shrink above the
        // keyboard", so the screens area does it here. With the keyboard up, every screen ends just above it
        // and its scroll view brings the field being typed in (and the next one) into view. The screens get no
        // keyboard inset of their own any more, so the few that made room themselves don't add it twice.
        val navHostView = findViewById<View>(R.id.navHost)
        ViewCompat.setOnApplyWindowInsetsListener(navHostView) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            // The screens already keep their own room for the gesture bar: only the rest of the keyboard here
            v.updatePadding(bottom = (ime - bars).coerceAtLeast(0))
            if (ime == 0) insets
            else WindowInsetsCompat.Builder(insets).setInsets(WindowInsetsCompat.Type.ime(), androidx.core.graphics.Insets.NONE).build()
        }

        binding.smartAdd.root.visibility = View.GONE
        SmartAdd.attach(binding.smartAdd) { navHost.childFragmentManager.primaryNavigationFragment }

        // App start: bring the home-screen widgets and the reminder alarms up to date, once Home is on screen and
        // the app is idle (they read the database too, and slowed Home's first load when run straight away)
        binding.root.post {
            android.os.Looper.myQueue().addIdleHandler {
                com.umar.tailly.widget.Widgets.refresh(applicationContext)
                com.umar.tailly.notify.Reminders.rescheduleAllAsync(applicationContext)
                com.umar.tailly.notify.BackupAlarm.schedule(applicationContext)
                false // once
            }
        }

        // The round mic beside the tabs: listens right where you are (Home, Money or Tasks); what it heard
        // opens its sheets on that same screen
        binding.navMic.pressFeedback()
        binding.navMic.setOnClickListener {
            val host = navHost.childFragmentManager.primaryNavigationFragment ?: return@setOnClickListener
            com.umar.tailly.ui.voice.VoicePermission.openVoice(host)
        }
    }
}
