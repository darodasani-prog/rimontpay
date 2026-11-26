package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.NIGERIAN_CBN_BANKS
import com.example.data.repository.SupabaseAuthRepository
import com.example.ui.BankWithdrawalState
import com.example.ui.RimontViewModel
import com.example.ui.TransactionStatus
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TransferScreen(
    viewModel: RimontViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val txStatus by viewModel.transactionStatus.collectAsState()
    val bankWithdrawalState by viewModel.bankWithdrawalState.collectAsState()

    var transferType by remember { mutableStateOf("Bank Transfer") } // or "Wallet Transfer"
    var selectedBank by remember { mutableStateOf(NIGERIAN_CBN_BANKS.first()) }
    var bankDropdownExpanded by remember { mutableStateOf(false) }
    var accountNumber by remember { mutableStateOf("") }
    var bankAccountName by remember { mutableStateOf("") }
    var walletPhone by remember { mutableStateOf("") }
    var recipientNameLookup by remember { mutableStateOf("") }
    var verifiedRecipientPhone by remember { mutableStateOf("") }
    var lookupErrorMessage by remember { mutableStateOf<String?>(null) }
    var isLookingUp by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var narrationText by remember { mutableStateOf("") }

    var showPinDialog by remember { mutableStateOf(false) }
    var transactionPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    fun performWalletLookup(rawPhone: String) {
        val normalized = SupabaseAuthRepository.normalizePhoneE164(rawPhone)
        if (normalized == null) {
            recipientNameLookup = ""
            verifiedRecipientPhone = ""
            lookupErrorMessage = "Enter a valid phone number (e.g. 08012345678 or +2348012345678)."
            return
        }
        isLookingUp = true
        lookupErrorMessage = null
        viewModel.lookupTransferRecipient(normalized) { recipient, error ->
            isLookingUp = false
            if (recipient != null) {
                recipientNameLookup = recipient.fullName?.takeIf { it.isNotBlank() } ?: recipient.phoneE164
                verifiedRecipientPhone = recipient.phoneE164
                lookupErrorMessage = null
            } else {
                recipientNameLookup = ""
                verifiedRecipientPhone = ""
                lookupErrorMessage = error ?: "Recipient not found on RimontPay."
            }
        }
    }

    val recentBeneficiaries = listOf(
        Beneficiary("Jane Smith", "08192837462", "Wallet Transfer", NeonEmerald)
    )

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
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    viewModel.clearTransactionStatus()
                    viewModel.resetBankWithdrawalState()
                    onNavigateBack()
                }) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Send Money",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            val effectiveStatus: TransactionStatus = if (transferType == "Bank Transfer") {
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
                            amount = amountText.toDoubleOrNull() ?: 0.0,
                            title = "Bank Transfer Successful",
                            description = "${bankState.recipientSummary}\nUpdated Balance: ₦${String.format(Locale.US, "%,.2f", bankState.response.newSettledBalance)}",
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
                modifier = Modifier.weight(1f)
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
                                if (transferType == "Wallet Transfer") {
                                    "Posting to authoritative double-entry ledger..."
                                } else {
                                    "Submitting bank withdrawal via RimontPay..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.5f)
                            )
                        }
                    }

                    is TransactionStatus.Success -> {
                        SuccessReceiptState(
                            receipt = status,
                            onClose = {
                                viewModel.clearTransactionStatus()
                                viewModel.resetBankWithdrawalState()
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
                            Text("Transfer Failed", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center)
                            Spacer(modifier = Modifier.height(32.dp))
                            Button(
                                onClick = {
                                    viewModel.clearTransactionStatus()
                                    viewModel.resetBankWithdrawalState()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                shape = RoundedCornerShape(12.dp)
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
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            // 1. Selector Tab
                            item {
                                TabRow(
                                    selectedTabIndex = if (transferType == "Bank Transfer") 0 else 1,
                                    containerColor = GlassySlate,
                                    contentColor = NeonEmerald,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .padding(vertical = 4.dp)
                                ) {
                                    Tab(
                                        selected = transferType == "Bank Transfer",
                                        onClick = {
                                            transferType = "Bank Transfer"
                                            viewModel.clearTransactionStatus()
                                            viewModel.resetBankWithdrawalState()
                                            recipientNameLookup = ""
                                            verifiedRecipientPhone = ""
                                            lookupErrorMessage = null
                                            isLookingUp = false
                                        }
                                    ) {
                                        Text("To Bank Account", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                    Tab(
                                        selected = transferType == "Wallet Transfer",
                                        onClick = {
                                            transferType = "Wallet Transfer"
                                            viewModel.clearTransactionStatus()
                                            viewModel.resetBankWithdrawalState()
                                            walletPhone = ""
                                            recipientNameLookup = ""
                                            verifiedRecipientPhone = ""
                                            lookupErrorMessage = null
                                            isLookingUp = false
                                        }
                                    ) {
                                        Text("To Wallet", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }

                            // 2. Input fields depending on choice
                            if (transferType == "Bank Transfer") {
                                item {
                                    ExposedDropdownMenuBox(
                                        expanded = bankDropdownExpanded,
                                        onExpandedChange = { bankDropdownExpanded = !bankDropdownExpanded }
                                    ) {
                                        OutlinedTextField(
                                            value = "${selectedBank.name} (${selectedBank.code})",
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text("Select Nigerian Bank") },
                                            leadingIcon = { Icon(Icons.Default.AccountBalance, null, tint = NeonEmerald) },
                                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankDropdownExpanded) },
                                            shape = RoundedCornerShape(16.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = NeonEmerald,
                                                focusedLabelColor = NeonEmerald
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                                .testTag("transfer_bank_dropdown")
                                        )

                                        ExposedDropdownMenu(
                                            expanded = bankDropdownExpanded,
                                            onDismissRequest = { bankDropdownExpanded = false },
                                            containerColor = DarkSurfaceVariant
                                        ) {
                                            NIGERIAN_CBN_BANKS.forEach { bank ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "${bank.name} (${bank.code})",
                                                            color = Color.White,
                                                            fontWeight = if (bank.code == selectedBank.code) FontWeight.Bold else FontWeight.Normal
                                                        )
                                                    },
                                                    onClick = {
                                                        selectedBank = bank
                                                        bankDropdownExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                item {
                                    OutlinedTextField(
                                        value = accountNumber,
                                        onValueChange = { input ->
                                            val digits = input.filter { it.isDigit() }
                                            if (digits.length <= 10) accountNumber = digits
                                        },
                                        label = { Text("Account Number (NUBAN)") },
                                        placeholder = { Text("10-digit account number") },
                                        supportingText = {
                                            Text(
                                                "${accountNumber.length}/10 digits",
                                                color = if (accountNumber.length == 10) NeonEmerald else Color.White.copy(alpha = 0.5f)
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, null, tint = NeonEmerald) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                        modifier = Modifier.fillMaxWidth().testTag("transfer_account_input")
                                    )
                                }

                                item {
                                    OutlinedTextField(
                                        value = bankAccountName,
                                        onValueChange = { bankAccountName = it },
                                        label = { Text("Recipient Account Name") },
                                        placeholder = { Text("Enter recipient full name") },
                                        leadingIcon = { Icon(Icons.Default.Person, null, tint = NeonEmerald) },
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                        modifier = Modifier.fillMaxWidth().testTag("transfer_account_name_input")
                                    )
                                }
                            } else {
                                // Wallet transfer options (RimontPay P2P)
                                item {
                                    OutlinedTextField(
                                        value = walletPhone,
                                        onValueChange = { input ->
                                            val sanitized = input.filter { ch ->
                                                ch.isDigit() || ch == '+' || ch == ' ' || ch == '-'
                                            }
                                            if (sanitized.length <= 16) {
                                                walletPhone = sanitized
                                                recipientNameLookup = ""
                                                verifiedRecipientPhone = ""
                                                lookupErrorMessage = null
                                            }
                                        },
                                        label = { Text("RimontPay Phone Number") },
                                        placeholder = { Text("08012345678 or +2348012345678") },
                                        leadingIcon = { Icon(Icons.Default.PhoneAndroid, null, tint = NeonCyan) },
                                        trailingIcon = {
                                            if (walletPhone.trim().length >= 10 && recipientNameLookup.isEmpty()) {
                                                TextButton(
                                                    onClick = { performWalletLookup(walletPhone) },
                                                    enabled = !isLookingUp,
                                                    modifier = Modifier.testTag("transfer_wallet_lookup")
                                                ) {
                                                    if (isLookingUp) {
                                                        CircularProgressIndicator(
                                                            color = NeonCyan,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    } else {
                                                        Text("Verify", color = NeonCyan)
                                                    }
                                                }
                                            }
                                        },
                                        isError = lookupErrorMessage != null,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = NeonCyan,
                                            focusedLabelColor = NeonCyan
                                        ),
                                        modifier = Modifier.fillMaxWidth().testTag("transfer_phone_input")
                                    )
                                }

                                if (lookupErrorMessage != null) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(VividCrimson.copy(alpha = 0.12f))
                                                .border(1.dp, VividCrimson.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                                .padding(12.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.ErrorOutline, null, tint = VividCrimson)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = lookupErrorMessage ?: "",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Display validated name
                            if (recipientNameLookup.isNotEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(NeonEmerald.copy(alpha = 0.1f))
                                            .border(1.dp, NeonEmerald.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                                            .padding(12.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Verified, null, tint = NeonEmerald)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text("Beneficiary Identity Verified", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                                                Text(recipientNameLookup, fontWeight = FontWeight.Bold, color = Color.White)
                                                if (transferType == "Wallet Transfer" && verifiedRecipientPhone.isNotBlank()) {
                                                    Text(
                                                        verifiedRecipientPhone,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = Color.White.copy(alpha = 0.65f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 4. Amount and Narration
                            item {
                                OutlinedTextField(
                                    value = amountText,
                                    onValueChange = { amountText = it },
                                    label = { Text("Amount (₦)") },
                                    placeholder = {
                                        Text(if (transferType == "Bank Transfer") "Minimum ₦100.00" else "₦0.00")
                                    },
                                    supportingText = if (transferType == "Bank Transfer") {
                                        { Text("Minimum withdrawal: ₦100.00", color = Color.White.copy(alpha = 0.5f)) }
                                    } else null,
                                    leadingIcon = { Icon(Icons.Default.Payments, null, tint = NeonEmerald) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                    modifier = Modifier.fillMaxWidth().testTag("transfer_amount_input")
                                )
                            }

                            if (transferType == "Wallet Transfer") {
                                item {
                                    OutlinedTextField(
                                        value = narrationText,
                                        onValueChange = { narrationText = it },
                                        label = { Text("Description / Narration (Optional)") },
                                        placeholder = { Text("e.g. Dinner, Rent...") },
                                        leadingIcon = { Icon(Icons.Default.Note, null, tint = NeonEmerald) },
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                        modifier = Modifier.fillMaxWidth().testTag("transfer_narration_input")
                                    )
                                }
                            }

                            // 5. Recent beneficiaries list
                            if (transferType == "Wallet Transfer") {
                                item {
                                    Text("Recent Beneficiaries", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        recentBeneficiaries.forEach { ben ->
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .clickable {
                                                        transferType = "Wallet Transfer"
                                                        walletPhone = ben.detail
                                                        recipientNameLookup = ""
                                                        verifiedRecipientPhone = ""
                                                        lookupErrorMessage = null
                                                        performWalletLookup(ben.detail)
                                                    }
                                                    .padding(vertical = 4.dp)
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(54.dp)
                                                        .clip(CircleShape)
                                                        .background(ben.color.copy(alpha = 0.15f))
                                                ) {
                                                    Text(ben.name.take(1).uppercase(), fontWeight = FontWeight.Bold, color = ben.color)
                                                }
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(ben.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White)
                                            }
                                        }
                                    }
                                }
                            }

                            // 6. Send button
                            item {
                                Button(
                                    onClick = {
                                        val amt = amountText.toDoubleOrNull() ?: 0.0
                                        if (transferType == "Wallet Transfer") {
                                            if (verifiedRecipientPhone.isNotBlank() && recipientNameLookup.isNotEmpty() && amt > 0.0) {
                                                pinError = null
                                                showPinDialog = true
                                            } else if (verifiedRecipientPhone.isBlank()) {
                                                if (SupabaseAuthRepository.normalizePhoneE164(walletPhone) == null) {
                                                    lookupErrorMessage = "Enter a valid phone number (e.g. 08012345678 or +2348012345678)."
                                                } else if (lookupErrorMessage == null) {
                                                    lookupErrorMessage = "Tap Verify to confirm the RimontPay recipient before sending."
                                                }
                                                Toast.makeText(context, "Verify recipient phone & enter valid amount", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Enter a valid amount greater than ₦0.00", Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            when {
                                                accountNumber.length != 10 -> {
                                                    Toast.makeText(context, "Enter a valid 10-digit NUBAN account number", Toast.LENGTH_SHORT).show()
                                                }
                                                bankAccountName.trim().isEmpty() -> {
                                                    Toast.makeText(context, "Enter recipient account name", Toast.LENGTH_SHORT).show()
                                                }
                                                amt < 100.0 -> {
                                                    Toast.makeText(context, "Minimum bank transfer amount is ₦100.00", Toast.LENGTH_SHORT).show()
                                                }
                                                else -> {
                                                    pinError = null
                                                    showPinDialog = true
                                                }
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("transfer_submit_button")
                                ) {
                                    Text(
                                        text = if (transferType == "Bank Transfer") "Send to Bank" else "Send Money",
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black,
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

    // PIN check
    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            confirmButton = {},
            dismissButton = {},
            containerColor = DarkSurface,
            modifier = Modifier.clip(RoundedCornerShape(24.dp)),
            title = {
                Text(
                    "Security Transfer PIN",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Verify your identity by entering your secure 4-digit RimontPay PIN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = transactionPin,
                        onValueChange = {
                            if (it.length <= 4 && it.all { ch -> ch.isDigit() }) {
                                transactionPin = it
                                pinError = null
                            }
                        },
                        label = { Text("Transaction PIN") },
                        placeholder = { Text("••••") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.width(160.dp).testTag("transfer_pin_input")
                    )

                    if (!pinError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = pinError!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = VividCrimson,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (transactionPin.length == 4) {
                                coroutineScope.launch {
                                    val verified = viewModel.verifyTransactionPin(transactionPin)
                                    if (!verified) {
                                        pinError = "Incorrect 4-digit PIN. Please try again."
                                        return@launch
                                    }
                                    showPinDialog = false
                                    val amt = amountText.toDoubleOrNull() ?: 0.0
                                    if (transferType == "Wallet Transfer") {
                                        viewModel.sendNgnP2pTransfer(
                                            recipientPhone = verifiedRecipientPhone.ifBlank { walletPhone },
                                            amount = amt,
                                            narration = narrationText.trim().ifBlank { null }
                                        )
                                    } else {
                                        viewModel.initiateBankWithdrawal(
                                            amountNgn = amt,
                                            bankCode = selectedBank.code,
                                            bankName = selectedBank.name,
                                            accountNumber = accountNumber,
                                            accountName = bankAccountName.trim()
                                        )
                                    }
                                    transactionPin = ""
                                    pinError = null
                                }
                            }
                        },
                        enabled = transactionPin.length == 4,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("transfer_pin_confirm")
                    ) {
                        Text("Authorize Send", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        )
    }
}

data class Beneficiary(
    val name: String,
    val detail: String,
    val type: String,
    val color: Color
)
