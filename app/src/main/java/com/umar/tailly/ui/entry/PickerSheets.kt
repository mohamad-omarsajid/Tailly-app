package com.umar.tailly.ui.entry

import com.umar.tailly.data.local.EntryType
import com.umar.tailly.ui.common.Segments
import com.umar.tailly.databinding.PickerKindSegmentsBinding
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.databinding.EntryPersonRowBinding
import com.umar.tailly.databinding.PickerCategoryTileBinding
import com.umar.tailly.databinding.PickerPersonBinding
import com.umar.tailly.databinding.PickerRadioRowBinding
import com.umar.tailly.databinding.PickerSheetBinding
import com.umar.tailly.databinding.PickerTextBinding
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Figma PickerSheet (268:4869): grabber, SheetHeader right under it (no 16 gap), options, home indicator.
 * The callback lives in memory only, so a picker re-created after a config change closes itself.
 */
abstract class EntryPickerSheet : TaillySheet() {

    /** Set by whoever shows the sheet; null after re-creation. */
    protected var alive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null && !alive) dismissAllowingStateLoss()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // PickerSheet: header sits right under the 12dp handle, options right under the header.
        chrome.sheetHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
    }

    /** Grows the 32dp home-indicator space by the gesture bar inset. */
    protected fun padBottom(space: View, base: Int = 32) {
        ViewCompat.setOnApplyWindowInsetsListener(space) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updateLayoutParams { height = maxOf(v.dp(base), bottom + v.dp(8)) }
            insets
        }
    }

    fun showOn(host: androidx.fragment.app.Fragment, tag: String) {
        alive = true
        show(host.childFragmentManager, tag)
    }
}

/** A list of Radio cards (Account, Installment plan, Applies to). Picking one closes the sheet. */
class RadioPickerSheet : EntryPickerSheet() {

    var sheetTitle: String = ""
    var labels: List<String> = emptyList()
    var selected: Int = -1
    var onPick: ((Int) -> Unit)? = null

    private var _b: PickerSheetBinding? = null

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        PickerSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = _b ?: return
        title = sheetTitle
        padBottom(b.bottomSpace)
        labels.forEachIndexed { i, label ->
            val row = PickerRadioRowBinding.inflate(layoutInflater, b.options, false)
            row.optionLabel.text = label
            row.optionRadio.setImageResource(if (i == selected) R.drawable.picker_radio_on else R.drawable.picker_radio_off)
            row.root.isSelected = i == selected
            row.root.setOnClickListener { onPick?.invoke(i); dismiss() }
            if (i > 0) (row.root.layoutParams as LinearLayout.LayoutParams).topMargin = requireContext().dp(8)
            b.options.addView(row.root)
        }
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }
}

/** Figma "Picker · Category (More)" (269:14194): 64dp tiles, 10 apart, 5 a row, last tile "New". */
class CategoryPickerSheet : EntryPickerSheet() {

    var kind: CategoryKind = CategoryKind.EXPENSE
    var onPick: ((Long) -> Unit)? = null

    /**
     * "Everything" mode (Home › Quick add › More): an Expense | Income switch on top, and two extra tiles
     * for the entries that have no category, Transfer and People. Set this instead of [onPick].
     * It gets the type picked, and the category for an expense or income (null for Transfer and People).
     */
    var onPickAny: ((EntryType, Long?) -> Unit)? = null

