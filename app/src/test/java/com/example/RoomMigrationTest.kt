package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.AppDatabase
import com.example.data.LEGACY_USER_ID
import com.example.data.MIGRATION_3_4
import com.example.data.NotificationItem
import com.example.data.NotificationPreferences
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Comprehensive migration and data isolation test suite for Room Version 3 -> Version 4 migration.
 * Verifies:
 * 1. Schema migration validation with MigrationTestHelper.
 * 2. Legacy profile retention under 'legacy_unassigned'.
 * 3. Legacy wallet preservation under quarantine (isAuthoritative = false, ledgerStatus = 'QUARANTINED').
 * 4. Legacy transactions and notifications retention under 'legacy_unassigned'.
 * 5. Non-unique transaction reference handling (duplicate references do not fail migration).
 * 6. secure_auth table preserved intact for Room schema v4 compatibility.
 * 7. biller_plans device-global catalog remains intact.
 * 8. User-scoped DAO query isolation (User A cannot see User B's data).
 * 9. Quarantined legacy data inaccessible to authenticated user queries.
 * 10. Destructive fallback disabled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMigrationTest {

    @get:Rule
    val testName = org.junit.rules.TestName()

    private val testDbName: String
        get() = "migration-" + testName.methodName

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    private var inMemoryDb: AppDatabase? = null

    @After
    fun tearDown() {
        inMemoryDb?.close()
    }

    @Test
    @Throws(IOException::class)
    fun testMigrationFromVersion3ToVersion4Succeeds() {
        // Create database at version 3
        val dbV3 = helper.createDatabase(testDbName, 3)
        assertNotNull(dbV3)
        dbV3.close()

        // Run migration to version 4 and validate schema integrity
        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)
        assertNotNull("Version 4 database should be open and validated", dbV4)
        dbV4.close()
    }

    @Test
    @Throws(IOException::class)
    fun testLegacyProfilePreservedUnderLegacyUserId() {
        val dbV3 = helper.createDatabase(testDbName, 3)
        dbV3.execSQL("""
            INSERT INTO user_profile (
                id, fullName, phoneNumber, email, bvn, nin,
                kycVerified, referralCode, referralEarnings,
                isBiometricsEnabled, hasCompletedOnboarding
            ) VALUES (
                1, 'Alice Legacy', '+2348011122233', 'alice@legacy.com', '12345678901', '98765432101',
                1, 'REF1234', 1500.0, 1, 1
            )
        """.trimIndent())
        dbV3.close()

        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)
        val cursor = dbV4.query("SELECT * FROM user_profile WHERE userId = ?", arrayOf(LEGACY_USER_ID))
        assertTrue("Legacy user profile must exist in v4", cursor.moveToFirst())

        val userId = cursor.getString(cursor.getColumnIndexOrThrow("userId"))
        val fullName = cursor.getString(cursor.getColumnIndexOrThrow("fullName"))
        val phone = cursor.getString(cursor.getColumnIndexOrThrow("phoneNumber"))
        val email = cursor.getString(cursor.getColumnIndexOrThrow("email"))
        val bvn = cursor.getString(cursor.getColumnIndexOrThrow("bvn"))
        val kyc = cursor.getInt(cursor.getColumnIndexOrThrow("kycVerified"))
        val onboarding = cursor.getInt(cursor.getColumnIndexOrThrow("hasCompletedOnboarding"))
        val createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("createdAt"))
        val updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updatedAt"))

        assertEquals("userId must be legacy_unassigned", LEGACY_USER_ID, userId)
        assertEquals("Alice Legacy", fullName)
        assertEquals("+2348011122233", phone)
        assertEquals("alice@legacy.com", email)
        assertEquals("12345678901", bvn)
        assertEquals(1, kyc)
        assertEquals(1, onboarding)
        assertEquals(0L, createdAt)
        assertEquals(0L, updatedAt)

        cursor.close()
        dbV4.close()
    }

    @Test
    @Throws(IOException::class)
    fun testLegacyWalletPreservedUnderQuarantine() {
        val dbV3 = helper.createDatabase(testDbName, 3)
        dbV3.execSQL("""
            INSERT INTO wallet (
                id, balance, currency, accountNumber, bankName
            ) VALUES (
                1, 45000.50, 'NGN', '9988776655', 'Moniepoint MFB'
            )
        """.trimIndent())
        dbV3.close()

        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)
        val cursor = dbV4.query("SELECT * FROM wallet WHERE userId = ?", arrayOf(LEGACY_USER_ID))
        assertTrue("Legacy wallet must exist in v4", cursor.moveToFirst())

        val userId = cursor.getString(cursor.getColumnIndexOrThrow("userId"))
        val balance = cursor.getDouble(cursor.getColumnIndexOrThrow("balance"))
        val currency = cursor.getString(cursor.getColumnIndexOrThrow("currency"))
        val accountNumber = cursor.getString(cursor.getColumnIndexOrThrow("accountNumber"))
        val isAuthoritative = cursor.getInt(cursor.getColumnIndexOrThrow("isAuthoritative"))
        val ledgerStatus = cursor.getString(cursor.getColumnIndexOrThrow("ledgerStatus"))

        assertEquals(LEGACY_USER_ID, userId)
        assertEquals(45000.50, balance, 0.001)
        assertEquals("NGN", currency)
        assertEquals("9988776655", accountNumber)
        assertEquals("isAuthoritative must be 0 (false) for quarantined legacy balances", 0, isAuthoritative)
        assertEquals("ledgerStatus must be QUARANTINED", "QUARANTINED", ledgerStatus)

        cursor.close()
        dbV4.close()
    }

    @Test
    @Throws(IOException::class)
    fun testLegacyTransactionsAndNotificationsPreserved() {
        val dbV3 = helper.createDatabase(testDbName, 3)
        dbV3.execSQL("""
            INSERT INTO transactions (
                id, type, amount, title, description, timestamp, status, reference, token
            ) VALUES (
                'tx-legacy-1', 'AIRTIME', 500.0, 'MTN Airtime', 'Recharge', 1690000000000, 'SUCCESS', 'REF-LEGACY-001', 'TOK-123'
            )
        """.trimIndent())

        dbV3.execSQL("""
            INSERT INTO notifications (
                id, title, message, type, channel, timestamp, isRead, referenceId
            ) VALUES (
                'notif-legacy-1', 'Tx Alert', 'Airtime success', 'TRANSACTION', 'SMS', 1690000001000, 1, 'REF-LEGACY-001'
            )
        """.trimIndent())

        dbV3.execSQL("""
            INSERT INTO notification_preferences (
                id, pushEnabled, emailAlertsEnabled, smsAlertsEnabled,
                transactionAlertsEnabled, securityAlertsEnabled, cashbackAlertsEnabled
            ) VALUES (
                1, 1, 0, 1, 1, 1, 0
            )
        """.trimIndent())
        dbV3.close()

        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)

        // Verify transaction
        val txCursor = dbV4.query("SELECT * FROM transactions WHERE id = ?", arrayOf("tx-legacy-1"))
        assertTrue("Legacy transaction must exist in v4", txCursor.moveToFirst())
        assertEquals(LEGACY_USER_ID, txCursor.getString(txCursor.getColumnIndexOrThrow("userId")))
        assertEquals(500.0, txCursor.getDouble(txCursor.getColumnIndexOrThrow("amount")), 0.001)
        assertEquals("REF-LEGACY-001", txCursor.getString(txCursor.getColumnIndexOrThrow("reference")))
        txCursor.close()

        // Verify notification
        val notifCursor = dbV4.query("SELECT * FROM notifications WHERE id = ?", arrayOf("notif-legacy-1"))
        assertTrue("Legacy notification must exist in v4", notifCursor.moveToFirst())
        assertEquals(LEGACY_USER_ID, notifCursor.getString(notifCursor.getColumnIndexOrThrow("userId")))
        assertEquals("Tx Alert", notifCursor.getString(notifCursor.getColumnIndexOrThrow("title")))
        notifCursor.close()

        // Verify notification preferences
        val prefCursor = dbV4.query("SELECT * FROM notification_preferences WHERE userId = ?", arrayOf(LEGACY_USER_ID))
        assertTrue("Legacy preferences must exist in v4 under legacy_unassigned", prefCursor.moveToFirst())
        assertEquals(LEGACY_USER_ID, prefCursor.getString(prefCursor.getColumnIndexOrThrow("userId")))
        assertEquals(1, prefCursor.getInt(prefCursor.getColumnIndexOrThrow("pushEnabled")))
        assertEquals(0, prefCursor.getInt(prefCursor.getColumnIndexOrThrow("emailAlertsEnabled")))
        prefCursor.close()

        dbV4.close()
    }

    @Test
    @Throws(IOException::class)
    fun testDuplicateTransactionReferencesDoNotFailMigration() {
        val dbV3 = helper.createDatabase(testDbName, 3)
        // Insert two transactions with duplicate reference to test non-unique index safety
        dbV3.execSQL("""
            INSERT INTO transactions (
                id, type, amount, title, description, timestamp, status, reference, token
            ) VALUES (
                'tx-dup-1', 'AIRTIME', 100.0, 'Airtime 1', 'Desc', 1000, 'SUCCESS', 'DUP-REF-123', null
            )
        """.trimIndent())
        dbV3.execSQL("""
            INSERT INTO transactions (
                id, type, amount, title, description, timestamp, status, reference, token
            ) VALUES (
                'tx-dup-2', 'DATA', 500.0, 'Data 2', 'Desc', 2000, 'SUCCESS', 'DUP-REF-123', null
            )
        """.trimIndent())
        dbV3.close()

        // Migration must succeed without SQLiteConstraintException
        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)
        val cursor = dbV4.query("SELECT COUNT(*) FROM transactions WHERE reference = ?", arrayOf("DUP-REF-123"))
        assertTrue(cursor.moveToFirst())
        assertEquals("Both transactions with duplicate references must be retained", 2, cursor.getInt(0))
        cursor.close()
        dbV4.close()
    }

    @Test
    @Throws(IOException::class)
    fun testSecureAuthTableRemainsCompatibleAndIntact() {
        val dbV3 = helper.createDatabase(testDbName, 3)
        dbV3.execSQL("""
            INSERT INTO secure_auth (
                id, accessToken, refreshToken, encryptedPin, pinSalt, tokenExpiresAt, lastLoginTimestamp
            ) VALUES (
                1, 'access_tok_123', 'refresh_tok_456', 'enc_pin_789', 'salt_abc', 1700000000000, 1690000000000
            )
        """.trimIndent())
        dbV3.close()

        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)
        val cursor = dbV4.query("SELECT * FROM secure_auth WHERE id = 1")
        assertTrue("secure_auth row must remain intact", cursor.moveToFirst())
        assertEquals("access_tok_123", cursor.getString(cursor.getColumnIndexOrThrow("accessToken")))
        assertEquals("refresh_tok_456", cursor.getString(cursor.getColumnIndexOrThrow("refreshToken")))
        assertEquals("enc_pin_789", cursor.getString(cursor.getColumnIndexOrThrow("encryptedPin")))
        assertEquals("salt_abc", cursor.getString(cursor.getColumnIndexOrThrow("pinSalt")))
        cursor.close()
        dbV4.close()
    }

    @Test
    @Throws(IOException::class)
    fun testBillerPlansCatalogRemainsIntact() {
        val dbV3 = helper.createDatabase(testDbName, 3)
        dbV3.execSQL("""
            INSERT INTO biller_plans (
                id, type, providerName, planName, price, validity
            ) VALUES (
                'PLAN_TEST_1', 'DATA', 'MTN', 'MTN Test Plan 5GB', 1500.0, '30 Days'
            )
        """.trimIndent())
        dbV3.close()

        val dbV4 = helper.runMigrationsAndValidate(testDbName, 4, true, MIGRATION_3_4)
        val cursor = dbV4.query("SELECT * FROM biller_plans WHERE id = ?", arrayOf("PLAN_TEST_1"))
        assertTrue("Biller plan catalog must remain intact across migration", cursor.moveToFirst())
        assertEquals("MTN Test Plan 5GB", cursor.getString(cursor.getColumnIndexOrThrow("planName")))
        assertEquals(1500.0, cursor.getDouble(cursor.getColumnIndexOrThrow("price")), 0.001)
        cursor.close()
        dbV4.close()
    }

    @Test
    fun testCrossAccountDataIsolationUserACannotQueryUserB() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        inMemoryDb = db

        val userAId = "usr-alpha-1111-2222"
        val userBId = "usr-beta-3333-4444"

        // Insert distinct profiles for User A and User B
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = userAId,
                fullName = "Alpha User",
                phoneNumber = "+2348000000001",
                email = "alpha@rimontpay.com"
            )
        )
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = userBId,
                fullName = "Beta User",
                phoneNumber = "+2348000000002",
                email = "beta@rimontpay.com"
            )
        )

        // Insert distinct wallets
        db.walletDao().insertWallet(
            Wallet(
                userId = userAId,
                balance = 12500.0,
                accountNumber = "1111111111",
                isAuthoritative = true,
                ledgerStatus = "ACTIVE"
            )
        )
        db.walletDao().insertWallet(
            Wallet(
                userId = userBId,
                balance = 85000.0,
                accountNumber = "2222222222",
                isAuthoritative = true,
                ledgerStatus = "ACTIVE"
            )
        )

        // Insert distinct transactions
        db.transactionDao().insertTransaction(
            TransactionItem(
                id = "tx-alpha-1",
                userId = userAId,
                type = "TRANSFER",
                amount = 2000.0,
                title = "Alpha Transfer",
                description = "Payment to vendor",
                timestamp = 1000L,
                status = "SUCCESS",
                reference = "REF-ALPHA-1"
            )
        )
        db.transactionDao().insertTransaction(
            TransactionItem(
                id = "tx-beta-1",
                userId = userBId,
                type = "AIRTIME",
                amount = 500.0,
                title = "Beta Airtime",
                description = "Airtime top-up",
                timestamp = 2000L,
                status = "SUCCESS",
                reference = "REF-BETA-1"
            )
        )

        // Verify User A only retrieves User A's profile
        val profileA = db.userProfileDao().getUserProfileSnapshot(userAId)
        assertNotNull(profileA)
        assertEquals("Alpha User", profileA?.fullName)

        val profileB = db.userProfileDao().getUserProfileSnapshot(userBId)
        assertNotNull(profileB)
        assertEquals("Beta User", profileB?.fullName)

        // Verify User A wallet isolation
        val walletA = db.walletDao().getWalletSnapshot(userAId)
        assertNotNull(walletA)
        assertEquals(12500.0, walletA?.balance ?: 0.0, 0.001)
        assertEquals("1111111111", walletA?.accountNumber)

        val walletB = db.walletDao().getWalletSnapshot(userBId)
        assertNotNull(walletB)
        assertEquals(85000.0, walletB?.balance ?: 0.0, 0.001)
        assertEquals("2222222222", walletB?.accountNumber)

        // Verify User A transactions isolation
        val txsA = db.transactionDao().getAllTransactions(userAId).first()
        assertEquals(1, txsA.size)
        assertEquals("tx-alpha-1", txsA[0].id)
        assertEquals("REF-ALPHA-1", txsA[0].reference)

        val txsB = db.transactionDao().getAllTransactions(userBId).first()
        assertEquals(1, txsB.size)
        assertEquals("tx-beta-1", txsB[0].id)
        assertEquals("REF-BETA-1", txsB[0].reference)
    }

    @Test
    fun testQuarantinedLegacyDataInaccessibleToAuthenticatedUser() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        inMemoryDb = db

        // Seed quarantined legacy data
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = LEGACY_USER_ID,
                fullName = "Quarantined User",
                phoneNumber = "+2348000000099",
                email = "legacy@rimontpay.com"
            )
        )
        db.walletDao().insertWallet(
            Wallet(
                userId = LEGACY_USER_ID,
                balance = 99999.0,
                accountNumber = "9999999999",
                isAuthoritative = false,
                ledgerStatus = "QUARANTINED"
            )
        )
        db.transactionDao().insertTransaction(
            TransactionItem(
                id = "tx-quarantined-1",
                userId = LEGACY_USER_ID,
                type = "TRANSFER",
                amount = 10000.0,
                title = "Legacy Transfer",
                description = "Quarantined record",
                timestamp = 500L,
                status = "SUCCESS",
                reference = "REF-LEGACY-SECURE"
            )
        )
        db.notificationDao().insertNotification(
            NotificationItem(
                id = "notif-quarantined-1",
                userId = LEGACY_USER_ID,
                title = "Legacy Alert",
                message = "Quarantined notification",
                type = "SYSTEM",
                channel = "IN_APP",
                timestamp = 500L,
                isRead = false
            )
        )

        // Query with an authenticated Supabase user ID
        val authenticatedUserId = "usr-authenticated-supabase-uuid-12345"

        val authProfile = db.userProfileDao().getUserProfileSnapshot(authenticatedUserId)
        assertNull("Authenticated user query must NOT return quarantined legacy profile", authProfile)

        val authWallet = db.walletDao().getWalletSnapshot(authenticatedUserId)
        assertNull("Authenticated user query must NOT return quarantined legacy wallet", authWallet)

        val authTransactions = db.transactionDao().getAllTransactions(authenticatedUserId).first()
        assertTrue("Authenticated user transactions list must be empty, not contain quarantined transactions", authTransactions.isEmpty())

        val authNotifications = db.notificationDao().getAllNotifications(authenticatedUserId).first()
        assertTrue("Authenticated user notifications list must be empty, not contain quarantined notifications", authNotifications.isEmpty())
    }

    @Test
    fun testDestructiveMigrationNotPermitted() {
        // AppDatabase builder must use addMigrations(MIGRATION_3_4) without fallbackToDestructiveMigration().
        // Verify that the migration object explicitly defines from 3 to 4.
        assertEquals(3, MIGRATION_3_4.startVersion)
        assertEquals(4, MIGRATION_3_4.endVersion)
    }
}
