package com.example.security

enum class AuthMethodType {
    PHONE_OTP,
    EMAIL_PASSWORD,
    GOOGLE_SIGN_IN,
    BIOMETRIC
}

interface AuthMethod {
    val type: AuthMethodType
}

data class PhoneOtpMethod(val phoneNumber: String, val code: String) : AuthMethod {
    override val type = AuthMethodType.PHONE_OTP
}

data class BiometricMethod(val pin: String) : AuthMethod {
    override val type = AuthMethodType.BIOMETRIC
}

data class AuthSession(
    val userId: String,
    val accessToken: String,
    val refreshToken: String,
    val tokenExpiresAt: Long,
    val authMethodUsed: AuthMethodType
)

sealed class AuthResult<out T> {
    data class Success<out T>(val data: T) : AuthResult<T>()
    data class Error(val exception: Throwable, val message: String) : AuthResult<Nothing>()
}

interface AuthService {
    suspend fun login(method: AuthMethod): AuthResult<AuthSession>
    suspend fun requestOtp(phoneNumber: String): AuthResult<String>
    suspend fun refreshSession(refreshToken: String): AuthResult<AuthSession>
    suspend fun logout(): Boolean
}
