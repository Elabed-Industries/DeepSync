package io.droyagent.app.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Sequential multi-step pipeline runner executing [PipelineStep.GoogleSearch] and
 * [PipelineStep.AskAiApp] steps while passing `{PREV_RESULT}` from step N to step N+1.
 */
class AgentOrchestrator(private val context: Context) {
    interface Callback {
        fun onStepStarted(stepIndex: Int, totalSteps: Int, description: String)
        fun onStepCompleted(stepIndex: Int, description: String, result: String)
        fun onPipelineFinished(finalResult: String)
        fun onPipelineFailed(stepIndex: Int, reason: String)
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scraper = GoogleSearchScraper(appContext)

    private var steps: List<PipelineStep> = emptyList()
    private var currentIndex: Int = 0
    private var lastResult: String = ""
    private var active = false
    private var receiverRegistered = false
    private var callback: Callback? = null

    private val stepTimeoutRunnable = Runnable {
        if (!active) return@Runnable
        val failedIdx = currentIndex
        stopInternal()
        callback?.onPipelineFailed(failedIdx, "step_timeout")
    }

    private val replyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (!active) return
            val error = intent.getStringExtra(AutomationActions.EXTRA_ERROR)
            if (!error.isNullOrBlank()) {
                val failedIdx = currentIndex
                stopInternal()
                callback?.onPipelineFailed(failedIdx, error)
                return
            }
            val reply = intent.getStringExtra(AutomationActions.EXTRA_REPLY).orEmpty()
            onCurrentStepOutput(reply)
        }
    }

    fun startPipeline(
        pipelineSteps: List<PipelineStep>,
        startIndex: Int = 0,
        initialPrevResult: String = "",
        cb: Callback
    ) {
        stopInternal()
        if (pipelineSteps.isEmpty()) {
            cb.onPipelineFailed(0, "empty_pipeline")
            return
        }
        val clampedStart = startIndex.coerceIn(0, pipelineSteps.size)
        if (clampedStart >= pipelineSteps.size) {
            cb.onPipelineFinished(initialPrevResult)
            return
        }
        steps = pipelineSteps
        currentIndex = clampedStart
        lastResult = initialPrevResult
        callback = cb
        active = true
        registerReplyReceiver()
        executeCurrentStep()
    }

    fun stopPipeline() {
        stopInternal()
    }

    private fun executeCurrentStep() {
        if (!active) return
        if (currentIndex >= steps.size) {
            val result = lastResult
            stopInternal()
            callback?.onPipelineFinished(result)
            return
        }
        val step = steps[currentIndex]
        val resolvedDesc = step.describe()
        callback?.onStepStarted(currentIndex, steps.size, resolvedDesc)

        mainHandler.removeCallbacks(stepTimeoutRunnable)
        mainHandler.postDelayed(stepTimeoutRunnable, STEP_TIMEOUT_MS)

        when (step) {
            is PipelineStep.GoogleSearch -> {
                val query = step.queryTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, lastResult).trim()
                scraper.search(query) { res ->
                    if (!active) return@search
                    if (res.ok) {
                        onCurrentStepOutput(res.toFormattedText())
                    } else {
                        val failedIdx = currentIndex
                        stopInternal()
                        callback?.onPipelineFailed(failedIdx, res.error ?: "search_failed")
                    }
                }
            }
            is PipelineStep.AskAiApp -> {
                val prompt = step.promptTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, lastResult).trim()
                val started = AiAppAutomationAdapter.startPromptTask(appContext, step.app, prompt)
                if (!started && active) {
                    val failedIdx = currentIndex
                    stopInternal()
                    callback?.onPipelineFailed(failedIdx, "failed_to_start_${step.app.id}")
                }
            }
        }
    }

    private fun onCurrentStepOutput(output: String) {
        if (!active) return
        mainHandler.removeCallbacks(stepTimeoutRunnable)
        val step = steps.getOrNull(currentIndex) ?: return
        lastResult = output.trim()
        val finishedIdx = currentIndex
        currentIndex++
        callback?.onStepCompleted(finishedIdx, step.describe(), lastResult)
        mainHandler.postDelayed({ executeCurrentStep() }, INTER_STEP_DELAY_MS)
    }

    private fun registerReplyReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(AutomationActions.ACTION_AGENT_REPLY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(replyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(
                appContext,
                replyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        receiverRegistered = true
    }

    private fun stopInternal() {
        active = false
        mainHandler.removeCallbacks(stepTimeoutRunnable)
        mainHandler.removeCallbacksAndMessages(null)
        AiAppAutomationAdapter.cancel()
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(replyReceiver) }
            receiverRegistered = false
        }
    }

    companion object {
        private const val STEP_TIMEOUT_MS = 90_000L
        private const val INTER_STEP_DELAY_MS = 500L
    }
}
