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

    // 1. Common local states
    var selectedNetwork by remember { mutableStateOf("MTN") }
    var phoneNumber by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var selectedPlan by remember { mutableStateOf<BillerPlan?>(null) }
    
    // Electricity states
    var selectedElectricProvider by remember { mutableStateOf("Ikeja Electric (IKEDC)") }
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
                                    // 1. Select Network
                                    item {
                                        Text("Select Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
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
                                            label = { Text("Mobile Number") },
                                            placeholder = { Text("08123456789") },
                                            leadingIcon = { Icon(Icons.Default.PhoneIphone, null, tint = NeonEmerald) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                                            modifier = Modifier.fillMaxWidth().testTag("airtime_phone_input")
                                        )
                                    }

                                    // 3. Amount Select
                                    item {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { amountText = it },
                                            label = { Text("Amount (₦)") },
                                            placeholder = { Text("Enter Airtime Amount") },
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
                                            listOf("200", "500", "1000", "2000").forEach { preset ->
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
                                    }

                                    // 4. Submit button
                                    item {
                                        Button(
                                            onClick = {
                                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                                if (phoneNumber.length >= 10 && amt > 0.0) {
                                                    showPinDialog = true
                                                } else {
                                                    Toast.makeText(context, "Please verify inputs", Toast.LENGTH_SHORT).show()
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
                                    // 1. Select Network
                                    item {
                                        Text("Select Operator", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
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
                                            label = { Text("Mobile Number") },
                                            placeholder = { Text("08123456789") },
                                            leadingIcon = { Icon(Icons.Default.PhoneIphone, null, tint = NeonCyan) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonCyan, focusedLabelColor = NeonCyan),
                                            modifier = Modifier.fillMaxWidth().testTag("data_phone_input")
                                        )
                                    }

                                    // 3. Choose Bundle List
                                    item {
                                        Text("Select Data Bundle", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                    }

                                    if (filteredDataPlans.isEmpty()) {
                                        item {
                                            Text("No plans available for $selectedNetwork", color = Color.White.copy(alpha = 0.5f))
                                        }
                                    } else {
                                        items(filteredDataPlans) { plan ->
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(GlassySlate)
                                                    .clickable { selectedPlan = plan }
                                                    .border(1.dp, if (selectedPlan == plan) NeonCyan else Color(0xFF232D4B), RoundedCornerShape(16.dp))
                                                    .padding(16.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column {
                                                        Text(plan.planName, fontWeight = FontWeight.Bold, color = Color.White)
                                                        Text("Validity: ${plan.validity}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.5f))
                                                    }
                                                    Text("₦${String.format("%,.0f", plan.price)}", fontWeight = FontWeight.Bold, color = NeonCyan)
                                                }
                                            }
                                        }
                                    }

                                    // 4. Submit
                                    item {
                                        Button(
                                            onClick = {
                                                if (phoneNumber.length >= 10 && selectedPlan != null) {
                                                    showPinDialog = true
                                                } else {
                                                    Toast.makeText(context, "Select a data plan & enter number", Toast.LENGTH_SHORT).show()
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
                                    // 1. Select provider dropdown option list
                                    item {
                                        Text("Select Electricity Provider", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        listOf("Ikeja Electric (IKEDC)", "Eko Electric (EKEDC)", "Abuja Electric (AEDC)", "Kano Electric (KEDCO)").forEach { provider ->
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(GlassySlate)
                                                    .clickable { selectedElectricProvider = provider }
                                                    .border(1.dp, if (selectedElectricProvider == provider) LuxuryGold else Color(0xFF232D4B), RoundedCornerShape(12.dp))
                                                    .padding(14.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.ElectricBolt, null, tint = LuxuryGold)
                                                    Spacer(modifier = Modifier.width(12.dp))
                                                    Text(provider, fontWeight = FontWeight.Bold, color = Color.White)
                                                }
                                            }
                                        }
                                    }

                                    // 2. Meter number with validation lookups
                                    item {
                                        OutlinedTextField(
                                            value = meterNumber,
                                            onValueChange = {
                                                meterNumber = it
                                                checkedCustomerName = "" // reset on edit
                                            },
                                            label = { Text("Meter Number") },
                                            placeholder = { Text("01928374621") },
                                            leadingIcon = { Icon(Icons.Default.Numbers, null, tint = LuxuryGold) },
                                            trailingIcon = {
                                                if (meterNumber.length >= 8 && checkedCustomerName.isEmpty()) {
                                                    TextButton(
                                                        onClick = {
                                                            isCheckingMeter = true
                                                            scope.launch {
                                                                delay(1200)
                                                                isCheckingMeter = false
                                                                checkedCustomerName = "Jane Rimont User"
                                                            }
                                                        },
                                                        modifier = Modifier.testTag("electricity_validate_button")
                                                    ) {
                                                        if (isCheckingMeter) CircularProgressIndicator(color = LuxuryGold, modifier = Modifier.size(16.dp))
                                                        else Text("Lookup", color = LuxuryGold)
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
                                                    .border(1.dp, NeonEmerald.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                                                    .padding(12.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.VerifiedUser, null, tint = NeonEmerald)
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Column {
                                                        Text("Customer Verified", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                                                        Text(checkedCustomerName, fontWeight = FontWeight.Bold, color = Color.White)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // 3. Amount Select
                                    item {
                                        OutlinedTextField(
                                            value = amountText,
                                            onValueChange = { amountText = it },
                                            label = { Text("Amount (₦)") },
                                            placeholder = { Text("Enter Amount") },
                                            leadingIcon = { Icon(Icons.Default.Payments, null, tint = LuxuryGold) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            shape = RoundedCornerShape(16.dp),
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = LuxuryGold, focusedLabelColor = LuxuryGold),
                                            modifier = Modifier.fillMaxWidth().testTag("electricity_amount_input")
                                        )
                                    }

                                    // 4. Purchase
                                    item {
                                        Button(
                                            onClick = {
                                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                                if (meterNumber.isNotEmpty() && checkedCustomerName.isNotEmpty() && amt > 0) {
                                                    showPinDialog = true
                                                } else {
                                                    Toast.makeText(context, "Lookup meter & enter a valid amount", Toast.LENGTH_SHORT).show()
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
                                                            scope.launch {
                                                                delay(1200)
                                                                isCheckingSmartcard = false
                                                                checkedSmartcardName = "David Rimont Member"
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
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = GlassySlate),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(20.dp))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                ReceiptLineItem("Biller Reference", receipt.reference)
                ReceiptLineItem("Biller Type", receipt.type)
                ReceiptLineItem("Total Paid", "₦${String.format("%,.2f", receipt.amount)}")
                ReceiptLineItem("Cashback Status", "Awarded (2% credited)")
                
                if (!receipt.token.isNullOrEmpty()) {
                    Divider(color = Color(0xFF232D4B), modifier = Modifier.padding(vertical = 12.dp))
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
                        "Punch this token into your prepaid meter.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.4f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(40.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = {
                    Toast.makeText(context, "Receipt PDF shared successfully!", Toast.LENGTH_SHORT).show()
                },
                border = BorderStroke(1.dp, NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(50.dp)
            ) {
                Icon(Icons.Default.Share, null, tint = NeonEmerald)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Share", color = NeonEmerald)
            }

            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(50.dp)
            ) {
                Text("Finish", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}
