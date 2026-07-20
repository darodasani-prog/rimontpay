package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    fun getUserProfile(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    suspend fun getUserProfileSnapshot(): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUserProfile(profile: UserProfile)

    @Update
    suspend fun updateUserProfile(profile: UserProfile)
}

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallet WHERE id = 1 LIMIT 1")
    fun getWallet(): Flow<Wallet?>

    @Query("SELECT * FROM wallet WHERE id = 1 LIMIT 1")
    suspend fun getWalletSnapshot(): Wallet?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWallet(wallet: Wallet)

    @Query("UPDATE wallet SET balance = :newBalance WHERE id = 1")
    suspend fun updateBalance(newBalance: Double)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC")
    fun getAllTransactions(): Flow<List<TransactionItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionItem)
}

@Dao
interface BillerPlanDao {
    @Query("SELECT * FROM biller_plans WHERE type = :type")
    fun getPlansByType(type: String): Flow<List<BillerPlan>>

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

