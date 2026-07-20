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
import com.example.ui.RimontViewModel
import com.example.ui.TransactionStatus
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun TransferScreen(
    viewModel: RimontViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val txStatus by viewModel.transactionStatus.collectAsState()

    var transferType by remember { mutableStateOf("Bank Transfer") } // or "Wallet Transfer"
    var selectedBank by remember { mutableStateOf("Wema Bank") }
    var accountNumber by remember { mutableStateOf("") }
    var walletPhone by remember { mutableStateOf("") }
    var recipientNameLookup by remember { mutableStateOf("") }
    var isLookingUp by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var narrationText by remember { mutableStateOf("") }

    var showPinDialog by remember { mutableStateOf(false) }
    var transactionPin by remember { mutableStateOf("") }

    val banks = listOf("Wema Bank", "GTBank", "Zenith Bank", "Access Bank", "United Bank for Africa (UBA)", "Kuda Bank")
    val recentBeneficiaries = listOf(
        Beneficiary("Jane Smith", "08192837462", "Wallet Transfer", NeonEmerald),
        Beneficiary("Emma Chinedu", "0128492048", "Wema Bank", NeonCyan),
        Beneficiary("Tunde Falola", "1029482038", "GTBank", LuxuryGold)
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

            AnimatedContent(
                targetState = txStatus,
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
                                "Establishing secure end-to-end NIP handshakes...",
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
                                onClick = { viewModel.clearTransactionStatus() },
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
                                            accountNumber = ""
                                            recipientNameLookup = ""
                                        }
                                    ) {
                                        Text("To Bank", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                    Tab(
                                        selected = transferType == "Wallet Transfer",
                                        onClick = {
                                            transferType = "Wallet Transfer"
                                            walletPhone = ""
                                            recipientNameLookup = ""
                                        }
                                    ) {
                                        Text("To Wallet", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }

                            // 2. Input fields depending on choice
                            if (transferType == "Bank Transfer") {
                                item {
                                    Text("Select Destination Bank", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.6f))
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        banks.forEach { bk ->
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(GlassySlate)
                                                    .clickable { selectedBank = bk }
                                                    .border(1.dp, if (selectedBank == bk) NeonEmerald else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                            ) {
                                                Text(bk, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }

                                item {
                                    OutlinedTextField(
                                        value = accountNumber,
                                        onValueChange = {
                                            if (it.length <= 10) accountNumber = it
                                            recipientNameLookup = ""
                                        },
                                        label = { Text("Account Number") },
                                        placeholder = { Text("0128492048") },
                                        leadingIcon = { Icon(Icons.Default.AccountBalance, null, tint = NeonEmerald) },
                                        trailingIcon = {
                                            if (accountNumber.length == 10 && recipientNameLookup.isEmpty()) {
                                                TextButton(
                                                    onClick = {
                                                        isLookingUp = true
                                                        scope.launch {
                                                            delay(1200)
                                                            isLookingUp = false
                                                            recipientNameLookup = "Emma Chinedu (Verified)"
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("transfer_bank_lookup")
                                                ) {
                                                    if (isLookingUp) CircularProgressIndicator(color = NeonEmerald, modifier = Modifier.size(16.dp))
                                                    else Text("Verify", color = NeonEmerald)
                                                }
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                        modifier = Modifier.fillMaxWidth().testTag("transfer_account_input")
                                    )
                                }
                            } else {
                                // Wallet transfer options
                                item {
                                    OutlinedTextField(
                                        value = walletPhone,
                                        onValueChange = {
                                            if (it.length <= 11) walletPhone = it
                                            recipientNameLookup = ""
                                        },
                                        label = { Text("RimontPay Phone Number / Username") },
                                        placeholder = { Text("08123456789") },
                                        leadingIcon = { Icon(Icons.Default.AlternateEmail, null, tint = NeonCyan) },
                                        trailingIcon = {
                                            if (walletPhone.length >= 10 && recipientNameLookup.isEmpty()) {
                                                TextButton(
                                                    onClick = {
                                                        isLookingUp = true
                                                        scope.launch {
                                                            delay(1200)
                                                            isLookingUp = false
                                                            recipientNameLookup = "Jane Smith (Verified User)"
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("transfer_wallet_lookup")
                                                ) {
                                                    if (isLookingUp) CircularProgressIndicator(color = NeonCyan, modifier = Modifier.size(16.dp))
                                                    else Text("Verify", color = NeonCyan)
                                                }
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        shape = RoundedCornerShape(16.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonCyan, focusedLabelColor = NeonCyan),
                                        modifier = Modifier.fillMaxWidth().testTag("transfer_phone_input")
                                    )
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
                                    placeholder = { Text("₦0.00") },
                                    leadingIcon = { Icon(Icons.Default.Payments, null, tint = NeonEmerald) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                    modifier = Modifier.fillMaxWidth().testTag("transfer_amount_input")
                                )
                            }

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

                            // 5. Recent beneficiaries list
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
                                                    recipientNameLookup = ben.name
                                                    if (ben.type == "Wallet Transfer") {
                                                        transferType = "Wallet Transfer"
                                                        walletPhone = ben.detail
                                                    } else {
                                                        transferType = "Bank Transfer"
                                                        accountNumber = ben.detail
                                                        selectedBank = ben.type
                                                    }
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

                            // 6. Send button
                            item {
                                Button(
                                    onClick = {
                                        val amt = amountText.toDoubleOrNull() ?: 0.0
                                        if (recipientNameLookup.isNotEmpty() && amt > 0.0) {
                                            showPinDialog = true
                                        } else {
                                            Toast.makeText(context, "Verify beneficiary & enter valid amount", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("transfer_submit_button")
                                ) {
                                    Text("Send Money", fontWeight = FontWeight.Bold, color = Color.Black, style = MaterialTheme.typography.labelLarge)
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
                        onValueChange = { if (it.length <= 4) transactionPin = it },
                        label = { Text("Transaction PIN") },
                        placeholder = { Text("••••") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.width(160.dp).testTag("transfer_pin_input")
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (transactionPin.length == 4) {
                                showPinDialog = false
                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                viewModel.transferMoney(
                                    amount = amt,
                                    recipientName = recipientNameLookup.replace(" (Verified)", "").replace(" (Verified User)", ""),
                                    recipientDetail = if (transferType == "Bank Transfer") "$selectedBank ($accountNumber)" else walletPhone,
                                    type = transferType,
                                    description = narrationText
                                )
                                transactionPin = "" // reset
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
