package com.example.data.repository

import android.util.Log
import com.example.data.AccountOwnershipBoundary
import com.example.data.AppDatabase
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.data.network.RimontSupabaseClient
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.util.concurrent.TimeUnit

@Serializable
data class SupabaseProfileDto(
    @SerialName("user_id") val userId: String,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("kyc_tier") val kycTier: String = "TIER_0",
    @SerialName("account_status") val accountStatus: String = "ACTIVE"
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
data class P2pTransferResultDto(
    @SerialName("journal_id") val journalId: String,
    @SerialName("recipient_user_id") val recipientUserId: String = "",
    @SerialName("recipient_name") val recipientName: String? = null,
    @SerialName("amount_transferred") val amountTransferred: Double,
    @SerialName("fee_charged") val feeCharged: Double = 0.0,
    @SerialName("new_available_balance") val newAvailableBalance: Double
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
    @SerialName("new_settled_balance") val newSettledBalance: Double = 0.0
)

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

data class NigerianBankOption(
    val code: String,
    val name: String
)

val NIGERIAN_CBN_BANKS = listOf(
    NigerianBankOption("058", "GTBank"),
    NigerianBankOption("999992", "OPay"),
    NigerianBankOption("50211", "Kuda Bank"),
    NigerianBankOption("033", "UBA"),
    NigerianBankOption("044", "Access Bank"),
    NigerianBankOption("057", "Zenith Bank"),
    NigerianBankOption("011", "First Bank")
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

    suspend fun syncAccountFromCloud(session: SupabaseUserSession): Result<Unit> = withContext(Dispatchers.IO) {
        val verifiedUserId = try {
            AccountOwnershipBoundary.validateUserId(session.userId, session.userId)
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        }

        try {
            // 1. Fetch authoritative profile row from public.profiles (protected by RLS)
            val remoteProfile = try {
                supabaseClient.postgrest["profiles"]
                    .select {
                        filter {
                            eq("user_id", verifiedUserId)
                        }
                    }
                    .decodeList<SupabaseProfileDto>()
                    .firstOrNull()
            } catch (e: Exception) {
                Log.w("SupabaseLedgerRepo", "Profile select warning: ${e.message}")
                null
            }

            val existingLocalProfile = userProfileDao.getUserProfileSnapshot(verifiedUserId)
            val mergedProfile = (existingLocalProfile ?: UserProfile(userId = verifiedUserId)).copy(
                userId = verifiedUserId,
                fullName = remoteProfile?.fullName?.takeIf { it.isNotBlank() }
                    ?: existingLocalProfile?.fullName?.takeIf { it.isNotBlank() }
                    ?: session.email?.substringBefore("@")
                    ?: "RimontPay User",
                phoneNumber = remoteProfile?.phoneNumber?.takeIf { it.isNotBlank() }
                    ?: session.phone
                    ?: existingLocalProfile?.phoneNumber
                    ?: "",
                email = session.email ?: existingLocalProfile?.email ?: "",
                kycVerified = (remoteProfile?.kycTier != null && remoteProfile.kycTier != "TIER_0")
                    || (existingLocalProfile?.kycVerified == true),
                hasCompletedOnboarding = true,
                updatedAt = System.currentTimeMillis()
            )
            userProfileDao.insertUserProfile(mergedProfile)

            // 2. Fetch authoritative wallet summary via SECURITY DEFINER RPC
            val summaries = supabaseClient.postgrest
                .rpc("get_my_wallet_summary")
                .decodeList<WalletSummaryDto>()

            val ngnWallet = summaries.firstOrNull { it.currency.equals("NGN", ignoreCase = true) }
            val existingLocalWallet = walletDao.getWalletSnapshot(verifiedUserId)

            val authoritativeWallet = (existingLocalWallet ?: Wallet(userId = verifiedUserId)).copy(
                userId = verifiedUserId,
                balance = ngnWallet?.availableBalance ?: 0.0,
                currency = "₦",
                lastSyncedTimestamp = System.currentTimeMillis(),
                isAuthoritative = true,
                ledgerStatus = ngnWallet?.status ?: "ACTIVE"
            )
            walletDao.insertWallet(authoritativeWallet)

            // 3. Fetch authoritative ledger transaction history via SECURITY DEFINER RPC
            val remoteTxns = try {
                supabaseClient.postgrest
                    .rpc(
                        function = "get_my_transactions",
                        parameters = buildJsonObject {
                            put("p_currency", "NGN")
                            put("p_limit", 50)
                            put("p_offset", 0)
                        }
                    )
                    .decodeList<LedgerTransactionDto>()
            } catch (e: Exception) {
                Log.w("SupabaseLedgerRepo", "Transactions RPC warning: ${e.message}")
                emptyList()
            }

            if (remoteTxns.isNotEmpty()) {
                val mappedItems = remoteTxns.map { dto ->
                    val parsedEpoch = try {
                        Instant.parse(dto.createdAt).toEpochMilli()
                    } catch (_: Exception) {
                        System.currentTimeMillis()
                    }
                    val mappedType = when (dto.operation) {
                        "EXTERNAL_SETTLEMENT_CREDIT" -> "FUND_WALLET"
                        "INTERNAL_TRANSFER" -> "TRANSFER"
                        else -> if (dto.direction == "CREDIT") "FUND_WALLET" else "TRANSFER"
                    }
                    TransactionItem(
                        id = dto.journalEntryId,
                        userId = verifiedUserId,
                        type = mappedType,
                        amount = dto.amount,
                        title = dto.narration.ifBlank { dto.operation },
                        description = if (dto.isReversal) "Reversal • ${dto.narration}" else dto.narration,
                        timestamp = parsedEpoch,
                        status = "SUCCESS",
                        reference = dto.externalReference ?: dto.journalEntryId.take(12).uppercase()
                    )
                }
                transactionDao.insertTransactions(mappedItems)
            }

            Log.i(
                "SupabaseLedgerRepo",
                "Authoritative ledger sync complete for user $verifiedUserId (NGN available=${authoritativeWallet.balance})"
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "Authoritative ledger sync failed: ${e.message}", e)
            Result.failure(e)
        }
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
                "Recipient not found. Confirm the phone number is registered on RimontPay."
            combinedRaw.contains("SELF_TRANSFER_NOT_ALLOWED", ignoreCase = true) ||
                combinedRaw.contains("SELF_TRANSFER_PROHIBITED", ignoreCase = true) ->
                "You cannot transfer money to your own RimontPay wallet."
            combinedRaw.contains("INSUFFICIENT_FUNDS", ignoreCase = true) ->
                "Insufficient wallet balance for this transfer."
            combinedRaw.contains("INVALID_AMOUNT", ignoreCase = true) ->
                "Please enter a valid transfer amount greater than ₦0.00."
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
        accountName: String
    ): Result<BankWithdrawalResponse> = withContext(Dispatchers.IO) {
        val cleanBankCode = bankCode.trim()
        val cleanBankName = bankName.trim()
        val cleanAccountNumber = accountNumber.trim()
        val cleanAccountName = accountName.trim()

        if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 100.0) {
            return@withContext Result.failure(
                IllegalArgumentException("Minimum bank withdrawal amount is ₦100.00.")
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
            put("amount", amountNgn)
            put("bank_code", cleanBankCode)
            put("bank_name", cleanBankName)
            put("account_number", cleanAccountNumber)
            put("account_name", cleanAccountName)
        }.toString()

        val request = Request.Builder()
            .url("$supabaseUrl/functions/v1/withdraw-to-bank")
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
                        IllegalStateException("Empty response from bank withdrawal endpoint.")
                    )
                }

                val parsed = parseBankWithdrawalResponse(rawBody)
                if (parsed.status.equals("error", ignoreCase = true) ||
                    parsed.status.equals("failed", ignoreCase = true)
                ) {
                    val detail = extractEdgeFunctionError(rawBody).ifBlank { "Bank withdrawal failed." }
                    return@withContext Result.failure(IllegalStateException(detail))
                }

                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e("SupabaseLedgerRepo", "withdrawToBank failed: ${e.message}", e)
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
                newSettledBalance = (obj["new_settled_balance"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            )
        }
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

    private fun extractEdgeFunctionError(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return try {
            val obj = ledgerJson.parseToJsonElement(rawBody) as? JsonObject ?: return rawBody.take(300)
            listOf("error", "message", "msg", "details")
                .mapNotNull { key -> obj[key]?.toString()?.trim('"')?.takeIf { it.isNotBlank() && it != "null" } }
                .firstOrNull()
                ?: rawBody.take(300)
        } catch (_: Exception) {
            rawBody.take(300)
        }
    }
}
