package com.umar.tailly.ui.settings

import com.umar.tailly.data.backup.Backup
import com.umar.tailly.ui.common.forCategory
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.data.local.Category
import com.umar.tailly.databinding.SettingsAlertBinding
import com.umar.tailly.databinding.SettingsRadioCardBinding
import com.umar.tailly.databinding.SettingsRowBinding
import com.umar.tailly.databinding.SettingsSwitchCardBinding
import com.umar.tailly.databinding.ViewScreenTopBarBinding
import com.umar.tailly.ui.common.Icons
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Small shared pieces for the Settings screens (Figma SettingsGroup / SettingsRow / Switch / Radio / Alert). */
internal object SettingsUi {

    /** A category's icon: the saved name (ic_<name>), else by its name like everywhere else. */
    @DrawableRes
    fun categoryIcon(context: Context, category: Category): Int = Icons.forCategory(context, category)

    @DrawableRes
    fun iconByName(context: Context, name: String?): Int? {
        if (name.isNullOrBlank()) return null
        val id = context.resources.getIdentifier("ic_$name", "drawable", context.packageName)
        return id.takeIf { it != 0 }
    }

    /** Icons offered in Edit / New category (Figma order). Names without "ic_". */
    val categoryIcons = listOf(
        "hand_heart", "heart", "gift", "users", "house", "book_open", "pill",
        "car", "fork_knife", "lightbulb", "shopping_bag", "briefcase",
    )

    /**
     * Export CSV: writes every entry to [uri] and returns the sentence to show the user,
     * "Exported 312 entries to Downloads." or why it didn't work. The drawer and the Backup screen both call this.
     */
    suspend fun exportCsv(context: Context, uri: android.net.Uri): String =
        if (Backup.exportCsv(context, uri)) {
            val place = Backup.placeName(context, uri) ?: context.getString(R.string.settings_place_folder)
            context.getString(R.string.settings_exported, Backup.entryCount(context), place)
        } else {
            context.getString(R.string.settings_export_failed)
        }

    /** Opens the PIN setup screen (owned by the auth area). False if it isn't in this build yet. */
    fun openAppLockSetup(fragment: Fragment, changePin: Boolean = false, turnOff: Boolean = false): Boolean = try {
        fragment.startActivity(
            Intent().setClassName(fragment.requireContext(), "com.umar.tailly.ui.auth.AppLockSetupActivity")
                .putExtra("changePin", changePin) // read as AppLockSetupActivity.EXTRA_CHANGE_PIN
                .putExtra("turnOff", turnOff),    // read as AppLockSetupActivity.EXTRA_TURN_OFF
        )
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

/** Adds one SettingsRow (icon · label · value · caret) to [parent]. */
internal fun LayoutInflater.settingsRow(
    parent: ViewGroup,
    @DrawableRes icon: Int,
    label: CharSequence,
    value: CharSequence? = null,
    caret: Boolean = true,
    onClick: (() -> Unit)? = null,
): SettingsRowBinding = SettingsRowBinding.inflate(this, parent, false).also {
    it.bind(icon, label, value, caret, onClick)
    parent.addView(it.root)
}

internal fun SettingsRowBinding.bind(
    @DrawableRes icon: Int,
    label: CharSequence,
    value: CharSequence? = null,
    caret: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    rowIcon.setImageResource(icon)
    rowLabel.text = label
    setValue(value)
    rowCaret.isVisible = caret
    if (onClick != null) root.setOnClickListener { onClick() } else {
        root.isClickable = false
        root.background = null
    }
}

internal fun SettingsRowBinding.setValue(value: CharSequence?) {
    rowValue.text = value
    rowValue.isVisible = !value.isNullOrEmpty()
}

/** A card-style Switch whose whole card toggles. [onChange] only fires for the user's taps. */
internal fun SettingsSwitchCardBinding.bind(label: CharSequence, onChange: (Boolean) -> Unit) {
    switchLabel.text = label
    root.setOnClickListener {
        switchToggle.isChecked = !switchToggle.isChecked
        onChange(switchToggle.isChecked)
    }
}

internal fun SettingsSwitchCardBinding.show(checked: Boolean) {
    if (switchToggle.isChecked != checked) switchToggle.isChecked = checked
    root.isSelected = checked
}

internal fun SettingsRadioCardBinding.bind(label: CharSequence, selected: Boolean, onClick: () -> Unit) {
    radioLabel.text = label
    root.isSelected = selected
    root.setOnClickListener { onClick() }
}

internal fun SettingsAlertBinding.info(title: CharSequence, body: CharSequence) {
    root.setBackgroundResource(R.drawable.settings_bg_alert)
    alertIcon.setImageResource(R.drawable.settings_alert_info)
    alertTitle.setTextColor(ContextCompat.getColor(root.context, R.color.text_primary))
    alertTitle.text = title
    alertBody.text = body
}

internal fun SettingsAlertBinding.error(title: CharSequence, body: CharSequence) {
    root.setBackgroundResource(R.drawable.settings_bg_alert_error)
    alertIcon.setImageResource(R.drawable.settings_alert_error)
    alertTitle.setTextColor(ContextCompat.getColor(root.context, R.color.status_error_text))
    alertTitle.text = title
    alertBody.text = body
}

/** ScreenTopBar with Back on, no subtitle; action hidden unless given. */
internal fun ViewScreenTopBarBinding.settings(fragment: Fragment, title: CharSequence, @DrawableRes action: Int? = null, onAction: (() -> Unit)? = null) {
    topBack.isVisible = true
    topBack.setOnClickListener { fragment.findNavController().navigateUp() }
    topTitle.text = title
    topSubtitle.isVisible = false
    topAction.isVisible = action != null
    if (action != null) {
        topAction.setImageResource(action)
        topAction.contentDescription = title
        topAction.setOnClickListener { onAction?.invoke() }
    }
}

/**
 * Edge to edge: [content] gets the status bar + 20 on top (Figma pt 20). The bottom padding (nav bar + [bottomDp])
 * goes on [bottom] (a pinned button block) or on the scroll view.
 */
internal fun Fragment.settingsInsets(scroll: NestedScrollView, content: View, bottom: View? = null, bottomDp: Int = 12) {
    ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        val status = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
        content.updatePadding(top = status + dp(20))
        if (bottom != null) {
            bottom.updatePadding(bottom = bars.bottom + dp(bottomDp))
        } else {
            scroll.updatePadding(bottom = bars.bottom)
        }
        insets
    }
    scroll.driveStatusScrim()
}

/** Collects [flow] while the view is started. */
internal fun <T> Fragment.collectWhileStarted(flow: Flow<T>, block: suspend CoroutineScope.(T) -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            flow.collect { block(it) }
        }
    }
}

/** Snackbar in the app style (MainActivity theme), on this screen's view. */
internal fun Fragment.settingsSnackbar(text: CharSequence) {
    val v = view ?: return
    Snackbar.make(v, text, Snackbar.LENGTH_LONG).show()
}
