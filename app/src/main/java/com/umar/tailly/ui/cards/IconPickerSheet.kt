package com.umar.tailly.ui.cards

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.pressFeedback

/**
 * "Choose an icon": every account icon in a grid, plus "Your own letters" (type J for JazzCash, HB for HBL;
 * up to 2), shown live in the preview circle. Tapping an icon or "Use" picks it and closes.
 */
class IconPickerSheet : TaillySheet() {

    var selected: String = "bank"
    var onPick: ((String) -> Unit)? = null

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View {
        val ctx = container.context
        val ink = ContextCompat.getColor(ctx, R.color.text_primary)
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), 0, ctx.dp(16), ctx.dp(24))
        }

        // ── Your own letters ──
        column.addView(label(getString(R.string.cards_icon_letters)))
        val lettersRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val preview = ImageView(ctx).apply {
            setBackgroundResource(R.drawable.bg_circle_brand)
            imageTintList = ColorStateList.valueOf(ink)
            val pad = ctx.dp(12)
            setPadding(pad, pad, pad, pad)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val start = if (CardsText.isLetters(selected)) CardsText.letters(selected) else ""
        val field = EditText(ctx).apply {
            setText(start)
            hint = getString(R.string.cards_icon_letters_hint)
            filters = arrayOf(InputFilter.LengthFilter(2), InputFilter.AllCaps())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSingleLine()
            setBackgroundResource(R.drawable.tasks_bg_field)
            setTextColor(ink)
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary))
            setTextAppearance(R.style.TextAppearance_Tailly_BodyLg)
            setPadding(ctx.dp(14), 0, ctx.dp(14), 0)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val use = TextView(ctx).apply {
            text = getString(R.string.cards_icon_use)
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd_Medium)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_on_brand))
            setBackgroundResource(R.drawable.bg_pill_primary)
            gravity = Gravity.CENTER
            setPadding(ctx.dp(20), 0, ctx.dp(20), 0)
            pressFeedback()
        }
        fun refresh() {
            val text = field.text.toString().trim()
            preview.setImageDrawable(if (text.isEmpty()) CardsText.iconDrawable(ctx, "bank") else LetterIconDrawable(ctx, text))
            use.isEnabled = text.isNotEmpty()
            use.alpha = if (text.isEmpty()) 0.4f else 1f
        }
        fun useLetters() {
            val text = field.text.toString().trim()
            if (text.isEmpty()) return
            pick(CardsText.TEXT_ICON + text.uppercase())
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        field.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { useLetters(); true } else false }
        use.setOnClickListener { useLetters() }
        refresh()
        lettersRow.addView(preview, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
        lettersRow.addView(field, LinearLayout.LayoutParams(0, ctx.dp(48), 1f).apply { marginStart = ctx.dp(12) })
        lettersRow.addView(use, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(48)).apply { marginStart = ctx.dp(10) })
        column.addView(lettersRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(8) })

        // ── All icons: as many 44dp circles per row as fit ──
        column.addView(label(getString(R.string.cards_icon_all)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(20) })
        val columns = ((resources.configuration.screenWidthDp - 32 + 10) / (44 + 10)).coerceIn(5, 8)
        CardsText.ALL_ICONS.chunked(columns).forEach { names ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until columns) {
                val name = names.getOrNull(i)
                val slot: View = if (name == null) View(ctx) else ImageView(ctx).apply {
                    val on = name == selected
                    setImageDrawable(CardsText.iconDrawable(ctx, name))
                    imageTintList = ColorStateList.valueOf(ink)
                    setBackgroundResource(if (on) R.drawable.bg_circle_brand else R.drawable.bg_circle_secondary)
                    val pad = ctx.dp(12)
                    setPadding(pad, pad, pad, pad)
                    contentDescription = CardsText.iconDescription(name)
                    setOnClickListener { pick(name) }
                    pressFeedback()
                }
                // Square cells: width shares the row, height = 44
                row.addView(slot, LinearLayout.LayoutParams(0, ctx.dp(44), 1f).apply { if (i > 0) marginStart = ctx.dp(10) })
            }
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(10) })
        }
        val scroll = androidx.core.widget.NestedScrollView(ctx).apply { addView(column) }
        // Typing letters: keep the whole "Your own letters" block (label, preview, box, Use) in view above the keyboard
        field.setOnFocusChangeListener { _, focused -> if (focused) scroll.postDelayed({ scroll.smoothScrollTo(0, 0) }, 250) }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) { if (scroll.scrollY != 0) scroll.smoothScrollTo(0, 0) }
        })
        return scroll
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        title = getString(R.string.cards_icon_choose)
        // Nothing to come back to after the app restarted (the callback is gone): just close
        if (onPick == null) dismissAllowingStateLoss()
    }

    private fun pick(name: String) {
        onPick?.invoke(name)
        dismiss()
    }

    private fun label(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextAppearance(R.style.TextAppearance_Tailly_BodySm_Medium)
        setTextColor(ContextCompat.getColor(context, R.color.text_tertiary))
    }

    companion object {
        fun show(host: Fragment, selected: String, onPick: (String) -> Unit) {
            val fm = host.childFragmentManager
            if (fm.findFragmentByTag(TAG) != null) return
            IconPickerSheet().apply { this.selected = selected; this.onPick = onPick }.show(fm, TAG)
        }

        private const val TAG = "iconPicker"
    }
}
