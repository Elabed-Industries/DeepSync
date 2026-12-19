package io.droyagent.app.freefall.data
import android.content.Context
import io.droyagent.app.freefall.core.CaptureMode
import io.droyagent.app.freefall.core.CursorSpeed
import io.droyagent.app.freefall.core.Disclosure
import io.droyagent.app.freefall.core.FreefallConstants
import io.droyagent.app.freefall.core.FreefallJson
import io.droyagent.app.freefall.core.InputMode
import io.droyagent.app.freefall.core.ModelPicksFile
import io.droyagent.app.freefall.core.PointerTolerance
import io.droyagent.app.freefall.core.TaskRecord
import kotlinx.serialization.encodeToString
import java.io.File

data class PersistedSettings(
    val onboarded: Boolean = false,
    val mode: InputMode = InputMode.BACKGROUND,
    val brainUrl: String = FreefallConstants.DEFAULT_BRAIN_URL,
    val autoConnectBrain: Boolean = false,
    val provider: String = "Demo",
    val model: String = "demo",
    val driveConsent: Boolean = false,
    val confirmRisky: Boolean = true,
    val countdownSec: Int = 5,
    val showBuddy: Boolean = true,
    val followPointer: Boolean = true,
    val speed: Float = 0.5f,
    val drawingOn: Boolean = true,
    val drawingsVisible: Boolean = true,
    val cursorSpeed: CursorSpeed = CursorSpeed.NORMAL,
    val captureMode: CaptureMode = CaptureMode.SCREEN,
    val privateApp: String = "",
    val pointerTolerance: PointerTolerance = PointerTolerance.STANDARD,
    val speakReplies: Boolean = false,
    val voiceStaysLocal: Boolean = false,
    val localSpeechModelId: String = "parakeet:v3",
    val sttLanguage: String = "auto",
    val liveProvider: String = FreefallConstants.LIVE_DEFAULT_PROVIDER,
    val memoryEnabled: Boolean = true,
    val appNotesEnabled: Boolean = true,
    val talkShortcutLabel: String = "Volume Up Hold / Mic Button",
    val acceptedRecipients: Set<String>? = null,
    val localBaseUrl: String = "",
    val biometricProtectSafetyChecks: Boolean = true,
    val biometricProtectModels: Boolean = true,
    val biometricProtectAppNotes: Boolean = true,
)

