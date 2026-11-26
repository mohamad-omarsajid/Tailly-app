package com.umar.tailly.ui.people

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.umar.tailly.R
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.databinding.PeopleFormBinding
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.tasks.TaskFormat
import com.umar.tailly.ui.common.dp

/** What the form collected. [opening] null = "Nothing between us". */
data class PersonFormResult(val name: String, val phone: String, val opening: DebtDirection?, val amountPaisa: Long)

/**
 * The New / Edit person form (people_form.xml): radio cards, labels that follow the typed name,
 * validation and the system bar / keyboard insets. Saving is up to the screen.
 */
class PersonForm(private val b: PeopleFormBinding, private val editing: Boolean) {

    private val ctx: Context = b.root.context
    var opening: DebtDirection? = null
        private set

    /** Already repaid on the existing opening balance (edit): it can't go below this. */
    var repaidOnOpening: Long = 0L

    /** The saved opening balance's side (edit), so a part-repaid one can't flip. */
    var openingDirection: DebtDirection? = null

    /**
     * How the screen asks for the opening amount: a small sheet with one field. Set by the screen
     * (it owns the sheets). Arguments: the sheet's title, what is typed so far, and what to do with the answer.
     *
     * Before, picking "Ali owed me" made an Amount field appear BELOW the three cards, usually under the
     * fold, with nothing to say so. Now the question comes to the user, and the answer is written on the card.
     */
    var askAmount: ((title: String, current: String, onDone: (String) -> Unit) -> Unit)? = null

    /** Keeps the chosen radio across rotation / process death (EditTexts restore themselves). */
    fun saveState(out: android.os.Bundle) = out.putString(KEY_OPENING, opening?.name ?: "")

    fun restoreState(state: android.os.Bundle?) {
        val saved = state?.getString(KEY_OPENING) ?: return
        select(saved.takeIf { it.isNotEmpty() }?.let { DebtDirection.valueOf(it) })
    }

    private companion object { const val KEY_OPENING = "people_form_opening" }

