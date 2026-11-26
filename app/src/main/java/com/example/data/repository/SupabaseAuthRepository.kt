package com.example.data.repository

import android.util.Log
import com.example.data.network.RimontSupabaseClient
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.OTP
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Domain representation of an authenticated Supabase user session.
 * Protects sensitive session tokens from being exposed in logs or string conversions.
 */
data class SupabaseUserSession(
    val userId: String,
    val email: String?,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val isEmailConfirmed: Boolean,
    val phone: String? = null,
    val isPhoneConfirmed: Boolean = false
) {
    override fun toString(): String {
        return "SupabaseUserSession(userId='$userId', email='$email', isEmailConfirmed=$isEmailConfirmed, isPhoneConfirmed=$isPhoneConfirmed, expiresAtEpochSeconds=$expiresAtEpochSeconds, tokens=[PROTECTED])"
    }
}

/**
 * Error classifications for Supabase Authentication operations.
 */
enum class SupabaseAuthErrorCode {
    NETWORK_ERROR,
    INVALID_CREDENTIALS,
    USER_NOT_FOUND,
    USER_ALREADY_EXISTS,
    EMAIL_NOT_CONFIRMED,
    EXPIRED_OTP,
    INVALID_OTP,
    RATE_LIMITED,
    WEAK_PASSWORD,
    SESSION_EXPIRED,
    PHONE_PROVIDER_DISABLED,
    SMS_DELIVERY_UNAVAILABLE,
    UNKNOWN
}

/**
 * Result wrapper for Supabase authentication requests.
 */
sealed class SupabaseAuthResult<out T> {
    data class Authenticated<out T>(val session: T) : SupabaseAuthResult<T>()
    data class EmailConfirmationRequired(val userId: String, val email: String) : SupabaseAuthResult<Nothing>()
    data class OtpSent(val email: String = "", val message: String, val phone: String = "") : SupabaseAuthResult<Nothing>()
    data class Error(val code: SupabaseAuthErrorCode, val message: String, val cause: Throwable? = null) : SupabaseAuthResult<Nothing>()
}

/**
 * Detailed outcome of a sign-out attempt, distinguishing full server revocation
 * from offline local-only session wipe.
 */
sealed class SupabaseSignOutResult {
    /** Both server-side token revocation and local persistent session wipe succeeded. */
    object ServerAndLocalRevocation : SupabaseSignOutResult()

    /**
     * Server revocation failed or was unreachable (e.g. device is offline), but local persistent
     * session storage was safely purged fail-closed.
     */
    data class LocalRevocationOnly(val error: Throwable) : SupabaseSignOutResult()
}

/**
 * Contract for Supabase Authentication operations in RimontPay.
 */
interface ISupabaseAuthRepository {
    val sessionStatus: StateFlow<SessionStatus>
    fun getCurrentSession(): SupabaseUserSession?
    fun getCurrentUser(): UserInfo?
    suspend fun signUpWithEmail(email: String, password: String): SupabaseAuthResult<SupabaseUserSession>
    suspend fun signInWithEmail(email: String, password: String): SupabaseAuthResult<SupabaseUserSession>
    suspend fun requestEmailOtp(email: String, createUser: Boolean = false): SupabaseAuthResult<Unit>
    suspend fun verifyEmailOtp(email: String, token: String, otpType: OtpType.Email = OtpType.Email.EMAIL): SupabaseAuthResult<SupabaseUserSession>
    suspend fun requestPhoneOtp(phone: String, createUser: Boolean = true): SupabaseAuthResult<Unit>
    suspend fun verifyPhoneOtp(phone: String, token: String, otpType: OtpType.Phone = OtpType.Phone.SMS): SupabaseAuthResult<SupabaseUserSession>
    suspend fun signOut(): Result<Unit>
    suspend fun signOutDetailed(): SupabaseSignOutResult
    suspend fun refreshSession(): SupabaseAuthResult<SupabaseUserSession>
}

/**
 * Production implementation of [ISupabaseAuthRepository] leveraging [RimontSupabaseClient].
 *
 * Configured with hardware-backed encrypted session persistence via [com.example.security.session.SecureSupabaseSessionManager],
 * ensuring sessions survive process termination while remaining secure against tampering and data exposure.
 */
