package com.umar.tailly

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupWithNavController
import com.umar.tailly.databinding.ActivityMainBinding

/**
 * The one Activity in the app. It holds the "shell" (top bar + bottom tabs),
 * and each tab's content is a Fragment swapped in by the Navigation library.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the status bar and gesture bar (required look on new Android versions).
        // The layout adds padding so nothing important hides behind them.
        // Called AFTER super.onCreate(): that's where AppCompat applies light/dark mode,
        // so the status bar icons pick the right color (dark icons in light mode, light in dark).
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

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
