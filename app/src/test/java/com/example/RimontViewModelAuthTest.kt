package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.*
import com.example.security.PasskeyPromptResult
import com.example.ui.AuthState
import com.example.ui.RimontViewModel
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests verifying RimontViewModel's Supabase authentication state transitions,
 * error handling, duplicate submission prevention, session restoration, and rejection
 * of legacy authentication mechanisms as authoritative Supabase authentication.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RimontViewModelAuthTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var application: Application
    private lateinit var fakeSupabaseAuthRepository: FakeViewModelAuthRepository
    private lateinit var viewModel: RimontViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        fakeSupabaseAuthRepository = FakeViewModelAuthRepository()
        viewModel = RimontViewModel(application, fakeSupabaseAuthRepository)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testSuccessfulEmailPasswordAuthentication() = runTest(testDispatcher) {
        val expectedSession = SupabaseUserSession(
            userId = "user-uuid-101",
            email = "trader@rimontpay.com",
            accessToken = "eyJhbGciOi...",
            refreshToken = "rf_tok_9918",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        fakeSupabaseAuthRepository.signInResult = SupabaseAuthResult.Authenticated(expectedSession)

        viewModel.signInWithEmail("trader@rimontpay.com", "StrongPassword123!")
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.authState.value
        assertTrue("Expected AuthState.Authenticated but got $state", state is AuthState.Authenticated)
        val authenticated = state as AuthState.Authenticated
        assertEquals("user-uuid-101", authenticated.supabaseSession.userId)
        assertEquals("trader@rimontpay.com", authenticated.supabaseSession.email)
        assertTrue(viewModel.isSupabaseAuthenticated)
        assertEquals(expectedSession, viewModel.currentSupabaseSession)
    }

    @Test
    fun testRegistrationRequiringEmailConfirmation() = runTest(testDispatcher) {
        fakeSupabaseAuthRepository.signUpResult = SupabaseAuthResult.EmailConfirmationRequired(
            userId = "unconfirmed-user-001",
            email = "newuser@rimontpay.com"
        )

        viewModel.signUpWithEmail("newuser@rimontpay.com", "StrongPassword123!")
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.authState.value
        assertTrue("Expected EmailConfirmationRequired state but was $state", state is AuthState.EmailConfirmationRequired)
        val confirmationState = state as AuthState.EmailConfirmationRequired
        assertEquals("newuser@rimontpay.com", confirmationState.email)
        assertFalse("Unconfirmed email must not grant authenticated status", viewModel.isSupabaseAuthenticated)
    }

    @Test
    fun testOtpRequestAndVerification() = runTest(testDispatcher) {
        fakeSupabaseAuthRepository.requestOtpResult = SupabaseAuthResult.OtpSent(
            email = "finance@rimontpay.com",
            message = "Verification code sent to email."
        )

        viewModel.requestEmailOtp("finance@rimontpay.com")
        testDispatcher.scheduler.advanceUntilIdle()

        val otpSentState = viewModel.authState.value
        assertTrue("Expected AuthState.OtpSent but got $otpSentState", otpSentState is AuthState.OtpSent)
        assertEquals("finance@rimontpay.com", (otpSentState as AuthState.OtpSent).email)

        val verifiedSession = SupabaseUserSession(
            userId = "user-otp-777",
            email = "finance@rimontpay.com",
            accessToken = "access_tok_valid",
            refreshToken = "refresh_tok_valid",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        fakeSupabaseAuthRepository.verifyOtpResult = SupabaseAuthResult.Authenticated(verifiedSession)

        viewModel.verifyEmailOtp("finance@rimontpay.com", "88219432")
        testDispatcher.scheduler.advanceUntilIdle()

        val verifiedState = viewModel.authState.value
        assertTrue("Expected AuthState.Authenticated but was $verifiedState", verifiedState is AuthState.Authenticated)
        assertTrue(viewModel.isSupabaseAuthenticated)
        assertEquals("user-otp-777", viewModel.currentSupabaseSession?.userId)
    }

    @Test
    fun testInvalidOtpAndExpiredOtp() = runTest(testDispatcher) {
        // 1. Client-side rejection of non-8-digit OTP
        viewModel.verifyEmailOtp("test@rimontpay.com", "1234") // Only 4 digits
        testDispatcher.scheduler.advanceUntilIdle()

        val invalidState = viewModel.authState.value
        assertTrue("Expected Error state for 4-digit OTP", invalidState is AuthState.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (invalidState as AuthState.Error).code)
        assertEquals(0, fakeSupabaseAuthRepository.verifyOtpCallCount) // Server never called

        // 2. Server-side rejection of expired OTP (600s exceeded)
        fakeSupabaseAuthRepository.verifyOtpResult = SupabaseAuthResult.Error(
            code = SupabaseAuthErrorCode.EXPIRED_OTP,
            message = "Token has expired or is invalid."
        )

        viewModel.verifyEmailOtp("test@rimontpay.com", "12345678")
        testDispatcher.scheduler.advanceUntilIdle()

        val expiredState = viewModel.authState.value
        assertTrue("Expected Error state for expired OTP", expiredState is AuthState.Error)
        assertEquals(SupabaseAuthErrorCode.EXPIRED_OTP, (expiredState as AuthState.Error).code)
        assertFalse(viewModel.isSupabaseAuthenticated)
    }

    @Test
    fun testSessionRestoration() = runTest(testDispatcher) {
        val existingSession = SupabaseUserSession(
            userId = "restored-user-999",
            email = "restored@rimontpay.com",
            accessToken = "valid_persisted_token",
            refreshToken = "valid_persisted_refresh",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 7200,
            isEmailConfirmed = true
        )
        fakeSupabaseAuthRepository.testSession = existingSession

        val restored = viewModel.restoreSupabaseSession()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(restored)
        assertTrue(viewModel.isSupabaseAuthenticated)
        val state = viewModel.authState.value
        assertTrue(state is AuthState.Authenticated)
        assertEquals("restored-user-999", (state as AuthState.Authenticated).supabaseSession.userId)
    }

    @Test
    fun testLogout() = runTest(testDispatcher) {
        // Authenticate first
        fakeSupabaseAuthRepository.testSession = SupabaseUserSession(
            userId = "active-user",
            email = "active@rimontpay.com",
            accessToken = "tok",
            refreshToken = "ref",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        viewModel.restoreSupabaseSession()
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.isSupabaseAuthenticated)

        viewModel.logout()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, fakeSupabaseAuthRepository.signOutCallCount)
        assertFalse(viewModel.isSupabaseAuthenticated)
        assertEquals(AuthState.Unauthenticated, viewModel.authState.value)
    }

    @Test
    fun testDuplicateAuthenticationSubmissions() = runTest(testDispatcher) {
        fakeSupabaseAuthRepository.operationDelayMs = 500L

        // Trigger first sign-in
        viewModel.signInWithEmail("rapid@rimontpay.com", "StrongPassword123!")

        // Immediately trigger second duplicate sign-in before first finishes
        viewModel.signInWithEmail("rapid@rimontpay.com", "StrongPassword123!")

        testDispatcher.scheduler.advanceUntilIdle()

        // Mutex should have rejected the second call, resulting in exactly 1 server invocation
        assertEquals(1, fakeSupabaseAuthRepository.signInCallCount)
    }

    @Test
    fun testPhoneOtpRequestAndVerification() = runTest(testDispatcher) {
        fakeSupabaseAuthRepository.requestPhoneOtpResult = SupabaseAuthResult.OtpSent(
            message = "Verification code sent via SMS.",
            phone = "+2348012345678"
        )

        viewModel.requestOtp("08012345678")
        testDispatcher.scheduler.advanceUntilIdle()

        val otpSentState = viewModel.authState.value
        assertTrue("Expected AuthState.OtpSent but got $otpSentState", otpSentState is AuthState.OtpSent)
        assertEquals("+2348012345678", (otpSentState as AuthState.OtpSent).phone)
        assertEquals(1, fakeSupabaseAuthRepository.requestPhoneOtpCallCount)

        val verifiedSession = SupabaseUserSession(
            userId = "user-phone-888",
            email = null,
            accessToken = "access_tok_phone",
            refreshToken = "refresh_tok_phone",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = false,
            phone = "+2348012345678",
            isPhoneConfirmed = true
        )
        fakeSupabaseAuthRepository.verifyPhoneOtpResult = SupabaseAuthResult.Authenticated(verifiedSession)

        viewModel.verifyOtp("08012345678", "654321")
        testDispatcher.scheduler.advanceUntilIdle()

        val verifiedState = viewModel.authState.value
        assertTrue("Expected AuthState.Authenticated but was $verifiedState", verifiedState is AuthState.Authenticated)
        assertTrue(viewModel.isSupabaseAuthenticated)
        assertEquals("user-phone-888", viewModel.currentSupabaseSession?.userId)
        assertEquals("+2348012345678", viewModel.currentSupabaseSession?.phone)
        assertEquals(1, fakeSupabaseAuthRepository.verifyPhoneOtpCallCount)
    }

    @Test
    fun testInvalidOrFailedPhoneOtpCannotGrantAuthentication() = runTest(testDispatcher) {
        // Clear any active session
        fakeSupabaseAuthRepository.testSession = null
        viewModel.clearAuthState()

        // 1. Client-side rejection of non-6-digit phone OTP (server never called)
        viewModel.verifyOtp("08012345678", "1234")
        testDispatcher.scheduler.advanceUntilIdle()

        val stateAfterShortOtp = viewModel.authState.value
        assertFalse("4-digit phone OTP must NOT result in an Authenticated state", stateAfterShortOtp is AuthState.Authenticated)
        assertTrue("Invalid phone OTP format must transition to Error state", stateAfterShortOtp is AuthState.Error)
        assertEquals(SupabaseAuthErrorCode.INVALID_OTP, (stateAfterShortOtp as AuthState.Error).code)
        assertEquals(0, fakeSupabaseAuthRepository.verifyPhoneOtpCallCount)
        assertFalse("ViewModel must report not authenticated", viewModel.isSupabaseAuthenticated)

        // 2. Server-side rejection of invalid 6-digit OTP
        fakeSupabaseAuthRepository.verifyPhoneOtpResult = SupabaseAuthResult.Error(
            code = SupabaseAuthErrorCode.INVALID_OTP,
            message = "Token has expired or is invalid."
        )
        viewModel.verifyOtp("+2348012345678", "999999")
        testDispatcher.scheduler.advanceUntilIdle()

        val stateAfterServerReject = viewModel.authState.value
        assertTrue("Rejected phone OTP must transition to Error state", stateAfterServerReject is AuthState.Error)
        assertFalse(viewModel.isSupabaseAuthenticated)

        // 3. Attempt biometric completion without an active Supabase session
        viewModel.completeBiometricSetup(true)
        testDispatcher.scheduler.advanceUntilIdle()

        val stateAfterBiometric = viewModel.authState.value
        assertFalse("Biometric completion without Supabase session must NOT grant authenticated status", stateAfterBiometric is AuthState.Authenticated)
        assertEquals(AuthState.Unauthenticated, stateAfterBiometric)
        assertFalse(viewModel.isSupabaseAuthenticated)
    }

    @Test
    fun testPasswordLengthValidation() = runTest(testDispatcher) {
        // Enforces client-side validation of minimum 12 characters
        viewModel.signUpWithEmail("weak@rimontpay.com", "Short123!") // Only 9 characters
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.authState.value
        assertTrue("Expected WEAK_PASSWORD error for password under 12 characters", state is AuthState.Error)
        assertEquals(SupabaseAuthErrorCode.WEAK_PASSWORD, (state as AuthState.Error).code)
        assertEquals(0, fakeSupabaseAuthRepository.signUpCallCount)
    }

    @Test
    fun testSuccessfulPasskeyAuthentication() = runTest(testDispatcher) {
        val expectedSession = SupabaseUserSession(
            userId = "user-passkey-303",
            email = "passkey@rimontpay.com",
            accessToken = "passkey_access_tok",
            refreshToken = "passkey_refresh_tok",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        fakeSupabaseAuthRepository.verifyPasskeyResult = SupabaseAuthResult.Authenticated(expectedSession)

        viewModel.signInWithPasskey { _ ->
            PasskeyPromptResult.Success("""{"id":"cred-1","type":"public-key","response":{}}""")
        }
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.authState.value
        assertTrue("Expected AuthState.Authenticated but got $state", state is AuthState.Authenticated)
        assertEquals("user-passkey-303", (state as AuthState.Authenticated).supabaseSession.userId)
        assertTrue(viewModel.isSupabaseAuthenticated)
        assertEquals(1, fakeSupabaseAuthRepository.passkeyVerifyCallCount)
    }

    @Test
    fun testCancelledPasskeyPromptReturnsToUnauthenticated() = runTest(testDispatcher) {
        viewModel.signInWithPasskey { _ ->
            PasskeyPromptResult.Cancelled
        }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AuthState.Unauthenticated, viewModel.authState.value)
        assertFalse(viewModel.isSupabaseAuthenticated)
        assertEquals(0, fakeSupabaseAuthRepository.passkeyVerifyCallCount)
    }

    @Test
    fun testPasskeyNoCredentialFailureSurfacesActionableError() = runTest(testDispatcher) {
        viewModel.signInWithPasskey { _ ->
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.PASSKEY_NO_CREDENTIAL,
                message = "No saved passkey was found on this device."
            )
        }
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.authState.value
        assertTrue("Expected AuthState.Error but got $state", state is AuthState.Error)
        assertEquals(SupabaseAuthErrorCode.PASSKEY_NO_CREDENTIAL, (state as AuthState.Error).code)
        assertFalse(viewModel.isSupabaseAuthenticated)
    }

    @Test
    fun testUnifiedSignUpSavesMetadataAndDerivesAccountNumberWithoutSmsOtp() = runTest(testDispatcher) {
        val expectedSession = SupabaseUserSession(
            userId = "user-unified-signup-01",
            email = "adebayo@rimontpay.com",
            accessToken = "tok_unified_1",
            refreshToken = "ref_unified_1",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true,
            phone = "+2348031234567",
            fullName = "Adebayo Chinedu"
        )
        fakeSupabaseAuthRepository.signUpWithDetailsResult = SupabaseAuthResult.Authenticated(expectedSession)

        viewModel.signUpUnified(
            fullName = "Adebayo Chinedu",
            phone = "08031234567",
            email = "adebayo@rimontpay.com",
            password = "StrongPassword123!"
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, fakeSupabaseAuthRepository.signUpWithDetailsCallCount)
        assertEquals(0, fakeSupabaseAuthRepository.requestPhoneOtpCallCount)
        assertEquals(0, fakeSupabaseAuthRepository.verifyPhoneOtpCallCount)
        assertEquals("Adebayo Chinedu", fakeSupabaseAuthRepository.lastSignUpFullName)
        assertEquals("+2348031234567", fakeSupabaseAuthRepository.lastSignUpPhone)
        assertEquals("adebayo@rimontpay.com", fakeSupabaseAuthRepository.lastSignUpEmail)
        assertEquals("8031234567", viewModel.rimontAccountNumber.value)
        assertTrue(viewModel.authState.value is AuthState.Authenticated)
        assertTrue(viewModel.isSupabaseAuthenticated)
    }

    @Test
    fun testUnifiedSignInWithPhoneResolvesLinkedEmailWithoutSmsOtp() = runTest(testDispatcher) {
        fakeSupabaseAuthRepository.phoneToEmailMap["+2348031234567"] = "adebayo@rimontpay.com"
        val expectedSession = SupabaseUserSession(
            userId = "user-unified-signin-01",
            email = "adebayo@rimontpay.com",
            accessToken = "tok_unified_2",
            refreshToken = "ref_unified_2",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true,
            phone = "+2348031234567",
            fullName = "Adebayo Chinedu"
        )
        fakeSupabaseAuthRepository.signInResult = SupabaseAuthResult.Authenticated(expectedSession)

        viewModel.signInUnified("08031234567", "StrongPassword123!")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, fakeSupabaseAuthRepository.resolveEmailByPhoneCallCount)
        assertEquals("+2348031234567", fakeSupabaseAuthRepository.lastResolvedPhoneInput)
        assertEquals(1, fakeSupabaseAuthRepository.signInCallCount)
        assertEquals("adebayo@rimontpay.com", fakeSupabaseAuthRepository.lastSignInEmail)
        assertEquals(0, fakeSupabaseAuthRepository.requestPhoneOtpCallCount)
        assertTrue(viewModel.authState.value is AuthState.Authenticated)
        assertTrue(viewModel.isSupabaseAuthenticated)
    }
}

