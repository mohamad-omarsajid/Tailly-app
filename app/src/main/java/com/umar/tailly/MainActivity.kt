package com.umar.tailly

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.umar.tailly.databinding.ActivityMainBinding

/**
 * An Activity is one full screen of the app.
 * onCreate() runs once when the screen is created: we "inflate" (load) the XML layout
 * and put it on screen.
 */
class MainActivity : AppCompatActivity() {

    // ActivityMainBinding is generated from res/layout/activity_main.xml by ViewBinding
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Ask Android which version of this app is installed (comes from versionName in build.gradle.kts)
        val versionName = packageManager.getPackageInfo(packageName, 0).versionName
        binding.versionText.text = getString(R.string.phase0_version, versionName)
    }
}
