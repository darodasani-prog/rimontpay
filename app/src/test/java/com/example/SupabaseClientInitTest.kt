package com.example

import com.example.data.network.RimontSupabaseClient
import io.github.jan.supabase.auth.Auth
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseClientInitTest {

    @Test
    fun testSupabaseUrlConfigured() {
        val url = RimontSupabaseClient.getSupabaseUrl()
        assertEquals("https://idslagsjakkuoapejrtx.supabase.co", url)
    }

    @Test
    fun testSupabaseClientInitializesWithoutCrashing() {
        // Assert client instance initializes cleanly with Ktor OkHttp engine
        val client = RimontSupabaseClient.client
        assertNotNull("SupabaseClient instance should not be null", client)

        // Assert Auth plugin is installed and accessible
        val auth = RimontSupabaseClient.auth
        assertNotNull("Auth plugin should be installed", auth)

        // Assert Postgrest plugin is installed and accessible
        val postgrest = RimontSupabaseClient.postgrest
        assertNotNull("Postgrest plugin should be installed", postgrest)
    }

    @Test
    fun testPublishableKeyIsConfigured() {
        val url = RimontSupabaseClient.getSupabaseUrl()
        assertEquals("https://idslagsjakkuoapejrtx.supabase.co", url)

        val isConfigured = RimontSupabaseClient.isPublishableKeyConfigured()
        assertTrue("RimontSupabaseClient.isPublishableKeyConfigured() must return true", isConfigured)

        val key = RimontSupabaseClient.getSupabaseAnonKey()
        assertNotNull("Supabase anon key should not be null", key)
        assertTrue("Supabase anon key must not be blank", key.isNotBlank())
        assertFalse("Supabase anon key must not contain placeholder", key.lowercase().contains("placeholder"))
    }
}
