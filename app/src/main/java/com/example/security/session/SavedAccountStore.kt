package com.example.security.session

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persisted non-sensitive summary of the most recently authenticated RimontPay user.
 *
 * Used exclusively to render the OPay-style Session Lock / Quick Re-Login screen
 * (name, email/phone, avatar) without exposing session tokens or bypassing server verification.
 */
@Serializable
data class SavedAccountProfile(
    val userId: String,
    val fullName: String,
    val email: String = "",
    val phoneNumber: String = "",
    val avatarInitials: String = "",
    val avatarUrl: String? = null,
    val lastSignedInEpochMs: Long = 0L
) {
    val displayName: String
        get() = fullName.trim().ifBlank {
            email.substringBefore("@").takeIf { it.isNotBlank() }
                ?: phoneNumber.takeIf { it.isNotBlank() }
                ?: "RimontPay User"
        }

    val primaryIdentifier: String
        get() = email.trim().ifBlank { phoneNumber.trim() }

    val resolvedInitials: String
        get() = avatarInitials.trim().ifBlank { computeInitials(displayName) }

    companion object {
        fun computeInitials(name: String): String {
            val parts = name.trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            return when {
                parts.size >= 2 -> "${parts.first().first().uppercaseChar()}${parts.last().first().uppercaseChar()}"
                parts.size == 1 -> parts.first().take(2).uppercase()
                else -> "RP"
            }
        }
    }
}

/**
 * Hardware-backed AES-256-GCM encrypted store for the recently logged-in user's
 * display profile ([SavedAccountProfile]).
 *
 * Security invariants:
 * - Stored in [Context.MODE_PRIVATE] SharedPreferences encrypted via [SupabaseKeyStoreCrypto].
 * - Strictly fail-closed: corrupted or undecryptable entries are purged immediately.
 * - Never stores passwords, PINs, or authentication tokens.
 */
class SavedAccountStore(
    context: Context,
    private val crypto: SupabaseKeyStoreCrypto = SupabaseKeyStoreCrypto,
    prefsName: String = PREFS_FILE_NAME
) {
    companion object {
        private const val TAG = "SavedAccountStore"
        const val PREFS_FILE_NAME = "rimont_saved_account_prefs"
        const val KEY_ENCRYPTED_ACCOUNT = "encrypted_saved_account_profile"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    fun saveAccount(profile: SavedAccountProfile) {
        if (profile.userId.isBlank()) return
        try {
            val normalized = profile.copy(
                avatarInitials = profile.resolvedInitials,
                lastSignedInEpochMs = if (profile.lastSignedInEpochMs > 0L) {
                    profile.lastSignedInEpochMs
                } else {
                    System.currentTimeMillis()
                }
            )
            val serialized = json.encodeToString(SavedAccountProfile.serializer(), normalized)
            val encrypted = crypto.encryptString(serialized)
            if (encrypted == null) {
                Log.e(TAG, "Failed to encrypt saved account profile; aborting write fail-closed.")
                return
            }
            prefs.edit()
                .putString(KEY_ENCRYPTED_ACCOUNT, encrypted)
                .commit()
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error saving encrypted account profile: ${e.javaClass.simpleName}")
        }
    }

    fun getSavedAccount(): SavedAccountProfile? {
        val encrypted = try {
            prefs.getString(KEY_ENCRYPTED_ACCOUNT, null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read saved account prefs: ${e.javaClass.simpleName}")
            return null
        }

        if (encrypted.isNullOrBlank()) return null

        val decrypted = crypto.decryptString(encrypted)
        if (decrypted == null) {
            Log.w(TAG, "Undecryptable saved account profile detected; purging fail-closed.")
            clear()
            return null
        }

        return try {
            json.decodeFromString(SavedAccountProfile.serializer(), decrypted)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deserialize saved account profile; purging: ${e.javaClass.simpleName}")
            clear()
            null
        }
    }

    fun clear() {
        try {
            prefs.edit()
                .remove(KEY_ENCRYPTED_ACCOUNT)
                .commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear saved account profile: ${e.javaClass.simpleName}")
        }
    }
}
