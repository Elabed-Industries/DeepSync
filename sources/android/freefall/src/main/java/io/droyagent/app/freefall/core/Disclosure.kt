package io.droyagent.app.freefall.core
import io.droyagent.app.freefall.FreefallLocale

import java.net.URI

/**
 * Pure disclosure & consent rules ported from FreefallCore `Disclosure.swift`.
 * Names every hosted service that receives screen, voice, or accessibility text.
 */
object Disclosure {
    private val offlineSpecs = setOf(
        "local", "heuristic", "none", "fake", "off", "whisper-local", "parakeet", "canary", "whisper",
    )

    private val selfHosted = mapOf(
        "ollama" to "Ollama",
        "lmstudio" to "LM Studio",
        "vllm" to "vLLM",
        "nemotron" to "Nemotron",
        "openai-compatible" to "model",
    )

    fun company(vendor: String): String? = when (vendor.lowercase()) {
        "openrouter" -> "OpenRouter"
        "openai", "openai-responses", "openai-realtime", "realtime",
        "openai-decisions", "decisions", "chatgpt", "codex" -> "OpenAI"
        "anthropic", "claude" -> "Anthropic"
        "gemini", "google", "gemini-live", "gemini-duplex", "gemini-computer-use" -> "Google"
        "deepseek" -> "DeepSeek"
        "dashscope", "qwen", "qwen-omni" -> "Alibaba Cloud"
        "vercel" -> "Vercel"
        "groq" -> "Groq"
        "jev", "typesafe" -> "TypeSafe"
        else -> null
    }

    fun modelCompany(model: String): String? {
        if (!model.contains("/")) return null
        return when (model.substringBefore("/").lowercase()) {
            "google" -> "Google"
            "openai" -> "OpenAI"
            "anthropic" -> "Anthropic"
            "meta-llama", "meta" -> "Meta"
            "mistralai", "mistral" -> "Mistral"
            "qwen" -> "Alibaba Cloud"
            "x-ai", "xai" -> "xAI"
            "deepseek" -> "DeepSeek"
            "moonshotai" -> "Moonshot AI"
            "z-ai" -> "Zhipu AI"
            "amazon" -> "Amazon"
            "microsoft" -> "Microsoft"
            "cohere" -> "Cohere"
            else -> null
        }
    }

    fun plannerName(provider: String, model: String?): String? {
        val company = company(BrainLaunch.provider(provider).vendor) ?: return null
        val routed = model?.let(::modelCompany)
        return if (routed != null && routed != company) "$company ($routed model)" else company
    }

