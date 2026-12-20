package app.stark.alfred

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Sequential multi-step pipeline runner executing Google Search, Built-in Gemini AI,
 * sandboxed JS CodeRunner, SafeMathEvaluator, and SQLite Memory persistence steps,
 * chaining `{PREV_RESULT}` from step N to step N+1 and persisting state in SQLite WAL.
 */
class PipelineOrchestrator(
    private val host: Main,
    private val gemini: GeminiAiClient,
    private val memoryStore: AgentMemoryStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scraper = GoogleSearchScraper(host.applicationContext)
    private val stateStore = PipelineStateStore.getInstance(host.applicationContext)

    @Volatile private var activeJob: Job? = null
    @Volatile private var activeRunId: String? = null
    @Volatile private var activeStreamId: String? = null

    fun startPipeline(streamId: String, title: String, stepsJson: String, arabic: Boolean) {
        if (activeJob?.isActive == true) {
            host.emit(streamId, "!pipeline already running")
            return
        }
        val steps = PipelineStep.listFromJson(stepsJson)
        if (steps.isEmpty() || steps.size > 15) {
            host.emit(streamId, "!provide 1 to 15 valid pipeline steps")
            return
        }
        val cleanTitle = title.trim().ifEmpty { "Pipeline" }.take(120)
        val detail = buildString {
            append(cleanTitle).append("\n\n")
            steps.forEachIndexed { idx, step ->
                append(idx + 1).append(". ").append(step.describe()).append('\n')
            }
        }
        host.approve(
            if (arabic) "الموافقة على تشغيل المسار متعدد الخطوات؟" else "Approve multi-step pipeline?",
            detail,
            {
                val runId = "run-" + System.currentTimeMillis().toString(36)
                stateStore.createRun(runId, cleanTitle, steps)
                launchRun(streamId, runId, cleanTitle, steps, 0, "", arabic)
            },
            { host.emit(streamId, "!approval denied") }
        )
    }

    fun resumePipeline(streamId: String, runId: String, arabic: Boolean) {
        if (activeJob?.isActive == true) {
            host.emit(streamId, "!pipeline already running")
            return
        }
        val run = stateStore.getRun(runId)
        if (run == null) {
            host.emit(streamId, "!run not found")
            return
        }
        val steps = PipelineStep.listFromJson(run.stepsJson)
        if (steps.isEmpty()) {
            host.emit(streamId, "!no steps saved for run")
            return
        }
        val completedCount = run.stepResults.size
        if (completedCount >= steps.size) {
            host.emit(streamId, "=" + (run.finalResult ?: ""))
            return
        }
        val prevResult = run.stepResults.lastOrNull()?.result.orEmpty()
        val detail = "Resume '${run.title}' from step ${completedCount + 1}/${steps.size}"
        host.approve(
            if (arabic) "استئناف المسار من الخطوة ${completedCount + 1}؟" else "Resume pipeline from step ${completedCount + 1}?",
            detail,
            {
                stateStore.updateStatus(runId, PipelineStateStore.STATUS_RUNNING)
                launchRun(streamId, runId, run.title, steps, completedCount, prevResult, arabic)
            },
            { host.emit(streamId, "!approval denied") }
        )
    }

    fun stopPipeline() {
        val runId = activeRunId
        val streamId = activeStreamId
        activeJob?.cancel()
        activeJob = null
        activeRunId = null
        activeStreamId = null
        if (runId != null) {
            stateStore.updateStatus(runId, PipelineStateStore.STATUS_STOPPED)
        }
        if (streamId != null) {
            host.emit(streamId, "!pipeline stopped")
        }
    }

    private fun launchRun(
        streamId: String,
        runId: String,
        title: String,
        steps: List<PipelineStep>,
        startIndex: Int,
        initialPrevResult: String,
        arabic: Boolean
    ) {
        activeRunId = runId
        activeStreamId = streamId
        val job = scope.launch {
            var prev = initialPrevResult
            val summary = StringBuilder()
            summary.append(title).append(" (").append(runId).append(")\n")
            host.emit(streamId, "@Pipeline · $title")

            try {
                for (idx in startIndex until steps.size) {
                    val step = steps[idx]
                    val desc = step.describe()
                    val stepHeader = "\n[${idx + 1}/${steps.size}] $desc\n"
                    summary.append(stepHeader)
                    host.emit(streamId, "+$stepHeader")

                    val output = executeStep(step, prev, arabic)
                    prev = output
                    stateStore.recordStepResult(runId, idx, desc, output)

                    val preview = if (output.length > 900) output.take(900) + "…" else output
                    summary.append(preview).append('\n')
                    host.emit(streamId, "+$preview\n")
                    emitPipelineUpdate(runId, idx + 1, steps.size, "running")
                    delay(200L)
                }
                stateStore.updateStatus(runId, PipelineStateStore.STATUS_COMPLETED, prev)
                emitPipelineUpdate(runId, steps.size, steps.size, "completed")
                host.emit(streamId, "=$prev")
            } catch (e: CancellationException) {
                stateStore.updateStatus(runId, PipelineStateStore.STATUS_STOPPED)
                emitPipelineUpdate(runId, -1, steps.size, "stopped")
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Pipeline failed at run=$runId", e)
                val reason = e.message ?: "pipeline_error"
                stateStore.updateStatus(runId, PipelineStateStore.STATUS_FAILED, reason)
                emitPipelineUpdate(runId, -1, steps.size, "failed")
                host.emit(streamId, "!$reason")
            } finally {
                if (activeRunId == runId) {
                    activeRunId = null
                    activeStreamId = null
                    activeJob = null
                }
            }
        }
        activeJob = job
    }

    private suspend fun executeStep(step: PipelineStep, prev: String, arabic: Boolean): String {
        return when (step) {
            is PipelineStep.GoogleSearch -> {
                val query = step.queryTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, prev).trim()
                val res = suspendCancellableCoroutine<GoogleSearchScraper.SearchResult> { cont ->
                    scraper.search(query) { result ->
                        if (cont.isActive) cont.resume(result)
                    }
                }
                if (!res.ok) throw IllegalStateException("Google Search failed: ${res.error ?: "unknown"}")
                res.toFormattedText()
            }
            is PipelineStep.AskAi -> {
                val prompt = step.promptTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, prev).trim()
                val sys = if (arabic) {
                    "Reply concisely in Arabic unless requested otherwise."
                } else {
                    "Reply concisely in English unless requested otherwise."
                }
                gemini.generateDirect(prompt, sys)
            }
            is PipelineStep.JsCode -> {
                val code = step.codeTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, JSONObject.quote(prev))
                val res = suspendCancellableCoroutine<CodeRunner.ExecutionResult> { cont ->
                    CodeRunner.runJavaScript(host.applicationContext, code, prev) { result ->
                        if (cont.isActive) cont.resume(result)
                    }
                }
                if (!res.ok) throw IllegalStateException("JS error: ${res.error ?: "unknown"}")
                res.output
            }
            is PipelineStep.SafeMath -> {
                val expr = step.exprTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, prev).trim()
                SafeMathEvaluator.format(SafeMathEvaluator.evaluate(expr))
            }
            is PipelineStep.MemorySave -> {
                val key = step.keyTemplate.replace(PipelineStep.PREV_RESULT_TOKEN, "").trim().ifEmpty {
                    "pipeline_" + System.currentTimeMillis()
                }
                val entry = memoryStore.set(key, prev.ifEmpty { "(empty)" }, step.kind)
                "Saved memory '${entry.key}' (${entry.kind})"
            }
        }
    }

    private fun emitPipelineUpdate(runId: String, doneSteps: Int, totalSteps: Int, status: String) {
        val payload = JSONObject()
            .put("runId", runId)
            .put("doneSteps", doneSteps)
            .put("totalSteps", totalSteps)
            .put("status", status)
            .toString()
        host.emit("pipelineUpdate", payload)
    }

    companion object {
        private const val TAG = "PipelineOrchestrator"
    }
}
