package com.umar.tailly.ui.auth

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.chip.ChipGroup
import com.umar.tailly.MainActivity
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.ActivityProfileBinding
import com.umar.tailly.databinding.AuthCurrencyRowBinding
import com.umar.tailly.databinding.AuthStepHeaderBinding
import com.umar.tailly.databinding.ItemEntryRowBinding
import com.umar.tailly.security.AppLock
import com.umar.tailly.security.InputRules
import com.umar.tailly.ui.common.Chips
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.edgeToEdgeDark
import kotlinx.coroutines.launch

/**
 * First launch setup, three steps (Figma "1 · First launch and lock"):
 *   1 Your name (194:6101, empty 253:11290) · 2 Currency (194:6129, search 363:22246) ·
 *   3 Your accounts (194:6181) with the Add account sheet (194:6310).
 * Back goes to the previous step. Everything is saved together on "Start using Tailly".
 * App lock is not part of first launch any more: it's set up later in Settings.
 */
class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding
    private val vm: SetupViewModel by viewModels()
    private lateinit var currencies: List<Pair<String, String>>
    private val afterRestore get() = intent.getBooleanExtra(EXTRA_AFTER_RESTORE, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        edgeToEdgeDark()
        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.stepName.root.applyAuthInsets(gapAboveBottomDp = 12)
        binding.stepCurrency.root.applyAuthInsets(gapAboveBottomDp = 12)
        binding.stepAccounts.root.applyAuthInsets(gapAboveBottomDp = 12)

        currencies = resources.getStringArray(R.array.auth_currencies).map { it.substringBefore('|') to it.substringAfter('|') }
        vm.seed(getString(R.string.auth_suggestion_cash))

        setUpName()
        setUpCurrency()
        setUpAccounts()

        onBackPressedDispatcher.addCallback(this) {
            if (vm.step > 0) showStep(vm.step - 1) else finish()
        }
        showStep(vm.step)
    }

    private fun showStep(step: Int) {
        // Leaving the name step: put the keyboard away (Figma's later steps have no keyboard)
        if (step != 0) {
            currentFocus?.let { focused ->
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(focused.windowToken, 0)
                focused.clearFocus()
            }
        }
        vm.step = step
        binding.stepName.root.isVisible = step == 0
        binding.stepCurrency.root.isVisible = step == 1
        binding.stepAccounts.root.isVisible = step == 2
        if (step != 0) hideKeyboard()
        when (step) {
            1 -> renderCurrencies()
            2 -> renderAccounts(vm.drafts.value)
        }
    }

    private fun header(h: AuthStepHeaderBinding, step: Int, title: Int, description: Int) {
        h.progress1.isActivated = step >= 1
        h.progress2.isActivated = step >= 2
        h.progress3.isActivated = step >= 3
        h.stepLabel.text = getString(R.string.auth_step_of, step, 3)
        h.stepTitle.setText(title)
        h.stepDescription.setText(description)
    }

    // ── Step 1: Your name ──

    private fun setUpName() {
        val b = binding.stepName
        header(b.nameHeader, 1, R.string.auth_name_title, R.string.auth_name_description)
        if (b.nameInput.text.isNullOrEmpty()) b.nameInput.setText(vm.name)
        b.nameContinue.isEnabled = InputRules.isValidName(vm.name)
        b.nameInput.doAfterTextChanged {
            vm.name = it?.toString().orEmpty().trim()
            b.nameContinue.isEnabled = InputRules.isValidName(vm.name)
        }
        b.nameInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE && b.nameContinue.isEnabled) { b.nameContinue.performClick(); true } else false
        }
        b.nameContinue.setOnClickListener { if (InputRules.isValidName(vm.name)) showStep(1) }
    }

    // ── Step 2: Currency ──

    private fun setUpCurrency() {
        val b = binding.stepCurrency
        header(b.currencyHeader, 2, R.string.auth_currency_title, R.string.auth_currency_description)
        b.currencySearch.setText(vm.currencyQuery)
        b.currencySearch.doAfterTextChanged {
            vm.currencyQuery = it?.toString().orEmpty().trim()
            renderCurrencies()
        }
        // After restoring a backup with no name in it, its accounts are already here: skip the accounts step
        b.currencyContinue.setOnClickListener { if (afterRestore) finishSetup() else showStep(2) }
    }

    private fun renderCurrencies() {
        val list = binding.stepCurrency.currencyList
        list.removeAllViews()
        val query = vm.currencyQuery
        // No search: the five most used. Search: every match by code or name.
        val shown = if (query.isEmpty()) {
            (currencies.take(5) + currencies.filter { it.first == vm.currency }).distinct()
        } else {
            currencies.filter { (code, name) -> code.contains(query, true) || name.contains(query, true) }
        }
        if (shown.isEmpty()) {
            list.addView(TextView(this).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
                setTextColor(getColor(R.color.text_tertiary))
                text = getString(R.string.auth_currency_none, query)
            })
            return
        }
        shown.forEach { (code, name) ->
            val row = AuthCurrencyRowBinding.inflate(LayoutInflater.from(this), list, false)
            row.currencyLabel.text = getString(R.string.auth_currency_row, code, name)
            val selected = code == vm.currency
            row.currencyRadio.isActivated = selected
            row.root.isSelected = selected
            row.root.setOnClickListener {
                vm.currency = code
                renderCurrencies()
            }
            list.addView(row.root)
        }
    }

    // ── Step 3: Your accounts ──

    private fun setUpAccounts() {
        val b = binding.stepAccounts
        header(b.accountsHeader, 3, R.string.auth_accounts_title, R.string.auth_accounts_description)
        b.accountsStart.setOnClickListener { finishSetup() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.drafts.collect { renderAccounts(it) }
            }
        }
    }

    private fun renderAccounts(drafts: List<AccountDraft>) {
        val b = binding.stepAccounts
        b.addedCard.isVisible = drafts.isNotEmpty()
        b.addedCount.text = drafts.size.toString()
        b.addedRows.removeAllViews()
        drafts.forEachIndexed { index, draft ->
            val row = ItemEntryRowBinding.inflate(layoutInflater, b.addedRows, false)
            row.entryIcon.setImageResource(AccountIcon.of(draft.icon).drawable)
            row.entryTitle.text = draft.name
            row.entryMeta.setText(R.string.auth_opening_balance)
            row.entryAmount.text = money(draft.openingPaisa)
            row.root.setOnClickListener { openSheet(editIndex = index, draft = null) }
            b.addedRows.addView(row.root)
        }

        val chips: ChipGroup = b.suggestions
        chips.removeAllViews()
        val used = drafts.mapNotNull { it.suggestion }.toSet()
        AccountSuggestion.entries.filter { it.repeats || it.name !in used }.forEach { s ->
            val chip = Chips.make(this, getString(s.label), R.drawable.ic_plus) {
                val name = if (s == AccountSuggestion.OTHER) getString(R.string.auth_new_account) else getString(s.label)
                openSheet(
                    editIndex = -1,
                    draft = AccountDraft(name, s.icon.key, s.type, 0, suggestion = if (s.repeats) null else s.name),
                )
            }
            chips.addView(chip, ChipGroup.LayoutParams(ChipGroup.LayoutParams.WRAP_CONTENT, dp(36)))
        }
    }

    private fun openSheet(editIndex: Int, draft: AccountDraft?) {
        if (supportFragmentManager.findFragmentByTag(AddAccountSheet.TAG) != null) return
        vm.editingIndex = editIndex
        vm.pending = draft
        AddAccountSheet().show(supportFragmentManager, AddAccountSheet.TAG)
    }

    /** "PKR 4,100" with the chosen currency and a non-breaking space. */
    fun money(paisa: Long): String = vm.currency + " " + MoneyFormat.amount(paisa)

    private var finishing = false

    private fun finishSetup() {
        if (finishing) return // a quick double tap must not save twice
        finishing = true
        binding.stepAccounts.accountsStart.isEnabled = false
        binding.stepCurrency.currencyContinue.isEnabled = false
        lifecycleScope.launch {
            vm.finish(app, keepAccounts = afterRestore)
            // No App lock yet, so nothing to unlock with: open straight to Home
            AppLock.unlock()
            startActivity(
                Intent(this@ProfileActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }

    private fun hideKeyboard() {
        val view: View = currentFocus ?: return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** Opened after a restore whose backup had no name: ask name and currency only. */
        const val EXTRA_AFTER_RESTORE = "after_restore"
    }
}
