package com.umar.tailly

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupWithNavController
import com.umar.tailly.databinding.ActivityMainBinding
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
        // Called AFTER super.onCreate(): that's where AppCompat applies light/dark mode,
        // so the status bar icons pick the right color (dark icons in light mode, light in dark).
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setUpTabs()

        // Keep the splash on screen until we know where to go
        splash.setKeepOnScreenCondition { !profileChecked }

        // Reading saved data takes a moment, so it runs in the background (never freeze the screen)
        lifecycleScope.launch {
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

    override fun onResume() {
        super.onResume()
        // Coming back after more than a minute away? AppLock will say we're locked.
        if (profileChecked) showLockIfNeeded()
    }

    /**
     * While locked, the main screen is hidden (INVISIBLE), so balances never flash on screen
     * for a moment before the lock screen appears.
     */
    private fun showLockIfNeeded() {
        if (AppLock.isLocked) {
            binding.root.visibility = View.INVISIBLE
            startActivity(Intent(this, LockActivity::class.java))
        } else {
            binding.root.visibility = View.VISIBLE
        }
    }

    private fun setUpTabs() {
        // The NavController is the "driver" that moves between screens in nav_graph.xml
        val navHost = supportFragmentManager.findFragmentById(R.id.navHost) as NavHostFragment
        val navController = navHost.navController

        // Tapping a tab opens the fragment with the same id. Each tab also remembers
        // where you were inside it when you switch away and come back.
        binding.bottomNav.setupWithNavController(navController)

        // The 4 tabs are "top level": the top bar shows no back arrow on them.
        // Deeper screens (added later) get a back arrow automatically.
        val topLevelScreens = AppBarConfiguration(
            setOf(R.id.homeFragment, R.id.moneyFragment, R.id.peopleFragment, R.id.tasksFragment)
        )
        binding.toolbar.setupWithNavController(navController, topLevelScreens)
    }
}
