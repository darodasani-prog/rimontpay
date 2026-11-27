package com.example.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.util.Log
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.data.repository.SupabaseAuthErrorCode

sealed interface PasskeyPromptResult {
    data class Success(val credentialJson: String) : PasskeyPromptResult
    data object Cancelled : PasskeyPromptResult
    data class Failure(
        val code: SupabaseAuthErrorCode,
        val message: String
    ) : PasskeyPromptResult
}

object PasskeyHelper {

    private const val TAG = "PasskeyHelper"

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    suspend fun signInWithPasskey(
        context: Context,
        requestJson: String
    ): PasskeyPromptResult {
        val activity = context.findActivity()
            ?: return PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = "Unable to launch Passkey prompt without an active screen."
            )

        return try {
            val credentialManager = CredentialManager.create(activity)
            val option = GetPublicKeyCredentialOption(requestJson = requestJson)
            val request = GetCredentialRequest(listOf(option))
            val wrappedContext = MutableContextWrapper(activity)
            val response = credentialManager.getCredential(
                context = wrappedContext,
                request = request
            )

            when (val credential = response.credential) {
                is PublicKeyCredential -> {
                    PasskeyPromptResult.Success(credential.authenticationResponseJson)
                }
                else -> {
                    PasskeyPromptResult.Failure(
                        code = SupabaseAuthErrorCode.UNKNOWN,
                        message = "Unexpected credential type returned by Credential Manager."
                    )
                }
            }
        } catch (_: GetCredentialCancellationException) {
            PasskeyPromptResult.Cancelled
        } catch (_: NoCredentialException) {
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.PASSKEY_NO_CREDENTIAL,
                message = "No saved passkey was found on this device. Sign in with Email & Password first, then register a passkey in Profile & Settings."
            )
        } catch (e: GetCredentialUnsupportedException) {
            Log.w(TAG, "Passkey unsupported on device: ${e.message}")
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = "Passkeys are not supported on this device. Please sign in with Email & Password."
            )
        } catch (e: GetCredentialProviderConfigurationException) {
            Log.w(TAG, "Credential provider configuration missing: ${e.message}")
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = "Credential provider is unavailable on this device. Please sign in with Email & Password."
            )
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Passkey sign-in failed: ${e.type} - ${e.errorMessage}")
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: "Passkey sign-in failed. Please try again or use Email & Password."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception during Passkey sign-in", e)
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = e.localizedMessage ?: "Passkey sign-in failed unexpectedly."
            )
        }
    }

    suspend fun createPasskey(
        context: Context,
        requestJson: String
    ): PasskeyPromptResult {
        val activity = context.findActivity()
            ?: return PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = "Unable to launch Passkey setup without an active screen."
            )

        return try {
            val credentialManager = CredentialManager.create(activity)
            val request = CreatePublicKeyCredentialRequest(requestJson = requestJson)
            val wrappedContext = MutableContextWrapper(activity)
            val response = credentialManager.createCredential(
                context = wrappedContext,
                request = request
            )

            when (response) {
                is CreatePublicKeyCredentialResponse -> {
                    PasskeyPromptResult.Success(response.registrationResponseJson)
                }
                else -> {
                    PasskeyPromptResult.Failure(
                        code = SupabaseAuthErrorCode.UNKNOWN,
                        message = "Unexpected passkey registration response."
                    )
                }
            }
        } catch (_: CreateCredentialCancellationException) {
            PasskeyPromptResult.Cancelled
        } catch (e: CreateCredentialException) {
            Log.e(TAG, "Passkey creation failed: ${e.type} - ${e.errorMessage}")
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: "Unable to create passkey on this device."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected exception during Passkey creation", e)
            PasskeyPromptResult.Failure(
                code = SupabaseAuthErrorCode.UNKNOWN,
                message = e.localizedMessage ?: "Passkey creation failed unexpectedly."
            )
        }
    }
}
