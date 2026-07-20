package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.AppDatabase
import com.example.data.BillerPlan
import com.example.data.repository.RimontRepository
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.security.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class RimontViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application, viewModelScope)
    private val repository = RimontRepository(database)

    // Secure SMS & Auth Services
    private val smsService: SmsService = TwilioSmsService(
        accountSid = try { BuildConfig.TWILIO_ACCOUNT_SID } catch (e: Exception) { "" },
        authToken = try { BuildConfig.TWILIO_AUTH_TOKEN } catch (e: Exception) { "" },
        senderNumber = try { BuildConfig.TWILIO_SENDER_NUMBER } catch (e: Exception) { "" }
    )
    private val authService: AuthService = PhoneOtpAuthService(repository, smsService)

    // Volatile StateFlow for user authentication session lifecycle
    private val _authState = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    init {
        checkExistingSession()
    }

    fun checkExistingSession() {
        viewModelScope.launch {
            val secureAuth = repository.getSecureAuthSnapshot()
            if (secureAuth != null && secureAuth.accessToken.isNotEmpty()) {
                val decryptedAccess = KeyStoreHelper.decrypt(secureAuth.accessToken)
                val decryptedRefresh = KeyStoreHelper.decrypt(secureAuth.refreshToken)
                
                val jwtSecret = try { BuildConfig.JWT_SECRET } catch (e: Exception) { "" }
                val secret = if (jwtSecret.isEmpty() || jwtSecret == "JWT_SECRET_DEFAULT") {
                    "rimontpay_production_grade_secure_jwt_secret_key_123456"
                } else {
                    jwtSecret
                }
                
                val parsed = JwtHelper.verifyAndParse(decryptedAccess, secret)
                if (parsed != null) {
                    val userId = parsed["sub"] as? String ?: ""
                    val phone = parsed["phone"] as? String ?: ""
                    _authState.value = AuthState.Authenticated(
                        AuthSession(
                            userId = userId,
                            accessToken = decryptedAccess,
                            refreshToken = decryptedRefresh,
                            tokenExpiresAt = secureAuth.tokenExpiresAt,
                            authMethodUsed = AuthMethodType.PHONE_OTP
                        )
                    )
                } else {
                    // Try to refresh with refresh token
                    when (val refreshResult = authService.refreshSession(decryptedRefresh)) {
                        is AuthResult.Success -> {
                            _authState.value = AuthState.Authenticated(refreshResult.data)
                        }
                        is AuthResult.Error -> {
                            _authState.value = AuthState.Unauthenticated
                        }
                    }
                }
            } else {
                _authState.value = AuthState.Unauthenticated
            }
        }
    }

    // Flow bindings from database
    val userProfile: StateFlow<UserProfile?> = repository.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val wallet: StateFlow<Wallet?> = repository.wallet
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val transactions: StateFlow<List<TransactionItem>> = repository.allTransactions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // UI state states
    private val _isDarkTheme = MutableStateFlow(true) // Premium dark by default
    val isDarkTheme: StateFlow<Boolean> = _isDarkTheme.asStateFlow()

    private val _showBalance = MutableStateFlow(true)
    val showBalance: StateFlow<Boolean> = _showBalance.asStateFlow()

    // Transaction state holders for receipts & popups
    private val _transactionStatus = MutableStateFlow<TransactionStatus>(TransactionStatus.Idle)
    val transactionStatus: StateFlow<TransactionStatus> = _transactionStatus.asStateFlow()

    fun toggleTheme() {
        _isDarkTheme.value = !_isDarkTheme.value
    }

    fun toggleShowBalance() {
        _showBalance.value = !_showBalance.value
    }

    fun clearTransactionStatus() {
        _transactionStatus.value = TransactionStatus.Idle
    }

    // --- Secure Phase 1 Authentication Flow ---

    fun clearAuthState() {
        _authState.value = AuthState.Unauthenticated
    }

    fun requestOtp(phoneNumber: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Authenticating
            when (val result = authService.requestOtp(phoneNumber)) {
                is AuthResult.Success -> {
                    _authState.value = AuthState.OtpSent(result.data)
                }
                is AuthResult.Error -> {
                    _authState.value = AuthState.Error(result.message)
                }
            }
        }
    }

    fun verifyOtp(phoneNumber: String, code: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Verifying
            val method = PhoneOtpMethod(phoneNumber, code)
            when (val result = authService.login(method)) {
                is AuthResult.Success -> {
                    val profile = repository.getUserProfileSnapshot()
                    if (profile != null && profile.hasCompletedOnboarding) {
                        _authState.value = AuthState.Authenticated(result.data)
                    } else {
                        _authState.value = AuthState.ProfileSetupRequired(phoneNumber)
                    }
                }
                is AuthResult.Error -> {
                    _authState.value = AuthState.Error(result.message)
                }
            }
        }
    }

    fun completeProfile(fullName: String, phoneNumber: String, email: String, securityPin: String) {
        viewModelScope.launch {
            val encryptedPin = KeyStoreHelper.encrypt(securityPin)
            
            val currentProfile = repository.getUserProfileSnapshot() ?: UserProfile()
            val updated = currentProfile.copy(
                fullName = fullName,
                phoneNumber = phoneNumber,
                email = email,
                hasCompletedOnboarding = true,
                referralCode = "RIMONT-${fullName.take(3).uppercase()}${(1000..9999).random()}"
            )
            repository.saveUserProfile(updated)

            val secureAuth = repository.getSecureAuthSnapshot()
            if (secureAuth != null) {
                val updatedAuth = secureAuth.copy(
                    encryptedPin = encryptedPin
                )
                repository.saveSecureAuth(updatedAuth)
            }

            _authState.value = AuthState.BiometricSetupRequired
        }
    }

    fun completeBiometricSetup(enabled: Boolean) {
        viewModelScope.launch {
            val profile = repository.getUserProfileSnapshot() ?: return@launch
            repository.updateBiometrics(enabled, profile)
            
            val secureAuth = repository.getSecureAuthSnapshot()
            if (secureAuth != null) {
                val decAccess = KeyStoreHelper.decrypt(secureAuth.accessToken)
                val decRefresh = KeyStoreHelper.decrypt(secureAuth.refreshToken)
                _authState.value = AuthState.Authenticated(
                    AuthSession(
                        userId = "user_id",
                        accessToken = decAccess,
                        refreshToken = decRefresh,
                        tokenExpiresAt = secureAuth.tokenExpiresAt,
                        authMethodUsed = AuthMethodType.PHONE_OTP
                    )
                )
            } else {
                _authState.value = AuthState.Unauthenticated
            }
        }
    }

    fun setBiometricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val profile = repository.getUserProfileSnapshot() ?: return@launch
            repository.updateBiometrics(enabled, profile)
        }
    }

    fun logout() {
        viewModelScope.launch {
            authService.logout()
            _authState.value = AuthState.Unauthenticated
        }
    }

    // KYC BVN & NIN verify
    fun verifyKyc(bvn: String, nin: String) {
        viewModelScope.launch {
            val currentProfile = userProfile.value ?: return@launch
            val updated = currentProfile.copy(
                bvn = bvn,
                nin = nin,
                kycVerified = true
            )
            repository.saveUserProfile(updated)
        }
    }

    // Fund wallet
    fun fundWallet(amount: Double) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val ref = "RP-FLD-${UUID.randomUUID().toString().substring(0, 10).uppercase()}"
            val success = repository.fundWallet(amount, ref)
            if (success) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "FUND_WALLET",
                    amount = amount,
                    title = "Wallet Funded Successfully",
                    description = "Your RimontPay wallet has been credited with ₦${String.format("%,.2f", amount)}",
                    reference = ref
                )
            } else {
                _transactionStatus.value = TransactionStatus.Error("Failed to fund wallet")
            }
        }
    }

    // Transfer money
    fun transferMoney(
        amount: Double,
        recipientName: String,
        recipientDetail: String,
        type: String,
        description: String
    ) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val result = repository.performTransfer(
                amount, recipientName, recipientDetail, type, description
            )
            if (result.first) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "TRANSFER",
                    amount = amount,
                    title = "Transfer Successful",
                    description = "₦${String.format("%,.2f", amount)} successfully sent to $recipientName ($recipientDetail)",
                    reference = result.second
                )
            } else {
                _transactionStatus.value = TransactionStatus.Error(result.second)
            }
        }
    }

    // Buy Airtime
    fun purchaseAirtime(amount: Double, phone: String, network: String) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val result = repository.purchaseAirtime(amount, phone, network)
            if (result.first) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "AIRTIME",
                    amount = amount,
                    title = "Airtime Purchase Successful",
                    description = "₦${String.format("%,.2f", amount)} $network airtime sent to $phone. You earned 2% cashback!",
                    reference = result.second
                )
            } else {
                _transactionStatus.value = TransactionStatus.Error(result.second)
            }
        }
    }

    // Buy Data Bundle
    fun purchaseData(plan: BillerPlan, phone: String) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val result = repository.purchaseDataBundle(plan, phone)
            if (result.first) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "DATA",
                    amount = plan.price,
                    title = "Data Purchase Successful",
                    description = "${plan.planName} sent to $phone. You earned 2% cashback!",
                    reference = result.second
                )
            } else {
                _transactionStatus.value = TransactionStatus.Error(result.second)
            }
        }
    }

    // Pay Electricity Bill
    fun payElectricity(provider: String, meterNumber: String, amount: Double) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val res = repository.purchaseElectricity(provider, meterNumber, amount)
            if (res.first) {
                val ref = res.second.first
                val token = res.second.second
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "ELECTRICITY",
                    amount = amount,
                    title = "Electricity Payment Successful",
                    description = "Bill payment of ₦${String.format("%,.2f", amount)} processed for $provider meter $meterNumber.",
                    reference = ref,
                    token = token
                )
            } else {
                _transactionStatus.value = TransactionStatus.Error(res.second.first)
            }
        }
    }

    // Buy Cable TV
    fun purchaseCable(plan: BillerPlan, smartcard: String) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val result = repository.purchaseCableTV(plan, smartcard)
            if (result.first) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "CABLE",
                    amount = plan.price,
                    title = "Cable TV Payment Successful",
                    description = "Subscription plan ${plan.planName} has been activated for card $smartcard.",
                    reference = result.second
                )
            } else {
                _transactionStatus.value = TransactionStatus.Error(result.second)
            }
        }
    }

    // Retrieve biller plans dynamically (Airtime/Data/Cable)
    fun getBillerPlans(type: String): Flow<List<BillerPlan>> {
        return repository.getBillerPlans(type)
    }
}

sealed class AuthState {
    object Unauthenticated : AuthState()
    object Authenticating : AuthState()
    data class OtpSent(val message: String) : AuthState()
    object Verifying : AuthState()
    data class ProfileSetupRequired(val phoneNumber: String) : AuthState()
    object BiometricSetupRequired : AuthState()
    data class Authenticated(val session: AuthSession) : AuthState()
    data class Error(val message: String) : AuthState()
}

sealed class TransactionStatus {
    object Idle : TransactionStatus()
    object Loading : TransactionStatus()
    data class Success(
        val id: String,
        val type: String,
        val amount: Double,
        val title: String,
        val description: String,
        val reference: String,
        val token: String? = null
    ) : TransactionStatus()
    data class Error(val message: String) : TransactionStatus()
}
