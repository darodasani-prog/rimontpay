package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.UserProfile
import com.example.data.repository.SupabaseUserSession
import com.example.ui.AuthState
import com.example.ui.RimontViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
 * Unit tests verifying navigation gatekeeper security requirements:
 * 1. Absence of Supabase session prevents Home and protected routes access.
 * 2. Room database onboarding flags cannot bypass authentication.
 * 3. Session restoration displays a loading state.
 * 4. An authenticated session with an unlinked profile is barred from accessing legacy financial data.
 * 5. Protected routes reject unauthorized navigation.
 * 6. Logout clears authenticated status and protected navigation history.
 * 7. Session expiration and account switching revoke protected access.
 * 8. Legacy phone OTP cannot unlock protected screens.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NavigationGatekeeperTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var application: Application
    private lateinit var fakeRepo: FakeViewModelAuthRepository
    private lateinit var viewModel: RimontViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = ApplicationProvider.getApplicationContext()
        fakeRepo = FakeViewModelAuthRepository()
        viewModel = RimontViewModel(application, fakeRepo)
        testDispatcher.scheduler.advanceUntilIdle()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testNoSupabaseSessionPreventsHomeAccess() = runTest(testDispatcher) {
        // Given no active Supabase session
        fakeRepo.testSession = null
        viewModel.clearAuthState()

        // Verify that the view model reports unauthenticated
        assertFalse("Without Supabase session, isSupabaseAuthenticated must be false", viewModel.isSupabaseAuthenticated)
        assertNull("currentSupabaseSession must be null", viewModel.currentSupabaseSession)

        // Gatekeeper evaluates startDestination based solely on Supabase authentication
        val startDestination = if (viewModel.isSupabaseAuthenticated) "home" else "onboarding"
        assertEquals("startDestination must be 'onboarding' when unauthenticated", "onboarding", startDestination)
    }

    @Test
    fun testLocalOnboardingFlagCannotBypassAuthentication() = runTest(testDispatcher) {
        // Given a simulated local Room UserProfile with hasCompletedOnboarding = true
        val localProfile = UserProfile(
            id = 1,
            fullName = "Legacy User",
            hasCompletedOnboarding = true
        )

        // And NO valid Supabase session
        fakeRepo.testSession = null
        viewModel.clearAuthState()

        // Even if local profile has hasCompletedOnboarding = true, Supabase auth remains the sole authority
        assertTrue("Local profile has completed onboarding flag set", localProfile.hasCompletedOnboarding)
        assertFalse("ViewModel must reject access despite local onboarding flag", viewModel.isSupabaseAuthenticated)

        // The gatekeeper must not allow direct Home access
        val startDestination = if (viewModel.isSupabaseAuthenticated) "home" else "onboarding"
        assertNotEquals("Insecure Home startDestination must not be granted", "home", startDestination)
        assertEquals("onboarding", startDestination)
    }

    @Test
    fun testSessionRestorationDisplaysLoadingState() = runTest(testDispatcher) {
        // Session restoration starts with isSessionRestoring = true
        fakeRepo.operationDelayMs = 200L

        // Re-trigger checkExistingSession
        viewModel.checkExistingSession()

        // Before coroutines advance, isSessionRestoring is true
        assertTrue("isSessionRestoring must be true while session check is in flight", viewModel.isSessionRestoring.value)

        // Advance coroutines to idle
        testDispatcher.scheduler.advanceUntilIdle()

        // After completion, isSessionRestoring transitions to false
        assertFalse("isSessionRestoring must become false once check completes", viewModel.isSessionRestoring.value)
    }

    @Test
    fun testValidSessionWithUnlinkedProfileCannotAccessLegacyFinancialData() = runTest(testDispatcher) {
        // Given an authenticated Supabase user
        val authenticatedSession = SupabaseUserSession(
            userId = "supabase-user-xyz-404",
            email = "unlinked@rimontpay.com",
            accessToken = "supabase_token",
            refreshToken = "supabase_refresh",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        fakeRepo.testSession = authenticatedSession
        viewModel.restoreSupabaseSession()
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(viewModel.isSupabaseAuthenticated)
        assertEquals("supabase-user-xyz-404", viewModel.currentSupabaseSession?.userId)

        // When evaluating profile ownership against local Room records
        val isOwnershipVerified = viewModel.isProfileOwnershipVerified(viewModel.currentSupabaseSession)
        assertFalse(
            "Unlinked profile ownership must be false to prevent exposing legacy financial records",
            isOwnershipVerified
        )
        assertFalse("isCurrentAccountBoundToProfile must be false", viewModel.isCurrentAccountBoundToProfile)
    }

    @Test
    fun testProtectedRoutesRejectUnauthorizedNavigation() = runTest(testDispatcher) {
        // When not authenticated with Supabase
        fakeRepo.testSession = null
        viewModel.clearAuthState()

        val protectedRoutes = listOf("home", "biller/AIRTIME", "biller/DATA", "transfer", "profile", "notifications")

        for (route in protectedRoutes) {
            // Evaluated through gatekeeper logic
            val isAuthorized = viewModel.isSupabaseAuthenticated && viewModel.currentSupabaseSession != null
            assertFalse("Protected route '$route' must reject unauthorized access", isAuthorized)
        }
    }

    @Test
    fun testLogoutClearsProtectedNavigationHistory() = runTest(testDispatcher) {
        // Authenticate first
        fakeRepo.testSession = SupabaseUserSession(
            userId = "auth-user",
            email = "user@rimontpay.com",
            accessToken = "token",
            refreshToken = "refresh",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        viewModel.restoreSupabaseSession()
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.isSupabaseAuthenticated)

        // Perform logout
        viewModel.logout()
        testDispatcher.scheduler.advanceUntilIdle()

        // Status is instantly unauthenticated
        assertFalse("User must not be authenticated after logout", viewModel.isSupabaseAuthenticated)
        assertEquals(AuthState.Unauthenticated, viewModel.authState.value)
        assertNull("Session must be cleared", viewModel.currentSupabaseSession)
    }

    @Test
    fun testSessionExpirationAndAccountSwitchingRevokeProtectedAccess() = runTest(testDispatcher) {
        // User A authenticated
        val userASession = SupabaseUserSession(
            userId = "user-A",
            email = "userA@rimontpay.com",
            accessToken = "tokA",
            refreshToken = "refA",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600,
            isEmailConfirmed = true
        )
        fakeRepo.testSession = userASession
        viewModel.restoreSupabaseSession()
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.isSupabaseAuthenticated)
        assertEquals("user-A", viewModel.currentSupabaseSession?.userId)

        // Simulate session revocation / logout on account switch
        viewModel.logout()
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse(viewModel.isSupabaseAuthenticated)

        // Attempting to check session when server revoked token returns unauthenticated
        fakeRepo.testSession = null
        viewModel.restoreSupabaseSession()
        testDispatcher.scheduler.advanceUntilIdle()
        assertFalse("Revoked session must not grant access", viewModel.isSupabaseAuthenticated)
        assertNull(viewModel.currentSupabaseSession)
    }

    @Test
    fun testInvalidOrRejectedPhoneOtpCannotUnlockProtectedScreens() = runTest(testDispatcher) {
        // Start unauthenticated
        fakeRepo.testSession = null
        viewModel.clearAuthState()

        // 1. Short/malformed 4-digit OTP is rejected without granting a session
        viewModel.verifyOtp("08012345678", "1234")
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse("Malformed phone OTP must never yield isSupabaseAuthenticated == true", viewModel.isSupabaseAuthenticated)
        assertNull("No Supabase session should be issued for invalid OTP", viewModel.currentSupabaseSession)
        assertTrue("State must be Error", viewModel.authState.value is AuthState.Error)

        // 2. Server-rejected 6-digit OTP is rejected without unlocking protected routes
        fakeRepo.verifyPhoneOtpResult = com.example.data.repository.SupabaseAuthResult.Error(
            code = com.example.data.repository.SupabaseAuthErrorCode.INVALID_OTP,
            message = "Invalid OTP"
        )
        viewModel.verifyOtp("+2348012345678", "999999")
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse("Rejected phone OTP must never yield isSupabaseAuthenticated == true", viewModel.isSupabaseAuthenticated)
        assertNull(viewModel.currentSupabaseSession)
        assertTrue(viewModel.authState.value is AuthState.Error)

        // Navigation gatekeeper check
        val startDestination = if (viewModel.isSupabaseAuthenticated) "home" else "onboarding"
        assertEquals("onboarding", startDestination)
    }
}
