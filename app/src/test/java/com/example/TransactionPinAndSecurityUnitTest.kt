package com.example

import androidx.biometric.BiometricManager
import com.example.security.BiometricHardwareStatus
import com.example.security.BiometricHelper
import com.example.security.TransactionPinValidator
import com.example.security.session.UserSecurityPreferences
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionPinAndSecurityUnitTest {

    @Test
    fun `validateNewPin rejects non-four-digit inputs`() {
        val invalidLengthOrChars = listOf("", "1", "12", "123", "12345", "abcd", "12a4", "48 9")
        for (pin in invalidLengthOrChars) {
            val result = TransactionPinValidator.validateNewPin(pin)
            assertTrue("Expected '$pin' to be rejected", result is TransactionPinValidator.ValidationResult.Invalid)
        }
    }

    @Test
    fun `validateNewPin rejects weak repeated and sequential PINs`() {
        val weakPins = listOf(
            "0000", "1111", "2222", "5555", "9999",
            "0123", "1234", "2345", "6789",
            "9876", "8765", "4321", "3210",
            "1212", "2020", "2580", "1122"
        )
        for (pin in weakPins) {
            assertTrue("Expected weak PIN '$pin' to fail isWeakPin", TransactionPinValidator.isWeakPin(pin))
            val result = TransactionPinValidator.validateNewPin(pin)
            assertTrue("Expected weak PIN '$pin' to be Invalid", result is TransactionPinValidator.ValidationResult.Invalid)
        }
    }

    @Test
    fun `validateNewPin accepts strong 4-digit PINs`() {
        val strongPins = listOf("4829", "7391", "5083", "9146", "8402")
        for (pin in strongPins) {
            assertFalse("Expected '$pin' not to be weak", TransactionPinValidator.isWeakPin(pin))
            val result = TransactionPinValidator.validateNewPin(pin)
            assertEquals(TransactionPinValidator.ValidationResult.Valid, result)
        }
    }

    @Test
    fun `UserSecurityPreferences serializes cleanly without PIN fields`() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val prefs = UserSecurityPreferences(
            userId = "user-abc-123",
            fingerprintLoginEnabled = true,
            fingerprintTransferEnabled = true,
            hasTransactionPin = true,
            updatedAtEpochMs = 1764200000000L
        )
        val encoded = json.encodeToString(UserSecurityPreferences.serializer(), prefs)
        assertFalse(encoded.contains("transaction_pin_hash"))
        assertFalse(encoded.contains("rawPin"))
        val decoded = json.decodeFromString(UserSecurityPreferences.serializer(), encoded)
        assertEquals(prefs, decoded)
    }

    @Test
    fun `resolveHardwareStatus allows Android 9 Samsung API 28 when FingerprintManagerCompat detects enrolled fingerprints even if BiometricManager returns UNKNOWN or error`() {
        val unknownStatus = BiometricHelper.resolveHardwareStatus(
            sdkInt = 28,
            canAuthenticateWeakResult = BiometricManager.BIOMETRIC_STATUS_UNKNOWN,
            hasLegacyHardware = true,
            hasLegacyEnrolled = true,
            hasFingerprintFeature = true
        )
        assertEquals(BiometricHardwareStatus.AVAILABLE, unknownStatus)

        val quirkErrorStatus = BiometricHelper.resolveHardwareStatus(
            sdkInt = 28,
            canAuthenticateWeakResult = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            hasLegacyHardware = true,
            hasLegacyEnrolled = true,
            hasFingerprintFeature = true
        )
        assertEquals(BiometricHardwareStatus.AVAILABLE, quirkErrorStatus)
    }

    @Test
    fun `resolveHardwareStatus allows Android 9 when status is unknown and FEATURE_FINGERPRINT exists`() {
        val status = BiometricHelper.resolveHardwareStatus(
            sdkInt = 28,
            canAuthenticateWeakResult = BiometricManager.BIOMETRIC_STATUS_UNKNOWN,
            hasLegacyHardware = false,
            hasLegacyEnrolled = false,
            hasFingerprintFeature = true
        )
        assertEquals(BiometricHardwareStatus.AVAILABLE, status)
    }

    @Test
    fun `resolveHardwareStatus returns NONE_ENROLLED on API 28 when sensor exists without enrolled fingerprints`() {
        val status = BiometricHelper.resolveHardwareStatus(
            sdkInt = 28,
            canAuthenticateWeakResult = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
            hasLegacyHardware = true,
            hasLegacyEnrolled = false,
            hasFingerprintFeature = true
        )
        assertEquals(BiometricHardwareStatus.NONE_ENROLLED, status)
    }

    @Test
    fun `resolveHardwareStatus returns UNSUPPORTED when no fingerprint hardware is present`() {
        val status = BiometricHelper.resolveHardwareStatus(
            sdkInt = 28,
            canAuthenticateWeakResult = BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            hasLegacyHardware = false,
            hasLegacyEnrolled = false,
            hasFingerprintFeature = false
        )
        assertEquals(BiometricHardwareStatus.UNSUPPORTED, status)
    }
}
