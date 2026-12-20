package app.stark.alfred

import org.json.JSONArray
import org.json.JSONObject

sealed class PipelineStep {
    abstract fun describe(): String
    abstract fun toJson(): JSONObject

    data class GoogleSearch(val queryTemplate: String) : PipelineStep() {
        override fun describe(): String = "Google Search: ${queryTemplate.take(48)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "google_search")
            .put("value", queryTemplate)
    }

    data class AskAi(val promptTemplate: String) : PipelineStep() {
        override fun describe(): String = "Gemini AI: ${promptTemplate.take(48)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "ask_ai")
            .put("value", promptTemplate)
    }

    data class JsCode(val codeTemplate: String) : PipelineStep() {
        override fun describe(): String = "JS Sandbox: ${codeTemplate.take(44)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "js_code")
            .put("value", codeTemplate)
    }

    data class SafeMath(val exprTemplate: String) : PipelineStep() {
        override fun describe(): String = "Math: ${exprTemplate.take(48)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "math")
            .put("value", exprTemplate)
    }

    data class MemorySave(val keyTemplate: String, val kind: String = "task_summary") : PipelineStep() {
        override fun describe(): String = "Save Memory: ${keyTemplate.take(42)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "memory_save")
            .put("value", keyTemplate)
            .put("kind", kind)
    }

    companion object {
        const val PREV_RESULT_TOKEN = "{PREV_RESULT}"

        fun fromJson(obj: JSONObject): PipelineStep? {
            val type = obj.optString("type").trim()
            val value = obj.optString("value")
                .ifBlank { obj.optString("queryTemplate") }
                .ifBlank { obj.optString("promptTemplate") }
                .trim()
            if (value.isEmpty() || value.length > 8000) return null
            return when (type) {
                "google_search" -> GoogleSearch(value)
                "ask_ai" -> AskAi(value)
                "js_code" -> JsCode(value)
                "math" -> SafeMath(value)
                "memory_save" -> MemorySave(value, obj.optString("kind", "task_summary").ifBlank { "task_summary" })
                else -> null
            }
        }

        fun listToJson(steps: List<PipelineStep>): JSONArray {
            val arr = JSONArray()
            steps.forEach { arr.put(it.toJson()) }
            return arr
        }

        fun listFromJson(raw: String): List<PipelineStep> {
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { idx ->
                arr.optJSONObject(idx)?.let(::fromJson)
            }
        }
    }
}

data class PipelineStepResultRecord(
    val stepIndex: Int,
    val description: String,
    val result: String,
    val completedAt: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("stepIndex", stepIndex)
        .put("description", description)
        .put("result", result)
        .put("completedAt", completedAt)
}

data class PipelineRunRecord(
    val runId: String,
    val title: String,
    val status: String,
    val stepsJson: String,
    val finalResult: String?,
    val startedAt: Long,
    val updatedAt: Long,
    val stepResults: List<PipelineStepResultRecord> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject()
        .put("runId", runId)
        .put("title", title)
        .put("status", status)
        .put("stepsJson", stepsJson)
        .put("finalResult", finalResult ?: "")
        .put("startedAt", startedAt)
        .put("updatedAt", updatedAt)
        .put("totalSteps", PipelineStep.listFromJson(stepsJson).size)
        .put("completedSteps", stepResults.size)
        .put("stepResults", JSONArray().apply { stepResults.forEach { put(it.toJson()) } })
}
