package com.umar.tailly.ui.common

import android.view.WindowManager
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.activity.addCallback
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

    /**
     * Closing a sheet right as the app goes to the background (or the phone rotates) used to crash:
     * a plain dismiss() is refused once the screen's state is saved. The sheet then closes without
     * that check; nothing is lost, since every pick or save has already happened when it closes.
     */
    override fun dismiss() {
        if (isStateSaved) dismissAllowingStateLoss() else super.dismiss()
    }

    /** Opening one at that moment would crash the same way: it simply isn't opened then. */
    override fun show(manager: androidx.fragment.app.FragmentManager, tag: String?) {
        if (manager.isStateSaved || manager.isDestroyed) return
        super.show(manager, tag)
    }

    override fun getTheme(): Int = R.style.Tailly_BottomSheetDialog

    /**
     * Opens the keyboard for a sheet that has a text field. EVERY sheet uses this, never
     * window.setSoftInputMode directly.
     *
     * Why: a window has ONE soft-input setting made of two parts, "show the keyboard" and "what to do
     * with the content when it shows". Setting only the first part silently erases the second, and the
     * sheet then stays where it was, hidden behind the keyboard. Here both are always set together:
     * show it, and shrink the window (adjustResize) so the sheet rides above it.
     */
    protected fun showKeyboard() {
        @Suppress("DEPRECATION") // adjustResize is still how a dialog window makes room for the keyboard
        dialog?.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
    }

    /** True while the sheet holds typed input that closing would lose: closing then asks first ([Discard]). */
    open fun hasUnsavedInput(): Boolean = false

    /** Close, or ask "Discard what you typed?" first when there is input. */
    fun closeOrAsk() {
        if (hasUnsavedInput()) Discard.ask(requireContext()) { dismiss() } else dismiss()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        (super.onCreateDialog(savedInstanceState) as BottomSheetDialog).apply {
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            // Back asks first when there is input
            onBackPressedDispatcher.addCallback(this@TaillySheet) { closeOrAsk() }
            // Swipe down: with input the sheet can't be swiped away; letting go asks instead
            behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
                private var dragged = false
                override fun onStateChanged(sheet: View, newState: Int) {
                    when (newState) {
                        BottomSheetBehavior.STATE_DRAGGING -> {
                            dragged = true
                            behavior.isHideable = !hasUnsavedInput()
                        }
                        BottomSheetBehavior.STATE_EXPANDED -> {
                            if (dragged && !behavior.isHideable) closeOrAsk()
                            dragged = false
                            behavior.isHideable = true
                        }
                    }
                }
                override fun onSlide(sheet: View, slideOffset: Float) = Unit
            })
        }

    override fun onStart() {
        super.onStart()
        // A sheet is its own window: with App lock on it stays out of screenshots, like the screen behind it
        ScreenPrivacy.match(requireActivity().window, dialog?.window)
        // A tap outside the sheet asks first too
        dialog?.findViewById<View>(com.google.android.material.R.id.touch_outside)?.setOnClickListener { closeOrAsk() }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val chrome = ViewSheetChromeBinding.inflate(inflater, container, false)
        _chrome = chrome
        chrome.sheetContent.addView(onCreateContent(inflater, chrome.sheetContent))
        chrome.sheetClose.setOnClickListener { closeOrAsk() }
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

    /** Optional header action left of the close X (e.g. dots-three, share). */
    fun headerAction(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
        chrome.sheetAction.isVisible = true
        chrome.sheetAction.setImageResource(icon)
        chrome.sheetAction.contentDescription = description
        chrome.sheetAction.setOnClickListener { onClick() }
    }
}
