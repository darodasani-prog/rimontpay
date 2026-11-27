package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.VtpassVariationOption
import com.example.ui.RimontViewModel
import com.example.ui.TransactionStatus
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.GlassySlate
import com.example.ui.theme.LuxuryGold
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.VividCrimson
import com.example.util.P2pIdentifierUtils
import java.util.Locale

private const val BILL_CONVENIENCE_FEE_NGN = 100.00

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun BillPaymentScreen(
    viewModel: RimontViewModel,
    billerType: String, // "AIRTIME", "DATA", "ELECTRICITY", "CABLE"
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val normalizedType = billerType.trim().uppercase(Locale.US)
    val txStatus by viewModel.transactionStatus.collectAsState()
    val wallet by viewModel.wallet.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()
    val hasTransactionPin by viewModel.hasTransactionPin.collectAsState()
    val fingerprintTransferEnabled by viewModel.fingerprintTransferEnabled.collectAsState()

    val vtpassDataPlans by viewModel.vtpassDataPlans.collectAsState()
    val isLoadingDataPlans by viewModel.isLoadingVtpassDataPlans.collectAsState()
    val dataPlansError by viewModel.vtpassDataPlansError.collectAsState()

    val vtpassCablePlans by viewModel.vtpassCablePlans.collectAsState()
    val isLoadingCablePlans by viewModel.isLoadingVtpassCablePlans.collectAsState()
    val cablePlansError by viewModel.vtpassCablePlansError.collectAsState()

    // 1. Common local states
    var selectedNetwork by remember { mutableStateOf("MTN") }
    var selectedValidityFilter by remember { mutableStateOf("All") }
    var phoneNumber by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var selectedDataVariation by remember { mutableStateOf<VtpassVariationOption?>(null) }
    var selectedCableVariation by remember { mutableStateOf<VtpassVariationOption?>(null) }

    // Electricity states
    var selectedElectricProvider by remember { mutableStateOf("Ikeja Electric (IKEDC)") }
    var meterType by remember { mutableStateOf("Prepaid") }
    var meterNumber by remember { mutableStateOf("") }
    var isCheckingMeter by remember { mutableStateOf(false) }
    var checkedCustomerName by remember { mutableStateOf("") }
    var meterVerifyError by remember { mutableStateOf<String?>(null) }

    // Cable states
    var selectedCableProvider by remember { mutableStateOf("DSTV") }
    var smartcardNumber by remember { mutableStateOf("") }
    var isCheckingSmartcard by remember { mutableStateOf(false) }
    var checkedSmartcardName by remember { mutableStateOf("") }
    var smartcardVerifyError by remember { mutableStateOf<String?>(null) }

    // Security confirmation states
    var showConfirmationSheet by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showCreatePinSheet by remember { mutableStateOf(false) }

    val availableBalance = wallet?.balance ?: 0.0

    LaunchedEffect(Unit) {
        viewModel.refreshAuthoritativeWallet()
    }

    LaunchedEffect(normalizedType, selectedNetwork) {
        if (normalizedType == "DATA") {
            selectedDataVariation = null
            viewModel.loadVtpassVariations("DATA", selectedNetwork)
        }
    }

    LaunchedEffect(normalizedType, selectedCableProvider) {
        if (normalizedType == "CABLE") {
            selectedCableVariation = null
            viewModel.loadVtpassVariations("CABLE", selectedCableProvider)
        }
    }

    val displayedDataPlans = remember(vtpassDataPlans, selectedValidityFilter) {
        vtpassDataPlans.filter { plan ->
            val lower = plan.name.lowercase(Locale.US)
            when (selectedValidityFilter) {
                "Daily" -> lower.contains("daily") ||
                    lower.contains("1 day") ||
                    lower.contains("2 days") ||
                    lower.contains("3 days") ||
                    lower.contains("24hrs") ||
                    lower.contains("24 hrs")
                "Weekly" -> lower.contains("weekly") ||
                    lower.contains("7 days") ||
                    lower.contains("7days") ||
                    lower.contains("14 days") ||
                    lower.contains("week")
                "Monthly" -> lower.contains("monthly") ||
                    lower.contains("30 days") ||
                    lower.contains("30days") ||
                    lower.contains("month") ||
                    lower.contains("yearly") ||
                    lower.contains("365")
                else -> true
            }
        }
    }

    // Autodetect Network logic (MTN: 0803, 0703, etc., Airtel: 0802, etc.)
    LaunchedEffect(phoneNumber) {
        val digits = phoneNumber.filter { it.isDigit() }
        if (digits.length >= 4) {
            val prefix = digits.take(4)
            selectedNetwork = when (prefix) {
                "0803", "0703", "0903", "0813", "0816", "0906", "0806", "0706", "0810", "0814" -> "MTN"
                "0802", "0702", "0902", "0812", "0901", "0907", "0701", "0708", "0912" -> "Airtel"
                "0805", "0705", "0905", "0815", "0811", "0915" -> "Glo"
                "0809", "0909", "0819", "0817", "0818", "0908" -> "9mobile"
                else -> selectedNetwork
            }
        }
    }

    fun openSecurityGate() {
        if (hasTransactionPin != true) {
            showCreatePinSheet = true
        } else {
            showConfirmationSheet = true
        }
    }

    fun executeAuthorizedBillPayment() {
        when (normalizedType) {
            "AIRTIME" -> {
                val amt = amountText.toDoubleOrNull() ?: 0.0
                viewModel.purchaseAirtime(
                    amount = amt,
                    phone = phoneNumber.trim(),
                    network = selectedNetwork,
                    pinOrBiometricVerified = true
                )
            }
            "DATA" -> {
                selectedDataVariation?.let { plan ->
                    viewModel.purchaseData(
                        plan = plan,
                        network = selectedNetwork,
                        phone = phoneNumber.trim(),
                        pinOrBiometricVerified = true
                    )
                }
            }
            "ELECTRICITY" -> {
                val amt = amountText.toDoubleOrNull() ?: 0.0
                viewModel.payElectricity(
                    provider = selectedElectricProvider,
                    meterNumber = meterNumber.trim(),
                    amount = amt,
                    meterType = meterType.lowercase(Locale.US),
                    customerName = checkedCustomerName.takeIf { it.isNotBlank() },
                    phone = userProfile?.phoneNumber,
                    pinOrBiometricVerified = true
                )
            }
            "CABLE" -> {
                selectedCableVariation?.let { plan ->
                    viewModel.purchaseCable(
                        plan = plan,
                        provider = selectedCableProvider,
                        smartcard = smartcardNumber.trim(),
                        customerName = checkedSmartcardName.takeIf { it.isNotBlank() },
                        phone = userProfile?.phoneNumber,
                        pinOrBiometricVerified = true
                    )
                }
            }
        }
    }

    BackHandler(enabled = txStatus !is TransactionStatus.Idle) {
        viewModel.clearTransactionStatus()
        onNavigateBack()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Decorative radial glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .drawBehind {
                    val color = when (normalizedType) {
                        "AIRTIME" -> NeonEmerald
                        "DATA" -> NeonCyan
                        "ELECTRICITY" -> LuxuryGold
                        "CABLE" -> Color(0xFFB388FF)
                        else -> NeonEmerald
                    }
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(color.copy(alpha = 0.12f), Color.Transparent),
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
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (normalizedType) {
                        "AIRTIME" -> "Buy Airtime"
                        "DATA" -> "Buy Data Bundle"
                        "ELECTRICITY" -> "Pay Electricity Bill"
                        "CABLE" -> "Cable TV Subscription"
                        else -> "Biller Payment"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            AnimatedContent(
                targetState = txStatus,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.weight(1f),
                label = "bill_tx_status"
            ) { currentStatus ->
                when (currentStatus) {
                    is TransactionStatus.Loading -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = NeonEmerald, modifier = Modifier.size(56.dp))
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "Processing Bill Payment...",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                "Debiting wallet & fulfilling via VTpass...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.55f)
                            )
                        }
                    }

                    is TransactionStatus.Success -> {
                        SuccessReceiptState(
                            receipt = currentStatus,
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
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = VividCrimson,
                                modifier = Modifier.size(80.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "Payment Failed",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                currentStatus.message,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.7f),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(32.dp))
                            Button(
                                onClick = { viewModel.clearTransactionStatus() },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Try Again", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    is TransactionStatus.Idle -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            contentPadding = PaddingValues(bottom = 28.dp)
                        ) {
                            when (normalizedType) {
                                "AIRTIME" -> {
                                    item {
                                        WalletBalanceBanner(
                                            balance = availableBalance,
                                            accent = NeonEmerald,
                                            badgeLabel = "₦0.00 Fee • Instant",
                                            isLowBalance = availableBalance < 50.0
                                        )
                                    }

                                    item {
                                        Text("Select Network Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        NetworkSelectorGrid(
                                            selectedNetwork = selectedNetwork,
                                            onNetworkSelect = { selectedNetwork = it }
                                        )
                                    }

                                    item {
                                        OutlinedTextField(
                                            value = phoneNumber,
                                            onValueChange = { raw ->
                                                val cleaned = raw.filter { it.isDigit() }
                                                if (cleaned.length <= 13) phoneNumber = cleaned
                                            },
                                            label = { Text("Mobile Phone Number") },
                                            placeholder = { Text("08012345678") },
                                            leadingIcon = { Icon(Icons.Default.PhoneIphone, null, tint = NeonEmerald) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                            modifier = Modifier.fillMaxWidth().testTag("airtime_phone_input")
                                        )
                                        if (phoneNumber.length >= 4) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                "Network selected: $selectedNetwork",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NeonEmerald
                                            )
                                        }
                                    }

                                    item {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { raw ->
                                                val filtered = raw.filter { it.isDigit() || it == '.' }
                                                if (filtered.count { it == '.' } <= 1) amountText = filtered
                                            },
                                            label = { Text("Recharge Amount (₦)") },
                                            placeholder = { Text("Enter Amount (min ₦50)") },
                                            leadingIcon = { Icon(Icons.Default.Payments, null, tint = NeonEmerald) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                            modifier = Modifier.fillMaxWidth().testTag("airtime_amount_input")
                                        )

                                        Spacer(modifier = Modifier.height(12.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf("100", "200", "500", "1000", "2000").forEach { preset ->
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(GlassySlate)
                                                        .clickable { amountText = preset }
                                                        .border(1.dp, if (amountText == preset) NeonEmerald else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                        .padding(vertical = 10.dp)
                                                ) {
                                                    Text("₦$preset", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 12.sp)
                                                }
                                            }
                                        }

                                        val enteredAmount = amountText.toDoubleOrNull() ?: 0.0
                                        if (enteredAmount >= 50.0) {
                                            Spacer(modifier = Modifier.height(12.dp))
                                            BillFeeBreakdownCard(
                                                amountNgn = enteredAmount,
                                                feeNgn = 0.0,
                                                accent = NeonEmerald
                                            )
                                        }
                                    }

                                    item {
                                        Button(
                                            onClick = {
                                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                                val cleaned = phoneNumber.filter { it.isDigit() }
                                                when {
                                                    cleaned.length < 10 ->
                                                        Toast.makeText(context, "Please enter a valid Nigerian phone number", Toast.LENGTH_SHORT).show()
                                                    amt < 50.0 ->
                                                        Toast.makeText(context, "Minimum airtime recharge is ₦50.00", Toast.LENGTH_SHORT).show()
                                                    amt > 50000.0 ->
                                                        Toast.makeText(context, "Maximum airtime recharge is ₦50,000.00", Toast.LENGTH_SHORT).show()
                                                    availableBalance < amt ->
                                                        Toast.makeText(
                                                            context,
                                                            "Insufficient wallet balance (₦${String.format(Locale.US, "%,.2f", availableBalance)}). Fund wallet first.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    else -> openSecurityGate()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("pay_airtime_submit")
                                        ) {
                                            Text("Buy Airtime", fontWeight = FontWeight.Bold, color = Color.Black)
                                        }
                                    }
                                }

                                "DATA" -> {
                                    item {
                                        WalletBalanceBanner(
                                            balance = availableBalance,
                                            accent = NeonCyan,
                                            badgeLabel = "₦0.00 Fee • Live VTpass",
                                            isLowBalance = availableBalance < 100.0
                                        )
                                    }

                                    item {
                                        Text("Select Network Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        NetworkSelectorGrid(
                                            selectedNetwork = selectedNetwork,
                                            onNetworkSelect = { selectedNetwork = it }
                                        )
                                    }

                                    item {
                                        OutlinedTextField(
                                            value = phoneNumber,
                                            onValueChange = { raw ->
                                                val cleaned = raw.filter { it.isDigit() }
                                                if (cleaned.length <= 13) phoneNumber = cleaned
                                            },
                                            label = { Text("Mobile Phone Number") },
                                            placeholder = { Text("08012345678") },
                                            leadingIcon = { Icon(Icons.Default.PhoneIphone, null, tint = NeonCyan) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonCyan, focusedLabelColor = NeonCyan),
                                            modifier = Modifier.fillMaxWidth().testTag("data_phone_input")
                                        )
                                        if (phoneNumber.length >= 4) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                "Network selected: $selectedNetwork",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NeonCyan
                                            )
                                        }
                                    }

                                    item {
                                        Column {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Choose Live Data Bundle", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                                IconButton(
                                                    onClick = { viewModel.loadVtpassVariations("DATA", selectedNetwork) },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Data Bundles", tint = NeonCyan)
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                listOf("All", "Daily", "Weekly", "Monthly").forEach { filter ->
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(if (selectedValidityFilter == filter) NeonCyan.copy(alpha = 0.2f) else GlassySlate)
                                                            .clickable { selectedValidityFilter = filter }
                                                            .border(
                                                                1.dp,
                                                                if (selectedValidityFilter == filter) NeonCyan else Color(0xFF232D4B),
                                                                RoundedCornerShape(12.dp)
                                                            )
                                                            .padding(vertical = 8.dp)
                                                    ) {
                                                        Text(
                                                            filter,
                                                            fontWeight = if (selectedValidityFilter == filter) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (selectedValidityFilter == filter) NeonCyan else Color.White,
                                                            fontSize = 12.sp
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    when {
                                        isLoadingDataPlans -> {
                                            item {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 24.dp),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    CircularProgressIndicator(color = NeonCyan, modifier = Modifier.size(22.dp))
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Text("Loading live $selectedNetwork bundles...", color = Color.White.copy(alpha = 0.7f))
                                                }
                                            }
                                        }
                                        !dataPlansError.isNullOrBlank() -> {
                                            item {
                                                ErrorRetryCard(
                                                    message = dataPlansError.orEmpty(),
                                                    accent = NeonCyan,
                                                    onRetry = { viewModel.loadVtpassVariations("DATA", selectedNetwork) }
                                                )
                                            }
                                        }
                                        displayedDataPlans.isEmpty() -> {
                                            item {
                                                Text(
                                                    "No plans available for $selectedNetwork ($selectedValidityFilter)",
                                                    color = Color.White.copy(alpha = 0.55f)
                                                )
                                            }
                                        }
                                        else -> {
                                            items(displayedDataPlans, key = { it.variationCode }) { plan ->
                                                val isSelected = selectedDataVariation?.variationCode == plan.variationCode
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .background(if (isSelected) NeonCyan.copy(alpha = 0.1f) else GlassySlate)
                                                        .clickable { selectedDataVariation = plan }
                                                        .border(
                                                            width = if (isSelected) 1.5.dp else 1.dp,
                                                            color = if (isSelected) NeonCyan else Color(0xFF232D4B),
                                                            shape = RoundedCornerShape(16.dp)
                                                        )
                                                        .padding(16.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                                            Text(
                                                                plan.name,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color.White,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Spacer(modifier = Modifier.height(2.dp))
                                                            Text(
                                                                "Code: ${plan.variationCode}",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.White.copy(alpha = 0.5f)
                                                            )
                                                        }
                                                        Text(
                                                            "₦${String.format(Locale.US, "%,.0f", plan.effectiveAmount)}",
                                                            fontWeight = FontWeight.Bold,
                                                            color = NeonCyan
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    selectedDataVariation?.let { chosenPlan ->
                                        item {
                                            BillFeeBreakdownCard(
                                                amountNgn = chosenPlan.effectiveAmount,
                                                feeNgn = 0.0,
                                                accent = NeonCyan,
                                                label = chosenPlan.name
                                            )
                                        }
                                    }

                                    item {
                                        Button(
                                            onClick = {
                                                val plan = selectedDataVariation
                                                val cleaned = phoneNumber.filter { it.isDigit() }
                                                when {
                                                    cleaned.length < 10 ->
                                                        Toast.makeText(context, "Please enter a valid Nigerian phone number", Toast.LENGTH_SHORT).show()
                                                    plan == null ->
                                                        Toast.makeText(context, "Please select a data bundle plan", Toast.LENGTH_SHORT).show()
                                                    availableBalance < plan.effectiveAmount ->
                                                        Toast.makeText(
                                                            context,
                                                            "Insufficient wallet balance (₦${String.format(Locale.US, "%,.2f", availableBalance)}). Plan costs ₦${String.format(Locale.US, "%,.2f", plan.effectiveAmount)}.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    else -> openSecurityGate()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("pay_data_submit")
                                        ) {
                                            Text("Purchase Data Bundle", fontWeight = FontWeight.Bold, color = Color.Black)
                                        }
                                    }
                                }

                                "ELECTRICITY" -> {
                                    item {
                                        WalletBalanceBanner(
                                            balance = availableBalance,
                                            accent = LuxuryGold,
                                            badgeLabel = "₦100.00 Convenience Fee",
                                            isLowBalance = availableBalance < 200.0
                                        )
                                    }

                                    item {
                                        Column {
                                            Text("Meter Type", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                listOf("Prepaid", "Postpaid").forEach { type ->
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(if (meterType == type) LuxuryGold.copy(alpha = 0.2f) else GlassySlate)
                                                            .clickable {
                                                                meterType = type
                                                                checkedCustomerName = ""
                                                                meterVerifyError = null
                                                            }
                                                            .border(
                                                                1.dp,
                                                                if (meterType == type) LuxuryGold else Color(0xFF232D4B),
                                                                RoundedCornerShape(12.dp)
                                                            )
                                                            .padding(vertical = 12.dp)
                                                    ) {
                                                        Text(
                                                            "$type ${if (type == "Prepaid") "(Token)" else "(Bill)"}",
                                                            fontWeight = if (meterType == type) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (meterType == type) LuxuryGold else Color.White
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        Text("Select Electricity Provider (DISCO)", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        val discos = listOf(
                                            "Ikeja Electric (IKEDC)",
                                            "Eko Electric (EKEDC)",
                                            "Abuja Electric (AEDC)",
                                            "Kano Electric (KEDCO)",
                                            "Ibadan Electric (IBEDC)",
                                            "Port Harcourt (PHEDC)",
                                            "Jos Electric (JED)",
                                            "Kaduna Electric (KAEDCO)",
                                            "Enugu Electric (EEDC)",
                                            "Benin Electric (BEDC)"
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            discos.forEach { provider ->
                                                val isSelected = selectedElectricProvider == provider
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(if (isSelected) LuxuryGold.copy(alpha = 0.12f) else GlassySlate)
                                                        .clickable {
                                                            selectedElectricProvider = provider
                                                            checkedCustomerName = ""
                                                            meterVerifyError = null
                                                        }
                                                        .border(1.dp, if (isSelected) LuxuryGold else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                        .padding(14.dp)
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(Icons.Default.ElectricBolt, null, tint = LuxuryGold)
                                                        Spacer(modifier = Modifier.width(12.dp))
                                                        Text(provider, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, color = Color.White)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        OutlinedTextField(
                                            value = meterNumber,
                                            onValueChange = { raw ->
                                                val cleaned = raw.filter { it.isDigit() }
                                                if (cleaned.length <= 13) {
                                                    meterNumber = cleaned
                                                    checkedCustomerName = ""
                                                    meterVerifyError = null
                                                }
                                            },
                                            label = { Text("Meter Number (8-13 digits)") },
                                            placeholder = { Text("1111111111111") },
                                            leadingIcon = { Icon(Icons.Default.Numbers, null, tint = LuxuryGold) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            trailingIcon = {
                                                if (meterNumber.length >= 8 && checkedCustomerName.isEmpty()) {
                                                    TextButton(
                                                        enabled = !isCheckingMeter,
                                                        onClick = {
                                                            isCheckingMeter = true
                                                            meterVerifyError = null
                                                            viewModel.verifyElectricityMeter(
                                                                provider = selectedElectricProvider,
                                                                meterNumber = meterNumber,
                                                                meterType = meterType.lowercase(Locale.US)
                                                            ) { success, resultText ->
                                                                isCheckingMeter = false
                                                                if (success) {
                                                                    checkedCustomerName = resultText
                                                                    meterVerifyError = null
                                                                } else {
                                                                    checkedCustomerName = ""
                                                                    meterVerifyError = resultText
                                                                }
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("electricity_validate_button")
                                                    ) {
                                                        if (isCheckingMeter) {
                                                            CircularProgressIndicator(color = LuxuryGold, modifier = Modifier.size(16.dp))
                                                        } else {
                                                            Text("Lookup", color = LuxuryGold, fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = LuxuryGold, focusedLabelColor = LuxuryGold),
                                            modifier = Modifier.fillMaxWidth().testTag("electricity_meter_input")
                                        )

                                        if (checkedCustomerName.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(NeonEmerald.copy(alpha = 0.1f))
                                                    .border(1.dp, NeonEmerald.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                                    .padding(14.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.VerifiedUser, null, tint = NeonEmerald, modifier = Modifier.size(24.dp))
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column {
                                                        Text("Customer Verified", style = MaterialTheme.typography.labelSmall, color = NeonEmerald, fontWeight = FontWeight.Bold)
                                                        Text(checkedCustomerName, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
                                                    }
                                                }
                                            }
                                        } else if (!meterVerifyError.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = meterVerifyError.orEmpty(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = VividCrimson
                                            )
                                        }
                                    }

                                    item {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { raw ->
                                                val filtered = raw.filter { it.isDigit() || it == '.' }
                                                if (filtered.count { it == '.' } <= 1) amountText = filtered
                                            },
                                            label = { Text("Recharge Amount (₦)") },
                                            placeholder = { Text("Enter Amount (min ₦500)") },
                                            leadingIcon = { Icon(Icons.Default.Payments, null, tint = LuxuryGold) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = LuxuryGold, focusedLabelColor = LuxuryGold),
                                            modifier = Modifier.fillMaxWidth().testTag("electricity_amount_input")
                                        )

                                        Spacer(modifier = Modifier.height(12.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf("1000", "2000", "5000", "10000").forEach { preset ->
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(GlassySlate)
                                                        .clickable { amountText = preset }
                                                        .border(1.dp, if (amountText == preset) LuxuryGold else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                        .padding(vertical = 10.dp)
                                                ) {
                                                    Text("₦$preset", fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                            }
                                        }

                                        val enteredAmount = amountText.toDoubleOrNull() ?: 0.0
                                        if (enteredAmount >= 100.0) {
                                            Spacer(modifier = Modifier.height(12.dp))
                                            BillFeeBreakdownCard(
                                                amountNgn = enteredAmount,
                                                feeNgn = BILL_CONVENIENCE_FEE_NGN,
                                                accent = LuxuryGold
                                            )
                                        }
                                    }

                                    item {
                                        Button(
                                            onClick = {
                                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                                val totalDebit = amt + BILL_CONVENIENCE_FEE_NGN
                                                val cleaned = meterNumber.trim().filter { it.isDigit() }
                                                when {
                                                    cleaned.length < 8 ->
                                                        Toast.makeText(context, "Meter number must be between 8 and 13 digits", Toast.LENGTH_SHORT).show()
                                                    checkedCustomerName.isEmpty() ->
                                                        Toast.makeText(context, "Please tap Lookup to verify meter details first", Toast.LENGTH_SHORT).show()
                                                    amt < 100.0 ->
                                                        Toast.makeText(context, "Minimum electricity payment is ₦100.00", Toast.LENGTH_SHORT).show()
                                                    amt > 500000.0 ->
                                                        Toast.makeText(context, "Maximum electricity payment is ₦500,000.00", Toast.LENGTH_SHORT).show()
                                                    availableBalance < totalDebit ->
                                                        Toast.makeText(
                                                            context,
                                                            "Insufficient balance (₦${String.format(Locale.US, "%,.2f", availableBalance)}). Total required: ₦${String.format(Locale.US, "%,.2f", totalDebit)}.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    else -> openSecurityGate()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = LuxuryGold),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("pay_electricity_submit")
                                        ) {
                                            Text("Pay Electricity Bill", fontWeight = FontWeight.Bold, color = Color.Black)
                                        }
                                    }
                                }

                                "CABLE" -> {
                                    item {
                                        WalletBalanceBanner(
                                            balance = availableBalance,
                                            accent = Color(0xFFB388FF),
                                            badgeLabel = "₦100.00 Convenience Fee",
                                            isLowBalance = availableBalance < 500.0
                                        )
                                    }

                                    item {
                                        Text("Select Cable Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf("DSTV", "GOtv", "StarTimes").forEach { provider ->
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(if (selectedCableProvider == provider) Color(0xFFB388FF).copy(alpha = 0.16f) else GlassySlate)
                                                        .clickable {
                                                            if (selectedCableProvider != provider) {
                                                                selectedCableProvider = provider
                                                                checkedSmartcardName = ""
                                                                smartcardVerifyError = null
                                                                selectedCableVariation = null
                                                            }
                                                        }
                                                        .border(1.dp, if (selectedCableProvider == provider) Color(0xFFB388FF) else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                        .padding(vertical = 12.dp)
                                                ) {
                                                    Text(provider, fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        OutlinedTextField(
                                            value = smartcardNumber,
                                            onValueChange = { raw ->
                                                val cleaned = raw.filter { it.isDigit() }
                                                if (cleaned.length <= 14) {
                                                    smartcardNumber = cleaned
                                                    checkedSmartcardName = ""
                                                    smartcardVerifyError = null
                                                }
                                            },
                                            label = { Text("Smartcard / IUC Number") },
                                            placeholder = { Text("1212121212") },
                                            leadingIcon = { Icon(Icons.Default.CardMembership, null, tint = Color(0xFFB388FF)) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            trailingIcon = {
                                                if (smartcardNumber.length >= 8 && checkedSmartcardName.isEmpty()) {
                                                    TextButton(
                                                        enabled = !isCheckingSmartcard,
                                                        onClick = {
                                                            isCheckingSmartcard = true
                                                            smartcardVerifyError = null
                                                            viewModel.verifyCableSmartcard(selectedCableProvider, smartcardNumber) { success, resultText ->
                                                                isCheckingSmartcard = false
                                                                if (success) {
                                                                    checkedSmartcardName = resultText
                                                                    smartcardVerifyError = null
                                                                } else {
                                                                    checkedSmartcardName = ""
                                                                    smartcardVerifyError = resultText
                                                                }
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("cable_validate_button")
                                                    ) {
                                                        if (isCheckingSmartcard) {
                                                            CircularProgressIndicator(color = Color(0xFFB388FF), modifier = Modifier.size(16.dp))
                                                        } else {
                                                            Text("Lookup", color = Color(0xFFB388FF), fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFFB388FF), focusedLabelColor = Color(0xFFB388FF)),
                                            modifier = Modifier.fillMaxWidth().testTag("cable_card_input")
                                        )

                                        if (checkedSmartcardName.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(8.dp))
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
                                                        Text("Decoder Account Verified", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                                                        Text(checkedSmartcardName, fontWeight = FontWeight.Bold, color = Color.White)
                                                    }
                                                }
                                            }
                                        } else if (!smartcardVerifyError.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = smartcardVerifyError.orEmpty(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = VividCrimson
                                            )
                                        }
                                    }

                                    item {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Choose Live Bouquet", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                            IconButton(
                                                onClick = { viewModel.loadVtpassVariations("CABLE", selectedCableProvider) },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Bouquets", tint = Color(0xFFB388FF))
                                            }
                                        }
                                    }

                                    when {
                                        isLoadingCablePlans -> {
                                            item {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 24.dp),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    CircularProgressIndicator(color = Color(0xFFB388FF), modifier = Modifier.size(22.dp))
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Text("Loading $selectedCableProvider bouquets...", color = Color.White.copy(alpha = 0.7f))
                                                }
                                            }
                                        }
                                        !cablePlansError.isNullOrBlank() -> {
                                            item {
                                                ErrorRetryCard(
                                                    message = cablePlansError.orEmpty(),
                                                    accent = Color(0xFFB388FF),
                                                    onRetry = { viewModel.loadVtpassVariations("CABLE", selectedCableProvider) }
                                                )
                                            }
                                        }
                                        vtpassCablePlans.isEmpty() -> {
                                            item {
                                                Text("No bouquets returned for $selectedCableProvider", color = Color.White.copy(alpha = 0.55f))
                                            }
                                        }
                                        else -> {
                                            items(vtpassCablePlans, key = { it.variationCode }) { plan ->
                                                val isSelected = selectedCableVariation?.variationCode == plan.variationCode
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .background(if (isSelected) Color(0xFFB388FF).copy(alpha = 0.12f) else GlassySlate)
                                                        .clickable { selectedCableVariation = plan }
                                                        .border(1.dp, if (isSelected) Color(0xFFB388FF) else Color(0xFF232D4B), RoundedCornerShape(16.dp))
                                                        .padding(16.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                                            Text(
                                                                plan.name,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color.White,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                "Code: ${plan.variationCode}",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.White.copy(alpha = 0.5f)
                                                            )
                                                        }
                                                        Text(
                                                            "₦${String.format(Locale.US, "%,.0f", plan.effectiveAmount)}",
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color(0xFFB388FF)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    selectedCableVariation?.let { chosenPlan ->
                                        item {
                                            BillFeeBreakdownCard(
                                                amountNgn = chosenPlan.effectiveAmount,
                                                feeNgn = BILL_CONVENIENCE_FEE_NGN,
                                                accent = Color(0xFFB388FF),
                                                label = chosenPlan.name
                                            )
                                        }
                                    }

                                    item {
                                        Button(
                                            onClick = {
                                                val plan = selectedCableVariation
                                                val totalDebit = (plan?.effectiveAmount ?: 0.0) + BILL_CONVENIENCE_FEE_NGN
                                                when {
                                                    smartcardNumber.length < 8 ->
                                                        Toast.makeText(context, "Enter a valid smartcard number", Toast.LENGTH_SHORT).show()
                                                    checkedSmartcardName.isEmpty() ->
                                                        Toast.makeText(context, "Please tap Lookup to verify smartcard details first", Toast.LENGTH_SHORT).show()
                                                    plan == null ->
                                                        Toast.makeText(context, "Please select a Cable TV bouquet", Toast.LENGTH_SHORT).show()
                                                    availableBalance < totalDebit ->
                                                        Toast.makeText(
                                                            context,
                                                            "Insufficient balance (₦${String.format(Locale.US, "%,.2f", availableBalance)}). Total required: ₦${String.format(Locale.US, "%,.2f", totalDebit)}.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    else -> openSecurityGate()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB388FF)),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("pay_cable_submit")
                                        ) {
                                            Text("Subscribe Decoder", fontWeight = FontWeight.Bold, color = Color.Black)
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

    // Confirmation Bottom Sheet (Biometric Fingerprint + 4-Digit PIN option)
    if (showConfirmationSheet) {
        val (confirmRecipient, confirmProvider, confirmAccount, confirmAmount, confirmFee, confirmNarration) = when (normalizedType) {
            "AIRTIME" -> BillConfirmParams(
                recipient = phoneNumber.trim(),
                provider = "$selectedNetwork Airtime",
                account = phoneNumber.trim(),
                amount = amountText.toDoubleOrNull() ?: 0.0,
                fee = 0.0,
                narration = "VTpass Instant Airtime Top-up"
            )
            "DATA" -> BillConfirmParams(
                recipient = phoneNumber.trim(),
                provider = "$selectedNetwork Data",
                account = phoneNumber.trim(),
                amount = selectedDataVariation?.effectiveAmount ?: 0.0,
                fee = 0.0,
                narration = selectedDataVariation?.name.orEmpty()
            )
            "ELECTRICITY" -> BillConfirmParams(
                recipient = checkedCustomerName.ifBlank { meterNumber.trim() },
                provider = selectedElectricProvider,
                account = "${meterNumber.trim()} ($meterType)",
                amount = amountText.toDoubleOrNull() ?: 0.0,
                fee = BILL_CONVENIENCE_FEE_NGN,
                narration = "$meterType Meter Recharge"
            )
            else -> BillConfirmParams(
                recipient = checkedSmartcardName.ifBlank { smartcardNumber.trim() },
                provider = selectedCableProvider,
                account = smartcardNumber.trim(),
                amount = selectedCableVariation?.effectiveAmount ?: 0.0,
                fee = BILL_CONVENIENCE_FEE_NGN,
                narration = selectedCableVariation?.name.orEmpty()
            )
        }

        TransferConfirmationBottomSheet(
            recipientName = confirmRecipient,
            bankName = confirmProvider,
            accountNumber = confirmAccount,
            amountNgn = confirmAmount,
            narration = confirmNarration,
            fingerprintTransferEnabled = fingerprintTransferEnabled,
            sheetTitle = "Confirm Bill Payment",
            biometricTitle = "Authorize Bill Payment",
            destinationLabel = "Service Provider",
            accountLabel = if (normalizedType == "ELECTRICITY") "Meter Number" else if (normalizedType == "CABLE") "Smartcard / IUC" else "Phone Number",
            feeNgn = confirmFee,
            feeLabel = if (confirmFee <= 0.0) "₦0.00 (Free)" else "₦${String.format(Locale.US, "%,.2f", confirmFee)}",
            onBiometricAuthorized = {
                showConfirmationSheet = false
                executeAuthorizedBillPayment()
            },
            onUsePinInstead = {
                showConfirmationSheet = false
                if (hasTransactionPin != true) {
                    showCreatePinSheet = true
                } else {
                    showPinDialog = true
                }
            },
            onDismiss = { showConfirmationSheet = false }
        )
    }

    if (showCreatePinSheet) {
        CreateTransactionPinBottomSheet(
            viewModel = viewModel,
            onPinCreated = {
                showCreatePinSheet = false
                Toast.makeText(
                    context,
                    "Transaction PIN created. Authorize payment to proceed.",
                    Toast.LENGTH_SHORT
                ).show()
                showConfirmationSheet = true
            },
            onDismiss = { showCreatePinSheet = false }
        )
    }

    if (showPinDialog) {
        val pinTarget = when (normalizedType) {
            "AIRTIME", "DATA" -> "$selectedNetwork ($phoneNumber)"
            "ELECTRICITY" -> checkedCustomerName.ifBlank { meterNumber }
            else -> checkedSmartcardName.ifBlank { smartcardNumber }
        }
        val totalToConfirm = when (normalizedType) {
            "AIRTIME" -> amountText.toDoubleOrNull() ?: 0.0
            "DATA" -> selectedDataVariation?.effectiveAmount ?: 0.0
            "ELECTRICITY" -> (amountText.toDoubleOrNull() ?: 0.0) + BILL_CONVENIENCE_FEE_NGN
            else -> (selectedCableVariation?.effectiveAmount ?: 0.0) + BILL_CONVENIENCE_FEE_NGN
        }

        VerifyTransactionPinSheet(
            viewModel = viewModel,
            amountNgn = totalToConfirm,
            recipientLabel = pinTarget,
            onPinVerified = {
                showPinDialog = false
                executeAuthorizedBillPayment()
            },
            onPinNotSet = {
                showPinDialog = false
                showCreatePinSheet = true
            },
            onDismiss = { showPinDialog = false }
        )
    }
}

private data class BillConfirmParams(
    val recipient: String,
    val provider: String,
    val account: String,
    val amount: Double,
    val fee: Double,
    val narration: String
)

@Composable
private fun WalletBalanceBanner(
    balance: Double,
    accent: Color,
    badgeLabel: String,
    isLowBalance: Boolean
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = GlassySlate),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    "Available Wallet Balance",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.6f)
                )
                Text(
                    "₦${String.format(Locale.US, "%,.2f", balance)}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isLowBalance) VividCrimson else accent
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accent.copy(alpha = 0.15f)
            ) {
                Text(
                    badgeLabel,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun BillFeeBreakdownCard(
    amountNgn: Double,
    feeNgn: Double,
    accent: Color,
    label: String? = null
) {
    val total = amountNgn + feeNgn
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!label.isNullOrBlank()) {
                Text(label, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Bill Amount", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f))
                Text("₦${String.format(Locale.US, "%,.2f", amountNgn)}", style = MaterialTheme.typography.bodySmall, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Convenience Fee", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f))
                Text(
                    if (feeNgn <= 0.0) "₦0.00 (Free)" else "₦${String.format(Locale.US, "%,.2f", feeNgn)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feeNgn <= 0.0) NeonEmerald else accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Total Debit", style = MaterialTheme.typography.bodyMedium, color = Color.White, fontWeight = FontWeight.Bold)
                Text("₦${String.format(Locale.US, "%,.2f", total)}", style = MaterialTheme.typography.bodyMedium, color = accent, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun ErrorRetryCard(
    message: String,
    accent: Color,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = VividCrimson.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = Color.White)
            OutlinedButton(
                onClick = onRetry,
                border = BorderStroke(1.dp, accent),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(40.dp)
            ) {
                Text("Retry Loading", color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun NetworkSelectorGrid(
    selectedNetwork: String,
    onNetworkSelect: (String) -> Unit
) {
    val networks = listOf(
        Pair("MTN", Color(0xFFFFEB3B)),
        Pair("Airtel", Color(0xFFFF1744)),
        Pair("Glo", Color(0xFF00E676)),
        Pair("9mobile", Color(0xFF00796B))
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        networks.forEach { (name, color) ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(GlassySlate)
                    .clickable { onNetworkSelect(name) }
                    .border(
                        width = 1.5.dp,
                        color = if (selectedNetwork == name) color else Color(0xFF232D4B),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .padding(vertical = 14.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(color)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(name, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

// Full screen success digital receipt display
@Composable
fun SuccessReceiptState(
    receipt: TransactionStatus.Success,
    onClose: () -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(NeonEmerald.copy(alpha = 0.15f))
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = NeonEmerald,
                modifier = Modifier.size(60.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = receipt.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = receipt.description,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        val isTransferReceipt = receipt.type.equals("TRANSFER", ignoreCase = true) ||
            receipt.type.equals("P2P_TRANSFER", ignoreCase = true)
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = GlassySlate),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                if (isTransferReceipt) {
                    ReceiptLineItem("Reference", receipt.reference.ifBlank { receipt.id })
                    ReceiptLineItem(
                        "Transfer Type",
                        if (receipt.type.equals("P2P_TRANSFER", ignoreCase = true)) "RimontPay Instant" else "Bank Transfer"
                    )
                    ReceiptLineItem("Amount Sent", "₦${String.format(Locale.US, "%,.2f", receipt.amount)}")
                    ReceiptLineItem("Fee", "₦0.00")
                    ReceiptLineItem("Status", "SUCCESSFUL")
                } else {
                    ReceiptLineItem("Biller Reference", receipt.reference)
                    ReceiptLineItem("Biller Type", receipt.type)
                    ReceiptLineItem("Bill Amount", "₦${String.format(Locale.US, "%,.2f", receipt.amount)}")
                    ReceiptLineItem(
                        "Convenience Fee",
                        if (receipt.fee <= 0.0) "₦0.00 (Free)" else "₦${String.format(Locale.US, "%,.2f", receipt.fee)}"
                    )
                    ReceiptLineItem("Total Paid", "₦${String.format(Locale.US, "%,.2f", receipt.totalDebited)}")
                    if (!receipt.units.isNullOrBlank()) {
                        ReceiptLineItem("Units", receipt.units)
                    }
                    ReceiptLineItem("Gateway", "VTpass Live")
                }

                if (!receipt.token.isNullOrEmpty()) {
                    HorizontalDivider(color = Color(0xFF232D4B), modifier = Modifier.padding(vertical = 12.dp))
                    Text(
                        "PREPAID ELECTRICITY TOKEN",
                        style = MaterialTheme.typography.labelSmall,
                        color = LuxuryGold,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        receipt.token,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        letterSpacing = 1.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    Text(
                        "Punch this token into your prepaid meter keypad.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.45f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    )
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Electricity Token", receipt.token.replace("-", ""))
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Prepaid token copied to clipboard!", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LuxuryGold),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(48.dp).testTag("copy_token_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Token", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(40.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = {
                    val shareBody = P2pIdentifierUtils.formatReceiptShareText(
                        title = receipt.title,
                        description = receipt.description,
                        amount = receipt.totalDebited,
                        reference = receipt.reference.ifBlank { receipt.id },
                        type = receipt.type
                    )
                    try {
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, shareBody)
                            type = "text/plain"
                        }
                        val shareIntent = Intent.createChooser(sendIntent, "Share RimontPay Receipt")
                        context.startActivity(shareIntent)
                    } catch (_: Exception) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("RimontPay Receipt", shareBody))
                        Toast.makeText(context, "Receipt copied to clipboard", Toast.LENGTH_SHORT).show()
                    }
                },
                border = BorderStroke(1.dp, NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("receipt_share_button")
            ) {
                Icon(Icons.Default.Share, contentDescription = "Share Receipt", tint = NeonEmerald)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Share Receipt", color = NeonEmerald, fontWeight = FontWeight.SemiBold)
            }

            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("receipt_done_button")
            ) {
                Text("Done", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}
