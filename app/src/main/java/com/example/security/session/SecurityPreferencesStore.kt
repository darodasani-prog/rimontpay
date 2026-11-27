package com.example.security.session

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class UserSecurityPreferences(
    val userId: String,
    val fingerprintLoginEnabled: Boolean = false,
    val fingerprintTransferEnabled: Boolean = false,
    val hasTransactionPin: Boolean = false,
    val rimontAccountNumber: String = "",
    val usernameTag: String? = null,
    val updatedAtEpochMs: Long = 0L
)

/**
 * Hardware-backed AES-256-GCM encrypted storage for per-user biometric & security flags.
 *
 * Security invariants:
 * - Never stores raw or hashed transaction PINs on the client.
 * - Uses [SupabaseKeyStoreCrypto] inside [Context.MODE_PRIVATE] SharedPreferences.
 * - Strictly fail-closed: undecryptable or corrupted entries are purged and default to false.
 */
class SecurityPreferencesStore(
    context: Context,
    private val crypto: SupabaseKeyStoreCrypto = SupabaseKeyStoreCrypto,
    prefsName: String = PREFS_FILE_NAME
) {
    companion object {
        private const val TAG = "SecurityPrefsStore"
        const val PREFS_FILE_NAME = "rimont_security_preferences_prefs"
        private const val KEY_PREFIX = "encrypted_sec_prefs_"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    private fun keyFor(userId: String): String = "$KEY_PREFIX${userId.trim()}"

    fun getPreferences(userId: String): UserSecurityPreferences {
        val cleanId = userId.trim()
        if (cleanId.isBlank()) return UserSecurityPreferences(userId = "")

        val encrypted = try {
            prefs.getString(keyFor(cleanId), null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading security prefs: ${e.javaClass.simpleName}")
            return UserSecurityPreferences(userId = cleanId)
        }

        if (encrypted.isNullOrBlank()) {
            return UserSecurityPreferences(userId = cleanId)
        }

        val decrypted = crypto.decryptString(encrypted)
        if (decrypted == null) {
            Log.w(TAG, "Undecryptable security prefs detected; purging fail-closed.")
            clearForUser(cleanId)
            return UserSecurityPreferences(userId = cleanId)
        }

        return try {
            json.decodeFromString(UserSecurityPreferences.serializer(), decrypted)
        } catch (e: Exception) {
            Log.w(TAG, "Malformed security prefs JSON; purging: ${e.javaClass.simpleName}")
            clearForUser(cleanId)
            UserSecurityPreferences(userId = cleanId)
        }
    }

    fun savePreferences(preferences: UserSecurityPreferences) {
        val cleanId = preferences.userId.trim()
        if (cleanId.isBlank()) return

        try {
            val normalized = preferences.copy(
                userId = cleanId,
                updatedAtEpochMs = System.currentTimeMillis()
            )
            val serialized = json.encodeToString(UserSecurityPreferences.serializer(), normalized)
            val encrypted = crypto.encryptString(serialized)
            if (encrypted == null) {
                Log.e(TAG, "Failed encrypting security prefs; aborting write fail-closed.")
                return
            }
            prefs.edit()
                .putString(keyFor(cleanId), encrypted)
                .commit()
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error saving security prefs: ${e.javaClass.simpleName}")
        }
    }

    fun clearForUser(userId: String) {
        val cleanId = userId.trim()
        if (cleanId.isBlank()) return
        try {
            prefs.edit().remove(keyFor(cleanId)).commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed clearing security prefs: ${e.javaClass.simpleName}")
        }
    }
}
