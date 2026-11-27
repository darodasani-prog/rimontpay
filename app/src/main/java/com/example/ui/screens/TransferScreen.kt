package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.NigerianBankOption
import com.example.data.repository.P2pRecipientDto
import com.example.security.session.RecentP2pRecipient
import com.example.ui.BankNameResolutionState
import com.example.ui.BankWithdrawalState
import com.example.ui.P2pLookupState
import com.example.ui.RimontViewModel
import com.example.ui.TransactionStatus
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.GlassySlate
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.VividCrimson
import com.example.util.NubanPredictor
import com.example.util.P2pIdentifierKind
import com.example.util.P2pIdentifierUtils
import kotlinx.coroutines.delay
import java.util.Locale

private val QUICK_TRANSFER_AMOUNTS = listOf(1000, 5000, 10000, 50000)

private enum class TransferTabMode {
    TO_RIMONTPAY,
    TO_BANK_ACCOUNT
}

@Composable
fun TransferScreen(
    viewModel: RimontViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val txStatus by viewModel.transactionStatus.collectAsState()
    val bankWithdrawalState by viewModel.bankWithdrawalState.collectAsState()
    val wallet by viewModel.wallet.collectAsState()
    val nigerianBanks by viewModel.nigerianBanks.collectAsState()
    val isLoadingBanks by viewModel.isLoadingBanks.collectAsState()
    val bankNameResolutionState by viewModel.bankNameResolutionState.collectAsState()
    val p2pLookupState by viewModel.p2pLookupState.collectAsState()
    val recentP2pRecipients by viewModel.recentP2pRecipients.collectAsState()

    val availableBalance = wallet?.balance ?: 0.0
    val hasTransactionPin by viewModel.hasTransactionPin.collectAsState()
    val fingerprintTransferEnabled by viewModel.fingerprintTransferEnabled.collectAsState()

    var activeTab by remember { mutableStateOf(TransferTabMode.TO_RIMONTPAY) }

    // Bank transfer state
    var selectedBank by remember { mutableStateOf<NigerianBankOption?>(null) }
    var showBankPickerSheet by remember { mutableStateOf(false) }
    var accountNumber by remember { mutableStateOf("") }

    // RimontPay P2P instant transfer state
    var p2pIdentifier by remember { mutableStateOf("") }

    // Shared amount & note fields
    var amountText by remember { mutableStateOf("") }
    var narrationText by remember { mutableStateOf("") }

    // Security & confirmation modals
    var showConfirmationSheet by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showCreatePinSheet by remember { mutableStateOf(false) }
    var pendingActionAfterPinCreate by remember { mutableStateOf<TransferTabMode?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshAuthoritativeWallet()
        viewModel.loadNigerianBanks()
    }

    // Reconcile selectedBank when live Flutterwave bank directory finishes loading
    LaunchedEffect(nigerianBanks) {
        val current = selectedBank ?: return@LaunchedEffect
        if (nigerianBanks.none { it.code == current.code }) {
            val cleanCurrentName = current.name.lowercase()
                .replace("(paycom)", "")
                .replace("(alat)", "")
                .trim()
            val matchedLive = nigerianBanks.firstOrNull { bank ->
                val lower = bank.name.lowercase()
                lower == cleanCurrentName ||
                    (cleanCurrentName.contains("opay") && (lower.contains("opay") || lower.contains("paycom"))) ||
                    (cleanCurrentName.contains("palmpay") && lower.contains("palmpay")) ||
                    (cleanCurrentName.contains("moniepoint") && lower.contains("moniepoint"))
            }
            if (matchedLive != null) {
                selectedBank = matchedLive
            }
        }
    }

    // Real-time CBN NUBAN check-digit recommendations when 10 digits are entered
    val recommendedBanks = remember(accountNumber, nigerianBanks) {
        NubanPredictor.predictMatchingBanks(accountNumber, nigerianBanks, maxResults = 6)
    }

    // Automatic Bank Name Enquiry
    LaunchedEffect(activeTab, accountNumber, selectedBank?.code) {
        if (activeTab == TransferTabMode.TO_BANK_ACCOUNT) {
            val bank = selectedBank
            if (accountNumber.length == 10 && bank != null) {
                viewModel.resolveBankAccountName(bank.code, accountNumber)
            } else {
                viewModel.resetBankNameResolution()
            }
        }
    }

    // Debounced automatic RimontPay P2P recipient lookup across 10-digit account, phone, email, or @username
    LaunchedEffect(activeTab, p2pIdentifier) {
        if (activeTab == TransferTabMode.TO_RIMONTPAY) {
            val trimmed = p2pIdentifier.trim()
            if (trimmed.isEmpty()) {
                viewModel.resetP2pLookupState()
            } else if (P2pIdentifierUtils.isLookupReady(trimmed)) {
                delay(350)
                viewModel.resolveP2pRecipient(trimmed)
            } else {
                viewModel.resetP2pLookupState()
            }
        }
    }

    val parsedAmount = amountText.trim().replace(",", "").toDoubleOrNull() ?: 0.0
    val bankTransferFee = remember(parsedAmount) {
        P2pIdentifierUtils.calculateBankTransferFee(parsedAmount)
    }
    val totalBankDebit = remember(parsedAmount, bankTransferFee) {
        if (parsedAmount > 0.0) parsedAmount + bankTransferFee else 0.0
    }
    val verifiedBankAccount = bankNameResolutionState as? BankNameResolutionState.Verified
    val verifiedP2pRecipient = (p2pLookupState as? P2pLookupState.Verified)?.recipient

    fun executeAuthorizedTransfer(pinOrBiometricVerified: Boolean = true) {
        if (activeTab == TransferTabMode.TO_RIMONTPAY) {
            val target = verifiedP2pRecipient
            if (target != null) {
                viewModel.sendP2pInstantTransfer(
                    recipient = target,
                    amount = parsedAmount,
                    narration = narrationText.trim().ifBlank { null },
                    pinOrBiometricVerified = pinOrBiometricVerified
                )
            }
        } else {
            val targetBank = selectedBank
            val verifiedName = verifiedBankAccount?.accountName
            if (targetBank != null && !verifiedName.isNullOrBlank()) {
                viewModel.initiateBankWithdrawal(
                    amountNgn = parsedAmount,
                    bankCode = targetBank.code,
                    bankName = targetBank.name,
                    accountNumber = accountNumber,
                    accountName = verifiedName,
                    narration = narrationText.trim().ifBlank { null },
                    pinOrBiometricVerified = pinOrBiometricVerified
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Glowing radial backdrop
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(NeonEmerald.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width / 2f, 0f),
                            radius = size.width
                        ),
                        radius = size.width,
                        center = Offset(size.width / 2f, 0f)
                    )
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        viewModel.clearTransactionStatus()
                        viewModel.resetBankWithdrawalState()
                        viewModel.resetBankNameResolution()
                        viewModel.resetP2pLookupState()
                        onNavigateBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Send Money",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                // Live Balance Pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = NeonEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "Bal: ₦${String.format(Locale.US, "%,.2f", availableBalance)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = NeonEmerald,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("transfer_available_balance")
                    )
                }
            }

            val effectiveStatus: TransactionStatus = if (activeTab == TransferTabMode.TO_BANK_ACCOUNT) {
                when (val bankState = bankWithdrawalState) {
                    is BankWithdrawalState.Idle -> TransactionStatus.Idle
                    is BankWithdrawalState.Processing -> TransactionStatus.Loading
                    is BankWithdrawalState.Success -> {
                        val ref = bankState.response.reference.ifBlank {
                            bankState.response.journalId.orEmpty()
                        }
                        TransactionStatus.Success(
                            id = bankState.response.journalId ?: ref.ifBlank { "BANK-WD" },
                            type = "TRANSFER",
                            amount = parsedAmount,
                            title = "Bank Transfer Successful",
                            description = "${bankState.recipientSummary}\nUpdated Balance: ₦${String.format(Locale.US, "%,.2f", bankState.response.resolvedBalance)}",
                            reference = ref
                        )
                    }
                    is BankWithdrawalState.Error -> TransactionStatus.Error(bankState.message)
                }
            } else {
                txStatus
            }

            AnimatedContent(
                targetState = effectiveStatus,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.weight(1f),
                label = "transfer_status_transition"
            ) { status ->
                when (status) {
                    is TransactionStatus.Loading -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = NeonEmerald, modifier = Modifier.size(56.dp))
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "Processing Instant Transfer...",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                if (activeTab == TransferTabMode.TO_RIMONTPAY) {
                                    "Posting to authoritative double-entry ledger..."
                                } else {
                                    "Submitting bank transfer via RimontPay..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.55f)
                            )
                        }
                    }

                    is TransactionStatus.Success -> {
                        SuccessReceiptState(
                            receipt = status,
                            onClose = {
                                viewModel.clearTransactionStatus()
                                viewModel.resetBankWithdrawalState()
                                viewModel.resetBankNameResolution()
                                viewModel.resetP2pLookupState()
                                onNavigateBack()
                            }
                        )
                    }

                    is TransactionStatus.Error -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.ErrorOutline, null, tint = VividCrimson, modifier = Modifier.size(80.dp))
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "Transfer Failed",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                status.message,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(32.dp))
                            Button(
                                onClick = {
                                    viewModel.clearTransactionStatus()
                                    viewModel.resetBankWithdrawalState()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Retry Payment", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    is TransactionStatus.Idle -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)
                        ) {
                            // 1. Selector Tab: To RimontPay vs To Bank Account
                            item {
                                TabRow(
                                    selectedTabIndex = if (activeTab == TransferTabMode.TO_RIMONTPAY) 0 else 1,
                                    containerColor = GlassySlate,
                                    contentColor = NeonEmerald,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .padding(vertical = 4.dp)
                                ) {
                                    Tab(
                                        selected = activeTab == TransferTabMode.TO_RIMONTPAY,
                                        onClick = {
                                            activeTab = TransferTabMode.TO_RIMONTPAY
                                            viewModel.clearTransactionStatus()
                                            viewModel.resetBankWithdrawalState()
                                        },
                                        modifier = Modifier.testTag("tab_to_rimontpay")
                                    ) {
                                        Text(
                                            "To RimontPay",
                                            modifier = Modifier.padding(14.dp),
                                            fontWeight = FontWeight.Bold,
                                            color = if (activeTab == TransferTabMode.TO_RIMONTPAY) NeonEmerald else Color.White
                                        )
                                    }
                                    Tab(
                                        selected = activeTab == TransferTabMode.TO_BANK_ACCOUNT,
                                        onClick = {
                                            activeTab = TransferTabMode.TO_BANK_ACCOUNT
                                            viewModel.clearTransactionStatus()
                                            viewModel.resetBankWithdrawalState()
                                        },
                                        modifier = Modifier.testTag("tab_to_bank_account")
                                    ) {
                                        Text(
                                            "To Bank Account",
                                            modifier = Modifier.padding(14.dp),
                                            fontWeight = FontWeight.Bold,
                                            color = if (activeTab == TransferTabMode.TO_BANK_ACCOUNT) NeonEmerald else Color.White
                                        )
                                    }
                                }
                            }

                            if (activeTab == TransferTabMode.TO_RIMONTPAY) {
                                // 2A. Recent Recipients Horizontal Row
                                if (recentP2pRecipients.isNotEmpty()) {
                                    item {
                                        RecentP2pRecipientsRow(
                                            recipients = recentP2pRecipients,
                                            onSelectRecipient = { recent ->
                                                p2pIdentifier = recent.preferredLookupIdentifier
                                                viewModel.resolveP2pRecipient(recent.preferredLookupIdentifier)
                                            }
                                        )
                                    }
                                }

                                // 2B. Smart Identifier Input (Account Number, Phone, Email, or @username)
                                item {
                                    val detectedKind = remember(p2pIdentifier) {
                                        P2pIdentifierUtils.classifyIdentifier(p2pIdentifier)
                                    }
                                    OutlinedTextField(
                                        value = p2pIdentifier,
                                        onValueChange = { input ->
                                            if (input.length <= 64) {
                                                p2pIdentifier = input
                                            }
                                        },
                                        label = { Text("RimontPay Account, Phone, Email, or @tag") },
                                        placeholder = { Text("10-digit account, 080..., email, or @username") },
                                        supportingText = {
                                            Text(
                                                text = if (p2pIdentifier.isBlank()) {
                                                    "Instant transfer with ₦0.00 fee"
                                                } else {
                                                    "Searching by: ${detectedKind.displayLabel}"
                                                },
                                                color = NeonCyan.copy(alpha = 0.8f)
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (p2pIdentifier.trim().startsWith("@")) {
                                                    Icons.Default.AlternateEmail
                                                } else {
                                                    Icons.Default.PersonSearch
                                                },
                                                contentDescription = null,
                                                tint = NeonEmerald
                                            )
                                        },
                                        trailingIcon = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (p2pIdentifier.trim().length >= 3 && verifiedP2pRecipient == null) {
                                                    TextButton(
                                                        onClick = { viewModel.resolveP2pRecipient(p2pIdentifier) },
                                                        enabled = p2pLookupState !is P2pLookupState.Loading,
                                                        modifier = Modifier.testTag("p2p_manual_verify_button")
                                                    ) {
                                                        Text("Verify", color = NeonCyan, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                if (p2pIdentifier.isNotEmpty()) {
                                                    IconButton(onClick = {
                                                        p2pIdentifier = ""
                                                        viewModel.resetP2pLookupState()
                                                    }) {
                                                        Icon(
                                                            Icons.Default.Close,
                                                            contentDescription = "Clear recipient input",
                                                            tint = Color.White.copy(alpha = 0.6f)
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        isError = p2pLookupState is P2pLookupState.Error,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = NeonEmerald,
                                            focusedLabelColor = NeonEmerald
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("p2p_identifier_input")
                                    )
                                }

                                // 2C. Automatic Recipient Resolution Card (Loading / Verified / Error)
                                if (p2pLookupState !is P2pLookupState.Idle) {
                                    item {
                                        P2pRecipientVerificationCard(lookupState = p2pLookupState)
                                    }
                                }

                                // 2D. Amount, Quick Chips, Optional Note & Proceed
                                item {
                                    val exceedsBalance = parsedAmount > availableBalance
                                    val invalidNegativeOrZero = amountText.isNotBlank() && parsedAmount <= 0.0

                                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { input ->
                                                val filtered = input.filter { it.isDigit() || it == '.' }
                                                if (filtered.count { it == '.' } <= 1) {
                                                    amountText = filtered
                                                }
                                            },
                                            label = { Text("Amount (₦)") },
                                            placeholder = { Text("0.00") },
                                            supportingText = {
                                                when {
                                                    exceedsBalance -> Text(
                                                        "Insufficient balance (Available: ₦${String.format(Locale.US, "%,.2f", availableBalance)})",
                                                        color = VividCrimson
                                                    )
                                                    invalidNegativeOrZero -> Text(
                                                        "Enter an amount greater than ₦0.00",
                                                        color = VividCrimson
                                                    )
                                                    else -> Text(
                                                        "Available: ₦${String.format(Locale.US, "%,.2f", availableBalance)} • ₦0.00 transfer fee",
                                                        color = Color.White.copy(alpha = 0.6f)
                                                    )
                                                }
                                            },
                                            isError = exceedsBalance || invalidNegativeOrZero,
                                            leadingIcon = { Icon(Icons.Default.Payments, null, tint = NeonEmerald) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = NeonEmerald,
                                                focusedLabelColor = NeonEmerald
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("p2p_amount_input")
                                        )

                                        QuickAmountChipsRow(
                                            selectedAmount = parsedAmount,
                                            onSelectPreset = { preset -> amountText = preset.toString() }
                                        )

                                        OutlinedTextField(
                                            value = narrationText,
                                            onValueChange = { if (it.length <= 80) narrationText = it },
                                            label = { Text("Note (Optional)") },
                                            placeholder = { Text("e.g. Lunch, Rent, Settlement...") },
                                            leadingIcon = { Icon(Icons.Default.Description, null, tint = NeonEmerald) },
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = NeonEmerald,
                                                focusedLabelColor = NeonEmerald
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("p2p_narration_input")
                                        )

                                        if (parsedAmount > 0.0) {
                                            LiveFeeBreakdownCard(
                                                amountNgn = parsedAmount,
                                                feeNgn = 0.0,
                                                totalDebitNgn = parsedAmount,
                                                isFree = true,
                                                modifier = Modifier.testTag("p2p_fee_breakdown_card")
                                            )
                                        }

                                        val canProceedP2p = verifiedP2pRecipient != null &&
                                            parsedAmount > 0.0 &&
                                            parsedAmount <= availableBalance

                                        Button(
                                            onClick = {
                                                if (hasTransactionPin != true) {
                                                    pendingActionAfterPinCreate = TransferTabMode.TO_RIMONTPAY
                                                    showCreatePinSheet = true
                                                } else {
                                                    showConfirmationSheet = true
                                                }
                                            },
                                            enabled = canProceedP2p,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = NeonEmerald,
                                                disabledContainerColor = DarkSurfaceVariant
                                            ),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("transfer_submit_button")
                                        ) {
                                            Text(
                                                text = "Send Instantly",
                                                fontWeight = FontWeight.Bold,
                                                color = if (canProceedP2p) Color.Black else Color.White.copy(alpha = 0.45f),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                                }
                            } else {
                                // 3A. 10-Digit NUBAN Account Number First (OPay-style prediction trigger)
                                item {
                                    OutlinedTextField(
                                        value = accountNumber,
                                        onValueChange = { input ->
                                            val digits = input.filter { it.isDigit() }.take(10)
                                            if (digits != accountNumber) {
                                                accountNumber = digits
                                                if (digits.length < 10) {
                                                    viewModel.resetBankNameResolution()
                                                }
                                            }
                                        },
                                        label = { Text("Recipient Account Number") },
                                        placeholder = { Text("Enter 10-digit NUBAN") },
                                        supportingText = {
                                            Text(
                                                text = if (accountNumber.length == 10) {
                                                    "10/10 digits • Smart bank detection ready"
                                                } else {
                                                    "${accountNumber.length}/10 digits"
                                                },
                                                color = if (accountNumber.length == 10) NeonEmerald else Color.White.copy(alpha = 0.55f)
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Default.AccountBalanceWallet, null, tint = NeonEmerald)
                                        },
                                        trailingIcon = {
                                            if (accountNumber.isNotEmpty()) {
                                                IconButton(onClick = {
                                                    accountNumber = ""
                                                    viewModel.resetBankNameResolution()
                                                }) {
                                                    Icon(
                                                        Icons.Default.Close,
                                                        contentDescription = "Clear account number",
                                                        tint = Color.White.copy(alpha = 0.6f)
                                                    )
                                                }
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = NeonEmerald,
                                            focusedLabelColor = NeonEmerald
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("transfer_account_input")
                                    )
                                }

                                // 3B. OPay-Style Smart Bank Detection Chips (NUBAN Predictor)
                                if (accountNumber.length == 10 && recommendedBanks.isNotEmpty()) {
                                    item {
                                        RecommendedBanksSection(
                                            recommendedBanks = recommendedBanks,
                                            selectedBank = selectedBank,
                                            onSelectBank = { bank ->
                                                selectedBank = bank
                                                viewModel.resolveBankAccountName(bank.code, accountNumber)
                                            }
                                        )
                                    }
                                }

                                // 3C. Full Searchable Bank Picker Trigger
                                item {
                                    BankSelectorCard(
                                        selectedBank = selectedBank,
                                        isLoadingBanks = isLoadingBanks,
                                        onClick = { showBankPickerSheet = true }
                                    )
                                }

                                // 3D. Automatic Name Enquiry Status Card
                                if (bankNameResolutionState !is BankNameResolutionState.Idle) {
                                    item {
                                        BankAccountVerificationCard(
                                            resolutionState = bankNameResolutionState,
                                            selectedBank = selectedBank,
                                            onRetry = {
                                                val bank = selectedBank
                                                if (bank != null && accountNumber.length == 10) {
                                                    viewModel.resolveBankAccountName(bank.code, accountNumber)
                                                }
                                            }
                                        )
                                    }
                                }

                                // 3E. Amount, Quick Chips, Narration & Proceed (revealed once verified)
                                item {
                                    AnimatedVisibility(
                                        visible = verifiedBankAccount != null,
                                        enter = fadeIn(),
                                        exit = fadeOut()
                                    ) {
                                        val exceedsBalance = totalBankDebit > availableBalance
                                        val belowMinimum = parsedAmount in 0.01..99.99

                                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                            OutlinedTextField(
                                                value = amountText,
                                                onValueChange = { input ->
                                                    val filtered = input.filter { it.isDigit() || it == '.' }
                                                    if (filtered.count { it == '.' } <= 1) {
                                                        amountText = filtered
                                                    }
                                                },
                                                label = { Text("Transfer Amount (₦)") },
                                                placeholder = { Text("Minimum ₦100.00") },
                                                supportingText = {
                                                    when {
                                                        exceedsBalance -> Text(
                                                            "Insufficient balance: Total debit ₦${String.format(Locale.US, "%,.2f", totalBankDebit)} (₦${String.format(Locale.US, "%,.2f", parsedAmount)} + ₦${String.format(Locale.US, "%,.2f", bankTransferFee)} fee) exceeds available ₦${String.format(Locale.US, "%,.2f", availableBalance)}",
                                                            color = VividCrimson
                                                        )
                                                        belowMinimum -> Text(
                                                            "Minimum bank transfer amount is ₦100.00",
                                                            color = VividCrimson
                                                        )
                                                        else -> Text(
                                                            "Available balance: ₦${String.format(Locale.US, "%,.2f", availableBalance)} • Fee: ₦10 (≤₦5k) / ₦25 (>₦5k)",
                                                            color = Color.White.copy(alpha = 0.55f)
                                                        )
                                                    }
                                                },
                                                isError = exceedsBalance || belowMinimum,
                                                leadingIcon = { Icon(Icons.Default.Payments, null, tint = NeonEmerald) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                shape = RoundedCornerShape(16.dp),
                                                singleLine = true,
                                                colors = OutlinedTextFieldDefaults.colors(
                                                    focusedBorderColor = NeonEmerald,
                                                    focusedLabelColor = NeonEmerald
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("transfer_amount_input")
                                            )

                                            QuickAmountChipsRow(
                                                selectedAmount = parsedAmount,
                                                onSelectPreset = { preset -> amountText = preset.toString() }
                                            )

                                            if (parsedAmount >= 100.0) {
                                                LiveFeeBreakdownCard(
                                                    amountNgn = parsedAmount,
                                                    feeNgn = bankTransferFee,
                                                    totalDebitNgn = totalBankDebit,
                                                    isFree = false,
                                                    modifier = Modifier.testTag("bank_fee_breakdown_card")
                                                )
                                            }

                                            OutlinedTextField(
                                                value = narrationText,
                                                onValueChange = { if (it.length <= 80) narrationText = it },
                                                label = { Text("Narration / Note (Optional)") },
                                                placeholder = { Text("What is this transfer for?") },
                                                leadingIcon = { Icon(Icons.Default.Description, null, tint = NeonEmerald) },
                                                shape = RoundedCornerShape(16.dp),
                                                singleLine = true,
                                                colors = OutlinedTextFieldDefaults.colors(
                                                    focusedBorderColor = NeonEmerald,
                                                    focusedLabelColor = NeonEmerald
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("transfer_narration_input")
                                            )

                                            val canProceedBank = verifiedBankAccount != null &&
                                                selectedBank != null &&
                                                parsedAmount >= 100.0 &&
                                                totalBankDebit <= availableBalance

                                            Button(
                                                onClick = {
                                                    if (hasTransactionPin != true) {
                                                        pendingActionAfterPinCreate = TransferTabMode.TO_BANK_ACCOUNT
                                                        showCreatePinSheet = true
                                                    } else {
                                                        showConfirmationSheet = true
                                                    }
                                                },
                                                enabled = canProceedBank,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = NeonEmerald,
                                                    disabledContainerColor = DarkSurfaceVariant
                                                ),
                                                shape = RoundedCornerShape(16.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(56.dp)
                                                    .testTag("transfer_submit_button")
                                            ) {
                                                Text(
                                                    text = "Proceed to Transfer",
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (canProceedBank) Color.Black else Color.White.copy(alpha = 0.45f),
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Searchable Bank Directory Bottom Sheet
    if (showBankPickerSheet) {
        BankPickerBottomSheet(
            banks = nigerianBanks,
            selectedBank = selectedBank,
            isLoadingBanks = isLoadingBanks,
            onRefresh = { viewModel.loadNigerianBanks(forceRefresh = true) },
            onSelectBank = { bank ->
                selectedBank = bank
                showBankPickerSheet = false
                if (accountNumber.length == 10) {
                    viewModel.resolveBankAccountName(bank.code, accountNumber)
                }
            },
            onDismiss = { showBankPickerSheet = false }
        )
    }

    // Transfer Confirmation Bottom Sheet (RimontPay P2P OR Bank Transfer)
    if (showConfirmationSheet) {
        if (activeTab == TransferTabMode.TO_RIMONTPAY && verifiedP2pRecipient != null) {
            val tagOrWallet = verifiedP2pRecipient.formattedTag ?: "RimontPay Wallet"
            TransferConfirmationBottomSheet(
                recipientName = verifiedP2pRecipient.fullName,
                bankName = tagOrWallet,
                accountNumber = verifiedP2pRecipient.rimontAccountNumber,
                amountNgn = parsedAmount,
                narration = narrationText.trim(),
                fingerprintTransferEnabled = fingerprintTransferEnabled,
                sheetTitle = "Confirm RimontPay Transfer",
                biometricTitle = "Authorize RimontPay Transfer",
                destinationLabel = if (verifiedP2pRecipient.formattedTag != null) "RimontPay Tag" else "Channel",
                accountLabel = "RimontPay Account",
                feeNgn = 0.0,
                feeLabel = "₦0.00 (Free)",
                onBiometricAuthorized = {
                    showConfirmationSheet = false
                    executeAuthorizedTransfer(pinOrBiometricVerified = true)
                },
                onUsePinInstead = {
                    showConfirmationSheet = false
                    if (hasTransactionPin != true) {
                        pendingActionAfterPinCreate = TransferTabMode.TO_RIMONTPAY
                        showCreatePinSheet = true
                    } else {
                        showPinDialog = true
                    }
                },
                onDismiss = { showConfirmationSheet = false }
            )
        } else if (activeTab == TransferTabMode.TO_BANK_ACCOUNT && verifiedBankAccount != null && selectedBank != null) {
            TransferConfirmationBottomSheet(
                recipientName = verifiedBankAccount.accountName,
                bankName = selectedBank!!.name,
                accountNumber = accountNumber,
                amountNgn = parsedAmount,
                narration = narrationText.trim(),
                fingerprintTransferEnabled = fingerprintTransferEnabled,
                feeNgn = bankTransferFee,
                feeLabel = "₦${String.format(Locale.US, "%,.2f", bankTransferFee)}",
                onBiometricAuthorized = {
                    showConfirmationSheet = false
                    executeAuthorizedTransfer(pinOrBiometricVerified = true)
                },
                onUsePinInstead = {
                    showConfirmationSheet = false
                    if (hasTransactionPin != true) {
                        pendingActionAfterPinCreate = TransferTabMode.TO_BANK_ACCOUNT
                        showCreatePinSheet = true
                    } else {
                        showPinDialog = true
                    }
                },
                onDismiss = { showConfirmationSheet = false }
            )
        }
    }

    // Missing-PIN Guard Bottom Sheet
    if (showCreatePinSheet) {
        CreateTransactionPinBottomSheet(
            viewModel = viewModel,
            onPinCreated = {
                showCreatePinSheet = false
                pendingActionAfterPinCreate = null
                Toast.makeText(
                    context,
                    "Transaction PIN saved. Confirm your transfer to proceed.",
                    Toast.LENGTH_SHORT
                ).show()
                showConfirmationSheet = true
            },
            onDismiss = {
                showCreatePinSheet = false
                pendingActionAfterPinCreate = null
            }
        )
    }

    // 4-Digit Security Transfer PIN Verification Sheet
    if (showPinDialog) {
        val recipientDisplay = if (activeTab == TransferTabMode.TO_RIMONTPAY) {
            verifiedP2pRecipient?.fullName?.ifBlank { verifiedP2pRecipient.rimontAccountNumber }
                ?: p2pIdentifier
        } else {
            verifiedBankAccount?.accountName.orEmpty().ifBlank { accountNumber }
        }
        val pinPromptAmount = if (activeTab == TransferTabMode.TO_BANK_ACCOUNT) totalBankDebit else parsedAmount
        VerifyTransactionPinSheet(
            viewModel = viewModel,
            amountNgn = pinPromptAmount,
            recipientLabel = recipientDisplay,
            onPinVerified = {
                showPinDialog = false
                executeAuthorizedTransfer(pinOrBiometricVerified = true)
            },
            onPinNotSet = {
                showPinDialog = false
                pendingActionAfterPinCreate = activeTab
                showCreatePinSheet = true
            },
            onDismiss = { showPinDialog = false }
        )
    }
}

@Composable
private fun LiveFeeBreakdownCard(
    amountNgn: Double,
    feeNgn: Double,
    totalDebitNgn: Double,
    isFree: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GlassySlate,
        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.28f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Transfer Amount",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f)
                )
                Text(
                    text = "₦${String.format(Locale.US, "%,.2f", amountNgn)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Transfer Fee",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f)
                )
                Text(
                    text = if (isFree) "₦0.00 (Free)" else "₦${String.format(Locale.US, "%,.2f", feeNgn)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isFree) NeonEmerald else NeonCyan
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Total Debit (Amount + Fee)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "₦${String.format(Locale.US, "%,.2f", totalDebitNgn)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = NeonEmerald
                )
            }
        }
    }
}

@Composable
private fun QuickAmountChipsRow(
    selectedAmount: Double,
    onSelectPreset: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QUICK_TRANSFER_AMOUNTS.forEach { preset ->
            val isChipSelected = selectedAmount == preset.toDouble()
            Surface(
                onClick = { onSelectPreset(preset) },
                shape = RoundedCornerShape(12.dp),
                color = if (isChipSelected) NeonEmerald.copy(alpha = 0.18f) else GlassySlate,
                border = BorderStroke(
                    1.dp,
                    if (isChipSelected) NeonEmerald else Color(0xFF283454)
                ),
                modifier = Modifier.height(48.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Text(
                        text = "₦${String.format(Locale.US, "%,d", preset)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isChipSelected) NeonEmerald else Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentP2pRecipientsRow(
    recipients: List<RecentP2pRecipient>,
    onSelectRecipient: (RecentP2pRecipient) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Recent Recipients",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White.copy(alpha = 0.85f)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("p2p_recent_recipients_row"),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            recipients.forEach { recipient ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectRecipient(recipient) }
                        .padding(vertical = 4.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(NeonEmerald.copy(alpha = 0.15f))
                            .border(1.dp, NeonEmerald.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Text(
                            text = recipient.resolvedInitials,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NeonEmerald
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = recipient.fullName.substringBefore(" "),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (recipient.rimontAccountNumber.isNotBlank()) {
                        Text(
                            text = recipient.rimontAccountNumber.takeLast(4).let { "••$it" },
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.55f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun P2pRecipientVerificationCard(
    lookupState: P2pLookupState
) {
    when (lookupState) {
        is P2pLookupState.Idle -> Unit
        is P2pLookupState.Loading -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = GlassySlate,
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("p2p_lookup_loading_card")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = NeonCyan,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Looking up RimontPay recipient...",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }

        is P2pLookupState.Verified -> {
            val recipient: P2pRecipientDto = lookupState.recipient
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = NeonEmerald.copy(alpha = 0.12f)
                ),
                border = BorderStroke(1.2.dp, NeonEmerald.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("p2p_verified_recipient_card")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(NeonEmerald.copy(alpha = 0.22f))
                            .border(1.dp, NeonEmerald, CircleShape)
                    ) {
                        Text(
                            text = recipient.resolvedInitials,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = NeonEmerald
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = "Verified RimontPay recipient",
                                tint = NeonEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "RIMONTPAY USER VERIFIED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = NeonEmerald,
                                letterSpacing = 0.6.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = recipient.fullName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            modifier = Modifier.testTag("p2p_verified_recipient_name")
                        )
                        val metaLine = buildString {
                            if (recipient.rimontAccountNumber.isNotBlank()) {
                                append("Acct: ${recipient.rimontAccountNumber}")
                            }
                            recipient.formattedTag?.let { tag ->
                                if (isNotEmpty()) append(" • ")
                                append(tag)
                            }
                            if (recipient.rimontAccountNumber.isBlank() && recipient.phoneE164.isNotBlank()) {
                                append(recipient.phoneE164)
                            }
                        }
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = Color.White.copy(alpha = 0.78f)
                            )
                        }
                    }
                }
            }
        }

        is P2pLookupState.Error -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = VividCrimson.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("p2p_lookup_error_card")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Recipient lookup error",
                        tint = VividCrimson
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = lookupState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White
                    )
                }
            }
        }
    }
}
