package io.droyagent.app.freefall.data
import io.droyagent.app.freefall.FreefallLocale

import io.droyagent.app.freefall.core.CaptureMode
import io.droyagent.app.freefall.core.CommandResultPayload
import io.droyagent.app.freefall.core.CommandResultsPayload
import io.droyagent.app.freefall.core.ConfirmReplyPayload
import io.droyagent.app.freefall.core.DisplayInfo
import io.droyagent.app.freefall.core.Envelope
import io.droyagent.app.freefall.core.EventType
import io.droyagent.app.freefall.core.InputMode
import io.droyagent.app.freefall.core.InputNackPayload
import io.droyagent.app.freefall.core.InputTextAppend
import io.droyagent.app.freefall.core.LiveStartPayload
import io.droyagent.app.freefall.core.SessionCreate
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Real OkHttp WebSocket client implementing Freefall Protocol v1 (`ws://<host>:8765/v1/session`).
 */
class BrainWebSocketClient(
    private val onEnvelope: (Envelope) -> Unit,
    private val onOpen: () -> Unit,
    private val onClosed: (String) -> Unit,
    private val onFailure: (String) -> Unit,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var sessionId: String? = null

    fun setSessionId(id: String) {
        sessionId = id
    }

    fun isConnected(): Boolean = socket != null

    fun connect(url: String) {
        disconnect()
        val request = runCatching { Request.Builder().url(url).build() }.getOrElse {
            onFailure(FreefallLocale.text("brain URL 无效：${it.message}", "Invalid brain URL: ${it.message}"))
            return
        }
        socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onOpen()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching { Envelope.decode(text) }
                        .onSuccess(onEnvelope)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (socket === webSocket) socket = null
                    sessionId = null
                    onClosed(reason.ifBlank { FreefallLocale.text("已关闭（$code）", "Closed ($code)") })
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (socket === webSocket) socket = null
                    sessionId = null
                    onFailure(t.message ?: FreefallLocale.text("无法连接 brain 服务器", "Could not reach brain server"))
                }
            },
        )
    }

    fun sendSessionCreate(
        mode: InputMode,
        captureMode: CaptureMode,
        targetApp: String?,
        confirmations: Boolean,
        widthPt: Double,
        heightPt: Double,
        scale: Double,
    ) {
        val payload = SessionCreate(
            displays = listOf(DisplayInfo(0, widthPt, heightPt, scale, listOf(0.0, 0.0))),
            modes = if (mode == InputMode.DRY_RUN) listOf("dry-run") else listOf("dry-run", mode.wireName),
            mode = mode.wireName,
            target_app = if (captureMode == CaptureMode.APP) targetApp?.ifBlank { null } else null,
            capture = captureMode.wireName,
            confirmations = if (confirmations) null else false,
        )
        send(Envelope.create(EventType.SESSION_CREATE, payload))
    }

    fun sendTextInput(text: String, replay: Boolean = false, spoken: Boolean = false) {
        val payload = InputTextAppend(
            text = text,
            replay = if (replay) true else null,
            spoken = if (spoken) true else null,
        )
        send(Envelope.create(EventType.INPUT_TEXT_APPEND, payload, session = sessionId))
    }

    fun sendConfirmReply(confirmId: String, approved: Boolean) {
        send(
            Envelope.create(
                EventType.CONFIRM_REPLY,
                ConfirmReplyPayload(confirm_id = confirmId, approved = approved),
                session = sessionId,
            ),
        )
    }

    fun sendCommandResult(cmdId: String, ok: Boolean, error: String? = null) {
        val payload = CommandResultsPayload(
            results = listOf(
                CommandResultPayload(
                    cmd_id = cmdId,
                    ok = ok,
                    at = System.currentTimeMillis() / 1000.0,
                    error = error,
                ),
            ),
        )
        send(Envelope.create(EventType.COMMAND_RESULTS, payload, session = sessionId))
    }

    fun sendInputNack(scope: String, cmdIds: List<String> = emptyList()) {
        send(
            Envelope.create(
                EventType.INPUT_NACK,
                InputNackPayload(scope = scope, cmd_ids = cmdIds, released = emptyList()),
                session = sessionId,
            ),
        )
    }

    fun sendLiveStart(provider: String, speak: Boolean) {
        send(Envelope.create(EventType.LIVE_START, LiveStartPayload(provider = provider, speak = speak), session = sessionId))
    }

    fun sendLiveStop() {
        send(Envelope(type = EventType.LIVE_STOP, session = sessionId))
    }

    private fun send(envelope: Envelope) {
        socket?.send(envelope.encode())
    }

    fun disconnect() {
        socket?.close(1000, FreefallLocale.text("客户端已断开", "Client disconnected"))
        socket = null
        sessionId = null
    }
}
