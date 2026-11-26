package com.umar.tailly.ui.voice

import android.net.NetworkCapabilities
import android.net.ConnectivityManager
import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionService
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
import com.umar.tailly.app
import kotlinx.coroutines.flow.first
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.VoiceReviewRowBinding
import com.umar.tailly.databinding.VoiceSheetBinding
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.Icons
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.breathe
import com.umar.tailly.ui.common.confirmHaptic
import com.umar.tailly.ui.common.staggerIn
import kotlinx.coroutines.launch
import java.time.LocalDate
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

    /**
     * ONLINE OR OFFLINE
     *
     * Online speech (the phone's speech service using the internet) is much better with names like
     * "Meezan" and with our accent. Offline speech (the model stored on the phone) works anywhere.
     * So: internet right now → online first, offline as the fallback. No internet → offline only.
     * If the online try fails with a network error, the sheet switches to offline by itself.
     */
    private var online = false

    /**
     * Where speech can be turned into text, best first: the phone's on-device model, its default speech
     * service, then every other speech service installed (some phones, e.g. many vivo/OPPO, ship with no
     * default set or a broken one). When one fails to start, the next is tried; when none works, Android's
     * own voice typing screen is the last resort.
     */
    private var sources: List<ComponentName?> = emptyList()
    private var sourceIndex = 0
    private var ready = false
    // The service never started. With words already heard (a restart after a pause), keep them.
    private val watchdog = Runnable {
        if (!ready && _b != null) { if (heard.isNotBlank()) finishWith(heard) else nextSource() }
    }

    private val systemDialog = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (_b == null) return@registerForActivityResult
        val options = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
        if (result.resultCode == android.app.Activity.RESULT_OK && options.isNotEmpty()) handleResults(options)
        else showError(getString(R.string.voice_error_body))
    }
    private var state = State.READY

    /*
     * LISTENING THROUGH PAUSES
     *
     * Android's speech recognizer stops by itself at the first pause. Thinking for two seconds in the
     * middle of "Rickshaw 300... and call Ali tomorrow" used to end the recording there.
     * Now each stop is only the end of a STRETCH: what was heard is kept in [said] and the recognizer is
     * started again straight away, until one of these happens:
     *   - the user taps Stop ([stopRequested]);
     *   - a whole stretch passes in silence after something was said (they have finished);
     *   - [MAX_RECORDING_MS] is reached.
     * [heard] is always everything so far: [said] plus the words of the stretch still coming in.
     */
    /** Everything heard in the stretches that have already ended. */
    private var said = ""
    /** The user tapped Stop: finish with what we have instead of listening on. */
    private var stopRequested = false
    /** When this recording began (all stretches together). */
    private var recordingStartedAt = 0L
    /** Stretches in a row that ended with nothing heard. */
    private var silentStretches = 0
    /** This stretch is a restart of the same recording (not the first one). */
    private var resumed = false
    /** Restarts refused in a row because the speech service was still busy with the last stretch. */
    private var busyRetries = 0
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
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = dp(24) }
        chrome.root.clipChildren = false
        chrome.sheetContent.clipChildren = false

        b.voiceCancel.setOnClickListener { dismiss() }
        // "Type instead": Home has no typing box any more, so this opens a blank New entry to fill in by hand
        b.voiceType.setOnClickListener {
            val home: Fragment? = parentFragment?.childFragmentManager?.primaryNavigationFragment
            findNavController().popBackStack()
            home?.view?.post { if (home.isAdded) com.umar.tailly.ui.common.Routes.addEntry(home) }
        }
        b.voiceMic.setOnClickListener {
            // Stop = "I'm done": the stretch in progress is finished and nothing more is recorded
            if (state == State.LISTENING) { stopRequested = true; recognizer?.stopListening() } else listen()
        }
        b.voiceAdd.setOnClickListener { addItems() }

        online = hasInternet()
        sources = findSources()
        onDevice = !online || sources.firstOrNull() == ON_DEVICE
        render(State.READY)
        if (sources.isEmpty() && systemDialogIntent() == null) {
            showError(getString(R.string.voice_error_unavailable))
        } else if (VoicePermission.hasMic(requireContext())) {
            // Read this person's account, category and people names first (a few ms), so the recognizer
            // hears them right from the first word
            viewLifecycleOwner.lifecycleScope.launch {
                bias = loadBias()
                if (_b != null && state == State.READY && recognizer == null) listen()
            }
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // ───────────── Listening ─────────────

    private suspend fun loadBias(): ArrayList<String> {
        val app = requireContext().app
        val names = runCatching {
            app.moneyRepository.activeAccounts.first().map { it.name } +
                app.moneyRepository.allCategories.first().filter { !it.isArchived }.map { it.name } +
                app.peopleRepository.activePeople.first().map { it.name }
        }.getOrDefault(emptyList())
        // The word fixer knows all of them, plus every bank and wallet Tailly knows ("amazon" → Meezan)
        vocab = VoiceWords.vocabulary(names + com.umar.tailly.ui.common.Providers.allNames() + COMMON_WORDS)
        // Recognizers take a limited list: names first (they matter most), then the common words
        return ArrayList((names + COMMON_WORDS).filter { it.isNotBlank() }.distinct().take(100))
    }

    private fun findSources(): List<ComponentName?> {
        val ctx = requireContext()
        val list = mutableListOf<ComponentName?>()
        // Tailly needs no internet: the phone.s own on-device model first, then the phone.s speech service
        // asked to stay offline (EXTRA_PREFER_OFFLINE: its downloaded language pack). Misheard names are fixed
        // afterwards on the phone by VoiceWords ("amazon" → Meezan).
        val hasOnDevice = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        // Every installed speech service by name, Google's first (the most reliable on most phones)
        val services = ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .mapNotNull { it.serviceInfo?.let { s -> ComponentName(s.packageName, s.name) } }
            .sortedByDescending { it.packageName.startsWith("com.google") }
            .take(4)
        if (online) {
            // Internet: the speech service first (it may use the internet, the most accurate),
            // the on-device model last as the fallback
            if (SpeechRecognizer.isRecognitionAvailable(ctx)) list += DEFAULT
            list += services
            if (hasOnDevice) list += ON_DEVICE
        } else {
            if (hasOnDevice) list += ON_DEVICE
            if (SpeechRecognizer.isRecognitionAvailable(ctx)) list += DEFAULT
            list += services
        }
        return list
    }

    /** True when the phone has a working internet connection right now. */
    private fun hasInternet(): Boolean = runCatching {
        val cm = requireContext().getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun systemDialogIntent(): Intent? {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language())
            .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_ready_hint))
        return i.takeIf { it.resolveActivity(requireContext().packageManager) != null }
    }

    /**
     * English as spoken in Pakistan and India ("en-IN": the accent, rupee amounts, Urdu words and names are heard
     * much better than with US English). US English when the speech service doesn't have it.
     */
    private var plainEnglish = false
    private fun language() = if (plainEnglish) "en-US" else "en-IN"

    /** Words this person actually uses: their accounts, categories and people, and common money words. */
    private var bias: ArrayList<String> = ArrayList(COMMON_WORDS)

    /** Words misheard speech is corrected towards: this person's names, known banks and wallets. */
    private var vocab: VoiceWords.Vocabulary = VoiceWords.vocabulary(com.umar.tailly.ui.common.Providers.allNames() + COMMON_WORDS)

    private fun createRecognizer(source: ComponentName?): SpeechRecognizer {
        val ctx = requireContext()
        onDevice = !online || source == ON_DEVICE
        return when {
            source == ON_DEVICE && Build.VERSION.SDK_INT >= 33 -> SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            source == DEFAULT || source == null -> SpeechRecognizer.createSpeechRecognizer(ctx)
            else -> SpeechRecognizer.createSpeechRecognizer(ctx, source)
        }
    }

    /** This speech service didn't work: try the next one, then Android's voice typing screen. */
    private fun nextSource() {
        stopRecognizer()
        sourceIndex++
        if (sourceIndex < sources.size) { listen(); return }
        val dialog = systemDialogIntent()
        if (dialog != null) {
            sourceIndex = 0
            render(State.READY)
            runCatching { systemDialog.launch(dialog) }.onFailure { showError(getString(R.string.voice_error_unavailable)) }
        } else {
            sourceIndex = 0
            showError(getString(R.string.voice_error_unavailable))
        }
    }

    /**
     * The recognizer stopped at a pause. Keep what it heard, then either listen on or finish.
     * A single stretch ended by Stop is handed to [handleResults] as before, so it still gets to choose
     * between the recognizer's guesses.
     */
    private fun endOfStretch(options: List<String>) {
        val finishing = stopRequested || recordingTooLong()
        if (said.isBlank() && finishing) { handleResults(options); return }

        val piece = VoiceWords.pick(options, vocab) { true } ?: options.firstOrNull()?.let { VoiceWords.fix(it, vocab) }.orEmpty()
        said = joinSpoken(said, piece)
        heard = said
        if (piece.isNotBlank()) silentStretches = 0
        busyRetries = 0
        _b?.voiceTranscript?.text = heard.ifBlank { getString(R.string.voice_ready_hint) }

        if (finishing) finishWith(heard) else listen(resume = true)
    }

    /** Everything is in: read it and show what will be added. */
    private fun finishWith(text: String) {
        heard = text
        items = SmartAddParser.parse(text, LocalDate.now())
        if (items.isEmpty()) showError(getString(R.string.voice_error_body)) else showReview()
    }

    private fun recordingTooLong() = SystemClock.elapsedRealtime() - recordingStartedAt > MAX_RECORDING_MS

    /** Two spoken pieces as one sentence. */
    private fun joinSpoken(first: String, second: String): String =
        listOf(first.trim(), second.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    private fun handleResults(options: List<String>) {
        val today = LocalDate.now()
        // Each guess with misheard names fixed ("amazon" → Meezan), then the one Tailly can read that uses most
        // of this person's words
        val best = VoiceWords.pick(options, vocab) { SmartAddParser.parse(it, today).isNotEmpty() }
            ?: VoiceWords.fix(heard, vocab)
        heard = best
        items = SmartAddParser.parse(best, today)
        if (items.isEmpty()) showError(getString(R.string.voice_error_body)) else showReview()
    }

    /** [resume] = start the next stretch of the same recording (keeps what was said so far). */
    private fun listen(resume: Boolean = false) {
        if (sourceIndex >= sources.size) { nextSource(); return }
        recognizer?.destroy()
        val r = runCatching { createRecognizer(sources[sourceIndex]) }.getOrElse { nextSource(); return }
        recognizer = r
        ready = false
        resumed = resume
        if (!resume) {
            busyRetries = 0
            said = ""
            heard = ""
            stopRequested = false
            silentStretches = 0
            recordingStartedAt = SystemClock.elapsedRealtime()
            items = emptyList()
            // Ready (124:4247) until the recognizer is actually listening
            render(State.READY)
        }

        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                ready = true
                ticker.removeCallbacks(watchdog)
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
                    // Shown already fixed, so "amazon" never appears for "Meezan". Earlier stretches stay in front.
                    val shown = joinSpoken(said, VoiceWords.fix(text, vocab))
                    heard = shown
                    _b?.voiceTranscript?.apply { this.text = shown; setTextColor(requireContext().getColor(R.color.text_primary)) }
                }
            }

            override fun onResults(results: Bundle?) {
                if (_b == null || recognizer !== r) return
                endOfStretch(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty())
            }

            override fun onError(error: Int) {
                if (_b == null || recognizer !== r) return
                ticker.removeCallbacks(watchdog)
                // This service doesn't have Pakistani/Indian English: same service again in US English
                if (!plainEnglish && heard.isBlank() && error in LANGUAGE_ERRORS) {
                    plainEnglish = true
                    stopRecognizer()
                    listen()
                    return
                }
                // The internet dropped or the server didn't answer: carry on with offline speech
                if (online && error in NETWORK_ERRORS) {
                    online = false
                    stopRecognizer()
                    sources = findSources()
                    sourceIndex = 0
                    if (heard.isNotBlank()) listen(resume = true) else listen()
                    return
                }
                // Restarted before the service had let go of the last stretch ("busy"): wait a moment, try again
                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && resumed && !stopRequested && busyRetries < MAX_BUSY_RETRIES) {
                    busyRetries++
                    ticker.postDelayed({ if (_b != null && recognizer === r) listen(resume = true) }, BUSY_RETRY_MS)
                    return
                }
                // Never started listening, or the service itself broke (no language, no server, busy...):
                // that's the service, not the speaker, so try the next one instead of "Didn't catch that"
                if ((!ready || error in BROKEN_ERRORS) && heard.isBlank()) {
                    nextSource()
                    return
                }
                // A stretch with no speech in it (the recognizer gave up waiting):
                if (error in SILENCE_ERRORS && !stopRequested) {
                    silentStretches++
                    // Nothing said at all yet: keep waiting a little longer before giving up
                    val stillWaiting = heard.isBlank() && silentStretches < MAX_SILENT_STARTS
                    if (stillWaiting && !recordingTooLong()) { listen(resume = true); return }
                    // Something was said, then silence: they have finished. Falls through to the review.
                }
                if (heard.isNotBlank()) {
                    items = SmartAddParser.parse(heard, LocalDate.now())
                    if (items.isNotEmpty()) { showReview(); return }
                }
                showError(getString(R.string.voice_error_body))
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language())
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, requireContext().packageName)
            // With internet the service may go online (more accurate); without, its offline speech only
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !online)
            // Don't cut off a pause mid-sentence ("Rickshaw... 300"): wait 2s of silence before finishing
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
        // Android 13+: hint the words this person uses, so "JazzCash", "HBL", "Ali" and "petrol" win over
        // sound-alikes ("jazz cash", "HPL", "Allie", "patrol")
        if (Build.VERSION.SDK_INT >= 33 && bias.isNotEmpty()) intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, bias)
        // Some services never answer at all: give each a few seconds to start listening
        ticker.postDelayed(watchdog, START_TIMEOUT_MS)
        runCatching { r.startListening(intent) }.onFailure { nextSource() }
    }

    private fun stopRecognizer() {
        ticker.removeCallbacks(tick)
        ticker.removeCallbacks(watchdog)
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
        // While listening the glow breathes slowly, so it's clear the mic is live
        if (listening && glowPulse == null) glowPulse = b.voiceMicGlow.breathe()
        else if (!listening) stopGlow()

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
        // What was heard arrives item by item (fade + rise, 35ms apart), with a "got it" tap in the hand
        b.voiceItems.staggerIn()
        b.voiceItems.confirmHaptic()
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
        val day = DateText.dayLabel(requireContext(), due, withYesterday = false, otherwise = DateText::weekday)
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

    private var glowPulse: android.animation.Animator? = null

    private fun stopGlow() {
        glowPulse?.cancel()
        glowPulse = null
        _b?.voiceMicGlow?.apply { scaleX = 1f; scaleY = 1f; alpha = 1f }
    }

    override fun onDestroyView() {
        stopGlow()
        stopRecognizer()
        super.onDestroyView()
        _b = null
    }

    companion object {
        private const val SEP = " · "
        /** Marks in [sources]: the phone's on-device model and its default speech service. */
        private val ON_DEVICE = ComponentName("tailly", "on-device")
        private val DEFAULT = ComponentName("tailly", "default")
        private const val START_TIMEOUT_MS = 5000L

        /** One recording, all its stretches together, never runs longer than this. */
        private const val MAX_RECORDING_MS = 60_000L

        /** SpeechRecognizer.ERROR_NETWORK_TIMEOUT (1), ERROR_NETWORK (2), ERROR_SERVER (4). */
        private val NETWORK_ERRORS = setOf(1, 2, 4)

        private const val MAX_BUSY_RETRIES = 2
        private const val BUSY_RETRY_MS = 300L

        /** With nothing said yet, how many silent stretches to sit through before "Didn't catch that". */
        private const val MAX_SILENT_STARTS = 2

        /** SpeechRecognizer.ERROR_SPEECH_TIMEOUT (6) and ERROR_NO_MATCH (7): it heard no words. */
        private val SILENCE_ERRORS = setOf(6, 7)
        /**
         * The service broke rather than not hearing anyone: network (1, 2), audio (3), server (4), client (5),
         * busy (8), no permission for the service (9), too many requests (10), server disconnected (11),
         * language not supported / unavailable (12, 13).
         */
        private val BROKEN_ERRORS = setOf(1, 2, 3, 4, 5, 8, 9, 10, 11, 12, 13)
        /** Language not supported (12) or not available (13). */
        private val LANGUAGE_ERRORS = setOf(12, 13)
        /** Money and task words that sound like others. */
        private val COMMON_WORDS = listOf(
            "rupees", "petrol", "rickshaw", "bykea", "careem", "uber", "lunch", "dinner", "breakfast", "chai", "groceries",
            "bill", "electricity", "internet", "recharge", "rent", "salary", "lent", "borrowed", "paid back", "got back",
            "transfer", "from", "tomorrow", "remind me", "call", "kharcha", "udhaar",
        )
    }
}
