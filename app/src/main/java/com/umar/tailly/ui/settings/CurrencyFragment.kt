package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsCurrencyBinding
import com.umar.tailly.databinding.SettingsRadioCardBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings · Currency (300:19606). Changes the symbol only; amounts are never converted.
 * Same list as the first-launch step: no search shows the five most used plus the selected one,
 * a search matches every currency by code or name.
 */
class CurrencyFragment : Fragment(R.layout.settings_currency) {

    private var _binding: SettingsCurrencyBinding? = null
    private val binding get() = _binding!!

    private lateinit var currencies: List<Pair<String, String>>
    private var selected: String? = null
    private var query = ""
    private val cards = mutableListOf<Pair<String, SettingsRadioCardBinding>>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = SettingsCurrencyBinding.bind(view)
        settingsInsets(binding.scroll, binding.content, binding.bottom)
        binding.topBar.settings(this, getString(R.string.settings_currency))
        currencies = resources.getStringArray(R.array.auth_currencies)
            .map { it.substringBefore('|') to it.substringAfter('|') }
        selected = savedInstanceState?.getString("selected")

        binding.search.doAfterTextChanged {
            query = it?.toString().orEmpty().trim()
            render()
        }

        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            if (selected == null) selected = store.currency.first()
            render()
        }
        binding.save.setOnClickListener {
            val code = selected ?: return@setOnClickListener
            viewLifecycleOwner.lifecycleScope.launch {
                store.setCurrency(code)
                findNavController().navigateUp()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selected?.let { outState.putString("selected", it) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cards.clear()
        _binding = null
    }

    private fun render() {
        val b = _binding ?: return
        val list = b.options
        list.removeAllViews()
        cards.clear()
        val shown = if (query.isEmpty()) {
            val current = selected
            val known = currencies.filter { it.first == current }
            // A saved code missing from the list still shows, so it stays visibly selected
            val extra = if (current != null && known.isEmpty()) listOf(current to "") else known
            (currencies.take(5) + extra).distinct()
        } else {
            currencies.filter { (code, name) -> code.contains(query, true) || name.contains(query, true) }
        }
        if (shown.isEmpty()) {
            list.addView(TextView(requireContext()).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
                setTextColor(ContextCompat.getColor(context, R.color.text_tertiary))
                text = getString(R.string.auth_currency_none, query)
            })
            return
        }
        val gap = (8 * resources.displayMetrics.density).roundToInt()
        val height = (54 * resources.displayMetrics.density).roundToInt()
        shown.forEachIndexed { i, (code, name) ->
            val card = SettingsRadioCardBinding.inflate(layoutInflater, list, false)
            val label = if (name.isEmpty()) code else getString(R.string.auth_currency_row, code, name)
            card.bind(label, code == selected) { select(code) }
            list.addView(card.root, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height).apply {
                if (i > 0) topMargin = gap
            })
            cards += code to card
        }
    }

    private fun select(code: String) {
        selected = code
        cards.forEach { (c, card) -> card.root.isSelected = c == code }
    }
}
