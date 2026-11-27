package com.example.security

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.hardware.fingerprint.FingerprintManagerCompat
import androidx.fragment.app.FragmentActivity
import java.util.concurrent.Executor

enum class BiometricHardwareStatus {
    AVAILABLE,
    NONE_ENROLLED,
    HARDWARE_UNAVAILABLE,
    UNSUPPORTED
}

object BiometricHelper {

    fun checkStrongBiometricStatus(context: Context): BiometricHardwareStatus {
        return try {
            val biometricManager = BiometricManager.from(context)
            val authsStrong = BiometricManager.Authenticators.BIOMETRIC_STRONG
            val authsStrongOrWeak = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK

            val res1 = biometricManager.canAuthenticate(authsStrong)
            if (res1 == BiometricManager.BIOMETRIC_SUCCESS) {
                return BiometricHardwareStatus.AVAILABLE
            }
            if (res1 == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                return BiometricHardwareStatus.NONE_ENROLLED
            }

            val res2 = biometricManager.canAuthenticate(authsStrongOrWeak)
            if (res2 == BiometricManager.BIOMETRIC_SUCCESS) {
                return BiometricHardwareStatus.AVAILABLE
            }
            if (res2 == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                return BiometricHardwareStatus.NONE_ENROLLED
            }

            // Backward-compatible fallback for Android 9 / Samsung older API 28 devices via FingerprintManagerCompat
            val fm = FingerprintManagerCompat.from(context)
            if (fm.isHardwareDetected) {
                if (fm.hasEnrolledFingerprints()) {
                    BiometricHardwareStatus.AVAILABLE
                } else {
                    BiometricHardwareStatus.NONE_ENROLLED
                }
            } else {
                when {
                    res1 == BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE || res2 == BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                        BiometricHardwareStatus.HARDWARE_UNAVAILABLE
                    else -> BiometricHardwareStatus.UNSUPPORTED
                }
            }
        } catch (_: Exception) {
            try {
                val fm = FingerprintManagerCompat.from(context)
                if (fm.isHardwareDetected) {
                    if (fm.hasEnrolledFingerprints()) BiometricHardwareStatus.AVAILABLE else BiometricHardwareStatus.NONE_ENROLLED
                } else {
                    BiometricHardwareStatus.UNSUPPORTED
                }
            } catch (_: Exception) {
                BiometricHardwareStatus.UNSUPPORTED
            }
        }
    }

    fun isStrongBiometricAvailable(context: Context): Boolean {
        val status = checkStrongBiometricStatus(context)
        return status == BiometricHardwareStatus.AVAILABLE || status == BiometricHardwareStatus.NONE_ENROLLED
    }

    fun isBiometricAvailable(context: Context): Boolean {
        return checkStrongBiometricStatus(context) != BiometricHardwareStatus.UNSUPPORTED
    }

    fun openBiometricEnrollSettings(context: Context) {
        val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    fun showStrongBiometricPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String = "Use PIN / Password",
        onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
        onError: (Int, CharSequence) -> Unit,
        onFailed: () -> Unit = {}
    ) {
        val executor: Executor = ContextCompat.getMainExecutor(activity)
        val biometricPrompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onError(errorCode, errString)
                }

                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess(result)
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    onFailed()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText.ifBlank { "Use PIN / Password" })
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()

        try {
            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            onError(-1, e.localizedMessage ?: "Biometric authentication unavailable")
        }
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        title: String = "Biometric Verification",
        subtitle: String = "Verify your identity to proceed",
        onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
        onError: (Int, CharSequence) -> Unit,
        onFailed: () -> Unit
    ) {
        showStrongBiometricPrompt(
            activity = activity,
            title = title,
            subtitle = subtitle,
            negativeButtonText = "Use PIN / Password",
            onSuccess = onSuccess,
            onError = onError,
            onFailed = onFailed
        )
    }
}
