package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.data.repository.RimontRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountOwnershipSecurityTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: RimontRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RimontRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test(expected = SecurityException::class)
    fun testMissingUserIdIsRejected() = runTest {
        repository.currentUserId = null
        repository.getWalletSnapshot()
    }

    @Test(expected = SecurityException::class)
    fun testReservedLegacyIdIsRejected() = runTest {
        repository.currentUserId = LEGACY_USER_ID
        repository.getUserProfileSnapshot()
    }

    @Test(expected = SecurityException::class)
    fun testBlankUserIdIsRejected() = runTest {
        repository.currentUserId = "   "
        repository.getUserProfileSnapshot()
    }

    @Test
    fun testUserACannotReadOrModifyUserBRecords() = runTest {
        val userA = "usr-alpha-1111"
        val userB = "usr-beta-2222"

        db.userProfileDao().insertUserProfile(UserProfile(userId = userA, fullName = "User Alpha", phoneNumber = "+2348000000001"))
        db.userProfileDao().insertUserProfile(UserProfile(userId = userB, fullName = "User Beta", phoneNumber = "+2348000000002"))

        db.walletDao().insertWallet(Wallet(userId = userA, balance = 5000.0, accountNumber = "1111111111"))
        db.walletDao().insertWallet(Wallet(userId = userB, balance = 99000.0, accountNumber = "2222222222"))

        // Authenticate as User A
        repository.currentUserId = userA
        val profileA = repository.getUserProfileSnapshot()
        val walletA = repository.getWalletSnapshot()

        assertEquals("User Alpha", profileA?.fullName)
        assertEquals(5000.0, walletA?.balance ?: 0.0, 0.001)

        // Switch repository context to User B
        repository.currentUserId = userB
        val profileB = repository.getUserProfileSnapshot()
        val walletB = repository.getWalletSnapshot()

        assertEquals("User Beta", profileB?.fullName)
        assertEquals(99000.0, walletB?.balance ?: 0.0, 0.001)

        // User A context should not see User B balance
        repository.currentUserId = userA
        val recheckedWalletA = repository.getWalletSnapshot()
        assertEquals(5000.0, recheckedWalletA?.balance ?: 0.0, 0.001)
    }

    @Test
    fun testAccountSwitchingClearsPreviousAccountStateFromObservableState() = runTest {
        val userA = "usr-alpha-1111"
        val userB = "usr-beta-2222"

        db.userProfileDao().insertUserProfile(UserProfile(userId = userA, fullName = "User Alpha"))
        db.userProfileDao().insertUserProfile(UserProfile(userId = userB, fullName = "User Beta"))

        repository.currentUserId = userA
        val flowA = repository.userProfileFlow()
        assertEquals("User Alpha", flowA.first()?.fullName)

        // Switch to User B
        repository.currentUserId = userB
        val flowB = repository.userProfileFlow()
        assertEquals("User Beta", flowB.first()?.fullName)
    }

    @Test
    fun testLogoutClearsAccountState() = runTest {
        val userA = "usr-alpha-1111"
        db.userProfileDao().insertUserProfile(UserProfile(userId = userA, fullName = "User Alpha"))
        repository.currentUserId = userA

        assertNotNull(repository.getUserProfileSnapshot())

        // Simulate logout
        repository.currentUserId = null

        try {
            repository.getUserProfileSnapshot()
            fail("Expected SecurityException on null user ID after logout")
        } catch (e: SecurityException) {
            assertTrue(
                "Expected missing authenticated user identifier message, got: ${e.message}",
                e.message?.contains("Missing authenticated user identifier") == true
            )
        }
    }

    @Test(expected = SecurityException::class)
    fun testMismatchedAuthenticatedUserIdIsRejected() = runTest {
        repository.currentUserId = "usr-authenticated-123"
        repository.getWalletSnapshot("usr-attacker-456")
    }

    @Test(expected = SecurityException::class)
    fun testCrossAccountReadsAreRejected() = runTest {
        repository.currentUserId = "usr-alice-111"
        repository.getUserProfileSnapshot("usr-bob-222")
    }

    @Test(expected = SecurityException::class)
    fun testCrossAccountWritesAreRejected() = runTest {
        repository.currentUserId = "usr-alice-111"
        repository.saveUserProfile(UserProfile(userId = "usr-bob-222", fullName = "Bob Impersonator"))
    }

    @Test(expected = SecurityException::class)
    fun testCrossAccountWalletFundingIsRejected() = runTest {
        repository.currentUserId = "usr-alice-111"
        repository.fundWallet(amount = 1000.0, reference = "REF-123", userId = "usr-bob-222")
    }

    @Test
    fun testLegacyRecordsRemainPreserved() = runTest {
        // Insert legacy quarantined record directly
        db.userProfileDao().insertUserProfile(UserProfile(userId = LEGACY_USER_ID, fullName = "Legacy Quarantined User"))

        val legacyProfile = db.userProfileDao().getUserProfileSnapshot(LEGACY_USER_ID)
        assertNotNull("Legacy record must remain preserved in database", legacyProfile)
        assertEquals("Legacy Quarantined User", legacyProfile?.fullName)
    }

    @Test(expected = SecurityException::class)
    fun testUnauthorizedWritesAreRejected() = runTest {
        repository.currentUserId = LEGACY_USER_ID
        repository.saveUserProfile(UserProfile(userId = LEGACY_USER_ID, fullName = "Unauthorized"))
    }

    @Test
    fun testFinancialFeaturesRemainRestrictedWhenOwnershipUnverified() {
        val session = com.example.data.repository.SupabaseUserSession(
            userId = "auth-user-999",
            email = "user@test.com",
            accessToken = "access_token",
            refreshToken = "refresh_token",
            expiresAtEpochSeconds = System.currentTimeMillis() / 1000 + 3600L,
            isEmailConfirmed = true
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context as android.app.Application
        val viewModel = com.example.ui.RimontViewModel(app)
        // Verify ownership verification helper returns false
        assertFalse(viewModel.isProfileOwnershipVerified(session))
    }
}
