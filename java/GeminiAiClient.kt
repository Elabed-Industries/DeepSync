package app.stark.alfred

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Built-in Gemini AI client powered by Firebase AI Logic (zero client API key required).
 * Defaults to gemini-4-hydrogen (ThinkingLevel.LOW) with automatic failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) on transient errors/timeouts.
 */
class GeminiAiClient(private val host: Main) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val defaultPrimary by lazy {
        buildModel(DEFAULT_PRIMARY_MODEL, ThinkingLevel.LOW, null)
    }

    private val defaultFallback by lazy {
        buildModel(DEFAULT_FALLBACK_MODEL, ThinkingLevel.MINIMAL, null)
    }

    private fun buildModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstructionText: String?
    ): GenerativeModel {
        val sysContent = systemInstructionText
            ?.takeIf { it.isNotBlank() }
            ?.let { content { text(it) } }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = sysContent
        )
    }

    private fun resolvePrimaryModel(requestedModel: String?, systemInstructionText: String?): Pair<String, GenerativeModel> {
        val clean = requestedModel?.trim().orEmpty()
        val chosen = when (clean) {
            "gemini-3.5-flash-lite" -> "gemini-3.5-flash-lite"
            "gemini-3.8-flash" -> "gemini-3.8-flash"
            else -> DEFAULT_PRIMARY_MODEL
        }
        val level = if (chosen == "gemini-3.5-flash-lite") ThinkingLevel.MINIMAL else ThinkingLevel.LOW
        val model = if (chosen == DEFAULT_PRIMARY_MODEL && systemInstructionText.isNullOrBlank()) {
            defaultPrimary
        } else {
            buildModel(chosen, level, systemInstructionText)
        }
        return chosen to model
    }

    private fun resolveFallbackModel(systemInstructionText: String?): GenerativeModel {
        return if (systemInstructionText.isNullOrBlank()) {
            defaultFallback
        } else {
            buildModel(DEFAULT_FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemInstructionText)
        }
    }

    fun request(
        id: String,
        modelName: String?,
        question: String,
        hasImage: Boolean,
        base64Picture: String,
        agentMode: Boolean,
        arabic: Boolean
    ) {
        if (!id.matches(Regex("[A-Za-z0-9_-]{1,80}")) ||
            question.trim().isEmpty() ||
            question.length > 35000 ||
            (hasImage && base64Picture.isEmpty()) ||
            activeJobs.size >= 3
        ) {
            host.emit(id, "!invalid request")
            return
        }

        val instruction = buildSystemInstruction(agentMode, arabic)
        val (primaryName, primaryModel) = resolvePrimaryModel(modelName, instruction)
        val fallbackModel = resolveFallbackModel(instruction)

        val detail = StringBuilder()
            .append("Gemini (Built-in) / ").append(primaryName).append('\n')
            .append("Firebase AI Logic (no external API key)\n\n")
            .append(if (hasImage) "Selected image + text\n" else "Text only\n")
            .append(if (agentMode) "Agent planning instructions included.\n" else "")
            .append('\n')
            .append(question)
            .toString()

        host.approve(
            if (arabic) "السماح بطلب Gemini المدمج؟" else "Allow built-in Gemini request?",
            detail,
            {
                val job = scope.launch {
                    executeStreaming(
                        id = id,
                        primaryName = primaryName,
                        primaryModel = primaryModel,
                        fallbackModel = fallbackModel,
                        question = question,
                        hasImage = hasImage,
                        base64Picture = base64Picture
                    )
                }
                activeJobs[id] = job
                job.invokeOnCompletion { activeJobs.remove(id, job) }
            },
            { host.emit(id, "!approval denied or unavailable") }
        )
    }

    fun cancel(id: String) {
        val job = activeJobs.remove(id)
        if (job != null) {
            job.cancel()
            host.emit(id, "!cancelled")
        }
    }

    fun cancelAll() {
        for (id in activeJobs.keys.toList()) {
            activeJobs.remove(id)?.cancel()
        }
    }

    private suspend fun executeStreaming(
        id: String,
        primaryName: String,
        primaryModel: GenerativeModel,
        fallbackModel: GenerativeModel,
        question: String,
        hasImage: Boolean,
        base64Picture: String
    ) {
        val bitmap: Bitmap? = if (hasImage) decodeBitmap(base64Picture) else null
        if (hasImage && bitmap == null) {
            host.emit(id, "!invalid image attachment")
            return
        }

        val inputContent: Content = content {
            if (bitmap != null) {
                image(bitmap)
            }
            text(question)
        }

        var activeLabel = "Gemini (Built-in) / $primaryName"
        host.emit(id, "@$activeLabel")

        try {
            val fullText = runWithFallback(
                primary = primaryModel,
                fallback = fallbackModel,
                onFallback = {
                    activeLabel = "Gemini (Built-in) / $DEFAULT_FALLBACK_MODEL"
                    host.emit(id, "@$activeLabel")
                }
            ) { model ->
                val accumulated = StringBuilder()
                model.generateContentStream(inputContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        host.emit(id, "+$delta")
                    }
                }
                accumulated.toString()
            }

            if (fullText.isNotBlank()) {
                host.emit(id, "=$fullText")
            } else {
                host.emit(id, "!empty response from Gemini")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini streaming timed out after fallback", e)
            host.emit(id, "!Gemini request timed out")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini streaming failed", e)
            val msg = e.localizedMessage?.take(220) ?: "Gemini request failed"
            host.emit(id, "!$msg")
        } finally {
            bitmap?.recycle()
        }
    }

    suspend fun generateDirect(prompt: String, systemInstructionText: String? = null): String {
        val (_, primary) = resolvePrimaryModel(DEFAULT_PRIMARY_MODEL, systemInstructionText)
        val fallback = resolveFallbackModel(systemInstructionText)
        return runWithFallback(primary, fallback) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            val result = buffer.toString().trim()
            if (result.isEmpty()) throw IllegalStateException("Empty Gemini response")
            result
        }
    }

    fun generateDirectFuture(
        prompt: String,
        systemInstructionText: String? = null
    ): java.util.concurrent.CompletableFuture<String> {
        val future = java.util.concurrent.CompletableFuture<String>()
        scope.launch {
            try {
                future.complete(generateDirect(prompt, systemInstructionText))
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return future
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        onFallback: (() -> Unit)? = null,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        onFallback?.invoke()
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun decodeBitmap(base64: String): Bitmap? {
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode attached image", e)
            null
        }
    }

    private fun buildSystemInstruction(agent: Boolean, arabic: Boolean): String {
        val base = if (arabic) {
            "Reply in Arabic unless the user requests otherwise."
        } else {
            "Reply in English unless the user requests otherwise."
        }
        if (!agent) return base
        return base + " If the user asks for actions, propose JSON only with title and steps; " +
            "each step must have op and string value. Allowed: tasks, notes, pause (milliseconds 0–10000), " +
            "speak, search, map, launch, email, guide, api, device. device value is JSON with package and op " +
            "(observe, clickText with text, tap with x/y, swipe with x/y/x2/y2, back); one action only, " +
            "no passwords, payments or security prompts. api value is a JSON string with tool and arguments; " +
            "never execute or claim execution. Do not request secrets. If no action is needed, respond normally. " +
            "User approval is required."
    }

    companion object {
        private const val TAG = "GeminiAiClient"
        const val DEFAULT_PRIMARY_MODEL = "gemini-4-hydrogen"
        const val DEFAULT_FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }
}
