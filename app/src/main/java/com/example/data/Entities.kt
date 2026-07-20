package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val id: Int = 1,
    val fullName: String = "",
    val phoneNumber: String = "",
    val email: String = "",
    val bvn: String = "",
    val nin: String = "",
    val kycVerified: Boolean = false,
    val referralCode: String = "",
    val referralEarnings: Double = 0.0,
    val isBiometricsEnabled: Boolean = false,
    val hasCompletedOnboarding: Boolean = false
)

@Entity(tableName = "wallet")
data class Wallet(
    @PrimaryKey val id: Int = 1,
    val balance: Double = 15000.0, // default starting promo balance
    val currency: String = "₦",
    val accountNumber: String = "1029483012",
    val bankName: String = "Moniepoint MFB"
)

@Entity(tableName = "transactions")
data class TransactionItem(
    @PrimaryKey val id: String,
    val type: String, // "AIRTIME", "DATA", "ELECTRICITY", "CABLE", "FUND_WALLET", "TRANSFER"
    val amount: Double,
    val title: String,
    val description: String,
    val timestamp: Long,
    val status: String, // "SUCCESS", "PENDING", "FAILED"
    val reference: String,
    val token: String? = null // For electricity prepaid token or extra metadata
)

@Entity(tableName = "biller_plans")
data class BillerPlan(
    @PrimaryKey val id: String,
    val type: String, // "AIRTIME", "DATA", "ELECTRICITY", "CABLE"
    val providerName: String, // "MTN", "Airtel", "Glo", "9mobile", "DSTV", "GOtv", "StarTimes", "IKEDC", "EKEDC"
    val planName: String, // e.g. "1.5GB Data", "Prepaid"
    val price: Double,
    val validity: String = "" // e.g. "30 Days"
)

@Entity(tableName = "secure_auth")
data class SecureAuth(
    @PrimaryKey val id: Int = 1,
    val accessToken: String = "",
    val refreshToken: String = "",
    val encryptedPin: String = "",
    val pinSalt: String = "",
    val tokenExpiresAt: Long = 0,
    val lastLoginTimestamp: Long = 0
)

