package com.umar.tailly.ui.common

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.umar.tailly.R
import com.umar.tailly.databinding.ViewSheetChromeBinding

/**
 * Base for every Figma bottom sheet (AddEntrySheet, pickers, Quick add task, New person...):
 * grabber, SheetHeader (title, optional description / back / action, close X) and your content.
 *
 *   class MySheet : TaillySheet() {
 *       override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
 *           MySheetContentBinding.inflate(inflater, container, false).also { b = it }.root
 *       override fun onViewCreated(view: View, s: Bundle?) { super.onViewCreated(view, s); title = "New entry" }
 *   }
 *
 * Opens fully expanded, skips the half state, and the keyboard pushes it up.
 * Set [showHeader] = false for sheets without a SheetHeader (e.g. the voice sheets).
 */
abstract class TaillySheet : BottomSheetDialogFragment() {

    private var _chrome: ViewSheetChromeBinding? = null
    protected val chrome get() = _chrome!!

    abstract fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View

    override fun getTheme(): Int = R.style.Tailly_BottomSheetDialog

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        (super.onCreateDialog(savedInstanceState) as BottomSheetDialog).apply {
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val chrome = ViewSheetChromeBinding.inflate(inflater, container, false)
        _chrome = chrome
        chrome.sheetContent.addView(onCreateContent(inflater, chrome.sheetContent))
        chrome.sheetClose.setOnClickListener { dismiss() }
        return chrome.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _chrome = null
    }

    var title: CharSequence?
        get() = chrome.sheetTitle.text
        set(value) { chrome.sheetTitle.text = value }

    var description: CharSequence?
        get() = chrome.sheetDescription.text
        set(value) { chrome.sheetDescription.text = value; chrome.sheetDescription.isVisible = !value.isNullOrEmpty() }

    var showHeader: Boolean
        get() = chrome.sheetHeader.isVisible
        set(value) { chrome.sheetHeader.isVisible = value }

    /** Show the back caret (pickers opened from another sheet). */
    fun showBack(onBack: () -> Unit) {
        chrome.sheetBack.isVisible = true
        chrome.sheetBack.setOnClickListener { onBack() }
    }

    /** Optional header action left of the close X (e.g. dots-three, share). */
    fun headerAction(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
        chrome.sheetAction.isVisible = true
        chrome.sheetAction.setImageResource(icon)
        chrome.sheetAction.contentDescription = description
        chrome.sheetAction.setOnClickListener { onClick() }
    }
}
