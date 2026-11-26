package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.RimontSupabaseClient
import com.example.data.repository.ISupabaseAuthRepository
import com.example.data.repository.SupabaseAuthRepository
import com.example.data.repository.SupabaseSignOutResult
import com.example.security.session.SecureSupabaseSessionManager
import com.example.security.session.SupabaseKeyStoreCrypto
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

/**
 * Integration tests verifying the integration between RimontSupabaseClient,
 * SecureSupabaseSessionManager, Android Keystore encryption, and SupabaseAuthRepository.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RimontSupabaseClientIntegrationTest {

    private lateinit var context: Context
    private lateinit var sessionManager: SecureSupabaseSessionManager

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val sampleSessionJson = """
        {
            "access_token": "mock_jwt_access_token_secure_abc123",
            "refresh_token": "mock_refresh_token_xyz987",
            "expires_in": 3600,
            "token_type": "bearer",
            "type": "bearer",
            "user": {
                "id": "supabase-user-uuid-9876",
                "aud": "authenticated",
                "role": "authenticated",
                "email": "integration_test@rimontpay.com",
                "created_at": "2026-11-01T00:00:00Z",
                "updated_at": "2026-11-01T00:00:00Z"
            }
        }
    """.trimIndent()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        SupabaseKeyStoreCrypto.ensureKeyExists()
        RimontSupabaseClient.initialize(context)
        RimontSupabaseClient.resetClientForTesting()
        sessionManager = SecureSupabaseSessionManager(context)
        val prefs = context.getSharedPreferences(SecureSupabaseSessionManager.PREFS_FILE_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @After
    fun tearDown() = runTest {
        sessionManager.deleteSession()
        RimontSupabaseClient.resetClientForTesting()
        RimontSupabaseClient.setSessionManagerForTesting(null)
        val prefs = context.getSharedPreferences(SecureSupabaseSessionManager.PREFS_FILE_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @Test
    fun testClientInitializesWithSecureSupabaseSessionManager() {
        val resolvedManager = RimontSupabaseClient.resolveSessionManager()
        assertTrue(
            "Resolved session manager must be SecureSupabaseSessionManager",
            resolvedManager is SecureSupabaseSessionManager
        )

        val clientManager = RimontSupabaseClient.client.auth.sessionManager
        assertTrue(
            "Supabase client auth plugin must be configured with SecureSupabaseSessionManager",
            clientManager is SecureSupabaseSessionManager
        )
    }

    @Test
    fun testClientReturnsSameSingletonInstance() {
        val client1 = RimontSupabaseClient.client
        val client2 = RimontSupabaseClient.client
        assertSame("RimontSupabaseClient.client must return the identical singleton instance", client1, client2)
    }

    @Test
    fun testSimulatedProcessRestartRestoresEncryptedSession() = runTest {
        val sampleSession = json.decodeFromString(UserSession.serializer(), sampleSessionJson)

        // 1. Persist authenticated session
        sessionManager.saveSession(sampleSession)
        assertTrue("Session must be recorded in storage", RimontSupabaseClient.hasPersistedSession())

        // 2. Simulate complete application process termination and restart
        RimontSupabaseClient.resetClientForTesting()

        // 3. New client instance starts up
        val restoredClient = RimontSupabaseClient.client
        val loadedSession = restoredClient.auth.sessionManager.loadSession()

        assertNotNull("Restored client must load persisted session from secure storage", loadedSession)
        assertEquals("User ID must match after process restart", "supabase-user-uuid-9876", loadedSession?.user?.id)
        assertEquals("Access token must match after process restart", "mock_jwt_access_token_secure_abc123", loadedSession?.accessToken)
        assertEquals("Refresh token must match after process restart", "mock_refresh_token_xyz987", loadedSession?.refreshToken)
    }

    @Test
    fun testRefreshedSessionIsPersistedSecurely() = runTest {
        val initialSession = json.decodeFromString(UserSession.serializer(), sampleSessionJson)
        sessionManager.saveSession(initialSession)

        // Simulate session refresh event with updated access and refresh tokens
        val refreshedJson = sampleSessionJson
            .replace("mock_jwt_access_token_secure_abc123", "refreshed_access_token_new_456")
            .replace("mock_refresh_token_xyz987", "refreshed_refresh_token_new_654")

        val refreshedSession = json.decodeFromString(UserSession.serializer(), refreshedJson)

        // Save refreshed session as the SDK does on auto-refresh
        sessionManager.saveSession(refreshedSession)

        // Verify loaded session reflects refreshed tokens
        val loaded = sessionManager.loadSession()
        assertNotNull(loaded)
        assertEquals("refreshed_access_token_new_456", loaded?.accessToken)
        assertEquals("refreshed_refresh_token_new_654", loaded?.refreshToken)

        // Raw preferences must contain ciphertext, NEVER plaintext
        val prefs = context.getSharedPreferences(SecureSupabaseSessionManager.PREFS_FILE_NAME, Context.MODE_PRIVATE)
        val rawStoredPayload = prefs.getString(SecureSupabaseSessionManager.KEY_ENCRYPTED_SESSION, null)
        assertNotNull(rawStoredPayload)
        assertFalse("Ciphertext must not contain plaintext tokens", rawStoredPayload!!.contains("refreshed_access_token_new_456"))
    }

    @Test
    fun testCorruptedPersistedSessionFailsClosedAndPurgesStorage() = runTest {
        // Write corrupted ciphertext directly to SharedPreferences
        val prefs = context.getSharedPreferences(SecureSupabaseSessionManager.PREFS_FILE_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(SecureSupabaseSessionManager.KEY_ENCRYPTED_SESSION, "AQIDBAUGBwgJCgsMDQ4PEA==:corrupted_ciphertext_tampered").commit()

        assertTrue(RimontSupabaseClient.hasPersistedSession())

        // Load through session manager
        val loaded = RimontSupabaseClient.client.auth.sessionManager.loadSession()

        // Strict fail-closed: must be null
        assertNull("Corrupted payload must return null session fail-closed", loaded)

        // Self-healing: corrupted payload must be purged
        assertFalse("Corrupted payload must be purged from SharedPreferences", RimontSupabaseClient.hasPersistedSession())
    }

    @Test
    fun testOfflineSignOutWipesLocalPersistentEncryptedSession() = runTest {
        // Create an offline Supabase client pointing to an unreachable local host
        val offlineClient = io.github.jan.supabase.createSupabaseClient(
            supabaseUrl = "https://unreachable.local.invalid",
            supabaseKey = "mock-offline-key"
        ) {
            install(io.github.jan.supabase.auth.Auth) {
                sessionManager = this@RimontSupabaseClientIntegrationTest.sessionManager
                codeVerifierCache = io.github.jan.supabase.auth.MemoryCodeVerifierCache()
                alwaysAutoRefresh = false
            }
        }

        // 1. Establish persisted session
        val sampleSession = json.decodeFromString(UserSession.serializer(), sampleSessionJson)
        sessionManager.saveSession(sampleSession)
        assertTrue(sessionManager.hasPersistedSession())

        // 2. Establish active in-memory session in offline client
        offlineClient.auth.importSession(sampleSession)
        assertNotNull("Session must be active in client before testing signOut", offlineClient.auth.currentSessionOrNull())

        val repository: ISupabaseAuthRepository = SupabaseAuthRepository(offlineClient)

        // 3. Perform signOutDetailed
        // With an active session, auth.signOut() attempts network revocation against the remote server.
        // Because the host is unreachable, the network request throws an IOException/UnknownHostException.
        val detailedResult = repository.signOutDetailed()

        // Verify it was identified as LocalRevocationOnly due to offline/network failure
        assertTrue(
            "Detailed sign out must report LocalRevocationOnly when network is unreachable",
            detailedResult is SupabaseSignOutResult.LocalRevocationOnly
        )

        // 4. CRITICAL: Verify local persistent storage and in-memory session are completely purged
        assertFalse(
            "Local encrypted session must be wiped from storage even when remote server is unreachable",
            sessionManager.hasPersistedSession()
        )
        assertNull(
            "Session manager loadSession must return null after offline sign out",
            sessionManager.loadSession()
        )
        assertNull(
            "In-memory auth session must be cleared after offline sign out",
            offlineClient.auth.currentSessionOrNull()
        )
    }

    @Test
    fun testSignOutClearsEncryptedStorageViaStandardSignOut() = runTest {
        // 1. Establish persisted session
        val sampleSession = json.decodeFromString(UserSession.serializer(), sampleSessionJson)
        sessionManager.saveSession(sampleSession)
        assertTrue(RimontSupabaseClient.hasPersistedSession())

        val client = RimontSupabaseClient.client
        client.auth.importSession(sampleSession)

        val repository: ISupabaseAuthRepository = SupabaseAuthRepository(client)

        // 2. Call standard signOut()
        repository.signOut()

        // 3. Local session must still be wiped fail-closed
        assertFalse(
            "Standard signOut must purge local encrypted session even when network fails",
            RimontSupabaseClient.hasPersistedSession()
        )
        assertNull(sessionManager.loadSession())
        assertNull(client.auth.currentSessionOrNull())
    }

    @Test
    fun testPostgrestSessionAttachmentAndSignOutPurge() = runTest {
        val client = RimontSupabaseClient.client

        // 1. When unauthenticated, currentSessionOrNull is null
        assertNull("Initial state should have no authenticated session", client.auth.currentSessionOrNull())

        // 2. Import authenticated session
        val sampleSession = json.decodeFromString(UserSession.serializer(), sampleSessionJson)
        client.auth.importSession(sampleSession)

        // 3. Verify session is now active
        val activeSession = client.auth.currentSessionOrNull()
        assertNotNull("Session must be active after import", activeSession)
        assertEquals("supabase-user-uuid-9876", activeSession?.user?.id)

        // 4. Verify postgrest plugin instance is bound to the same client
        assertNotNull("Postgrest plugin must be available on client", client.postgrest)

        // 5. Sign out and verify session is purged immediately
        val repository: ISupabaseAuthRepository = SupabaseAuthRepository(client)
        repository.signOut()

        assertNull("In-memory session must be null after sign out", client.auth.currentSessionOrNull())
        assertFalse("Persisted session must be cleared after sign out", RimontSupabaseClient.hasPersistedSession())
    }
}
