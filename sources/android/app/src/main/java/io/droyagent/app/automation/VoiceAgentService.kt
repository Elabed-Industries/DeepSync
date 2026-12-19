package io.droyagent.app.automation

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.droyagent.app.R
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Optional speakerphone half-duplex voice loop prototype:
 * LISTENING -> RECORDING_SPEECH -> PROCESSING -> SPEAKING -> COOLDOWN -> LISTENING.
 *
 * Platform limitation: standard non-rooted Android blocks direct capture/injection
 * of GSM or third-party VoIP call audio streams (WhatsApp/IMO/Messenger). This service
 * uses VOICE_COMMUNICATION mic + AEC + NoiseSuppressor for speakerphone interaction only.
 */
class VoiceAgentService : Service(), TextToSpeech.OnInitListener {
    enum class LoopState { STOPPED, LISTENING, RECORDING_SPEECH, PROCESSING, SPEAKING, COOLDOWN }

    private val running = AtomicBoolean(false)
    private var audioThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    @Volatile private var loopState: LoopState = LoopState.STOPPED

    override fun onCreate() {
        super.onCreate()
        createChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    setLoopState(LoopState.SPEAKING)
                }

                override fun onDone(utteranceId: String?) {
                    enterCooldownThenListen()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    enterCooldownThenListen()
                }
            })
            ttsReady = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        val speakText = intent?.getStringExtra(EXTRA_SPEAK_TEXT)
        if (!speakText.isNullOrBlank()) {
            speak(speakText)
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            setLoopState(LoopState.STOPPED)
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundSafe(getString(R.string.native_voice_loop_listening))
        if (running.compareAndSet(false, true)) {
            setLoopState(LoopState.LISTENING)
            startVadLoop()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafe(content: String) {
        val notif = buildNotification(content)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun buildNotification(content: String): Notification {
        val stopIntent = Intent(this, VoiceAgentService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.native_voice_loop_title))
            .setContentText(content)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.native_agent_stop_action), stopPending)
            .build()
    }

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.native_voice_loop_title), NotificationManager.IMPORTANCE_LOW)
        )
    }

    @SuppressLint("MissingPermission")
    private fun startVadLoop() {
        audioThread = Thread {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = (minBuf.coerceAtLeast(2048)) * 2
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            }.getOrNull() ?: run {
                running.set(false)
                setLoopState(LoopState.STOPPED)
                stopSelf()
                return@Thread
            }

            audioRecord = recorder
            val sessionId = recorder.audioSessionId
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }

            val pcm = ShortArray(1024)
            var speechStartMs = 0L
            var lastVoiceMs = 0L
            recorder.startRecording()

            while (running.get()) {
                val read = recorder.read(pcm, 0, pcm.size)
                if (read <= 0) continue
                if (loopState == LoopState.SPEAKING || loopState == LoopState.COOLDOWN || loopState == LoopState.PROCESSING) {
                    continue
                }
                val rms = computeRms(pcm, read)
                val now = System.currentTimeMillis()
                if (rms >= SPEECH_RMS_THRESHOLD) {
                    if (loopState != LoopState.RECORDING_SPEECH) {
                        speechStartMs = now
                        setLoopState(LoopState.RECORDING_SPEECH)
                    }
                    lastVoiceMs = now
                } else if (loopState == LoopState.RECORDING_SPEECH && (now - lastVoiceMs) >= SILENCE_TIMEOUT_MS) {
                    val durationMs = lastVoiceMs - speechStartMs
                    if (durationMs >= MIN_SPEECH_MS) {
                        setLoopState(LoopState.PROCESSING)
                        onSpeechSegmentDetected(durationMs)
                    } else {
                        setLoopState(LoopState.LISTENING)
                    }
                }
            }
            releaseAudio()
        }.apply {
            name = "droy-voice-vad"
            start()
        }
    }

    private fun onSpeechSegmentDetected(durationMs: Long) {
        sendBroadcast(Intent(ACTION_VOICE_EVENT).apply {
            setPackage(packageName)
            putExtra("state", "speech_detected")
            putExtra("durationMs", durationMs)
        })
        // Without a live external STT engine configured for this raw segment, return to LISTENING cleanly.
        enterCooldownThenListen()
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        setLoopState(LoopState.SPEAKING)
        tts?.speak(text.take(800), TextToSpeech.QUEUE_FLUSH, null, "droy_utt_${System.currentTimeMillis()}")
    }

    private fun enterCooldownThenListen() {
        setLoopState(LoopState.COOLDOWN)
        Thread {
            runCatching { Thread.sleep(ECHO_COOLDOWN_MS) }
            if (running.get()) setLoopState(LoopState.LISTENING)
        }.start()
    }

    private fun setLoopState(next: LoopState) {
        loopState = next
        currentState = next
        sendBroadcast(Intent(ACTION_VOICE_EVENT).apply {
            setPackage(packageName)
            putExtra("state", next.name.lowercase(Locale.ROOT))
        })
    }

    private fun computeRms(samples: ShortArray, count: Int): Double {
        var sum = 0.0
        for (i in 0 until count) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / count.coerceAtLeast(1))
    }

    private fun releaseAudio() {
        runCatching { aec?.release() }; aec = null
        runCatching { ns?.release() }; ns = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
    }

    private fun shutdown() {
        running.set(false)
        audioThread?.interrupt()
        audioThread = null
        releaseAudio()
        runCatching { tts?.stop() }
        setLoopState(LoopState.STOPPED)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shutdown()
        runCatching { tts?.shutdown() }
        tts = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "droy_voice_loop"
        private const val NOTIF_ID = 4108
        private const val SAMPLE_RATE = 16_000
        private const val SPEECH_RMS_THRESHOLD = 950.0
        private const val SILENCE_TIMEOUT_MS = 1_200L
        private const val MIN_SPEECH_MS = 400L
        private const val ECHO_COOLDOWN_MS = 600L

        const val ACTION_STOP = "io.droyagent.app.VOICE_LOOP_STOP"
        const val ACTION_VOICE_EVENT = "io.droyagent.app.VOICE_LOOP_EVENT"
        const val EXTRA_SPEAK_TEXT = "speak_text"

        @Volatile var currentState: LoopState = LoopState.STOPPED
            private set

        fun start(context: Context) {
            context.startForegroundService(Intent(context, VoiceAgentService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, VoiceAgentService::class.java).apply { action = ACTION_STOP })
        }

        fun speak(context: Context, text: String) {
            context.startService(Intent(context, VoiceAgentService::class.java).apply {
                putExtra(EXTRA_SPEAK_TEXT, text)
            })
        }
    }
}
