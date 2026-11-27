package com.example.security.session

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.util.P2pIdentifierUtils
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class RecentP2pRecipient(
    val userId: String,
    val fullName: String,
    val rimontAccountNumber: String = "",
    val usernameTag: String? = null,
    val phoneNumber: String = "",
    val emailMasked: String? = null,
    val avatarInitials: String = "",
    val lastTransferredEpochMs: Long = 0L
) {
    val preferredLookupIdentifier: String
        get() = rimontAccountNumber.takeIf { it.isNotBlank() }
            ?: usernameTag?.takeIf { it.isNotBlank() }?.let { "@${it.removePrefix("@")}" }
            ?: phoneNumber.takeIf { it.isNotBlank() }
            ?: userId

    val resolvedInitials: String
        get() = avatarInitials.takeIf { it.isNotBlank() }
            ?: P2pIdentifierUtils.computeAvatarInitials(fullName)
}

/**
 * Hardware-backed AES-256-GCM encrypted per-user cache of recent RimontPay P2P recipients.
 * Strictly partitioned by authenticated sender `userId` and fail-closed on corruption.
 */
class RecentRecipientsStore(
    context: Context,
    private val crypto: SupabaseKeyStoreCrypto = SupabaseKeyStoreCrypto,
    prefsName: String = PREFS_FILE_NAME
) {
    companion object {
        private const val TAG = "RecentRecipientsStore"
        const val PREFS_FILE_NAME = "rimont_recent_p2p_recipients_prefs"
        private const val KEY_PREFIX = "encrypted_recent_p2p_"
        private const val MAX_RECENT = 8

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    private fun keyFor(ownerUserId: String): String = "$KEY_PREFIX${ownerUserId.trim()}"

    fun getRecentRecipients(ownerUserId: String): List<RecentP2pRecipient> {
        val cleanOwner = ownerUserId.trim()
        if (cleanOwner.isBlank()) return emptyList()

        val encrypted = try {
            prefs.getString(keyFor(cleanOwner), null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading recent recipients: ${e.javaClass.simpleName}")
            return emptyList()
        }
        if (encrypted.isNullOrBlank()) return emptyList()

        val decrypted = crypto.decryptString(encrypted)
        if (decrypted == null) {
            clearForUser(cleanOwner)
            return emptyList()
        }

        return try {
            json.decodeFromString(ListSerializer(RecentP2pRecipient.serializer()), decrypted)
                .filter { it.userId != cleanOwner }
        } catch (e: Exception) {
            Log.w(TAG, "Malformed recent recipients JSON; purging: ${e.javaClass.simpleName}")
            clearForUser(cleanOwner)
            emptyList()
        }
    }

    fun recordRecipient(ownerUserId: String, recipient: RecentP2pRecipient): List<RecentP2pRecipient> {
        val cleanOwner = ownerUserId.trim()
        if (cleanOwner.isBlank() || recipient.userId.isBlank() || recipient.userId == cleanOwner) {
            return getRecentRecipients(cleanOwner)
        }

        val current = getRecentRecipients(cleanOwner)
        val entry = recipient.copy(
            avatarInitials = recipient.resolvedInitials,
            lastTransferredEpochMs = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + current.filterNot {
            it.userId == entry.userId ||
                (entry.rimontAccountNumber.isNotBlank() && it.rimontAccountNumber == entry.rimontAccountNumber)
        }).take(MAX_RECENT)

        saveList(cleanOwner, updated)
        return updated
    }

    private fun saveList(ownerUserId: String, list: List<RecentP2pRecipient>) {
        try {
            val serialized = json.encodeToString(ListSerializer(RecentP2pRecipient.serializer()), list)
            val encrypted = crypto.encryptString(serialized) ?: return
            prefs.edit()
                .putString(keyFor(ownerUserId), encrypted)
                .commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving recent recipients: ${e.javaClass.simpleName}")
        }
    }

    fun clearForUser(ownerUserId: String) {
        val cleanOwner = ownerUserId.trim()
        if (cleanOwner.isBlank()) return
        try {
            prefs.edit().remove(keyFor(cleanOwner)).commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed clearing recent recipients: ${e.javaClass.simpleName}")
        }
    }
}