/**
 * Controllable fake implementation of [ISupabaseAuthRepository] for deterministic ViewModel testing.
 */
class FakeViewModelAuthRepository : ISupabaseAuthRepository {
    private val _sessionStatus = MutableStateFlow<SessionStatus>(SessionStatus.NotAuthenticated(false))
    override val sessionStatus: StateFlow<SessionStatus> = _sessionStatus.asStateFlow()

    var testSession: SupabaseUserSession? = null
    var testUser: UserInfo? = null

    var signUpResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var signUpWithDetailsResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var signInResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var requestOtpResult: SupabaseAuthResult<Unit>? = null
    var verifyOtpResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var requestPhoneOtpResult: SupabaseAuthResult<Unit>? = null
    var verifyPhoneOtpResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var passkeyAuthOptionsResult: PasskeyOptionsResult? = null
    var verifyPasskeyResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var refreshResult: SupabaseAuthResult<SupabaseUserSession>? = null
    var signOutResult: SupabaseSignOutResult = SupabaseSignOutResult.ServerAndLocalRevocation
    val phoneToEmailMap = mutableMapOf<String, String>()

    var signUpCallCount = 0
    var signUpWithDetailsCallCount = 0
    var signInCallCount = 0
    var resolveEmailByPhoneCallCount = 0
    var requestOtpCallCount = 0
    var verifyOtpCallCount = 0
    var requestPhoneOtpCallCount = 0
    var verifyPhoneOtpCallCount = 0
    var passkeyOptionsCallCount = 0
    var passkeyVerifyCallCount = 0
    var signOutCallCount = 0
    var operationDelayMs = 0L

