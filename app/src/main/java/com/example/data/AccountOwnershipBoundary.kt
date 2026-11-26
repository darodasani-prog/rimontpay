package com.example.data

/**
 * Centralized security boundary enforcing account ownership and data isolation.
 * Validates active Supabase session user IDs and rejects missing, blank,
 * reserved legacy ('legacy_unassigned'), or mismatched identifiers.
 */
object AccountOwnershipBoundary {

    fun validateUserId(userId: String?, authenticatedUserId: String?): String {
        if (authenticatedUserId.isNullOrBlank()) {
            throw SecurityException("Security Violation: No authenticated session found. Missing authenticated user identifier.")
        }
        if (userId.isNullOrBlank()) {
            throw SecurityException("Security Violation: Missing user identifier.")
        }
        if (userId == LEGACY_USER_ID || authenticatedUserId == LEGACY_USER_ID) {
            throw SecurityException("Security Violation: Access to reserved legacy partition ('legacy_unassigned') is strictly prohibited in authenticated application flows.")
        }
        if (userId != authenticatedUserId) {
            throw SecurityException("Security Violation: User ID mismatch ($userId vs authenticated $authenticatedUserId). Account ownership violation detected.")
        }
        return userId
    }

    fun isUserAllowed(userId: String?): Boolean {
        if (userId.isNullOrBlank()) return false
        if (userId == LEGACY_USER_ID) return false
        return true
    }
}
