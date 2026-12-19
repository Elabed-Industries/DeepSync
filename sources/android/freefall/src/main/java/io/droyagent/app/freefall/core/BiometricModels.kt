package io.droyagent.app.freefall.core

import io.droyagent.app.freefall.FreefallLocale

/**
 * Sensitive areas protected by Android BiometricPrompt (with device credential fallback).
 */
enum class BiometricScope(
    private val englishTitle: String,
    private val englishPromptTitle: String,
    private val englishPromptSubtitle: String,
) {
    SAFETY_ACTIONS(
        "Safety confirmation",
        "Confirm risky action",
        "Verify your identity to allow this action.",
    ),
    SAFETY_SETTINGS(
        "Safety settings",
        "Unlock safety settings",
        "Verify your identity to view or change safety checks.",
    ),
    MODEL_SETTINGS(
        "Model settings",
        "Unlock model settings",
        "Verify your identity to manage providers, endpoints, and API keys.",
    ),
    APP_NOTES(
        "Per-app notes",
        "Unlock per-app notes",
        "Verify your identity to view or edit encrypted per-app notes.",
    ),
    ;

    val title: String
        get() = FreefallLocale.text(
            when (this) {
                SAFETY_ACTIONS -> "安全确认"
                SAFETY_SETTINGS -> "安全设置"
                MODEL_SETTINGS -> "模型设置"
                APP_NOTES -> "应用备注"
            },
            englishTitle,
        )

    val promptTitle: String
        get() = FreefallLocale.text(
            when (this) {
                SAFETY_ACTIONS -> "确认高风险操作"
                SAFETY_SETTINGS -> "解锁安全设置"
                MODEL_SETTINGS -> "解锁模型设置"
                APP_NOTES -> "解锁应用备注"
            },
            englishPromptTitle,
        )

    val promptSubtitle: String
        get() = FreefallLocale.text(
            when (this) {
                SAFETY_ACTIONS -> "验证您的身份以允许此操作。"
                SAFETY_SETTINGS -> "验证您的身份以查看或更改安全检查。"
                MODEL_SETTINGS -> "验证您的身份以管理提供商、端点和 API 密钥。"
                APP_NOTES -> "验证您的身份以查看或编辑加密的应用备注。"
            },
            englishPromptSubtitle,
        )
}

enum class BiometricCapability(
    private val englishLabel: String,
    val isReady: Boolean,
) {
    READY("Biometrics or screen lock ready", true),
    NOT_ENROLLED("No biometrics or screen lock enrolled on this device", false),
    UNAVAILABLE("Biometric hardware is unavailable right now", false),
    NO_HARDWARE("This device does not support biometric authentication", false),
    UPDATE_REQUIRED("Security update required for biometrics", false),
    ;

    val label: String
        get() = FreefallLocale.text(
            when (this) {
                READY -> "已就绪：生物识别或屏幕锁定"
                NOT_ENROLLED -> "此设备未设置生物识别或屏幕锁定"
                UNAVAILABLE -> "生物识别硬件当前不可用"
                NO_HARDWARE -> "此设备不支持生物识别验证"
                UPDATE_REQUIRED -> "生物识别需要安全更新"
            },
            englishLabel,
        )
}
