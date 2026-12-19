package io.droyagent.app.freefall.core
import io.droyagent.app.freefall.FreefallLocale

/**
 * Pure safety gate & kill switch logic ported from FreefallCore `Safety.swift`.
 * Risky actions (sending, deleting, buying, paying, credentials, quitting an app,
 * closing a window/tab) require explicit confirmation before running.
 */
class KillSwitch(private val windowMs: Long = 1000L) {
    private var lastEscapeMs: Long? = null
    var reason: String? = null
        private set
    val stopped: Boolean get() = reason != null

    fun onEscape(nowMs: Long = System.currentTimeMillis()): Boolean {
        val prev = lastEscapeMs
        if (prev != null && nowMs - prev in 0L..windowMs) {
            trigger(FreefallLocale.text("连续按两次 Esc", "Esc pressed twice"))
            lastEscapeMs = null
            return true
        }
        lastEscapeMs = nowMs
        return false
    }

    fun trigger(why: String) {
        if (reason == null) reason = why
    }

    fun reset() {
        reason = null
        lastEscapeMs = null
    }
}

data class RiskAssessment(
    val needsConfirmation: Boolean,
    val alwaysAsk: Boolean = false,
    val reason: String = "",
    val summary: String = "",
)

object SafetyGate {
    private val alwaysAskPatterns = listOf(
        Regex("\\b(quit|exit|close\\s+window|close\\s+tab|cmd\\+q|ctrl\\+q|cmd\\+w|ctrl\\+w|alt\\+f4)\\b", RegexOption.IGNORE_CASE),
    )

    private val riskyPatterns: List<Pair<String, Regex>> get() = listOf(
        FreefallLocale.text("发送消息或邮件", "Sending a message or email") to Regex("\\b(send|email|reply|post|tweet|publish|submit|dm)\\b", RegexOption.IGNORE_CASE),
        FreefallLocale.text("删除数据", "Deleting data") to Regex("\\b(delete|remove|trash|erase|drop|wipe|clear\\s+all|rm\\b)\\b", RegexOption.IGNORE_CASE),
        FreefallLocale.text("购买或支付", "Purchase or payment") to Regex("\\b(buy|pay|purchase|checkout|order|transfer|wire|charge|subscribe)\\b", RegexOption.IGNORE_CASE),
        FreefallLocale.text("输入凭据", "Entering credentials") to Regex("\\b(password|passcode|pin|otp|credit\\s+card|cvv|ssn|secret|api\\s*key)\\b", RegexOption.IGNORE_CASE),
    )

    fun evaluate(
        userRequest: String,
        command: Command,
        line: String,
        confirmRiskyEnabled: Boolean,
        mode: InputMode,
    ): RiskAssessment {
        if (mode == InputMode.DRY_RUN || mode == InputMode.GUIDE || !command.isMutating) {
            return RiskAssessment(needsConfirmation = false)
        }
        val combined = "$userRequest $line"
        for (pattern in alwaysAskPatterns) {
            if (pattern.containsMatchIn(combined)) {
                return RiskAssessment(
                    needsConfirmation = true,
                    alwaysAsk = true,
                    reason = FreefallLocale.text("退出应用或关闭窗口始终需要确认。", "Quitting an app or closing a window always asks."),
                    summary = CommandParser.describe(command),
                )
            }
        }
        if (confirmRiskyEnabled) {
            for ((label, pattern) in riskyPatterns) {
                if (pattern.containsMatchIn(combined)) {
                    return RiskAssessment(
                        needsConfirmation = true,
                        alwaysAsk = false,
                        reason = label,
                        summary = "$label: ${CommandParser.describe(command)}",
                    )
                }
            }
        }
        return RiskAssessment(needsConfirmation = false)
    }
}
