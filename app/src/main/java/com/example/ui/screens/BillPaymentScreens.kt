package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import com.example.data.BillerPlan
import com.example.ui.RimontViewModel
import com.example.ui.TransactionStatus
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun BillPaymentScreen(
    viewModel: RimontViewModel,
    billerType: String, // "AIRTIME", "DATA", "ELECTRICITY", "CABLE"
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val txStatus by viewModel.transactionStatus.collectAsState()
    val wallet by viewModel.wallet.collectAsState()

    // 1. Common local states
    var selectedNetwork by remember { mutableStateOf("MTN") }
    var selectedValidityFilter by remember { mutableStateOf("All") }
    var phoneNumber by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf<BillerPlan?>(null) }
    
    // Electricity states
    var selectedElectricProvider by remember { mutableStateOf("Ikeja Electric (IKEDC)") }
    var meterType by remember { mutableStateOf("Prepaid") }
    var meterNumber by remember { mutableStateOf("") }
    var isCheckingMeter by remember { mutableStateOf(false) }
    var checkedCustomerName by remember { mutableStateOf("") }

    // Cable states
    var selectedCableProvider by remember { mutableStateOf("DSTV") }
    var smartcardNumber by remember { mutableStateOf("") }
    var isCheckingSmartcard by remember { mutableStateOf(false) }
    var checkedSmartcardName by remember { mutableStateOf("") }

    // Security states
    var showPinDialog by remember { mutableStateOf(false) }
    var transactionPin by remember { mutableStateOf("") }

    // Pre-load plan lists from DB via ViewModel
    val dataPlansFlow = remember(selectedNetwork) { viewModel.getBillerPlans("DATA") }
    val dataPlans by dataPlansFlow.collectAsState(initial = emptyList<BillerPlan>())
    val filteredDataPlans = dataPlans.filter { it.providerName.equals(selectedNetwork, ignoreCase = true) }
    val displayedDataPlans = filteredDataPlans.filter { plan ->
        when (selectedValidityFilter) {
            "Daily" -> plan.validity.contains("Day", ignoreCase = true) && !plan.validity.contains("30", ignoreCase = true) && !plan.validity.contains("7", ignoreCase = true)
            "Weekly" -> plan.validity.contains("7", ignoreCase = true) || plan.validity.contains("Week", ignoreCase = true) || plan.validity.contains("2-Day", ignoreCase = true)
            "Monthly" -> plan.validity.contains("30", ignoreCase = true) || plan.validity.contains("Month", ignoreCase = true)
            else -> true
        }
    }

    val cablePlansFlow = remember(selectedCableProvider) { viewModel.getBillerPlans("CABLE") }
    val cablePlans by cablePlansFlow.collectAsState(initial = emptyList<BillerPlan>())
    val filteredCablePlans = cablePlans.filter { it.providerName.equals(selectedCableProvider, ignoreCase = true) }

    // Autodetect Network logic (MTN: 0803, 0703, etc., Airtel: 0802, etc.)
    LaunchedEffect(phoneNumber) {
        if (phoneNumber.length >= 4) {
            val prefix = phoneNumber.take(4)
            selectedNetwork = when (prefix) {
                "0803", "0703", "0903", "0813", "0816", "0906", "0806" -> "MTN"
                "0802", "0702", "0902", "0812", "0901", "0907" -> "Airtel"
                "0805", "0705", "0905", "0815", "0811" -> "Glo"
                "0809", "0909", "0819", "0817", "0818", "0908" -> "9mobile"
                else -> selectedNetwork
            }
        }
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
                    val color = when (billerType) {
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
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (billerType) {
                        "AIRTIME" -> "Buy Airtime"
                        "DATA" -> "Buy Data Bundle"
                        "ELECTRICITY" -> "Pay Electricity Bill"
                        "CABLE" -> "Cable TV Sub"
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
                modifier = Modifier.weight(1f)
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
                                "Securing Biller Transaction...",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                "Authenticating with partner network...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.5f)
                            )
                        }
                    }

                    is TransactionStatus.Success -> {
                        // Display beautiful receipt success animation directly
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
                                color = Color.White.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center
                            )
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
                        // Normal input flow
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            when (billerType) {
                                "AIRTIME" -> {
                                    // 0. Available wallet balance indicator
                                    item {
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
                                                        "₦${String.format("%,.2f", wallet?.balance ?: 0.0)}",
                                                        style = MaterialTheme.typography.titleLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if ((wallet?.balance ?: 0.0) < 50.0) VividCrimson else NeonEmerald
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = NeonEmerald.copy(alpha = 0.15f)
                                                ) {
                                                    Text(
                                                        "Instant 2% Cashback",
                                                        color = NeonEmerald,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 1. Select Network
                                    item {
                                        Text("Select Network Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        NetworkSelectorGrid(
                                            selectedNetwork = selectedNetwork,
                                            onNetworkSelect = { selectedNetwork = it }
                                        )
                                    }

                                    // 2. Phone input
                                    item {
                                        OutlinedTextField(
                                            value = phoneNumber,
                                            onValueChange = { if (it.length <= 11) phoneNumber = it },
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
                                                "Network auto-detected: $selectedNetwork",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NeonEmerald
                                            )
                                        }
                                    }

                                    // 3. Amount Select
                                    item {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { amountText = it },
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
                                                    Text("₦$preset", fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                            }
                                        }

                                        val enteredAmount = amountText.toDoubleOrNull() ?: 0.0
                                        if (enteredAmount >= 50.0) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                "💰 Instant 2% Cashback: +₦${String.format("%,.2f", enteredAmount * 0.02)} will be credited back",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = NeonEmerald,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }

                                    // 4. Submit button
                                    item {
                                        Button(
                                            onClick = {
                                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                                val userBal = wallet?.balance ?: 0.0
                                                val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
                                                if (cleaned.length < 10) {
                                                    Toast.makeText(context, "Please enter a valid Nigerian mobile phone number", Toast.LENGTH_SHORT).show()
                                                } else if (amt < 50.0) {
                                                    Toast.makeText(context, "Minimum airtime recharge is ₦50.00", Toast.LENGTH_SHORT).show()
                                                } else if (amt > 50000.0) {
                                                    Toast.makeText(context, "Maximum airtime recharge is ₦50,000.00", Toast.LENGTH_SHORT).show()
                                                } else if (userBal < amt) {
                                                    Toast.makeText(context, "Insufficient wallet balance (₦${String.format("%,.2f", userBal)}). Please fund wallet first.", Toast.LENGTH_LONG).show()
                                                } else {
                                                    showPinDialog = true
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("pay_airtime_submit")
                                        ) {
                                            Text("Buy Airtime (2% Cashback)", fontWeight = FontWeight.Bold, color = Color.Black)
                                        }
                                    }
                                }

                                "DATA" -> {
                                    // 0. Available wallet balance indicator
                                    item {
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
                                                        "₦${String.format("%,.2f", wallet?.balance ?: 0.0)}",
                                                        style = MaterialTheme.typography.titleLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if ((wallet?.balance ?: 0.0) < 300.0) VividCrimson else NeonCyan
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = NeonCyan.copy(alpha = 0.15f)
                                                ) {
                                                    Text(
                                                        "Instant 2% Cashback",
                                                        color = NeonCyan,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 1. Select Network
                                    item {
                                        Text("Select Network Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        NetworkSelectorGrid(
                                            selectedNetwork = selectedNetwork,
                                            onNetworkSelect = {
                                                selectedNetwork = it
                                                selectedPlan = null
                                            }
                                        )
                                    }

                                    // 2. Phone input
                                    item {
                                        OutlinedTextField(
                                            value = phoneNumber,
                                            onValueChange = { if (it.length <= 11) phoneNumber = it },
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
                                                "Network auto-detected: $selectedNetwork",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NeonCyan
                                            )
                                        }
                                    }

                                    // 3. Plan validity filters
                                    item {
                                        Column {
                                            Text("Choose Bundle Validity", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                            Spacer(modifier = Modifier.height(8.dp))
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

                                    // 4. Data bundle list
                                    if (displayedDataPlans.isEmpty()) {
                                        item {
                                            Text("No plans available for $selectedNetwork ($selectedValidityFilter)", color = Color.White.copy(alpha = 0.5f))
                                        }
                                    } else {
                                        items(displayedDataPlans) { plan ->
                                            val isSelected = selectedPlan?.id == plan.id
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(if (isSelected) NeonCyan.copy(alpha = 0.1f) else GlassySlate)
                                                    .clickable { selectedPlan = plan }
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
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(plan.planName, fontWeight = FontWeight.Bold, color = Color.White)
                                                        Spacer(modifier = Modifier.height(2.dp))
                                                        Text("Validity: ${plan.validity}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.5f))
                                                    }
                                                    Column(horizontalAlignment = Alignment.End) {
                                                        Text("₦${String.format("%,.0f", plan.price)}", fontWeight = FontWeight.Bold, color = NeonCyan)
                                                        Text("+₦${String.format("%,.0f", plan.price * 0.02)} cbk", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 5. Selected Plan Confirmation Summary
                                    if (selectedPlan != null) {
                                        item {
                                            Card(
                                                shape = RoundedCornerShape(16.dp),
                                                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                                                modifier = Modifier.fillMaxWidth().border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                            ) {
                                                Column(modifier = Modifier.padding(16.dp)) {
                                                    Text(
                                                        "Order Summary",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = Color.White.copy(alpha = 0.6f)
                                                    )
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(selectedPlan!!.planName, fontWeight = FontWeight.Bold, color = Color.White)
                                                        Text("₦${String.format("%,.2f", selectedPlan!!.price)}", fontWeight = FontWeight.Bold, color = NeonCyan)
                                                    }
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        "💰 Instant 2% Cashback: +₦${String.format("%,.2f", selectedPlan!!.price * 0.02)} will be credited back",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = NeonEmerald,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 6. Submit
                                    item {
                                        Button(
                                            onClick = {
                                                val plan = selectedPlan
                                                val userBal = wallet?.balance ?: 0.0
                                                val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
                                                if (cleaned.length < 10) {
                                                    Toast.makeText(context, "Please enter a valid Nigerian mobile phone number", Toast.LENGTH_SHORT).show()
                                                } else if (plan == null) {
                                                    Toast.makeText(context, "Please select a data bundle plan", Toast.LENGTH_SHORT).show()
                                                } else if (userBal < plan.price) {
                                                    Toast.makeText(context, "Insufficient wallet balance (₦${String.format("%,.2f", userBal)}). Plan costs ₦${String.format("%,.2f", plan.price)}.", Toast.LENGTH_LONG).show()
                                                } else {
                                                    showPinDialog = true
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan),
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                                .testTag("pay_data_submit")
                                        ) {
                                            Text("Purchase Data Bundle (2% Cashback)", fontWeight = FontWeight.Bold, color = Color.Black)
                                        }
                                    }
                                }

                                "ELECTRICITY" -> {
                                    // 0. Available wallet balance indicator
                                    item {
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
                                                        "₦${String.format("%,.2f", wallet?.balance ?: 0.0)}",
                                                        style = MaterialTheme.typography.titleLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if ((wallet?.balance ?: 0.0) < 500.0) VividCrimson else LuxuryGold
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = LuxuryGold.copy(alpha = 0.15f)
                                                ) {
                                                    Text(
                                                        "Instant 2% Cashback",
                                                        color = LuxuryGold,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 1. Meter Type (Prepaid vs Postpaid)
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
                                                            .clickable { meterType = type }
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

                                    // 2. Select Distribution Company (DISCO)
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
                                                            checkedCustomerName = "" // reset on DISCO change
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

                                    // 3. Meter number with validation lookups
                                    item {
                                        OutlinedTextField(
                                            value = meterNumber,
                                            onValueChange = {
                                                if (it.length <= 13) {
                                                    meterNumber = it
                                                    checkedCustomerName = "" // reset on edit
                                                }
                                            },
                                            label = { Text("Meter Number (8-13 digits)") },
                                            placeholder = { Text("01928374621") },
                                            leadingIcon = { Icon(Icons.Default.Numbers, null, tint = LuxuryGold) },
                                            trailingIcon = {
                                                if (meterNumber.length >= 8 && checkedCustomerName.isEmpty()) {
                                                    TextButton(
                                                        onClick = {
                                                            isCheckingMeter = true
                                                            viewModel.verifyElectricityMeter(selectedElectricProvider, meterNumber) { success, resultText ->
                                                                isCheckingMeter = false
                                                                checkedCustomerName = resultText
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("electricity_validate_button")
                                                    ) {
                                                        if (isCheckingMeter) CircularProgressIndicator(color = LuxuryGold, modifier = Modifier.size(16.dp))
                                                        else Text("Lookup", color = LuxuryGold, fontWeight = FontWeight.Bold)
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
                                        }
                                    }

                                    // 4. Amount Select with presets
                                    item {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { amountText = it },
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
                                        if (enteredAmount >= 500.0) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                "💰 Instant 2% Cashback: +₦${String.format("%,.2f", enteredAmount * 0.02)} will be credited back",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = NeonEmerald,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }

                                    // 5. Purchase
                                    item {
                                        Button(
                                            onClick = {
                                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                                val userBal = wallet?.balance ?: 0.0
                                                val cleaned = meterNumber.trim().filter { it.isDigit() }
                                                if (cleaned.length < 8) {
                                                    Toast.makeText(context, "Meter number must be between 8 and 13 digits", Toast.LENGTH_SHORT).show()
                                                } else if (checkedCustomerName.isEmpty()) {
                                                    Toast.makeText(context, "Please click Lookup to verify meter details first", Toast.LENGTH_SHORT).show()
                                                } else if (amt < 500.0) {
                                                    Toast.makeText(context, "Minimum electricity recharge is ₦500.00", Toast.LENGTH_SHORT).show()
                                                } else if (amt > 100000.0) {
                                                    Toast.makeText(context, "Maximum electricity recharge is ₦100,000.00", Toast.LENGTH_SHORT).show()
                                                } else if (userBal < amt) {
                                                    Toast.makeText(context, "Insufficient wallet balance (₦${String.format("%,.2f", userBal)}). Please fund wallet first.", Toast.LENGTH_LONG).show()
                                                } else {
                                                    showPinDialog = true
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
                                    // 1. Cable TV selects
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
                                                        .background(GlassySlate)
                                                        .clickable { selectedCableProvider = provider }
                                                        .border(1.dp, if (selectedCableProvider == provider) Color(0xFFB388FF) else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                        .padding(vertical = 12.dp)
                                                ) {
                                                    Text(provider, fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                            }
                                        }
                                    }

                                    // 2. Smartcard validation
                                    item {
                                        OutlinedTextField(
                                            value = smartcardNumber,
                                            onValueChange = {
                                                smartcardNumber = it
                                                checkedSmartcardName = ""
                                            },
                                            label = { Text("Smartcard Number") },
                                            placeholder = { Text("1029384756") },
                                            leadingIcon = { Icon(Icons.Default.CardMembership, null, tint = Color(0xFFB388FF)) },
                                            trailingIcon = {
                                                if (smartcardNumber.length >= 8 && checkedSmartcardName.isEmpty()) {
                                                    TextButton(
                                                        onClick = {
                                                            isCheckingSmartcard = true
                                                            viewModel.verifyCableSmartcard(selectedCableProvider, smartcardNumber) { success, resultText ->
                                                                isCheckingSmartcard = false
                                                                checkedSmartcardName = resultText
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("cable_validate_button")
                                                    ) {
                                                        if (isCheckingSmartcard) CircularProgressIndicator(color = Color(0xFFB388FF), modifier = Modifier.size(16.dp))
                                                        else Text("Lookup", color = Color(0xFFB388FF))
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
                                        }
                                    }

                                    // 3. Plan choices
                                    item {
                                        Text("Choose Plan Package", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                    }

                                    if (filteredCablePlans.isEmpty()) {
                                        item {
                                            Text("No plans configured", color = Color.White.copy(alpha = 0.5f))
                                        }
                                    } else {
                                        items(filteredCablePlans) { plan ->
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(GlassySlate)
                                                    .clickable { selectedPlan = plan }
                                                    .border(1.dp, if (selectedPlan == plan) Color(0xFFB388FF) else Color(0xFF232D4B), RoundedCornerShape(16.dp))
                                                    .padding(16.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column {
                                                        Text(plan.planName, fontWeight = FontWeight.Bold, color = Color.White)
                                                        Text("Duration: ${plan.validity}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.5f))
                                                    }
                                                    Text("₦${String.format("%,.0f", plan.price)}", fontWeight = FontWeight.Bold, color = Color(0xFFB388FF))
                                                }
                                            }
                                        }
                                    }

                                    // 4. Submit
                                    item {
                                        Button(
                                            onClick = {
                                                if (smartcardNumber.isNotEmpty() && checkedSmartcardName.isNotEmpty() && selectedPlan != null) {
                                                    showPinDialog = true
                                                } else {
                                                    Toast.makeText(context, "Verify smartcard details & select package", Toast.LENGTH_SHORT).show()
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

    // Modal Security transaction PIN check
    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            confirmButton = {},
            dismissButton = {},
            containerColor = DarkSurface,
            modifier = Modifier.clip(RoundedCornerShape(24.dp)),
            title = {
                Text(
                    "Enter Security PIN",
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
                        "Input your 4-digit security transaction PIN code to authorize this action.",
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
                        modifier = Modifier.width(160.dp).testTag("transaction_pin_input")
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (transactionPin.length == 4) {
                                showPinDialog = false
                                // Fire VM actions depending on biller type
                                when (billerType) {
                                    "AIRTIME" -> {
                                        val amt = amountText.toDoubleOrNull() ?: 0.0
                                        viewModel.purchaseAirtime(amt, phoneNumber, selectedNetwork)
                                    }
                                    "DATA" -> {
                                        selectedPlan?.let { viewModel.purchaseData(it, phoneNumber) }
                                    }
                                    "ELECTRICITY" -> {
                                        val amt = amountText.toDoubleOrNull() ?: 0.0
                                        viewModel.payElectricity(selectedElectricProvider, meterNumber, amt)
                                    }
                                    "CABLE" -> {
                                        selectedPlan?.let { viewModel.purchaseCable(it, smartcardNumber) }
                                    }
                                }
                                transactionPin = "" // reset
                            }
                        },
                        enabled = transactionPin.length == 4,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("confirm_pin_submit")
                    ) {
                        Text("Confirm Payment", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        )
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
        // Glowing Green Success Orb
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
            color = Color.White.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Receipt Card layout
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
                    ReceiptLineItem("Amount Sent", "₦${String.format("%,.2f", receipt.amount)}")
                    ReceiptLineItem("Fee", "₦0.00")
                    ReceiptLineItem("Status", "SUCCESSFUL")
                } else {
                    ReceiptLineItem("Biller Reference", receipt.reference)
                    ReceiptLineItem("Biller Type", receipt.type)
                    ReceiptLineItem("Total Paid", "₦${String.format("%,.2f", receipt.amount)}")
                    ReceiptLineItem("Cashback Status", "Awarded (2% credited)")
                    ReceiptLineItem("Gateway", "Flutterwave VTU")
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
                        color = Color.White.copy(alpha = 0.4f),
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
                            modifier = Modifier.height(40.dp).testTag("copy_token_button")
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
                    val shareBody = com.example.util.P2pIdentifierUtils.formatReceiptShareText(
                        title = receipt.title,
                        description = receipt.description,
                        amount = receipt.amount,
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
                    } catch (e: Exception) {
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
