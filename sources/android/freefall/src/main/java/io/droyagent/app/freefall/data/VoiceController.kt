package io.droyagent.app.freefall.data
import io.droyagent.app.freefall.FreefallLocale

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * On-device Android SpeechRecognizer and optional TextToSpeech helper.
 * Mirrors Freefall's Push-to-Talk microphone flow and opt-in spoken replies.
 */
class VoiceController(
    private val context: Context,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onRmsLevel: (Float) -> Unit,
    private val onError: (String) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    fun initTts() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.getDefault()
            }
        }
    }

    fun speak(text: String) {
        if (!ttsReady) {
            initTts()
            return
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "freefall_reply_${System.currentTimeMillis()}")
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun isSpeechAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(languageTag: String = "auto") {
        stopListening()
        if (!isSpeechAvailable()) {
            onError(FreefallLocale.text("此设备上不可用离线语音识别。", "On-device speech recognition is not available on this device."))
            return
        }
        val rec = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = rec
        rec.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    onRmsLevel(normalized)
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { onRmsLevel(0f) }
                override fun onError(error: Int) {
                    onRmsLevel(0f)
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> FreefallLocale.text("没有听清。请重试。", "Didn't catch that. Try again.")
                        SpeechRecognizer.ERROR_AUDIO -> FreefallLocale.text("音频录制错误。", "Audio recording error.")
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> FreefallLocale.text("按压说话需要麦克风权限。", "Microphone permission is needed for Push to Talk.")
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> FreefallLocale.text("语音服务不可用。", "Speech service unavailable.")
                        else -> FreefallLocale.text("语音识别已停止。", "Speech recognition stopped.")
                    }
                    onError(msg)
                }

                override fun onResults(results: Bundle?) {
                    onRmsLevel(0f)
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onFinalResult(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onPartialResult(text)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            },
        )
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (languageTag != "auto" && languageTag.isNotBlank()) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            }
        }
        runCatching { rec.startListening(intent) }.onFailure {
            onError(FreefallLocale.text("无法启动麦克风聆听。", "Could not start microphone listening."))
        }
    }

    fun stopListening() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.destroy()
        }
        recognizer = null
        onRmsLevel(0f)
    }

    fun release() {
        stopListening()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ttsReady = false
    }
}