    init {
        b.topBar.topBack.isVisible = true
        b.topBar.topSubtitle.isVisible = false
        b.topBar.topAction.isVisible = false
        b.topBar.topTitle.setText(if (editing) R.string.people_edit else R.string.people_new)
        b.pickContact.isVisible = !editing
        b.contactsNote.isVisible = !editing
        b.save.setText(if (editing) R.string.people_save_changes else R.string.people_save_person)
        b.archive.isVisible = editing

        b.optionNothing.setOnClickListener { select(null) }
        b.optionOwedMe.setOnClickListener { select(DebtDirection.LENT); askForAmount() }
        b.optionIOwed.setOnClickListener { select(DebtDirection.BORROWED); askForAmount() }
        b.nameField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshLabels(); b.formError.isVisible = false }
        })
        select(null)

        // Edge to edge: status bar above the top bar; nav bar or keyboard under Save
        ViewCompat.setOnApplyWindowInsetsListener(b.formRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            // The scrolling part starts under the status bar (the form's own canvas fills that strip), so
            // scrolled fields never show behind the clock
            b.formRoot.updatePadding(top = bars.top)
            b.formContent.updatePadding(top = ctx.dp(20))
            b.formBottom.updatePadding(bottom = bars.bottom + ctx.dp(12))
            insets
        }
    }

    fun fill(name: String, phone: String, direction: DebtDirection?, amountPaisa: Long) {
        b.nameField.setText(name)
        b.phoneField.setText(phone)
        if (amountPaisa > 0) b.amountField.setText(MoneyFormat.amount(amountPaisa).replace(",", ""))
        select(direction)
    }

    fun select(direction: DebtDirection?) {
        opening = direction
        b.radioNothing.setImageResource(if (direction == null) R.drawable.people_radio_on else R.drawable.people_radio_off)
        b.radioOwedMe.setImageResource(if (direction == DebtDirection.LENT) R.drawable.people_radio_on else R.drawable.people_radio_off)
        b.radioIOwed.setImageResource(if (direction == DebtDirection.BORROWED) R.drawable.people_radio_on else R.drawable.people_radio_off)
        // With the amount sheet in use, the inline field stays hidden (it still holds the typed amount)
        b.amountBlock.isVisible = direction != null && askAmount == null
        b.formError.isVisible = false
        refreshLabels()
    }

    /** Opens the amount sheet for the chosen side. The answer is kept and shown on that card. */
    private fun askForAmount() {
        val ask = askAmount ?: return
        val first = Names.firstWord(b.nameField.text.toString())
        val title = when (opening) {
            DebtDirection.LENT -> ctx.getString(R.string.people_ask_owed_me, first.ifBlank { ctx.getString(R.string.people_they) })
            DebtDirection.BORROWED -> ctx.getString(R.string.people_ask_i_owed, first.ifBlank { ctx.getString(R.string.people_them) })
            null -> return
        }
        ask(title, b.amountField.text.toString()) { typed ->
            b.amountField.setText(typed.trim())
            b.formError.isVisible = false
            refreshLabels()
        }
    }

    private fun refreshLabels() {
        val first = Names.firstWord(b.nameField.text.toString())
        // The chosen card also shows its amount: "Ali owed me · PKR 5,000"
        val amount = TaskFormat.parsePaisa(b.amountField.text.toString())?.let { "  ·  " + MoneyFormat.money(it) }.orEmpty()
        val owedMe = ctx.getString(R.string.people_they_owed_me, first.ifBlank { ctx.getString(R.string.people_they) })
        val iOwed = ctx.getString(R.string.people_i_owed_them, first.ifBlank { ctx.getString(R.string.people_them) })
        b.owedMeText.text = if (opening == DebtDirection.LENT && askAmount != null) owedMe + amount else owedMe
        b.iOwedText.text = if (opening == DebtDirection.BORROWED && askAmount != null) iOwed + amount else iOwed
        val who = first.ifBlank { ctx.getString(R.string.people_them) }
        b.amountHelp.text = when (opening) {
            DebtDirection.LENT -> ctx.getString(if (editing) R.string.people_amount_help_edit_owed_me else R.string.people_amount_help_new_owed_me, first.ifBlank { ctx.getString(R.string.people_they) })
            DebtDirection.BORROWED -> ctx.getString(if (editing) R.string.people_amount_help_edit_i_owed else R.string.people_amount_help_new_i_owed, who)
            null -> ""
        }
    }

    /** The form's values, or null after showing what's wrong. */
    fun result(): PersonFormResult? {
        val name = b.nameField.text.toString().trim()
        if (name.isEmpty()) return error(ctx.getString(R.string.people_name_required))
        val amount = if (opening != null) TaskFormat.parsePaisa(b.amountField.text.toString()) else 0L
        if (opening != null && amount == null) return error(ctx.getString(R.string.people_amount_required))
        // Repayments already sit on the opening balance: it can't flip sides or drop below them
        if (repaidOnOpening > 0 && (opening != openingDirection || (amount ?: 0) < repaidOnOpening)) {
            return error(ctx.getString(R.string.people_amount_below_repaid, MoneyFormat.amount(repaidOnOpening), MoneyFormat.currency))
        }
        return PersonFormResult(name, b.phoneField.text.toString().trim(), opening, amount ?: 0L)
    }

    private fun error(message: String): PersonFormResult? {
        b.formError.text = message
        b.formError.isVisible = true
        return null
    }

    /** Fills name and phone from a contact the system picker returned (Phone.CONTENT_URI pick, no permission needed). */
    fun fillFromContact(uri: Uri) {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        runCatching {
            ctx.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { b.nameField.setText(it) }
                    c.getString(1)?.let { b.phoneField.setText(it) }
                }
            }
        }
    }
}
