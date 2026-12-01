package com.example.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.data.AccountOwnershipBoundary
import com.example.data.AppDatabase
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.data.network.RimontSupabaseClient
import com.example.security.TransactionPinValidator
import com.example.util.P2pIdentifierUtils
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class SupabaseProfileDto(
    @SerialName("user_id") val userId: String,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("kyc_tier") val kycTier: String = "TIER_0",
    @SerialName("account_status") val accountStatus: String = "ACTIVE",
    @SerialName("has_transaction_pin") val hasTransactionPin: Boolean = false,
    @SerialName("rimont_account_number") val rimontAccountNumber: String? = null,
    @SerialName("username_tag") val usernameTag: String? = null
)

@Serializable
data class RimontIdentityDto(
    @SerialName("user_id") val userId: String = "",
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("email") val email: String? = null,
    @SerialName("rimont_account_number") val rimontAccountNumber: String = "",
    @SerialName("username_tag") val usernameTag: String? = null
)

data class CloudAccountSyncResult(
    val hasTransactionPin: Boolean = false,
    val rimontAccountNumber: String = "",
    val usernameTag: String? = null
)

@Serializable
data class WalletSummaryDto(
    @SerialName("account_id") val accountId: String,
    @SerialName("currency") val currency: String,
    @SerialName("status") val status: String,
    @SerialName("settled_balance") val settledBalance: Double,
    @SerialName("pending_balance") val pendingBalance: Double,
    @SerialName("available_balance") val availableBalance: Double,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
data class LedgerTransactionDto(
    @SerialName("journal_entry_id") val journalEntryId: String,
    @SerialName("operation") val operation: String,
    @SerialName("direction") val direction: String,
    @SerialName("amount") val amount: Double,
    @SerialName("currency") val currency: String,
    @SerialName("narration") val narration: String,
    @SerialName("external_reference") val externalReference: String? = null,
    @SerialName("is_reversal") val isReversal: Boolean = false,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class TransferRecipientDto(
    @SerialName("recipient_user_id") val recipientUserId: String,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("phone_e164") val phoneE164: String
)

@Serializable
data class P2pRecipientDto(
    @SerialName("recipient_user_id") val recipientUserId: String,
    @SerialName("full_name") val fullName: String = "",
    @SerialName("rimont_account_number") val rimontAccountNumber: String = "",
    @SerialName("username_tag") val usernameTag: String? = null,
    @SerialName("phone_e164") val phoneE164: String = "",
    @SerialName("email_masked") val emailMasked: String? = null,
    @SerialName("avatar_initials") val avatarInitials: String = ""
) {
    val resolvedInitials: String
        get() = avatarInitials.takeIf { it.isNotBlank() }
            ?: P2pIdentifierUtils.computeAvatarInitials(fullName)

    val formattedTag: String?
        get() = usernameTag?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }?.let { "@$it" }
}

@Serializable
data class P2pTransferResultDto(
    @SerialName("journal_id") val journalId: String,
    @SerialName("recipient_user_id") val recipientUserId: String = "",
    @SerialName("recipient_name") val recipientName: String? = null,
    @SerialName("amount_transferred") val amountTransferred: Double,
    @SerialName("fee_charged") val feeCharged: Double = 0.0,
    @SerialName("new_available_balance") val newAvailableBalance: Double
)

@Serializable
data class P2pInstantTransferResultDto(
    @SerialName("journal_id") val journalId: String,
    @SerialName("reference") val reference: String = "",
    @SerialName("recipient_user_id") val recipientUserId: String = "",
    @SerialName("recipient_name") val recipientName: String? = null,
    @SerialName("recipient_account_number") val recipientAccountNumber: String = "",
    @SerialName("recipient_username_tag") val recipientUsernameTag: String? = null,
    @SerialName("recipient_phone") val recipientPhone: String = "",
    @SerialName("amount_transferred") val amountTransferred: Double,
    @SerialName("fee_charged") val feeCharged: Double = 0.0,
    @SerialName("new_available_balance") val newAvailableBalance: Double,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class FlutterwaveCheckoutSession(
    @SerialName("status") val status: String = "",
    @SerialName("tx_ref") val txRef: String = "",
    @SerialName("checkout_url") val checkoutUrl: String = "",
    @SerialName("account_number") val accountNumber: String = "",
    @SerialName("account_bank_name") val accountBankName: String = "",
    @SerialName("account_name") val accountName: String = "",
    @SerialName("amount") val amount: Double = 0.0,
    @SerialName("expires_at") val expiresAt: String? = null
)

@Serializable
data class VirtualAccountResponse(
    @SerialName("status") val status: String = "",
    @SerialName("is_permanent") val isPermanent: Boolean = false,
    @SerialName("account_number") val accountNumber: String = "",
    @SerialName("bank_name") val bankName: String = "",
    @SerialName("account_name") val accountName: String = "",
    @SerialName("tx_ref") val txRef: String = "",
    @SerialName("expiry_date") val expiryDate: String? = null,
    @SerialName("amount") val amount: Double? = null
)

@Serializable
data class BankWithdrawalResponse(
    @SerialName("status") val status: String = "",
    @SerialName("journal_id") val journalId: String? = null,
    @SerialName("reference") val reference: String = "",
    @SerialName("flw_transfer_id") val flwTransferId: String? = null,
    @SerialName("flw_status") val flwStatus: String = "",
    @SerialName("amount_transferred") val amountTransferred: Double = 0.0,
    @SerialName("fee_charged") val feeCharged: Double = 0.0,
    @SerialName("total_debited") val totalDebited: Double = 0.0,
    @SerialName("new_settled_balance") val newSettledBalance: Double = 0.0,
    @SerialName("new_available_balance") val newAvailableBalance: Double? = null
) {
    val resolvedBalance: Double
        get() = newAvailableBalance ?: newSettledBalance
}

@Serializable
data class AirtimePurchaseResponse(
    @SerialName("status") val status: String = "",
    @SerialName("journal_id") val journalId: String? = null,
    @SerialName("request_id") val requestId: String = "",
    @SerialName("vtpass_status") val vtpassStatus: String = "",
    @SerialName("commission") val commission: Double = 0.0,
    @SerialName("new_settled_balance") val newSettledBalance: Double = 0.0
)

@Serializable
data class DataPlanVariation(
    @SerialName("variation_code") val variationCode: String,
    val name: String,
    val amount: Double,
    @SerialName("fixed_price") val fixedPrice: String = "Yes"
)

@Serializable
data class DataPlansResponse(
    @SerialName("service_id") val serviceId: String = "",
    @SerialName("service_name") val serviceName: String = "",
    val plans: List<DataPlanVariation> = emptyList()
)

@Serializable
data class VtuCheckoutResponse(
    @SerialName("order_id") val orderId: String = "",
    @SerialName("flw_reference") val flwReference: String = "",
    @SerialName("product_type") val productType: String = "",
    val network: String = "",
    @SerialName("plan_name") val planName: String? = null,
    @SerialName("recipient_phone") val recipientPhone: String = "",
    val amount: Double = 0.0,
    @SerialName("account_number") val accountNumber: String = "",
    @SerialName("bank_name") val bankName: String = "",
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("payment_status") val paymentStatus: String = "AWAITING_PAYMENT"
)

@Serializable
data class VtuOrderRecord(
    @SerialName("order_id") val orderId: String = "",
    @SerialName("flw_reference") val flwReference: String = "",
    @SerialName("product_type") val productType: String = "",
    val network: String = "",
    @SerialName("plan_name") val planName: String? = null,
    @SerialName("recipient_phone") val recipientPhone: String = "",
    @SerialName("amount_ngn") val amountNgn: Double = 0.0,
    @SerialName("payment_status") val paymentStatus: String = "",
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class NigerianBankOption(
    val code: String,
    val name: String,
    val id: Long? = null
)

@Serializable
data class BankAccountResolveResponse(
    @SerialName("status") val status: String = "",
    @SerialName("account_number") val accountNumber: String = "",
    @SerialName("account_name") val accountName: String = "",
    @SerialName("bank_code") val bankCode: String = ""
)

@Serializable
data class VtpassVariationOption(
    @SerialName("variation_code") val variationCode: String,
    val name: String,
    val amount: Double = 0.0,
    @SerialName("variation_amount") val variationAmount: Double? = null,
    @SerialName("fixedPrice") val fixedPrice: String = "Yes"
) {
    val effectiveAmount: Double
        get() = if (amount > 0.0) amount else (variationAmount ?: 0.0)
}

@Serializable
data class VtpassVariationsResponse(
    val status: String = "",
    @SerialName("serviceID") val serviceId: String = "",
    @SerialName("service_name") val serviceName: String = "",
    @SerialName("convenience_fee") val convenienceFee: Double = 0.0,
    val variations: List<VtpassVariationOption> = emptyList()
)

@Serializable
data class VtpassVerifyResult(
    val status: String = "",
    @SerialName("serviceID") val serviceId: String = "",
    @SerialName("billersCode") val billersCode: String = "",
    @SerialName("customer_name") val customerName: String = "",
    val address: String? = null,
    @SerialName("meter_number") val meterNumber: String? = null,
    @SerialName("current_bouquet") val currentBouquet: String? = null,
    @SerialName("due_date") val dueDate: String? = null,
    @SerialName("customer_type") val customerType: String? = null,
    @SerialName("renewal_amount") val renewalAmount: Double? = null
)

@Serializable
data class VtpassPayResponse(
    val status: String = "",
    @SerialName("journal_id") val journalId: String? = null,
    val reference: String = "",
    @SerialName("request_id") val requestId: String = "",
    @SerialName("vtpass_code") val vtpassCode: String = "",
    @SerialName("vtpass_status") val vtpassStatus: String = "",
    @SerialName("transaction_id") val transactionId: String? = null,
    @SerialName("bill_type") val billType: String = "",
    @SerialName("service_id") val serviceId: String = "",
    @SerialName("billers_code") val billersCode: String = "",
    @SerialName("customer_name") val customerName: String? = null,
    val amount: Double = 0.0,
    @SerialName("fee_charged") val feeCharged: Double = 0.0,
    @SerialName("total_debited") val totalDebited: Double = 0.0,
    @SerialName("purchased_code") val purchasedCode: String? = null,
    val token: String? = null,
    val units: String? = null,
    @SerialName("new_settled_balance") val newSettledBalance: Double = 0.0,
    @SerialName("new_available_balance") val newAvailableBalance: Double? = null
) {
    val resolvedBalance: Double
        get() = newAvailableBalance ?: newSettledBalance

    val effectiveToken: String?
        get() = token?.takeIf { it.isNotBlank() }
            ?: purchasedCode?.replace(Regex("^token\\s*:\\s*", RegexOption.IGNORE_CASE), "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
}

val NIGERIAN_CBN_BANKS = listOf(
    NigerianBankOption("100004", "OPay (Paycom)"),
    NigerianBankOption("100033", "PalmPay"),
    NigerianBankOption("50515", "Moniepoint MFB"),
    NigerianBankOption("50211", "Kuda Bank"),
    NigerianBankOption("058", "GTBank"),
    NigerianBankOption("044", "Access Bank"),
    NigerianBankOption("033", "United Bank for Africa (UBA)"),
    NigerianBankOption("057", "Zenith Bank"),
    NigerianBankOption("011", "First Bank of Nigeria"),
    NigerianBankOption("063", "Access Bank (Diamond)"),
    NigerianBankOption("023", "Citibank Nigeria"),
    NigerianBankOption("050", "Ecobank Nigeria"),
    NigerianBankOption("070", "Fidelity Bank"),
    NigerianBankOption("214", "First City Monument Bank (FCMB)"),
    NigerianBankOption("103", "Globus Bank"),
    NigerianBankOption("301", "Jaiz Bank"),
    NigerianBankOption("082", "Keystone Bank"),
    NigerianBankOption("303", "Lotus Bank"),
    NigerianBankOption("104", "Parallex Bank"),
    NigerianBankOption("076", "Polaris Bank"),
    NigerianBankOption("105", "PremiumTrust Bank"),
    NigerianBankOption("101", "Providus Bank"),
    NigerianBankOption("106", "Signature Bank"),
    NigerianBankOption("221", "Stanbic IBTC Bank"),
    NigerianBankOption("068", "Standard Chartered Bank"),
    NigerianBankOption("232", "Sterling Bank"),
    NigerianBankOption("100", "SunTrust Bank"),
    NigerianBankOption("302", "TAJ Bank"),
    NigerianBankOption("102", "Titan Trust Bank"),
    NigerianBankOption("032", "Union Bank of Nigeria"),
    NigerianBankOption("215", "Unity Bank"),
    NigerianBankOption("035", "Wema Bank (ALAT)"),
    NigerianBankOption("120001", "9mobile 9Payment Service Bank (9PSB)"),
    NigerianBankOption("120004", "Airtel Smartcash PSB"),
    NigerianBankOption("120002", "HopePSB"),
    NigerianBankOption("120003", "MTN MoMo PSB"),
    NigerianBankOption("565", "Carbon"),
    NigerianBankOption("50171", "FairMoney Microfinance Bank"),
    NigerianBankOption("090110", "VFD Microfinance Bank (VBank)"),
    NigerianBankOption("50746", "Sparkle Microfinance Bank"),
    NigerianBankOption("51251", "Mint-Finex MFB (Mintyn)"),
    NigerianBankOption("50926", "Rubies MFB"),
    NigerianBankOption("50823", "Eyowo"),
    NigerianBankOption("50563", "Safe Haven Microfinance Bank"),
    NigerianBankOption("50870", "Dot Microfinance Bank"),
    NigerianBankOption("51314", "Renmoney MFB"),
    NigerianBankOption("50126", "Paga"),
    NigerianBankOption("51297", "Raven Bank"),
    NigerianBankOption("559", "Coronation Merchant Bank"),
    NigerianBankOption("501", "FSDH Merchant Bank"),
    NigerianBankOption("402", "Abbey Mortgage Bank")
)

/**
 * Authoritative synchronization and P2P ledger bridge between Supabase (`public.profiles`,
 * `get_my_wallet_summary`, `get_my_transactions`, `lookup_transfer_recipient`,
 * `send_ngn_p2p_transfer`) and user-partitioned local Room cache.
 */
class SupabaseLedgerRepository(
    private val database: AppDatabase,
    private val supabaseClient: SupabaseClient = RimontSupabaseClient.client
) {
    private val userProfileDao = database.userProfileDao()
    private val walletDao = database.walletDao()
    private val transactionDao = database.transactionDao()

    @OptIn(ExperimentalSerializationApi::class)
    private val ledgerJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val edgeFunctionClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun syncAccountFromCloud(session: SupabaseUserSession): Result<CloudAccountSyncResult> = withContext(Dispatchers.IO) {
        val verifiedUserId = try {
            AccountOwnershipBoundary.validateUserId(session.userId, session.userId)
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        }

        try {
            // 1. Fetch authoritative profile row from public.profiles (safe columns only; never query PIN hashes)
            var remoteProfile = try {
                supabaseClient.postgrest["profiles"]
                    .select(
                        columns = Columns.list(
                            "user_id",
                            "full_name",
                            "phone_number",
                            "kyc_tier",
                            "account_status",
                            "has_transaction_pin",
                            "rimont_account_number",
                            "username_tag"
                        )
                    ) {
                        filter {
                            eq("user_id", verifiedUserId)
                        }
                    }
                    .decodeList<SupabaseProfileDto>()
                    .firstOrNull()
            } catch (e: Exception) {
                Log.w("SupabaseLedgerRepo", "Profile select with Sprint 3 columns warning: ${e.message}")
                try {
                    supabaseClient.postgrest["profiles"]
                        .select(
                            columns = Columns.list(
                                "user_id",
                                "full_name",
                                "phone_number",
                                "kyc_tier",
                                "account_status",
                                "has_transaction_pin"
                            )
                        ) {
                            filter {
                                eq("user_id", verifiedUserId)
                            }
                        }
                        .decodeList<SupabaseProfileDto>()
                        .firstOrNull()
                } catch (pinFallbackErr: Exception) {
                    Log.w("SupabaseLedgerRepo", "Profile select with PIN flag warning: ${pinFallbackErr.message}")
                    try {
                        supabaseClient.postgrest["profiles"]
                            .select(
                                columns = Columns.list(
                                    "user_id",
                                    "full_name",
                                    "phone_number",
                                    "kyc_tier",
                                    "account_status"
                                )
                            ) {
                                filter {
                                    eq("user_id", verifiedUserId)
                                }
                            }
                            .decodeList<SupabaseProfileDto>()
                            .firstOrNull()
                    } catch (fallbackErr: Exception) {
                        Log.w("SupabaseLedgerRepo", "Profile fallback select warning: ${fallbackErr.message}")
                        null
                    }
                }
            }

            // Ensure server-side 10-digit RimontPay account number and phone metadata exist
            var ensuredIdentity: RimontIdentityDto? = null
            if (remoteProfile?.rimontAccountNumber.isNullOrBlank() || remoteProfile?.phoneNumber.isNullOrBlank()) {
                ensuredIdentity = try {
                    val rpcRes = supabaseClient.postgrest.rpc("ensure_my_rimont_identity")
                    decodeListOrSingle<RimontIdentityDto>(rpcRes.data).firstOrNull()
                } catch (_: Exception) {
                    null
                }
            }

            val existingLocalProfile = userProfileDao.getUserProfileSnapshot(verifiedUserId)
            val resolvedPhone = ensuredIdentity?.phoneNumber?.takeIf { it.isNotBlank() }
                ?: remoteProfile?.phoneNumber?.takeIf { it.isNotBlank() }
                ?: session.phone
                ?: existingLocalProfile?.phoneNumber
                ?: ""

            val mergedProfile = (existingLocalProfile ?: UserProfile(userId = verifiedUserId)).copy(
                userId = verifiedUserId,
                fullName = ensuredIdentity?.fullName?.takeIf { it.isNotBlank() }
                    ?: remoteProfile?.fullName?.takeIf { it.isNotBlank() }
                    ?: session.fullName?.takeIf { it.isNotBlank() }
                    ?: existingLocalProfile?.fullName?.takeIf { it.isNotBlank() }
                    ?: session.email?.substringBefore("@")
                    ?: "RimontPay User",
                phoneNumber = resolvedPhone,
                email = ensuredIdentity?.email?.takeIf { it.isNotBlank() }
                    ?: session.email
                    ?: existingLocalProfile?.email
                    ?: "",
                kycVerified = (remoteProfile?.kycTier != null && remoteProfile.kycTier != "TIER_0")
                    || (existingLocalProfile?.kycVerified == true),
                hasCompletedOnboarding = true,
                updatedAt = System.currentTimeMillis()
            )
            userProfileDao.insertUserProfile(mergedProfile)

            val resolvedRimontAccountNumber = ensuredIdentity?.rimontAccountNumber?.takeIf { it.length == 10 }
                ?: remoteProfile?.rimontAccountNumber?.takeIf { it.length == 10 }
                ?: P2pIdentifierUtils.deriveFallbackRimontAccountNumber(resolvedPhone, verifiedUserId)

            val resolvedUsernameTag = (ensuredIdentity?.usernameTag ?: remoteProfile?.usernameTag)
                ?.trim()
                ?.removePrefix("@")
                ?.takeIf { it.isNotBlank() }

            // 2. Fetch authoritative NGN balance strictly from wallet_accounts (same table/column locked by transfer_p2p_instant)
            var summaryReadSucceeded = false
            suspend fun queryDirectWalletAccounts(): WalletSummaryDto? {
                val rows = supabaseClient.postgrest["wallet_accounts"]
                    .select(
                        columns = Columns.list(
                            "id",
                            "currency",
                            "status",
                            "settled_balance",
                            "pending_balance",
                            "available_balance",
                            "updated_at"
                        )
                    ) {
                        filter {
                            eq("user_id", verifiedUserId)
                            eq("currency", "NGN")
                        }
                    }
                    .decodeList<JsonObject>()
                summaryReadSucceeded = true
                return rows.firstOrNull()?.let { obj ->
                    WalletSummaryDto(
                        accountId = (obj["id"] as? JsonPrimitive)?.content.orEmpty(),
                        currency = (obj["currency"] as? JsonPrimitive)?.content ?: "NGN",
                        status = (obj["status"] as? JsonPrimitive)?.content ?: "ACTIVE",
                        settledBalance = (obj["settled_balance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                        pendingBalance = (obj["pending_balance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                        availableBalance = (obj["available_balance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                        updatedAt = (obj["updated_at"] as? JsonPrimitive)?.content.orEmpty()
                    )
                }
            }

            var resolvedNgnWallet: WalletSummaryDto? = try {
                queryDirectWalletAccounts()
            } catch (walletQueryErr: Exception) {
                Log.w("SupabaseLedgerRepo", "Direct wallet_accounts query warning: ${walletQueryErr.message}")
                null
            }

            // Auto-provision an active NGN wallet row via ensure_my_rimont_identity if missing
            if (resolvedNgnWallet == null) {
                if (ensuredIdentity == null) {
                    ensuredIdentity = try {
                        val rpcRes = supabaseClient.postgrest.rpc("ensure_my_rimont_identity")
                        decodeListOrSingle<RimontIdentityDto>(rpcRes.data).firstOrNull()
                    } catch (_: Exception) {
                        null
                    }
                }
                resolvedNgnWallet = try {
                    queryDirectWalletAccounts()
                } catch (retryErr: Exception) {
                    Log.w("SupabaseLedgerRepo", "Direct wallet_accounts retry warning: ${retryErr.message}")
                    null
                }
            }

            // Fallback to get_my_wallet_summary RPC only if direct wallet_accounts SELECT was unavailable
            if (resolvedNgnWallet == null && !summaryReadSucceeded) {
                val summaries = try {
                    val res = supabaseClient.postgrest
                        .rpc("get_my_wallet_summary")
                        .decodeList<WalletSummaryDto>()
                    summaryReadSucceeded = true
                    res
                } catch (e: Exception) {
                    Log.w("SupabaseLedgerRepo", "Wallet summary RPC warning: ${e.message}")
                    emptyList()
                }
                resolvedNgnWallet = summaries.firstOrNull { it.currency.equals("NGN", ignoreCase = true) }
            }

            val existingLocalWallet = walletDao.getWalletSnapshot(verifiedUserId)
            val effectiveBalance = when {
                resolvedNgnWallet != null -> resolvedNgnWallet.availableBalance
                summaryReadSucceeded -> 0.0 // Authoritative wallet_accounts returned no funded NGN balance
                else -> existingLocalWallet?.takeIf { it.isAuthoritative }?.balance ?: 0.0
            }

            val authoritativeWallet = (existingLocalWallet ?: Wallet(userId = verifiedUserId)).copy(
                userId = verifiedUserId,
                balance = effectiveBalance,
                currency = "₦",
                accountNumber = resolvedRimontAccountNumber,
                bankName = "RimontPay Wallet",
                lastSyncedTimestamp = System.currentTimeMillis(),
                isAuthoritative = true,
                ledgerStatus = resolvedNgnWallet?.status ?: "ACTIVE"
            )
            walletDao.insertWallet(authoritativeWallet)

            // 3. Fetch authoritative ledger transaction history from direct ledger_entries + get_my_transactions RPC
            syncLedgerTransactionsFromCloud(verifiedUserId)

            val hasPin = remoteProfile?.hasTransactionPin ?: false
            Log.i(
                "SupabaseLedgerRepo",
                "Authoritative ledger sync complete for user $verifiedUserId (NGN available=${authoritativeWallet.balance}, acct=$resolvedRimontAccountNumber, hasPin=$hasPin)"
            )
            Result.success(
                CloudAccountSyncResult(
                    hasTransactionPin = hasPin,
                    rimontAccountNumber = resolvedRimontAccountNumber,
                    usernameTag = resolvedUsernameTag
                )
            )
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "Authoritative ledger sync failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Subscribes to Supabase Realtime PostgreSQL changes on `wallet_accounts` and `ledger_entries`
     * scoped strictly to the authenticated user's `user_id`.
     */
    fun observeWalletAndLedgerRealtime(userId: String): Flow<String> = channelFlow {
        val verifiedUserId = AccountOwnershipBoundary.validateUserId(userId, userId)
        val channelId = "rimont_wallet_ledger_$verifiedUserId"
        val realtimeChannel = supabaseClient.realtime.channel(channelId)

        val walletChanges = realtimeChannel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "wallet_accounts"
            filter("user_id", FilterOperator.EQ, verifiedUserId)
        }
        val ledgerChanges = realtimeChannel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "ledger_entries"
            filter("user_id", FilterOperator.EQ, verifiedUserId)
        }

        val walletJob = launch {
            walletChanges.collect {
                trySend("wallet_accounts")
            }
        }
        val ledgerJob = launch {
            ledgerChanges.collect {
                trySend("ledger_entries")
            }
        }

        try {
            supabaseClient.realtime.connect()
            realtimeChannel.subscribe()
            awaitClose {
                walletJob.cancel()
                ledgerJob.cancel()
            }
        } finally {
            walletJob.cancel()
            ledgerJob.cancel()
            withContext(NonCancellable) {
                try {
                    realtimeChannel.unsubscribe()
                } catch (_: Exception) {
                }
                try {
                    supabaseClient.realtime.removeChannel(realtimeChannel)
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun syncLedgerTransactionsFromCloud(verifiedUserId: String) {
        var ledgerReadSucceeded = false

        val directRows = try {
            val rows = supabaseClient.postgrest["ledger_entries"]
                .select(
                    columns = Columns.list(
                        "id",
                        "journal_id",
                        "direction",
                        "amount",
                        "balance_after",
                        "currency",
                        "narration",
                        "reference",
                        "created_at",
                        "journal_entries(operation, fee_amount, metadata, reference)"
                    )
                ) {
                    filter {
                        eq("user_id", verifiedUserId)
                        eq("currency", "NGN")
                    }
                    order("created_at", Order.DESCENDING)
                    limit(50)
                }
                .decodeList<JsonObject>()
            ledgerReadSucceeded = true
            rows
        } catch (embedErr: Exception) {
            Log.w("SupabaseLedgerRepo", "Direct ledger_entries join query warning: ${embedErr.message}")
            try {
                val rows = supabaseClient.postgrest["ledger_entries"]
                    .select(
                        columns = Columns.list(
                            "id",
                            "journal_id",
                            "direction",
                            "amount",
                            "balance_after",
                            "currency",
                            "narration",
                            "reference",
                            "created_at"
                        )
                    ) {
                        filter {
                            eq("user_id", verifiedUserId)
                            eq("currency", "NGN")
                        }
                        order("created_at", Order.DESCENDING)
                        limit(50)
                    }
                    .decodeList<JsonObject>()
                ledgerReadSucceeded = true
                rows
            } catch (directErr: Exception) {
                Log.w("SupabaseLedgerRepo", "Direct ledger_entries query warning: ${directErr.message}")
                emptyList()
            }
        }

        val rpcTxns = try {
            val rows = supabaseClient.postgrest
                .rpc(
                    function = "get_my_transactions",
                    parameters = buildJsonObject {
                        put("p_currency", "NGN")
                        put("p_limit", 50)
                        put("p_offset", 0)
                    }
                )
                .decodeList<LedgerTransactionDto>()
            ledgerReadSucceeded = true
            rows
        } catch (e: Exception) {
            Log.w("SupabaseLedgerRepo", "Transactions RPC warning: ${e.message}")
            emptyList()
        }

        val rpcByKey = rpcTxns.associateBy { "${it.journalEntryId}|${it.direction.uppercase(Locale.US)}" }
        val rpcByJournal = rpcTxns.associateBy { it.journalEntryId }
        val seenKeys = mutableSetOf<String>()
        val mappedItems = mutableListOf<TransactionItem>()

        for (obj in directRows) {
            val rowId = (obj["id"] as? JsonPrimitive)?.content.orEmpty()
            val journalId = (obj["journal_id"] as? JsonPrimitive)?.content.orEmpty()
            val direction = ((obj["direction"] as? JsonPrimitive)?.content ?: "DEBIT").uppercase(Locale.US)
            val amount = (obj["amount"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val balanceAfter = (obj["balance_after"] as? JsonPrimitive)?.doubleOrNull
            val narration = (obj["narration"] as? JsonPrimitive)?.content.orEmpty()
            val rowRef = (obj["reference"] as? JsonPrimitive)?.content.orEmpty()
            val createdAt = (obj["created_at"] as? JsonPrimitive)?.content.orEmpty()

            val journalObj = obj["journal_entries"] as? JsonObject
            val metadataObj = journalObj?.get("metadata") as? JsonObject
            val rpcMatch = rpcByKey["$journalId|$direction"] ?: rpcByJournal[journalId]

            val operation = (journalObj?.get("operation") as? JsonPrimitive)?.content
                ?.takeIf { it.isNotBlank() }
                ?: rpcMatch?.operation.orEmpty()
            val externalRef = rowRef.ifBlank {
                (journalObj?.get("reference") as? JsonPrimitive)?.content.orEmpty()
                    .ifBlank { rpcMatch?.externalReference.orEmpty() }
            }
            val isReversal = rpcMatch?.isReversal == true ||
                narration.startsWith("REFUND:", ignoreCase = true) ||
                externalRef.endsWith("-REV", ignoreCase = true)

            val item = buildLedgerTransactionItem(
                id = rowId.ifBlank { "${journalId}_${direction}" },
                userId = verifiedUserId,
                journalId = journalId,
                direction = direction,
                amount = amount,
                balanceAfter = balanceAfter,
                narration = narration.ifBlank { rpcMatch?.narration.orEmpty() },
                externalReference = externalRef.ifBlank { null },
                operation = operation,
                isReversal = isReversal,
                journalFeeAmount = (journalObj?.get("fee_amount") as? JsonPrimitive)?.doubleOrNull,
                metadata = metadataObj,
                createdAt = createdAt.ifBlank { rpcMatch?.createdAt.orEmpty() }
            )
            mappedItems.add(item)
            if (journalId.isNotBlank()) {
                seenKeys.add("$journalId|$direction")
            }
        }

        for (dto in rpcTxns) {
            val dir = dto.direction.uppercase(Locale.US)
            val key = "${dto.journalEntryId}|$dir"
            if (key in seenKeys) continue
            seenKeys.add(key)

            mappedItems.add(
                buildLedgerTransactionItem(
                    id = "${dto.journalEntryId}_${dir}",
                    userId = verifiedUserId,
                    journalId = dto.journalEntryId,
                    direction = dir,
                    amount = dto.amount,
                    balanceAfter = null,
                    narration = dto.narration,
                    externalReference = dto.externalReference,
                    operation = dto.operation,
                    isReversal = dto.isReversal,
                    journalFeeAmount = null,
                    metadata = null,
                    createdAt = dto.createdAt
                )
            )
        }

        if (ledgerReadSucceeded) {
            database.withTransaction {
                transactionDao.deleteAllTransactions(verifiedUserId)
                if (mappedItems.isNotEmpty()) {
                    transactionDao.insertTransactions(mappedItems)
                }
            }
        }
    }

    private fun buildLedgerTransactionItem(
        id: String,
        userId: String,
        journalId: String,
        direction: String,
        amount: Double,
        balanceAfter: Double?,
        narration: String,
        externalReference: String?,
        operation: String,
        isReversal: Boolean,
        journalFeeAmount: Double?,
        metadata: JsonObject?,
        createdAt: String
    ): TransactionItem {
        val parsedEpoch = try {
            Instant.parse(createdAt).toEpochMilli()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }

        val normalizedOp = operation.uppercase(Locale.US)
        val refUpper = externalReference.orEmpty().uppercase(Locale.US)
        val metaBillType = (metadata?.get("bill_type") as? JsonPrimitive)?.content.orEmpty()
        val metaStatus = (metadata?.get("status") as? JsonPrimitive)?.content.orEmpty().uppercase(Locale.US)
        val metaToken = (metadata?.get("token") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: (metadata?.get("purchased_code") as? JsonPrimitive)?.content
                ?.replace(Regex("^token\\s*:\\s*", RegexOption.IGNORE_CASE), "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }

        val isDeposit = direction == "CREDIT" && !isReversal && (
            normalizedOp == "WALLET_FUNDING" ||
                normalizedOp == "EXTERNAL_SETTLEMENT_CREDIT" ||
                refUpper.startsWith("FLW-DEP-") ||
                refUpper.startsWith("RP-FLD-") ||
                refUpper.startsWith("RP-SEED-") ||
                narration.contains("Wallet Deposit", ignoreCase = true) ||
                narration.contains("Wallet Balance Synchronization", ignoreCase = true)
            )

        val mappedType = when {
            isReversal || narration.startsWith("REFUND:", ignoreCase = true) -> "REFUND"
            isDeposit -> "FUND_WALLET"
            normalizedOp == "INTERNAL_TRANSFER" ||
                normalizedOp == "P2P_TRANSFER" ||
                normalizedOp == "BANK_TRANSFER" ||
                normalizedOp == "EXTERNAL_TRANSFER" -> "TRANSFER"
            normalizedOp == "BILL_PAYMENT" ||
                refUpper.startsWith("RP-ELC-") ||
                refUpper.startsWith("RP-CAB-") ||
                refUpper.startsWith("RP-DAT-") ||
                refUpper.startsWith("RP-ART-") -> when {
                metaBillType.equals("ELECTRICITY", ignoreCase = true) ||
                    narration.contains("electric", ignoreCase = true) ||
                    refUpper.startsWith("RP-ELC-") -> "ELECTRICITY"
                metaBillType.equals("CABLE", ignoreCase = true) ||
                    narration.contains("dstv", ignoreCase = true) ||
                    narration.contains("gotv", ignoreCase = true) ||
                    narration.contains("startimes", ignoreCase = true) ||
                    narration.contains("showmax", ignoreCase = true) ||
                    refUpper.startsWith("RP-CAB-") -> "CABLE"
                metaBillType.equals("DATA", ignoreCase = true) ||
                    narration.contains("-data", ignoreCase = true) ||
                    narration.contains("data", ignoreCase = true) ||
                    refUpper.startsWith("RP-DAT-") -> "DATA"
                else -> "AIRTIME"
            }
            direction == "CREDIT" -> "FUND_WALLET"
            else -> "TRANSFER"
        }

        val resolvedStatus = when {
            metaStatus == "FAILED_REFUNDED" || metaStatus == "FAILED" -> "FAILED"
            metaStatus == "PENDING" -> "PENDING"
            metaStatus == "SUCCESSFUL" || metaStatus == "SUCCEEDED" || metaStatus == "COMPLETED" || metaStatus == "SUCCESS" -> "SUCCESS"
            narration.startsWith("PENDING:", ignoreCase = true) -> "PENDING"
            narration.startsWith("FAILED:", ignoreCase = true) -> "FAILED"
            else -> "SUCCESS"
        }

        // Extract gross, gateway fee, and net credited from metadata or narration
        val parsedFromNarration = parseDepositBreakdownFromText(narration)
        val metaGross = (metadata?.get("gross_amount") as? JsonPrimitive)?.doubleOrNull
            ?: (metadata?.get("charged_amount") as? JsonPrimitive)?.doubleOrNull
        val metaFee = (metadata?.get("gateway_fee") as? JsonPrimitive)?.doubleOrNull
            ?: journalFeeAmount?.takeIf { isDeposit && it > 0.0 }
        val metaNet = (metadata?.get("net_credited") as? JsonPrimitive)?.doubleOrNull
            ?: (metadata?.get("settled_amount") as? JsonPrimitive)?.doubleOrNull

        val depositGross = metaGross ?: parsedFromNarration?.first ?: if (isDeposit) amount else null
        val depositFee = metaFee ?: parsedFromNarration?.second ?: if (isDeposit) 0.0 else null
        val depositNet = metaNet ?: if (isDeposit) amount else null

        val cleanTitle = when {
            isReversal -> narration.ifBlank { "Wallet Refund" }
            isDeposit && (depositFee ?: 0.0) > 0.0 -> "Wallet Deposit"
            isDeposit -> narration.ifBlank { "Wallet Deposit via Bank Transfer" }
            narration.isNotBlank() -> narration
            else -> operation.ifBlank { mappedType }
        }

        val cleanDescription = when {
            isReversal -> if (narration.startsWith("REFUND:", ignoreCase = true)) {
                narration
            } else {
                "Reversal • $narration"
            }
            isDeposit && depositGross != null && depositNet != null -> buildString {
                append("Gross: ₦${String.format(Locale.US, "%,.2f", depositGross)}")
                append(" • Gateway Fee: ₦${String.format(Locale.US, "%,.2f", depositFee ?: 0.0)}")
                append(" • Net Credited: ₦${String.format(Locale.US, "%,.2f", depositNet)}")
                if (balanceAfter != null) {
                    append(" • Bal: ₦${String.format(Locale.US, "%,.2f", balanceAfter)}")
                }
            }
            else -> buildString {
                append(narration.ifBlank { mappedType })
                if (balanceAfter != null && !narration.contains("Bal:", ignoreCase = true)) {
                    append(" • Bal: ₦${String.format(Locale.US, "%,.2f", balanceAfter)}")
                }
            }
        }

        return TransactionItem(
            id = id,
            userId = userId,
            type = mappedType,
            amount = amount,
            title = cleanTitle,
            description = cleanDescription,
            timestamp = parsedEpoch,
            status = resolvedStatus,
            reference = externalReference?.takeIf { it.isNotBlank() }
                ?: journalId.take(12).uppercase(Locale.US),
            token = metaToken
        )
    }

    private fun parseDepositBreakdownFromText(text: String): Pair<Double, Double>? {
        val regex = Regex("""Gross\s*₦([\d,]+(?:\.\d{1,2})?)\s*[•|]\s*(?:Gateway\s*)?Fee\s*₦([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
        val match = regex.find(text) ?: return null
        val gross = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val fee = match.groupValues[2].replace(",", "").toDoubleOrNull() ?: return null
        return Pair(gross, fee)
    }

    suspend fun lookupTransferRecipient(recipientPhone: String): Result<TransferRecipientDto?> =
        withContext(Dispatchers.IO) {
            val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(recipientPhone)
                ?: recipientPhone.trim()
            if (normalizedPhone.isBlank()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Please enter a valid recipient phone number.")
                )
            }

            try {
                val response = supabaseClient.postgrest
                    .rpc(
                        function = "lookup_transfer_recipient",
                        parameters = buildJsonObject {
                            put("p_recipient_phone", normalizedPhone)
                        }
                    )
                val matches = decodeListOrSingle<TransferRecipientDto>(response.data)
                Result.success(matches.firstOrNull())
            } catch (e: Exception) {
                val rawMessage = e.message.orEmpty()
                if (rawMessage.contains("RECIPIENT_NOT_FOUND", ignoreCase = true)) {
                    Result.success(null)
                } else {
                    Log.e("SupabaseLedgerRepo", "Recipient lookup failed: $rawMessage", e)
                    Result.failure(IllegalStateException(mapTransferErrorMessage(e), e))
                }
            }
        }

    suspend fun sendNgnP2pTransfer(
        recipientPhone: String,
        amount: Double,
        idempotencyKey: String,
        narration: String?
    ): Result<P2pTransferResultDto> = withContext(Dispatchers.IO) {
        val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(recipientPhone)
            ?: recipientPhone.trim()
        if (normalizedPhone.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid recipient phone number.")
            )
        }
        if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid transfer amount greater than ₦0.00.")
            )
        }
        if (idempotencyKey.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Missing idempotency key for transfer submission.")
            )
        }

        try {
            val response = supabaseClient.postgrest
                .rpc(
                    function = "send_ngn_p2p_transfer",
                    parameters = buildJsonObject {
                        put("p_recipient_phone", normalizedPhone)
                        put("p_amount", amount)
                        put("p_idempotency_key", idempotencyKey)
                        put("p_narration", narration?.trim()?.takeIf { it.isNotBlank() })
                    }
                )

            val parsedRows = try {
                decodeListOrSingle<P2pTransferResultDto>(response.data)
            } catch (parseError: Exception) {
                Log.e(
                    "SupabaseLedgerRepo",
                    "Failed to decode send_ngn_p2p_transfer response: ${parseError.message}, body=${response.data}",
                    parseError
                )
                return@withContext Result.failure(
                    IllegalStateException(
                        "Invalid P2P transfer response format: ${parseError.message}",
                        parseError
                    )
                )
            }

            val result = parsedRows.firstOrNull()
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        "Empty response returned by send_ngn_p2p_transfer (body=${response.data.take(200)})."
                    )
                )

            Result.success(result)
        } catch (e: Exception) {
            val mappedMessage = mapTransferErrorMessage(e)
            Log.e("SupabaseLedgerRepo", "P2P transfer failed: $mappedMessage", e)
            Result.failure(IllegalStateException(mappedMessage, e))
        }
    }

    suspend fun lookupP2pRecipient(identifier: String): Result<P2pRecipientDto?> =
        withContext(Dispatchers.IO) {
            val cleanIdentifier = P2pIdentifierUtils.normalizeIdentifierForLookup(identifier)
            if (cleanIdentifier.isBlank()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Enter a RimontPay account number, phone number, email, or @username.")
                )
            }

            try {
                val response = supabaseClient.postgrest
                    .rpc(
                        function = "lookup_p2p_recipient",
                        parameters = buildJsonObject {
                            put("p_identifier", cleanIdentifier)
                        }
                    )
                val matches = decodeListOrSingle<P2pRecipientDto>(response.data)
                val matched = matches.firstOrNull()
                return@withContext Result.success(
                    matched?.copy(
                        rimontAccountNumber = matched.rimontAccountNumber.ifBlank {
                            P2pIdentifierUtils.deriveFallbackRimontAccountNumber(matched.phoneE164, matched.recipientUserId)
                        }
                    )
                )
            } catch (e: Exception) {
                val raw = e.message.orEmpty()
                if (raw.contains("RECIPIENT_NOT_FOUND", ignoreCase = true)) {
                    return@withContext Result.success(null)
                }
                // Backwards compatibility if remote DB has not pushed Sprint 3 migration yet and input is a phone number
                val isMissingRpc = raw.contains("PGRST202", ignoreCase = true) ||
                    raw.contains("Could not find the function", ignoreCase = true)
                val fallbackPhone = SupabaseAuthRepository.normalizePhoneE164(cleanIdentifier)
                if (isMissingRpc && fallbackPhone != null) {
                    return@withContext lookupTransferRecipient(fallbackPhone).map { legacy ->
                        legacy?.let {
                            val name = it.fullName?.takeIf { n -> n.isNotBlank() } ?: it.phoneE164
                            P2pRecipientDto(
                                recipientUserId = it.recipientUserId,
                                fullName = name,
                                rimontAccountNumber = P2pIdentifierUtils.deriveFallbackRimontAccountNumber(
                                    it.phoneE164,
                                    it.recipientUserId
                                ),
                                usernameTag = null,
                                phoneE164 = it.phoneE164,
                                emailMasked = null,
                                avatarInitials = P2pIdentifierUtils.computeAvatarInitials(name)
                            )
                        }
                    }
                }
                Log.e("SupabaseLedgerRepo", "lookupP2pRecipient failed: $raw", e)
                return@withContext Result.failure(IllegalStateException(mapTransferErrorMessage(e), e))
            }
        }

    suspend fun transferP2pInstant(
        recipientIdentifier: String,
        amount: Double,
        narration: String?,
        idempotencyKey: String,
        pinOrBiometricVerified: Boolean,
        fallbackRecipientPhone: String? = null
    ): Result<P2pInstantTransferResultDto> = withContext(Dispatchers.IO) {
        val cleanIdentifier = P2pIdentifierUtils.normalizeIdentifierForLookup(recipientIdentifier)
        if (cleanIdentifier.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please select or enter a valid RimontPay recipient.")
            )
        }
        if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid transfer amount greater than ₦0.00.")
            )
        }
        if (idempotencyKey.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Missing idempotency key for transfer submission.")
            )
        }
        if (!pinOrBiometricVerified) {
            return@withContext Result.failure(
                IllegalStateException("Transfer must be authorized via Fingerprint or 4-digit PIN.")
            )
        }

        try {
            val response = supabaseClient.postgrest
                .rpc(
                    function = "transfer_p2p_instant",
                    parameters = buildJsonObject {
                        put("recipient_identifier", cleanIdentifier)
                        put("amount", amount)
                        put("narration", narration?.trim()?.takeIf { it.isNotBlank() })
                        put("idempotency_key", idempotencyKey)
                        put("pin_or_biometric_verified", true)
                    }
                )
            val parsedRows = decodeListOrSingle<P2pInstantTransferResultDto>(response.data)
            val result = parsedRows.firstOrNull()
                ?: return@withContext Result.failure(
                    IllegalStateException("Empty response returned by transfer_p2p_instant.")
                )
            return@withContext Result.success(
                result.copy(
                    reference = result.reference.ifBlank {
                        "RP-P2P-${result.journalId.take(8).uppercase()}"
                    }
                )
            )
        } catch (e: Exception) {
            val raw = e.message.orEmpty()
            val isMissingRpc = raw.contains("PGRST202", ignoreCase = true) ||
                raw.contains("Could not find the function", ignoreCase = true)
            val fallbackPhone = fallbackRecipientPhone?.let { SupabaseAuthRepository.normalizePhoneE164(it) }
                ?: SupabaseAuthRepository.normalizePhoneE164(cleanIdentifier)
            if (isMissingRpc && fallbackPhone != null) {
                return@withContext sendNgnP2pTransfer(
                    recipientPhone = fallbackPhone,
                    amount = amount,
                    idempotencyKey = idempotencyKey,
                    narration = narration
                ).map { legacy ->
                    P2pInstantTransferResultDto(
                        journalId = legacy.journalId,
                        reference = "RP-P2P-${legacy.journalId.take(8).uppercase()}",
                        recipientUserId = legacy.recipientUserId,
                        recipientName = legacy.recipientName,
                        recipientAccountNumber = P2pIdentifierUtils.deriveFallbackRimontAccountNumber(
                            fallbackPhone,
                            legacy.recipientUserId
                        ),
                        recipientPhone = fallbackPhone,
                        amountTransferred = legacy.amountTransferred,
                        feeCharged = legacy.feeCharged,
                        newAvailableBalance = legacy.newAvailableBalance
                    )
                }
            }
            val mappedMessage = mapTransferErrorMessage(e)
            Log.e("SupabaseLedgerRepo", "transferP2pInstant failed: $mappedMessage", e)
            return@withContext Result.failure(IllegalStateException(mappedMessage, e))
        }
    }

    suspend fun setUsernameTag(tag: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanTag = P2pIdentifierUtils.normalizeUsernameTag(tag)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Username must be 3–24 characters using letters, numbers, or underscores.")
            )
        try {
            supabaseClient.postgrest.rpc(
                function = "set_username_tag",
                parameters = buildJsonObject {
                    put("p_tag", cleanTag)
                }
            )
            Result.success(cleanTag)
        } catch (e: Exception) {
            val mapped = mapTransferErrorMessage(e)
            Result.failure(IllegalStateException(mapped, e))
        }
    }

    private inline fun <reified T> decodeListOrSingle(rawBody: String): List<T> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) return emptyList()
        return when (val element = ledgerJson.parseToJsonElement(trimmed)) {
            is JsonArray -> ledgerJson.decodeFromJsonElement<List<T>>(element)
            is JsonObject -> listOf(ledgerJson.decodeFromJsonElement<T>(element))
            else -> throw IllegalStateException("Unexpected JSON payload returned by RPC: ${trimmed.take(200)}")
        }
    }

    private fun mapTransferErrorMessage(error: Throwable): String {
        val restException = error as? RestException
        val pgException = error as? PostgrestRestException
        val statusPrefix = restException?.statusCode?.let { "HTTP $it" }
        val codeTag = pgException?.code?.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
        val detailParts = listOfNotNull(
            pgException?.error?.takeIf { it.isNotBlank() },
            error.message?.takeIf { it.isNotBlank() },
            pgException?.details?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) },
            pgException?.hint?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) },
            restException?.description?.takeIf { it.isNotBlank() && it != error.message }
        ).distinct()
        val combinedRaw = detailParts.joinToString(" | ")

        return when {
            combinedRaw.contains("RECIPIENT_NOT_FOUND", ignoreCase = true) ->
                "Recipient not found. Check the account number, phone, email, or @username."
            combinedRaw.contains("SELF_TRANSFER_NOT_ALLOWED", ignoreCase = true) ||
                combinedRaw.contains("SELF_TRANSFER_PROHIBITED", ignoreCase = true) ->
                "You cannot transfer money to your own RimontPay wallet."
            combinedRaw.contains("USERNAME_TAKEN", ignoreCase = true) ->
                "That @username tag is already taken. Try another one."
            combinedRaw.contains("INVALID_USERNAME_TAG", ignoreCase = true) ->
                "Username must be 3–24 characters using letters, numbers, or underscores."
            combinedRaw.contains("AUTHORIZATION_REQUIRED", ignoreCase = true) ->
                "Transfer must be authorized via Fingerprint or 4-digit PIN."
            combinedRaw.contains("INSUFFICIENT_FUNDS", ignoreCase = true) -> {
                val serverDetail = detailParts.firstOrNull { it.contains("INSUFFICIENT_FUNDS", ignoreCase = true) }
                    ?.replace(Regex("^.*INSUFFICIENT_FUNDS:\\s*", RegexOption.IGNORE_CASE), "")
                    ?.trim()
                if (!serverDetail.isNullOrBlank() &&
                    !serverDetail.equals("INSUFFICIENT_FUNDS", ignoreCase = true)
                ) {
                    serverDetail
                } else {
                    "Insufficient wallet balance for this transfer."
                }
            }
            combinedRaw.contains("INVALID_AMOUNT", ignoreCase = true) -> {
                val serverDetail = detailParts.firstOrNull { it.contains("INVALID_AMOUNT", ignoreCase = true) }
                    ?.replace(Regex("^.*INVALID_AMOUNT:\\s*", RegexOption.IGNORE_CASE), "")
                    ?.trim()
                serverDetail?.takeIf { it.isNotBlank() }
                    ?: "Please enter a valid transfer amount greater than ₦0.00."
            }
            restException != null -> {
                val summary = detailParts.firstOrNull() ?: "PostgREST error"
                val extra = detailParts.drop(1).takeIf { it.isNotEmpty() }?.joinToString(" — ")
                buildString {
                    append(statusPrefix ?: "PostgREST error")
                    append(codeTag)
                    append(": ")
                    append(summary)
                    if (!extra.isNullOrBlank()) {
                        append(" (")
                        append(extra)
                        append(")")
                    }
                }
            }
            combinedRaw.isNotBlank() -> combinedRaw
            else -> error::class.java.simpleName
        }
    }

    suspend fun createFlutterwaveCheckout(
        accessToken: String,
        amountNgn: Double
    ): Result<FlutterwaveCheckoutSession> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )
        }
        if (amountNgn <= 0.0 || amountNgn.isNaN() || amountNgn.isInfinite()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid funding amount greater than ₦0.00.")
            )
        }

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("amount", amountNgn)
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/create-flutterwave-checkout")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code}: $detail")
                    )
                }

                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from Flutterwave checkout endpoint.")
                    )
                }

                val session = ledgerJson.decodeFromString<FlutterwaveCheckoutSession>(rawBody)
                val hasAccountOrUrl = session.accountNumber.isNotBlank() || session.checkoutUrl.isNotBlank()
                if (!session.status.equals("success", ignoreCase = true) || !hasAccountOrUrl) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank {
                        "Missing account_number or checkout_url in server response."
                    }
                    return@withContext Result.failure(IllegalStateException(detail))
                }

                Result.success(session)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "createFlutterwaveCheckout failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun createVirtualAccount(
        accessToken: String,
        amountNgn: Double? = null,
        bvn: String? = null,
        nin: String? = null
    ): Result<VirtualAccountResponse> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )
        }

        val cleanBvn = bvn?.trim()?.takeIf { it.isNotBlank() }
        val cleanNin = nin?.trim()?.takeIf { it.isNotBlank() }

        if (amountNgn != null && (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 100.0)) {
            return@withContext Result.failure(
                IllegalArgumentException("Deposit amount must be at least ₦100.00.")
            )
        }
        if (cleanBvn != null && (cleanBvn.length != 11 || !cleanBvn.all { it.isDigit() })) {
            return@withContext Result.failure(
                IllegalArgumentException("BVN must be an 11-digit numeric value.")
            )
        }
        if (cleanNin != null && (cleanNin.length != 11 || !cleanNin.all { it.isDigit() })) {
            return@withContext Result.failure(
                IllegalArgumentException("NIN must be an 11-digit numeric value.")
            )
        }
        if (amountNgn == null && cleanBvn == null && cleanNin == null) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a deposit amount or provide an 11-digit BVN/NIN.")
            )
        }

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            if (amountNgn != null) put("amount", amountNgn)
            if (cleanBvn != null) put("bvn", cleanBvn)
            if (cleanNin != null) put("nin", cleanNin)
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/create-virtual-account")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code}: $detail")
                    )
                }

                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from virtual account endpoint.")
                    )
                }

                val account = ledgerJson.decodeFromString<VirtualAccountResponse>(rawBody)
                if (!account.status.equals("success", ignoreCase = true) ||
                    account.accountNumber.isBlank()
                ) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank {
                        "Missing virtual account details in server response."
                    }
                    return@withContext Result.failure(IllegalStateException(detail))
                }

                Result.success(account)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "createVirtualAccount failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun updateLocalWalletBalance(userId: String, newBalance: Double) = withContext(Dispatchers.IO) {
        val verifiedUserId = AccountOwnershipBoundary.validateUserId(userId, userId)
        walletDao.updateBalance(newBalance, verifiedUserId)
    }

    suspend fun withdrawToBank(
        amountNgn: Double,
        bankCode: String,
        bankName: String,
        accountNumber: String,
        accountName: String,
        narration: String? = null,
        idempotencyKey: String? = null,
        pinOrBiometricVerified: Boolean = true
    ): Result<BankWithdrawalResponse> = withContext(Dispatchers.IO) {
        val cleanBankCode = bankCode.trim()
        val cleanBankName = bankName.trim()
        val cleanAccountNumber = accountNumber.trim()
        val cleanAccountName = accountName.trim()
        val cleanNarration = narration?.trim()?.takeIf { it.isNotBlank() }
        val cleanIdempotencyKey = idempotencyKey?.trim()?.takeIf { it.isNotBlank() }
            ?: "bank-${java.util.UUID.randomUUID()}"

        if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 100.0) {
            return@withContext Result.failure(
                IllegalArgumentException("Minimum bank transfer amount is ₦100.00.")
            )
        }
        if (cleanBankCode.isBlank() || cleanBankName.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please select a valid Nigerian bank.")
            )
        }
        if (cleanAccountNumber.length != 10 || !cleanAccountNumber.all { it.isDigit() }) {
            return@withContext Result.failure(
                IllegalArgumentException("Account number must be a valid 10-digit NUBAN.")
            )
        }
        if (cleanAccountName.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter the recipient account name.")
            )
        }
        if (!pinOrBiometricVerified) {
            return@withContext Result.failure(
                IllegalStateException("Transfer must be authorized via Fingerprint or 4-digit PIN.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("amount", amountNgn)
            put("bank_code", cleanBankCode)
            put("bank_name", cleanBankName)
            put("account_number", cleanAccountNumber)
            put("account_name", cleanAccountName)
            put("idempotency_key", cleanIdempotencyKey)
            put("pin_or_biometric_verified", true)
            if (cleanNarration != null) put("narration", cleanNarration)
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/transfer-to-bank")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody)
                    val exactMessage = if (detail.isNotBlank()) {
                        detail
                    } else {
                        "HTTP ${response.code}: ${response.message}"
                    }
                    return@withContext Result.failure(IllegalStateException(exactMessage))
                }

                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from transfer-to-bank endpoint.")
                    )
                }

                val parsed = parseBankWithdrawalResponse(rawBody)
                if (parsed.status.equals("error", ignoreCase = true) ||
                    parsed.status.equals("failed", ignoreCase = true)
                ) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank {
                        "Bank transfer failed."
                    }
                    return@withContext Result.failure(IllegalStateException(detail))
                }

                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "transfer-to-bank failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    private fun parseBankWithdrawalResponse(rawBody: String): BankWithdrawalResponse {
        return try {
            ledgerJson.decodeFromString<BankWithdrawalResponse>(rawBody)
        } catch (_: Exception) {
            val obj = ledgerJson.parseToJsonElement(rawBody).jsonObject
            fun str(key: String): String? =
                (obj[key] as? JsonPrimitive)?.content?.takeIf { it != "null" }
            BankWithdrawalResponse(
                status = str("status").orEmpty(),
                journalId = str("journal_id"),
                reference = str("reference").orEmpty(),
                flwTransferId = str("flw_transfer_id"),
                flwStatus = str("flw_status").orEmpty(),
                amountTransferred = (obj["amount_transferred"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                feeCharged = (obj["fee_charged"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                totalDebited = (obj["total_debited"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                newSettledBalance = (obj["new_settled_balance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                newAvailableBalance = (obj["new_available_balance"] as? JsonPrimitive)?.doubleOrNull
            )
        }
    }

    suspend fun fetchNigerianBanks(): Result<List<NigerianBankOption>> = withContext(Dispatchers.IO) {
        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val candidateEndpoints = listOf(
            "$supabaseUrl/functions/v1/get-banks?country=NG",
            "$supabaseUrl/functions/v1/get-nigerian-banks?country=NG",
            "$supabaseUrl/functions/v1/banks?country=NG"
        )

        var lastError: Throwable? = null
        for (endpoint in candidateEndpoints) {
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("Accept", "application/json")
                .get()
                .build()

            try {
                edgeFunctionClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty().trim()
                    if (response.code == 404) {
                        lastError = IllegalStateException("HTTP 404: $endpoint not found")
                        return@use
                    }
                    if (!response.isSuccessful) {
                        val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                        return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: $detail"))
                    }
                    if (rawBody.isBlank()) {
                        return@withContext Result.failure(
                            IllegalStateException("Empty response from Nigerian banks endpoint.")
                        )
                    }

                    val parsedBanks = parseNigerianBanksResponse(rawBody)
                    if (parsedBanks.isNotEmpty()) {
                        return@withContext Result.success(parsedBanks)
                    }
                }
            } catch (e: Exception) {
                Log.w("SupabaseLedgerRepo", "fetchNigerianBanks failed at $endpoint: ${e.message}")
                lastError = e
            }
        }

        Result.failure(
            lastError ?: IllegalStateException("Unable to fetch Nigerian banks directory.")
        )
    }

    private fun parseNigerianBanksResponse(rawBody: String): List<NigerianBankOption> {
        val element = ledgerJson.parseToJsonElement(rawBody)
        val arrayElement: JsonArray? = when (element) {
            is JsonArray -> element
            is JsonObject -> {
                (element["banks"] as? JsonArray)
                    ?: (element["data"] as? JsonArray)
            }
            else -> null
        }
        if (arrayElement == null) return emptyList()

        return arrayElement.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val code = (obj["code"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val id = (obj["id"] as? JsonPrimitive)?.content?.toLongOrNull()
            if (code.isNotBlank() && name.isNotBlank()) {
                NigerianBankOption(code = code, name = name, id = id)
            } else {
                null
            }
        }
            .distinctBy { it.code.trim() }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun resolveBankAccount(
        bankCode: String,
        accountNumber: String
    ): Result<BankAccountResolveResponse> = withContext(Dispatchers.IO) {
        val cleanBankCode = bankCode.trim()
        val cleanAccountNumber = accountNumber.trim()

        if (cleanBankCode.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please select a destination bank.")
            )
        }
        if (cleanAccountNumber.length != 10 || !cleanAccountNumber.all { it.isDigit() }) {
            return@withContext Result.failure(
                IllegalArgumentException("Account number must be a valid 10-digit NUBAN.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("bank_code", cleanBankCode)
            put("account_bank", cleanBankCode)
            put("account_number", cleanAccountNumber)
        }.toString()

        val candidateEndpoints = listOf(
            "$supabaseUrl/functions/v1/resolve-bank-account",
            "$supabaseUrl/functions/v1/bank-account-resolve",
            "$supabaseUrl/functions/v1/account-resolve"
        )

        var lastError: Throwable? = null
        for (endpoint in candidateEndpoints) {
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            try {
                edgeFunctionClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty().trim()
                    if (response.code == 404) {
                        lastError = IllegalStateException("HTTP 404: $endpoint not found")
                        return@use
                    }
                    if (!response.isSuccessful) {
                        val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                        return@withContext Result.failure(IllegalStateException(detail))
                    }
                    if (rawBody.isBlank()) {
                        return@withContext Result.failure(
                            IllegalStateException("Empty response from account lookup service.")
                        )
                    }

                    val resolved = parseBankResolveResponse(rawBody, cleanBankCode, cleanAccountNumber)
                    if (resolved.status.equals("error", ignoreCase = true) ||
                        resolved.status.equals("failed", ignoreCase = true) ||
                        resolved.accountName.isBlank()
                    ) {
                        val detail = extractEdgeFunctionError(rawBody).ifBlank {
                            "Could not verify account name. Please check the account number and bank."
                        }
                        return@withContext Result.failure(IllegalStateException(detail))
                    }

                    return@withContext Result.success(resolved)
                }
            } catch (e: Exception) {
                Log.w("SupabaseLedgerRepo", "resolveBankAccount failed at $endpoint: ${e.message}")
                lastError = e
            }
        }

        Result.failure(
            lastError ?: IllegalStateException("Unable to verify account name right now.")
        )
    }

    private fun parseBankResolveResponse(
        rawBody: String,
        fallbackBankCode: String,
        fallbackAccountNumber: String
    ): BankAccountResolveResponse {
        val root = ledgerJson.parseToJsonElement(rawBody).jsonObject
        val dataObj = root["data"] as? JsonObject

        fun pickString(vararg keys: String): String {
            for (obj in listOfNotNull(dataObj, root)) {
                for (key in keys) {
                    val value = (obj[key] as? JsonPrimitive)?.content?.trim()
                    if (!value.isNullOrBlank() && !value.equals("null", ignoreCase = true)) {
                        return value
                    }
                }
            }
            return ""
        }

        val status = (root["status"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val accountName = pickString("account_name", "accountName", "account_holder_name", "name")
        val accountNumber = pickString("account_number", "accountNumber").ifBlank { fallbackAccountNumber }
        val bankCode = pickString("bank_code", "bankCode", "account_bank").ifBlank { fallbackBankCode }

        return BankAccountResolveResponse(
            status = status,
            accountNumber = accountNumber,
            accountName = accountName,
            bankCode = bankCode
        )
    }

    suspend fun purchaseAirtime(
        network: String,
        phone: String,
        amountNgn: Double
    ): Result<AirtimePurchaseResponse> = withContext(Dispatchers.IO) {
        val cleanNetwork = network.trim()
        val cleanPhone = phone.trim()
        val phoneDigits = cleanPhone.filter { it.isDigit() }

        if (cleanNetwork.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please select a mobile network.")
            )
        }
        if (phoneDigits.length !in 10..15) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid Nigerian phone number (e.g. 08011111111).")
            )
        }
        if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 50.0 || amountNgn > 50000.0) {
            return@withContext Result.failure(
                IllegalArgumentException("Airtime amount must be between ₦50.00 and ₦50,000.00.")
            )
        }

        val accessToken = try {
            supabaseClient.auth.currentAccessTokenOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: supabaseClient.auth.currentSessionOrNull()?.accessToken
        } catch (_: Exception) {
            null
        }
        if (accessToken.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )
        }

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("network", cleanNetwork)
            put("phone", cleanPhone)
            put("amount", amountNgn)
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/purchase-airtime")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code}: $detail")
                    )
                }

                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from airtime purchase endpoint.")
                    )
                }

                val parsed = parseAirtimePurchaseResponse(rawBody)
                if (parsed.status.equals("error", ignoreCase = true) ||
                    parsed.status.equals("failed", ignoreCase = true)
                ) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { "Airtime purchase failed." }
                    return@withContext Result.failure(IllegalStateException(detail))
                }

                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "purchaseAirtime failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    private fun parseAirtimePurchaseResponse(rawBody: String): AirtimePurchaseResponse {
        return try {
            ledgerJson.decodeFromString<AirtimePurchaseResponse>(rawBody)
        } catch (_: Exception) {
            val obj = ledgerJson.parseToJsonElement(rawBody).jsonObject
            fun str(key: String): String? =
                (obj[key] as? JsonPrimitive)?.content?.takeIf { it != "null" }
            AirtimePurchaseResponse(
                status = str("status").orEmpty(),
                journalId = str("journal_id"),
                requestId = str("request_id").orEmpty(),
                vtpassStatus = str("vtpass_status").orEmpty(),
                commission = (obj["commission"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                newSettledBalance = (obj["new_settled_balance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            )
        }
    }

    private fun resolveSessionAccessToken(): String? {
        return try {
            supabaseClient.auth.currentAccessTokenOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: supabaseClient.auth.currentSessionOrNull()?.accessToken
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchDataPlans(network: String): Result<List<DataPlanVariation>> = withContext(Dispatchers.IO) {
        val cleanNetwork = network.trim()
        if (cleanNetwork.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please select a mobile network."))
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val encodedNetwork = URLEncoder.encode(cleanNetwork, "UTF-8")
        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/get-data-plans?network=$encodedNetwork")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Accept", "application/json")
            .get()
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: $detail"))
                }
                if (rawBody.isBlank()) {
                    return@withContext Result.success(emptyList())
                }

                val plans = when (val element = ledgerJson.parseToJsonElement(rawBody)) {
                    is JsonArray -> ledgerJson.decodeFromJsonElement<List<DataPlanVariation>>(element)
                    is JsonObject -> ledgerJson.decodeFromJsonElement<DataPlansResponse>(element).plans
                    else -> emptyList()
                }
                Result.success(plans)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "fetchDataPlans failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun createVtuCheckout(
        productType: String,
        network: String,
        recipientPhone: String,
        amountNgn: Double,
        variationCode: String? = null,
        planName: String? = null
    ): Result<VtuCheckoutResponse> = withContext(Dispatchers.IO) {
        val cleanProductType = productType.trim().uppercase()
        val cleanNetwork = network.trim()
        val cleanPhone = recipientPhone.trim()
        val phoneDigits = cleanPhone.filter { it.isDigit() }

        if (cleanProductType.isBlank() || cleanNetwork.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Please select a product type and mobile network.")
            )
        }
        if (phoneDigits.length !in 10..15) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid Nigerian phone number (e.g. 08011111111).")
            )
        }
        if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn <= 0.0) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid payment amount.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("product_type", cleanProductType)
            put("network", cleanNetwork)
            put("recipient_phone", cleanPhone)
            put("amount", amountNgn)
            if (!variationCode.isNullOrBlank()) put("variation_code", variationCode.trim())
            if (!planName.isNullOrBlank()) put("plan_name", planName.trim())
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/create-vtu-checkout")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: $detail"))
                }
                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from VTU checkout endpoint.")
                    )
                }

                val checkout = ledgerJson.decodeFromString<VtuCheckoutResponse>(rawBody)
                if (checkout.accountNumber.isBlank() || checkout.flwReference.isBlank()) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank {
                        "Missing virtual account details in checkout response."
                    }
                    return@withContext Result.failure(IllegalStateException(detail))
                }
                Result.success(checkout)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "createVtuCheckout failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun fetchUserVtuOrders(): Result<List<VtuOrderRecord>> = withContext(Dispatchers.IO) {
        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        val supabaseAnonKey = RimontSupabaseClient.getSupabaseAnonKey()
        if (supabaseUrl.isBlank() || supabaseAnonKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val request = Request.Builder()
            .url("$supabaseUrl/rest/v1/vtu_orders?select=*&order=created_at.desc&limit=20")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("apikey", supabaseAnonKey)
            .addHeader("Accept", "application/json")
            .get()
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: $detail"))
                }
                if (rawBody.isBlank()) {
                    return@withContext Result.success(emptyList())
                }
                val orders = ledgerJson.decodeFromString<List<VtuOrderRecord>>(rawBody)
                Result.success(orders)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "fetchUserVtuOrders failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun simulateVtuWebhookPayment(
        flwReference: String,
        amountNgn: Double
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanRef = flwReference.trim()
        if (cleanRef.isBlank() || amountNgn <= 0.0) {
            return@withContext Result.failure(
                IllegalArgumentException("Valid reference and amount are required to simulate payment.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("type", "charge.completed")
            put(
                "data",
                buildJsonObject {
                    put("status", "succeeded")
                    put("reference", cleanRef)
                    put("amount", amountNgn)
                    put("currency", "NGN")
                }
            )
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/flutterwave-webhook")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: $detail"))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "simulateVtuWebhookPayment failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun fetchVtpassVariations(
        billType: String,
        serviceId: String
    ): Result<VtpassVariationsResponse> = withContext(Dispatchers.IO) {
        val cleanService = serviceId.trim()
        if (cleanService.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Service ID is required."))
        }

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val accessToken = resolveSessionAccessToken()
        val anonKey = RimontSupabaseClient.getSupabaseAnonKey()
        val authBearer = accessToken ?: anonKey
        if (authBearer.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Missing authentication token. Please sign in again.")
            )
        }

        val payload = buildJsonObject {
            put("action", "variations")
            put("bill_type", billType.trim().uppercase())
            put("serviceID", cleanService)
        }.toString()

        val requestBuilder = Request.Builder()
            .url("$supabaseUrl/functions/v1/vtpass-bills")
            .addHeader("Authorization", "Bearer $authBearer")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (anonKey.isNotBlank()) {
            requestBuilder.addHeader("apikey", anonKey)
        }

        try {
            edgeFunctionClient.newCall(requestBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException(detail))
                }
                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from VTpass variations service.")
                    )
                }
                val parsed = ledgerJson.decodeFromString<VtpassVariationsResponse>(rawBody)
                if (parsed.status.equals("error", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException(extractEdgeFunctionError(rawBody).ifBlank { "Unable to fetch plans." })
                    )
                }
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "fetchVtpassVariations failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun verifyVtpassBiller(
        billType: String,
        serviceId: String,
        billersCode: String,
        type: String? = null
    ): Result<VtpassVerifyResult> = withContext(Dispatchers.IO) {
        val cleanService = serviceId.trim()
        val cleanCode = billersCode.trim()
        if (cleanService.isBlank() || cleanCode.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Provider and meter/smartcard number are required.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("action", "verify")
            put("bill_type", billType.trim().uppercase())
            put("serviceID", cleanService)
            put("billersCode", cleanCode)
            if (!type.isNullOrBlank()) put("type", type.trim().lowercase())
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/vtpass-bills")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException(detail))
                }
                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from VTpass customer lookup.")
                    )
                }
                val parsed = ledgerJson.decodeFromString<VtpassVerifyResult>(rawBody)
                if (parsed.status.equals("error", ignoreCase = true) || parsed.customerName.isBlank()) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank {
                        "Unable to verify meter or smartcard details."
                    }
                    return@withContext Result.failure(IllegalStateException(detail))
                }
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "verifyVtpassBiller failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun payVtpassBill(
        billType: String,
        serviceId: String,
        amountNgn: Double,
        phone: String,
        billersCode: String,
        variationCode: String? = null,
        planName: String? = null,
        customerName: String? = null,
        meterType: String? = null,
        subscriptionType: String? = null,
        idempotencyKey: String,
        pinOrBiometricVerified: Boolean = true
    ): Result<VtpassPayResponse> = withContext(Dispatchers.IO) {
        val cleanType = billType.trim().uppercase()
        val cleanService = serviceId.trim()
        val cleanPhone = phone.trim()
        val cleanBillersCode = billersCode.trim()

        if (cleanService.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please select a biller service."))
        }
        if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a valid payment amount."))
        }
        if (!pinOrBiometricVerified) {
            return@withContext Result.failure(
                IllegalStateException("Payment must be authorized via Transaction PIN or Biometrics.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )

        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("action", "pay")
            put("bill_type", cleanType)
            put("serviceID", cleanService)
            put("amount", amountNgn)
            put("phone", cleanPhone)
            put("billersCode", cleanBillersCode)
            if (!variationCode.isNullOrBlank()) put("variation_code", variationCode.trim())
            if (!planName.isNullOrBlank()) put("plan_name", planName.trim())
            if (!customerName.isNullOrBlank()) put("customer_name", customerName.trim())
            if (!meterType.isNullOrBlank()) put("type", meterType.trim().lowercase())
            if (!subscriptionType.isNullOrBlank()) put("subscription_type", subscriptionType.trim().lowercase())
            put("idempotency_key", idempotencyKey)
            put("pin_or_biometric_verified", true)
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/vtpass-bills")
            .addHeader("Authorization", "Bearer $accessToken")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/json")
            .addHeader("X-Idempotency-Key", idempotencyKey)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            edgeFunctionClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                    return@withContext Result.failure(IllegalStateException(detail))
                }
                if (rawBody.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from bill payment service.")
                    )
                }
                val parsed = ledgerJson.decodeFromString<VtpassPayResponse>(rawBody)
                if (parsed.status.equals("error", ignoreCase = true) ||
                    parsed.status.equals("failed", ignoreCase = true)
                ) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { "Bill payment failed." }
                    return@withContext Result.failure(IllegalStateException(detail))
                }
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "payVtpassBill failed: ${e.message}", e)
            Result.failure(
                IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
            )
        }
    }

    suspend fun fetchHasTransactionPin(userId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanId = userId.trim()
        if (cleanId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Missing user ID."))
        }
        return@withContext try {
            val row = supabaseClient.postgrest["profiles"]
                .select(columns = Columns.list("user_id", "has_transaction_pin")) {
                    filter {
                        eq("user_id", cleanId)
                    }
                }
                .decodeList<SupabaseProfileDto>()
                .firstOrNull()
            Result.success(row?.hasTransactionPin == true)
        } catch (e: Exception) {
            Log.w("SupabaseLedgerRepo", "fetchHasTransactionPin warning: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun setTransactionPin(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPin = pin.trim()
        when (val validation = TransactionPinValidator.validateNewPin(cleanPin)) {
            is TransactionPinValidator.ValidationResult.Invalid -> {
                return@withContext Result.failure(IllegalArgumentException(validation.message))
            }
            is TransactionPinValidator.ValidationResult.Valid -> Unit
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )
        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("action", "set")
            put("pin", cleanPin)
        }.toString()

        val edgeResult = callTransactionPinEdgeFunction(supabaseUrl, accessToken, payload)
        if (edgeResult != null) {
            return@withContext edgeResult.map { Unit }
        }

        return@withContext try {
            val response = supabaseClient.postgrest.rpc(
                function = "set_transaction_pin",
                parameters = buildJsonObject {
                    put("p_pin", cleanPin)
                }
            )
            parsePinActionResponse(response.data).map { Unit }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapTransactionPinError(e), e))
        }
    }

    suspend fun verifyTransactionPin(pin: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanPin = pin.trim()
        if (!TransactionPinValidator.isFourDigits(cleanPin)) {
            return@withContext Result.failure(IllegalArgumentException("PIN must be exactly 4 digits."))
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )
        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("action", "verify")
            put("pin", cleanPin)
        }.toString()

        val edgeResult = callTransactionPinEdgeFunction(supabaseUrl, accessToken, payload, allowFalseValid = true)
        if (edgeResult != null) {
            return@withContext edgeResult.mapCatching { obj ->
                val valid = (obj["valid"] as? JsonPrimitive)?.booleanOrNull
                val status = (obj["status"] as? JsonPrimitive)?.content.orEmpty()
                if (valid == true) {
                    true
                } else if (valid == false || status.equals("error", ignoreCase = true)) {
                    false
                } else {
                    throw IllegalStateException("Unexpected PIN verification response.")
                }
            }
        }

        return@withContext try {
            val response = supabaseClient.postgrest.rpc(
                function = "verify_transaction_pin",
                parameters = buildJsonObject {
                    put("p_pin", cleanPin)
                }
            )
            val element = ledgerJson.parseToJsonElement(response.data.trim())
            val obj = when (element) {
                is JsonObject -> element
                is JsonArray -> element.firstOrNull() as? JsonObject
                else -> null
            } ?: return@withContext Result.failure(IllegalStateException("Unexpected PIN verification response."))

            val valid = (obj["valid"] as? JsonPrimitive)?.booleanOrNull
            if (valid == true) {
                Result.success(true)
            } else {
                Result.success(false)
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapTransactionPinError(e), e))
        }
    }

    suspend fun updateTransactionPin(currentPin: String, newPin: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCurrent = currentPin.trim()
        val cleanNew = newPin.trim()
        if (!TransactionPinValidator.isFourDigits(cleanCurrent)) {
            return@withContext Result.failure(IllegalArgumentException("Current PIN must be exactly 4 digits."))
        }
        when (val validation = TransactionPinValidator.validateNewPin(cleanNew)) {
            is TransactionPinValidator.ValidationResult.Invalid -> {
                return@withContext Result.failure(IllegalArgumentException(validation.message))
            }
            is TransactionPinValidator.ValidationResult.Valid -> Unit
        }
        if (cleanCurrent == cleanNew) {
            return@withContext Result.failure(
                IllegalArgumentException("New PIN must be different from your current PIN.")
            )
        }

        val accessToken = resolveSessionAccessToken()
            ?: return@withContext Result.failure(
                IllegalStateException("Missing authenticated session token. Please sign in again.")
            )
        val supabaseUrl = RimontSupabaseClient.getSupabaseUrl().trimEnd('/')
        if (supabaseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Supabase project configuration is incomplete.")
            )
        }

        val payload = buildJsonObject {
            put("action", "update")
            put("current_pin", cleanCurrent)
            put("new_pin", cleanNew)
        }.toString()

        val edgeResult = callTransactionPinEdgeFunction(supabaseUrl, accessToken, payload)
        if (edgeResult != null) {
            return@withContext edgeResult.map { Unit }
        }

        return@withContext try {
            val response = supabaseClient.postgrest.rpc(
                function = "update_transaction_pin",
                parameters = buildJsonObject {
                    put("p_current_pin", cleanCurrent)
                    put("p_new_pin", cleanNew)
                }
            )
            parsePinActionResponse(response.data).map { Unit }
        } catch (e: Exception) {
            Result.failure(IllegalStateException(mapTransactionPinError(e), e))
        }
    }

    private fun callTransactionPinEdgeFunction(
        supabaseUrl: String,
        accessToken: String,
        payloadJson: String,
        allowFalseValid: Boolean = false
    ): Result<JsonObject>? {
        val endpoints = listOf(
            "$supabaseUrl/functions/v1/transaction-pin",
            "$supabaseUrl/functions/v1/manage-transaction-pin"
        )
        for (endpoint in endpoints) {
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("Content-Type", "application/json")
                .post(payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            try {
                edgeFunctionClient.newCall(request).execute().use { response ->
                    if (response.code == 404) {
                        return@use
                    }
                    val rawBody = response.body?.string().orEmpty().trim()
                    if (rawBody.isBlank()) {
                        return if (response.isSuccessful) {
                            Result.success(buildJsonObject { put("status", "success") })
                        } else {
                            Result.failure(IllegalStateException("HTTP ${response.code}: ${response.message}"))
                        }
                    }

                    val parsedObj = try {
                        ledgerJson.parseToJsonElement(rawBody).jsonObject
                    } catch (_: Exception) {
                        null
                    }
                    if (allowFalseValid && parsedObj != null && (parsedObj["valid"] as? JsonPrimitive)?.booleanOrNull == false) {
                        val msg = extractEdgeFunctionError(rawBody)
                        if (msg.contains("PIN_LOCKED", ignoreCase = true) ||
                            msg.contains("PIN_NOT_SET", ignoreCase = true)
                        ) {
                            return Result.failure(IllegalStateException(mapTransactionPinRawError(msg)))
                        }
                        return Result.success(parsedObj)
                    }
                    if (!response.isSuccessful) {
                        val detail = extractEdgeFunctionError(rawBody).ifBlank { response.message }
                        return Result.failure(IllegalStateException(mapTransactionPinRawError(detail)))
                    }
                    return parsePinActionResponse(rawBody)
                }
            } catch (e: Exception) {
                Log.w("SupabaseLedgerRepo", "Transaction PIN edge call warning at $endpoint: ${e.message}")
                return Result.failure(
                    IllegalStateException(e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName, e)
                )
            }
        }
        return null
    }

    private fun parsePinActionResponse(rawBody: String): Result<JsonObject> {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank()) {
            return Result.success(buildJsonObject { put("status", "success") })
        }
        return try {
            val element = ledgerJson.parseToJsonElement(trimmed)
            val obj = when (element) {
                is JsonObject -> element
                is JsonArray -> element.firstOrNull() as? JsonObject
                else -> null
            } ?: return Result.failure(IllegalStateException("Unexpected response from transaction PIN service."))
            val status = (obj["status"] as? JsonPrimitive)?.content.orEmpty()
            val errorMsg = extractEdgeFunctionError(trimmed)
            if (status.equals("error", ignoreCase = true) || status.equals("failed", ignoreCase = true)) {
                Result.failure(
                    IllegalStateException(
                        mapTransactionPinRawError(errorMsg.ifBlank { "Transaction PIN request failed." })
                    )
                )
            } else {
                Result.success(obj)
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Invalid response from transaction PIN service.", e))
        }
    }

    private fun mapTransactionPinError(error: Throwable): String {
        val restException = error as? RestException
        val pgException = error as? PostgrestRestException
        val raw = listOfNotNull(
            pgException?.error,
            error.message,
            pgException?.details,
            restException?.description
        ).joinToString(" | ")
        return mapTransactionPinRawError(raw.ifBlank { error::class.java.simpleName })
    }

    private fun mapTransactionPinRawError(raw: String): String {
        return when {
            raw.contains("PIN_ALREADY_EXISTS", ignoreCase = true) ->
                "A transaction PIN already exists. Use Change Transaction PIN in Settings."
            raw.contains("INCORRECT_CURRENT_PIN", ignoreCase = true) ->
                "Current 4-digit PIN is incorrect."
            raw.contains("PIN_LOCKED", ignoreCase = true) ->
                "Too many failed PIN attempts. Please wait 15 minutes before trying again."
            raw.contains("PIN_NOT_SET", ignoreCase = true) ->
                "No transaction PIN is set yet. Please create your 4-digit PIN first."
            raw.contains("WEAK_PIN", ignoreCase = true) ->
                "Avoid simple or repeated digits like 0000 or 1234."
            raw.contains("SAME_PIN", ignoreCase = true) ->
                "New PIN must be different from your current PIN."
            raw.contains("INVALID_PIN_FORMAT", ignoreCase = true) ->
                "Transaction PIN must be exactly 4 digits."
            raw.contains("AUTHENTICATION_REQUIRED", ignoreCase = true) ->
                "Your session expired. Please sign in again."
            else -> raw
        }
    }

    private fun extractEdgeFunctionError(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return try {
            val obj = ledgerJson.parseToJsonElement(rawBody) as? JsonObject ?: return rawBody.take(300)
            for (key in listOf("error", "flw_error", "message", "msg", "details")) {
                when (val el = obj[key]) {
                    is JsonPrimitive -> {
                        val content = el.content.trim()
                        if (content.isNotBlank() && !content.equals("null", ignoreCase = true)) {
                            return content
                        }
                    }
                    is JsonObject -> {
                        val nested = (el["message"] as? JsonPrimitive)?.content?.trim()
                            ?: (el["error"] as? JsonPrimitive)?.content?.trim()
                        if (!nested.isNullOrBlank() && !nested.equals("null", ignoreCase = true)) {
                            return nested
                        }
                    }
                    else -> Unit
                }
            }
            rawBody.take(300)
        } catch (_: Exception) {
            rawBody.take(300)
        }
    }
}
