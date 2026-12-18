package com.example.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.model.AssistantLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val TAG = "VoiceAssistantManager"

sealed interface VoiceState {
    data object Idle : VoiceState
    data class Listening(val rmsLevel: Float = 0f, val partialText: String = "") : VoiceState
    data class WakeWordStandby(val statusText: String = "Say \"Hey AzK\"") : VoiceState
    data class Error(val message: String) : VoiceState
}

class VoiceAssistantManager(
    private val context: Context,
    private val onRecognizedCommand: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var wakeModeActive = false
    private var currentLanguage: AssistantLanguage = AssistantLanguage.AUTO
    private var currentSpeechRate: Float = 1.0f

    private val _voiceState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    val isSpeechRecognitionAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    fun initTts() {
        if (textToSpeech != null) return
        textToSpeech = TextToSpeech(appContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (!ttsReady) {
                Log.w(TAG, "TextToSpeech initialization failed with status=$status")
            }
        }
    }

    fun updateSpeechRate(rate: Float) {
        currentSpeechRate = rate.coerceIn(0.6f, 1.5f)
        textToSpeech?.setSpeechRate(currentSpeechRate)
    }

    fun speak(text: String, language: AssistantLanguage) {
        val cleanText = text
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*#`_]"), "")
            .trim()
        if (cleanText.isBlank()) return

        if (textToSpeech == null) {
            initTts()
        }
        val tts = textToSpeech ?: return
        if (!ttsReady) return

        val targetLang = if (language == AssistantLanguage.AUTO) {
            AssistantLanguage.detectFromText(cleanText)
        } else language

        val locale = Locale.forLanguageTag(targetLang.bcp47Tag)
        val langResult = tts.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US)
        }
        tts.setSpeechRate(currentSpeechRate)
        _isSpeaking.value = true
        tts.speak(cleanText.take(1600), TextToSpeech.QUEUE_FLUSH, null, "azk_tts_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        textToSpeech?.stop()
        _isSpeaking.value = false
    }

    fun startSingleCommandListening(language: AssistantLanguage) {
        if (!hasAudioPermission()) {
            _voiceState.value = VoiceState.Error("Microphone permission is required for voice commands.")
            return
        }
        if (!isSpeechRecognitionAvailable) {
            _voiceState.value = VoiceState.Error("Speech recognition service is unavailable on this device.")
            return
        }
        wakeModeActive = false
        currentLanguage = language
        startRecognizerInternal(isWakeCycle = false)
    }

    fun setWakeWordMode(enabled: Boolean, language: AssistantLanguage) {
        currentLanguage = language
        if (!enabled) {
            wakeModeActive = false
            stopListening()
            return
        }
        if (!hasAudioPermission() || !isSpeechRecognitionAvailable) {
            wakeModeActive = false
            return
        }
        wakeModeActive = true
        startRecognizerInternal(isWakeCycle = true)
    }

    fun stopListening() {
        wakeModeActive = false
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            _voiceState.value = VoiceState.Idle
        }
    }

    private fun startRecognizerInternal(isWakeCycle: Boolean) {
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                    setRecognitionListener(createListener(isWakeCycle))
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguage.bcp47Tag)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                _voiceState.value = if (isWakeCycle) {
                    VoiceState.WakeWordStandby("Listening for \"Hey AzK\"…")
                } else {
                    VoiceState.Listening(rmsLevel = 0f, partialText = "")
                }
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start speech recognition", e)
                _voiceState.value = VoiceState.Error(e.localizedMessage ?: "Microphone error")
            }
        }
    }

    private fun createListener(isWakeCycle: Boolean): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!isWakeCycle) {
                _voiceState.value = VoiceState.Listening(rmsLevel = 0.1f, partialText = "")
            }
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            if (!isWakeCycle) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                val currentPartial = (_voiceState.value as? VoiceState.Listening)?.partialText.orEmpty()
                _voiceState.value = VoiceState.Listening(rmsLevel = normalized, partialText = currentPartial)
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            if (isWakeCycle && wakeModeActive) {
                // Restart wake cycle gracefully after brief pause
                mainHandler.postDelayed({
                    if (wakeModeActive) startRecognizerInternal(isWakeCycle = true)
                }, 600L)
            } else {
                val message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic to try again."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                    else -> "Voice recognition interrupted (code $error)."
                }
                _voiceState.value = VoiceState.Error(message)
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val transcript = matches.firstOrNull()?.trim().orEmpty()
            if (isWakeCycle) {
                handleWakeTranscript(transcript)
            } else {
                _voiceState.value = VoiceState.Idle
                if (transcript.isNotBlank()) {
                    onRecognizedCommand(transcript)
                }
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isBlank()) return

            if (isWakeCycle) {
                val lower = partial.lowercase()
                if (matchesWakePhrase(lower)) {
                    _voiceState.value = VoiceState.WakeWordStandby("Wake word detected!")
                }
            } else {
                val currentRms = (_voiceState.value as? VoiceState.Listening)?.rmsLevel ?: 0.2f
                _voiceState.value = VoiceState.Listening(rmsLevel = currentRms, partialText = partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleWakeTranscript(transcript: String) {
        val lower = transcript.lowercase()
        if (matchesWakePhrase(lower)) {
            val stripped = stripWakePhrase(transcript)
            if (stripped.isNotBlank()) {
                onRecognizedCommand(stripped)
            } else {
                // Switch to active command listening once wake phrase is heard
                startRecognizerInternal(isWakeCycle = false)
                return
            }
        }
        if (wakeModeActive) {
            mainHandler.postDelayed({
                if (wakeModeActive) startRecognizerInternal(isWakeCycle = true)
            }, 500L)
        } else {
            _voiceState.value = VoiceState.Idle
        }
    }

    private fun matchesWakePhrase(lower: String): Boolean {
        return lower.contains("hey azk") ||
            lower.contains("hey ask") ||
            lower.contains("hey az") ||
            lower.contains("hi azk") ||
            lower.contains("ok azk") ||
            lower.startsWith("azk ")
    }

    private fun stripWakePhrase(transcript: String): String {
        return transcript
            .replace(Regex("(?i)^\\s*(hey|hi|ok|okay)?\\s*(azk|ask|az)\\s*,?\\s*"), "")
            .trim()
    }

    fun clearError() {
        if (_voiceState.value is VoiceState.Error) {
            _voiceState.value = VoiceState.Idle
        }
    }

    fun destroy() {
        wakeModeActive = false
        mainHandler.post {
            try {
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            speechRecognizer = null
        }
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
    }
}
