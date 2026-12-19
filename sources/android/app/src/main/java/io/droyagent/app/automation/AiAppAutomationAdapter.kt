package io.droyagent.app.automation

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import io.droyagent.androiduse.DroyAccessibilityService
import io.droyagent.androiduse.PortalAccessibilityBridge

/**
 * Multi-AI-app automation state machine layered cleanly onto Droy's existing
 * [DroyAccessibilityService] via its secondary automation listener hook.
 *
 * State flow: IDLE -> WAITING_TO_SEND -> WAITING_FOR_RESPONSE -> IDLE.
 */
object AiAppAutomationAdapter {
    enum class State { IDLE, WAITING_TO_SEND, WAITING_FOR_RESPONSE }

    private const val SEND_TRANSITION_DELAY_MS = 400L
    private const val RESPONSE_DEBOUNCE_MS = 2_000L
    private const val MAX_SEND_RETRIES = 12
    private const val SEND_RETRY_INTERVAL_MS = 600L

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var state: State = State.IDLE
    @Volatile private var activeApp: AgentTargetApp? = null
    @Volatile private var pendingPrompt: String = ""
    @Volatile private var baselineTexts: Set<String> = emptySet()
    @Volatile private var appContext: Context? = null
    @Volatile private var installed = false
    private var lastObservedReply: String = ""
    private var sendRetryCount = 0

    private val debounceFinishTask = Runnable { tryFinalizeReply() }

    private val listener = object : DroyAccessibilityService.EventObserver {
        override fun onConnectionChanged(connected: Boolean) {
            if (!connected && state != State.IDLE) {
                emitError("accessibility_disconnected")
                reset()
            }
        }

        override fun onEvent(event: AccessibilityEvent, service: DroyAccessibilityService) {
            val target = activeApp ?: return
            val pkg = event.packageName?.toString() ?: return
            if (pkg != target.packageName) return

            if (state == State.WAITING_FOR_RESPONSE) {
                scheduleDebounceCheck(target)
            }
        }
    }

    fun ensureInstalled(context: Context) {
        appContext = context.applicationContext
        if (!installed) {
            installed = true
            DroyAccessibilityService.setAutomationListener(listener)
        }
    }

    fun currentState(): State = state

    fun startPromptTask(context: Context, app: AgentTargetApp, prompt: String): Boolean {
        ensureInstalled(context)
        if (!PortalAccessibilityBridge.isConnected(context)) {
            emitError("accessibility_not_connected")
            return false
        }
        reset()
        activeApp = app
        pendingPrompt = prompt.trim()
        state = State.WAITING_TO_SEND
        sendRetryCount = 0

        val launched = PortalAccessibilityBridge.launchPackageFromService(context, app.packageName)
        if (!launched) {
            emitError("app_not_installed:${app.packageName}")
            reset()
            return false
        }
        mainHandler.postDelayed({ attemptInjectAndSend() }, 1_200L)
        return true
    }

    fun cancel() {
        reset()
    }

    private fun attemptInjectAndSend() {
        val ctx = appContext ?: return
        val target = activeApp ?: return
        if (state != State.WAITING_TO_SEND) return

        // Snapshot existing visible text before sending so we isolate the new reply.
        baselineTexts = PortalAccessibilityBridge
            .collectVisibleNonClickableTexts(ctx, target.packageName, target.uiNoise)
            .toSet()

        val injected = PortalAccessibilityBridge.findFirstEditTextAndSetText(ctx, pendingPrompt)
        if (!injected) {
            if (++sendRetryCount <= MAX_SEND_RETRIES) {
                mainHandler.postDelayed({ attemptInjectAndSend() }, SEND_RETRY_INTERVAL_MS)
            } else {
                emitError("input_field_not_found:${target.id}")
                reset()
            }
            return
        }

        // Wait briefly for the microphone icon to morph into the Send button after ACTION_SET_TEXT.
        mainHandler.postDelayed({
            if (state != State.WAITING_TO_SEND) return@postDelayed
            val clicked = PortalAccessibilityBridge.findAndClickByKeywords(ctx, target.sendKeywords)
            if (clicked) {
                state = State.WAITING_FOR_RESPONSE
                lastObservedReply = ""
                scheduleDebounceCheck(target)
            } else if (++sendRetryCount <= MAX_SEND_RETRIES) {
                mainHandler.postDelayed({ attemptInjectAndSend() }, SEND_RETRY_INTERVAL_MS)
            } else {
                emitError("send_button_not_found:${target.id}")
                reset()
            }
        }, SEND_TRANSITION_DELAY_MS)
    }

    private fun scheduleDebounceCheck(target: AgentTargetApp) {
        if (state != State.WAITING_FOR_RESPONSE || activeApp?.packageName != target.packageName) return
        mainHandler.removeCallbacks(debounceFinishTask)
        mainHandler.postDelayed(debounceFinishTask, RESPONSE_DEBOUNCE_MS)
    }

    private fun tryFinalizeReply() {
        val ctx = appContext ?: return
        val target = activeApp ?: return
        if (state != State.WAITING_FOR_RESPONSE) return

        if (PortalAccessibilityBridge.hasNodeMatchingKeywords(ctx, target.stopKeywords)) {
            // Still streaming; re-check after another debounce interval.
            mainHandler.postDelayed(debounceFinishTask, 1_200L)
            return
        }

        val currentTexts = PortalAccessibilityBridge
            .collectVisibleNonClickableTexts(ctx, target.packageName, target.uiNoise)
        val newLines = currentTexts.filter { it !in baselineTexts && it != pendingPrompt }
        val reply = newLines.joinToString("\n").trim()

        if (reply.isEmpty() || reply.length < 3) {
            mainHandler.postDelayed(debounceFinishTask, 1_200L)
            return
        }
        if (reply != lastObservedReply) {
            lastObservedReply = reply
            mainHandler.postDelayed(debounceFinishTask, 900L)
            return
        }

        emitReply(reply)
        reset()
    }

    private fun emitReply(reply: String) {
        val ctx = appContext ?: return
        ctx.sendBroadcast(Intent(AutomationActions.ACTION_AGENT_REPLY).apply {
            setPackage(ctx.packageName)
            putExtra(AutomationActions.EXTRA_REPLY, reply)
        })
    }

    private fun emitError(error: String) {
        val ctx = appContext ?: return
        ctx.sendBroadcast(Intent(AutomationActions.ACTION_AGENT_REPLY).apply {
            setPackage(ctx.packageName)
            putExtra(AutomationActions.EXTRA_ERROR, error)
        })
    }

    private fun reset() {
        mainHandler.removeCallbacksAndMessages(null)
        state = State.IDLE
        activeApp = null
        pendingPrompt = ""
        baselineTexts = emptySet()
        lastObservedReply = ""
        sendRetryCount = 0
    }
}
