package com.example.data

import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Reserved identifier for unlinked, pre-migration, or mock data.
 * Guarantees that legacy records are quarantined and never automatically
 * associated with an authenticated Supabase user.
 */
const val LEGACY_USER_ID = "legacy_unassigned"

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val userId: String = LEGACY_USER_ID,
    val fullName: String = "",
    val phoneNumber: String = "",
    val email: String = "",
    val bvn: String = "",
    val nin: String = "",
    val kycVerified: Boolean = false,
    val referralCode: String = "",
    val referralEarnings: Double = 0.0,
    val isBiometricsEnabled: Boolean = false,
    val hasCompletedOnboarding: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    @Ignore
    constructor(
        id: Int,
        fullName: String = "",
        phoneNumber: String = "",
        email: String = "",
        bvn: String = "",
        nin: String = "",
        kycVerified: Boolean = false,
        referralCode: String = "",
        referralEarnings: Double = 0.0,
        isBiometricsEnabled: Boolean = false,
        hasCompletedOnboarding: Boolean = false,
        createdAt: Long = 0L,
        updatedAt: Long = 0L
    ) : this(
        userId = if (id == 1) LEGACY_USER_ID else "user_$id",
        fullName = fullName,
        phoneNumber = phoneNumber,
        email = email,
        bvn = bvn,
        nin = nin,
        kycVerified = kycVerified,
        referralCode = referralCode,
        referralEarnings = referralEarnings,
        isBiometricsEnabled = isBiometricsEnabled,
        hasCompletedOnboarding = hasCompletedOnboarding,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

@Entity(tableName = "wallet")
data class Wallet(
    @PrimaryKey val userId: String = LEGACY_USER_ID,
    val balance: Double = 0.0, // preserved local cache, non-authoritative
    val currency: String = "₦",
    val accountNumber: String = "1029483012",
    val bankName: String = "Moniepoint MFB",
    val lastSyncedTimestamp: Long = 0L,
    val isAuthoritative: Boolean = false,
    val ledgerStatus: String = "QUARANTINED"
) {
    @Ignore
    constructor(
        id: Int,
        balance: Double = 0.0,
        currency: String = "₦",
        accountNumber: String = "1029483012",
        bankName: String = "Moniepoint MFB"
    ) : this(
        userId = if (id == 1) LEGACY_USER_ID else "wallet_$id",
        balance = balance,
        currency = currency,
        accountNumber = accountNumber,
        bankName = bankName,
        lastSyncedTimestamp = 0L,
        isAuthoritative = false,
        ledgerStatus = "QUARANTINED"
    )
}

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["userId", "timestamp"]),
        Index(value = ["reference"]) // non-unique to safely prevent migration collision
    ]
)
data class TransactionItem(
    @PrimaryKey val id: String,
    val userId: String = LEGACY_USER_ID,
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

/**
 * Retained unchanged in Version 4 to preserve existing PIN handling and test dependencies.
 */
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

@Entity(
    tableName = "notifications",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["userId", "timestamp"])
    ]
)
data class NotificationItem(
    @PrimaryKey val id: String,
    val userId: String = LEGACY_USER_ID,
    val title: String,
    val message: String,
    val type: String, // "TRANSACTION", "WALLET", "CASHBACK", "SECURITY", "SYSTEM"
    val channel: String = "PUSH", // "PUSH", "EMAIL", "SMS", "IN_APP"
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val referenceId: String? = null // e.g. transaction reference or token
)

@Entity(tableName = "notification_preferences")
data class NotificationPreferences(
    @PrimaryKey val userId: String = LEGACY_USER_ID,
    val pushEnabled: Boolean = true,
    val emailAlertsEnabled: Boolean = true,
    val smsAlertsEnabled: Boolean = true,
    val transactionAlertsEnabled: Boolean = true,
    val securityAlertsEnabled: Boolean = true,
    val cashbackAlertsEnabled: Boolean = true
) {
    @Ignore
    constructor(
        id: Int,
        pushEnabled: Boolean = true,
        emailAlertsEnabled: Boolean = true,
        smsAlertsEnabled: Boolean = true,
        transactionAlertsEnabled: Boolean = true,
        securityAlertsEnabled: Boolean = true,
        cashbackAlertsEnabled: Boolean = true
    ) : this(
        userId = if (id == 1) LEGACY_USER_ID else "prefs_$id",
        pushEnabled = pushEnabled,
        emailAlertsEnabled = emailAlertsEnabled,
        smsAlertsEnabled = smsAlertsEnabled,
        transactionAlertsEnabled = transactionAlertsEnabled,
        securityAlertsEnabled = securityAlertsEnabled,
        cashbackAlertsEnabled = cashbackAlertsEnabled
    )
}
