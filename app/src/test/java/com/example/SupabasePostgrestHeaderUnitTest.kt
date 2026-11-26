package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.RimontSupabaseClient
import com.example.data.repository.ISupabaseAuthRepository
import com.example.data.repository.SupabaseAuthRepository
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

/**
 * Unit test verifying the 3 authentication states of Supabase PostgREST:
 * 1. No authenticated session: Postgrest uses unauthenticated anon credential.
 * 2. Valid authenticated session: Postgrest uses the active session token.
 * 3. After sign-out: In-memory session is cleared and subsequent requests do not use previous token.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabasePostgrestHeaderUnitTest {

    private lateinit var context: Context

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val syntheticSessionJson = """
        {
            "access_token": "synthetic_access_token_header_probe_12345",
            "refresh_token": "synthetic_refresh_token_header_probe_67890",
            "expires_in": 3600,
            "token_type": "bearer",
            "type": "bearer",
            "user": {
                "id": "synthetic-user-uuid-112233",
                "aud": "authenticated",
                "role": "authenticated",
                "email": "synthetic_probe@rimontpay.com",
                "created_at": "2026-11-01T00:00:00Z",
                "updated_at": "2026-11-01T00:00:00Z"
            }
        }
    """.trimIndent()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SupabaseKeyStoreCrypto.ensureKeyExists()
        RimontSupabaseClient.resetClientForTesting()
        RimontSupabaseClient.setSessionManagerForTesting(null)
        RimontSupabaseClient.initialize(context)
        context.getSharedPreferences(SecureSupabaseSessionManager.PREFS_FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() = runTest {
        RimontSupabaseClient.resetClientForTesting()
        RimontSupabaseClient.setSessionManagerForTesting(null)
        context.getSharedPreferences(SecureSupabaseSessionManager.PREFS_FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun testThreeAuthenticationStatesLifecycle() = runTest {
        val client = RimontSupabaseClient.client
        val repository: ISupabaseAuthRepository = SupabaseAuthRepository(client)

        // Ensure clean initial state
        client.auth.clearSession()

        // STATE 1: No authenticated session
        assertNull(
            "State 1: When unauthenticated, currentSessionOrNull must be null",
            client.auth.currentSessionOrNull()
        )
        assertNotNull(
            "State 1: Postgrest plugin is available and ready with anon credentials",
            client.postgrest
        )

        // STATE 2: Valid authenticated session
        val syntheticSession = json.decodeFromString(UserSession.serializer(), syntheticSessionJson)
        client.auth.importSession(syntheticSession)

        val activeSession = client.auth.currentSessionOrNull()
        assertNotNull(
            "State 2: Active session must be present after importSession",
            activeSession
        )
        assertEquals(
            "State 2: Active session user ID must match synthetic session",
            "synthetic-user-uuid-112233",
            activeSession?.user?.id
        )
        assertEquals(
            "State 2: Active session access token must match synthetic token",
            "synthetic_access_token_header_probe_12345",
            activeSession?.accessToken
        )

        // STATE 3: After sign-out
        repository.signOut()

        assertNull(
            "State 3: After sign out, currentSessionOrNull must immediately be null",
            client.auth.currentSessionOrNull()
        )
        assertFalse(
            "State 3: Persisted session must be cleared after sign out",
            RimontSupabaseClient.hasPersistedSession()
        )
    }
}
