package com.sonia.etftogo.ui.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.sonia.etftogo.ai.AIText
import com.sonia.etftogo.ai.VoiceEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 語音記帳's ears (iPhone `VoiceRecognizer`): Taiwanese Mandarin speech to text with Android's [SpeechRecognizer], on the
 * phone whenever the phone can (the on-device recognizer, Android 12+, when it has zh-TW), otherwise through the phone's
 * system speech recognition service (on most phones Google's). The app never records the audio to a file, keeps it or
 * sends it to our server; only the words come back. One go stops when the person says 「說完了」, leaves the screen, or
 * after 30 seconds. The microphone permission is asked by the screen the first time the person taps to speak.
 *
 * Every call must be on the main thread (as [SpeechRecognizer] requires).
 */
class VoiceRecognizer(private val context: Context) {
    sealed interface State {
        data object Idle : State
        data object Listening : State
        /** 「說完了」 was pressed: no more audio, and the recognizer's last, final words are still on their way. */
        data object Finishing : State
        /** Speech can't be used: why, in the screen's words. */
        data class Blocked(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** What was heard so far (the screen shows it in a field the person may also type into). */
    var onHeard: (String) -> Unit = {}

    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop() }
    /** The final words did not come: stop waiting, and drop any that come later (they would overwrite typed words). */
    private val giveUp = Runnable {
        if (_state.value == State.Finishing) { session += 1; release(); _state.value = State.Idle }
    }
    /** Bumped on every start and cancel, so a late result of an earlier go is ignored. */
    private var session = 0
    /** Words heard in this go: a language error after them is not worth a second try. */
    private var heardAny = false

    companion object {
        /** Taiwan's Mandarin, with its words for money and dates (BCP 47, as RecognizerIntent.EXTRA_LANGUAGE takes it). */
        const val LANGUAGE = "zh-TW"
        /** One go listens at most this long; a sentence about one record is far shorter. */
        const val MAX_SECONDS = 30L

        /** Whether this phone can recognise speech at all (an on-device recognizer, or a recognition service). */
        fun available(context: Context): Boolean =
            SpeechRecognizer.isRecognitionAvailable(context) || onDeviceAvailable(context)

        private fun onDeviceAvailable(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }

    /** Listens (the screen has the microphone permission by now). `hints` are words to expect: the person's fund names and codes. */
    fun start(hints: List<String>) {
        if (_state.value == State.Listening || _state.value == State.Finishing) return
        if (!available(context)) { _state.value = State.Blocked(VoiceCopy.unavailable); return }
        begin(hints, onDevice = onDeviceAvailable(context))
    }

    /** 「說完了」: no more audio; the recognizer still delivers its last, final words. */
    fun stop() {
        if (_state.value != State.Listening) return
        handler.removeCallbacks(timeout)
        recognizer?.stopListening()
        _state.value = State.Finishing
        handler.removeCallbacks(giveUp)
        handler.postDelayed(giveUp, 3_000)
    }

    /** Leaving the screen: stop at once and drop whatever is still coming. */
    fun cancel() {
        session += 1
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(giveUp)
        release()
        if (_state.value == State.Listening || _state.value == State.Finishing) _state.value = State.Idle
    }

    /** The microphone was refused (the screen asks for it). */
    fun denied() { _state.value = State.Blocked(VoiceCopy.microphoneDenied) }

    private fun release() {
        recognizer?.let { runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
    }

    private fun intent(hints: List<String>): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // iPhone `contextualStrings` and `addsPunctuation` (Android 13+; a recognizer may ignore them).
            putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints.take(100)))
            putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        }
    }

    private fun begin(hints: List<String>, onDevice: Boolean) {
        release()
        val made = try {
            if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            else SpeechRecognizer.createSpeechRecognizer(context)
        } catch (_: Exception) {
            if (onDevice) return begin(hints, onDevice = false)
            _state.value = State.Blocked(VoiceCopy.failed); return
        }
        recognizer = made
        session += 1
        heardAny = false
        val go = session
        made.setRecognitionListener(listener(go, hints, onDevice))
        try {
            made.startListening(intent(hints))
        } catch (_: Exception) {
            release()
            _state.value = State.Blocked(VoiceCopy.failed)
            return
        }
        onHeard("")
        _state.value = State.Listening
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_SECONDS * 1000)
    }

    private fun heard(bundle: Bundle?, go: Int) {
        if (go != session) return
        val text = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (!text.isNullOrEmpty()) {
            heardAny = true
            onHeard(AIText.prefix(text, VoiceEntry.TRANSCRIPT_LIMIT))
        }
    }

    private fun done(go: Int) {
        if (go != session) return
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(giveUp)
        if (_state.value == State.Listening || _state.value == State.Finishing) _state.value = State.Idle
        release()
    }

    private fun listener(go: Int, hints: List<String>, onDevice: Boolean) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) = heard(partialResults, go)
        override fun onResults(results: Bundle?) { heard(results, go); done(go) }
        override fun onError(error: Int) {
            if (go != session) return
            val language = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            when {
                // The phone's own recognizer has no Taiwanese Mandarin (or not downloaded): the system service instead.
                onDevice && language && !heardAny -> { handler.removeCallbacks(timeout); begin(hints, onDevice = false) }
                error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { done(go); _state.value = State.Blocked(VoiceCopy.microphoneDenied) }
                !heardAny && (error == SpeechRecognizer.ERROR_AUDIO || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || language) ->
                    { done(go); _state.value = State.Blocked(if (language) VoiceCopy.unavailable else VoiceCopy.failed) }
                // Nothing heard, the network, the end of speech: the words so far stay, as on iPhone.
                else -> done(go)
            }
        }
    }
}

/** What the voice screen says when speech can't be used (iPhone `VoiceCopy`). Typing always works instead. */
object VoiceCopy {
    const val unavailable = "這支手機現在不能用語音辨識，可以直接打字。"
    const val microphoneDenied = "需要允許使用麥克風才能用說的記帳。可到手機的設定 › 應用程式 › 存股獸 打開，或直接打字。"
    const val failed = "麥克風現在不能用，請稍後再試，或直接打字。"
}
