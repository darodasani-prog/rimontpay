package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.security.session.SecureSupabaseSessionManager
import com.example.security.session.SupabaseKeyStoreCrypto
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecureSupabaseSessionManagerTest {

    private lateinit var context: Context
    private lateinit var sessionManager: SecureSupabaseSessionManager
    private val testPrefsName = "test_rimont_supabase_auth_session"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Ensure fresh Keystore key and clear test preferences
        SupabaseKeyStoreCrypto.ensureKeyExists()
        sessionManager = SecureSupabaseSessionManager(
            context = context,
            crypto = SupabaseKeyStoreCrypto,
            prefsName = testPrefsName
        )
        val prefs = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @After
    fun tearDown() = runTest {
        sessionManager.deleteSession()
        SupabaseKeyStoreCrypto.ensureKeyExists()
        val prefs = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    private val jsonSerializer = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun createTestSession(
        userId: String = "test-user-uuid-1234",
        email: String = "persisted.user@rimontpay.com"
    ): UserSession {
        val jsonString = """
            {
              "access_token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.test.access.token",
              "refresh_token": "test_refresh_token_abcdef123456",
              "expires_in": 3600,
              "token_type": "bearer",
              "type": "bearer",
              "user": {
                "id": "$userId",
                "aud": "authenticated",
                "role": "authenticated",
                "email": "$email",
                "created_at": "2026-10-31T00:00:00Z",
                "updated_at": "2026-10-31T00:00:00Z"
              }
            }
        """.trimIndent()
        return jsonSerializer.decodeFromString(UserSession.serializer(), jsonString)
    }

    @Test
    fun testKeyStoreEncryptionAndDecryptionRoundtrip() {
        val samplePlaintext = "{\"token\":\"supa_token_secret_data_xyz\"}"
        val encryptedEnvelope = SupabaseKeyStoreCrypto.encryptString(samplePlaintext)

        assertNotNull("Encryption must succeed and return a non-null envelope", encryptedEnvelope)
        assertNotEquals("Ciphertext must never equal plaintext", samplePlaintext, encryptedEnvelope)
        assertTrue("Envelope must be in format ivBase64:ciphertextBase64", encryptedEnvelope!!.contains(":"))

        val decrypted = SupabaseKeyStoreCrypto.decryptString(encryptedEnvelope)
        assertEquals("Decrypted plaintext must match the original input", samplePlaintext, decrypted)
    }

    @Test
    fun testFreshIvGeneratedForEachEncryption() {
        val samplePlaintext = "Identical sensitive payload"
        val firstEncryption = SupabaseKeyStoreCrypto.encryptString(samplePlaintext)
        val secondEncryption = SupabaseKeyStoreCrypto.encryptString(samplePlaintext)

        assertNotNull(firstEncryption)
        assertNotNull(secondEncryption)
        assertNotEquals(
            "Subsequent encryptions of the same plaintext must use fresh IVs and produce distinct ciphertexts",
            firstEncryption,
            secondEncryption
        )

        // Both must still decrypt to the exact same plaintext
        assertEquals(samplePlaintext, SupabaseKeyStoreCrypto.decryptString(firstEncryption!!))
        assertEquals(samplePlaintext, SupabaseKeyStoreCrypto.decryptString(secondEncryption!!))
    }

    @Test
    fun testEncryptionFailsClosedOnEmptyData() {
        assertNull("Empty string encryption must return null", SupabaseKeyStoreCrypto.encryptString(""))
        assertNull("Empty byte array encryption must return null", SupabaseKeyStoreCrypto.encrypt(ByteArray(0)))
        assertNull("Empty envelope decryption must return null", SupabaseKeyStoreCrypto.decryptString(""))
        assertNull("Invalid envelope format must return null", SupabaseKeyStoreCrypto.decryptString("invalid-no-colon"))
    }

    @Test
    fun testSessionSaveAndRestoreRoundtrip() = runTest {
        val originalSession = createTestSession()

        assertFalse("Initially there should be no persisted session", sessionManager.hasPersistedSession())
        assertNull(sessionManager.loadSession())

        // Save session
        sessionManager.saveSession(originalSession)
        assertTrue("Session must be marked as persisted after save", sessionManager.hasPersistedSession())

        // Verify stored value is not plaintext
        val prefs = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
        val rawStoredValue = prefs.getString(SecureSupabaseSessionManager.KEY_ENCRYPTED_SESSION, null)
        assertNotNull("Encrypted session data must be present in preferences", rawStoredValue)
        assertFalse(
            "Raw preferences must never contain unencrypted tokens or emails",
            rawStoredValue!!.contains(originalSession.accessToken)
        )
        assertFalse(rawStoredValue.contains(originalSession.refreshToken))

        // Load session and verify exact restoration
        val restoredSession = sessionManager.loadSession()
        assertNotNull("Restored session must not be null", restoredSession)
        assertEquals(originalSession.accessToken, restoredSession!!.accessToken)
        assertEquals(originalSession.refreshToken, restoredSession.refreshToken)
        assertEquals(originalSession.tokenType, restoredSession.tokenType)
        assertEquals(originalSession.expiresIn, restoredSession.expiresIn)
        assertEquals(originalSession.user?.id, restoredSession.user?.id)
        assertEquals(originalSession.user?.email, restoredSession.user?.email)
    }

    @Test
    fun testCorruptedCiphertextIsPurgedAndReturnsNull() = runTest {
        val originalSession = createTestSession()
        sessionManager.saveSession(originalSession)
        assertTrue(sessionManager.hasPersistedSession())

        // Deliberately tamper with and corrupt the stored ciphertext
        val prefs = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
        val validPayload = prefs.getString(SecureSupabaseSessionManager.KEY_ENCRYPTED_SESSION, "")!!
        val parts = validPayload.split(":")
        val tamperedPayload = "${parts[0]}:CorruptedCiphertextInvalidAuthenticationTag12345="
        prefs.edit().putString(SecureSupabaseSessionManager.KEY_ENCRYPTED_SESSION, tamperedPayload).commit()

        // loadSession must fail decryption, clear the corrupted record, and return null
        val result = sessionManager.loadSession()
        assertNull("Corrupted session must fail-closed and return null", result)
        assertFalse("Corrupted session entry must be automatically purged from preferences", sessionManager.hasPersistedSession())
    }

    @Test
    fun testMissingOrInvalidatedKeystoreKeyReturnsNullAndPurgesStorage() = runTest {
        val originalSession = createTestSession()
        sessionManager.saveSession(originalSession)
        assertTrue(sessionManager.hasPersistedSession())

        // Invalidate / delete the Keystore key
        val deleted = SupabaseKeyStoreCrypto.deleteKey()
        assertTrue("Key deletion must succeed", deleted)

        // Attempting to load session without the key should fail decryption gracefully and purge storage
        val result = sessionManager.loadSession()
        assertNull("Session loaded after key deletion must fail-closed and return null", result)
        assertFalse("Undecryptable session must be purged after key invalidation", sessionManager.hasPersistedSession())
    }

    @Test
    fun testSessionDeletionPurgesPersistedState() = runTest {
        val originalSession = createTestSession()
        sessionManager.saveSession(originalSession)
        assertTrue(sessionManager.hasPersistedSession())

        // Delete session
        sessionManager.deleteSession()
        assertFalse("Storage must indicate no persisted session after delete", sessionManager.hasPersistedSession())
        assertNull("loadSession must return null after deletion", sessionManager.loadSession())
    }

    @Test
    fun testMalformedJsonInDecryptedDataPurgesStorageAndReturnsNull() = runTest {
        // Encrypt valid AES payload but with invalid JSON content
        val malformedJson = "{ this is not a valid UserSession json string }"
        val encryptedEnvelope = SupabaseKeyStoreCrypto.encryptString(malformedJson)
        assertNotNull(encryptedEnvelope)

        val prefs = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
        prefs.edit().putString(SecureSupabaseSessionManager.KEY_ENCRYPTED_SESSION, encryptedEnvelope).commit()
        assertTrue(sessionManager.hasPersistedSession())

        // Loading should fail deserialization, purge the storage, and return null
        val result = sessionManager.loadSession()
        assertNull("Malformed JSON payload must return null", result)
        assertFalse("Malformed JSON entry must be purged from preferences", sessionManager.hasPersistedSession())
    }
}
