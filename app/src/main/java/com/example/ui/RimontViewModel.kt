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
import com.example.data.repository.NIGERIAN_CBN_BANKS
import com.example.data.repository.NigerianBankOption
import com.example.data.repository.P2pRecipientDto
import com.example.data.repository.PasskeyOptionsResult
import com.example.data.repository.RimontRepository
import com.example.data.repository.SupabaseAuthErrorCode
import com.example.data.repository.SupabaseAuthRepository
import com.example.data.repository.SupabaseAuthResult
import com.example.data.repository.SupabaseLedgerRepository
import com.example.data.repository.SupabaseUserSession
import com.example.data.repository.TransferRecipientDto
import com.example.data.repository.VirtualAccountResponse
import com.example.data.repository.VtpassPayResponse
import com.example.data.repository.VtpassVariationOption
import com.example.data.repository.VtpassVerifyResult
import com.example.data.repository.VtuCheckoutResponse
import com.example.data.repository.VtuOrderRecord
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.data.network.FlutterwavePaymentData
import com.example.data.network.RimontSupabaseClient
import com.example.security.KeyStoreHelper
import com.example.security.PasskeyPromptResult
import com.example.security.session.RecentP2pRecipient
import com.example.security.session.RecentRecipientsStore
import com.example.security.session.SavedAccountProfile
import com.example.security.session.SavedAccountStore
import com.example.security.session.SecurityPreferencesStore
import com.example.util.NotificationHelper
import com.example.util.P2pIdentifierUtils
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RimontViewModel @JvmOverloads constructor(
    application: Application,
    private val supabaseAuthRepository: ISupabaseAuthRepository = SupabaseAuthRepository()
) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application, viewModelScope)
    private val repository = RimontRepository(database)
    private val supabaseLedgerRepository = SupabaseLedgerRepository(database)
    private val savedAccountStore = SavedAccountStore(application)
    private val securityPreferencesStore = SecurityPreferencesStore(application)
    private val recentRecipientsStore = RecentRecipientsStore(application)

    // Mutex to guard against concurrent or duplicate authentication submissions
    private val authMutex = Mutex()
    private val transferMutex = Mutex()
    private val fundingMutex = Mutex()
    private val virtualAccountMutex = Mutex()
    private val bankWithdrawalMutex = Mutex()
    private val airtimeMutex = Mutex()
    private val vtuCheckoutMutex = Mutex()
    private val billPaymentMutex = Mutex()
    private val pinMutationMutex = Mutex()
    private var pendingP2pTransferSignature: String? = null
    private var pendingP2pIdempotencyKey: String? = null
    private var pendingBankTransferSignature: String? = null
    private var pendingBankIdempotencyKey: String? = null
    private var pendingBillPaymentSignature: String? = null
    private var pendingBillPaymentIdempotencyKey: String? = null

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

    private val _passkeyRegistrationState = MutableStateFlow<PasskeyRegistrationState>(PasskeyRegistrationState.Idle)
    val passkeyRegistrationState: StateFlow<PasskeyRegistrationState> = _passkeyRegistrationState.asStateFlow()

    // OPay-style Session Lock & Quick Re-Login state
    private val _savedAccount = MutableStateFlow<SavedAccountProfile?>(savedAccountStore.getSavedAccount())
    val savedAccount: StateFlow<SavedAccountProfile?> = _savedAccount.asStateFlow()

    private val _isSessionLocked = MutableStateFlow(false)
    val isSessionLocked: StateFlow<Boolean> = _isSessionLocked.asStateFlow()

    private val _isUnlocking = MutableStateFlow(false)
    val isUnlocking: StateFlow<Boolean> = _isUnlocking.asStateFlow()

    private val _lockScreenError = MutableStateFlow<String?>(null)
    val lockScreenError: StateFlow<String?> = _lockScreenError.asStateFlow()

    val hasActiveOrRefreshableSession: Boolean
        get() = isSupabaseAuthenticated || supabaseAuthRepository.getCurrentSession() != null

    private var vtuPollingJob: kotlinx.coroutines.Job? = null
    private var fetchPlansJob: kotlinx.coroutines.Job? = null
    private var fetchVtpassDataJob: kotlinx.coroutines.Job? = null
    private var fetchVtpassCableJob: kotlinx.coroutines.Job? = null
    private var fetchBanksJob: kotlinx.coroutines.Job? = null
    private var bankResolveJob: kotlinx.coroutines.Job? = null
    private var p2pResolveJob: kotlinx.coroutines.Job? = null

    // Live VTpass Variations (Data Bundles & Cable TV Bouquets)
    private val _vtpassDataPlans = MutableStateFlow<List<VtpassVariationOption>>(emptyList())
    val vtpassDataPlans: StateFlow<List<VtpassVariationOption>> = _vtpassDataPlans.asStateFlow()

    private val _isLoadingVtpassDataPlans = MutableStateFlow(false)
    val isLoadingVtpassDataPlans: StateFlow<Boolean> = _isLoadingVtpassDataPlans.asStateFlow()

    private val _vtpassDataPlansError = MutableStateFlow<String?>(null)
    val vtpassDataPlansError: StateFlow<String?> = _vtpassDataPlansError.asStateFlow()

    private val _vtpassCablePlans = MutableStateFlow<List<VtpassVariationOption>>(emptyList())
    val vtpassCablePlans: StateFlow<List<VtpassVariationOption>> = _vtpassCablePlans.asStateFlow()

    private val _isLoadingVtpassCablePlans = MutableStateFlow(false)
    val isLoadingVtpassCablePlans: StateFlow<Boolean> = _isLoadingVtpassCablePlans.asStateFlow()

    private val _vtpassCablePlansError = MutableStateFlow<String?>(null)
    val vtpassCablePlansError: StateFlow<String?> = _vtpassCablePlansError.asStateFlow()

    private val bankDirectoryPrefs by lazy {
        getApplication<Application>().getSharedPreferences("rimont_nigerian_banks_cache", android.content.Context.MODE_PRIVATE)
    }

    private val _nigerianBanks = MutableStateFlow<List<NigerianBankOption>>(loadCachedBanksOrFallback())
    val nigerianBanks: StateFlow<List<NigerianBankOption>> = _nigerianBanks.asStateFlow()

    private val _isLoadingBanks = MutableStateFlow(false)
    val isLoadingBanks: StateFlow<Boolean> = _isLoadingBanks.asStateFlow()

    private val _bankNameResolutionState = MutableStateFlow<BankNameResolutionState>(BankNameResolutionState.Idle)
    val bankNameResolutionState: StateFlow<BankNameResolutionState> = _bankNameResolutionState.asStateFlow()

    // Sprint 2: Server-backed 4-digit Transaction PIN & Biometric preferences (declared before init{})
    private val _hasTransactionPin = MutableStateFlow<Boolean?>(null)
    val hasTransactionPin: StateFlow<Boolean?> = _hasTransactionPin.asStateFlow()

    private val _hasCheckedCloudPinStatus = MutableStateFlow(false)
    val hasCheckedCloudPinStatus: StateFlow<Boolean> = _hasCheckedCloudPinStatus.asStateFlow()

    private val _onboardingPinSetupDismissed = MutableStateFlow(false)
    val onboardingPinSetupDismissed: StateFlow<Boolean> = _onboardingPinSetupDismissed.asStateFlow()

    private val _fingerprintLoginEnabled = MutableStateFlow(false)
    val fingerprintLoginEnabled: StateFlow<Boolean> = _fingerprintLoginEnabled.asStateFlow()

    private val _fingerprintTransferEnabled = MutableStateFlow(false)
    val fingerprintTransferEnabled: StateFlow<Boolean> = _fingerprintTransferEnabled.asStateFlow()

    private val _pinOperationState = MutableStateFlow<PinOperationState>(PinOperationState.Idle)
    val pinOperationState: StateFlow<PinOperationState> = _pinOperationState.asStateFlow()

    // Sprint 3: RimontPay 10-digit Account Number, optional @username tag, P2P lookup & recent recipients
    private val _rimontAccountNumber = MutableStateFlow("")
    val rimontAccountNumber: StateFlow<String> = _rimontAccountNumber.asStateFlow()

    private val _usernameTag = MutableStateFlow<String?>(null)
    val usernameTag: StateFlow<String?> = _usernameTag.asStateFlow()

    private val _p2pLookupState = MutableStateFlow<P2pLookupState>(P2pLookupState.Idle)
    val p2pLookupState: StateFlow<P2pLookupState> = _p2pLookupState.asStateFlow()

    private val _recentP2pRecipients = MutableStateFlow<List<RecentP2pRecipient>>(emptyList())
    val recentP2pRecipients: StateFlow<List<RecentP2pRecipient>> = _recentP2pRecipients.asStateFlow()

    // Flow bindings from database bound strictly to authenticated user session
    // Declared BEFORE init {} so collectors launched inside init never observe an uninitialized null StateFlow.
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

    init {
        checkExistingSession()
        purgeFakeInitialBalance()
        viewModelScope.launch {
            repository.ensureBillerPlansSeeded()
        }
        viewModelScope.launch {
            var lastSyncedUserId: String? = null
            var syncJob: kotlinx.coroutines.Job? = null
            var realtimeSyncJob: kotlinx.coroutines.Job? = null
            authState.collect { state ->
                val session = (state as? AuthState.Authenticated)?.supabaseSession
                repository.currentUserId = session?.userId
                if (session != null && session.userId.isNotBlank()) {
                    val savedPrefs = securityPreferencesStore.getPreferences(session.userId)
                    _fingerprintLoginEnabled.value = savedPrefs.fingerprintLoginEnabled
                    _fingerprintTransferEnabled.value = savedPrefs.fingerprintTransferEnabled
                    _recentP2pRecipients.value = recentRecipientsStore.getRecentRecipients(session.userId)
                    if (_hasTransactionPin.value == null && savedPrefs.hasTransactionPin) {
                        _hasTransactionPin.value = true
                    }
                    if (_rimontAccountNumber.value.isBlank()) {
                        _rimontAccountNumber.value = savedPrefs.rimontAccountNumber.takeIf { it.length == 10 }
                            ?: P2pIdentifierUtils.deriveFallbackRimontAccountNumber(session.phone, session.userId)
                    }
                    if (_usernameTag.value == null && !savedPrefs.usernameTag.isNullOrBlank()) {
                        _usernameTag.value = savedPrefs.usernameTag
                    }

                    persistSavedAccountSnapshot(session, userProfile.value)
                    if (session.userId != lastSyncedUserId) {
                        lastSyncedUserId = session.userId
                        _onboardingPinSetupDismissed.value = false
                        _hasCheckedCloudPinStatus.value = false
                        syncJob?.cancel()
                        syncJob = launch {
                            val syncResult = supabaseLedgerRepository.syncAccountFromCloud(session)
                            syncResult.onSuccess { summary ->
                                _hasTransactionPin.value = summary.hasTransactionPin
                                _hasCheckedCloudPinStatus.value = true
                                if (summary.rimontAccountNumber.length == 10) {
                                    _rimontAccountNumber.value = summary.rimontAccountNumber
                                }
                                _usernameTag.value = summary.usernameTag
                                val currentPrefs = securityPreferencesStore.getPreferences(session.userId)
                                securityPreferencesStore.savePreferences(
                                    currentPrefs.copy(
                                        hasTransactionPin = summary.hasTransactionPin,
                                        rimontAccountNumber = summary.rimontAccountNumber.ifBlank { currentPrefs.rimontAccountNumber },
                                        usernameTag = summary.usernameTag ?: currentPrefs.usernameTag
                                    )
                                )
                            }.onFailure {
                                val pinCheck = supabaseLedgerRepository.fetchHasTransactionPin(session.userId)
                                pinCheck.onSuccess { hasPin ->
                                    _hasTransactionPin.value = hasPin
                                    _hasCheckedCloudPinStatus.value = true
                                    val currentPrefs = securityPreferencesStore.getPreferences(session.userId)
                                    if (currentPrefs.hasTransactionPin != hasPin) {
                                        securityPreferencesStore.savePreferences(
                                            currentPrefs.copy(hasTransactionPin = hasPin)
                                        )
                                    }
                                }
                            }
                            val updatedProfile = repository.getUserProfileSnapshot(session.userId)
                            persistSavedAccountSnapshot(session, updatedProfile)
                            loadVtuOrders()
                            loadNigerianBanks()
                        }
                        realtimeSyncJob?.cancel()
                        realtimeSyncJob = if (RimontSupabaseClient.isPublishableKeyConfigured()) {
                            launch {
                                while (isActive) {
                                    try {
                                        supabaseLedgerRepository
                                            .observeWalletAndLedgerRealtime(session.userId)
                                            .collect { changedTable ->
                                                Log.d(
                                                    "RimontViewModel",
                                                    "Realtime $changedTable change detected; syncing NGN wallet & ledger."
                                                )
                                                delay(200L)
                                                refreshAuthoritativeWallet()
                                            }
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Log.w(
                                            "RimontViewModel",
                                            "Realtime wallet/ledger listener disconnected (${e.message}); retrying in 5s."
                                        )
                                    }
                                    delay(5_000L)
                                }
                            }
                        } else {
                            null
                        }
                    }
                } else {
                    lastSyncedUserId = null
                    syncJob?.cancel()
                    syncJob = null
                    realtimeSyncJob?.cancel()
                    realtimeSyncJob = null
                    vtuPollingJob?.cancel()
                    vtuPollingJob = null
                    p2pResolveJob?.cancel()
                    p2pResolveJob = null
                    _vtuOrders.value = emptyList()
                    _vtuCheckoutState.value = VtuCheckoutState.Idle
                    _dataPlans.value = emptyList()
                    _virtualAccountState.value = VirtualAccountState.Idle
                    _p2pLookupState.value = P2pLookupState.Idle
                    if (!_isSessionLocked.value) {
                        _hasTransactionPin.value = null
                        _hasCheckedCloudPinStatus.value = false
                        _onboardingPinSetupDismissed.value = false
                        _fingerprintLoginEnabled.value = false
                        _fingerprintTransferEnabled.value = false
                        _rimontAccountNumber.value = ""
                        _usernameTag.value = null
                        _recentP2pRecipients.value = emptyList()
                    }
                }
            }
        }
        viewModelScope.launch {
            userProfile.collect { profile ->
                val session = currentSupabaseSession
                if (session != null && profile != null && profile.userId == session.userId) {
                    persistSavedAccountSnapshot(session, profile)
                }
            }
        }
    }

    private fun persistSavedAccountSnapshot(session: SupabaseUserSession, profile: UserProfile?) {
        if (session.userId.isBlank() || session.userId == com.example.data.LEGACY_USER_ID) return
        val existing = _savedAccount.value?.takeIf { it.userId == session.userId }
        val resolvedName = profile?.fullName?.takeIf { it.isNotBlank() }
            ?: session.fullName?.takeIf { it.isNotBlank() }
            ?: existing?.fullName?.takeIf { it.isNotBlank() }
            ?: session.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: session.phone?.takeIf { it.isNotBlank() }
            ?: "RimontPay User"
        val resolvedEmail = session.email?.takeIf { it.isNotBlank() }
            ?: profile?.email?.takeIf { it.isNotBlank() }
            ?: existing?.email.orEmpty()
        val resolvedPhone = session.phone?.takeIf { it.isNotBlank() }
            ?: profile?.phoneNumber?.takeIf { it.isNotBlank() }
            ?: existing?.phoneNumber.orEmpty()

        val updated = SavedAccountProfile(
            userId = session.userId,
            fullName = resolvedName,
            email = resolvedEmail,
            phoneNumber = resolvedPhone,
            avatarInitials = SavedAccountProfile.computeInitials(resolvedName),
            avatarUrl = existing?.avatarUrl,
            lastSignedInEpochMs = System.currentTimeMillis()
        )
        savedAccountStore.saveAccount(updated)
        _savedAccount.value = updated
    }

    private val walletSyncMutex = Mutex()

    fun refreshAuthoritativeWallet(showLoading: Boolean = false) {
        val session = currentSupabaseSession ?: return
        viewModelScope.launch {
            if (showLoading) {
                _isRefreshingBalance.value = true
            }
            try {
                walletSyncMutex.withLock {
                    supabaseLedgerRepository.syncAccountFromCloud(session).onSuccess { summary ->
                        if (summary.rimontAccountNumber.length == 10) {
                            _rimontAccountNumber.value = summary.rimontAccountNumber
                        }
                        if (!summary.usernameTag.isNullOrBlank()) {
                            _usernameTag.value = summary.usernameTag
                        }
                    }
                    loadVtuOrders()
                }
            } finally {
                if (showLoading) {
                    _isRefreshingBalance.value = false
                }
            }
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
                val existingSaved = savedAccountStore.getSavedAccount()
                _savedAccount.value = existingSaved
                if (existingSaved != null && existingSaved.userId.isNotBlank()) {
                    val savedPrefs = securityPreferencesStore.getPreferences(existingSaved.userId)
                    _fingerprintLoginEnabled.value = savedPrefs.fingerprintLoginEnabled
                    _fingerprintTransferEnabled.value = savedPrefs.fingerprintTransferEnabled
                }
                val restored = restoreSupabaseSessionInternal()
                if (restored || existingSaved != null) {
                    val activeSession = currentSupabaseSession
                    if (activeSession != null && existingSaved == null) {
                        val localProfile = repository.getUserProfileSnapshot(activeSession.userId)
                        persistSavedAccountSnapshot(activeSession, localProfile)
                    }
                    _isSessionLocked.value = true
                } else {
                    _isSessionLocked.value = false
                }
            } finally {
                _isSessionRestoring.value = false
            }
        }
    }

    /**
     * Locks the active or saved session when the app is minimized/backgrounded (ON_STOP)
     * so returning to the app shows the OPay-style Quick Re-Login screen instead of exposing
     * account balances or resetting to the full login flow.
     */
    fun onAppBackgrounded() {
        if (isSupabaseAuthenticated || _savedAccount.value != null) {
            _lockScreenError.value = null
            _isSessionLocked.value = true
        }
    }

    fun clearLockScreenError() {
        _lockScreenError.value = null
    }

    fun reportLockScreenError(message: String) {
        _lockScreenError.value = message
    }

    /**
     * Unlocks the Quick Re-Login screen after a verified Android BiometricPrompt check,
     * requiring a valid active or refreshable Supabase session.
     */
    fun unlockWithBiometricSuccess() {
        if (_isUnlocking.value) return
        viewModelScope.launch {
            _isUnlocking.value = true
            _lockScreenError.value = null
            try {
                val current = supabaseAuthRepository.getCurrentSession()
                if (current != null) {
                    _authState.value = AuthState.Authenticated(supabaseSession = current)
                    _isSessionLocked.value = false
                    refreshAuthoritativeWallet()
                } else if (restoreSupabaseSessionInternal()) {
                    _isSessionLocked.value = false
                    refreshAuthoritativeWallet()
                } else {
                    _lockScreenError.value = "Your session expired. Please unlock using your Password or Passkey."
                }
            } catch (e: Exception) {
                Log.w("RimontViewModel", "Biometric unlock check failed: ${e.message}")
                _lockScreenError.value = "Unable to restore session. Please enter your Password or use Passkey."
            } finally {
                _isUnlocking.value = false
            }
        }
    }

    /**
     * Unlocks the Quick Re-Login screen by verifying only the user's password against
     * Supabase Auth using the persisted saved account email.
     */
    fun unlockWithPassword(password: String) {
        val email = _savedAccount.value?.email?.trim().orEmpty()
        if (email.isBlank() || !email.contains("@")) {
            _lockScreenError.value = "No email address is linked to this saved profile. Please use Passkey or Switch Account."
            return
        }
        if (password.isBlank()) {
            _lockScreenError.value = "Please enter your password to unlock."
            return
        }
        if (!authMutex.tryLock()) {
            return
        }
        viewModelScope.launch {
            _isUnlocking.value = true
            _lockScreenError.value = null
            try {
                when (val result = supabaseAuthRepository.signInWithEmail(email, password)) {
                    is SupabaseAuthResult.Authenticated -> {
                        _authState.value = AuthState.Authenticated(supabaseSession = result.session)
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
                        refreshAuthoritativeWallet()
                    }
                    is SupabaseAuthResult.Error -> {
                        _lockScreenError.value = result.message
                    }
                    else -> {
                        _lockScreenError.value = "Unable to verify password. Please try again."
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected error unlocking with password", e)
                _lockScreenError.value = e.localizedMessage ?: "Password verification failed."
            } finally {
                _isUnlocking.value = false
                authMutex.unlock()
            }
        }
    }

    /**
     * Unlocks the Quick Re-Login screen using a WebAuthn Passkey via Credential Manager.
     */
    fun unlockWithPasskey(
        onCredentialPrompt: suspend (optionsJson: String) -> PasskeyPromptResult
    ) {
        if (!authMutex.tryLock()) {
            return
        }
        viewModelScope.launch {
            _isUnlocking.value = true
            _lockScreenError.value = null
            try {
                when (val optionsResult = supabaseAuthRepository.getPasskeyAuthenticationOptions()) {
                    is PasskeyOptionsResult.Error -> {
                        _lockScreenError.value = optionsResult.message
                    }
                    is PasskeyOptionsResult.Ready -> {
                        when (val promptOutcome = onCredentialPrompt(optionsResult.optionsJson)) {
                            is PasskeyPromptResult.Cancelled -> {
                                _lockScreenError.value = null
                            }
                            is PasskeyPromptResult.Failure -> {
                                _lockScreenError.value = promptOutcome.message
                            }
                            is PasskeyPromptResult.Success -> {
                                when (val verifyResult = supabaseAuthRepository.verifyPasskeyAuthentication(
                                    challengeId = optionsResult.challengeId,
                                    credentialJson = promptOutcome.credentialJson
                                )) {
                                    is SupabaseAuthResult.Authenticated -> {
                                        _authState.value = AuthState.Authenticated(supabaseSession = verifyResult.session)
                                        _isSessionLocked.value = false
                                        _lockScreenError.value = null
                                        refreshAuthoritativeWallet()
                                    }
                                    is SupabaseAuthResult.Error -> {
                                        _lockScreenError.value = verifyResult.message
                                    }
                                    else -> {
                                        _lockScreenError.value = "Passkey verification failed."
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected error unlocking with Passkey", e)
                _lockScreenError.value = e.localizedMessage ?: "Passkey unlock failed."
            } finally {
                _isUnlocking.value = false
                authMutex.unlock()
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
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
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
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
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
     * Unified Sign-Up collecting Full Name, Nigerian Phone Number (auto-converted into 10-digit
     * `rimont_account_number`), Email Address, and Password via standard Supabase Email + Password auth,
     * never invoking SMS OTP.
     */
    fun signUpUnified(fullName: String, phone: String, email: String, password: String) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate unified sign up rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val sanitizedName = fullName.trim().replace(Regex("\\s+"), " ")
                if (sanitizedName.length < 2) {
                    _authState.value = AuthState.Error(
                        message = "Please enter your full name.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                val normalizedPhone = SupabaseAuthRepository.normalizePhoneE164(phone)
                val rimontAcc = normalizedPhone?.let { SupabaseAuthRepository.deriveRimontAccountNumberFromPhone(it) }
                if (normalizedPhone == null || rimontAcc == null) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid Nigerian phone number (e.g. 08031234567).",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                val sanitizedEmail = email.trim().lowercase()
                if (!SupabaseAuthRepository.isValidEmailFormat(sanitizedEmail)) {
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
                when (val result = supabaseAuthRepository.signUpWithDetails(
                    fullName = sanitizedName,
                    phone = normalizedPhone,
                    email = sanitizedEmail,
                    password = password
                )) {
                    is SupabaseAuthResult.Authenticated -> {
                        _rimontAccountNumber.value = rimontAcc
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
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
                Log.e("RimontViewModel", "Unexpected exception during signUpUnified", e)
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
     * Unified Sign-In accepting either an Email Address or Nigerian Phone Number alongside Password.
     * If a phone number is entered, resolves the linked email via `get_email_by_phone` RPC and signs in
     * via Email + Password without ever triggering SMS OTP.
     */
    fun signInUnified(identifier: String, password: String) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate unified sign in rejected.")
            return
        }
        viewModelScope.launch {
            try {
                val trimmed = identifier.trim()
                if (trimmed.isBlank()) {
                    _authState.value = AuthState.Error(
                        message = "Please enter your email address or phone number.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                val isEmail = trimmed.contains("@")
                if (isEmail && !SupabaseAuthRepository.isValidEmailFormat(trimmed)) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid email address.",
                        code = SupabaseAuthErrorCode.INVALID_CREDENTIALS
                    )
                    return@launch
                }
                if (!isEmail && SupabaseAuthRepository.normalizePhoneE164(trimmed) == null) {
                    _authState.value = AuthState.Error(
                        message = "Please enter a valid email address or Nigerian phone number (e.g. 08031234567).",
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
                when (val result = supabaseAuthRepository.signInWithIdentifier(trimmed, password)) {
                    is SupabaseAuthResult.Authenticated -> {
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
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
                Log.e("RimontViewModel", "Unexpected exception during signInUnified", e)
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
     * Authenticates a user using a WebAuthn Passkey via Jetpack Credential Manager
     * and Supabase Auth Passkeys (`/auth/v1/passkeys/authentication/...`).
     */
    fun signInWithPasskey(
        onCredentialPrompt: suspend (optionsJson: String) -> PasskeyPromptResult
    ) {
        if (!authMutex.tryLock()) {
            Log.w("RimontViewModel", "Authentication operation in progress; duplicate passkey sign-in rejected.")
            return
        }
        viewModelScope.launch {
            try {
                _authState.value = AuthState.Authenticating
                when (val optionsResult = supabaseAuthRepository.getPasskeyAuthenticationOptions()) {
                    is PasskeyOptionsResult.Error -> {
                        _authState.value = AuthState.Error(
                            message = optionsResult.message,
                            code = optionsResult.code
                        )
                    }
                    is PasskeyOptionsResult.Ready -> {
                        when (val promptOutcome = onCredentialPrompt(optionsResult.optionsJson)) {
                            is PasskeyPromptResult.Cancelled -> {
                                _authState.value = AuthState.Unauthenticated
                            }
                            is PasskeyPromptResult.Failure -> {
                                _authState.value = AuthState.Error(
                                    message = promptOutcome.message,
                                    code = promptOutcome.code
                                )
                            }
                            is PasskeyPromptResult.Success -> {
                                _authState.value = AuthState.Verifying
                                when (val verifyResult = supabaseAuthRepository.verifyPasskeyAuthentication(
                                    challengeId = optionsResult.challengeId,
                                    credentialJson = promptOutcome.credentialJson
                                )) {
                                    is SupabaseAuthResult.Authenticated -> {
                                        _isSessionLocked.value = false
                                        _lockScreenError.value = null
                                        _authState.value = AuthState.Authenticated(supabaseSession = verifyResult.session)
                                    }
                                    is SupabaseAuthResult.Error -> {
                                        _authState.value = AuthState.Error(
                                            message = verifyResult.message,
                                            code = verifyResult.code
                                        )
                                    }
                                    else -> {
                                        _authState.value = AuthState.Error(
                                            message = "Unexpected passkey verification result.",
                                            code = SupabaseAuthErrorCode.UNKNOWN
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during signInWithPasskey", e)
                _authState.value = AuthState.Error(
                    message = e.message ?: "Passkey sign-in failed unexpectedly.",
                    code = SupabaseAuthErrorCode.UNKNOWN
                )
            } finally {
                authMutex.unlock()
            }
        }
    }

    fun resetPasskeyRegistrationState() {
        _passkeyRegistrationState.value = PasskeyRegistrationState.Idle
    }

    /**
     * Registers a new biometric Passkey for the currently authenticated user account.
     */
    fun registerPasskey(
        friendlyName: String? = null,
        onCredentialPrompt: suspend (optionsJson: String) -> PasskeyPromptResult
    ) {
        if (!authMutex.tryLock()) {
            return
        }
        viewModelScope.launch {
            try {
                _passkeyRegistrationState.value = PasskeyRegistrationState.Processing
                when (val optionsResult = supabaseAuthRepository.getPasskeyRegistrationOptions()) {
                    is PasskeyOptionsResult.Error -> {
                        _passkeyRegistrationState.value = PasskeyRegistrationState.Error(optionsResult.message)
                    }
                    is PasskeyOptionsResult.Ready -> {
                        when (val promptOutcome = onCredentialPrompt(optionsResult.optionsJson)) {
                            is PasskeyPromptResult.Cancelled -> {
                                _passkeyRegistrationState.value = PasskeyRegistrationState.Idle
                            }
                            is PasskeyPromptResult.Failure -> {
                                _passkeyRegistrationState.value = PasskeyRegistrationState.Error(promptOutcome.message)
                            }
                            is PasskeyPromptResult.Success -> {
                                when (val verifyResult = supabaseAuthRepository.verifyPasskeyRegistration(
                                    challengeId = optionsResult.challengeId,
                                    credentialJson = promptOutcome.credentialJson,
                                    friendlyName = friendlyName
                                )) {
                                    is SupabaseAuthResult.OtpSent -> {
                                        _passkeyRegistrationState.value = PasskeyRegistrationState.Success(verifyResult.message)
                                    }
                                    is SupabaseAuthResult.Error -> {
                                        _passkeyRegistrationState.value = PasskeyRegistrationState.Error(verifyResult.message)
                                    }
                                    else -> {
                                        _passkeyRegistrationState.value = PasskeyRegistrationState.Success("Passkey registered successfully.")
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during registerPasskey", e)
                _passkeyRegistrationState.value = PasskeyRegistrationState.Error(
                    e.localizedMessage ?: "Failed to register passkey."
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
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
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
                        _isSessionLocked.value = false
                        _lockScreenError.value = null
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
        _isSessionLocked.value = false
        _lockScreenError.value = null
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
        setFingerprintLoginEnabled(enabled)
    }

    fun setFingerprintLoginEnabled(enabled: Boolean) {
        _fingerprintLoginEnabled.value = enabled
        val userId = currentSupabaseSession?.userId ?: _savedAccount.value?.userId
        if (!userId.isNullOrBlank()) {
            val current = securityPreferencesStore.getPreferences(userId)
            securityPreferencesStore.savePreferences(
                current.copy(fingerprintLoginEnabled = enabled)
            )
        }
        viewModelScope.launch {
            try {
                val profile = repository.getUserProfileSnapshot() ?: return@launch
                repository.updateBiometrics(enabled, profile)
            } catch (e: Exception) {
                Log.w("RimontViewModel", "Failed updating biometric login pref: ${e.message}")
            }
        }
    }

    fun setFingerprintTransferEnabled(enabled: Boolean) {
        _fingerprintTransferEnabled.value = enabled
        val userId = currentSupabaseSession?.userId ?: _savedAccount.value?.userId
        if (!userId.isNullOrBlank()) {
            val current = securityPreferencesStore.getPreferences(userId)
            securityPreferencesStore.savePreferences(
                current.copy(fingerprintTransferEnabled = enabled)
            )
        }
    }

    fun logout() {
        _isSessionLocked.value = false
        _lockScreenError.value = null
        _isUnlocking.value = false
        _savedAccount.value = null
        savedAccountStore.clear()
        _hasTransactionPin.value = null
        _hasCheckedCloudPinStatus.value = false
        _onboardingPinSetupDismissed.value = false
        _fingerprintLoginEnabled.value = false
        _fingerprintTransferEnabled.value = false
        _pinOperationState.value = PinOperationState.Idle
        _rimontAccountNumber.value = ""
        _usernameTag.value = null
        _p2pLookupState.value = P2pLookupState.Idle
        _recentP2pRecipients.value = emptyList()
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
                val res = walletSyncMutex.withLock {
                    supabaseLedgerRepository.syncAccountFromCloud(session)
                }
                res.onSuccess { summary ->
                    if (summary.rimontAccountNumber.length == 10) {
                        _rimontAccountNumber.value = summary.rimontAccountNumber
                    }
                    if (!summary.usernameTag.isNullOrBlank()) {
                        _usernameTag.value = summary.usernameTag
                    }
                }
                loadVtuOrders()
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

    fun resolveVtpassServiceId(billType: String, provider: String): String {
        val typeUpper = billType.trim().uppercase()
        val p = provider.trim().lowercase()
        return when (typeUpper) {
            "AIRTIME" -> when {
                p.contains("mtn") -> "mtn"
                p.contains("airtel") -> "airtel"
                p.contains("glo") -> "glo"
                p.contains("9mobile") || p.contains("etisalat") -> "etisalat"
                else -> p
            }
            "DATA" -> when {
                p.endsWith("-data") -> p
                p.contains("mtn") -> "mtn-data"
                p.contains("airtel") -> "airtel-data"
                p.contains("glo") -> "glo-data"
                p.contains("9mobile") || p.contains("etisalat") -> "etisalat-data"
                else -> p
            }
            "CABLE" -> when {
                p.contains("dstv") -> "dstv"
                p.contains("gotv") -> "gotv"
                p.contains("startimes") -> "startimes"
                p.contains("showmax") -> "showmax"
                else -> p
            }
            "ELECTRICITY" -> when {
                p.endsWith("-electric") -> p
                p.contains("ikeja") || p.contains("ikedc") -> "ikeja-electric"
                p.contains("eko") || p.contains("ekedc") -> "eko-electric"
                p.contains("abuja") || p.contains("aedc") -> "abuja-electric"
                p.contains("kano") || p.contains("kedco") -> "kano-electric"
                p.contains("ibadan") || p.contains("ibedc") -> "ibadan-electric"
                p.contains("port harcourt") || p.contains("portharcourt") || p.contains("phed") -> "portharcourt-electric"
                p.contains("jos") || p.contains("jed") -> "jos-electric"
                p.contains("kaduna") || p.contains("kaedco") -> "kaduna-electric"
                p.contains("enugu") || p.contains("eedc") -> "enugu-electric"
                p.contains("benin") || p.contains("bedc") -> "benin-electric"
                p.contains("yola") || p.contains("yedc") -> "yola-electric"
                p.contains("aba") || p.contains("abapower") -> "aba-electric"
                else -> p
            }
            else -> p
        }
    }

    fun loadVtpassVariations(billType: String, provider: String) {
        val cleanType = billType.trim().uppercase()
        val serviceId = resolveVtpassServiceId(cleanType, provider)
        if (cleanType == "DATA") {
            fetchVtpassDataJob?.cancel()
            fetchVtpassDataJob = viewModelScope.launch {
                _isLoadingVtpassDataPlans.value = true
                _vtpassDataPlansError.value = null
                supabaseLedgerRepository.fetchVtpassVariations("DATA", serviceId).fold(
                    onSuccess = { res ->
                        _vtpassDataPlans.value = res.variations
                    },
                    onFailure = { err ->
                        _vtpassDataPlans.value = emptyList()
                        _vtpassDataPlansError.value = err.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to load $provider data bundles."
                    }
                )
                _isLoadingVtpassDataPlans.value = false
            }
        } else if (cleanType == "CABLE") {
            fetchVtpassCableJob?.cancel()
            fetchVtpassCableJob = viewModelScope.launch {
                _isLoadingVtpassCablePlans.value = true
                _vtpassCablePlansError.value = null
                supabaseLedgerRepository.fetchVtpassVariations("CABLE", serviceId).fold(
                    onSuccess = { res ->
                        _vtpassCablePlans.value = res.variations
                    },
                    onFailure = { err ->
                        _vtpassCablePlans.value = emptyList()
                        _vtpassCablePlansError.value = err.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to load $provider bouquets."
                    }
                )
                _isLoadingVtpassCablePlans.value = false
            }
        }
    }

    // Verify Electricity Meter Number via live VTpass Edge Function
    fun verifyElectricityMeter(
        provider: String,
        meterNumber: String,
        meterType: String = "prepaid",
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val serviceId = resolveVtpassServiceId("ELECTRICITY", provider)
            supabaseLedgerRepository.verifyVtpassBiller(
                billType = "ELECTRICITY",
                serviceId = serviceId,
                billersCode = meterNumber.trim(),
                type = meterType.lowercase()
            ).fold(
                onSuccess = { verified ->
                    val display = listOfNotNull(
                        verified.customerName.takeIf { it.isNotBlank() },
                        verified.address?.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    onResult(true, display)
                },
                onFailure = { error ->
                    onResult(false, error.message?.takeIf { it.isNotBlank() } ?: "Meter verification failed.")
                }
            )
        }
    }

    // Verify Cable Smartcard via live VTpass Edge Function
    fun verifyCableSmartcard(
        provider: String,
        smartcard: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val serviceId = resolveVtpassServiceId("CABLE", provider)
            supabaseLedgerRepository.verifyVtpassBiller(
                billType = "CABLE",
                serviceId = serviceId,
                billersCode = smartcard.trim()
            ).fold(
                onSuccess = { verified ->
                    val bouquetNote = verified.currentBouquet?.takeIf { it.isNotBlank() }?.let { " • Current: $it" }.orEmpty()
                    onResult(true, "${verified.customerName}$bouquetNote")
                },
                onFailure = { error ->
                    onResult(false, error.message?.takeIf { it.isNotBlank() } ?: "Smartcard verification failed.")
                }
            )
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

    fun resetP2pLookupState() {
        p2pResolveJob?.cancel()
        p2pResolveJob = null
        _p2pLookupState.value = P2pLookupState.Idle
    }

    fun resolveP2pRecipient(rawIdentifier: String) {
        val trimmed = rawIdentifier.trim()
        if (trimmed.isBlank()) {
            resetP2pLookupState()
            return
        }
        val session = currentSupabaseSession
        if (session == null) {
            _p2pLookupState.value = P2pLookupState.Error("Your session has expired. Please sign in again.")
            return
        }
        val profile = userProfile.value
        if (P2pIdentifierUtils.isSelfIdentifier(
                rawIdentifier = trimmed,
                ownUserId = session.userId,
                ownAccountNumber = _rimontAccountNumber.value,
                ownUsernameTag = _usernameTag.value,
                ownPhone = profile?.phoneNumber ?: session.phone,
                ownEmail = profile?.email ?: session.email
            )
        ) {
            p2pResolveJob?.cancel()
            _p2pLookupState.value = P2pLookupState.Error(
                "You cannot transfer money to your own RimontPay wallet."
            )
            return
        }

        p2pResolveJob?.cancel()
        p2pResolveJob = viewModelScope.launch {
            _p2pLookupState.value = P2pLookupState.Loading
            val normalized = P2pIdentifierUtils.normalizeIdentifierForLookup(trimmed)
            val result = supabaseLedgerRepository.lookupP2pRecipient(normalized)
            result.fold(
                onSuccess = { recipient ->
                    if (recipient == null) {
                        _p2pLookupState.value = P2pLookupState.Error(
                            "No RimontPay account matched \"$trimmed\"."
                        )
                    } else if (recipient.recipientUserId == session.userId) {
                        _p2pLookupState.value = P2pLookupState.Error(
                            "You cannot transfer money to your own RimontPay wallet."
                        )
                    } else {
                        _p2pLookupState.value = P2pLookupState.Verified(recipient)
                    }
                },
                onFailure = { err ->
                    _p2pLookupState.value = P2pLookupState.Error(
                        err.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to verify recipient right now."
                    )
                }
            )
        }
    }

    fun sendP2pInstantTransfer(
        recipient: P2pRecipientDto,
        amount: Double,
        narration: String? = null,
        pinOrBiometricVerified: Boolean = true
    ) {
        if (!transferMutex.tryLock()) {
            Log.w("RimontViewModel", "Instant P2P transfer in progress; duplicate submission rejected.")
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
                if (recipient.recipientUserId == session.userId) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "You cannot transfer money to your own RimontPay wallet."
                    )
                    return@launch
                }
                if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Please enter a valid transfer amount greater than ₦0.00."
                    )
                    return@launch
                }
                if (!pinOrBiometricVerified) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Transfer authorization via Fingerprint or 4-digit PIN is required."
                    )
                    return@launch
                }

                val targetIdentifier = recipient.rimontAccountNumber.takeIf { it.isNotBlank() }
                    ?: recipient.usernameTag?.takeIf { it.isNotBlank() }?.let { "@${it.removePrefix("@")}" }
                    ?: recipient.phoneE164.takeIf { it.isNotBlank() }
                    ?: ""

                if (targetIdentifier.isBlank()) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Missing verified RimontPay recipient identifier."
                    )
                    return@launch
                }

                val cleanNarration = narration?.trim()?.takeIf { it.isNotBlank() }
                val signature = "${recipient.recipientUserId}|$targetIdentifier|$amount|${cleanNarration.orEmpty()}"
                val idempotencyKey = if (pendingP2pTransferSignature == signature && pendingP2pIdempotencyKey != null) {
                    pendingP2pIdempotencyKey!!
                } else {
                    "p2p-instant-${UUID.randomUUID()}".also { newKey ->
                        pendingP2pTransferSignature = signature
                        pendingP2pIdempotencyKey = newKey
                    }
                }

                _transactionStatus.value = TransactionStatus.Loading
                val result = supabaseLedgerRepository.transferP2pInstant(
                    recipientIdentifier = targetIdentifier,
                    amount = amount,
                    narration = cleanNarration,
                    idempotencyKey = idempotencyKey,
                    pinOrBiometricVerified = true,
                    fallbackRecipientPhone = recipient.phoneE164.takeIf { it.isNotBlank() }
                )

                result.fold(
                    onSuccess = { transfer ->
                        pendingP2pTransferSignature = null
                        pendingP2pIdempotencyKey = null

                        // Persist recipient to per-user encrypted recent recipients cache
                        val updatedRecents = recentRecipientsStore.recordRecipient(
                            ownerUserId = session.userId,
                            recipient = RecentP2pRecipient(
                                userId = recipient.recipientUserId,
                                fullName = transfer.recipientName?.takeIf { it.isNotBlank() }
                                    ?: recipient.fullName,
                                rimontAccountNumber = transfer.recipientAccountNumber.ifBlank {
                                    recipient.rimontAccountNumber
                                },
                                usernameTag = transfer.recipientUsernameTag ?: recipient.usernameTag,
                                phoneNumber = transfer.recipientPhone.ifBlank { recipient.phoneE164 },
                                emailMasked = recipient.emailMasked,
                                avatarInitials = recipient.resolvedInitials
                            )
                        )
                        _recentP2pRecipients.value = updatedRecents

                        try {
                            supabaseLedgerRepository.updateLocalWalletBalance(
                                userId = session.userId,
                                newBalance = transfer.newAvailableBalance
                            )
                        } catch (e: Exception) {
                            Log.w("RimontViewModel", "Local balance update warning: ${e.message}")
                        }

                        supabaseLedgerRepository.syncAccountFromCloud(session)

                        val recipientName = transfer.recipientName?.takeIf { it.isNotBlank() }
                            ?: recipient.fullName.ifBlank { targetIdentifier }
                        val acctDisplay = transfer.recipientAccountNumber.ifBlank {
                            recipient.rimontAccountNumber
                        }
                        val tagDisplay = (transfer.recipientUsernameTag ?: recipient.usernameTag)
                            ?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }?.let { " • @$it" }
                            .orEmpty()
                        val refDisplay = transfer.reference.ifBlank { transfer.journalId }

                        _transactionStatus.value = TransactionStatus.Success(
                            id = transfer.journalId,
                            type = "P2P_TRANSFER",
                            amount = transfer.amountTransferred,
                            title = "RimontPay Transfer Successful",
                            description = "₦${String.format(java.util.Locale.US, "%,.2f", transfer.amountTransferred)} sent instantly to $recipientName ($acctDisplay$tagDisplay)\nFee: ₦0.00 • Bal: ₦${String.format(java.util.Locale.US, "%,.2f", transfer.newAvailableBalance)}",
                            reference = refDisplay
                        )
                    },
                    onFailure = { error ->
                        viewModelScope.launch {
                            supabaseLedgerRepository.syncAccountFromCloud(session)
                        }
                        _transactionStatus.value = TransactionStatus.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                Log.e("RimontViewModel", "Unexpected exception during sendP2pInstantTransfer", e)
                _transactionStatus.value = TransactionStatus.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                transferMutex.unlock()
            }
        }
    }

    fun claimUsernameTag(rawTag: String, onComplete: (Boolean, String) -> Unit) {
        val normalized = P2pIdentifierUtils.normalizeUsernameTag(rawTag)
        if (normalized == null) {
            onComplete(false, "Username must be 3–24 characters using letters, numbers, or underscores.")
            return
        }
        val session = currentSupabaseSession
        if (session == null) {
            onComplete(false, "Your session has expired. Please sign in again.")
            return
        }
        viewModelScope.launch {
            val result = supabaseLedgerRepository.setUsernameTag(normalized)
            result.fold(
                onSuccess = { savedTag ->
                    _usernameTag.value = savedTag
                    val currentPrefs = securityPreferencesStore.getPreferences(session.userId)
                    securityPreferencesStore.savePreferences(currentPrefs.copy(usernameTag = savedTag))
                    onComplete(true, "@$savedTag saved to your RimontPay profile.")
                },
                onFailure = { err ->
                    onComplete(false, err.message?.takeIf { it.isNotBlank() } ?: "Could not save @username.")
                }
            )
        }
    }

    // Outbound Nigerian Bank Withdrawal via Supabase Edge Function
    private val _bankWithdrawalState = MutableStateFlow<BankWithdrawalState>(BankWithdrawalState.Idle)
    val bankWithdrawalState: StateFlow<BankWithdrawalState> = _bankWithdrawalState.asStateFlow()

    fun resetBankWithdrawalState() {
        _bankWithdrawalState.value = BankWithdrawalState.Idle
    }

    fun resetPinOperationState() {
        _pinOperationState.value = PinOperationState.Idle
    }

    fun dismissOnboardingPinSetup() {
        _onboardingPinSetupDismissed.value = true
    }

    fun createTransactionPin(
        pin: String,
        onSuccess: (() -> Unit)? = null
    ) {
        if (!pinMutationMutex.tryLock()) {
            return
        }
        viewModelScope.launch {
            try {
                _pinOperationState.value = PinOperationState.Processing
                val result = supabaseLedgerRepository.setTransactionPin(pin)
                result.fold(
                    onSuccess = {
                        _hasTransactionPin.value = true
                        _hasCheckedCloudPinStatus.value = true
                        _onboardingPinSetupDismissed.value = true
                        currentSupabaseSession?.userId?.takeIf { it.isNotBlank() }?.let { uid ->
                            val prefs = securityPreferencesStore.getPreferences(uid)
                            securityPreferencesStore.savePreferences(
                                prefs.copy(hasTransactionPin = true)
                            )
                        }
                        _pinOperationState.value = PinOperationState.Success("4-digit Transaction PIN created.")
                        onSuccess?.invoke()
                    },
                    onFailure = { err ->
                        _pinOperationState.value = PinOperationState.Error(
                            err.message?.takeIf { it.isNotBlank() }
                                ?: "Unable to create transaction PIN."
                        )
                    }
                )
            } finally {
                pinMutationMutex.unlock()
            }
        }
    }

    fun changeTransactionPin(
        currentPin: String,
        newPin: String,
        onSuccess: (() -> Unit)? = null
    ) {
        if (!pinMutationMutex.tryLock()) {
            return
        }
        viewModelScope.launch {
            try {
                _pinOperationState.value = PinOperationState.Processing
                val result = supabaseLedgerRepository.updateTransactionPin(currentPin, newPin)
                result.fold(
                    onSuccess = {
                        _hasTransactionPin.value = true
                        _hasCheckedCloudPinStatus.value = true
                        currentSupabaseSession?.userId?.takeIf { it.isNotBlank() }?.let { uid ->
                            val prefs = securityPreferencesStore.getPreferences(uid)
                            securityPreferencesStore.savePreferences(
                                prefs.copy(hasTransactionPin = true)
                            )
                        }
                        _pinOperationState.value = PinOperationState.Success(
                            "Transaction PIN updated successfully."
                        )
                        onSuccess?.invoke()
                    },
                    onFailure = { err ->
                        _pinOperationState.value = PinOperationState.Error(
                            err.message?.takeIf { it.isNotBlank() }
                                ?: "Unable to update transaction PIN."
                        )
                    }
                )
            } finally {
                pinMutationMutex.unlock()
            }
        }
    }

    suspend fun verifyTransactionPinWithResult(pin: String): Result<Boolean> {
        val result = supabaseLedgerRepository.verifyTransactionPin(pin)
        result.onFailure { err ->
            val msg = err.message.orEmpty()
            if (msg.contains("No transaction PIN is set", ignoreCase = true) ||
                msg.contains("PIN_NOT_SET", ignoreCase = true)
            ) {
                _hasTransactionPin.value = false
            }
        }
        return result
    }

    suspend fun verifyTransactionPin(pin: String): Boolean {
        return verifyTransactionPinWithResult(pin).getOrDefault(false)
    }

    private fun loadCachedBanksOrFallback(): List<NigerianBankOption> {
        return try {
            val cacheVersion = bankDirectoryPrefs.getInt("cached_banks_version", 0)
            if (cacheVersion != BANK_DIRECTORY_CACHE_VERSION) {
                return NIGERIAN_CBN_BANKS
            }
            val raw = bankDirectoryPrefs.getString("cached_banks_json", null)
            if (!raw.isNullOrBlank()) {
                val decoded = kotlinx.serialization.json.Json {
                    ignoreUnknownKeys = true
                }.decodeFromString<List<NigerianBankOption>>(raw)
                if (decoded.isNotEmpty()) return decoded
            }
            NIGERIAN_CBN_BANKS
        } catch (_: Exception) {
            NIGERIAN_CBN_BANKS
        }
    }

    private fun cacheBanks(banks: List<NigerianBankOption>, fromRemote: Boolean = true) {
        if (banks.isEmpty()) return
        try {
            val encoded = kotlinx.serialization.json.Json {
                encodeDefaults = true
            }.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(NigerianBankOption.serializer()),
                banks
            )
            bankDirectoryPrefs.edit()
                .putString("cached_banks_json", encoded)
                .putLong("cached_banks_ts", System.currentTimeMillis())
                .putInt("cached_banks_version", BANK_DIRECTORY_CACHE_VERSION)
                .putBoolean("cached_banks_from_remote", fromRemote)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun loadNigerianBanks(forceRefresh: Boolean = false) {
        if (currentSupabaseSession == null) return
        val lastFetch = try {
            bankDirectoryPrefs.getLong("cached_banks_ts", 0L)
        } catch (_: Exception) {
            0L
        }
        val cacheVersion = try {
            bankDirectoryPrefs.getInt("cached_banks_version", 0)
        } catch (_: Exception) {
            0
        }
        val fromRemote = try {
            bankDirectoryPrefs.getBoolean("cached_banks_from_remote", false)
        } catch (_: Exception) {
            false
        }
        val cacheFresh = (System.currentTimeMillis() - lastFetch) < 12 * 60 * 60 * 1000L
        if (!forceRefresh &&
            cacheFresh &&
            fromRemote &&
            cacheVersion == BANK_DIRECTORY_CACHE_VERSION &&
            _nigerianBanks.value.isNotEmpty()
        ) {
            return
        }
        if (fetchBanksJob?.isActive == true && !forceRefresh) return

        fetchBanksJob?.cancel()
        fetchBanksJob = viewModelScope.launch {
            _isLoadingBanks.value = true
            try {
                supabaseLedgerRepository.fetchNigerianBanks()
                    .onSuccess { remoteBanks ->
                        if (remoteBanks.isNotEmpty()) {
                            _nigerianBanks.value = remoteBanks
                            cacheBanks(remoteBanks, fromRemote = true)
                        }
                    }
                    .onFailure { err ->
                        Log.w("RimontViewModel", "Using local bank directory fallback: ${err.message}")
                    }
            } finally {
                _isLoadingBanks.value = false
            }
        }
    }

    private companion object {
        private const val BANK_DIRECTORY_CACHE_VERSION = 2
    }

    fun resetBankNameResolution() {
        bankResolveJob?.cancel()
        bankResolveJob = null
        _bankNameResolutionState.value = BankNameResolutionState.Idle
    }

    fun resolveBankAccountName(bankCode: String, accountNumber: String) {
        val cleanCode = bankCode.trim()
        val cleanAccount = accountNumber.trim()
        if (cleanCode.isBlank() || cleanAccount.length != 10 || !cleanAccount.all { it.isDigit() }) {
            resetBankNameResolution()
            return
        }

        val currentVerified = _bankNameResolutionState.value as? BankNameResolutionState.Verified
        if (currentVerified != null &&
            currentVerified.bankCode == cleanCode &&
            currentVerified.accountNumber == cleanAccount
        ) {
            return
        }

        bankResolveJob?.cancel()
        bankResolveJob = viewModelScope.launch {
            _bankNameResolutionState.value = BankNameResolutionState.Resolving
            val result = supabaseLedgerRepository.resolveBankAccount(
                bankCode = cleanCode,
                accountNumber = cleanAccount
            )
            result.fold(
                onSuccess = { resolved ->
                    _bankNameResolutionState.value = BankNameResolutionState.Verified(
                        accountName = resolved.accountName,
                        accountNumber = cleanAccount,
                        bankCode = cleanCode
                    )
                },
                onFailure = { error ->
                    _bankNameResolutionState.value = BankNameResolutionState.Error(
                        error.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to verify recipient account name."
                    )
                }
            )
        }
    }

    fun initiateBankWithdrawal(
        amountNgn: Double,
        bankCode: String,
        bankName: String,
        accountNumber: String,
        accountName: String,
        narration: String? = null,
        pinOrBiometricVerified: Boolean = true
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
                val cleanNarration = narration?.trim()?.takeIf { it.isNotBlank() }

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
                if (!pinOrBiometricVerified) {
                    _bankWithdrawalState.value = BankWithdrawalState.Error(
                        "Transfer authorization via Fingerprint or 4-digit PIN is required."
                    )
                    return@launch
                }

                val signature = "$cleanBankCode|$cleanAccountNumber|$amountNgn|${cleanNarration.orEmpty()}"
                val idempotencyKey = if (pendingBankTransferSignature == signature && pendingBankIdempotencyKey != null) {
                    pendingBankIdempotencyKey!!
                } else {
                    "bank-${UUID.randomUUID()}".also { newKey ->
                        pendingBankTransferSignature = signature
                        pendingBankIdempotencyKey = newKey
                    }
                }

                _bankWithdrawalState.value = BankWithdrawalState.Processing
                val result = supabaseLedgerRepository.withdrawToBank(
                    amountNgn = amountNgn,
                    bankCode = cleanBankCode,
                    bankName = cleanBankName,
                    accountNumber = cleanAccountNumber,
                    accountName = cleanAccountName,
                    narration = cleanNarration,
                    idempotencyKey = idempotencyKey,
                    pinOrBiometricVerified = true
                )

                result.fold(
                    onSuccess = { response ->
                        pendingBankTransferSignature = null
                        pendingBankIdempotencyKey = null
                        try {
                            supabaseLedgerRepository.updateLocalWalletBalance(
                                userId = session.userId,
                                newBalance = response.resolvedBalance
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

                        val effectiveFee = if (response.feeCharged > 0.0) {
                            response.feeCharged
                        } else {
                            P2pIdentifierUtils.calculateBankTransferFee(amountNgn)
                        }
                        val summary = "$cleanAccountName • $cleanBankName ($cleanAccountNumber) • ₦${String.format(java.util.Locale.US, "%,.2f", amountNgn)} (Fee: ₦${String.format(java.util.Locale.US, "%,.2f", effectiveFee)})"
                        _bankWithdrawalState.value = BankWithdrawalState.Success(
                            response = response.copy(feeCharged = effectiveFee),
                            recipientSummary = summary
                        )
                    },
                    onFailure = { error ->
                        pendingBankTransferSignature = null
                        pendingBankIdempotencyKey = null
                        supabaseLedgerRepository.syncAccountFromCloud(session)
                        _bankWithdrawalState.value = BankWithdrawalState.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                pendingBankTransferSignature = null
                pendingBankIdempotencyKey = null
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

    private fun executeVtpassBillPayment(
        billType: String,
        serviceId: String,
        amount: Double,
        phone: String,
        billersCode: String,
        variationCode: String? = null,
        planName: String? = null,
        customerName: String? = null,
        meterType: String? = null,
        subscriptionType: String? = null,
        pinOrBiometricVerified: Boolean = true,
        successTitle: String,
        successDescriptionBuilder: (VtpassPayResponse) -> String
    ) {
        if (!billPaymentMutex.tryLock()) {
            Log.w("RimontViewModel", "Bill payment already in progress; duplicate submission ignored.")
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
                if (!pinOrBiometricVerified) {
                    _transactionStatus.value = TransactionStatus.Error(
                        "Bill payment must be authorized via Transaction PIN or Biometrics."
                    )
                    return@launch
                }

                val signature = "$billType|$serviceId|$billersCode|$amount|${variationCode.orEmpty()}"
                val idempotencyKey = if (pendingBillPaymentSignature == signature && pendingBillPaymentIdempotencyKey != null) {
                    pendingBillPaymentIdempotencyKey!!
                } else {
                    "vtpass-${UUID.randomUUID()}".also { newKey ->
                        pendingBillPaymentSignature = signature
                        pendingBillPaymentIdempotencyKey = newKey
                    }
                }

                _transactionStatus.value = TransactionStatus.Loading
                val result = supabaseLedgerRepository.payVtpassBill(
                    billType = billType,
                    serviceId = serviceId,
                    amountNgn = amount,
                    phone = phone,
                    billersCode = billersCode,
                    variationCode = variationCode,
                    planName = planName,
                    customerName = customerName,
                    meterType = meterType,
                    subscriptionType = subscriptionType,
                    idempotencyKey = idempotencyKey,
                    pinOrBiometricVerified = true
                )

                result.fold(
                    onSuccess = { response ->
                        pendingBillPaymentSignature = null
                        pendingBillPaymentIdempotencyKey = null
                        try {
                            supabaseLedgerRepository.updateLocalWalletBalance(
                                userId = session.userId,
                                newBalance = response.resolvedBalance
                            )
                        } catch (e: Exception) {
                            Log.w("RimontViewModel", "Local wallet update warning after bill pay: ${e.message}")
                        }
                        val syncResult = supabaseLedgerRepository.syncAccountFromCloud(session)
                        if (syncResult.isFailure) {
                            Log.w("RimontViewModel", "Post-bill sync warning: ${syncResult.exceptionOrNull()?.message}")
                        }
                        _transactionStatus.value = TransactionStatus.Success(
                            id = response.journalId ?: "TXN-${UUID.randomUUID().toString().substring(0, 8).uppercase()}",
                            type = billType,
                            amount = response.amount.takeIf { it > 0.0 } ?: amount,
                            title = successTitle,
                            description = successDescriptionBuilder(response),
                            reference = response.reference.ifBlank { response.requestId },
                            token = response.effectiveToken,
                            fee = response.feeCharged,
                            totalDebited = response.totalDebited.takeIf { it > 0.0 } ?: (amount + response.feeCharged),
                            units = response.units
                        )
                    },
                    onFailure = { error ->
                        pendingBillPaymentSignature = null
                        pendingBillPaymentIdempotencyKey = null
                        supabaseLedgerRepository.syncAccountFromCloud(session)
                        _transactionStatus.value = TransactionStatus.Error(
                            error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
                        )
                    }
                )
            } catch (e: Exception) {
                pendingBillPaymentSignature = null
                pendingBillPaymentIdempotencyKey = null
                Log.e("RimontViewModel", "Unexpected exception in executeVtpassBillPayment", e)
                _transactionStatus.value = TransactionStatus.Error(
                    e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                )
            } finally {
                billPaymentMutex.unlock()
            }
        }
    }

    // Buy Airtime via live VTpass Edge Function
    fun purchaseAirtime(
        amount: Double,
        phone: String,
        network: String,
        pinOrBiometricVerified: Boolean = true
    ) {
        val serviceId = resolveVtpassServiceId("AIRTIME", network)
        executeVtpassBillPayment(
            billType = "AIRTIME",
            serviceId = serviceId,
            amount = amount,
            phone = phone,
            billersCode = phone,
            pinOrBiometricVerified = pinOrBiometricVerified,
            successTitle = "Airtime Purchase Successful",
            successDescriptionBuilder = {
                "₦${String.format(java.util.Locale.US, "%,.2f", amount)} $network airtime delivered to $phone."
            }
        )
    }

    // Buy Data Bundle via live VTpass variation
    fun purchaseData(
        plan: VtpassVariationOption,
        network: String,
        phone: String,
        pinOrBiometricVerified: Boolean = true
    ) {
        val serviceId = resolveVtpassServiceId("DATA", network)
        executeVtpassBillPayment(
            billType = "DATA",
            serviceId = serviceId,
            amount = plan.effectiveAmount,
            phone = phone,
            billersCode = phone,
            variationCode = plan.variationCode,
            planName = plan.name,
            pinOrBiometricVerified = pinOrBiometricVerified,
            successTitle = "Data Bundle Activated",
            successDescriptionBuilder = {
                "${plan.name} delivered to $phone."
            }
        )
    }

    // Legacy signature overload forwarding to live VTpass Edge Function
    fun purchaseData(plan: BillerPlan, phone: String) {
        val serviceId = resolveVtpassServiceId("DATA", plan.providerName)
        executeVtpassBillPayment(
            billType = "DATA",
            serviceId = serviceId,
            amount = plan.price,
            phone = phone,
            billersCode = phone,
            variationCode = plan.id,
            planName = plan.planName,
            pinOrBiometricVerified = true,
            successTitle = "Data Bundle Activated",
            successDescriptionBuilder = {
                "${plan.planName} delivered to $phone."
            }
        )
    }

    // Pay Electricity Bill via live VTpass Edge Function
    fun payElectricity(
        provider: String,
        meterNumber: String,
        amount: Double,
        meterType: String = "prepaid",
        customerName: String? = null,
        phone: String? = null,
        pinOrBiometricVerified: Boolean = true
    ) {
        val serviceId = resolveVtpassServiceId("ELECTRICITY", provider)
        val effectivePhone = phone?.takeIf { it.isNotBlank() }
            ?: userProfile.value?.phoneNumber?.takeIf { it.isNotBlank() }
            ?: currentSupabaseSession?.phone?.takeIf { it.isNotBlank() }
            ?: "08000000000"
        val cleanType = meterType.trim().lowercase().let { if (it == "postpaid") "postpaid" else "prepaid" }
        executeVtpassBillPayment(
            billType = "ELECTRICITY",
            serviceId = serviceId,
            amount = amount,
            phone = effectivePhone,
            billersCode = meterNumber.trim(),
            variationCode = cleanType,
            planName = "$provider (${cleanType.replaceFirstChar { it.uppercase() }})",
            customerName = customerName,
            meterType = cleanType,
            pinOrBiometricVerified = pinOrBiometricVerified,
            successTitle = "Electricity Payment Successful",
            successDescriptionBuilder = { res ->
                val target = customerName?.takeIf { it.isNotBlank() }?.let { "$it ($meterNumber)" } ?: meterNumber
                val tokenNote = res.effectiveToken?.let { " Token: $it." }.orEmpty()
                "₦${String.format(java.util.Locale.US, "%,.2f", amount)} $provider payment completed for $target.$tokenNote"
            }
        )
    }

    // Buy Cable TV via live VTpass variation
    fun purchaseCable(
        plan: VtpassVariationOption,
        provider: String,
        smartcard: String,
        customerName: String? = null,
        phone: String? = null,
        pinOrBiometricVerified: Boolean = true
    ) {
        val serviceId = resolveVtpassServiceId("CABLE", provider)
        val effectivePhone = phone?.takeIf { it.isNotBlank() }
            ?: userProfile.value?.phoneNumber?.takeIf { it.isNotBlank() }
            ?: currentSupabaseSession?.phone?.takeIf { it.isNotBlank() }
            ?: "08000000000"
        executeVtpassBillPayment(
            billType = "CABLE",
            serviceId = serviceId,
            amount = plan.effectiveAmount,
            phone = effectivePhone,
            billersCode = smartcard.trim(),
            variationCode = plan.variationCode,
            planName = plan.name,
            customerName = customerName,
            subscriptionType = "change",
            pinOrBiometricVerified = pinOrBiometricVerified,
            successTitle = "Cable TV Subscription Successful",
            successDescriptionBuilder = {
                "${plan.name} activated for $provider card $smartcard."
            }
        )
    }

    // Legacy signature overload forwarding to live VTpass Edge Function
    fun purchaseCable(plan: BillerPlan, smartcard: String) {
        val serviceId = resolveVtpassServiceId("CABLE", plan.providerName)
        val effectivePhone = userProfile.value?.phoneNumber?.takeIf { it.isNotBlank() }
            ?: currentSupabaseSession?.phone?.takeIf { it.isNotBlank() }
            ?: "08000000000"
        executeVtpassBillPayment(
            billType = "CABLE",
            serviceId = serviceId,
            amount = plan.price,
            phone = effectivePhone,
            billersCode = smartcard.trim(),
            variationCode = plan.id,
            planName = plan.planName,
            subscriptionType = "change",
            pinOrBiometricVerified = true,
            successTitle = "Cable TV Subscription Successful",
            successDescriptionBuilder = {
                "Subscription plan ${plan.planName} activated for card $smartcard."
            }
        )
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
        val token: String? = null,
        val fee: Double = 0.0,
        val totalDebited: Double = amount,
        val units: String? = null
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

sealed interface PasskeyRegistrationState {
    data object Idle : PasskeyRegistrationState
    data object Processing : PasskeyRegistrationState
    data class Success(val message: String) : PasskeyRegistrationState
    data class Error(val message: String) : PasskeyRegistrationState
}

sealed interface BankNameResolutionState {
    data object Idle : BankNameResolutionState
    data object Resolving : BankNameResolutionState
    data class Verified(
        val accountName: String,
        val accountNumber: String,
        val bankCode: String
    ) : BankNameResolutionState
    data class Error(val message: String) : BankNameResolutionState
}

sealed interface PinOperationState {
    data object Idle : PinOperationState
    data object Processing : PinOperationState
    data class Success(val message: String) : PinOperationState
    data class Error(val message: String) : PinOperationState
}

sealed interface P2pLookupState {
    data object Idle : P2pLookupState
    data object Loading : P2pLookupState
    data class Verified(val recipient: P2pRecipientDto) : P2pLookupState
    data class Error(val message: String) : P2pLookupState
}
