package com.umar.tailly.ui.auth

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.umar.tailly.R
import com.umar.tailly.databinding.ActivityProfileBinding
import com.umar.tailly.security.InputRules
import com.umar.tailly.ui.common.padForSystemBarsAndKeyboard

/**
 * "About you" (step 1 of 2): name and email.
 * Nothing is saved here. Name and email travel to the Create PIN screen inside the Intent,
 * and everything is saved together once the PIN is confirmed.
 */
class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBarsAndKeyboard()

        // Hide an error as soon as the user starts fixing it
        binding.nameInput.doAfterTextChanged { binding.nameLayout.error = null }
        binding.emailInput.doAfterTextChanged { binding.emailLayout.error = null }

        // The keyboard's "Done" key on the email field works like tapping Continue
        binding.emailInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                onContinue()
                true
            } else {
                false
            }
        }
        binding.continueButton.setOnClickListener { onContinue() }
    }

    private fun onContinue() {
        val name = binding.nameInput.text.toString().trim()
        val email = binding.emailInput.text.toString().trim()

        // Check every field and show ALL problems at once, not one at a time
        val nameOk = InputRules.isValidName(name)
        val emailOk = InputRules.isValidEmail(email)
        binding.nameLayout.error = if (nameOk) null else getString(R.string.error_name_required)
        binding.emailLayout.error = if (emailOk) null else getString(R.string.error_email_invalid)

        when {
            !nameOk -> binding.nameInput.requestFocus()
            !emailOk -> binding.emailInput.requestFocus()
            else -> startActivity(CreatePinActivity.forNewProfile(this, name, email))
        }
    }
}
