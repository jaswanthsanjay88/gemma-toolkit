package com.gemmatoolkit.core.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.gemmatoolkit.core.model.ToolkitPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SpeechService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: ToolkitPrefs
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pendingQueue = mutableListOf<Pair<String, Int>>()

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            applyPreferences()
            pendingQueue.forEach { (text, mode) ->
                tts?.speak(text, mode, null, "gt_${System.nanoTime()}")
            }
            pendingQueue.clear()
        }
    }

    fun applyPreferences() {
        val engine = tts ?: return
        engine.setSpeechRate(prefs.getSpeechRate())
        val langTag = prefs.getSpeechLanguageTag()
        engine.language = if (langTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(langTag)
    }

    fun warmUpTts() {
        if (tts == null) {
            tts = TextToSpeech(context, this)
        }
    }

    fun speak(text: String) {
        speakInternal(text, TextToSpeech.QUEUE_FLUSH)
    }

    fun speakQueued(text: String, flushFirst: Boolean = false) {
        speakInternal(text, if (flushFirst) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD)
    }

    private fun speakInternal(text: String, mode: Int) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (tts == null) {
            if (mode == TextToSpeech.QUEUE_FLUSH) pendingQueue.clear()
            pendingQueue.add(clean to mode)
            tts = TextToSpeech(context, this)
            return
        }
        if (!ttsReady) {
            if (mode == TextToSpeech.QUEUE_FLUSH) pendingQueue.clear()
            pendingQueue.add(clean to mode)
            return
        }
        tts?.speak(clean, mode, null, "gt_${System.nanoTime()}")
    }

    fun stopSpeaking() {
        pendingQueue.clear()
        runCatching { tts?.stop() }
    }

    fun shutdownTts() {
        pendingQueue.clear()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
    }

    fun createRecognizer(
        onListeningChanged: (Boolean) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition isn't available on this device.")
            return null
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { onListeningChanged(false) }
            override fun onError(error: Int) {
                onListeningChanged(false)
                onError("Didn't catch that. Try again.")
            }
            override fun onResults(results: Bundle?) {
                onListeningChanged(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (text.isNotEmpty()) onResult(text)
                else onError("Didn't hear anything. Try again.")
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        return recognizer
    }

    fun buildListenIntent(prompt: String = "Speak now"): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            val langTag = prefs.getSpeechLanguageTag()
            if (langTag.isNotBlank()) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            }
        }
}

/**
 * Buffers streaming LLM tokens and emits complete sentences as soon as punctuation arrives
 * so TTS starts speaking immediately instead of waiting for the entire response.
 */
class StreamingSentenceSpeaker(
    private val speechService: SpeechService,
    private val onFirstSentenceDispatched: () -> Unit = {}
) {
    private val buffer = StringBuilder()
    private var dispatchedAny = false

    fun append(delta: String) {
        buffer.append(delta)
        drain(force = false)
    }

    fun finish() {
        drain(force = true)
    }

    private fun drain(force: Boolean) {
        while (true) {
            val content = buffer.toString()
            if (content.isBlank()) {
                buffer.clear()
                return
            }
            val splitIdx = findSentenceEnd(content)
            if (splitIdx >= 0) {
                val sentence = content.substring(0, splitIdx + 1).trim()
                buffer.delete(0, splitIdx + 1)
                emit(sentence)
            } else if (force) {
                val tail = content.trim()
                buffer.clear()
                emit(tail)
                return
            } else {
                return
            }
        }
    }

    private fun emit(sentence: String) {
        if (sentence.isEmpty()) return
        val isFirst = !dispatchedAny
        dispatchedAny = true
        speechService.speakQueued(sentence, flushFirst = isFirst)
        if (isFirst) onFirstSentenceDispatched()
    }

    private fun findSentenceEnd(text: String): Int {
        for (i in text.indices) {
            val ch = text[i]
            if (ch == '\n' || ch == '!' || ch == '?') {
                if (i >= 4) return i
            } else if (ch == '.') {
                val next = text.getOrNull(i + 1)
                if (i >= 6 && (next == ' ' || next == '\n')) {
                    return i
                }
            }
        }
        return -1
    }
}
