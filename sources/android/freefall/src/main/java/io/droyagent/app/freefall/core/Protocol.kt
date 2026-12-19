package io.droyagent.app.freefall.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.util.UUID

/**
 * Client <-> brain wire contract (Freefall protocol v1).
 */
object EventType {
    // client -> brain
    const val SESSION_CREATE = "session.create"
    const val INPUT_TEXT_APPEND = "input.text.append"
    const val INPUT_AUDIO_END = "input.audio.end"
    const val COMMAND_RESULTS = "computer.command.results"
    const val INPUT_NACK = "computer.input.nack"
    const val TASK_ACTIVATE = "task.activate"
    const val TASK_DISMISS = "task.dismiss"
    const val TASK_FINISH = "task.finish"
    const val CONFIRM_REPLY = "confirm.reply"
    const val CLIENT_STATE = "client.state"
    const val MEDIA_FRAME_META = "media.frame.meta"
    const val LIVE_START = "live.start"
    const val LIVE_STOP = "live.stop"
    const val ANSWER_INSERT = "answer.insert"

    // brain -> client
    const val SESSION_CREATED = "session.created"
    const val LABEL_UPDATED = "computer.label.updated"
    const val COMMANDS = "computer.commands"
    const val SAFETY_STARTED = "computer.safety.started"
    const val SAFETY_FINISHED = "computer.safety.finished"
    const val CONFIRM_REQUEST = "confirm.request"
    const val INK_DRAW = "ink.draw"
    const val SAY = "say"
    const val TASK_UPDATED = "task.updated"
    const val CLOCK_REPORT = "clock.report"
    const val LIVE_STATE = "live.state"
    const val LIVE_TRANSCRIPT = "live.transcript"
    const val ERROR = "error"
}

val FreefallJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class Envelope(
    val type: String,
    val id: String = newId(),
    val session: String? = null,
    val ts: Double = System.currentTimeMillis() / 1000.0,
    val data: JsonObject = buildJsonObject {},
) {
    companion object {
        fun newId(): String = "evt_" + UUID.randomUUID().toString().replace("-", "").take(20).lowercase()

        fun decode(text: String): Envelope = FreefallJson.decodeFromString(text)

        inline fun <reified T> create(type: String, payload: T, session: String? = null, ts: Double = 0.0): Envelope {
            val obj = FreefallJson.encodeToJsonElement(payload) as? JsonObject ?: buildJsonObject {}
            return Envelope(type = type, session = session, ts = ts, data = obj)
        }
    }

    fun encode(): String = FreefallJson.encodeToString(this)

    inline fun <reified T> payload(): T = FreefallJson.decodeFromJsonElement(data)
}

@Serializable
data class DisplayInfo(
    val id: Int,
    val width_pt: Double,
    val height_pt: Double,
    val scale: Double,
    val origin: List<Double>,
)

@Serializable
data class SessionCreate(
    val client: String = FreefallConstants.CLIENT_NAME,
    val displays: List<DisplayInfo>,
    val modes: List<String>,
    val mode: String,
    val input_backend: String = "android-companion",
    val target_app: String? = null,
    val capture: String? = CaptureMode.SCREEN.wireName,
    val confirmations: Boolean? = null,
    val capabilities: List<String> = FreefallConstants.CAPABILITIES,
)

@Serializable
data class SessionCreated(
    val session: String,
    val brain: String? = null,
    val provider: String? = null,
    val decider: String? = null,
    val stt: String? = null,
    val voice_local: Boolean? = null,
)

@Serializable
data class InputTextAppend(
    val text: String,
    val replay: Boolean? = null,
    val spoken: Boolean? = null,
)

@Serializable
data class ConfirmReplyPayload(
    val confirm_id: String,
    val approved: Boolean,
)

@Serializable
data class CommandResultPayload(
    val cmd_id: String,
    val ok: Boolean,
    val at: Double,
    val error: String? = null,
)

@Serializable
data class CommandResultsPayload(
    val results: List<CommandResultPayload>,
)

@Serializable
data class InputNackPayload(
    val scope: String, // user-input | escape | permission
    val cmd_ids: List<String>,
    val released: List<String>,
)

@Serializable
data class LabelUpdatedPayload(
    val label: String,
    val detail: String? = null,
)

@Serializable
data class WireTarget(
    val x: Double,
    val y: Double,
    val display: Int? = null,
)

@Serializable
data class WireCommand(
    val cmd_id: String,
    val line: String,
    val target: WireTarget? = null,
    val mode: String? = null,
    val frame_seq: Int? = null,
)

@Serializable
data class CommandsEventPayload(
    val cmds: List<WireCommand>,
    val turn: String? = null,
    val frame_seq: Int? = null,
)

@Serializable
data class ConfirmRequestPayload(
    val confirm_id: String,
    val cmd_id: String? = null,
    val summary: String,
    val countdown_s: Double,
)

@Serializable
data class SayEventPayload(
    val text: String,
)

@Serializable
data class TaskUpdatedPayload(
    val task_id: JsonElement,
    val state: String,
    val title: String = "",
    val notes: List<String>? = null,
    val origin: String? = null,
) {
    fun taskIdString(): String = task_id.toString().trim('"')
}

@Serializable
data class ClockReportPayload(
    val cmd_id: String,
    val obs: Double? = null,
    val net: Double? = null,
    val inf: Double? = null,
    val line: Double? = null,
    val disp: Double? = null,
    val app: Double? = null,
    val fb: Double? = null,
)

@Serializable
data class LiveStartPayload(
    val provider: String? = null,
    val speak: Boolean? = null,
)

@Serializable
data class LiveStatePayload(
    val on: Boolean,
    val provider: String? = null,
    val fps: Double? = null,
    val error: String? = null,
)

@Serializable
data class ErrorEventPayload(
    val code: String,
    val message: String,
    val speech_fallback: Boolean? = null,
)

object FreefallConstants {
    const val VERSION = "0.3.0"
    const val CLIENT_NAME = "Freefall-Android/0.3"
    const val DEFAULT_BRAIN_URL = "ws://127.0.0.1:8765/v1/session"
    const val LIVE_DEFAULT_PROVIDER = "gemini-live:gemini-live-1"
    const val INSTANT_DEMO_TEXT = "scroll down"
    val CAPABILITIES = listOf("live", "voice.out", "draw")
    val INSTANT_EXAMPLES = listOf("scroll down", "next tab", "zoom in", "open Chrome", "again")
    val LIVE_APP_VENDORS = setOf("gemini-live", "gemini", "gemini-duplex", "openai-realtime", "realtime", "openai")
}
