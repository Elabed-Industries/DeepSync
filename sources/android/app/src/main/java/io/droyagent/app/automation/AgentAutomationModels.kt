package io.droyagent.app.automation

import org.json.JSONArray
import org.json.JSONObject

/**
 * Target AI app profile used by [AiAppAutomationAdapter] for cross-app UI control.
 * Includes English, Arabic, and Chinese keywords so automation works across system locales.
 */
data class AgentTargetApp(
    val id: String,
    val name: String,
    val packageName: String,
    val sendKeywords: List<String>,
    val stopKeywords: List<String>,
    val uiNoise: Set<String>
)

object SupportedAiApps {
    val CHATGPT = AgentTargetApp(
        id = "chatgpt",
        name = "ChatGPT",
        packageName = "com.openai.chatgpt",
        sendKeywords = listOf("Send prompt", "Send message", "Send", "إرسال", "发送"),
        stopKeywords = listOf("Stop generating", "Stop", "إيقاف", "停止生成", "停止"),
        uiNoise = setOf(
            "ChatGPT", "Message", "Ask anything", "ChatGPT can make mistakes",
            "Check important info.", "New chat", "Send", "إرسال", "发送", "新对话"
        )
    )

    val GEMINI = AgentTargetApp(
        id = "gemini",
        name = "Gemini",
        packageName = "com.google.android.apps.bard",
        sendKeywords = listOf("Submit", "Send", "إرسال", "提交", "发送"),
        stopKeywords = listOf("Stop response", "Stop", "إيقاف", "停止回答", "停止"),
        uiNoise = setOf(
            "Gemini", "Ask Gemini", "اسأل Gemini", "问问 Gemini",
            "Gemini may display inaccurate info", "Submit", "Send", "إرسال", "发送"
        )
    )

    val CLAUDE = AgentTargetApp(
        id = "claude",
        name = "Claude",
        packageName = "com.anthropic.claude",
        sendKeywords = listOf("Send message", "Send", "إرسال", "发送"),
        stopKeywords = listOf("Stop generating", "Stop", "إيقاف", "停止生成", "停止"),
        uiNoise = setOf(
            "Claude", "Reply to Claude...", "How can I help you today?",
            "Claude can make mistakes", "Send", "إرسال", "发送"
        )
    )

    val ALL: List<AgentTargetApp> = listOf(CHATGPT, GEMINI, CLAUDE)

    fun byIdOrPackage(value: String): AgentTargetApp? {
        val needle = value.trim().lowercase()
        return ALL.firstOrNull {
            it.id == needle || it.name.lowercase() == needle || it.packageName.lowercase() == needle
        }
    }
}

sealed class PipelineStep {
    abstract fun describe(): String
    abstract fun toJson(): JSONObject

    data class GoogleSearch(val queryTemplate: String) : PipelineStep() {
        override fun describe(): String = "Google Search: ${queryTemplate.take(48)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "google_search")
            .put("queryTemplate", queryTemplate)
    }

    data class AskAiApp(val app: AgentTargetApp, val promptTemplate: String) : PipelineStep() {
        override fun describe(): String = "Ask ${app.name}: ${promptTemplate.take(40)}"
        override fun toJson(): JSONObject = JSONObject()
            .put("type", "ask_ai_app")
            .put("appId", app.id)
            .put("promptTemplate", promptTemplate)
    }

    companion object {
        const val PREV_RESULT_TOKEN = "{PREV_RESULT}"

        fun fromJson(obj: JSONObject): PipelineStep? {
            return when (obj.optString("type")) {
                "google_search" -> {
                    val q = obj.optString("queryTemplate").trim()
                    if (q.isEmpty()) null else GoogleSearch(q)
                }
                "ask_ai_app" -> {
                    val app = SupportedAiApps.byIdOrPackage(obj.optString("appId")) ?: return null
                    val prompt = obj.optString("promptTemplate").trim()
                    if (prompt.isEmpty()) null else AskAiApp(app, prompt)
                }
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
        .put("finalResult", finalResult ?: "")
        .put("startedAt", startedAt)
        .put("updatedAt", updatedAt)
        .put("totalSteps", PipelineStep.listFromJson(stepsJson).size)
        .put("completedSteps", stepResults.size)
        .put("stepResults", JSONArray().apply { stepResults.forEach { put(it.toJson()) } })
}

object AutomationActions {
    const val ACTION_OPEN_APP = "io.droyagent.app.ACTION_OPEN_APP"
    const val ACTION_RUN_CODE = "io.droyagent.app.ACTION_RUN_CODE"
    const val ACTION_AGENT_REPLY = "io.droyagent.app.ACTION_AGENT_REPLY"
    const val ACTION_PIPELINE_DONE = "io.droyagent.app.ACTION_PIPELINE_DONE"
    const val ACTION_PIPELINE_STOP = "io.droyagent.app.ACTION_PIPELINE_STOP"

    const val EXTRA_PACKAGE_NAME = "package_name"
    const val EXTRA_JS_CODE = "js_code"
    const val EXTRA_REPLY = "reply"
    const val EXTRA_ERROR = "error"
    const val EXTRA_RUN_ID = "run_id"
    const val EXTRA_RESULT = "result"
    const val EXTRA_STATUS = "status"
}
