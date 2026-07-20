package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.data.repository.RimontRepository
import com.example.security.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthenticationUnitTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: RimontRepository
    private lateinit var smsService: SmsService
    private lateinit var authService: PhoneOtpAuthService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Create in-memory Room database for fast, fully-contained database testing
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RimontRepository(db)

        // Mock SMS Service
        smsService = object : SmsService {
            override suspend fun sendSms(to: String, message: String): Boolean {
                // Return false if phone number is a sandbox simulated one, simulating Twilio bypass
                return !to.startsWith("081")
            }
        }

        authService = PhoneOtpAuthService(repository, smsService)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testJwtGenerationAndVerification() {
        val secret = "my_super_duper_secure_jwt_secret_key_12345"
        val subject = "user_99214"
        val claims = mapOf(
            "role" to "user",
            "phone" to "08012345678"
        )

        // Generate token valid for 1 hour
        val token = JwtHelper.generateToken(subject, claims, 3600 * 1000L, secret)
        assertNotNull(token)
        assertTrue(token.split(".").size == 3)

        // Verify and parse
        val parsedClaims = JwtHelper.verifyAndParse(token, secret)
        assertNotNull(parsedClaims)
        assertEquals(subject, parsedClaims?.get("sub"))
        assertEquals("user", parsedClaims?.get("role"))
        assertEquals("08012345678", parsedClaims?.get("phone"))
    }

    @Test
    fun testJwtTamperedTokenRejected() {
        val secret = "my_super_duper_secure_jwt_secret_key_12345"
        val subject = "user_99214"
        val claims = mapOf("role" to "user")

        val token = JwtHelper.generateToken(subject, claims, 3600 * 1000L, secret)
        val parts = token.split(".")
        
        // Tamper payload component
        val tamperedToken = "${parts[0]}.eyJob25leXBvdCI6dHJ1ZX0=.${parts[2]}"
        val parsed = JwtHelper.verifyAndParse(tamperedToken, secret)
        assertNull(parsed)
    }

    @Test
    fun testJwtExpiredTokenRejected() {
        val secret = "my_super_duper_secure_jwt_secret_key_12345"
        val subject = "user_99214"
        val claims = mapOf("role" to "user")

        // Expiry of -10 seconds to simulate elapsed expiration window
        val expiredToken = JwtHelper.generateToken(subject, claims, -10 * 1000L, secret)
        val parsed = JwtHelper.verifyAndParse(expiredToken, secret)
        assertNull(parsed)
    }

    @Test
    fun testRequestOtpSuccess() = runTest {
        val phone = "08123456789"
        val result = authService.requestOtp(phone)
        
        assertTrue(result is AuthResult.Success)
        val successMsg = (result as AuthResult.Success).data
        assertTrue(successMsg.contains("generated") || successMsg.contains("successfully"))
    }

    @Test
    fun testRequestOtpInvalidPhoneRejected() = runTest {
        val phone = "123" // Too short
        val result = authService.requestOtp(phone)
        
        assertTrue(result is AuthResult.Error)
        assertEquals("Phone number must be at least 10 digits.", (result as AuthResult.Error).message)
    }

    @Test
    fun testLoginSuccessWithCorrectOtp() = runTest {
        val phone = "08123456789"
        
        // Setup initial default user profile in db to prevent onboarding complete error
        repository.saveUserProfile(UserProfile(id = 1, phoneNumber = phone, hasCompletedOnboarding = true))

        // Request code
        val reqResult = authService.requestOtp(phone)
        assertTrue(reqResult is AuthResult.Success)

        // Login (using demo static fallback code "1234" for this dummy phone)
        val loginResult = authService.login(PhoneOtpMethod(phone, "1234"))
        assertTrue(loginResult is AuthResult.Success)

        val session = (loginResult as AuthResult.Success).data
        assertNotNull(session.accessToken)
        assertNotNull(session.refreshToken)
        
        // Verify database entry
        val savedAuth = repository.getSecureAuthSnapshot()
        assertNotNull(savedAuth)
        assertNotNull(savedAuth?.accessToken)
    }

    @Test
    fun testLoginFailsWithIncorrectOtp() = runTest {
        val phone = "08123456789"
        
        authService.requestOtp(phone)
        val loginResult = authService.login(PhoneOtpMethod(phone, "9999")) // incorrect
        
        assertTrue(loginResult is AuthResult.Error)
        assertEquals("The OTP code entered is incorrect.", (loginResult as AuthResult.Error).message)
    }

    @Test
    fun testLogoutClearsSession() = runTest {
        val phone = "08123456789"
        repository.saveUserProfile(UserProfile(id = 1, phoneNumber = phone, hasCompletedOnboarding = true))

        authService.requestOtp(phone)
        val loginResult = authService.login(PhoneOtpMethod(phone, "1234"))
        assertTrue(loginResult is AuthResult.Success)

        // Verify session persists
        var savedAuth = repository.getSecureAuthSnapshot()
        assertNotNull(savedAuth)

        // Perform Logout
        val loggedOut = authService.logout()
        assertTrue(loggedOut)

        // Verify session deleted on logout
        savedAuth = repository.getSecureAuthSnapshot()
        assertNull(savedAuth)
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
