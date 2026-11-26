package com.example

import com.example.data.repository.SupabaseAuthErrorCode
import com.example.data.repository.SupabaseAuthRepository
import com.example.data.repository.SupabaseAuthResult
import com.example.security.KeyStoreHelper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthenticationUnitTest {

    @Test
    fun testPhoneNormalizationConvertsNigerianLocalToE164() {
        assertEquals("+2348012345678", SupabaseAuthRepository.normalizePhoneE164("08012345678"))
        assertEquals("+2348012345678", SupabaseAuthRepository.normalizePhoneE164(" +234 801-234-5678 "))
        assertNull(SupabaseAuthRepository.normalizePhoneE164("123"))
        assertNull(SupabaseAuthRepository.normalizePhoneE164(""))
    }

    @Test
    fun testSupabasePhoneOtpRejectsInvalidPhoneWithoutCallingServer() = runTest {
        val repo = SupabaseAuthRepository()
        val result = repo.requestPhoneOtp("123")

        assertTrue(result is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (result as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testSupabasePhoneOtpRejectsFourDigitCodeWithoutCallingServer() = runTest {
        val repo = SupabaseAuthRepository()
        val result = repo.verifyPhoneOtp("+2348012345678", "1234")

        assertTrue(result is SupabaseAuthResult.Error)
        val error = result as SupabaseAuthResult.Error
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, error.code)
        assertTrue(error.message.contains("6 digits"))
    }

    @Test
    fun testKeyStoreHelperFallbackConsistency() {
        val sensitive = "super_secret_pin_9876"
        val encrypted = KeyStoreHelper.encrypt(sensitive)
        val decrypted = KeyStoreHelper.decrypt(encrypted)

        // Ensure key remains uncorrupted through encryption/decryption cycles
        assertEquals(sensitive, decrypted)
    }
}