class SupabaseAuthRepository(
    private val supabaseClient: SupabaseClient = RimontSupabaseClient.client
) : ISupabaseAuthRepository {

    companion object {
        const val MIN_PASSWORD_LENGTH = 12
        const val EMAIL_OTP_LENGTH = 8
        const val PHONE_OTP_LENGTH = 6

        private val E164_REGEX = Regex("^\\+[1-9]\\d{7,14}$")
        private val NG_LOCAL_REGEX = Regex("^0[789][01]\\d{8}$")

        fun normalizePhoneE164(rawPhone: String): String? {
            val compact = rawPhone.trim().replace(Regex("[\\s\\-().]"), "")
            return when {
                E164_REGEX.matches(compact) -> compact
                NG_LOCAL_REGEX.matches(compact) -> "+234${compact.substring(1)}"
                else -> null
            }
        }
    }

    private val auth: Auth
        get() = supabaseClient.auth

    override val sessionStatus: StateFlow<SessionStatus>
        get() = auth.sessionStatus

    override fun getCurrentSession(): SupabaseUserSession? {
        return auth.currentSessionOrNull()?.toSupabaseUserSession()
    }

    override fun getCurrentUser(): UserInfo? {
        return auth.currentUserOrNull()
    }

    override suspend fun signUpWithEmail(
        email: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> = withContext(Dispatchers.IO) {
        val sanitizedEmail = email.trim()
        if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Please enter a valid email address."
            )
        }
        if (password.length < MIN_PASSWORD_LENGTH) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.WEAK_PASSWORD,
                message = "Password must be at least $MIN_PASSWORD_LENGTH characters long."
            )
        }

        try {
            Log.d("SupabaseAuthRepo", "Initiating sign up with email")
            val userInfo = auth.signUpWith(Email) {
                this.email = sanitizedEmail
                this.password = password
            }

            // Check if email confirmation is required by Supabase project configuration
            val isConfirmed = userInfo?.emailConfirmedAt != null || userInfo?.confirmedAt != null
            val session = auth.currentSessionOrNull()

            if (!isConfirmed || session == null) {
                // Email confirmation is required by backend policy before authenticating
                val userId = userInfo?.id ?: session?.user?.id ?: ""
                val userEmail = userInfo?.email ?: session?.user?.email ?: sanitizedEmail
                Log.i("SupabaseAuthRepo", "Sign up successful: email confirmation required for user $userId")
                SupabaseAuthResult.EmailConfirmationRequired(
                    userId = userId,
                    email = userEmail
                )
            } else {
                val userId = userInfo?.id ?: session.user?.id ?: ""
                Log.i("SupabaseAuthRepo", "Sign up auto-confirmed; session established for user $userId")
                SupabaseAuthResult.Authenticated(session.toSupabaseUserSession())
            }
        } catch (e: Exception) {
            mapExceptionToResult(e, "Sign up failed")
        }
    }

    override suspend fun signInWithEmail(
        email: String,
        password: String
    ): SupabaseAuthResult<SupabaseUserSession> = withContext(Dispatchers.IO) {
        val sanitizedEmail = email.trim()
        if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Please enter a valid email address."
            )
        }
        if (password.isBlank()) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Password cannot be blank."
            )
        }

        try {
            Log.d("SupabaseAuthRepo", "Initiating sign in with email")
            auth.signInWith(Email) {
                this.email = sanitizedEmail
                this.password = password
            }

            val session = auth.currentSessionOrNull()
            if (session != null) {
                Log.i("SupabaseAuthRepo", "Sign in successful for user ${session.user?.id}")
                SupabaseAuthResult.Authenticated(session.toSupabaseUserSession())
            } else {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.UNKNOWN,
                    message = "Login completed but no session was returned by server."
                )
            }
        } catch (e: Exception) {
            mapExceptionToResult(e, "Sign in failed")
        }
    }

    override suspend fun requestEmailOtp(
        email: String,
        createUser: Boolean
    ): SupabaseAuthResult<Unit> = withContext(Dispatchers.IO) {
        val sanitizedEmail = email.trim()
        if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Please enter a valid email address."
            )
        }

        try {
            Log.d("SupabaseAuthRepo", "Requesting email OTP")
            auth.signInWith(OTP) {
                this.email = sanitizedEmail
                this.createUser = createUser
            }
            SupabaseAuthResult.OtpSent(
                email = sanitizedEmail,
                message = "Verification code sent to email."
            )
        } catch (e: Exception) {
            mapExceptionToResult(e, "Failed to request email OTP")
        }
    }

    override suspend fun verifyEmailOtp(
        email: String,
        token: String,
        otpType: OtpType.Email
    ): SupabaseAuthResult<SupabaseUserSession> = withContext(Dispatchers.IO) {
        val sanitizedEmail = email.trim()
        val sanitizedToken = token.trim()

        if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Please enter a valid email address."
            )
        }

        if (sanitizedToken.length != EMAIL_OTP_LENGTH || !sanitizedToken.all { it.isDigit() }) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_OTP,
                message = "Verification code must be exactly $EMAIL_OTP_LENGTH digits."
            )
        }

        try {
            Log.d("SupabaseAuthRepo", "Verifying email OTP")
            auth.verifyEmailOtp(
                type = otpType,
                email = sanitizedEmail,
                token = sanitizedToken
            )

            val session = auth.currentSessionOrNull()
            if (session != null) {
                Log.i("SupabaseAuthRepo", "Email OTP verified; session established for user ${session.user?.id}")
                SupabaseAuthResult.Authenticated(session.toSupabaseUserSession())
            } else {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.UNKNOWN,
                    message = "OTP verification succeeded, but session could not be established."
                )
            }
        } catch (e: Exception) {
            mapExceptionToResult(e, "Email OTP verification failed")
        }
    }

    override suspend fun requestPhoneOtp(
        phone: String,
        createUser: Boolean
    ): SupabaseAuthResult<Unit> = withContext(Dispatchers.IO) {
        val normalizedPhone = normalizePhoneE164(phone)
            ?: return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Please enter a valid phone number (e.g. +2348012345678 or 08012345678)."
            )

        try {
            Log.d("SupabaseAuthRepo", "Requesting phone OTP via Supabase Auth")
            auth.signInWith(OTP) {
                this.phone = normalizedPhone
                this.createUser = createUser
            }
            SupabaseAuthResult.OtpSent(
                message = "Verification code sent via SMS.",
                phone = normalizedPhone
            )
        } catch (e: Exception) {
            mapExceptionToResult(e, "Failed to request phone OTP")
        }
    }

    override suspend fun verifyPhoneOtp(
        phone: String,
        token: String,
        otpType: OtpType.Phone
    ): SupabaseAuthResult<SupabaseUserSession> = withContext(Dispatchers.IO) {
        val normalizedPhone = normalizePhoneE164(phone)
            ?: return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_CREDENTIALS,
                message = "Please enter a valid phone number (e.g. +2348012345678 or 08012345678)."
            )

        val sanitizedToken = token.trim()
        if (sanitizedToken.length != PHONE_OTP_LENGTH || !sanitizedToken.all { it.isDigit() }) {
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.INVALID_OTP,
                message = "Verification code must be exactly $PHONE_OTP_LENGTH digits."
            )
        }

        try {
            Log.d("SupabaseAuthRepo", "Verifying phone OTP via Supabase Auth")
            auth.verifyPhoneOtp(
                type = otpType,
                phone = normalizedPhone,
                token = sanitizedToken
            )

            val session = auth.currentSessionOrNull()
            if (session != null) {
                Log.i("SupabaseAuthRepo", "Phone OTP verified; session established for user ${session.user?.id}")
                var lastRpcError: Exception? = null
                for (attempt in 1..2) {
                    try {
                        supabaseClient.postgrest.rpc("update_phone_number_verified")
                        lastRpcError = null
                        break
                    } catch (rpcError: Exception) {
                        lastRpcError = rpcError
                        Log.w(
                            "SupabaseAuthRepo",
                            "update_phone_number_verified RPC failed on attempt $attempt: ${rpcError.message}"
                        )
                        if (attempt < 2) {
                            delay(250L)
                        }
                    }
                }
                if (lastRpcError != null) {
                    try {
                        auth.signOut()
                    } catch (_: Exception) {
                        try {
                            auth.clearSession()
                        } catch (_: Exception) {}
                        try {
                            auth.sessionManager.deleteSession()
                        } catch (_: Exception) {}
                    }
                    return@withContext SupabaseAuthResult.Error(
                        code = if (lastRpcError is IOException || lastRpcError is HttpRequestTimeoutException) {
                            SupabaseAuthErrorCode.NETWORK_ERROR
                        } else {
                            SupabaseAuthErrorCode.UNKNOWN
                        },
                        message = "Phone OTP verified, but syncing your verified phone number to your profile failed. Please try again.",
                        cause = lastRpcError
                    )
                }
                SupabaseAuthResult.Authenticated(session.toSupabaseUserSession())
            } else {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.UNKNOWN,
                    message = "OTP verification succeeded, but session could not be established."
                )
            }
        } catch (e: Exception) {
            mapExceptionToResult(e, "Phone OTP verification failed")
        }
    }

    override suspend fun signOut(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            Log.d("SupabaseAuthRepo", "Signing out of Supabase session")
            auth.signOut()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w("SupabaseAuthRepo", "Server-side sign out failed (offline/error), clearing local session fail-closed: ${e.message}")
            try {
                auth.clearSession()
            } catch (clearErr: Exception) {
                Log.e("SupabaseAuthRepo", "Error clearing local auth session via SDK", clearErr)
            }
            try {
                auth.sessionManager.deleteSession()
            } catch (_: Exception) {}

            Result.failure(e)
        }
    }

    override suspend fun signOutDetailed(): SupabaseSignOutResult = withContext(Dispatchers.IO) {
        try {
            Log.d("SupabaseAuthRepo", "Signing out of Supabase session with full server revocation")
            auth.signOut()
            SupabaseSignOutResult.ServerAndLocalRevocation
        } catch (e: Exception) {
            Log.w("SupabaseAuthRepo", "Server sign-out failed; enforcing local-only session wipe: ${e.message}")
            try {
                auth.clearSession()
            } catch (clearErr: Exception) {
                Log.e("SupabaseAuthRepo", "Error clearing local auth session via SDK", clearErr)
            }
            try {
                auth.sessionManager.deleteSession()
            } catch (_: Exception) {}

            SupabaseSignOutResult.LocalRevocationOnly(e)
        }
    }

    override suspend fun refreshSession(): SupabaseAuthResult<SupabaseUserSession> = withContext(Dispatchers.IO) {
        val currentSession = auth.currentSessionOrNull()
        if (currentSession == null || currentSession.refreshToken.isBlank()) {
            Log.d("SupabaseAuthRepo", "No active session or refresh token found; skipping refresh.")
            return@withContext SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.SESSION_EXPIRED,
                message = "No active session to refresh."
            )
        }

        try {
            Log.d("SupabaseAuthRepo", "Refreshing Supabase session")
            auth.refreshCurrentSession()
            val session = auth.currentSessionOrNull()
            if (session != null) {
                SupabaseAuthResult.Authenticated(session.toSupabaseUserSession())
            } else {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.SESSION_EXPIRED,
                    message = "Session expired. Please sign in again."
                )
            }
        } catch (e: Exception) {
            mapExceptionToResult(e, "Session refresh failed")
        }
    }

    private fun <T> mapExceptionToResult(e: Exception, contextMsg: String): SupabaseAuthResult<T> {
        val errorMsg = e.message ?: ""
        if (errorMsg.contains("No refresh token", ignoreCase = true) ||
            errorMsg.contains("No session found", ignoreCase = true)) {
            Log.d("SupabaseAuthRepo", "$contextMsg: No active session or refresh token found.")
            return SupabaseAuthResult.Error(
                code = SupabaseAuthErrorCode.SESSION_EXPIRED,
                message = "No active session found.",
                cause = e
            )
        }

        Log.e("SupabaseAuthRepo", "$contextMsg: ${e.message}")

        return when (e) {
            is AuthRestException -> {
                val code = when (e.errorCode) {
                    AuthErrorCode.InvalidCredentials -> SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    AuthErrorCode.EmailNotConfirmed -> SupabaseAuthErrorCode.EMAIL_NOT_CONFIRMED
                    AuthErrorCode.UserNotFound -> SupabaseAuthErrorCode.USER_NOT_FOUND
                    AuthErrorCode.UserAlreadyExists, AuthErrorCode.EmailExists -> SupabaseAuthErrorCode.USER_ALREADY_EXISTS
                    AuthErrorCode.OtpExpired -> SupabaseAuthErrorCode.EXPIRED_OTP
                    AuthErrorCode.OverEmailSendRateLimit, AuthErrorCode.OverSmsSendRateLimit, AuthErrorCode.OverRequestRateLimit -> SupabaseAuthErrorCode.RATE_LIMITED
                    AuthErrorCode.WeakPassword -> SupabaseAuthErrorCode.WEAK_PASSWORD
                    AuthErrorCode.SessionExpired -> SupabaseAuthErrorCode.SESSION_EXPIRED
                    else -> {
                        val msg = e.errorDescription.lowercase()
                        val err = e.error.lowercase()
                        if (err.contains("phone_provider_disabled") || msg.contains("phone_provider_disabled") || msg.contains("unsupported phone provider")) {
                            SupabaseAuthErrorCode.PHONE_PROVIDER_DISABLED
                        } else if (err.contains("sms_send_failed") || msg.contains("sms_send_failed") || msg.contains("twilio.com/docs/errors/20003") || (msg.contains("auth account") && msg.contains("does not exist"))) {
                            SupabaseAuthErrorCode.SMS_DELIVERY_UNAVAILABLE
                        } else if (msg.contains("invalid") && (msg.contains("grant") || msg.contains("credentials"))) {
                            SupabaseAuthErrorCode.INVALID_CREDENTIALS
                        } else if (msg.contains("not confirmed") || msg.contains("confirm your email")) {
                            SupabaseAuthErrorCode.EMAIL_NOT_CONFIRMED
                        } else if (msg.contains("expired")) {
                            SupabaseAuthErrorCode.EXPIRED_OTP
                        } else if (msg.contains("token") && msg.contains("invalid")) {
                            SupabaseAuthErrorCode.INVALID_OTP
                        } else {
                            SupabaseAuthErrorCode.UNKNOWN
                        }
                    }
                }
                val friendlyMessage = when (code) {
                    SupabaseAuthErrorCode.PHONE_PROVIDER_DISABLED ->
                        "Phone SMS sign-in is disabled on the backend server. Please sign in with Email & Password or Email Code instead."
                    SupabaseAuthErrorCode.SMS_DELIVERY_UNAVAILABLE ->
                        "SMS delivery failed because the backend SMS gateway credentials are not configured yet. Please sign in with Email & Password or Email Code instead."
                    else -> e.errorDescription.ifBlank { e.message ?: "Authentication failed" }
                }
                SupabaseAuthResult.Error(
                    code = code,
                    message = friendlyMessage,
                    cause = e
                )
            }
            is UnknownHostException, is ConnectException, is SocketTimeoutException, is HttpRequestTimeoutException -> {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.NETWORK_ERROR,
                    message = "Network connection failed. Please check your internet connection.",
                    cause = e
                )
            }
            is IOException -> {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.NETWORK_ERROR,
                    message = "Network error communicating with authentication service.",
                    cause = e
                )
            }
            else -> {
                SupabaseAuthResult.Error(
                    code = SupabaseAuthErrorCode.UNKNOWN,
                    message = e.localizedMessage ?: "An unexpected authentication error occurred.",
                    cause = e
                )
            }
        }
    }
}

/**
 * Extension to convert Supabase SDK UserSession to application's domain SupabaseUserSession.
 */
private fun UserSession.toSupabaseUserSession(): SupabaseUserSession {
    val emailConfirmed = user?.emailConfirmedAt != null || user?.confirmedAt != null
    val phoneConfirmed = user?.phoneConfirmedAt != null || user?.confirmedAt != null
    val expiresSec = try {
        expiresAt.epochSeconds
    } catch (_: Exception) {
        System.currentTimeMillis() / 1000 + expiresIn
    }

    return SupabaseUserSession(
        userId = user?.id ?: "",
        email = user?.email,
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = expiresSec,
        isEmailConfirmed = emailConfirmed,
        phone = user?.phone,
        isPhoneConfirmed = phoneConfirmed
    )
}
