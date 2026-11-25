package com.umar.tailly.ui.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableString
import android.text.style.UnderlineSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResult
import com.umar.tailly.R
import com.umar.tailly.databinding.VoicePromptSheetBinding
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.TaillySheet

/**
 * "Before Android asks" prompts and their "blocked" versions (Figma 12 · Pickers):
 * Use the microphone? / Microphone is blocked / Turn on reminders? / Reminders are blocked.
 * Continue asks Android (its own dialog, Figma "Where Android takes over"); Open settings opens
 * Tailly's page in Android settings.
 *
 * Shown in the host fragment's childFragmentManager. Use [VoicePermission] and
 * com.umar.tailly.notify.NotifyPermission instead of creating it directly.
 */
class PermissionPromptSheet : TaillySheet() {

    enum class Kind { MIC_ASK, MIC_BLOCKED, NOTIFY_ASK, NOTIFY_BLOCKED }

    private var _b: VoicePromptSheetBinding? = null
    private val b get() = _b!!

    /** Set when Android refused the mic without asking: the sheet then shows "Microphone is blocked". */
    private var blockedNow = false
    private val kind: Kind get() = if (blockedNow) Kind.MIC_BLOCKED else Kind.valueOf(requireArguments().getString(ARG_KIND)!!)

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Mic refused and Android won't ask any more (no dialog shown): say how to turn it on instead of closing
        if (!granted && kind == Kind.MIC_ASK && _b != null &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        ) {
            blockedNow = true
            bindTexts()
        } else onAnswer(granted)
    }

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        VoicePromptSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // PickerSheet: the header starts right under the 12dp handle, the options right under the header
        chrome.sheetHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        bindTexts()
    }

    private fun bindTexts() {
        val (titleRes, whyRes, nextRes, buttonRes) = when (kind) {
            Kind.MIC_ASK -> Texts(R.string.voice_mic_prompt_title, R.string.voice_mic_prompt_why, R.string.voice_mic_prompt_next, R.string.voice_continue)
            Kind.MIC_BLOCKED -> Texts(R.string.voice_mic_blocked_title, R.string.voice_mic_blocked_why, R.string.voice_mic_blocked_next, R.string.voice_open_settings)
            Kind.NOTIFY_ASK -> Texts(R.string.notify_prompt_title, R.string.notify_prompt_why, R.string.notify_prompt_next, R.string.voice_continue)
            Kind.NOTIFY_BLOCKED -> Texts(R.string.notify_blocked_title, R.string.notify_blocked_why, R.string.notify_blocked_next, R.string.voice_open_settings)
        }
        title = getString(titleRes)
        b.promptWhy.setText(whyRes)
        b.promptNext.setText(nextRes)
        b.promptButton.setText(buttonRes)
        b.promptNotNow.text = SpannableString(getString(R.string.voice_not_now)).apply {
            setSpan(UnderlineSpan(), 0, length, 0)
        }

        b.promptNotNow.setOnClickListener { onAnswer(false) }
        b.promptButton.setOnClickListener {
            when (kind) {
                Kind.MIC_ASK -> {
                    VoicePermission.markAsked(requireContext(), MIC)
                    askPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
                Kind.NOTIFY_ASK -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        VoicePermission.markAsked(requireContext(), NOTIFY)
                        askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else onAnswer(true)
                }
                Kind.MIC_BLOCKED -> { openAppSettings(requireContext(), notifications = false); dismiss() }
                Kind.NOTIFY_BLOCKED -> { openAppSettings(requireContext(), notifications = true); dismiss() }
            }
        }
    }

    private data class Texts(val title: Int, val why: Int, val next: Int, val button: Int)

    private fun onAnswer(granted: Boolean) {
        val parent = parentFragment
        val isMic = kind == Kind.MIC_ASK || kind == Kind.MIC_BLOCKED
        setFragmentResult(if (isMic) RESULT_MIC else RESULT_NOTIFY, bundleOf(KEY_GRANTED to granted))
        dismissAllowingStateLoss()
        if (granted && isMic && parent != null && parent.isAdded) Routes.voice(parent)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        private const val ARG_KIND = "kind"
        const val TAG = "permission_prompt"
        const val RESULT_MIC = "voice_mic_permission"
        const val RESULT_NOTIFY = "notify_permission"
        const val KEY_GRANTED = "granted"
        internal const val MIC = "mic"
        internal const val NOTIFY = "notify"

        fun show(host: Fragment, kind: Kind) {
            val fm = host.childFragmentManager
            if (fm.isStateSaved || fm.findFragmentByTag(TAG) != null) return
            PermissionPromptSheet().apply { arguments = bundleOf(ARG_KIND to kind.name) }.show(fm, TAG)
        }

        fun openAppSettings(context: Context, notifications: Boolean) {
            val intent = if (notifications && Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