    private var _b: PickerSheetBinding? = null

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        PickerSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        title = getString(if (onPickAny != null) R.string.picker_what_to_add else R.string.picker_category)
        padBottom(_b!!.bottomSpace)
        savedInstanceState?.getString("kind")?.let { kind = CategoryKind.valueOf(it) }
        if (onPickAny != null) addKindSwitch()
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("kind", kind.name)
    }

    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            val all = requireContext().app.moneyRepository.categories(kind).first()
            draw(all)
        }
    }

    /** Expense | Income above the tiles. Tapping one redraws the tiles for that kind. */
    private fun addKindSwitch() {
        val b = _b ?: return
        // Above the scrolling tiles, not inside the scroll view: a NestedScrollView can hold only one child
        // (adding a second crashed Home › Quick add › More). Side margins match the tiles' 16dp padding.
        val column = b.pickerScroll.parent as ViewGroup
        val switch = PickerKindSegmentsBinding.inflate(layoutInflater, column, false)
        (switch.root.layoutParams as ViewGroup.MarginLayoutParams).apply {
            val side = requireContext().dp(16)
            marginStart = side; marginEnd = side; topMargin = requireContext().dp(8); bottomMargin = requireContext().dp(8)
        }
        column.addView(switch.root, column.indexOfChild(b.pickerScroll))
        val segments = listOf(switch.kindExpense, switch.kindIncome)
        fun show() = Segments.select(segments, if (kind == CategoryKind.EXPENSE) 0 else 1)
        switch.kindExpense.setOnClickListener { kind = CategoryKind.EXPENSE; show(); load() }
        switch.kindIncome.setOnClickListener { kind = CategoryKind.INCOME; show(); load() }
        show()
    }

    /** A category tile was tapped: tell whoever opened the sheet. */
    private fun picked(categoryId: Long) {
        val any = onPickAny
        if (any != null) any(if (kind == CategoryKind.EXPENSE) EntryType.EXPENSE else EntryType.INCOME, categoryId)
        else onPick?.invoke(categoryId)
        dismiss()
    }

    private fun draw(categories: List<Category>) {
        val b = _b ?: return
        val ctx = requireContext()
        b.options.removeAllViews()
        data class Tile(val label: String, val icon: Int, val onClick: () -> Unit)
        val any = onPickAny
        // "Everything" mode ends with the two kinds of entry that have no category
        val otherKinds = if (any == null) emptyList() else listOf(
            Tile(getString(R.string.entry_type_transfer), R.drawable.ic_arrows_left_right) { any(EntryType.TRANSFER, null); dismiss() },
            Tile(getString(R.string.entry_type_people), R.drawable.ic_users) { any(EntryType.LENT, null); dismiss() },
        )
        val tiles = categories.map { c -> Tile(c.name, EntryUi.categoryIcon(ctx, c)) { picked(c.id) } } +
            Tile(getString(R.string.picker_new), R.drawable.ic_plus) { newCategory() } + otherKinds
        // As many 64dp tiles (10 apart) as fit the sheet: 5 on most phones, 4 on narrow ones (360dp) so the
        // fifth isn't cut off at the edge. Tiles share the row's width; the last row keeps the same columns.
        val width = resources.configuration.screenWidthDp - 48
        val columns = ((width + 10) / (64 + 10)).coerceIn(3, 5)
        tiles.chunked(columns).forEachIndexed { r, rowTiles ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until columns) {
                val t = rowTiles.getOrNull(i)
                val slot: View = if (t == null) View(ctx) else PickerCategoryTileBinding.inflate(layoutInflater, row, false).also { tile ->
                    tile.tileIcon.setImageResource(t.icon)
                    tile.tileLabel.text = t.label
                    tile.root.contentDescription = t.label
                    tile.root.setOnClickListener { t.onClick() }
                }.root
                row.addView(slot, LinearLayout.LayoutParams(0, ctx.dp(64), 1f).apply { if (i > 0) marginStart = ctx.dp(10) })
            }
            b.options.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (r > 0) topMargin = ctx.dp(10) })
        }
    }

    private fun newCategory() {
        val sheet = TextPickerSheet().apply {
            sheetTitle = this@CategoryPickerSheet.getString(R.string.picker_new_category)
            hint = this@CategoryPickerSheet.getString(R.string.picker_category_name)
            capWords = true
        }
        val app = requireContext().app
        val kind = kind
        val pick = onPick
        val pickAny = onPickAny
        sheet.onDone = { name ->
            if (name.isNotBlank()) requireActivity().lifecycleScope.launch {
                val id = app.moneyRepository.findOrAddCategory(name, kind)
                if (pickAny != null) pickAny(if (kind == CategoryKind.EXPENSE) EntryType.EXPENSE else EntryType.INCOME, id)
                else pick?.invoke(id)
            }
            dismiss()
        }
        sheet.showOn(this, "newCategory")
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }
}

/** Figma "Picker · Person (search)" (269:14351). */
class PersonPickerSheet : EntryPickerSheet() {

    var selectedId: Long? = null
    var allowNone: Boolean = false
    var onPick: ((Long?) -> Unit)? = null

