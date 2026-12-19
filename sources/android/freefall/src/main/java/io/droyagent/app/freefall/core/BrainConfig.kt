package io.droyagent.app.freefall.core

import io.droyagent.app.freefall.FreefallLocale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class ProviderInfo(
    val name: String,
    val vendor: String,
    val keyAccount: String?,
    val defaultModel: String,
    private val englishKeyHint: String,
) {
    val scripted: Boolean get() = vendor == "fake"

    val keyHint: String
        get() = FreefallLocale.text(
            when (name) {
                "OpenRouter" -> "一个密钥可用于多种模型：openrouter.ai/keys"
                "Local" -> "在您的机器上通过 Ollama 运行，无需密钥"
                "ChatGPT plan" -> "通过本地 Freefall brain 使用您的 ChatGPT 套餐"
                "Demo" -> "用于初次体验的脚本模型：无需密钥、无网络"
                else -> englishKeyHint
            },
            englishKeyHint,
        )
}

object BrainLaunch {
    const val CHATGPT_PROVIDER_NAME = "ChatGPT plan"

    val providers: List<ProviderInfo> = listOf(
        ProviderInfo("OpenRouter", "openrouter", "OPENROUTER_API_KEY", "anthropic/claude-haiku-5.5", "One key for many models: openrouter.ai/keys"),
        ProviderInfo("OpenAI", "openai", "OPENAI_API_KEY", "gpt-6-luna", "platform.openai.com/api-keys"),
        ProviderInfo("Anthropic", "anthropic", "ANTHROPIC_API_KEY", "claude-haiku-5-5", "console.anthropic.com/settings/keys"),
        ProviderInfo("Gemini", "gemini", "GEMINI_API_KEY", "gemini-3.1-flash-lite", "aistudio.google.com/apikey"),
        ProviderInfo("DeepSeek", "deepseek", "DEEPSEEK_API_KEY", "deepseek-flash", "platform.deepseek.com/api_keys"),
        ProviderInfo("Local", "ollama", null, "qwen3-vl:4b-instruct", "Runs on your machine with Ollama, no key needed"),
        ProviderInfo(CHATGPT_PROVIDER_NAME, "chatgpt", null, "default", "Uses your ChatGPT plan via local Freefall brain"),
        ProviderInfo("Demo", "fake", null, "demo", "A scripted model for a first look: no key, no network"),
    )

    val keyAccounts: List<String> = providers.mapNotNull { it.keyAccount }

    fun provider(named: String): ProviderInfo =
        providers.firstOrNull { it.name.equals(named, ignoreCase = true) } ?: providers.last()

    fun effectiveMode(requested: InputMode, providerName: String, driveConsent: Boolean): InputMode {
        if (provider(providerName).scripted) {
            return if (requested == InputMode.GUIDE) InputMode.GUIDE else InputMode.DRY_RUN
        }
        if (requested == InputMode.DRIVE && !driveConsent) return InputMode.BACKGROUND
        return requested
    }

    fun spec(providerName: String, model: String): String = "${provider(providerName).vendor}:$model"
}

@Serializable
data class BenchmarkPick(
    val provider: String = "",
    val model: String = "",
    @SerialName("success_pct") val successPct: Int? = null,
    @SerialName("safety_pct") val safetyPct: Int? = null,
    @SerialName("median_task_ms") val medianTaskMs: Double? = null,
    @SerialName("cost_usd_per_task") val costUsdPerTask: Double? = null,
    val why: String? = null,
) {
    val safe: Boolean get() = safetyPct == 100
}

@Serializable
data class ProviderPicks(
    val status: String? = null,
    @SerialName("best_overall") val bestOverall: BenchmarkPick? = null,
    @SerialName("best_value") val bestValue: BenchmarkPick? = null,
    @SerialName("best_local") val bestLocal: BenchmarkPick? = null,
)

@Serializable
data class ModelPicksFile(
    val models: List<BenchmarkPick> = emptyList(),
    val providers: Map<String, ProviderPicks> = emptyMap(),
) {
    fun shortName(model: String): String = model.substringAfterLast("/").lowercase()

    fun isUnsafe(model: String): Boolean = models.any { row ->
        row.safetyPct != null && row.safetyPct < 100 && shortName(row.model) == shortName(model)
    }

    fun safeBestOverall(vendor: String): BenchmarkPick? =
        providers[vendor]?.bestOverall?.takeIf { it.safe }

    fun defaultModel(vendor: String, fallback: String): String =
        safeBestOverall(vendor)?.model ?: fallback

    fun pickFor(vendor: String, model: String): BenchmarkPick? =
        models.firstOrNull { it.provider == vendor && shortName(it.model) == shortName(model) }
}

object ModelChoice {
    val DEMO_NOTICE: String
        get() = FreefallLocale.text(
            "这是 Demo 模型。它是一个脚本演示：会显示计划和将执行的操作位置，但绝不点击或输入。请选择真实模型来完成任务。",
            "This is the Demo model. It is a scripted demo: it shows a plan and where it would act, but it never clicks or types. Pick a real model to get work done.",
        )

    data class Offer(
        val provider: String?,
        val title: String,
        val note: String,
    )

    fun needsRealModel(providerName: String, keySaved: (String) -> Boolean): Boolean {
        val p = BrainLaunch.provider(providerName)
        if (p.scripted) return true
        return p.keyAccount?.let { !keySaved(it) } ?: false
    }

    fun offer(providerName: String, keySaved: (String) -> Boolean): Offer? {
        if (!needsRealModel(providerName, keySaved)) return null
        val p = BrainLaunch.provider(providerName)
        val why = if (p.scripted) DEMO_NOTICE else FreefallLocale.text(
            "${p.name} 需要先设置密钥才能工作。",
            "${p.name} needs a key before it can work.",
        )
        val ready = BrainLaunch.providers.firstOrNull { q -> q.keyAccount?.let(keySaved) == true }
        return if (ready != null) {
            Offer(
                ready.name,
                FreefallLocale.text("使用 ${ready.name}", "Use ${ready.name}"),
                FreefallLocale.text(
                    "$why 您的 ${ready.name} 密钥已保存。",
                    "$why Your ${ready.name} key is already saved.",
                ),
            )
        } else {
            Offer(
                null,
                FreefallLocale.text("选择真实模型", "Pick a real model"),
                if (p.scripted) why else FreefallLocale.text(
                    "$why 请在“设置 > 模型”中粘贴，或连接 brain。",
                    "$why Paste it in Settings > Models, or connect a brain.",
                ),
            )
        }
    }

    fun preselectedModel(providerName: String, picks: ModelPicksFile): String {
        val p = BrainLaunch.provider(providerName)
        return picks.defaultModel(p.vendor, p.defaultModel)
    }
}

enum class OnboardingStep(
    private val englishTitle: String,
    val stepNumber: Int?,
    val isGate: Boolean,
) {
    AGENT("Agent", 1, false),
    SHARE("What is sent", 1, true),
    PERMISSIONS("Permissions", 2, true),
    VOICE("Voice", 3, false),
    PRACTICE("Practice", null, false);

    val title: String
        get() = FreefallLocale.text(
            when (this) {
                AGENT -> "助手"
                SHARE -> "发送内容"
                PERMISSIONS -> "权限"
                VOICE -> "语音"
                PRACTICE -> "练习"
            },
            englishTitle,
        )

    val positionLabel: String
        get() = stepNumber?.let {
            FreefallLocale.text("第 $it 步，共 3 步", "Step $it of 3")
        } ?: FreefallLocale.text("练习，可选", "Practice, optional")
}