    fun isLoopback(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h == "::1" || h == "0:0:0:0:0:0:0:1") return true
        val parts = h.split(".")
        return parts.size == 4 && parts[0] == "127" && parts.all { it.toIntOrNull() in 0..255 }
    }

    fun remoteServer(baseUrl: String?, label: String): String? {
        val raw = baseUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val host = runCatching { URI(raw).host }.getOrNull()
        if (host.isNullOrBlank()) return "the $label server at $raw"
        return if (isLoopback(host)) null else "the $label server at $host"
    }

    fun recipient(spec: String?): String? {
        val raw = spec?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val vendor = raw.substringBefore(":").trim().lowercase()
        val rest = if (raw.contains(":")) raw.substringAfter(":").trim() else ""
        if (vendor in offlineSpecs) return null
        if (vendor == "structured") return recipient(rest)
        if ((vendor == "jev" || vendor == "typesafe") && rest.lowercase().startsWith("openrouter:")) return "OpenRouter"
        selfHosted[vendor]?.let { return null }
        val comp = company(vendor) ?: return vendor
        val routed = modelCompany(rest)
        return if (routed != null && routed != comp) "$comp ($routed model)" else comp
    }

    fun recipients(
        provider: String,
        model: String? = null,
        liveProvider: String? = null,
        openAIKey: Boolean = false,
        localBaseUrl: String? = null,
        voiceLocal: Boolean = false,
        brainSpecs: List<String> = emptyList(),
    ): List<String> {
        val out = mutableListOf<String>()
        fun add(name: String?) {
            if (!name.isNullOrBlank() && name !in out) out.add(name)
        }
        add(plannerName(provider, model))
        if (BrainLaunch.provider(provider).vendor == "ollama") {
            add(remoteServer(localBaseUrl, "Ollama"))
        }
        if (!voiceLocal && !liveProvider.isNullOrBlank()) {
            add(company(liveProvider.substringBefore(":")))
        }
        if (openAIKey) add("OpenAI")
        brainSpecs.forEach { add(recipient(it)) }
        return out
    }

    fun listNames(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + FreefallLocale.text(" 和 ", " and ") + names.last()
    }

    fun firstRun(recipients: List<String>, voiceLocal: Boolean = false, memoryOn: Boolean = false): String {
        val base = when {
            recipients.isEmpty() ->
                FreefallLocale.text("Freefall 仅在本设备上读取您的屏幕、语音和正在使用的应用文本，且仅在运行时读取。", "Freefall reads your screen, your voice and the text of the app you are using on this device only, while it is running.")
            voiceLocal ->
                FreefallLocale.text("Freefall 在运行时将您的屏幕和正在使用的应用文本发送至 ${listNames(recipients)}；您的语音仍保留在此设备上。", "Freefall sends your screen and the text of the app you are using to ${listNames(recipients)}, while it is running. Your voice stays on this device.")
            else ->
                FreefallLocale.text("Freefall 在运行时将您的屏幕、语音和正在使用的应用文本发送至 ${listNames(recipients)}。", "Freefall sends your screen, your voice and the text of the app you are using to ${listNames(recipients)}, while it is running.")
        }
        return when {
            !memoryOn -> base
            recipients.isEmpty() -> FreefallLocale.text("$base 记忆已开启：最近的任务和已说明的偏好仍保留在此设备上。", "$base Memory is on: your recent tasks and stated preferences stay on this device.")
            else -> FreefallLocale.text("$base 记忆已开启：您的请求还会携带一份仅保存在此设备上的最近任务简短列表。", "$base Memory is on: your requests also carry a short list of your recent tasks kept only on this device.")
        }
    }

    fun newRecipientsLine(newRecipients: List<String>): String? =
        if (newRecipients.isEmpty()) null else FreefallLocale.text("自您上次同意以来新增：${listNames(newRecipients)}。", "New since you last agreed: ${listNames(newRecipients)}.")

    fun statusTitle(capture: CaptureMode, targetApp: String?, recipients: List<String>, active: Boolean): String {
        val app = targetApp?.trim()?.ifEmpty { null }
        if (capture == CaptureMode.APP && app == null) return FreefallLocale.text("私密模式：未选择应用", "Private: no app picked")
        if (recipients.isEmpty()) return FreefallLocale.text("仅保留在此设备上", "Stays on this device")
        if (!active) return FreefallLocale.text("仅在您请求时与 ${listNames(recipients)} 分享", "Shared with ${listNames(recipients)} when you ask")
        val source = if (capture == CaptureMode.SCREEN) FreefallLocale.text("屏幕", "Screen") else app.orEmpty()
        return "$source → ${recipients.joinToString(", ")}"
    }

    fun indicator(
        capture: CaptureMode,
        targetApp: String?,
        recipients: List<String>,
        active: Boolean,
        voiceLocal: Boolean = false,
    ): String {
        val stays = if (voiceLocal) FreefallLocale.text("；您的语音仍保留在此设备上", "; your voice stays on this device") else ""
        return when (capture) {
            CaptureMode.SCREEN -> when {
                recipients.isEmpty() -> FreefallLocale.text("您的屏幕、语音和应用文本均保留在此设备上", "Your screen, voice and app text stay on this device")
                voiceLocal && active -> FreefallLocale.text("正在向 ${listNames(recipients)} 发送您的屏幕和应用文本$stays", "Sending your screen and app text to ${listNames(recipients)}$stays")
                voiceLocal -> FreefallLocale.text("仅在您请求时与 ${listNames(recipients)} 分享：您的屏幕和应用文本$stays", "Shared with ${listNames(recipients)} when you ask: your screen and app text$stays")
                active -> FreefallLocale.text("正在向 ${listNames(recipients)} 发送您的屏幕、语音和应用文本", "Sending your screen, voice and app text to ${listNames(recipients)}")
                else -> FreefallLocale.text(
                    "仅在您请求时与 ${listNames(recipients)} 分享：您的屏幕、语音和应用文本",
                    "Shared with ${listNames(recipients)} when you ask: your screen, voice and app text",
                )
            }
            CaptureMode.APP -> when {
                targetApp.isNullOrBlank() -> FreefallLocale.text("私密模式：请选择要分享的应用（在“设置”中）", "Private mode: pick an app to share in Settings")
                recipients.isEmpty() -> FreefallLocale.text("私密模式：仅限 $targetApp，且仅保留在此设备上", "Private: only $targetApp, and it stays on this device")
                active -> FreefallLocale.text("私密模式：仅向 ${listNames(recipients)} 发送 $targetApp$stays", "Private: sending only $targetApp to ${listNames(recipients)}$stays")
                else -> FreefallLocale.text("私密模式：仅限 $targetApp，仅在您请求时与 ${listNames(recipients)} 分享$stays", "Private: $targetApp only, shared with ${listNames(recipients)} when you ask$stays")
            }
        }
    }

    fun appNotesLine(provider: String, model: String?, localBaseUrl: String?): String {
        val rec = if (BrainLaunch.provider(provider).vendor == "ollama") {
            remoteServer(localBaseUrl, "Ollama")
        } else {
            plannerName(provider, model)
        }
        return if (rec == null) {
            FreefallLocale.text("单个应用的备注仅保留在此设备上：您选择的模型在本地运行。", "Notes for one app stay on this device: the model you picked runs locally.")
        } else {
            FreefallLocale.text("单个应用的备注会在该应用为当前目标时随请求发送至 $rec。", "Notes for one app go to $rec with requests while that app is the active target.")
        }
    }

    data class Consent(val accepted: Set<String>? = null) {
        fun unaccepted(recipients: List<String>): List<String> =
            recipients.filter { accepted?.contains(it) != true }

        fun covers(recipients: List<String>): Boolean =
            accepted != null && unaccepted(recipients).isEmpty()

        fun accept(recipients: List<String>): Consent =
            Consent((accepted.orEmpty()) + recipients)
    }
}