    private var _b: PickerPersonBinding? = null
    private var people: List<Person> = emptyList()
    private var debts: List<DebtSummary> = emptyList()
    private val today = LocalDate.now()

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        PickerPersonBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = _b!!
        title = getString(R.string.picker_who)
        padBottom(b.bottomSpace, base = 40)
        showKeyboard()
        b.search.requestFocus()
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { draw() }
        })
        b.search.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { matches().firstOrNull()?.let { pick(it.id) }; true } else false
        }
        b.clear.setOnClickListener { b.search.setText("") }
        b.addNew.setOnClickListener { addNew() }
        viewLifecycleOwner.lifecycleScope.launch {
            val app = requireContext().app
            people = app.peopleRepository.activePeople.first()
            debts = app.peopleRepository.allDebts(today).first()
            draw()
        }
    }

    private fun query() = _b?.search?.text?.toString()?.trim().orEmpty()

    private fun matches(): List<Person> {
        val q = query()
        return if (q.isEmpty()) people else people.filter { p ->
            p.name.contains(q, ignoreCase = true) || p.name.split(' ').any { it.startsWith(q, ignoreCase = true) } || p.phone.contains(q)
        }
    }

    private fun draw() {
        val b = _b ?: return
        val ctx = requireContext()
        val q = query()
        b.clear.isVisible = q.isNotEmpty()
        b.results.removeAllViews()
        if (allowNone && q.isEmpty()) {
            val none = PickerRadioRowBinding.inflate(layoutInflater, b.results, false)
            none.optionLabel.setText(R.string.picker_none)
            none.optionRadio.setImageResource(if (selectedId == null) R.drawable.picker_radio_on else R.drawable.picker_radio_off)
            none.root.setOnClickListener { pick(null) }
            (none.root.layoutParams as LinearLayout.LayoutParams).topMargin = ctx.dp(8)
            b.results.addView(none.root)
        }
        matches().forEach { p ->
            val row = EntryPersonRowBinding.inflate(layoutInflater, b.results, false)
            val theirs = debts.filter { it.details.debt.personId == p.id }
            EntryUi.bindPerson(row, p, theirs, EntryLogic.debtInFocus(theirs), today, withPhone = true)
            row.root.setOnClickListener { pick(p.id) }
            (row.root.layoutParams as LinearLayout.LayoutParams).topMargin = ctx.dp(8)
            b.results.addView(row.root)
        }
        b.addNewLabel.text = if (q.isEmpty()) getString(R.string.picker_add_person) else getString(R.string.picker_add_someone, q)
        // Keep the list from pushing the sheet past the screen: about five rows, then it scrolls.
        b.resultsScroll.updateLayoutParams {
            height = if (b.results.childCount > 5) ctx.dp(5 * 64) else ViewGroup.LayoutParams.WRAP_CONTENT
        }
    }

    private fun pick(id: Long?) { onPick?.invoke(id); dismiss() }

    private fun addNew() {
        val name = query()
        val pick = onPick
        if (name.isEmpty()) {
            // Nothing typed yet: ask for the name (focusing the search box did nothing visible)
            val sheet = TextPickerSheet().apply {
                sheetTitle = this@PersonPickerSheet.getString(R.string.picker_add_person)
                hint = this@PersonPickerSheet.getString(R.string.picker_person_name)
                capWords = true
            }
            val app = requireContext().app
            sheet.onDone = { typed ->
                if (typed.isNotBlank()) requireActivity().lifecycleScope.launch {
                    pick?.invoke(app.peopleRepository.addPerson(typed))
                }
                dismiss()
            }
            sheet.showOn(this, "newPerson")
            return
        }
        val app = requireContext().app
        requireActivity().lifecycleScope.launch {
            val id = app.peopleRepository.addPerson(name)
            pick?.invoke(id)
        }
        dismiss()
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }
}

/** One-line text sheet (Note, New category). Not a Figma frame: built from the sheet + field + Save tokens. */
class TextPickerSheet : EntryPickerSheet() {

    var sheetTitle: String = ""
    var hint: String = ""
    var initial: String = ""
    var capWords = false
    var onDone: ((String) -> Unit)? = null

    private var _b: PickerTextBinding? = null

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        PickerTextBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = _b!!
        title = sheetTitle
        padBottom(b.bottomSpace)
        b.field.hint = hint
        if (capWords) b.field.inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_WORDS
        b.field.setText(initial)
        b.field.setSelection(b.field.text.length)
        b.field.imeOptions = EditorInfo.IME_ACTION_DONE
        b.field.setOnEditorActionListener { _, actionId, _ -> if (actionId == EditorInfo.IME_ACTION_DONE) { finish(); true } else false }
        b.done.setOnClickListener { finish() }
        showKeyboard()
        b.field.requestFocus()
    }

    private fun finish() {
        onDone?.invoke(_b?.field?.text?.toString()?.trim().orEmpty())
        dismiss()
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }
}
