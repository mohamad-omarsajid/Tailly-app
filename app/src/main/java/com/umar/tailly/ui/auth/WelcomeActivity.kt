package com.umar.tailly.ui.auth

import android.content.Intent
import android.graphics.Paint
import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.umar.tailly.R
import com.umar.tailly.databinding.ActivityWelcomeBinding
import com.umar.tailly.databinding.ViewAccountCardBinding
import com.umar.tailly.ui.common.edgeToEdgeDark
import kotlin.math.roundToInt

/**
 * First launch · Welcome (Figma 201:6525). "Get started" opens the 3-step setup,
 * "Restore from a backup" opens the system file picker and then the Restore screen.
 */
class WelcomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWelcomeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        edgeToEdgeDark()
        binding = ActivityWelcomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.content.applyAuthInsets(gapAboveBottomDp = 12, glow = binding.glow)

        addHeroCards()

        binding.getStartedButton.setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        binding.restoreLink.paintFlags = binding.restoreLink.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        binding.restoreLink.setOnClickListener { startActivity(RestoreActivity.pickAndRestore(this)) }
    }

    /**
     * Hero: two AccountCards (350 x 181) shown at 0.86 scale, tilted −10° (back, orange)
     * and +6° (front, purple). Positions are the Figma card centres inside the 380dp hero.
     */
    private fun addHeroCards() {
        addCard(
            art = R.drawable.card_art_orange, name = R.string.auth_hero_back_name,
            balance = R.string.auth_hero_back_balance, number = R.string.auth_hero_back_number,
            checked = R.string.auth_hero_back_checked, centreX = 177.73f, centreY = 200.51f, rotation = -10f,
        )
        addCard(
            art = R.drawable.card_art_purple, name = R.string.auth_hero_front_name,
            balance = R.string.auth_hero_front_balance, number = R.string.auth_hero_front_number,
            checked = R.string.auth_hero_front_checked, centreX = 171.54f, centreY = 213.14f, rotation = 6f,
        )
    }

    private fun addCard(
        @DrawableRes art: Int,
        @StringRes name: Int,
        @StringRes balance: Int,
        @StringRes number: Int,
        @StringRes checked: Int,
        centreX: Float,
        centreY: Float,
        rotation: Float,
    ) {
        val density = resources.displayMetrics.density
        val card = ViewAccountCardBinding.inflate(layoutInflater, binding.hero, false)
        card.cardArt.setImageResource(art)
        card.cardName.setText(name)
        card.cardBalance.setText(balance)
        card.cardNumber.setText(number)
        card.cardChecked.setText(checked)
        val params = FrameLayout.LayoutParams(card.root.layoutParams).apply {
            // The card is 350 x 181; scaling and rotating around its centre keeps the centre in place
            leftMargin = ((centreX - 175f) * density).roundToInt()
            topMargin = ((centreY - 90.5f) * density).roundToInt()
        }
        card.root.scaleX = 0.86f
        card.root.scaleY = 0.86f
        card.root.rotation = rotation
        binding.hero.addView(card.root, params)
    }
}
