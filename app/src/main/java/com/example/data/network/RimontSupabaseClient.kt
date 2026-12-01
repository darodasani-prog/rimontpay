package com.example.data.network

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.example.BuildConfig
import com.example.security.session.SecureSupabaseSessionManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.realtime
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit

/**
 * Singleton provider for the official Supabase Client configured with hardware-backed
 * encrypted session persistence ([SecureSupabaseSessionManager]) and Ktor OkHttp engine.
 *
 * Security features:
 * - Application-context-only binding: Prevents Activity memory leaks and out-of-lifecycle state.
 * - Hardware-backed AES-256-GCM session encryption via Android Keystore.
 * - Auto-refresh enabled (`alwaysAutoRefresh = true`, `autoLoadFromStorage = true`, `autoSaveToStorage = true`).
 * - OkHttp engine with 25s timeouts and connection retry.
 * - Credential hygiene: Credentials loaded from BuildConfig (.env / Secrets panel).
 */
object RimontSupabaseClient {

    private const val TAG = "RimontSupabaseClient"
    private const val DEFAULT_SUPABASE_URL = "https://idslagsjakkuoapejrtx.supabase.co"

    @Volatile
    private var applicationContext: Context? = null

    @Volatile
    private var testSessionManager: SessionManager? = null

    @Volatile
    private var _client: SupabaseClient? = null

    /**
     * Initializes the Supabase client with the Android [Application] context.
     * Guaranteed to retain only the application context, preventing Activity leaks.
     */
    fun initialize(context: Context) {
        synchronized(this) {
            applicationContext = context.applicationContext
            Log.d(TAG, "RimontSupabaseClient initialized with Application context")
        }
    }

    /**
     * Retrieves the Supabase project URL from BuildConfig, falling back to the configured
     * RimontPay project URL if not overridden.
     */
    fun getSupabaseUrl(): String {
        val url = try {
            BuildConfig.SUPABASE_URL
        } catch (_: Exception) {
            ""
        }
        return if (url.isNullOrBlank() || url.startsWith("placeholder")) {
            DEFAULT_SUPABASE_URL
        } else {
            url
        }
    }

    /**
     * Retrieves the publishable (anon) key from BuildConfig.
     */
    fun getSupabaseAnonKey(): String {
        val key = try {
            BuildConfig.SUPABASE_ANON_KEY
        } catch (_: Exception) {
            ""
        }
        return if (key.isNullOrBlank()) "" else key
    }

    /**
     * Checks if the publishable (anon) key is configured with a non-placeholder value.
     */
    fun isPublishableKeyConfigured(): Boolean {
        val key = getSupabaseAnonKey()
        return key.isNotBlank() && !key.startsWith("placeholder")
    }

    /**
     * Resolves the active [SessionManager].
     * Uses [SecureSupabaseSessionManager] backed by application storage whenever context is available.
     */
    fun resolveSessionManager(): SessionManager {
        testSessionManager?.let { return it }

        val context = resolveApplicationContext()
        return if (context != null) {
            SecureSupabaseSessionManager(context)
        } else {
            Log.w(
                TAG,
                "Application context not initialized before accessing SessionManager. Falling back to MemorySessionManager for non-Android/JVM runtime."
            )
            MemorySessionManager()
        }
    }

    /**
     * Checks whether an encrypted session is currently stored in local persistent storage.
     */
    fun hasPersistedSession(): Boolean {
        val manager = resolveSessionManager()
        return if (manager is SecureSupabaseSessionManager) {
            manager.hasPersistedSession()
        } else {
            false
        }
    }

    /**
     * Singleton instance of [SupabaseClient].
     * Thread-safe double-checked locking ensures client is created only once.
     */
    val client: SupabaseClient
        get() {
            return _client ?: synchronized(this) {
                _client ?: buildClient().also { _client = it }
            }
        }

    /**
     * Accessor for the Auth plugin.
     */
    val auth: Auth
        get() = client.auth

    /**
     * Accessor for the Postgrest plugin.
     * Inherits the active session manager and automatically attaches the authenticated JWT.
     */
    val postgrest: Postgrest
        get() = client.postgrest

    /**
     * Accessor for the Realtime plugin.
     */
    val realtime: Realtime
        get() = client.realtime

    private fun buildClient(): SupabaseClient {
        val url = getSupabaseUrl()
        val key = getSupabaseAnonKey()

        if (!isPublishableKeyConfigured()) {
            Log.w(
                TAG,
                "Supabase Anon Key is not configured in Secrets panel / .env. Network auth requests will fail until supplied."
            )
        }

        val activeSessionManager = resolveSessionManager()

        return createSupabaseClient(
            supabaseUrl = url,
            supabaseKey = key.ifBlank { "dummy-placeholder-key-for-init" }
        ) {
            httpEngine = OkHttp.create {
                config {
                    connectTimeout(25, TimeUnit.SECONDS)
                    readTimeout(25, TimeUnit.SECONDS)
                    writeTimeout(25, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }

            install(Auth) {
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
                autoSaveToStorage = true
                sessionManager = activeSessionManager
                codeVerifierCache = MemoryCodeVerifierCache()
            }

            install(Postgrest)

            install(Realtime)
        }
    }

    private fun resolveApplicationContext(): Context? {
        val frameworkApp = try {
            val activityThreadClass = Class.forName("android.app.ActivityThread")
            val currentApplicationMethod = activityThreadClass.getMethod("currentApplication")
            val app = currentApplicationMethod.invoke(null) as? android.app.Application
            app?.applicationContext
        } catch (_: Exception) {
            null
        }
        return frameworkApp ?: applicationContext
    }

    /**
     * Injects a custom [SessionManager] strictly for testing environments.
     */
    @VisibleForTesting
    fun setSessionManagerForTesting(manager: SessionManager?) {
        synchronized(this) {
            testSessionManager = manager
            _client = null
        }
    }

    /**
     * Resets the singleton client instance, used strictly to simulate process restart in integration tests.
     */
    @VisibleForTesting
    fun resetClientForTesting() {
        synchronized(this) {
            _client = null
            applicationContext = null
        }
    }
}
