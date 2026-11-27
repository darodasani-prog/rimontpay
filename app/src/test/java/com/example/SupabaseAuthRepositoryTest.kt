package com.example

import com.example.data.repository.*
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for SupabaseAuthRepository and its domain contracts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseAuthRepositoryTest {

    private lateinit var realRepository: SupabaseAuthRepository

    @Before
    fun setup() {
        realRepository = SupabaseAuthRepository()
    }

    @Test
    fun testSessionTokensAreProtectedInToString() {
        val session = SupabaseUserSession(
            userId = "usr-12345",
            email = "test@rimontpay.com",
            accessToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.sensitive_access_token",
            refreshToken = "sensitive_refresh_token_xyz987",
            expiresAtEpochSeconds = 1730375800L,
            isEmailConfirmed = true
        )

        val stringRepr = session.toString()
        assertFalse("Access token must not appear in toString", stringRepr.contains("sensitive_access_token"))
        assertFalse("Refresh token must not appear in toString", stringRepr.contains("sensitive_refresh_token_xyz987"))
        assertTrue("Tokens should be marked as protected", stringRepr.contains("tokens=[PROTECTED]"))
        assertTrue("User ID should be included", stringRepr.contains("usr-12345"))
    }

    @Test
    fun testSignUpValidationFailsForInvalidEmail() = runTest {
        val result = realRepository.signUpWithEmail("invalid-email-no-at", "securepassword123")
        assertTrue("Should return Error for invalid email format", result is SupabaseAuthResult.Error)
        val error = result as SupabaseAuthResult.Error
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, error.code)
    }

    @Test
    fun testSignUpValidationFailsForPasswordUnder12Characters() = runTest {
        // Test short password
        val shortResult = realRepository.signUpWithEmail("valid@example.com", "shortPass")
        assertTrue("Should return Error for password under 12 chars", shortResult is SupabaseAuthResult.Error)
        val shortError = shortResult as SupabaseAuthResult.Error
        assertEquals(SupabaseAuthErrorCode.WEAK_PASSWORD, shortError.code)
        assertTrue(shortError.message.contains("12"))

        // Test 11-character password (boundary check)
        val elevenCharResult = realRepository.signUpWithEmail("valid@example.com", "Abcdef12345")
        assertTrue("Should return Error for 11-char password", elevenCharResult is SupabaseAuthResult.Error)
        val elevenCharError = elevenCharResult as SupabaseAuthResult.Error
        assertEquals(SupabaseAuthErrorCode.WEAK_PASSWORD, elevenCharError.code)
    }

    @Test
    fun testSignInValidationFailsForBlankEmailOrPassword() = runTest {
        val blankEmailResult = realRepository.signInWithEmail("", "somePassword123!")
        assertTrue(blankEmailResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (blankEmailResult as SupabaseAuthResult.Error).code)

        val blankPasswordResult = realRepository.signInWithEmail("valid@example.com", "")
        assertTrue(blankPasswordResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (blankPasswordResult as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testRequestEmailOtpValidationFailsForInvalidEmail() = runTest {
        val result = realRepository.requestEmailOtp("notanemail")
        assertTrue(result is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (result as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testVerifyEmailOtpValidationFailsForInvalidOtpFormat() = runTest {
        // Blank token
        val blankTokenResult = realRepository.verifyEmailOtp("user@example.com", "")
        assertTrue(blankTokenResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (blankTokenResult as SupabaseAuthResult.Error).code)

        // Invalid length: 6 digits instead of required 8 digits
        val sixDigitResult = realRepository.verifyEmailOtp("user@example.com", "123456")
        assertTrue(sixDigitResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (sixDigitResult as SupabaseAuthResult.Error).code)
        assertTrue((sixDigitResult as SupabaseAuthResult.Error).message.contains("8 digits"))

        // Invalid length: 9 digits
        val nineDigitResult = realRepository.verifyEmailOtp("user@example.com", "123456789")
        assertTrue(nineDigitResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (nineDigitResult as SupabaseAuthResult.Error).code)

        // Non-numeric 8 characters
        val nonNumericResult = realRepository.verifyEmailOtp("user@example.com", "1234abcd")
        assertTrue(nonNumericResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (nonNumericResult as SupabaseAuthResult.Error).code)

        // Blank email
        val blankEmailResult = realRepository.verifyEmailOtp("", "12345678")
        assertTrue(blankEmailResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (blankEmailResult as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testRegistrationDoesNotTreatUnconfirmedEmailAsAuthenticated() = runTest {
        // Test contract behavior with a Fake repository simulating unconfirmed email registration
        val fakeRepository = FakeSupabaseAuthRepository(autoConfirmEmails = false)
        val result = fakeRepository.signUpWithEmail("newuser@example.com", "SecurePassword123!")

        assertTrue(
            "Registration with unconfirmed email must return EmailConfirmationRequired, NOT Authenticated",
            result is SupabaseAuthResult.EmailConfirmationRequired
        )

        val confirmationRequired = result as SupabaseAuthResult.EmailConfirmationRequired
        assertEquals("newuser@example.com", confirmationRequired.email)
        assertNull("Unconfirmed user should not have an active session", fakeRepository.getCurrentSession())
    }

    @Test
    fun testEmailOtpVerificationEstablishesAuthenticatedSession() = runTest {
        val fakeRepository = FakeSupabaseAuthRepository(autoConfirmEmails = false)
        fakeRepository.requestEmailOtp("otpuser@example.com")

        // Verifying with invalid 8-digit code fails
        val invalidResult = fakeRepository.verifyEmailOtp("otpuser@example.com", "99999999")
        assertTrue(invalidResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (invalidResult as SupabaseAuthResult.Error).code)

        // Verifying with correct 8-digit code authenticates
        val successResult = fakeRepository.verifyEmailOtp("otpuser@example.com", "12345678")
        assertTrue(successResult is SupabaseAuthResult.Authenticated)
        val session = (successResult as SupabaseAuthResult.Authenticated).session
        assertEquals("otpuser@example.com", session.email)
        assertTrue(session.isEmailConfirmed)
        assertNotNull(fakeRepository.getCurrentSession())

        // Sign out clears the session
        fakeRepository.signOut()
        assertNull(fakeRepository.getCurrentSession())
    }

    @Test
    fun testRequestPhoneOtpValidationFailsForInvalidPhone() = runTest {
        val result = realRepository.requestPhoneOtp("123")
        assertTrue(result is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (result as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testVerifyPhoneOtpValidationFailsForInvalidOtpFormat() = runTest {
        val blankResult = realRepository.verifyPhoneOtp("+2348012345678", "")
        assertTrue(blankResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (blankResult as SupabaseAuthResult.Error).code)

        val fourDigitResult = realRepository.verifyPhoneOtp("+2348012345678", "1234")
        assertTrue(fourDigitResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (fourDigitResult as SupabaseAuthResult.Error).code)

        val nonNumericResult = realRepository.verifyPhoneOtp("+2348012345678", "1234ab")
        assertTrue(nonNumericResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (nonNumericResult as SupabaseAuthResult.Error).code)

        val invalidPhoneResult = realRepository.verifyPhoneOtp("notaphone", "123456")
        assertTrue(invalidPhoneResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (invalidPhoneResult as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testPhoneOtpVerificationEstablishesAuthenticatedSession() = runTest {
        val fakeRepository = FakeSupabaseAuthRepository(autoConfirmEmails = false)
        val sentResult = fakeRepository.requestPhoneOtp("08012345678")
        assertTrue(sentResult is SupabaseAuthResult.OtpSent)
        assertEquals("+2348012345678", (sentResult as SupabaseAuthResult.OtpSent).phone)

        val invalidResult = fakeRepository.verifyPhoneOtp("+2348012345678", "999999")
        assertTrue(invalidResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (invalidResult as SupabaseAuthResult.Error).code)

        val successResult = fakeRepository.verifyPhoneOtp("+2348012345678", "654321")
        assertTrue(successResult is SupabaseAuthResult.Authenticated)
        val session = (successResult as SupabaseAuthResult.Authenticated).session
        assertEquals("+2348012345678", session.phone)
        assertTrue(session.isPhoneConfirmed)
        assertNotNull(fakeRepository.getCurrentSession())
    }

    @Test
    fun testDeriveRimontAccountNumberFromNigerianPhoneFormats() {
        assertEquals("8031234567", SupabaseAuthRepository.deriveRimontAccountNumberFromPhone("08031234567"))
        assertEquals("8031234567", SupabaseAuthRepository.deriveRimontAccountNumberFromPhone("+2348031234567"))
        assertEquals("8031234567", SupabaseAuthRepository.deriveRimontAccountNumberFromPhone("234 803-123-4567"))
        assertEquals("8031234567", SupabaseAuthRepository.deriveRimontAccountNumberFromPhone("8031234567"))
        assertNull(SupabaseAuthRepository.deriveRimontAccountNumberFromPhone("+14155552671"))
        assertNull(SupabaseAuthRepository.deriveRimontAccountNumberFromPhone("12345"))
    }

    @Test
    fun testUnifiedSignUpValidationRejectsInvalidFieldsWithoutServerCall() = runTest {
        val shortNameResult = realRepository.signUpWithDetails(
            fullName = "A",
            phone = "08031234567",
            email = "ada@rimontpay.com",
            password = "StrongPassword123!"
        )
        assertTrue(shortNameResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (shortNameResult as SupabaseAuthResult.Error).code)

        val badPhoneResult = realRepository.signUpWithDetails(
            fullName = "Ada Okafor",
            phone = "12345",
            email = "ada@rimontpay.com",
            password = "StrongPassword123!"
        )
        assertTrue(badPhoneResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_CREDENTIALS, (badPhoneResult as SupabaseAuthResult.Error).code)

        val weakPassResult = realRepository.signUpWithDetails(
            fullName = "Ada Okafor",
            phone = "08031234567",
            email = "ada@rimontpay.com",
            password = "short"
        )
        assertTrue(weakPassResult is SupabaseAuthResult.Error)
        assertEquals(SupabaseAuthErrorCode.WEAK_PASSWORD, (weakPassResult as SupabaseAuthResult.Error).code)
    }

    @Test
    fun testUnifiedSignUpAndPhoneSignInContractFlow() = runTest {
        val fakeRepository = FakeSupabaseAuthRepository(autoConfirmEmails = true)
        val signUpResult = fakeRepository.signUpWithDetails(
            fullName = "Ada Okafor",
            phone = "08031234567",
            email = "ada@rimontpay.com",
            password = "StrongPassword123!"
        )
        assertTrue(signUpResult is SupabaseAuthResult.Authenticated)
        val createdSession = (signUpResult as SupabaseAuthResult.Authenticated).session
        assertEquals("+2348031234567", createdSession.phone)
        assertEquals("Ada Okafor", createdSession.fullName)

        fakeRepository.signOut()
        assertNull(fakeRepository.getCurrentSession())

        val signInByPhone = fakeRepository.signInWithIdentifier("8031234567", "StrongPassword123!")
        assertTrue(signInByPhone is SupabaseAuthResult.Authenticated)
        assertEquals("ada@rimontpay.com", (signInByPhone as SupabaseAuthResult.Authenticated).session.email)
    }
}

/**
 * In-memory Fake repository for testing contract flows and UI integration without live backend calls.
 */
class FakeSupabaseAuthRepository(
    private val autoConfirmEmails: Boolean = false
) : ISupabaseAuthRepository {

    private val _sessionStatus = MutableStateFlow<SessionStatus>(SessionStatus.NotAuthenticated(false))
    override val sessionStatus: StateFlow<SessionStatus> = _sessionStatus.asStateFlow()

    private var currentSession: SupabaseUserSession? = null
    private val validOtps = mutableMapOf<String, String>()
    private val phoneToEmail = mutableMapOf<String, String>()

    override fun getCurrentSession(): SupabaseUserSession? = currentSession

    override fun getCurrentUser(): UserInfo? = null

    override suspend fun signUpWithEmail(
        email: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        val userId = "user-${System.currentTimeMillis()}"
        if (!autoConfirmEmails) {
            return SupabaseAuthResult.EmailConfirmationRequired(userId = userId, email = email)
        }
        val session = SupabaseUserSession(
            userId = userId,
            email = email,
            accessToken = "fake_access_token_$userId",
            refreshToken = "fake_refresh_token_$userId",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        currentSession = session
        return SupabaseAuthResult.Authenticated(session)
    }

    override suspend fun signUpWithDetails(
        fullName: String,
        phone: String,
        email: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(phone) ?: phone
        phoneToEmail[normalizedPhone] = email.lowercase()
        val userId = "user-unified-${email.hashCode()}"
        if (!autoConfirmEmails) {
            return SupabaseAuthResult.EmailConfirmationRequired(userId = userId, email = email)
        }
        val session = SupabaseUserSession(
            userId = userId,
            email = email.lowercase(),
            accessToken = "fake_access_token_$userId",
            refreshToken = "fake_refresh_token_$userId",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true,
            phone = normalizedPhone,
            fullName = fullName
        )
        currentSession = session
        return SupabaseAuthResult.Authenticated(session)
    }

    override suspend fun signInWithEmail(
        email: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        val userId = "user-login-${email.hashCode()}"
        val session = SupabaseUserSession(
            userId = userId,
            email = email,
            accessToken = "fake_access_token_$userId",
            refreshToken = "fake_refresh_token_$userId",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        currentSession = session
        return SupabaseAuthResult.Authenticated(session)
    }

    override suspend fun resolveEmailByPhone(phoneInput: String): PhoneEmailLookupResult {
        val normalized = SupabaseAuthRepository.normalizePhoneE164(phoneInput) ?: phoneInput.trim()
        val found = phoneToEmail[normalized]
        return if (found != null) PhoneEmailLookupResult.Found(found) else PhoneEmailLookupResult.NotFound
    }

    override suspend fun signInWithIdentifier(
        identifier: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        val trimmed = identifier.trim()
        if (trimmed.contains("@")) {
            return signInWithEmail(trimmed.lowercase(), password)
        }
        return when (val lookup = resolveEmailByPhone(trimmed)) {
            is PhoneEmailLookupResult.Found -> signInWithEmail(lookup.email, password)
            is PhoneEmailLookupResult.NotFound -> SupabaseAuthResult.Error(
                SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                "No account matches that phone number and password."
            )
            is PhoneEmailLookupResult.Error -> SupabaseAuthResult.Error(lookup.code, lookup.message)
        }
    }

    override suspend fun requestEmailOtp(
        email: String,
        createUser: Boolean
    ): SupabaseAuthResult<Unit> {
        validOtps[email] = "12345678"
        return SupabaseAuthResult.OtpSent(email, "OTP code sent")
    }

    override suspend fun verifyEmailOtp(
        email: String,
        token: String,
        otpType: OtpType.Email
    ): SupabaseAuthResult<SupabaseUserSession> {
        val expected = validOtps[email] ?: "12345678"
        if (token != expected) {
            return SupabaseAuthResult.Error(SupabaseAuthErrorCode.INVALID_OTP, "Invalid OTP token")
        }
        val userId = "user-otp-${email.hashCode()}"
        val session = SupabaseUserSession(
            userId = userId,
            email = email,
            accessToken = "fake_access_token_$userId",
            refreshToken = "fake_refresh_token_$userId",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        currentSession = session
        return SupabaseAuthResult.Authenticated(session)
    }

    override suspend fun requestPhoneOtp(
        phone: String,
        createUser: Boolean
    ): SupabaseAuthResult<Unit> {
        val normalized = SupabaseAuthRepository.normalizePhoneE164(phone)
            ?: return SupabaseAuthResult.Error(SupabaseAuthErrorCode.INVALID_CREDENTIALS, "Invalid phone number")
        validOtps[normalized] = "654321"
        return SupabaseAuthResult.OtpSent(message = "Verification code sent via SMS.", phone = normalized)
    }

    override suspend fun verifyPhoneOtp(
        phone: String,
        token: String,
        otpType: OtpType.Phone
    ): SupabaseAuthResult<SupabaseUserSession> {
        val normalized = SupabaseAuthRepository.normalizePhoneE164(phone)
            ?: return SupabaseAuthResult.Error(SupabaseAuthErrorCode.INVALID_CREDENTIALS, "Invalid phone number")
        val expected = validOtps[normalized] ?: "654321"
        if (token != expected) {
            return SupabaseAuthResult.Error(SupabaseAuthErrorCode.INVALID_OTP, "Invalid OTP token")
        }
        val userId = "user-phone-otp-${normalized.hashCode()}"
        val session = SupabaseUserSession(
            userId = userId,
            email = null,
            accessToken = "fake_access_token_$userId",
            refreshToken = "fake_refresh_token_$userId",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = false,
            phone = normalized,
            isPhoneConfirmed = true
        )
        currentSession = session
        return SupabaseAuthResult.Authenticated(session)
    }

    override suspend fun getPasskeyAuthenticationOptions(): PasskeyOptionsResult {
        return PasskeyOptionsResult.Ready(
            challengeId = "challenge-test-123",
            optionsJson = """{"challenge":"dGVzdC1jaGFsbGVuZ2U","rpId":"idslagsjakkuoapejrtx.supabase.co","userVerification":"preferred"}"""
        )
    }

    override suspend fun verifyPasskeyAuthentication(
        challengeId: String,
        credentialJson: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        val userId = "user-passkey-${challengeId.hashCode()}"
        val session = SupabaseUserSession(
            userId = userId,
            email = "passkey@rimontpay.com",
            accessToken = "fake_access_token_$userId",
            refreshToken = "fake_refresh_token_$userId",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        currentSession = session
        return SupabaseAuthResult.Authenticated(session)
    }

    override suspend fun getPasskeyRegistrationOptions(): PasskeyOptionsResult {
        return PasskeyOptionsResult.Ready(
            challengeId = "reg-challenge-test-123",
            optionsJson = """{"challenge":"dGVzdC1yZWctY2hhbGxlbmdl","rp":{"id":"idslagsjakkuoapejrtx.supabase.co","name":"RimontPay"}}"""
        )
    }

    override suspend fun verifyPasskeyRegistration(
        challengeId: String,
        credentialJson: String,
        friendlyName: String?
    ): SupabaseAuthResult<Unit> {
        return SupabaseAuthResult.OtpSent(message = "Passkey registered successfully.")
    }

    override suspend fun signOut(): Result<Unit> {
        currentSession = null
        _sessionStatus.value = SessionStatus.NotAuthenticated(true)
        return Result.success(Unit)
    }

    override suspend fun signOutDetailed(): SupabaseSignOutResult {
        signOut()
        return SupabaseSignOutResult.ServerAndLocalRevocation
    }

    override suspend fun refreshSession(): SupabaseAuthResult<SupabaseUserSession> {
        val s = currentSession ?: return SupabaseAuthResult.Error(SupabaseAuthErrorCode.SESSION_EXPIRED, "No active session")
        return SupabaseAuthResult.Authenticated(s)
    }
}
