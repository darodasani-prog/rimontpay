package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE userId = :userId LIMIT 1")
    fun getUserProfile(userId: String): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE userId = :userId LIMIT 1")
    suspend fun getUserProfileSnapshot(userId: String): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUserProfile(profile: UserProfile)

    @Update
    suspend fun updateUserProfile(profile: UserProfile)
}

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallet WHERE userId = :userId LIMIT 1")
    fun getWallet(userId: String): Flow<Wallet?>

    @Query("SELECT * FROM wallet WHERE userId = :userId LIMIT 1")
    suspend fun getWalletSnapshot(userId: String): Wallet?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWallet(wallet: Wallet)

    @Query("UPDATE wallet SET balance = :newBalance, lastSyncedTimestamp = :timestamp WHERE userId = :userId")
    suspend fun updateBalance(newBalance: Double, userId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE wallet SET accountNumber = :accountNumber, bankName = :bankName WHERE userId = :userId")
    suspend fun updateVirtualAccount(accountNumber: String, bankName: String, userId: String)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE userId = :userId ORDER BY timestamp DESC")
    fun getAllTransactions(userId: String): Flow<List<TransactionItem>>

    @Query("SELECT * FROM transactions WHERE userId = :userId ORDER BY timestamp DESC")
    suspend fun getAllTransactionsSnapshot(userId: String): List<TransactionItem>

    @Query("SELECT * FROM transactions WHERE userId = :userId AND reference = :reference LIMIT 1")
    suspend fun getTransactionByReference(reference: String, userId: String): TransactionItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(transactions: List<TransactionItem>)

    @Query("DELETE FROM transactions WHERE userId = :userId")
    suspend fun deleteAllTransactions(userId: String)
}

@Dao
interface BillerPlanDao {
    @Query("SELECT * FROM biller_plans WHERE type = :type")
    fun getPlansByType(type: String): Flow<List<BillerPlan>>

    @Query("SELECT * FROM biller_plans WHERE type = :type")
    suspend fun getPlansByTypeSnapshot(type: String): List<BillerPlan>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlans(plans: List<BillerPlan>)
}

@Dao
interface SecureAuthDao {
    @Query("SELECT * FROM secure_auth WHERE id = 1 LIMIT 1")
    fun getSecureAuthFlow(): Flow<SecureAuth?>

    @Query("SELECT * FROM secure_auth WHERE id = 1 LIMIT 1")
    suspend fun getSecureAuthSnapshot(): SecureAuth?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSecureAuth(auth: SecureAuth)

    @Query("DELETE FROM secure_auth WHERE id = 1")
    suspend fun clearSecureAuth()
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY timestamp DESC")
    fun getAllNotifications(userId: String): Flow<List<NotificationItem>>

    @Query("SELECT * FROM notifications WHERE userId = :userId ORDER BY timestamp DESC")
    suspend fun getAllNotificationsSnapshot(userId: String): List<NotificationItem>

    @Query("SELECT COUNT(*) FROM notifications WHERE userId = :userId AND isRead = 0")
    fun getUnreadCount(userId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: NotificationItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotifications(notifications: List<NotificationItem>)

    @Query("UPDATE notifications SET isRead = 1 WHERE userId = :userId AND id = :id")
    suspend fun markAsRead(id: String, userId: String)

    @Query("UPDATE notifications SET isRead = 1 WHERE userId = :userId")
    suspend fun markAllAsRead(userId: String)

    @Query("DELETE FROM notifications WHERE userId = :userId AND id = :id")
    suspend fun deleteNotification(id: String, userId: String)

    @Query("DELETE FROM notifications WHERE userId = :userId")
    suspend fun clearAllNotifications(userId: String)
}

@Dao
interface NotificationPreferencesDao {
    @Query("SELECT * FROM notification_preferences WHERE userId = :userId LIMIT 1")
    fun getPreferences(userId: String): Flow<NotificationPreferences?>

    @Query("SELECT * FROM notification_preferences WHERE userId = :userId LIMIT 1")
    suspend fun getPreferencesSnapshot(userId: String): NotificationPreferences?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePreferences(preferences: NotificationPreferences)
}
