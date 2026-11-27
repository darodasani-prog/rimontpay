package com.example.util

import com.example.data.repository.SupabaseAuthRepository
import java.util.Locale
import kotlin.math.abs

enum class P2pIdentifierKind(val displayLabel: String) {
    ACCOUNT_NUMBER("RimontPay Account Number"),
    PHONE("Phone Number"),
    EMAIL("Email Address"),
    USERNAME("@username Tag"),
    UNKNOWN("Account, Phone, Email or @username")
}

object P2pIdentifierUtils {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val ACCOUNT_NUMBER_REGEX = Regex("^[0-9]{10}$")
    private val USERNAME_REGEX = Regex("^[a-zA-Z0-9_]{3,24}$")

    /**
     * Classifies a user-entered recipient identifier into its semantic type so the UI
     * can display real-time guidance and determine when automatic lookup should trigger.
     */
    fun classifyIdentifier(rawInput: String): P2pIdentifierKind {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return P2pIdentifierKind.UNKNOWN

        if (trimmed.startsWith("@")) {
            return P2pIdentifierKind.USERNAME
        }
        if (trimmed.contains("@") && EMAIL_REGEX.matches(trimmed)) {
            return P2pIdentifierKind.EMAIL
        }
        val digitsOnly = trimmed.filter { it.isDigit() }
        // Distinguish 10-digit RimontPay account numbers from 11-digit/E.164 phone numbers
        if (ACCOUNT_NUMBER_REGEX.matches(trimmed)) {
            return P2pIdentifierKind.ACCOUNT_NUMBER
        }
        if ((trimmed.startsWith("+") || trimmed.startsWith("0") || digitsOnly.length >= 11) &&
            SupabaseAuthRepository.normalizePhoneE164(trimmed) != null
        ) {
            return P2pIdentifierKind.PHONE
        }
        if (digitsOnly.length == trimmed.length && digitsOnly.length <= 10) {
            return P2pIdentifierKind.ACCOUNT_NUMBER
        }
        return P2pIdentifierKind.UNKNOWN
    }

    /**
     * Returns true once the user has typed a complete identifier suitable for auto-lookup.
     */
    fun isLookupReady(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return false

        return when (classifyIdentifier(trimmed)) {
            P2pIdentifierKind.ACCOUNT_NUMBER -> ACCOUNT_NUMBER_REGEX.matches(trimmed)
            P2pIdentifierKind.PHONE -> SupabaseAuthRepository.normalizePhoneE164(trimmed) != null
            P2pIdentifierKind.EMAIL -> EMAIL_REGEX.matches(trimmed)
            P2pIdentifierKind.USERNAME -> {
                val handle = trimmed.removePrefix("@").trim()
                USERNAME_REGEX.matches(handle)
            }
            P2pIdentifierKind.UNKNOWN -> {
                // Also allow plain handle lookup only if explicitly prefixed with '@' or >= 10 phone digits
                SupabaseAuthRepository.normalizePhoneE164(trimmed) != null
            }
        }
    }

    /**
     * Normalizes an identifier before dispatching to `lookup_p2p_recipient`.
     */
    fun normalizeIdentifierForLookup(rawInput: String): String {
        val trimmed = rawInput.trim()
        return when (classifyIdentifier(trimmed)) {
            P2pIdentifierKind.ACCOUNT_NUMBER -> trimmed
            P2pIdentifierKind.PHONE -> SupabaseAuthRepository.normalizePhoneE164(trimmed) ?: trimmed
            P2pIdentifierKind.EMAIL -> trimmed.lowercase(Locale.US)
            P2pIdentifierKind.USERNAME -> "@${trimmed.removePrefix("@").trim().lowercase(Locale.US)}"
            P2pIdentifierKind.UNKNOWN -> SupabaseAuthRepository.normalizePhoneE164(trimmed) ?: trimmed
        }
    }

    /**
     * Normalizes a user-chosen @username handle (lowercase, without leading '@') or returns null if invalid.
     */
    fun normalizeUsernameTag(rawTag: String): String? {
        val stripped = rawTag.trim().removePrefix("@").trim().lowercase(Locale.US)
        return if (USERNAME_REGEX.matches(stripped)) stripped else null
    }

