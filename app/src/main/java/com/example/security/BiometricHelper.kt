package com.example.security

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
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

/**
 * Safely unwraps [ContextWrapper] layers to locate the hosting [FragmentActivity]
 * required by AndroidX [BiometricPrompt] on Android 9 (API 28) and above.
 */
tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext?.findFragmentActivity()
    else -> null
}

object BiometricHelper {

    fun findFragmentActivity(context: Context): FragmentActivity? = context.findFragmentActivity()

    /**
     * Pure-Kotlin decision helper for biometric hardware capability resolution so both
     * Android runtime and JVM unit tests share exact Android 9 (API 28) compatibility rules.
     */
    internal fun resolveHardwareStatus(
        sdkInt: Int,
        canAuthenticateWeakResult: Int,
        hasLegacyHardware: Boolean,
        hasLegacyEnrolled: Boolean,
        hasFingerprintFeature: Boolean
    ): BiometricHardwareStatus {
        if (canAuthenticateWeakResult == BiometricManager.BIOMETRIC_SUCCESS) {
            return BiometricHardwareStatus.AVAILABLE
        }

        // Permissive detection on Android 9 / API 28 (< R / < Q), e.g., Samsung Galaxy S8 Active:
        // BiometricManager may return BIOMETRIC_STATUS_UNKNOWN or an error quirk even when
        // FingerprintManagerCompat detects a physical sensor and enrolled fingerprints.
        if (sdkInt < Build.VERSION_CODES.R) {
            if (hasLegacyEnrolled) {
                return BiometricHardwareStatus.AVAILABLE
            }
            if (hasLegacyHardware) {
                return BiometricHardwareStatus.NONE_ENROLLED
            }
            if (canAuthenticateWeakResult == BiometricManager.BIOMETRIC_STATUS_UNKNOWN && hasFingerprintFeature) {
                return BiometricHardwareStatus.AVAILABLE
            }
        }

        return when (canAuthenticateWeakResult) {
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricHardwareStatus.NONE_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricHardwareStatus.HARDWARE_UNAVAILABLE
            BiometricManager.BIOMETRIC_STATUS_UNKNOWN -> {
                if (hasLegacyEnrolled || hasFingerprintFeature) {
                    BiometricHardwareStatus.AVAILABLE
                } else {
                    BiometricHardwareStatus.UNSUPPORTED
                }
            }
            else -> {
                when {
                    hasLegacyEnrolled -> BiometricHardwareStatus.AVAILABLE
                    hasLegacyHardware -> BiometricHardwareStatus.NONE_ENROLLED
                    else -> BiometricHardwareStatus.UNSUPPORTED
                }
            }
        }
    }

    fun checkBiometricStatus(context: Context): BiometricHardwareStatus {
        return try {
            val biometricManager = BiometricManager.from(context)
            val resWeak = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            if (resWeak == BiometricManager.BIOMETRIC_SUCCESS) {
                return BiometricHardwareStatus.AVAILABLE
            }

            val fm = runCatching { FingerprintManagerCompat.from(context) }.getOrNull()
            val hasLegacyHardware = fm?.isHardwareDetected == true
            val hasLegacyEnrolled = hasLegacyHardware && fm?.hasEnrolledFingerprints() == true
            val hasFingerprintFeature = runCatching {
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
            }.getOrDefault(false)

            resolveHardwareStatus(
                sdkInt = Build.VERSION.SDK_INT,
                canAuthenticateWeakResult = resWeak,
                hasLegacyHardware = hasLegacyHardware,
                hasLegacyEnrolled = hasLegacyEnrolled,
                hasFingerprintFeature = hasFingerprintFeature
            )
        } catch (_: Exception) {
            try {
                val fm = FingerprintManagerCompat.from(context)
                when {
                    fm.isHardwareDetected && fm.hasEnrolledFingerprints() -> BiometricHardwareStatus.AVAILABLE
                    fm.isHardwareDetected -> BiometricHardwareStatus.NONE_ENROLLED
                    else -> BiometricHardwareStatus.UNSUPPORTED
                }
            } catch (_: Exception) {
                BiometricHardwareStatus.UNSUPPORTED
            }
        }
    }

    fun checkStrongBiometricStatus(context: Context): BiometricHardwareStatus =
        checkBiometricStatus(context)

    fun isStrongBiometricAvailable(context: Context): Boolean {
        return checkBiometricStatus(context) == BiometricHardwareStatus.AVAILABLE
    }

    fun isBiometricAvailable(context: Context): Boolean {
        return checkBiometricStatus(context) != BiometricHardwareStatus.UNSUPPORTED
    }

    fun openBiometricEnrollSettings(context: Context) {
        val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    /**
     * Launches AndroidX [BiometricPrompt] WITHOUT a CryptoObject using [BiometricManager.Authenticators.BIOMETRIC_WEAK]
     * and an explicit negative button (never DEVICE_CREDENTIAL on API < 30), ensuring reliable fingerprint
     * authentication on Android 9 (API 28) Samsung devices as well as modern Android releases.
     */
    fun showStrongBiometricPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String = "Use PIN / Password",
        onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
        onError: (Int, CharSequence) -> Unit,
        onFailed: () -> Unit = {}
    ) {
        try {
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
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .build()

            biometricPrompt.authenticate(promptInfo)
        } catch (e: Exception) {
            onError(-1, e.localizedMessage ?: e.javaClass.simpleName ?: "Biometric authentication unavailable")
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