    var lastSignUpFullName: String? = null
    var lastSignUpPhone: String? = null
    var lastSignUpEmail: String? = null
    var lastSignInEmail: String? = null
    var lastResolvedPhoneInput: String? = null

    override fun getCurrentSession(): SupabaseUserSession? = testSession
    override fun getCurrentUser(): UserInfo? = testUser

    override suspend fun signUpWithEmail(email: String, password: String): SupabaseAuthResult<SupabaseUserSession> {
        signUpCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return signUpResult ?: SupabaseAuthResult.Authenticated(
            SupabaseUserSession(
                userId = "default-signup-id",
                email = email,
                accessToken = "access_tok",
                refreshToken = "refresh_tok",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
                isEmailConfirmed = true
            )
        )
    }

    override suspend fun signUpWithDetails(
        fullName: String,
        phone: String,
        email: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        signUpWithDetailsCallCount++
        lastSignUpFullName = fullName
        lastSignUpPhone = phone
        lastSignUpEmail = email
        if (operationDelayMs > 0) delay(operationDelayMs)
        return signUpWithDetailsResult ?: SupabaseAuthResult.Authenticated(
            SupabaseUserSession(
                userId = "default-unified-signup-id",
                email = email,
                accessToken = "access_tok",
                refreshToken = "refresh_tok",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
                isEmailConfirmed = true,
                phone = phone,
                fullName = fullName
            )
        )
    }

