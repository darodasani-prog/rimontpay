package com.example.security.session

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.serialization.json.Json

/**
 * Secure persistent session manager for Supabase Authentication.
 *
 * Implements [SessionManager] to persist authenticated [UserSession] instances
 * encrypted with AES-256-GCM via [SupabaseKeyStoreCrypto] in private Android application storage.
 *
 * Key features:
 * - Direct implementation of official Supabase SDK [SessionManager].
 * - Hardware-backed AES-256-GCM encryption with 128-bit authentication tag verification.
 * - Atomic persistence using [SharedPreferences.Editor.commit] in MODE_PRIVATE.
 * - Automatic corruption handling: Invalid or undecryptable sessions are cleared fail-closed.
 * - Strict credential hygiene: Tokens and secrets are never logged.
 */
class SecureSupabaseSessionManager(
    context: Context,
    private val crypto: SupabaseKeyStoreCrypto = SupabaseKeyStoreCrypto,
    prefsName: String = PREFS_FILE_NAME
) : SessionManager {

    companion object {
        private const val TAG = "SecureSupabaseSession"
        const val PREFS_FILE_NAME = "rimont_supabase_auth_session"
        const val KEY_ENCRYPTED_SESSION = "encrypted_user_session_payload"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    override suspend fun saveSession(session: UserSession) {
        try {
            val serializedJson = json.encodeToString(UserSession.serializer(), session)
            val encryptedPayload = crypto.encryptString(serializedJson)

            if (encryptedPayload == null) {
                Log.e(TAG, "Failed to encrypt session payload. Aborting save to avoid data exposure.")
                return
            }

            val committed = prefs.edit()
                .putString(KEY_ENCRYPTED_SESSION, encryptedPayload)
                .commit()

            if (!committed) {
                Log.e(TAG, "Atomic write of encrypted session payload failed.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error saving session: ${e.javaClass.simpleName}")
        }
    }

    override suspend fun loadSession(): UserSession? {
        val encryptedPayload = try {
            prefs.getString(KEY_ENCRYPTED_SESSION, null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read session preference: ${e.javaClass.simpleName}")
            return null
        }

        if (encryptedPayload.isNullOrBlank()) {
            return null
        }

        val decryptedJson = crypto.decryptString(encryptedPayload)
        if (decryptedJson == null) {
            // Ciphertext is corrupted, tampered with, or the Keystore key was invalidated.
            // Self-heal by purging the undecryptable entry fail-closed.
            Log.w(TAG, "Undecryptable or corrupted session detected. Purging persisted session.")
            deleteSession()
            return null
        }

        return try {
            json.decodeFromString(UserSession.serializer(), decryptedJson)
        } catch (e: Exception) {
            Log.w(TAG, "Deserialization of decrypted session failed. Purging invalid session: ${e.javaClass.simpleName}")
            deleteSession()
            null
        }
    }

    override suspend fun deleteSession() {
        try {
            prefs.edit()
                .remove(KEY_ENCRYPTED_SESSION)
                .commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to purge session: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Checks whether an encrypted session record currently exists in storage without decrypting it.
     */
    fun hasPersistedSession(): Boolean {
        return try {
            !prefs.getString(KEY_ENCRYPTED_SESSION, null).isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }
}
