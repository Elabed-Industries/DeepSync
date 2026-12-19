package io.droyagent.app.freefall.data
import io.droyagent.app.freefall.FreefallLocale

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import io.droyagent.app.freefall.core.BiometricCapability
import io.droyagent.app.freefall.core.BiometricScope

/**
 * Thin wrapper around AndroidX BiometricPrompt using strong biometrics
 * with device credential (PIN/pattern/password) fallback.
 */
object BiometricAuthManager {

    private fun allowedAuthenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

    fun capability(context: Context): BiometricCapability {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(allowedAuthenticators())) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricCapability.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricCapability.NOT_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricCapability.UNAVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricCapability.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricCapability.UPDATE_REQUIRED
            else -> BiometricCapability.UNAVAILABLE
        }
    }

    /**
     * Shows the system BiometricPrompt dialog.
     * Calls [onSuccess] only on verified authentication; fails closed otherwise.
     */
    fun authenticate(
        activity: FragmentActivity,
        scope: BiometricScope,
        description: String? = null,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val status = capability(activity)
        if (!status.isReady) {
            onError(status.label)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                val message = when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_CANCELED,
                    -> FreefallLocale.text("验证已取消。", "Authentication cancelled.")
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
                    -> FreefallLocale.text("尝试次数过多。请稍后重试或解锁设备。", "Too many attempts. Try again later or unlock your device.")
                    else -> errString.toString().ifBlank { FreefallLocale.text("验证失败。", "Authentication failed.") }
                }
                onError(message)
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                // System prompt remains open for retry; do not unlock.
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(scope.promptTitle)
            .setSubtitle(scope.promptSubtitle)
            .setConfirmationRequired(true)
            .setAllowedAuthenticators(allowedAuthenticators())

        if (!description.isNullOrBlank()) {
            infoBuilder.setDescription(description)
        }

        runCatching {
            prompt.authenticate(infoBuilder.build())
        }.onFailure { err ->
            onError(err.localizedMessage ?: FreefallLocale.text("无法启动生物识别提示。", "Unable to start biometric prompt."))
        }
    }

    fun openEnrollSettings(context: Context) {
        val enrollIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(
                    Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                )
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        runCatching {
            context.startActivity(enrollIntent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }
    }
}

fun Context.findFragmentActivity(): FragmentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is FragmentActivity) return current
        current = current.baseContext
    }
    return null
}