    override suspend fun signInWithEmail(email: String, password: String): SupabaseAuthResult<SupabaseUserSession> {
        signInCallCount++
        lastSignInEmail = email
        if (operationDelayMs > 0) delay(operationDelayMs)
        return signInResult ?: SupabaseAuthResult.Authenticated(
            SupabaseUserSession(
                userId = "default-signin-id",
                email = email,
                accessToken = "access_tok",
                refreshToken = "refresh_tok",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
                isEmailConfirmed = true
            )
        )
    }

    override suspend fun resolveEmailByPhone(phoneInput: String): PhoneEmailLookupResult {
        resolveEmailByPhoneCallCount++
        val normalized = SupabaseAuthRepository.normalizePhoneE164(phoneInput) ?: phoneInput.trim()
        lastResolvedPhoneInput = normalized
        val email = phoneToEmailMap[normalized] ?: phoneToEmailMap[phoneInput.trim()]
        return if (email != null) {
            PhoneEmailLookupResult.Found(email)
        } else {
            PhoneEmailLookupResult.NotFound
        }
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
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "No account matches that phone number and password."
            )
            is PhoneEmailLookupResult.Error -> SupabaseAuthResult.Error(
                code = lookup.code,
                message = lookup.message
            )
        }
    }

    override suspend fun requestEmailOtp(email: String, createUser: Boolean): SupabaseAuthResult<Unit> {
        requestOtpCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return requestOtpResult ?: SupabaseAuthResult.OtpSent(
            email = email,
            message = "Verification code sent to $email"
        )
    }

    override suspend fun verifyEmailOtp(email: String, token: String, otpType: OtpType.Email): SupabaseAuthResult<SupabaseUserSession> {
        verifyOtpCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return verifyOtpResult ?: SupabaseAuthResult.Authenticated(
            SupabaseUserSession(
                userId = "default-otp-id",
                email = email,
                accessToken = "access_tok",
                refreshToken = "refresh_tok",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
                isEmailConfirmed = true
            )
        )
    }

    override suspend fun requestPhoneOtp(phone: String, createUser: Boolean): SupabaseAuthResult<Unit> {
        requestPhoneOtpCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return requestPhoneOtpResult ?: SupabaseAuthResult.OtpSent(
            message = "Verification code sent via SMS.",
            phone = phone
        )
    }

    override suspend fun verifyPhoneOtp(phone: String, token: String, otpType: OtpType.Phone): SupabaseAuthResult<SupabaseUserSession> {
        verifyPhoneOtpCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return verifyPhoneOtpResult ?: SupabaseAuthResult.Authenticated(
            SupabaseUserSession(
                userId = "default-phone-otp-id",
                email = null,
                accessToken = "access_tok",
                refreshToken = "refresh_tok",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
                isEmailConfirmed = false,
                phone = phone,
                isPhoneConfirmed = true
            )
        )
    }

    override suspend fun getPasskeyAuthenticationOptions(): PasskeyOptionsResult {
        passkeyOptionsCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return passkeyAuthOptionsResult ?: PasskeyOptionsResult.Ready(
            challengeId = "vm-passkey-challenge-1",
            optionsJson = """{"challenge":"dGVzdC1jaGFsbGVuZ2U","rpId":"idslagsjakkuoapejrtx.supabase.co","userVerification":"preferred"}"""
        )
    }

    override suspend fun verifyPasskeyAuthentication(
        challengeId: String,
        credentialJson: String
    ): SupabaseAuthResult<SupabaseUserSession> {
        passkeyVerifyCallCount++
        if (operationDelayMs > 0) delay(operationDelayMs)
        return verifyPasskeyResult ?: SupabaseAuthResult.Authenticated(
            SupabaseUserSession(
                userId = "default-passkey-id",
                email = "passkey@rimontpay.com",
                accessToken = "access_tok",
                refreshToken = "refresh_tok",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
                isEmailConfirmed = true
            )
        )
    }

    override suspend fun getPasskeyRegistrationOptions(): PasskeyOptionsResult {
        return PasskeyOptionsResult.Ready(
            challengeId = "vm-passkey-reg-challenge-1",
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
        signOutCallCount++
        testSession = null
        return Result.success(Unit)
    }

    override suspend fun signOutDetailed(): SupabaseSignOutResult {
        signOutCallCount++
        testSession = null
        return signOutResult
    }

    override suspend fun refreshSession(): SupabaseAuthResult<SupabaseUserSession> {
        return refreshResult ?: SupabaseAuthResult.Error(
            code = SupabaseAuthErrorCode.SESSION_EXPIRED,
            message = "No refresh session available"
        )
    }
}
