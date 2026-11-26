package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.UserProfile
import com.example.data.repository.DataPlanVariation
import com.example.data.repository.VtuOrderRecord
import com.example.ui.RimontViewModel
import com.example.ui.VtuCheckoutState
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun VtuPurchaseDialog(
    viewModel: RimontViewModel,
    userProfile: UserProfile?,
    initialProductType: String = "AIRTIME",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    val checkoutState by viewModel.vtuCheckoutState.collectAsState()
    val dataPlans by viewModel.dataPlans.collectAsState()
    val isLoadingPlans by viewModel.isLoadingPlans.collectAsState()
    val dataPlansError by viewModel.dataPlansError.collectAsState()
    val isSimulating by viewModel.isSimulatingVtuPayment.collectAsState()

    val networks = listOf("MTN", "Airtel", "Glo", "9mobile")
    val quickAirtimeAmounts = listOf("100", "200", "500", "1000", "2000")

    var selectedProductType by remember(initialProductType) {
        mutableStateOf(if (initialProductType.equals("DATA", ignoreCase = true)) "DATA" else "AIRTIME")
    }
    var selectedNetwork by remember { mutableStateOf("MTN") }
    var selectedPlan by remember { mutableStateOf<DataPlanVariation?>(null) }
    var phoneInput by remember { mutableStateOf("") }
    var airtimeAmountText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedProductType, selectedNetwork) {
        if (selectedProductType == "DATA") {
            selectedPlan = null
            viewModel.loadDataPlans(selectedNetwork)
        }
    }

    val isCreatingAccount = checkoutState is VtuCheckoutState.CreatingAccount
    val isLockedToOrder = checkoutState is VtuCheckoutState.AwaitingPayment || checkoutState is VtuCheckoutState.Fulfilled

    fun formatLocalPhone(raw: String?): String {
        val trimmed = raw.orEmpty().trim()
        if (trimmed.isBlank()) return "08011111111"
        val digits = trimmed.filter { it.isDigit() }
        return when {
            digits.startsWith("234") && digits.length == 13 -> "0${digits.drop(3)}"
            digits.length >= 10 -> digits
            else -> "08011111111"
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isCreatingAccount) onDismiss()
        },
        confirmButton = {},
        dismissButton = {},
        containerColor = DarkSurface,
        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(NeonEmerald.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (selectedProductType == "DATA") Icons.Default.Wifi else Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedProductType == "DATA") "Buy Data Bundle" else "Buy Airtime",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Direct Bank Transfer • Instant VTpass",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonEmerald
                    )
                }
                IconButton(
                    onClick = { if (!isCreatingAccount) onDismiss() },
                    enabled = !isCreatingAccount
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White.copy(alpha = 0.7f)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (!isLockedToOrder) {
                    // Top switcher between Airtime and Data Bundles
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceVariant)
                            .padding(4.dp)
                    ) {
                        listOf("AIRTIME" to "Airtime", "DATA" to "Data Bundles").forEach { (type, label) ->
                            val isActive = selectedProductType == type
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (isActive) NeonEmerald else Color.Transparent)
                                    .clickable(enabled = !isCreatingAccount) {
                                        if (selectedProductType != type) {
                                            selectedProductType = type
                                            validationError = null
                                            if (checkoutState is VtuCheckoutState.Error) {
                                                viewModel.resetVtuCheckoutState()
                                            }
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = if (isActive) Color.Black else Color.White.copy(alpha = 0.75f)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                }

                when (val state = checkoutState) {
                    is VtuCheckoutState.AwaitingPayment -> {
                        val checkout = state.checkout
                        var copied by remember(checkout.accountNumber) { mutableStateOf(false) }

                        LaunchedEffect(copied) {
                            if (copied) {
                                delay(2000)
                                copied = false
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = DarkSurfaceVariant),
                            border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vtu_virtual_account_card")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.AccountBalance,
                                            contentDescription = null,
                                            tint = NeonEmerald,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "One-Time Transfer Account",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(LuxuryGold.copy(alpha = 0.16f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "PAY ONCE",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = LuxuryGold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = "Bank Name",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                                Text(
                                    text = checkout.bankName.ifBlank { "Flutterwave Virtual Bank" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = "Account Number",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = checkout.accountNumber,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 1.sp
                                        ),
                                        color = NeonEmerald,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("vtu_account_number_text")
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    FilledTonalButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(checkout.accountNumber))
                                            copied = true
                                            Toast.makeText(context, "Account number copied!", Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = NeonEmerald.copy(alpha = 0.16f),
                                            contentColor = NeonEmerald
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .testTag("vtu_copy_account_button")
                                    ) {
                                        Icon(
                                            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                            contentDescription = "Copy Account Number",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (copied) "Copied!" else "Copy",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Exact Amount to Transfer",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.7f)
                                    )
                                    Text(
                                        text = "₦${String.format(Locale.US, "%,.2f", checkout.amount)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = NeonEmerald
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "${checkout.network} • ${checkout.planName ?: checkout.productType} • ${checkout.recipientPhone}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.75f)
                                )
                                Text(
                                    text = "Ref: ${checkout.flwReference}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.5f)
                                )
                                if (!checkout.expiresAt.isNullOrBlank()) {
                                    Text(
                                        text = "Expires: ${checkout.expiresAt}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonCyan.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Live polling status indicator
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(NeonCyan.copy(alpha = 0.1f))
                                .border(1.dp, NeonCyan.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = NeonCyan,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Waiting for bank transfer...",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NeonCyan
                                )
                                Text(
                                    text = "Auto-fulfilling via VTpass once transfer clears",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Subtle sandbox simulation button for end-to-end testing
                        OutlinedButton(
                            onClick = {
                                viewModel.simulateSandboxVtuPayment(
                                    flwReference = checkout.flwReference,
                                    amountNgn = checkout.amount
                                ) { success, errorMsg ->
                                    if (!success) {
                                        Toast.makeText(
                                            context,
                                            errorMsg ?: "Sandbox simulation failed",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            enabled = !isSimulating,
                            border = BorderStroke(1.dp, LuxuryGold.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("vtu_simulate_transfer_button")
                        ) {
                            if (isSimulating) {
                                CircularProgressIndicator(
                                    color = LuxuryGold,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Simulating Transfer...", color = LuxuryGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            } else {
                                Icon(Icons.Default.Bolt, contentDescription = null, tint = LuxuryGold, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Simulate Sandbox Bank Transfer", color = LuxuryGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        TextButton(
                            onClick = { viewModel.resetVtuCheckoutState() },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Cancel & start new order", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                        }
                    }

                    is VtuCheckoutState.Fulfilled -> {
                        val order = state.order
                        Card(
                            colors = CardDefaults.cardColors(containerColor = DarkSurfaceVariant),
                            border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vtu_fulfilled_receipt_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(NeonEmerald.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Order Fulfilled",
                                        tint = NeonEmerald,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (order.productType.equals("DATA", true)) "Data Bundle Delivered!" else "Airtime Delivered!",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${order.network} • ${order.planName ?: order.productType} • ${order.recipientPhone}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.75f),
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                                Spacer(modifier = Modifier.height(8.dp))

                                ReceiptLineItem("Order ID", order.orderId.ifBlank { "N/A" })
                                ReceiptLineItem("Reference", order.flwReference.ifBlank { "N/A" })
                                ReceiptLineItem("Network", order.network)
                                if (!order.planName.isNullOrBlank()) {
                                    ReceiptLineItem("Plan", order.planName)
                                }
                                ReceiptLineItem("Phone Number", order.recipientPhone)
                                ReceiptLineItem("Amount Paid", "₦${String.format(Locale.US, "%,.2f", order.amountNgn)}")
                                ReceiptLineItem("Status", order.paymentStatus)
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                viewModel.resetVtuCheckoutState()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("vtu_done_button")
                        ) {
                            Text("Done", fontWeight = FontWeight.Bold, color = Color.Black)
                        }
                    }

                    else -> {
                        // Idle, CreatingAccount, Error
                        Text(
                            text = "Select Network",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            networks.forEach { net ->
                                val isSelected = selectedNetwork == net
                                val netColor = when (net) {
                                    "MTN" -> LuxuryGold
                                    "Airtel" -> VividCrimson
                                    "Glo" -> NeonEmerald
                                    else -> NeonCyan
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) netColor.copy(alpha = 0.18f) else DarkSurfaceVariant)
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) netColor else Color.Transparent,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable(enabled = !isCreatingAccount) {
                                            selectedNetwork = net
                                            validationError = null
                                        }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = net,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) netColor else Color.White,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { input ->
                                val filtered = input.filter { it.isDigit() || it == '+' }
                                if (filtered.length <= 15) {
                                    phoneInput = filtered
                                    validationError = null
                                }
                            },
                            enabled = !isCreatingAccount,
                            label = { Text("Nigerian Phone Number") },
                            placeholder = { Text("08011111111") },
                            leadingIcon = {
                                Icon(Icons.Default.Phone, contentDescription = null, tint = NeonEmerald)
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NeonEmerald,
                                focusedLabelColor = NeonEmerald,
                                cursorColor = NeonEmerald
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vtu_phone_input")
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    phoneInput = formatLocalPhone(userProfile?.phoneNumber)
                                    validationError = null
                                },
                                enabled = !isCreatingAccount,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = NeonEmerald.copy(alpha = 0.14f),
                                    contentColor = NeonEmerald
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .testTag("vtu_use_my_number_button")
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Use My Number", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }

                            FilledTonalButton(
                                onClick = {
                                    phoneInput = "08011111111"
                                    validationError = null
                                },
                                enabled = !isCreatingAccount,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = NeonCyan.copy(alpha = 0.14f),
                                    contentColor = NeonCyan
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .testTag("vtu_sandbox_number_button")
                            ) {
                                Text("Test: 08011111111", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (selectedProductType == "AIRTIME") {
                            Text(
                                text = "Quick Amount",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                quickAirtimeAmounts.forEach { preset ->
                                    val isSelected = airtimeAmountText == preset
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 60.dp, minHeight = 40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (isSelected) NeonEmerald.copy(alpha = 0.2f) else DarkSurfaceVariant)
                                            .border(
                                                1.dp,
                                                if (isSelected) NeonEmerald else Color.Transparent,
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable(enabled = !isCreatingAccount) {
                                                airtimeAmountText = preset
                                                validationError = null
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "₦${String.format(Locale.US, "%,d", preset.toInt())}",
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) NeonEmerald else Color.White,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            OutlinedTextField(
                                value = airtimeAmountText,
                                onValueChange = { input ->
                                    val filtered = input.filter { it.isDigit() || it == '.' }
                                    airtimeAmountText = filtered
                                    validationError = null
                                },
                                enabled = !isCreatingAccount,
                                label = { Text("Amount (₦)") },
                                placeholder = { Text("₦50 – ₦50,000") },
                                supportingText = {
                                    Text(
                                        text = "Amount range: ₦50 – ₦50,000",
                                        color = Color.White.copy(alpha = 0.5f)
                                    )
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonEmerald,
                                    focusedLabelColor = NeonEmerald,
                                    cursorColor = NeonEmerald
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vtu_amount_input")
                            )
                        } else {
                            // DATA BUNDLES
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$selectedNetwork Data Plans",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.7f)
                                )
                                if (!isLoadingPlans) {
                                    Text(
                                        text = "Refresh",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonCyan,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable(enabled = !isCreatingAccount) {
                                            viewModel.loadDataPlans(selectedNetwork)
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))

                            when {
                                isLoadingPlans -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(130.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(DarkSurfaceVariant),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator(
                                                color = NeonCyan,
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.5.dp
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = "Fetching live $selectedNetwork bundles...",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.7f)
                                            )
                                        }
                                    }
                                }

                                !dataPlansError.isNullOrBlank() -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(VividCrimson.copy(alpha = 0.12f))
                                            .border(1.dp, VividCrimson.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                            .padding(12.dp)
                                    ) {
                                        Column {
                                            Text(
                                                text = dataPlansError ?: "Failed to load data plans.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color.White
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            TextButton(
                                                onClick = { viewModel.loadDataPlans(selectedNetwork) },
                                                contentPadding = PaddingValues(0.dp)
                                            ) {
                                                Text("Tap to Retry", color = NeonCyan, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }

                                dataPlans.isEmpty() -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(DarkSurfaceVariant)
                                            .padding(16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "No data plans returned for $selectedNetwork.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.6f)
                                        )
                                    }
                                }

                                else -> {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 100.dp, max = 210.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(dataPlans, key = { it.variationCode }) { plan ->
                                            val isSelected = selectedPlan?.variationCode == plan.variationCode
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (isSelected) NeonEmerald.copy(alpha = 0.16f) else DarkSurfaceVariant
                                                    )
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (isSelected) NeonEmerald else Color(0xFF232D4B),
                                                        shape = RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable(enabled = !isCreatingAccount) {
                                                        selectedPlan = plan
                                                        validationError = null
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = plan.name,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color.White,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = "₦${String.format(Locale.US, "%,.0f", plan.amount)}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isSelected) NeonEmerald else NeonCyan
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val displayError = validationError ?: (state as? VtuCheckoutState.Error)?.message
                        if (!displayError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VividCrimson.copy(alpha = 0.14f))
                                    .border(1.dp, VividCrimson.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = displayError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = {
                                val phoneDigits = phoneInput.trim().filter { it.isDigit() }
                                if (phoneDigits.length !in 10..15) {
                                    validationError = "Please enter a valid Nigerian phone number."
                                    return@Button
                                }
                                if (selectedProductType == "AIRTIME") {
                                    val amt = airtimeAmountText.toDoubleOrNull() ?: 0.0
                                    if (amt < 50.0 || amt > 50000.0) {
                                        validationError = "Airtime amount must be between ₦50 and ₦50,000."
                                        return@Button
                                    }
                                    validationError = null
                                    viewModel.initiateVtuCheckout(
                                        productType = "AIRTIME",
                                        network = selectedNetwork,
                                        recipientPhone = phoneInput.trim(),
                                        amountNgn = amt
                                    )
                                } else {
                                    val plan = selectedPlan
                                    if (plan == null) {
                                        validationError = "Please select a data bundle plan."
                                        return@Button
                                    }
                                    validationError = null
                                    viewModel.initiateVtuCheckout(
                                        productType = "DATA",
                                        network = selectedNetwork,
                                        recipientPhone = phoneInput.trim(),
                                        amountNgn = plan.amount,
                                        variationCode = plan.variationCode,
                                        planName = plan.name
                                    )
                                }
                            },
                            enabled = !isCreatingAccount,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("vtu_proceed_button")
                        ) {
                            if (isCreatingAccount) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generating Account...", fontWeight = FontWeight.Bold, color = Color.Black)
                            } else {
                                Icon(Icons.Default.AccountBalance, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Proceed to Bank Transfer", fontWeight = FontWeight.Bold, color = Color.Black)
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
fun VtuOrderDetailsDialog(
    order: VtuOrderRecord,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Close", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = DarkSurface,
        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(NeonEmerald.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (order.productType.equals("DATA", true)) Icons.Default.Wifi else Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "VTU Order Receipt",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = order.paymentStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = vtuStatusColor(order.paymentStatus)
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                ReceiptLineItem("Order ID", order.orderId.ifBlank { "N/A" })
                ReceiptLineItem("Reference", order.flwReference.ifBlank { "N/A" })
                ReceiptLineItem("Network", order.network)
                ReceiptLineItem(
                    "Product",
                    order.planName?.takeIf { it.isNotBlank() } ?: order.productType
                )
                ReceiptLineItem("Recipient", order.recipientPhone)
                ReceiptLineItem("Amount", "₦${String.format(Locale.US, "%,.2f", order.amountNgn)}")
                if (order.createdAt.isNotBlank()) {
                    ReceiptLineItem("Created", order.createdAt.take(19).replace("T", " "))
                }
            }
        }
    )
}

fun vtuStatusColor(status: String): Color {
    return when (status.uppercase(Locale.US)) {
        "FULFILLED" -> NeonEmerald
        "PAID" -> NeonCyan
        "AWAITING_PAYMENT" -> LuxuryGold
        "FULFILLMENT_FAILED" -> VividCrimson
        else -> Color.White.copy(alpha = 0.7f)
    }
}
