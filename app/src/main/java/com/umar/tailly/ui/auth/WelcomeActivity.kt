package com.umar.tailly.ui.auth

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.umar.tailly.databinding.ActivityWelcomeBinding
import com.umar.tailly.ui.common.padForSystemBarsAndKeyboard

/** First screen on a fresh install. Explains the app, then "Get started" opens About you. */
class WelcomeActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val binding = ActivityWelcomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBarsAndKeyboard()

        // An Intent is a message to Android: "open this screen".
        binding.getStartedButton.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
    }
}
