package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [UserProfile::class, Wallet::class, TransactionItem::class, BillerPlan::class, SecureAuth::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao
    abstract fun walletDao(): WalletDao
    abstract fun transactionDao(): TransactionDao
    abstract fun billerPlanDao(): BillerPlanDao
    abstract fun secureAuthDao(): SecureAuthDao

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
                .fallbackToDestructiveMigration()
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
            // 1. Setup default User Profile
            db.userProfileDao().insertUserProfile(
                UserProfile(
                    id = 1,
                    fullName = "John Doe",
                    phoneNumber = "08123456789",
                    email = "johndoe@rimontpay.com",
                    bvn = "22244455588",
                    nin = "99887766554",
                    kycVerified = true,
                    referralCode = "RIMONT9872",
                    referralEarnings = 1500.0,
                    isBiometricsEnabled = false,
                    hasCompletedOnboarding = false
                )
            )

            // 2. Setup default Wallet
            db.walletDao().insertWallet(
                Wallet(
                    id = 1,
                    balance = 25000.0, // Pre-funded with initial wallet balance
                    accountNumber = "1029483012",
                    bankName = "Moniepoint MFB"
                )
            )

            // 3. Pre-populate default transaction history for immediate professional look
            val now = System.currentTimeMillis()
            db.transactionDao().insertTransaction(
                TransactionItem(
                    id = "TXN-84920491",
                    type = "FUND_WALLET",
                    amount = 20000.0,
                    title = "Wallet Funded",
                    description = "Funded via virtual account card transfer",
                    timestamp = now - (3600 * 1000 * 3), // 3 hours ago
                    status = "SUCCESS",
                    reference = "RP-FLD-92849102"
                )
            )
            db.transactionDao().insertTransaction(
                TransactionItem(
                    id = "TXN-10492819",
                    type = "TRANSFER",
                    amount = 4500.0,
                    title = "Transfer to Rimont User",
                    description = "Sent to Jane Smith (08192837462)",
                    timestamp = now - (3600 * 1000 * 24), // 24 hours ago
                    status = "SUCCESS",
                    reference = "RP-TRF-10492819"
                )
            )
            db.transactionDao().insertTransaction(
                TransactionItem(
                    id = "TXN-39402910",
                    type = "AIRTIME",
                    amount = 1000.0,
                    title = "MTN Airtime Purchase",
                    description = "Airtime purchased for 08123456789",
                    timestamp = now - (3600 * 1000 * 48), // 48 hours ago
                    status = "SUCCESS",
                    reference = "RP-ART-39402910"
                )
            )

            // 4. Pre-populate Data Bundle Plans
            val dataPlans = listOf(
                BillerPlan("D_MTN_1", "DATA", "MTN", "MTN 1.5GB (30 Days)", 1200.0, "30 Days"),
                BillerPlan("D_MTN_2", "DATA", "MTN", "MTN 3GB (30 Days)", 2000.0, "30 Days"),
                BillerPlan("D_MTN_3", "DATA", "MTN", "MTN 10GB (30 Days)", 4500.0, "30 Days"),
                BillerPlan("D_AIR_1", "DATA", "Airtel", "Airtel 1.5GB (30 Days)", 1200.0, "30 Days"),
                BillerPlan("D_AIR_2", "DATA", "Airtel", "Airtel 5GB (30 Days)", 2500.0, "30 Days"),
                BillerPlan("D_GLO_1", "DATA", "Glo", "Glo 2.5GB (30 Days)", 1000.0, "30 Days"),
                BillerPlan("D_GLO_2", "DATA", "Glo", "Glo 7GB (30 Days)", 2500.0, "30 Days"),
                BillerPlan("D_9MO_1", "DATA", "9mobile", "9mobile 1.5GB (30 Days)", 1000.0, "30 Days")
            )
            db.billerPlanDao().insertPlans(dataPlans)

            // 5. Pre-populate Cable TV Renewal/Upgrade Plans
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
        }
    }
}
