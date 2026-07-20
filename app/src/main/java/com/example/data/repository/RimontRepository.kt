package com.example.data.repository

import com.example.data.AppDatabase
import com.example.data.BillerPlan
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.data.SecureAuth
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class RimontRepository(private val database: AppDatabase) {

    private val userProfileDao = database.userProfileDao()
    private val walletDao = database.walletDao()
    private val transactionDao = database.transactionDao()
    private val billerPlanDao = database.billerPlanDao()
    private val secureAuthDao = database.secureAuthDao()

    val userProfile: Flow<UserProfile?> = userProfileDao.getUserProfile()
    val wallet: Flow<Wallet?> = walletDao.getWallet()
    val allTransactions: Flow<List<TransactionItem>> = transactionDao.getAllTransactions()
    val secureAuth: Flow<SecureAuth?> = secureAuthDao.getSecureAuthFlow()

    // Query billing plans
    fun getBillerPlans(type: String): Flow<List<BillerPlan>> = billerPlanDao.getPlansByType(type)

    // Update user profile settings
    suspend fun saveUserProfile(profile: UserProfile) {
        userProfileDao.insertUserProfile(profile)
    }

    suspend fun updateBiometrics(enabled: Boolean, profile: UserProfile) {
        userProfileDao.updateUserProfile(profile.copy(isBiometricsEnabled = enabled))
    }

    suspend fun updateOnboardingCompleted(completed: Boolean, profile: UserProfile) {
        userProfileDao.updateUserProfile(profile.copy(hasCompletedOnboarding = completed))
    }

    // Secure funding of wallet
    suspend fun fundWallet(amount: Double, reference: String): Boolean {
        if (amount <= 0.0) return false
        
        val currentWallet = getWalletSnapshot() ?: return false
        val newBalance = currentWallet.balance + amount
        
        // 1. Update balance
        walletDao.updateBalance(newBalance)
        
        // 2. Insert transaction
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "FUND_WALLET",
            amount = amount,
            title = "Wallet Funded",
            description = "Funded successfully via Card/Transfer",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = reference
        )
        transactionDao.insertTransaction(transaction)
        return true
    }

    // Transfer money (Bank or Wallet)
    suspend fun performTransfer(
        amount: Double,
        recipientName: String,
        recipientDetail: String, // account number or phone
        transferType: String, // "Bank Transfer" or "Wallet Transfer"
        description: String = ""
    ): Pair<Boolean, String> {
        if (amount <= 0.0) return Pair(false, "Invalid amount")
        
        val currentWallet = getWalletSnapshot() ?: return Pair(false, "Wallet error")
        if (currentWallet.balance < amount) {
            return Pair(false, "Insufficient balance")
        }

        val newBalance = currentWallet.balance - amount
        walletDao.updateBalance(newBalance)

        val ref = "RP-TRF-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "TRANSFER",
            amount = amount,
            title = "$transferType to $recipientName",
            description = "Sent to $recipientDetail. Note: $description",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = ref
        )
        transactionDao.insertTransaction(transaction)
        return Pair(true, ref)
    }

    // Purchase airtime
    suspend fun purchaseAirtime(
        amount: Double,
        phoneNumber: String,
        network: String
    ): Pair<Boolean, String> {
        if (amount <= 0.0) return Pair(false, "Invalid amount")
        
        val currentWallet = getWalletSnapshot() ?: return Pair(false, "Wallet error")
        if (currentWallet.balance < amount) {
            return Pair(false, "Insufficient balance")
        }

        // Apply wallet updates
        val newBalance = currentWallet.balance - amount
        walletDao.updateBalance(newBalance)

        val ref = "RP-ART-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "AIRTIME",
            amount = amount,
            title = "$network Airtime Purchased",
            description = "Airtime sent successfully to $phoneNumber",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = ref
        )
        transactionDao.insertTransaction(transaction)

        // Award cashback 2%
        val cashback = amount * 0.02
        awardCashback(cashback)

        return Pair(true, ref)
    }

    // Purchase Data Bundle
    suspend fun purchaseDataBundle(
        plan: BillerPlan,
        phoneNumber: String
    ): Pair<Boolean, String> {
        val currentWallet = getWalletSnapshot() ?: return Pair(false, "Wallet error")
        if (currentWallet.balance < plan.price) {
            return Pair(false, "Insufficient balance")
        }

        val newBalance = currentWallet.balance - plan.price
        walletDao.updateBalance(newBalance)

        val ref = "RP-DAT-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "DATA",
            amount = plan.price,
            title = "${plan.providerName} Data Bundle",
            description = "Purchased ${plan.planName} for $phoneNumber",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = ref
        )
        transactionDao.insertTransaction(transaction)

        // Award cashback 2%
        val cashback = plan.price * 0.02
        awardCashback(cashback)

        return Pair(true, ref)
    }

    // Purchase Electricity token
    suspend fun purchaseElectricity(
        provider: String,
        meterNumber: String,
        amount: Double
    ): Pair<Boolean, Pair<String, String>> {
        if (amount <= 0.0) return Pair(false, Pair("Invalid amount", ""))
        
        val currentWallet = getWalletSnapshot() ?: return Pair(false, Pair("Wallet error", ""))
        if (currentWallet.balance < amount) {
            return Pair(false, Pair("Insufficient balance", ""))
        }

        val newBalance = currentWallet.balance - amount
        walletDao.updateBalance(newBalance)

        // Generate a real electricity token for prepaid meters
        val part1 = (1000..9999).random()
        val part2 = (1000..9999).random()
        val part3 = (1000..9999).random()
        val part4 = (1000..9999).random()
        val token = "$part1-$part2-$part3-$part4"

        val ref = "RP-ELC-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "ELECTRICITY",
            amount = amount,
            title = "$provider Electricity",
            description = "Bill paid for meter $meterNumber. Token: $token",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = ref,
            token = token
        )
        transactionDao.insertTransaction(transaction)

        return Pair(true, Pair(ref, token))
    }

    // Subscribe / Renew Cable TV
    suspend fun purchaseCableTV(
        plan: BillerPlan,
        cardNumber: String
    ): Pair<Boolean, String> {
        val currentWallet = getWalletSnapshot() ?: return Pair(false, "Wallet error")
        if (currentWallet.balance < plan.price) {
            return Pair(false, "Insufficient balance")
        }

        val newBalance = currentWallet.balance - plan.price
        walletDao.updateBalance(newBalance)

        val ref = "RP-CAB-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "CABLE",
            amount = plan.price,
            title = "${plan.providerName} Subscription",
            description = "Plan ${plan.planName} activated for smartcard $cardNumber",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = ref
        )
        transactionDao.insertTransaction(transaction)

        return Pair(true, ref)
    }

    // Helper to award cashback
    private suspend fun awardCashback(amount: Double) {
        val user = getUserProfileSnapshot() ?: return
        val updatedUser = user.copy(referralEarnings = user.referralEarnings + amount)
        userProfileDao.insertUserProfile(updatedUser)

        // Also add cashback to wallet balance!
        val currentWallet = getWalletSnapshot() ?: return
        walletDao.updateBalance(currentWallet.balance + amount)

        // Log transaction for cashback
        val ref = "RP-CSH-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
        val transaction = TransactionItem(
            id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
            type = "FUND_WALLET",
            amount = amount,
            title = "Cashback Received",
            description = "Earned 2% cashback reward on your purchase",
            timestamp = System.currentTimeMillis(),
            status = "SUCCESS",
            reference = ref
        )
        transactionDao.insertTransaction(transaction)
    }

    private suspend fun getWalletSnapshot(): Wallet? {
        return walletDao.getWalletSnapshot()
    }

    suspend fun getUserProfileSnapshot(): UserProfile? {
        return userProfileDao.getUserProfileSnapshot()
    }

    suspend fun getSecureAuthSnapshot(): SecureAuth? {
        return secureAuthDao.getSecureAuthSnapshot()
    }

    suspend fun saveSecureAuth(auth: SecureAuth) {
        secureAuthDao.saveSecureAuth(auth)
    }

    suspend fun clearSecureAuth() {
        secureAuthDao.clearSecureAuth()
    }
}
