package com.example

import com.example.security.session.SavedAccountProfile
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLockUnitTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun savedAccountProfile_resolvesDisplayNameAndIdentifier() {
        val fullProfile = SavedAccountProfile(
            userId = "usr-123",
            fullName = "Adaeze Okafor",
            email = "adaeze@rimontpay.com",
            phoneNumber = "+2348012345678"
        )
        assertEquals("Adaeze Okafor", fullProfile.displayName)
        assertEquals("adaeze@rimontpay.com", fullProfile.primaryIdentifier)
        assertEquals("AO", fullProfile.resolvedInitials)

        val emailOnlyProfile = SavedAccountProfile(
            userId = "usr-456",
            fullName = "",
            email = "tunde.bello@rimontpay.com"
        )
        assertEquals("tunde.bello", emailOnlyProfile.displayName)
        assertEquals("tunde.bello@rimontpay.com", emailOnlyProfile.primaryIdentifier)
        assertEquals("TU", emailOnlyProfile.resolvedInitials)

        val phoneOnlyProfile = SavedAccountProfile(
            userId = "usr-789",
            fullName = "  ",
            email = "",
            phoneNumber = "+2348099988877"
        )
        assertEquals("+2348099988877", phoneOnlyProfile.displayName)
        assertEquals("+2348099988877", phoneOnlyProfile.primaryIdentifier)
    }

    @Test
    fun computeInitials_handlesSingleMultiAndBlankNames() {
        assertEquals("AO", SavedAccountProfile.computeInitials("Adaeze Okafor"))
        assertEquals("CB", SavedAccountProfile.computeInitials("Chidi Chukwuma Bello"))
        assertEquals("RI", SavedAccountProfile.computeInitials("Rimont"))
        assertEquals("RP", SavedAccountProfile.computeInitials("   "))
    }

    @Test
    fun savedAccountProfile_serializationContainsNoCredentialFields() {
        val profile = SavedAccountProfile(
            userId = "usr-secure-1",
            fullName = "Kemi Adeyemi",
            email = "kemi@rimontpay.com",
            phoneNumber = "+2348011122233",
            avatarInitials = "KA",
            lastSignedInEpochMs = 1764170000000L
        )
        val encoded = json.encodeToString(SavedAccountProfile.serializer(), profile)
        assertFalse(encoded.contains("password", ignoreCase = true))
        assertFalse(encoded.contains("accessToken", ignoreCase = true))
        assertFalse(encoded.contains("refreshToken", ignoreCase = true))
        assertTrue(encoded.contains("Kemi Adeyemi"))

        val decoded = json.decodeFromString(SavedAccountProfile.serializer(), encoded)
        assertEquals(profile, decoded)
    }
}
