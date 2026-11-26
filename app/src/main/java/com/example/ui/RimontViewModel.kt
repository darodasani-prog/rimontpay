package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.BillerPlan
import com.example.data.NotificationItem
import com.example.data.NotificationPreferences
import com.example.data.repository.AirtimePurchaseResponse
import com.example.data.repository.BankWithdrawalResponse
import com.example.data.repository.DataPlanVariation
import com.example.data.repository.FlutterwaveCheckoutSession
import com.example.data.repository.ISupabaseAuthRepository
import com.example.data.repository.RimontRepository
import com.example.data.repository.SupabaseAuthErrorCode
import com.example.data.repository.SupabaseAuthRepository
import com.example.data.repository.SupabaseAuthResult
import com.example.data.repository.SupabaseLedgerRepository
import com.example.data.repository.SupabaseUserSession
import com.example.data.repository.TransferRecipientDto
import com.example.data.repository.VirtualAccountResponse
import com.example.data.repository.VtuCheckoutResponse
import com.example.data.repository.VtuOrderRecord
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.data.network.FlutterwavePaymentData
import com.example.data.network.RimontSupabaseClient
import com.example.security.KeyStoreHelper
import com.example.util.NotificationHelper
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.UUID

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RimontViewModel @JvmOverloads constructor(
    application: Application,
    private val supabaseAuthRepository: ISupabaseAuthRepository = SupabaseAuthRepository()
) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application, viewModelScope)
    private val repository = RimontRepository(database)
    private val supabaseLedgerRepository = SupabaseLedgerRepository(database)

    // Mutex to guard against concurrent or duplicate authentication submissions
    private val authMutex = Mutex()
    private val transferMutex = Mutex()
    private val fundingMutex = Mutex()
    private val virtualAccountMutex = Mutex()
    private val bankWithdrawalMutex = Mutex()
    private val airtimeMutex = Mutex()
    private val vtuCheckoutMutex = Mutex()
    private var pendingP2pTransferSignature: String? = null
    private var pendingP2pIdempotencyKey: String? = null

    // Volatile StateFlow for user authentication session lifecycle
    private val _authState = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    /**
     * Whether an authenticated, active Supabase session is held in memory.
     * Supabase session state is the sole authority for account authentication.
     */
    val isSupabaseAuthenticated: Boolean
        get() = (_authState.value as? AuthState.Authenticated)?.supabaseSession != null

    val currentSupabaseSession: SupabaseUserSession?
        get() = (_authState.value as? AuthState.Authenticated)?.supabaseSession

    // Indicates whether initial session restoration / validation is in progress
    private val _isSessionRestoring = MutableStateFlow<Boolean>(true)
    val isSessionRestoring: StateFlow<Boolean> = _isSessionRestoring.asStateFlow()

    /**
     * Verifies whether the active Supabase account owns the local Room profile and wallet records.
     * Until Room entities are bound to supabaseUserId, ownership cannot be established,
     * and access to legacy financial records is denied to prevent cross-account exposure.
     */
    fun isProfileOwnershipVerified(session: SupabaseUserSession?): Boolean {
        if (session == null || session.userId.isBlank()) return false
        if (session.userId == com.example.data.LEGACY_USER_ID) return false
        val profile = userProfile.value
        val currentWallet = wallet.value
        return profile?.userId == session.userId &&
            currentWallet?.userId == session.userId &&
            currentWallet.isAuthoritative
    }

    val isCurrentAccountBoundToProfile: Boolean
        get() = isProfileOwnershipVerified(currentSupabaseSession)

    // Direct Pay-Per-Transaction VTU & Data Bundles (declared before init{} to avoid null initialization order issues)
    private val _dataPlans = MutableStateFlow<List<DataPlanVariation>>(emptyList())
    val dataPlans: StateFlow<List<DataPlanVariation>> = _dataPlans.asStateFlow()

    private val _isLoadingPlans = MutableStateFlow(false)
    val isLoadingPlans: StateFlow<Boolean> = _isLoadingPlans.asStateFlow()

    private val _dataPlansError = MutableStateFlow<String?>(null)
    val dataPlansError: StateFlow<String?> = _dataPlansError.asStateFlow()

    private val _vtuCheckoutState = MutableStateFlow<VtuCheckoutState>(VtuCheckoutState.Idle)
    val vtuCheckoutState: StateFlow<VtuCheckoutState> = _vtuCheckoutState.asStateFlow()

    private val _vtuOrders = MutableStateFlow<List<VtuOrderRecord>>(emptyList())
    val vtuOrders: StateFlow<List<VtuOrderRecord>> = _vtuOrders.asStateFlow()

    private val _isSimulatingVtuPayment = MutableStateFlow(false)
    val isSimulatingVtuPayment: StateFlow<Boolean> = _isSimulatingVtuPayment.asStateFlow()

    private val _virtualAccountState = MutableStateFlow<VirtualAccountState>(VirtualAccountState.Idle)
    val virtualAccountState: StateFlow<VirtualAccountState> = _virtualAccountState.asStateFlow()

    private var vtuPollingJob: kotlinx.coroutines.Job? = null
    private var fetchPlansJob: kotlinx.coroutines.Job? = null

    init {
        checkExistingSession()
        purgeFakeInitialBalance()
        viewModelScope.launch {
            repository.ensureBillerPlansSeeded()
        }
        viewModelScope.launch {
            var lastSyncedUserId: String? = null
            var syncJob: kotlinx.coroutines.Job? = null
            authState.collect { state ->
                val session = (state as? AuthState.Authenticated)?.supabaseSession
                repository.currentUserId = session?.userId
                if (session != null && session.userId.isNotBlank()) {
                    if (session.userId != lastSyncedUserId) {
                        lastSyncedUserId = session.userId
                        syncJob?.cancel()
                        syncJob = launch {
                            supabaseLedgerRepository.syncAccountFromCloud(session)
                            loadVtuOrders()
                        }
                    }
                } else {
                    lastSyncedUserId = null
                    syncJob?.cancel()
                    syncJob = null
                    vtuPollingJob?.cancel()
                    vtuPollingJob = null
                    _vtuOrders.value = emptyList()
                    _vtuCheckoutState.value = VtuCheckoutState.Idle
                    _dataPlans.value = emptyList()
                    _virtualAccountState.value = VirtualAccountState.Idle
                }
            }
        }
    }

    fun refreshAuthoritativeWallet() {
        val session = currentSupabaseSession ?: return
        viewModelScope.launch {
            supabaseLedgerRepository.syncAccountFromCloud(session)
            loadVtuOrders()
        }
    }

    // Ensures any legacy pre-populated fake balance and transactions are cleared to 0.0 NGN
    private fun purgeFakeInitialBalance() {
        viewModelScope.launch {
            val uid = repository.currentUserId
            if (uid != null && uid != com.example.data.LEGACY_USER_ID) {
                val w = repository.getWalletSnapshot(uid)
                if (w != null && w.balance == 25000.0) {
                    repository.resetWalletBalanceAndClearTransactions(uid)
                }
            }
        }
    }

    fun resetWalletBalance() {
        viewModelScope.launch {
            val uid = repository.currentUserId
            if (uid != null) {
                repository.resetWalletBalanceAndClearTransactions(uid)
            }
        }
    }

    fun checkExistingSession() {
        _isSessionRestoring.value = true
        viewModelScope.launch {
            try {
                restoreSupabaseSessionInternal()
            } finally {
                _isSessionRestoring.value = false
            }
        }
    }

    /**
     * Attempts to restore an authenticated Supabase session from hardware-backed encrypted storage.
     * Supabase session state is the sole authority for account authentication.
     * Legacy phone OTPs, locally signed JWTs, and Room onboarding flags are strictly rejected.
     */
    suspend fun restoreSupabaseSession(): Boolean {
        return restoreSupabaseSessionInternal()
    }

    private suspend fun restoreSupabaseSessionInternal(): Boolean {
        val currentSession = supabaseAuthRepository.getCurrentSession()
        if (currentSession != null) {
            _authState.value = AuthState.Authenticated(supabaseSession = currentSession)
            return true
        }

        return when (val refreshResult = supabaseAuthRepository.refreshSession()) {
            is SupabaseAuthResult.Authenticated -> {
                _authState.value = AuthState.Authenticated(supabaseSession = refreshResult.session)
                true
            }
            else -> {
                _authState.value = AuthState.Unauthenticated
                false
            }
        }
    }

    // Flow bindings from database bound strictly to authenticated user session
    val userProfile: StateFlow<UserProfile?> = authState
        .map { state -> (state as? AuthState.Authenticated)?.supabaseSession?.userId }
        .flatMapLatest { userId ->
            if (userId != null) repository.userProfileFlow(userId) else flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val wallet: StateFlow<Wallet?> = authState
        .map { state -> (state as? AuthState.Authenticated)?.supabaseSession?.userId }
        .flatMapLatest { userId ->
            if (userId != null) repository.walletFlow(userId) else flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val transactions: StateFlow<List<TransactionItem>> = authState
        .map { state -> (state as? AuthState.Authenticated)?.supabaseSession?.userId }
        .flatMapLatest { userId ->
            if (userId != null) repository.transactionsFlow(userId) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Phase 9: Notifications & Alerts StateFlows
    val notifications: StateFlow<List<NotificationItem>> = authState
        .map { state -> (state as? AuthState.Authenticated)?.supabaseSession?.userId }
        .flatMapLatest { userId ->
            if (userId != null) repository.notificationsFlow(userId) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unreadNotificationCount: StateFlow<Int> = authState
        .map { state -> (state as? AuthState.Authenticated)?.supabaseSession?.userId }
        .flatMapLatest { userId ->
            if (userId != null) repository.unreadNotificationCountFlow(userId) else flowOf(0)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val notificationPreferences: StateFlow<NotificationPreferences?> = authState
        .map { state -> (state as? AuthState.Authenticated)?.supabaseSession?.userId }
        .flatMapLatest { userId ->
            if (userId != null) repository.notificationPreferencesFlow(userId) else flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun markNotificationRead(id: String) {
        viewModelScope.launch {
            repository.markNotificationRead(id)
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            repository.markAllNotificationsRead()
        }
    }

    fun deleteNotification(id: String) {
        viewModelScope.launch {
            repository.deleteNotification(id)
        }
    }

    fun clearAllNotifications() {
        viewModelScope.launch {
            repository.clearAllNotifications()
        }
    }

    fun updateNotificationPreferences(preferences: NotificationPreferences) {
        viewModelScope.launch {
            repository.updateNotificationPreferences(preferences)
        }
    }

    fun triggerTestNotification(channel: String = "PUSH") {
        viewModelScope.launch {
            val title = when (channel) {
                "EMAIL" -> "Transactional Email Alert ✉️"
                "SMS" -> "Critical SMS Alert 📩"
                else -> "Push Notification Test 🔔"
            }
            val msg = when (channel) {
                "EMAIL" -> "Receipt for transaction RP-DEMO-001 has been dispatched to your email address."
                "SMS" -> "RimontPay: Acct 1029483012 credited with NGN 10,000.00. Bal: NGN 25,000.00."
                else -> "Your RimontPay instant notification channel is fully active and operational!"
            }
            repository.postNotification(title, msg, "SYSTEM", channel)
            NotificationHelper.sendSystemNotification(getApplication(), title, msg)
        }
    }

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

    /**
     * Signs up a new user with email and password via Supabase.
     * Enforces client-side password length (minimum 12 characters).
     * Prevents duplicate submissions using [authMutex].
     */
    fun signUpWithEmail(email: String, password: String) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate sign up submission rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val sanitizedEmail = email.trim()
                if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid email address.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                if (password.length < SupabaseAuthRepository.MIN_PASSWORD_LENGTH) {
                    _authState.value = AuthState.Error(
                        message = "Password must be at least ${SupabaseAuthRepository.MIN_PASSWORD_LENGTH} characters long.",
                        code = SupabaseAuthErrorCode.WEAK_PASSWORD
                    )
                    return@launch
                }

                _authState.value = AuthState.Authenticating
                when (val result = supabaseAuthRepository.signUpWithEmail(sanitizedEmail, password)) {
                    is SupabaseAuthResult.Authenticated -> {
                        _authState.value = AuthState.Authenticated(supabaseSession = result.session)
                    }
                    is SupabaseAuthResult.EmailConfirmationRequired -> {
                        _authState.value = AuthState.EmailConfirmationRequired(
                            email = result.email,
                            message = "Account created! Please check your email (${result.email}) to confirm your account before signing in."
                        )
                    }
                    is SupabaseAuthResult.OtpSent -> {
                        _authState.value = AuthState.OtpSent(
                            message = result.message,
                            email = result.email
                        )
                    }
                    is SupabaseAuthResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = result.message,
                            code = result.code
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during signUpWithEmail", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Sign up failed unexpectedly.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
            }
        }
    }

    /**
     * Authenticates an existing user with email and password via Supabase.
     * Prevents duplicate submissions using [authMutex].
     */
    fun signInWithEmail(email: String, password: String) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate sign in submission rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val sanitizedEmail = email.trim()
                if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid email address.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                if (password.isBlank()) {
                    _authState.value = AuthState.Error(
                        message = "Password cannot be blank.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }

                _authState.value = AuthState.Authenticating
                when (val result = supabaseAuthRepository.signInWithEmail(sanitizedEmail, password)) {
                    is SupabaseAuthResult.Authenticated -> {
                        _authState.value = AuthState.Authenticated(supabaseSession = result.session)
                    }
                    is SupabaseAuthResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = result.message,
                            code = result.code
                        )
                    }
                    else -> {
                        _authState.value = AuthState.Error(
                            message = "Unexpected authentication result.",
                            code = SupabaseAuthErrorCode.UNKNOWN
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during signInWithEmail", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Sign in failed unexpectedly.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
            }
        }
    }

    /**
     * Requests an 8-digit numeric OTP to the specified email address via Supabase Auth.
     */
    fun requestEmailOtp(email: String, createUser: Boolean = false) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate OTP request rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val sanitizedEmail = email.trim()
                if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid email address.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }

                _authState.value = AuthState.Authenticating
                when (val result = supabaseAuthRepository.requestEmailOtp(sanitizedEmail, createUser)) {
                    is SupabaseAuthResult.OtpSent -> {
                        _authState.value = AuthState.OtpSent(
                            message = result.message,
                            email = result.email
                        )
                    }
                    is SupabaseAuthResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = result.message,
                            code = result.code
                        )
                    }
                    else -> {
                        _authState.value = AuthState.Error(
                            message = "Failed to request OTP code.",
                            code = SupabaseAuthErrorCode.UNKNOWN
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during requestEmailOtp", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Failed to request OTP code.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
            }
        }
    }

    /**
     * Verifies an 8-digit numeric OTP against Supabase Auth.
     * Enforces client-side 8-digit numeric validation before submission.
     */
    fun verifyEmailOtp(email: String, token: String) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate OTP verification rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val sanitizedEmail = email.trim()
                val sanitizedToken = token.trim()
                if (sanitizedEmail.isBlank() || !sanitizedEmail.contains("@")) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid email address.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                if (sanitizedToken.length != SupabaseAuthRepository.EMAIL_OTP_LENGTH || !sanitizedToken.all { it.isDigit() }) {
                    _authState.value = AuthState.Error(
                        message = "Verification code must be exactly ${SupabaseAuthRepository.EMAIL_OTP_LENGTH} digits.",
                        code = SupabaseAuthErrorCode.INVALID_OTP
                    )
                    return@launch
                }

                _authState.value = AuthState.Verifying
                when (val result = supabaseAuthRepository.verifyEmailOtp(sanitizedEmail, sanitizedToken)) {
                    is SupabaseAuthResult.Authenticated -> {
                        _authState.value = AuthState.Authenticated(supabaseSession = result.session)
                    }
                    is SupabaseAuthResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = result.message,
                            code = result.code
                        )
                    }
                    else -> {
                        _authState.value = AuthState.Error(
                            message = "Failed to verify verification code.",
                            code = SupabaseAuthErrorCode.UNKNOWN
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during verifyEmailOtp", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Verification failed unexpectedly.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
            }
        }
    }

    /**
     * Requests a 6-digit SMS OTP via Supabase Auth (`signInWith(OTP)`).
     * Never generates, stores, logs, or verifies OTPs on the client.
     */
    fun requestOtp(phoneNumber: String, createUser: Boolean = true) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate phone OTP request rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(phoneNumber)
                if (normalizedPhone == null) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid phone number (e.g. +2348012345678 or 08012345678).",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }

                _authState.value = AuthState.Authenticating
                when (val result = supabaseAuthRepository.requestPhoneOtp(normalizedPhone, createUser)) {
                    is SupabaseAuthResult.OtpSent -> {
                        _authState.value = AuthState.OtpSent(
                            message = result.message,
                            phone = result.phone.ifBlank { normalizedPhone }
                        )
                    }
                    is SupabaseAuthResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = result.message,
                            code = result.code
                        )
                    }
                    else -> {
                        _authState.value = AuthState.Error(
                            message = "Failed to request SMS verification code.",
                            code = SupabaseAuthErrorCode.UNKNOWN
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during requestOtp", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Failed to request SMS verification code.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
            }
        }
    }

    /**
     * Verifies a 6-digit SMS OTP via Supabase Auth (`verifyPhoneOtp`),
     * which also syncs the verified phone to `public.customer_profiles` via `update_phone_number_verified()`.
     */
    fun verifyOtp(phoneNumber: String, code: String) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate phone OTP verification rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(phoneNumber)
                if (normalizedPhone == null) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid phone number (e.g. +2348012345678 or 08012345678).",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                val sanitizedCode = code.trim()
                if (sanitizedCode.length != SupabaseAuthRepository.PHONE_OTP_LENGTH || !sanitizedCode.all { it.isDigit() }) {
                    _authState.value = AuthState.Error(
                        message = "Verification code must be exactly ${SupabaseAuthRepository.PHONE_OTP_LENGTH} digits.",
                        code = SupabaseAuthErrorCode.INVALID_OTP
                    )
                    return@launch
                }

                _authState.value = AuthState.Verifying
                when (val result = supabaseAuthRepository.verifyPhoneOtp(normalizedPhone, sanitizedCode)) {
                    is SupabaseAuthResult.Authenticated -> {
                        _authState.value = AuthState.Authenticated(supabaseSession = result.session)
                    }
                    is SupabaseAuthResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = result.message,
                            code = result.code
                        )
                    }
                    else -> {
                        _authState.value = AuthState.Error(
                            message = "Failed to verify SMS verification code.",
                            code = SupabaseAuthErrorCode.UNKNOWN
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during verifyOtp", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Verification failed unexpectedly.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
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
        val activeSession = supabaseAuthRepository.getCurrentSession()
        _authState.value = if (activeSession != null) {
            AuthState.Authenticated(supabaseSession = activeSession)
        } else {
            AuthState.Unauthenticated
        }

        viewModelScope.launch {
            try {
                val profile = repository.getUserProfileSnapshot()
                if (profile != null) {
                    repository.updateBiometrics(enabled, profile)
                }
            } catch (e: Exception) {
                Log.w("RimontViewModel", "Failed to update biometric preference: ${e.message}")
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
        _authState.value = AuthState.Unauthenticated
        viewModelScope.launch {
            try {
                supabaseAuthRepository.signOutDetailed()
            } catch (e: Exception) {
                Log.w("RimontViewModel", "Error signing out from Supabase: ${e.message}")
            }
        }
    }

    // KYC BVN & NIN verify - Creates and links real Flutterwave Virtual Account
    fun verifyKyc(bvn: String, nin: String, onComplete: ((Boolean, String) -> Unit)? = null) {
        viewModelScope.launch {
            val currentProfile = userProfile.value ?: return@launch
            val updated = currentProfile.copy(
                bvn = bvn,
                nin = nin,
                kycVerified = true
            )
            repository.saveUserProfile(updated)

            // Provision real virtual account on Flutterwave
            val (success, accInfo) = repository.createFlutterwaveVirtualAccount(
                email = currentProfile.email,
                bvn = bvn,
                phoneNumber = currentProfile.phoneNumber,
                fullName = currentProfile.fullName
            )
            onComplete?.invoke(success, accInfo)
        }
    }

    // Fund wallet via direct reference or webhook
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

    // Initialize real Flutterwave payment session
    fun initializeFlutterwavePayment(
        amount: Double,
        reference: String,
        onReady: (FlutterwavePaymentData) -> Unit
    ) {
        viewModelScope.launch {
            val email = userProfile.value?.email ?: "customer@rimontpay.com"
            val name = userProfile.value?.fullName ?: "Rimont User"
            val initData = repository.initializeFlutterwaveFunding(amount, email, name, reference)
            if (initData != null) {
                onReady(initData)
            }
        }
    }

    // Active pending Flutterwave payment session (persists across dialog dismissal and browser launches)
    private val _pendingFlutterwaveRef = MutableStateFlow<String?>(null)
    val pendingFlutterwaveRef: StateFlow<String?> = _pendingFlutterwaveRef.asStateFlow()

    private val _pendingFlutterwaveAmount = MutableStateFlow<Double?>(null)
    val pendingFlutterwaveAmount: StateFlow<Double?> = _pendingFlutterwaveAmount.asStateFlow()

    private val _pendingFlutterwaveLink = MutableStateFlow<String?>(null)
    val pendingFlutterwaveLink: StateFlow<String?> = _pendingFlutterwaveLink.asStateFlow()

    private val _flutterwaveCheckoutState = MutableStateFlow<FlutterwaveCheckoutState>(FlutterwaveCheckoutState.Idle)
    val flutterwaveCheckoutState: StateFlow<FlutterwaveCheckoutState> = _flutterwaveCheckoutState.asStateFlow()

    private val _checkoutUrl = MutableStateFlow<String?>(null)
    val checkoutUrl: StateFlow<String?> = _checkoutUrl.asStateFlow()

    private val _isRefreshingBalance = MutableStateFlow(false)
    val isRefreshingBalance: StateFlow<Boolean> = _isRefreshingBalance.asStateFlow()

    fun initiateFlutterwaveFunding(amountNgn: Double) {
        if (!fundingMutex.tryLock()) {
            Log.w("RimontViewModel", "Flutterwave checkout creation in progress; duplicate request ignored.")
            return
        }
        viewModelScope.launch {
            try {
                if (amountNgn <= 0.0 || amountNgn.isNaN() || amountNgn.isInfinite()) {
                    _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Error(
                        "Please enter a valid funding amount greater than ₦0.00."
                    )
                    return@launch
                }

                val session = currentSupabaseSession
                if (session == null) {
                    _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Error(
                        "Your session has expired. Please sign in again."
                    )
                    return@launch
                }

                val accessToken = try {
                    RimontSupabaseClient.client.auth.currentAccessTokenOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: session.accessToken
                } catch (_: Exception) {
                    session.accessToken
                }

                _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Loading
                val result = supabaseLedgerRepository.createFlutterwaveCheckout(
                    accessToken = accessToken,
                    amountNgn = amountNgn
                )

                result.fold(
                    onSuccess = { checkout ->
                        val effectiveAmount = if (checkout.amount > 0.0) checkout.amount else amountNgn
                        _checkoutUrl.value = checkout.checkoutUrl.takeIf { it.isNotBlank() }
                        _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Ready(
                            session = checkout,
                            amountNgn = effectiveAmount
                        )
                        savePendingFlutterwaveSession(checkout.txRef, effectiveAmount, checkout.checkoutUrl)
                    },
                    onFailure = { error ->
                        _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected error in initiateFlutterwaveFunding", e)
                _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                fundingMutex.unlock()
            }
        }
    }

    fun refreshBalanceAfterFunding(onComplete: ((Boolean) -> Unit)? = null) {
        val session = currentSupabaseSession
        if (session == null) {
            onComplete?.invoke(false)
            return
        }
        viewModelScope.launch {
            _isRefreshingBalance.value = true
            try {
                val res = supabaseLedgerRepository.syncAccountFromCloud(session)
                onComplete?.invoke(res.isSuccess)
            } catch (e: Exception) {
                Log.w("RimontViewModel", "Failed to sync balance after funding: ${e.message}")
                onComplete?.invoke(false)
            } finally {
                _isRefreshingBalance.value = false
            }
        }
    }

    fun clearFlutterwaveCheckoutState() {
        _flutterwaveCheckoutState.value = FlutterwaveCheckoutState.Idle
        _checkoutUrl.value = null
        clearPendingFlutterwaveSession()
    }

    fun clearVirtualAccountState() {
        _virtualAccountState.value = VirtualAccountState.Idle
    }

    fun generateVirtualAccount(
        amountNgn: Double? = null,
        bvn: String? = null,
        nin: String? = null
    ) {
        if (!virtualAccountMutex.tryLock()) {
            Log.w("RimontViewModel", "Virtual account generation in progress; duplicate request ignored.")
            return
        }
        viewModelScope.launch {
            try {
                val session = currentSupabaseSession
                if (session == null) {
                    _virtualAccountState.value = VirtualAccountState.Error(
                        "Your session has expired. Please sign in again."
                    )
                    return@launch
                }

                val cleanBvn = bvn?.trim()?.takeIf { it.isNotBlank() }
                val cleanNin = nin?.trim()?.takeIf { it.isNotBlank() }

                if (amountNgn != null && (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 100.0)) {
                    _virtualAccountState.value = VirtualAccountState.Error(
                        "Deposit amount must be at least ₦100.00."
                    )
                    return@launch
                }
                if (cleanBvn != null && (cleanBvn.length != 11 || !cleanBvn.all { it.isDigit() })) {
                    _virtualAccountState.value = VirtualAccountState.Error(
                        "BVN must be exactly 11 digits."
                    )
                    return@launch
                }
                if (cleanNin != null && (cleanNin.length != 11 || !cleanNin.all { it.isDigit() })) {
                    _virtualAccountState.value = VirtualAccountState.Error(
                        "NIN must be exactly 11 digits."
                    )
                    return@launch
                }
                if (amountNgn == null && cleanBvn == null && cleanNin == null) {
                    _virtualAccountState.value = VirtualAccountState.Error(
                        "Please enter a deposit amount (min ₦100) or provide an 11-digit BVN/NIN."
                    )
                    return@launch
                }

                val accessToken = try {
                    RimontSupabaseClient.client.auth.currentAccessTokenOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: session.accessToken
                } catch (_: Exception) {
                    session.accessToken
                }

                _virtualAccountState.value = VirtualAccountState.Loading
                val result = supabaseLedgerRepository.createVirtualAccount(
                    accessToken = accessToken,
                    amountNgn = amountNgn,
                    bvn = cleanBvn,
                    nin = cleanNin
                )

                result.fold(
                    onSuccess = { account ->
                        _virtualAccountState.value = VirtualAccountState.Ready(
                            account = account,
                            requestedAmountNgn = amountNgn
                        )
                    },
                    onFailure = { error ->
                        _virtualAccountState.value = VirtualAccountState.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected error in generateVirtualAccount", e)
                _virtualAccountState.value = VirtualAccountState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                virtualAccountMutex.unlock()
            }
        }
    }

    fun savePendingFlutterwaveSession(ref: String, amount: Double, link: String) {
        _pendingFlutterwaveRef.value = ref
        _pendingFlutterwaveAmount.value = amount
        _pendingFlutterwaveLink.value = link
    }

    fun clearPendingFlutterwaveSession() {
        _pendingFlutterwaveRef.value = null
        _pendingFlutterwaveAmount.value = null
        _pendingFlutterwaveLink.value = null
    }

    // Verify Flutterwave payment transaction status
    fun verifyFlutterwavePayment(
        reference: String,
        amount: Double,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val verified = repository.verifyFlutterwavePayment(reference, amount)
            if (verified) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "FUND_WALLET",
                    amount = amount,
                    title = "Flutterwave Deposit Confirmed",
                    description = "Payment verified via Flutterwave. ₦${String.format("%,.2f", amount)} added to your wallet.",
                    reference = reference
                )
                clearPendingFlutterwaveSession()
                onComplete(true)
            } else {
                _transactionStatus.value = TransactionStatus.Error("Flutterwave verification pending or failed.")
                onComplete(false)
            }
        }
    }

    // Verify by Flutterwave numeric Transaction ID or tx_ref directly from dashboard
    fun verifyFlutterwaveByIdOrRef(
        idOrRef: String,
        onResult: (Boolean, String, Double) -> Unit
    ) {
        viewModelScope.launch {
            _transactionStatus.value = TransactionStatus.Loading
            val (success, message, amount) = repository.verifyFlutterwaveTransactionByIdOrRef(idOrRef)
            if (success) {
                _transactionStatus.value = TransactionStatus.Success(
                    id = "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                    type = "FUND_WALLET",
                    amount = amount,
                    title = "Flutterwave Deposit Confirmed",
                    description = message,
                    reference = idOrRef
                )
                clearPendingFlutterwaveSession()
                onResult(true, message, amount)
            } else {
                _transactionStatus.value = TransactionStatus.Error(message)
                onResult(false, message, 0.0)
            }
        }
    }

    // Resolve Bank Account Number via Flutterwave API
    fun resolveBankAccount(
        accountNumber: String,
        bankName: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.resolveBankAccount(accountNumber, bankName)
            onResult(res.first, res.second)
        }
    }

    // Verify Electricity Meter Number via VTpass API
    fun verifyElectricityMeter(
        provider: String,
        meterNumber: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.verifyElectricityMeter(provider, meterNumber)
            onResult(res.first, res.second)
        }
    }

    // Verify Cable Smartcard via VTpass API
    fun verifyCableSmartcard(
        provider: String,
        smartcard: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.verifyCableSmartcard(provider, smartcard)
            onResult(res.first, res.second)
        }
    }

    // Transfer money (NIP Bank Transfer)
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

    // Lookup RimontPay P2P wallet recipient via authenticated Supabase RPC
    fun lookupTransferRecipient(
        recipientPhone: String,
        onResult: (TransferRecipientDto?, String?) -> Unit
    ) {
        val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(recipientPhone)
        if (normalizedPhone == null) {
            onResult(null, "Enter a valid phone number (e.g. 08012345678 or +2348012345678).")
            return
        }
        if (currentSupabaseSession == null) {
            onResult(null, "Your session has expired. Please sign in again.")
            return
        }

        viewModelScope.launch {
            val result = supabaseLedgerRepository.lookupTransferRecipient(normalizedPhone)
            result.fold(
                onSuccess = { recipient ->
                    if (recipient != null) {
                        onResult(recipient, null)
                    } else {
                        onResult(null, "Recipient not found on RimontPay.")
                    }
                },
                onFailure = { error ->
                    onResult(null, error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName)
                }
            )
        }
    }

    // Authoritative server-side P2P NGN transfer via Supabase double-entry ledger RPC
    fun sendNgnP2pTransfer(
        recipientPhone: String,
        amount: Double,
        narration: String? = null
    ) {
        if (!transferMutex.tryLock()) {
            Log.w("RimontViewModel", "P2P transfer in progress; duplicate submission rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val session = currentSupabaseSession
                if (session == null) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Your session has expired. Please sign in again."
                    )
                    return@launch
                }

                val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(recipientPhone)
                if (normalizedPhone == null) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Please enter a valid recipient phone number (e.g. 08012345678 or +2348012345678)."
                    )
                    return@launch
                }

                if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Please enter a valid transfer amount greater than ₦0.00."
                    )
                    return@launch
                }

                val cleanNarration = narration?.trim()?.takeIf { it.isNotBlank() }
                val signature = "$normalizedPhone|$amount|${cleanNarration.orEmpty()}"
                val idempotencyKey = if (pendingP2pTransferSignature == signature && pendingP2pIdempotencyKey != null) {
                    pendingP2pIdempotencyKey!!
                } else {
                    "p2p-${UUID.randomUUID()}".also { newKey ->
                        pendingP2pTransferSignature = signature
                        pendingP2pIdempotencyKey = newKey
                    }
                }

                _transactionStatus.value = TransactionStatus.Loading
                val result = supabaseLedgerRepository.sendNgnP2pTransfer(
                    recipientPhone = normalizedPhone,
                    amount = amount,
                    idempotencyKey = idempotencyKey,
                    narration = cleanNarration
                )

                result.fold(
                    onSuccess = { transfer ->
                        pendingP2pTransferSignature = null
                        pendingP2pIdempotencyKey = null

                        // Immediately re-sync authoritative balance & ledger history from Supabase
                        val syncResult = supabaseLedgerRepository.syncAccountFromCloud(session)
                        if (syncResult.isFailure) {
                            Log.w(
                                "RimontViewModel",
                                "Post-transfer cloud sync warning: ${syncResult.exceptionOrNull()?.message}"
                            )
                        }

                        val recipientLabel = transfer.recipientName?.takeIf { it.isNotBlank() } ?: normalizedPhone
                        val feeNote = if (transfer.feeCharged > 0.0) {
                            " • Fee: ₦${String.format("%,.2f", transfer.feeCharged)}"
                        } else {
                            ""
                        }
                        _transactionStatus.value = TransactionStatus.Success(
                            id = transfer.journalId,
                            type = "TRANSFER",
                            amount = transfer.amountTransferred,
                            title = "Transfer Successful",
                            description = "₦${String.format("%,.2f", transfer.amountTransferred)} sent to $recipientLabel ($normalizedPhone)$feeNote",
                            reference = transfer.journalId
                        )
                    },
                    onFailure = { error ->
                        _transactionStatus.value = TransactionStatus.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during sendNgnP2pTransfer", e)
                _transactionStatus.value = TransactionStatus.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                transferMutex.unlock()
            }
        }
    }

    // Outbound Nigerian Bank Withdrawal via Supabase Edge Function
    private val _bankWithdrawalState = MutableStateFlow<BankWithdrawalState>(BankWithdrawalState.Idle)
    val bankWithdrawalState: StateFlow<BankWithdrawalState> = _bankWithdrawalState.asStateFlow()

    fun resetBankWithdrawalState() {
        _bankWithdrawalState.value = BankWithdrawalState.Idle
    }

    suspend fun verifyTransactionPin(pin: String): Boolean {
        val sanitized = pin.trim()
        if (sanitized.length != 4 || !sanitized.all { it.isDigit() }) return false
        val secureAuth = repository.getSecureAuthSnapshot()
        val encrypted = secureAuth?.encryptedPin.orEmpty()
        if (encrypted.isBlank()) return true
        val decrypted = KeyStoreHelper.decrypt(encrypted)
        return decrypted.isBlank() || sanitized == decrypted
    }

    fun initiateBankWithdrawal(
        amountNgn: Double,
        bankCode: String,
        bankName: String,
        accountNumber: String,
        accountName: String
    ) {
        if (!bankWithdrawalMutex.tryLock()) {
            Log.w("RimontViewModel", "Bank withdrawal in progress; duplicate submission rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val session = currentSupabaseSession
                if (session == null) {
                    _bankWithdrawalState.value = BankWithdrawalState.Error(
                        "Your session has expired. Please sign in again."
                    )
                    return@launch
                }

                if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 100.0) {
                    _bankWithdrawalState.value = BankWithdrawalState.Error(
                        "Minimum bank transfer amount is ₦100.00."
                    )
                    return@launch
                }

                val cleanBankCode = bankCode.trim()
                val cleanBankName = bankName.trim()
                val cleanAccountNumber = accountNumber.trim()
                val cleanAccountName = accountName.trim()

                if (cleanBankCode.isBlank() || cleanBankName.isBlank()) {
                    _bankWithdrawalState.value = BankWithdrawalState.Error(
                        "Please select a destination bank."
                    )
                    return@launch
                }
                if (cleanAccountNumber.length != 10 || !cleanAccountNumber.all { it.isDigit() }) {
                    _bankWithdrawalState.value = BankWithdrawalState.Error(
                        "Account number must be a valid 10-digit NUBAN."
                    )
                    return@launch
                }
                if (cleanAccountName.isBlank()) {
                    _bankWithdrawalState.value = BankWithdrawalState.Error(
                        "Please enter the recipient account name."
                    )
                    return@launch
                }

                _bankWithdrawalState.value = BankWithdrawalState.Processing
                val result = supabaseLedgerRepository.withdrawToBank(
                    amountNgn = amountNgn,
                    bankCode = cleanBankCode,
                    bankName = cleanBankName,
                    accountNumber = cleanAccountNumber,
                    accountName = cleanAccountName
                )

                result.fold(
                    onSuccess = { response ->
                        try {
                            supabaseLedgerRepository.updateLocalWalletBalance(
                                userId = session.userId,
                                newBalance = response.newSettledBalance
                            )
                        } catch (e: Exception) {
                            Log.w("RimontViewModel", "Local balance update warning: ${e.message}")
                        }

                        val syncResult = supabaseLedgerRepository.syncAccountFromCloud(session)
                        if (syncResult.isFailure) {
                            Log.w(
                                "RimontViewModel",
                                "Post-withdrawal cloud sync warning: ${syncResult.exceptionOrNull()?.message}"
                            )
                        }

                        val summary = "$cleanAccountName • $cleanBankName ($cleanAccountNumber) • ₦${String.format(java.util.Locale.US, "%,.2f", amountNgn)}"
                        _bankWithdrawalState.value = BankWithdrawalState.Success(
                            response = response,
                            recipientSummary = summary
                        )
                    },
                    onFailure = { error ->
                        _bankWithdrawalState.value = BankWithdrawalState.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during initiateBankWithdrawal", e)
                _bankWithdrawalState.value = BankWithdrawalState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                bankWithdrawalMutex.unlock()
            }
        }
    }

    // Live VTU Airtime Purchase via Supabase Edge Function
    private val _airtimeState = MutableStateFlow<AirtimeState>(AirtimeState.Idle)
    val airtimeState: StateFlow<AirtimeState> = _airtimeState.asStateFlow()

    fun resetAirtimeState() {
        _airtimeState.value = AirtimeState.Idle
    }

    fun initiateAirtimePurchase(
        network: String,
        phone: String,
        amountNgn: Double
    ) {
        if (!airtimeMutex.tryLock()) {
            Log.w("RimontViewModel", "Airtime purchase in progress; duplicate request ignored.")
            return
        }
        viewModelScope.launch {
            try {
                val session = currentSupabaseSession
                if (session == null) {
                    _airtimeState.value = AirtimeState.Error(
                        "Your session has expired. Please sign in again."
                    )
                    return@launch
                }

                val cleanNetwork = network.trim()
                val cleanPhone = phone.trim()
                val phoneDigits = cleanPhone.filter { it.isDigit() }

                if (cleanNetwork.isBlank()) {
                    _airtimeState.value = AirtimeState.Error("Please select a mobile network.")
                    return@launch
                }
                if (phoneDigits.length !in 10..15) {
                    _airtimeState.value = AirtimeState.Error(
                        "Please enter a valid Nigerian phone number."
                    )
                    return@launch
                }
                if (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 50.0 || amountNgn > 50000.0) {
                    _airtimeState.value = AirtimeState.Error(
                        "Airtime amount must be between ₦50.00 and ₦50,000.00."
                    )
                    return@launch
                }

                _airtimeState.value = AirtimeState.Processing
                val result = supabaseLedgerRepository.purchaseAirtime(
                    network = cleanNetwork,
                    phone = cleanPhone,
                    amountNgn = amountNgn
                )

                result.fold(
                    onSuccess = { response ->
                        try {
                            supabaseLedgerRepository.updateLocalWalletBalance(
                                userId = session.userId,
                                newBalance = response.newSettledBalance
                            )
                        } catch (e: Exception) {
                            Log.w("RimontViewModel", "Local balance update warning: ${e.message}")
                        }

                        val syncResult = supabaseLedgerRepository.syncAccountFromCloud(session)
                        if (syncResult.isFailure) {
                            Log.w(
                                "RimontViewModel",
                                "Post-airtime cloud sync warning: ${syncResult.exceptionOrNull()?.message}"
                            )
                        }

                        val summary = "$cleanNetwork Airtime • $cleanPhone • ₦${String.format(java.util.Locale.US, "%,.2f", amountNgn)}"
                        _airtimeState.value = AirtimeState.Success(
                            response = response,
                            summary = summary
                        )
                    },
                    onFailure = { error ->
                        _airtimeState.value = AirtimeState.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during initiateAirtimePurchase", e)
                _airtimeState.value = AirtimeState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                airtimeMutex.unlock()
            }
        }
    }

    // Direct Pay-Per-Transaction VTU & Data Bundle actions

    fun loadVtuOrders() {
        if (currentSupabaseSession == null) return
        viewModelScope.launch {
            supabaseLedgerRepository.fetchUserVtuOrders()
                .onSuccess { orders -> _vtuOrders.value = orders }
                .onFailure { err ->
                    Log.w("RimontViewModel", "Failed to load VTU orders: ${err.message}")
                }
        }
    }

    fun loadDataPlans(network: String) {
        fetchPlansJob?.cancel()
        fetchPlansJob = viewModelScope.launch {
            _isLoadingPlans.value = true
            _dataPlansError.value = null
            supabaseLedgerRepository.fetchDataPlans(network).fold(
                onSuccess = { plans ->
                    _dataPlans.value = plans
                },
                onFailure = { error ->
                    _dataPlans.value = emptyList()
                    _dataPlansError.value = error.message?.takeIf { it.isNotBlank() }
                        ?: "Unable to load $network data plans."
                }
            )
            _isLoadingPlans.value = false
        }
    }

    fun resetVtuCheckoutState() {
        vtuPollingJob?.cancel()
        vtuPollingJob = null
        _isSimulatingVtuPayment.value = false
        _vtuCheckoutState.value = VtuCheckoutState.Idle
    }

    fun initiateVtuCheckout(
        productType: String,
        network: String,
        recipientPhone: String,
        amountNgn: Double,
        variationCode: String? = null,
        planName: String? = null
    ) {
        if (!vtuCheckoutMutex.tryLock()) {
            Log.w("RimontViewModel", "VTU checkout creation in progress; duplicate request ignored.")
            return
        }
        vtuPollingJob?.cancel()
        vtuPollingJob = null

        viewModelScope.launch {
            try {
                if (currentSupabaseSession == null) {
                    _vtuCheckoutState.value = VtuCheckoutState.Error(
                        "Your session has expired. Please sign in again."
                    )
                    return@launch
                }

                val cleanProduct = productType.trim().uppercase()
                val cleanNetwork = network.trim()
                val cleanPhone = recipientPhone.trim()
                val phoneDigits = cleanPhone.filter { it.isDigit() }

                if (cleanNetwork.isBlank()) {
                    _vtuCheckoutState.value = VtuCheckoutState.Error("Please select a mobile network.")
                    return@launch
                }
                if (phoneDigits.length !in 10..15) {
                    _vtuCheckoutState.value = VtuCheckoutState.Error(
                        "Please enter a valid Nigerian phone number (e.g. 08011111111)."
                    )
                    return@launch
                }
                if (cleanProduct == "AIRTIME" && (amountNgn.isNaN() || amountNgn.isInfinite() || amountNgn < 50.0 || amountNgn > 50000.0)) {
                    _vtuCheckoutState.value = VtuCheckoutState.Error(
                        "Airtime amount must be between ₦50.00 and ₦50,000.00."
                    )
                    return@launch
                }
                if (cleanProduct == "DATA" && variationCode.isNullOrBlank()) {
                    _vtuCheckoutState.value = VtuCheckoutState.Error("Please select a data bundle plan.")
                    return@launch
                }

                _vtuCheckoutState.value = VtuCheckoutState.CreatingAccount
                val result = supabaseLedgerRepository.createVtuCheckout(
                    productType = cleanProduct,
                    network = cleanNetwork,
                    recipientPhone = cleanPhone,
                    amountNgn = amountNgn,
                    variationCode = variationCode,
                    planName = planName
                )

                result.fold(
                    onSuccess = { checkout ->
                        _vtuCheckoutState.value = VtuCheckoutState.AwaitingPayment(checkout)
                        loadVtuOrders()
                        startPollingVtuOrder(checkout)
                    },
                    onFailure = { error ->
                        _vtuCheckoutState.value = VtuCheckoutState.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception in initiateVtuCheckout", e)
                _vtuCheckoutState.value = VtuCheckoutState.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                vtuCheckoutMutex.unlock()
            }
        }
    }

    private fun startPollingVtuOrder(checkout: VtuCheckoutResponse) {
        vtuPollingJob?.cancel()
        vtuPollingJob = viewModelScope.launch {
            repeat(30) {
                kotlinx.coroutines.delay(4_000L)
                val current = _vtuCheckoutState.value
                if (current !is VtuCheckoutState.AwaitingPayment || current.checkout.orderId != checkout.orderId) {
                    return@launch
                }
                val match = checkAndApplyOrderUpdate(checkout)
                if (match != null) {
                    return@launch
                }
            }
        }
    }

    private suspend fun checkAndApplyOrderUpdate(checkout: VtuCheckoutResponse): VtuOrderRecord? {
        val ordersResult = supabaseLedgerRepository.fetchUserVtuOrders()
        val orders = ordersResult.getOrNull() ?: return null
        _vtuOrders.value = orders
        val matched = orders.firstOrNull {
            (checkout.orderId.isNotBlank() && it.orderId == checkout.orderId) ||
                (checkout.flwReference.isNotBlank() && it.flwReference == checkout.flwReference)
        } ?: return null

        return when {
            matched.paymentStatus.equals("FULFILLED", ignoreCase = true) -> {
                _vtuCheckoutState.value = VtuCheckoutState.Fulfilled(matched)
                matched
            }
            matched.paymentStatus.equals("FULFILLMENT_FAILED", ignoreCase = true) -> {
                _vtuCheckoutState.value = VtuCheckoutState.Error(
                    "Payment received for ${matched.flwReference}, but VTpass fulfillment failed."
                )
                matched
            }
            else -> null
        }
    }

    fun simulateSandboxVtuPayment(
        flwReference: String,
        amountNgn: Double,
        onComplete: ((Boolean, String?) -> Unit)? = null
    ) {
        viewModelScope.launch {
            _isSimulatingVtuPayment.value = true
            try {
                val simResult = supabaseLedgerRepository.simulateVtuWebhookPayment(flwReference, amountNgn)
                simResult.fold(
                    onSuccess = {
                        val active = _vtuCheckoutState.value as? VtuCheckoutState.AwaitingPayment
                        if (active != null) {
                            checkAndApplyOrderUpdate(active.checkout)
                        } else {
                            loadVtuOrders()
                        }
                        onComplete?.invoke(true, null)
                    },
                    onFailure = { error ->
                        onComplete?.invoke(
                            false,
                            error.message?.takeIf { it.isNotBlank() } ?: "Simulation failed."
                        )
                    }
                )
            } finally {
                _isSimulatingVtuPayment.value = false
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
    open class OtpSent(
        open val message: String,
        open val email: String = "",
        open val phone: String = ""
    ) : AuthState()
    data class EmailConfirmationRequired(
        override val email: String,
        override val message: String = "Please check your email to confirm your account before signing in."
    ) : OtpSent(message = message, email = email)
    object Verifying : AuthState()
    open class ProfileSetupRequired(
        open val phoneNumber: String = "",
        open val userId: String = "",
        open val email: String = ""
    ) : AuthState()
    object BiometricSetupRequired : AuthState()
    data class Authenticated(
        val supabaseSession: SupabaseUserSession
    ) : AuthState()
    open class Error(
        open val message: String,
        open val code: SupabaseAuthErrorCode? = null
    ) : AuthState()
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

sealed class FlutterwaveCheckoutState {
    object Idle : FlutterwaveCheckoutState()
    object Loading : FlutterwaveCheckoutState()
    data class Ready(
        val session: FlutterwaveCheckoutSession,
        val amountNgn: Double = session.amount
    ) : FlutterwaveCheckoutState() {
        val txRef: String get() = session.txRef
        val checkoutUrl: String get() = session.checkoutUrl
        val accountNumber: String get() = session.accountNumber
        val accountBankName: String get() = session.accountBankName
        val accountName: String get() = session.accountName
        val expiresAt: String? get() = session.expiresAt
    }
    data class Error(val message: String) : FlutterwaveCheckoutState()
}

sealed interface BankWithdrawalState {
    data object Idle : BankWithdrawalState
    data object Processing : BankWithdrawalState
    data class Success(
        val response: BankWithdrawalResponse,
        val recipientSummary: String
    ) : BankWithdrawalState
    data class Error(val message: String) : BankWithdrawalState
}

sealed interface AirtimeState {
    data object Idle : AirtimeState
    data object Processing : AirtimeState
    data class Success(
        val response: AirtimePurchaseResponse,
        val summary: String
    ) : AirtimeState
    data class Error(val message: String) : AirtimeState
}

sealed interface VtuCheckoutState {
    data object Idle : VtuCheckoutState
    data object CreatingAccount : VtuCheckoutState
    data class AwaitingPayment(val checkout: VtuCheckoutResponse) : VtuCheckoutState
    data class Fulfilled(val order: VtuOrderRecord) : VtuCheckoutState
    data class Error(val message: String) : VtuCheckoutState
}

sealed interface VirtualAccountState {
    data object Idle : VirtualAccountState
    data object Loading : VirtualAccountState
    data class Ready(
        val account: VirtualAccountResponse,
        val requestedAmountNgn: Double? = account.amount
    ) : VirtualAccountState
    data class Error(val message: String) : VirtualAccountState
}
