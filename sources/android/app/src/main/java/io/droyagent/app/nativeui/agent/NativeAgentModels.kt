package io.droyagent.app.nativeui.agent

import org.json.JSONArray
import org.json.JSONObject

internal data class AgentToolItem(
    val name: String,
    val category: String,
    val description: String,
    val requiresApproval: Boolean
)

internal data class AgentStepItem(
    val step: Int,
    val toolName: String,
    val status: String,
    val targetSummary: String,
    val argumentsPretty: String,
    val ok: Boolean?,
    val approved: Boolean?
)

internal data class AgentRunItem(
    val runId: String,
    val goal: String,
    val mode: String,
    val status: String,
    val ok: Boolean,
    val finished: Boolean,
    val answer: String,
    val steps: List<AgentStepItem>,
    val stepsJson: JSONArray
)

internal data class AgentPendingDecision(
    val id: String,
    val runId: String,
    val step: Int,
    val maxSteps: Int,
    val toolName: String,
    val targetSummary: String,
    val description: String,
    val argumentsPretty: String
)

internal data class AgentMacroItem(
    val id: String,
    val name: String,
    val steps: List<EditableMacroStep>
)

internal data class EditableMacroStep(
    val uid: String,
    val toolName: String,
    val argsJson: String
)

internal data class AgentMemoryItem(
    val key: String,
    val value: String,
    val kind: String
)

internal object AgentUiJson {
    fun parseStep(obj: JSONObject, index: Int): AgentStepItem {
        val args = obj.optJSONObject("arguments") ?: JSONObject()
        val okValue = if (obj.has("ok") && !obj.isNull("ok")) obj.optBoolean("ok") else null
        val approvedValue = if (obj.has("approved") && !obj.isNull("approved")) obj.optBoolean("approved") else null
        val status = obj.optString("status").ifEmpty {
            when {
                approvedValue == false -> "denied"
                okValue == true -> "done"
                okValue == false -> "failed"
                else -> "running"
            }
        }
        return AgentStepItem(
            step = obj.optInt("step", index + 1),
            toolName = obj.optString("toolName"),
            status = status,
            targetSummary = obj.optString("targetSummary").ifEmpty { obj.optString("toolName") },
            argumentsPretty = runCatching { args.toString(2) }.getOrDefault(args.toString()),
            ok = okValue,
            approved = approvedValue
        )
    }

    fun parseRun(obj: JSONObject): AgentRunItem {
        val arr = obj.optJSONArray("steps") ?: JSONArray()
        val parsedSteps = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { parseStep(it, i) }
        }
        val ok = obj.optBoolean("ok", false)
        val finished = obj.optBoolean("finished", true)
        return AgentRunItem(
            runId = obj.optString("runId"),
            goal = obj.optString("goal"),
            mode = obj.optString("mode"),
            status = obj.optString("status").ifEmpty { if (finished) if (ok) "completed" else "failed" else "running" },
            ok = ok,
            finished = finished,
            answer = obj.optString("answer"),
            steps = parsedSteps,
            stepsJson = arr
        )
    }

    fun parseDecision(obj: JSONObject): AgentPendingDecision {
        val args = obj.optJSONObject("arguments") ?: JSONObject()
        return AgentPendingDecision(
            id = obj.optString("id"),
            runId = obj.optString("runId"),
            step = obj.optInt("step", 1),
            maxSteps = obj.optInt("maxSteps", 1).coerceAtLeast(1),
            toolName = obj.optString("toolName"),
            targetSummary = obj.optString("targetSummary").ifEmpty { obj.optString("toolName") },
            description = obj.optString("description"),
            argumentsPretty = runCatching { args.toString(2) }.getOrDefault(args.toString())
        )
    }

    fun parseMacro(obj: JSONObject): AgentMacroItem {
        val arr = obj.optJSONArray("steps") ?: JSONArray()
        val steps = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { step ->
                val args = step.optJSONObject("arguments") ?: JSONObject()
                EditableMacroStep(
                    uid = "${obj.optString("id")}-$i-${step.optString("toolName")}",
                    toolName = step.optString("toolName"),
                    argsJson = runCatching { args.toString(2) }.getOrDefault("{}")
                )
            }
        }
        return AgentMacroItem(
            id = obj.optString("id"),
            name = obj.optString("name"),
            steps = steps
        )
    }
}
