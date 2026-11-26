package com.example.security.session

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.Security
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Dedicated cryptographic engine for Supabase session persistence using hardware-backed
 * Android Keystore AES-256-GCM authenticated encryption.
 *
 * Security invariants:
 * 1. Uses an isolated key alias [KEY_ALIAS] to prevent crosstalk with local PIN/JWT keys.
 * 2. Uses fresh, cryptographically random 12-byte IVs for each encryption operation.
 * 3. Enforces 128-bit authentication tag verification (AEAD) to detect tampering or corruption.
 * 4. STRICT FAIL-CLOSED: Under no circumstance is unencrypted/plaintext data returned on failure.
 * 5. Environment adaptive: Uses AndroidKeyStore in Android runtime and JCE AES-256-GCM in local JVM test runners.
 */
object SupabaseKeyStoreCrypto {

    private const val TAG = "SupabaseKeyStoreCrypto"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    const val KEY_ALIAS = "RimontPaySupabaseSessionKey"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val GCM_IV_LENGTH_BYTES = 12

    private val isAndroidKeyStoreAvailable: Boolean
        get() = Security.getProvider(ANDROID_KEYSTORE) != null

    // In-memory SecretKey fallback strictly used when AndroidKeyStore provider is absent (JVM tests)
    @Volatile
    private var jvmFallbackSecretKey: SecretKey? = null

    init {
        ensureKeyExists()
    }

    /**
     * Initializes the AES-256 master key in Android KeyStore (or JCE AES in test environments).
     */
    @Synchronized
    fun ensureKeyExists(): Boolean {
        return try {
            if (isAndroidKeyStoreAvailable) {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (!keyStore.containsAlias(KEY_ALIAS)) {
                    val keyGenerator = KeyGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_AES,
                        ANDROID_KEYSTORE
                    )
                    val spec = KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .setRandomizedEncryptionRequired(true)
                        .build()
                    keyGenerator.init(spec)
                    keyGenerator.generateKey()
                }
            } else {
                if (jvmFallbackSecretKey == null) {
                    val keyGen = KeyGenerator.getInstance("AES")
                    keyGen.init(256)
                    jvmFallbackSecretKey = keyGen.generateKey()
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Keystore key alias $KEY_ALIAS: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun getSecretKey(): SecretKey? {
        return try {
            if (isAndroidKeyStoreAvailable) {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            } else {
                jvmFallbackSecretKey
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to retrieve SecretKey: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        var key = getSecretKey()
        if (key == null) {
            ensureKeyExists()
            key = getSecretKey()
        }
        return key
    }

    /**
     * Encrypts the provided byte array using AES-256-GCM with a fresh IV.
     *
     * @return Base64-encoded envelope in format "ivBase64:cipherTextBase64", or null if encryption fails.
     */
    fun encrypt(data: ByteArray): String? {
        if (data.isEmpty()) return null
        return try {
            val key = getOrCreateSecretKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv ?: return null
            val cipherText = cipher.doFinal(data)

            val ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val cipherTextBase64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
            "$ivBase64:$cipherTextBase64"
        } catch (e: Exception) {
            Log.e(TAG, "Encryption failed: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Decrypts an authenticated Base64 envelope ("ivBase64:cipherTextBase64").
     *
     * @return Decrypted plaintext bytes, or null if decryption, verification, or format check fails.
     */
    fun decrypt(encryptedEnvelope: String): ByteArray? {
        if (encryptedEnvelope.isBlank()) return null
        return try {
            val parts = encryptedEnvelope.split(":")
            if (parts.size != 2) {
                Log.w(TAG, "Malformed encrypted envelope structure")
                return null
            }
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)

            if (iv.size < GCM_IV_LENGTH_BYTES || cipherText.isEmpty()) {
                Log.w(TAG, "Invalid IV or ciphertext payload length")
                return null
            }

            val key = getSecretKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            cipher.doFinal(cipherText)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption/verification failed: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Helper to encrypt a UTF-8 string fail-closed.
     */
    fun encryptString(plainText: String): String? {
        if (plainText.isEmpty()) return null
        return encrypt(plainText.toByteArray(Charsets.UTF_8))
    }

    /**
     * Helper to decrypt to a UTF-8 string fail-closed.
     */
    fun decryptString(encryptedEnvelope: String): String? {
        val decryptedBytes = decrypt(encryptedEnvelope) ?: return null
        return try {
            String(decryptedBytes, Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Deletes the session key.
     * In AndroidKeyStore, deletes the alias entry.
     * In test environments, wipes the in-memory fallback key.
     */
    @Synchronized
    fun deleteKey(): Boolean {
        return try {
            if (isAndroidKeyStoreAvailable) {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (keyStore.containsAlias(KEY_ALIAS)) {
                    keyStore.deleteEntry(KEY_ALIAS)
                }
            } else {
                jvmFallbackSecretKey = null
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete key: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * Checks if the encryption key currently exists.
     */
    fun isKeyPresent(): Boolean {
        return try {
            if (isAndroidKeyStoreAvailable) {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                keyStore.containsAlias(KEY_ALIAS)
            } else {
                jvmFallbackSecretKey != null
            }
        } catch (_: Exception) {
            false
        }
    }
}
