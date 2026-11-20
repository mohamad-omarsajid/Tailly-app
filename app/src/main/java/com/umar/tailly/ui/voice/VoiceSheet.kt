package com.umar.tailly.ui.voice

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.VoiceReviewRowBinding
import com.umar.tailly.databinding.VoiceSheetBinding
import com.umar.tailly.ui.common.Icons
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaillySheet
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * VoiceSheet (Figma 124:4687): speak an entry or a task.
 *   listening (125:4539) → review "Here's what I got" (125:4754) → Add opens each pre-filled sheet
 *   listening → "Didn't catch that" (253:11671): mic retries, keyboard types instead.
 * Uses Android's SpeechRecognizer, on-device when the phone has it (badge "On device"),
 * otherwise the phone's speech service (badge "Online" + a one-line note).
 * Nothing saves here (PLAN.md "Nothing saves until you tap Save").
 */
class VoiceSheet : TaillySheet() {

    private enum class State { READY, LISTENING, REVIEW, ERROR }

    private var _b: VoiceSheetBinding? = null
    private val b get() = _b!!

    private var recognizer: SpeechRecognizer? = null
    private var onDevice = false
    private var triedOnDevice = false
    private var state = State.READY
    private var heard = ""
    private var items: List<SmartItem> = emptyList()
    private var startedAt = 0L
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val s = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
            _b?.voiceTimerText?.text = getString(R.string.voice_timer, s / 60, s % 60)
            ticker.postDelayed(this, 500)
        }
    }

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else showError(getString(R.string.voice_error_body))
    }

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        VoiceSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        showHeader = false
        // Figma: 12 above the grabber (chrome has 8) and 20 below it (chrome has 16) → 24 here
        chrome.root.setBackgroundResource(R.drawable.voice_sheet_bg)
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = (24 * resources.displayMetrics.density).toInt() }
        chrome.root.clipChildren = false
        chrome.sheetContent.clipChildren = false

        b.voiceCancel.setOnClickListener { dismiss() }
        b.voiceType.setOnClickListener {
            val text = heard
            dismiss()
            SmartAdd.focusTyping(text)
        }
        b.voiceMic.setOnClickListener {
            if (state == State.LISTENING) recognizer?.stopListening() else listen()
        }
        b.voiceAdd.setOnClickListener { addItems() }

        onDevice = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(requireContext())
        render(State.READY)
        if (!SpeechRecognizer.isRecognitionAvailable(requireContext()) && !onDevice) {
            showError(getString(R.string.voice_error_unavailable))
        } else if (VoicePermission.hasMic(requireContext())) {
            listen()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // ───────────── Listening ─────────────

    private fun createRecognizer(): SpeechRecognizer {
        val ctx = requireContext()
        if (!triedOnDevice && Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) {
            onDevice = true
            return SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        }
        onDevice = false
        return SpeechRecognizer.createSpeechRecognizer(ctx)
    }

    private fun listen() {
        recognizer?.destroy()
        val r = createRecognizer()
        recognizer = r
        heard = ""
        items = emptyList()
        // Ready (124:4247) until the recognizer is actually listening
        render(State.READY)

        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (_b != null && state == State.READY) render(State.LISTENING)
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                // Roughly -2 (silence) .. 10 (loud)
                _b?.voiceWave?.level = (rmsdB + 2f) / 12f
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { _b?.voiceWave?.level = 0f }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank() && state == State.LISTENING) {
                    heard = text
                    _b?.voiceTranscript?.apply { this.text = text; setTextColor(requireContext().getColor(R.color.text_primary)) }
                }
            }

            override fun onResults(results: Bundle?) {
                val options = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val today = LocalDate.now()
                // Take the first alternative Tailly can read
                val best = options.firstOrNull { SmartAddParser.parse(it, today).isNotEmpty() }
                    ?: options.firstOrNull() ?: heard
                heard = best
                items = SmartAddParser.parse(best, today)
                if (items.isEmpty()) showError(getString(R.string.voice_error_body)) else showReview()
            }

            override fun onError(error: Int) {
                if (_b == null) return
                // The on-device model may lack the language: fall back to the phone's speech service once
                if (onDevice && !triedOnDevice && error in FALLBACK_ERRORS) {
                    triedOnDevice = true
                    listen()
                    return
                }
                if (error == SpeechRecognizer.ERROR_CLIENT && state != State.LISTENING) return
                if (heard.isNotBlank()) {
                    items = SmartAddParser.parse(heard, LocalDate.now())
                    if (items.isNotEmpty()) { showReview(); return }
                }
                showError(getString(R.string.voice_error_body))
            }
        })

        val language = Locale.getDefault().takeIf { it.language == "en" }?.toLanguageTag() ?: "en-US"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, requireContext().packageName)
        r.startListening(intent)
    }

    private fun stopRecognizer() {
        ticker.removeCallbacks(tick)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    // ───────────── States ─────────────

    private fun render(newState: State) {
        state = newState
        val ctx = requireContext()
        val listening = newState == State.LISTENING
        b.voiceTitle.setText(
            when (newState) {
                State.READY -> R.string.voice_ready_title
                State.LISTENING -> R.string.voice_listening
                State.REVIEW -> R.string.voice_review_title
                State.ERROR -> R.string.voice_error_title
            },
        )
        b.voiceTitle.setTextColor(ctx.getColor(if (newState == State.ERROR) R.color.status_error_text else R.color.text_primary))
        b.voiceTimer.isVisible = listening
        if (listening) {
            startedAt = SystemClock.elapsedRealtime()
            ticker.removeCallbacks(tick)
            ticker.post(tick)
        } else ticker.removeCallbacks(tick)

        b.voiceBadgeIcon.setImageResource(if (onDevice) R.drawable.ic_lock else R.drawable.ic_wifi_high)
        b.voiceBadgeText.setText(if (onDevice) R.string.voice_on_device else R.string.voice_online)
        b.voiceNote.isVisible = !onDevice && newState != State.REVIEW

        // Body: ready = hint (body/lg secondary); listening = live transcript (heading/h4); else body/md secondary
        when (newState) {
            State.READY -> {
                b.voiceTranscript.setTextAppearance(R.style.TextAppearance_Tailly_BodyLg)
                b.voiceTranscript.setLineHeightCompat(22)
                b.voiceTranscript.text = getString(R.string.voice_ready_hint)
                b.voiceTranscript.setTextColor(ctx.getColor(R.color.text_secondary))
            }
            State.LISTENING -> {
                b.voiceTranscript.setTextAppearance(R.style.TextAppearance_Tailly_HeadingH4)
                b.voiceTranscript.setLineHeightCompat(24)
                b.voiceTranscript.text = heard.ifBlank { getString(R.string.voice_ready_hint) }
                b.voiceTranscript.setTextColor(ctx.getColor(if (heard.isBlank()) R.color.text_tertiary else R.color.text_primary))
            }
            else -> {
                b.voiceTranscript.setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
                b.voiceTranscript.setLineHeightCompat(20)
                b.voiceTranscript.setTextColor(ctx.getColor(R.color.text_secondary))
            }
        }
        b.voiceWillAdd.isVisible = newState == State.REVIEW
        b.voiceItems.isVisible = newState == State.REVIEW
        b.voiceWave.isVisible = newState != State.REVIEW
        b.voiceWave.listening = listening

        // Mic: stop with a stronger glow while listening, mic otherwise
        b.voiceMic.setImageResource(if (listening) R.drawable.ic_stop_fill else R.drawable.ic_microphone)
        b.voiceMic.contentDescription = getString(if (listening) R.string.voice_stop else R.string.voice_speak_again)
        b.voiceMicGlow.setBackgroundResource(if (listening) R.drawable.voice_mic_glow_strong else R.drawable.voice_mic_glow)

        b.voiceType.isVisible = newState != State.REVIEW
        b.voiceAdd.isVisible = newState == State.REVIEW
    }

    private fun android.widget.TextView.setLineHeightCompat(sp: Int) {
        if (Build.VERSION.SDK_INT >= 28) lineHeight = (sp * resources.displayMetrics.scaledDensity).toInt()
    }

    private fun showError(message: String) {
        if (_b == null) return
        stopRecognizer()
        render(State.ERROR)
        b.voiceTranscript.text = message
    }

    private fun showReview() {
        if (_b == null) return
        stopRecognizer()
        render(State.REVIEW)
        b.voiceTranscript.text = heard
        b.voiceAdd.text = if (items.size == 1) getString(R.string.voice_add_one) else getString(R.string.voice_add_items, items.size)
        b.voiceItems.removeAllViews()
        val ctx = requireContext()
        items.forEach { item ->
            val row = VoiceReviewRowBinding.inflate(layoutInflater, b.voiceItems, false)
            b.voiceItems.addView(row.root)
            when (item) {
                is SmartItem.TaskItem -> {
                    row.rowIcon.setImageResource(R.drawable.ic_check_square)
                    row.rowTitle.text = item.title
                    row.rowMeta.text = listOfNotNull(getString(R.string.voice_meta_task), whenText(item)).joinToString(SEP)
                    row.rowAmount.text = ""
                }
                is SmartItem.Money -> {
                    row.rowTitle.text = item.title ?: item.categoryHint ?: getString(R.string.voice_untitled_entry)
                    val amount = MoneyFormat.withCode(MoneyFormat.amount(item.amountPaisa))
                    row.rowAmount.text = getString(if (item.type.balanceSign > 0) R.string.money_in else if (item.type.balanceSign < 0) R.string.money_out else R.string.money_plain, amount)
                    row.rowIcon.setImageResource(iconFor(item.type, item.categoryHint))
                    row.rowMeta.text = typeName(item.type)
                    // Names of the category and account Tailly found
                    viewLifecycleOwner.lifecycleScope.launch {
                        val ids = SmartAdd.resolve(ctx, item)
                        val category = ids.categoryName ?: item.categoryHint.takeIf { ids.categoryId != -1L }
                        row.rowMeta.text = listOfNotNull(typeName(item.type), category, ids.accountName).joinToString(SEP)
                        row.rowIcon.setImageResource(iconFor(item.type, ids.categoryName ?: item.categoryHint))
                    }
                }
            }
        }
    }

    /** Figma's review row uses the bus for Transport. */
    private fun iconFor(type: EntryType, category: String?): Int =
        if (category.equals("transport", ignoreCase = true)) R.drawable.ic_bus else Icons.forEntry(type, category)

    private fun typeName(type: EntryType) = getString(
        when (type) {
            EntryType.INCOME -> R.string.voice_type_income
            EntryType.EXPENSE -> R.string.voice_type_expense
            EntryType.LENT -> R.string.voice_type_lent
            EntryType.BORROWED -> R.string.voice_type_borrowed
            EntryType.GOT_BACK -> R.string.voice_type_got_back
            EntryType.PAID_BACK -> R.string.voice_type_paid_back
            else -> R.string.voice_type_transfer
        },
    )

    /** "Tomorrow, 10:00", "Today", "Fri 13 Nov". */
    private fun whenText(item: SmartItem.TaskItem): String? {
        val due = item.due ?: return null
        val today = LocalDate.now()
        val day = when (due) {
            today -> getString(R.string.voice_today)
            today.plusDays(1) -> getString(R.string.voice_tomorrow)
            else -> due.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
        }
        val time = item.timeMinutes?.let { String.format(Locale.US, "%d:%02d", it / 60, it % 60) }
        return listOfNotNull(day, time).joinToString(", ")
    }

    private fun addItems() {
        val list = items
        if (list.isEmpty()) return
        // Home is the fragment under this dialog; open the sheets from there once this one is gone
        val home: Fragment? = parentFragment?.childFragmentManager?.primaryNavigationFragment
        findNavController().popBackStack()
        val view = home?.view ?: return
        view.post { if (home.isAdded) SmartAdd.open(home, list, fromVoice = true) }
    }

    override fun onDestroyView() {
        stopRecognizer()
        super.onDestroyView()
        _b = null
    }

    companion object {
        private const val SEP = " · "
        /** ERROR_LANGUAGE_NOT_SUPPORTED (12), ERROR_LANGUAGE_UNAVAILABLE (13), ERROR_SERVER_DISCONNECTED (11). */
        private val FALLBACK_ERRORS = setOf(11, 12, 13)
    }
}
