package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Migration from Version 3 to Version 4:
 * Introduces Supabase Auth UUID-based multi-user isolation across user-specific tables:
 * - user_profile (primary key changed from Int id to String userId)
 * - wallet (primary key changed from Int id to String userId, non-authoritative flags added)
 * - transactions (userId column added, indices created, non-unique reference index)
 * - notifications (userId column added, indices created)
 * - notification_preferences (primary key changed from Int id to String userId)
 *
 * Zero-Trust Data Quarantine:
 * All pre-existing legacy records are migrated under 'legacy_unassigned' so they cannot
 * be associated with or exposed to an authenticated Supabase user.
 * Legacy wallet balances are preserved for auditability with isAuthoritative = 0 and
 * ledgerStatus = 'QUARANTINED'.
 * secure_auth and biller_plans are retained intact.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1. Migrate user_profile to userId primary key
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `user_profile_v4` (
                `userId` TEXT NOT NULL,
                `fullName` TEXT NOT NULL,
                `phoneNumber` TEXT NOT NULL,
                `email` TEXT NOT NULL,
                `bvn` TEXT NOT NULL,
                `nin` TEXT NOT NULL,
                `kycVerified` INTEGER NOT NULL,
                `referralCode` TEXT NOT NULL,
                `referralEarnings` REAL NOT NULL,
                `isBiometricsEnabled` INTEGER NOT NULL,
                `hasCompletedOnboarding` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`userId`)
            )
        """.trimIndent())
        db.execSQL("""
            INSERT INTO `user_profile_v4` (
                `userId`, `fullName`, `phoneNumber`, `email`, `bvn`, `nin`,
                `kycVerified`, `referralCode`, `referralEarnings`,
                `isBiometricsEnabled`, `hasCompletedOnboarding`, `createdAt`, `updatedAt`
            )
            SELECT
                'legacy_unassigned', `fullName`, `phoneNumber`, `email`, `bvn`, `nin`,
                `kycVerified`, `referralCode`, `referralEarnings`,
                `isBiometricsEnabled`, `hasCompletedOnboarding`, 0, 0
            FROM `user_profile`
        """.trimIndent())
        db.execSQL("DROP TABLE `user_profile`")
        db.execSQL("ALTER TABLE `user_profile_v4` RENAME TO `user_profile`")

        // 2. Migrate wallet to userId primary key with safety audit flags
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `wallet_v4` (
                `userId` TEXT NOT NULL,
                `balance` REAL NOT NULL,
                `currency` TEXT NOT NULL,
                `accountNumber` TEXT NOT NULL,
                `bankName` TEXT NOT NULL,
                `lastSyncedTimestamp` INTEGER NOT NULL,
                `isAuthoritative` INTEGER NOT NULL,
                `ledgerStatus` TEXT NOT NULL,
                PRIMARY KEY(`userId`)
            )
        """.trimIndent())
        db.execSQL("""
            INSERT INTO `wallet_v4` (
                `userId`, `balance`, `currency`, `accountNumber`, `bankName`,
                `lastSyncedTimestamp`, `isAuthoritative`, `ledgerStatus`
            )
            SELECT
                'legacy_unassigned', `balance`, `currency`, `accountNumber`, `bankName`,
                0, 0, 'QUARANTINED'
            FROM `wallet`
        """.trimIndent())
        db.execSQL("DROP TABLE `wallet`")
        db.execSQL("ALTER TABLE `wallet_v4` RENAME TO `wallet`")

        // 3. Migrate transactions with userId partitioning & non-unique reference index
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `transactions_v4` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `type` TEXT NOT NULL,
                `amount` REAL NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `reference` TEXT NOT NULL,
                `token` TEXT,
                PRIMARY KEY(`id`)
            )
        """.trimIndent())
        db.execSQL("""
            INSERT INTO `transactions_v4` (
                `id`, `userId`, `type`, `amount`, `title`, `description`,
                `timestamp`, `status`, `reference`, `token`
            )
            SELECT
                `id`, 'legacy_unassigned', `type`, `amount`, `title`, `description`,
                `timestamp`, `status`, `reference`, `token`
            FROM `transactions`
        """.trimIndent())
        db.execSQL("DROP TABLE `transactions`")
        db.execSQL("ALTER TABLE `transactions_v4` RENAME TO `transactions`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_userId` ON `transactions` (`userId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_userId_timestamp` ON `transactions` (`userId`, `timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_reference` ON `transactions` (`reference`)")

        // 4. Migrate notifications with userId partitioning
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `notifications_v4` (
                `id` TEXT NOT NULL,
                `userId` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `message` TEXT NOT NULL,
                `type` TEXT NOT NULL,
                `channel` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL,
                `isRead` INTEGER NOT NULL,
                `referenceId` TEXT,
                PRIMARY KEY(`id`)
            )
        """.trimIndent())
        db.execSQL("""
            INSERT INTO `notifications_v4` (
                `id`, `userId`, `title`, `message`, `type`, `channel`,
                `timestamp`, `isRead`, `referenceId`
            )
            SELECT
                `id`, 'legacy_unassigned', `title`, `message`, `type`, `channel`,
                `timestamp`, `isRead`, `referenceId`
            FROM `notifications`
        """.trimIndent())
        db.execSQL("DROP TABLE `notifications`")
        db.execSQL("ALTER TABLE `notifications_v4` RENAME TO `notifications`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_userId` ON `notifications` (`userId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_userId_timestamp` ON `notifications` (`userId`, `timestamp`)")

        // 5. Migrate notification_preferences to userId primary key
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `notification_preferences_v4` (
                `userId` TEXT NOT NULL,
                `pushEnabled` INTEGER NOT NULL,
                `emailAlertsEnabled` INTEGER NOT NULL,
                `smsAlertsEnabled` INTEGER NOT NULL,
                `transactionAlertsEnabled` INTEGER NOT NULL,
                `securityAlertsEnabled` INTEGER NOT NULL,
                `cashbackAlertsEnabled` INTEGER NOT NULL,
                PRIMARY KEY(`userId`)
            )
        """.trimIndent())
        db.execSQL("""
            INSERT INTO `notification_preferences_v4` (
                `userId`, `pushEnabled`, `emailAlertsEnabled`, `smsAlertsEnabled`,
                `transactionAlertsEnabled`, `securityAlertsEnabled`, `cashbackAlertsEnabled`
            )
            SELECT
                'legacy_unassigned', `pushEnabled`, `emailAlertsEnabled`, `smsAlertsEnabled`,
                `transactionAlertsEnabled`, `securityAlertsEnabled`, `cashbackAlertsEnabled`
            FROM `notification_preferences`
        """.trimIndent())
        db.execSQL("DROP TABLE `notification_preferences`")
        db.execSQL("ALTER TABLE `notification_preferences_v4` RENAME TO `notification_preferences`")
    }
}

@Database(
    entities = [
        UserProfile::class,
        Wallet::class,
        TransactionItem::class,
        BillerPlan::class,
        SecureAuth::class,
        NotificationItem::class,
        NotificationPreferences::class
    ],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao
    abstract fun walletDao(): WalletDao
    abstract fun transactionDao(): TransactionDao
    abstract fun billerPlanDao(): BillerPlanDao
    abstract fun secureAuthDao(): SecureAuthDao
    abstract fun notificationDao(): NotificationDao
    abstract fun notificationPreferencesDao(): NotificationPreferencesDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context, scope: CoroutineScope): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "rimontpay_database"
                )
                .addMigrations(MIGRATION_3_4)
                .addCallback(DatabaseCallback(scope))
                .build()
                INSTANCE = instance
                instance
            }
        }
    }

    private class DatabaseCallback(
        private val scope: CoroutineScope
    ) : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            INSTANCE?.let { database ->
                scope.launch(Dispatchers.IO) {
                    populateDatabase(database)
                }
            }
        }

        private suspend fun populateDatabase(db: AppDatabase) {
            // 1. Setup default User Profile (quarantined under legacy identity)
            db.userProfileDao().insertUserProfile(
                UserProfile(
                    userId = LEGACY_USER_ID,
                    fullName = "John Doe",
                    phoneNumber = "08123456789",
                    email = "johndoe@rimontpay.com",
                    bvn = "",
                    nin = "",
                    kycVerified = false,
                    referralCode = "RIMONT9872",
                    referralEarnings = 0.0,
                    isBiometricsEnabled = false,
                    hasCompletedOnboarding = false
                )
            )

            // 2. Setup default Wallet (Quarantined, non-authoritative)
            db.walletDao().insertWallet(
                Wallet(
                    userId = LEGACY_USER_ID,
                    balance = 0.0,
                    accountNumber = "1029483012",
                    bankName = "Moniepoint MFB",
                    isAuthoritative = false,
                    ledgerStatus = "QUARANTINED"
                )
            )

            // 3. Pre-populate Data Bundle Plans (Device-global catalog)
            val dataPlans = listOf(
                // MTN
                BillerPlan("D_MTN_1D", "DATA", "MTN", "MTN 1GB (Daily)", 350.0, "1 Day"),
                BillerPlan("D_MTN_2D", "DATA", "MTN", "MTN 2.5GB (2-Day)", 750.0, "2 Days"),
                BillerPlan("D_MTN_1", "DATA", "MTN", "MTN 1.5GB (Monthly)", 1200.0, "30 Days"),
                BillerPlan("D_MTN_2", "DATA", "MTN", "MTN 3GB (Monthly)", 2000.0, "30 Days"),
                BillerPlan("D_MTN_3", "DATA", "MTN", "MTN 10GB (Monthly)", 4500.0, "30 Days"),
                BillerPlan("D_MTN_4", "DATA", "MTN", "MTN 20GB (Monthly)", 8000.0, "30 Days"),
                // Airtel
                BillerPlan("D_AIR_1D", "DATA", "Airtel", "Airtel 1GB (Daily)", 350.0, "1 Day"),
                BillerPlan("D_AIR_1", "DATA", "Airtel", "Airtel 1.5GB (Monthly)", 1200.0, "30 Days"),
                BillerPlan("D_AIR_2", "DATA", "Airtel", "Airtel 5GB (Monthly)", 2500.0, "30 Days"),
                BillerPlan("D_AIR_3", "DATA", "Airtel", "Airtel 10GB (Monthly)", 4500.0, "30 Days"),
                BillerPlan("D_AIR_4", "DATA", "Airtel", "Airtel 20GB (Monthly)", 8000.0, "30 Days"),
                // Glo
                BillerPlan("D_GLO_1D", "DATA", "Glo", "Glo 1GB (Daily)", 300.0, "1 Day"),
                BillerPlan("D_GLO_1", "DATA", "Glo", "Glo 2.5GB (Monthly)", 1000.0, "30 Days"),
                BillerPlan("D_GLO_2", "DATA", "Glo", "Glo 7GB (Monthly)", 2500.0, "30 Days"),
                BillerPlan("D_GLO_3", "DATA", "Glo", "Glo 12GB (Monthly)", 4000.0, "30 Days"),
                // 9mobile
                BillerPlan("D_9MO_1D", "DATA", "9mobile", "9mobile 1GB (Daily)", 300.0, "1 Day"),
                BillerPlan("D_9MO_1", "DATA", "9mobile", "9mobile 1.5GB (Monthly)", 1000.0, "30 Days"),
                BillerPlan("D_9MO_2", "DATA", "9mobile", "9mobile 4.5GB (Monthly)", 2000.0, "30 Days"),
                BillerPlan("D_9MO_3", "DATA", "9mobile", "9mobile 11GB (Monthly)", 4000.0, "30 Days")
            )
            db.billerPlanDao().insertPlans(dataPlans)

            // 5. Pre-populate Cable TV Renewal/Upgrade Plans (Device-global catalog)
            val cablePlans = listOf(
                BillerPlan("C_DSTV_1", "CABLE", "DSTV", "DSTV Padi (Renew)", 2500.0, "1 Month"),
                BillerPlan("C_DSTV_2", "CABLE", "DSTV", "DSTV Yanga (Renew/Upgrade)", 3500.0, "1 Month"),
                BillerPlan("C_DSTV_3", "CABLE", "DSTV", "DSTV Compact Plus (Upgrade)", 16500.0, "1 Month"),
                BillerPlan("C_GOTV_1", "CABLE", "GOtv", "GOtv Smallie (Renew)", 1100.0, "1 Month"),
                BillerPlan("C_GOTV_2", "CABLE", "GOtv", "GOtv Max (Renew/Upgrade)", 4850.0, "1 Month"),
                BillerPlan("C_STAR_1", "CABLE", "StarTimes", "StarTimes Nova (Renew)", 1200.0, "1 Month"),
                BillerPlan("C_STAR_2", "CABLE", "StarTimes", "StarTimes Classic (Upgrade)", 3100.0, "1 Month")
            )
            db.billerPlanDao().insertPlans(cablePlans)

            // 6. Setup default Notification Preferences (quarantined under legacy identity)
            db.notificationPreferencesDao().savePreferences(
                NotificationPreferences(
                    userId = LEGACY_USER_ID,
                    pushEnabled = true,
                    emailAlertsEnabled = true,
                    smsAlertsEnabled = true,
                    transactionAlertsEnabled = true,
                    securityAlertsEnabled = true,
                    cashbackAlertsEnabled = true
                )
            )

            // 7. Seed initial welcome security & onboarding notification
            db.notificationDao().insertNotification(
                NotificationItem(
                    id = "NOTIF-WELCOME",
                    userId = LEGACY_USER_ID,
                    title = "Welcome to RimontPay! 🚀",
                    message = "Your high-speed fintech wallet is ready. Earn 2% instant cashback on all bill payments and VTU recharges.",
                    type = "SYSTEM",
                    channel = "IN_APP",
                    timestamp = System.currentTimeMillis(),
                    isRead = false
                )
            )
        }
    }
}