class FreefallStorage(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val historyFile = File(context.filesDir, "history.json")
    private val legacyAppNotesFile = File(context.filesDir, "app_notes.json")
    private val encryptedAppNotesFile = File(context.filesDir, "app_notes.enc")
    private val keyVault = KeyVault(context)

    fun loadModelPicks(): ModelPicksFile = runCatching {
        context.assets.open("model_picks.json").bufferedReader().use { reader ->
            FreefallJson.decodeFromString<ModelPicksFile>(reader.readText())
        }
    }.getOrElse { ModelPicksFile() }

    fun loadSettings(): PersistedSettings {
        val hasAccepted = prefs.getBoolean(KEY_CONSENT_SET_EXISTS, false)
        val acceptedSet = if (hasAccepted) {
            prefs.getStringSet(KEY_CONSENT_RECIPIENTS, emptySet())?.toSet().orEmpty()
        } else {
            null
        }
        return PersistedSettings(
            onboarded = prefs.getBoolean("onboarded", false),
            mode = InputMode.fromWire(prefs.getString("mode", InputMode.BACKGROUND.wireName)),
            brainUrl = prefs.getString("brainUrl", FreefallConstants.DEFAULT_BRAIN_URL) ?: FreefallConstants.DEFAULT_BRAIN_URL,
            autoConnectBrain = prefs.getBoolean("autoConnectBrain", false),
            provider = prefs.getString("provider", "Demo") ?: "Demo",
            model = prefs.getString("model", "demo") ?: "demo",
            driveConsent = prefs.getBoolean("driveConsent", false),
            confirmRisky = prefs.getBoolean("confirmRisky", true),
            countdownSec = prefs.getInt("countdownSec", 5).coerceIn(1, 10),
            showBuddy = prefs.getBoolean("showBuddy", true),
            followPointer = prefs.getBoolean("followPointer", true),
            speed = prefs.getFloat("speed", 0.5f).coerceIn(0f, 1f),
            drawingOn = prefs.getBoolean("drawingOn", true),
            drawingsVisible = prefs.getBoolean("drawingsVisible", true),
            cursorSpeed = runCatching {
                CursorSpeed.valueOf(prefs.getString("cursorSpeed", CursorSpeed.NORMAL.name) ?: CursorSpeed.NORMAL.name)
            }.getOrDefault(CursorSpeed.NORMAL),
            captureMode = CaptureMode.fromWire(prefs.getString("captureMode", CaptureMode.SCREEN.wireName)),
            privateApp = prefs.getString("privateApp", "") ?: "",
            pointerTolerance = runCatching {
                PointerTolerance.valueOf(
                    prefs.getString("pointerTolerance", PointerTolerance.STANDARD.name) ?: PointerTolerance.STANDARD.name,
                )
            }.getOrDefault(PointerTolerance.STANDARD),
            speakReplies = prefs.getBoolean("speakReplies", false),
            voiceStaysLocal = prefs.getBoolean("voiceStaysLocal", false),
            localSpeechModelId = prefs.getString("localSpeechModelId", "parakeet:v3") ?: "parakeet:v3",
            sttLanguage = prefs.getString("sttLanguage", "auto") ?: "auto",
            liveProvider = prefs.getString("liveProvider", FreefallConstants.LIVE_DEFAULT_PROVIDER)
                ?: FreefallConstants.LIVE_DEFAULT_PROVIDER,
            memoryEnabled = prefs.getBoolean("memoryEnabled", true),
            appNotesEnabled = prefs.getBoolean("appNotesEnabled", true),
            talkShortcutLabel = prefs.getString("talkShortcutLabel", "Hold Mic button") ?: "Hold Mic button",
            acceptedRecipients = acceptedSet,
            localBaseUrl = prefs.getString("localBaseUrl", "") ?: "",
            biometricProtectSafetyChecks = prefs.getBoolean("biometricProtectSafetyChecks", true),
            biometricProtectModels = prefs.getBoolean("biometricProtectModels", true),
            biometricProtectAppNotes = prefs.getBoolean("biometricProtectAppNotes", true),
        )
    }

    fun saveSettings(s: PersistedSettings) {
        prefs.edit().apply {
            putBoolean("onboarded", s.onboarded)
            putString("mode", s.mode.wireName)
            putString("brainUrl", s.brainUrl)
            putBoolean("autoConnectBrain", s.autoConnectBrain)
            putString("provider", s.provider)
            putString("model", s.model)
            putBoolean("driveConsent", s.driveConsent)
            putBoolean("confirmRisky", s.confirmRisky)
            putInt("countdownSec", s.countdownSec.coerceIn(1, 10))
            putBoolean("showBuddy", s.showBuddy)
            putBoolean("followPointer", s.followPointer)
            putFloat("speed", s.speed)
            putBoolean("drawingOn", s.drawingOn)
            putBoolean("drawingsVisible", s.drawingsVisible)
            putString("cursorSpeed", s.cursorSpeed.name)
            putString("captureMode", s.captureMode.wireName)
            putString("privateApp", s.privateApp)
            putString("pointerTolerance", s.pointerTolerance.name)
            putBoolean("speakReplies", s.speakReplies)
            putBoolean("voiceStaysLocal", s.voiceStaysLocal)
            putString("localSpeechModelId", s.localSpeechModelId)
            putString("sttLanguage", s.sttLanguage)
            putString("liveProvider", s.liveProvider)
            putBoolean("memoryEnabled", s.memoryEnabled)
            putBoolean("appNotesEnabled", s.appNotesEnabled)
            putString("talkShortcutLabel", s.talkShortcutLabel)
            putString("localBaseUrl", s.localBaseUrl)
            putBoolean("biometricProtectSafetyChecks", s.biometricProtectSafetyChecks)
            putBoolean("biometricProtectModels", s.biometricProtectModels)
            putBoolean("biometricProtectAppNotes", s.biometricProtectAppNotes)
            if (s.acceptedRecipients != null) {
                putBoolean(KEY_CONSENT_SET_EXISTS, true)
                putStringSet(KEY_CONSENT_RECIPIENTS, s.acceptedRecipients)
            } else {
                putBoolean(KEY_CONSENT_SET_EXISTS, false)
                remove(KEY_CONSENT_RECIPIENTS)
            }
            apply()
        }
    }

    fun loadConsent(): Disclosure.Consent = Disclosure.Consent(loadSettings().acceptedRecipients)

    fun loadHistory(): List<TaskRecord> = runCatching {
        if (!historyFile.exists()) return emptyList()
        FreefallJson.decodeFromString<List<TaskRecord>>(historyFile.readText())
    }.getOrDefault(emptyList())

    fun saveHistory(tasks: List<TaskRecord>) {
        runCatching {
            val tmp = File(context.filesDir, "history.json.tmp")
            tmp.writeText(FreefallJson.encodeToString(tasks))
            tmp.renameTo(historyFile)
        }
    }

    fun loadAppNotes(): Map<String, List<String>> = runCatching<Map<String, List<String>>> {
        if (encryptedAppNotesFile.exists()) {
            val decrypted = keyVault.decryptString(encryptedAppNotesFile.readText())
            if (decrypted != null) {
                FreefallJson.decodeFromString<Map<String, List<String>>>(decrypted)
            } else {
                emptyMap()
            }
        } else if (legacyAppNotesFile.exists()) {
            // Transparent one-time migration from legacy plaintext file
            val parsed = FreefallJson.decodeFromString<Map<String, List<String>>>(legacyAppNotesFile.readText())
            if (saveAppNotes(parsed)) {
                legacyAppNotesFile.delete()
            }
            parsed
        } else {
            emptyMap()
        }
    }.getOrDefault(emptyMap())

    fun saveAppNotes(notes: Map<String, List<String>>): Boolean = runCatching {
        val json = FreefallJson.encodeToString(notes)
        val encrypted = keyVault.encryptString(json) ?: return@runCatching false
        val tmp = File(context.filesDir, "app_notes.enc.tmp")
        tmp.writeText(encrypted)
        val moved = tmp.renameTo(encryptedAppNotesFile)
        if (moved && legacyAppNotesFile.exists()) {
            legacyAppNotesFile.delete()
        }
        moved
    }.getOrDefault(false)

    companion object {
        private const val PREFS_NAME = "freefall_settings_v1"
        private const val KEY_CONSENT_SET_EXISTS = "consent_set_exists"
        private const val KEY_CONSENT_RECIPIENTS = "consent_recipients"
    }
}