    /**
     * Derives a stable 10-digit RimontPay Wallet Account Number for display fallback when
     * the remote `profiles.rimont_account_number` column is not yet populated:
     * - Uses the Nigerian phone number without leading '0' (10 digits) when available.
     * - Otherwise derives a deterministic 10-digit ID starting with '30' from [userId].
     */
    fun deriveFallbackRimontAccountNumber(phoneNumber: String?, userId: String): String {
        val digits = phoneNumber.orEmpty().filter { it.isDigit() }
        when {
            digits.length == 13 && digits.startsWith("234") -> return digits.substring(3)
            digits.length == 11 && digits.startsWith("0") -> return digits.substring(1)
            digits.length == 10 -> return digits
        }
        val cleanId = userId.trim().ifBlank { "rimontpay" }
        var acc = 0L
        for (ch in cleanId) {
            acc = (acc * 31L + ch.code.toLong()) and 0x7FFFFFFFL
        }
        val eightDigits = (abs(acc) % 100_000_000L).toString().padStart(8, '0')
        return "30$eightDigits"
    }

    fun computeAvatarInitials(fullName: String): String {
        val parts = fullName.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts.first().first().uppercaseChar()}${parts.last().first().uppercaseChar()}"
            parts.size == 1 -> parts.first().take(2).uppercase(Locale.US)
            else -> "RP"
        }
    }

    fun isSelfIdentifier(
        rawIdentifier: String,
        ownUserId: String?,
        ownAccountNumber: String?,
        ownUsernameTag: String?,
        ownPhone: String?,
        ownEmail: String?,
        resolvedRecipientUserId: String? = null
    ): Boolean {
        if (!ownUserId.isNullOrBlank() && !resolvedRecipientUserId.isNullOrBlank() &&
            ownUserId == resolvedRecipientUserId
        ) {
            return true
        }
        val normalized = normalizeIdentifierForLookup(rawIdentifier)
        if (!ownAccountNumber.isNullOrBlank() && normalized == ownAccountNumber.trim()) {
            return true
        }
        val cleanOwnTag = ownUsernameTag?.trim()?.removePrefix("@")?.lowercase(Locale.US)
        if (!cleanOwnTag.isNullOrBlank() &&
            normalized.removePrefix("@").lowercase(Locale.US) == cleanOwnTag
        ) {
            return true
        }
        if (!ownEmail.isNullOrBlank() && normalized.equals(ownEmail.trim(), ignoreCase = true)) {
            return true
        }
        val normOwnPhone = ownPhone?.let { SupabaseAuthRepository.normalizePhoneE164(it) }
        val normInputPhone = SupabaseAuthRepository.normalizePhoneE164(normalized)
        if (!normOwnPhone.isNullOrBlank() && normOwnPhone == normInputPhone) {
            return true
        }
        return false
    }

    fun formatReceiptShareText(
        title: String,
        description: String,
        amount: Double,
        reference: String,
        type: String,
        fee: Double = 0.0
    ): String {
        val isTransfer = type.equals("TRANSFER", ignoreCase = true) ||
            type.equals("P2P_TRANSFER", ignoreCase = true)
        return if (isTransfer) {
            """
            🧾 RimontPay Transfer Receipt
            --------------------------------
            Status: SUCCESSFUL
            Transaction: $title
            Details: $description
            Amount Sent: ₦${String.format(Locale.US, "%,.2f", amount)}
            Fee: ₦${String.format(Locale.US, "%,.2f", fee)}
            Reference: $reference
            --------------------------------
            Sent instantly with RimontPay!
            """.trimIndent()
        } else {
            """
            🧾 RimontPay Digital Receipt
            --------------------------------
            Transaction: $title
            Description: $description
            Amount Paid: ₦${String.format(Locale.US, "%,.2f", amount)}
            Reference: $reference
            Cashback: 2% Instant Credited
            Gateway: Flutterwave VTU
            Status: SUCCESSFUL
            --------------------------------
            Thank you for using RimontPay!
            """.trimIndent()
        }
    }

    /**
     * Authoritative external Nigerian bank transfer fee schedule matching `transfer-to-bank`:
     * - ₦10.00 for transfers <= ₦5,000.00
     * - ₦25.00 for transfers > ₦5,000.00
     */
    fun calculateBankTransferFee(amountNgn: Double): Double {
        if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 100.0) return 0.0
        return if (amountNgn <= 5000.0) 10.0 else 25.0
    }
}
