package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.Wallet
import com.example.ui.RimontViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun HomeScreen(
    viewModel: RimontViewModel,
    onNavigateToBill: (String) -> Unit, // "AIRTIME", "DATA", "ELECTRICITY", "CABLE"
    onNavigateToTransfer: () -> Unit,
    onNavigateToProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val wallet by viewModel.wallet.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()
    val transactions by viewModel.transactions.collectAsState()
    val showBalance by viewModel.showBalance.collectAsState()

    var showFundWalletDialog by remember { mutableStateOf(false) }
    var showReceiveMoneyDialog by remember { mutableStateOf(false) }
    var selectedTransactionForReceipt by remember { mutableStateOf<TransactionItem?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // High-fidelity background radial glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(450.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(NeonEmerald.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(0f, 0f),
                            radius = size.width * 1.5f
                        ),
                        radius = size.width * 1.5f,
                        center = Offset(0f, 0f)
                    )
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Premium Header Bar
            HomeHeaderBar(
                userName = userProfile?.fullName ?: "Guest",
                referralEarnings = userProfile?.referralEarnings ?: 0.0,
                onProfileClick = onNavigateToProfile
            )

            // Dynamic Scrollable Body
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                // 1. Balance Display Card
                item {
                    BalanceCard(
                        balance = wallet?.balance ?: 0.0,
                        accountNumber = wallet?.accountNumber ?: "1029483012",
                        bankName = wallet?.bankName ?: "Moniepoint MFB",
                        showBalance = showBalance,
                        onToggleBalance = { viewModel.toggleShowBalance() },
                        onFundClick = { showFundWalletDialog = true },
                        onReceiveClick = { showReceiveMoneyDialog = true }
                    )
                }

                // 2. Quick Actions Section
                item {
                    Text(
                        text = "Quick Services",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(start = 24.dp, top = 24.dp, bottom = 12.dp)
                    )
                    QuickActionsGrid(
                        onActionClick = { action ->
                            when (action) {
                                "AIRTIME", "DATA", "ELECTRICITY", "CABLE" -> onNavigateToBilled(action, onNavigateToBill)
                                "TRANSFER" -> onNavigateToTransfer()
                                "RECEIVE" -> showReceiveMoneyDialog = true
                                "FUND" -> showFundWalletDialog = true
                            }
                        }
                    )
                }

                // 3. Promotions & Cashbacks Slider (Banner)
                item {
                    PromoBannerSection(userProfile?.referralCode ?: "RIMONT9872")
                }

                // 4. Recent Transactions Title
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent Activity",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (transactions.isNotEmpty()) {
                            Text(
                                text = "See All",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = NeonEmerald,
                                modifier = Modifier.clickable {
                                    Toast.makeText(context, "Tap transaction to view instant invoice receipt", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                // 5. Transactions History list
                if (transactions.isEmpty()) {
                    item {
                        EmptyActivityState()
                    }
                } else {
                    items(transactions.take(8)) { transaction ->
                        TransactionRow(
                            transaction = transaction,
                            onItemClick = { selectedTransactionForReceipt = transaction }
                        )
                    }
                }
            }
        }
    }

    // Modal Overlays
    if (showFundWalletDialog) {
        FundWalletDialog(
            viewModel = viewModel,
            wallet = wallet,
            onDismiss = { showFundWalletDialog = false }
        )
    }

    if (showReceiveMoneyDialog) {
        ReceiveMoneyDialog(
            userProfile = userProfile,
            wallet = wallet,
            onDismiss = { showReceiveMoneyDialog = false }
        )
    }

    if (selectedTransactionForReceipt != null) {
        ReceiptDetailsDialog(
            transaction = selectedTransactionForReceipt!!,
            onDismiss = { selectedTransactionForReceipt = null }
        )
    }
}

private fun onNavigateToBilled(action: String, block: (String) -> Unit) {
    block(action)
}

@Composable
fun HomeHeaderBar(
    userName: String,
    referralEarnings: Double,
    onProfileClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(NeonEmerald.copy(alpha = 0.15f))
                    .clickable { onProfileClick() }
            ) {
                Text(
                    text = userName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = NeonEmerald
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Welcome back,",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                )
                Text(
                    text = userName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Cashback bubble
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(LuxuryGold.copy(alpha = 0.15f))
                .border(1.dp, LuxuryGold.copy(alpha = 0.3f), RoundedCornerShape(24.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Stars,
                    contentDescription = null,
                    tint = LuxuryGold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "₦${String.format("%,.0f", referralEarnings)} Cash",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = LuxuryGold
                )
            }
        }
    }
}

@Composable
fun BalanceCard(
    balance: Double,
    accountNumber: String,
    bankName: String,
    showBalance: Boolean,
    onToggleBalance: () -> Unit,
    onFundClick: () -> Unit,
    onReceiveClick: () -> Unit
) {
    val context = LocalContext.current
    
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = GlassySlate),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
        ) {
            // Row 1: Label and Visibility Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Available Balance",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
                IconButton(onClick = onToggleBalance) {
                    Icon(
                        imageVector = if (showBalance) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = "Toggle Balance visibility",
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                    )
                }
            }

            // Row 2: Dynamic Animated Balance
            AnimatedContent(
                targetState = showBalance,
                transitionSpec = { fadeIn() togetherWith fadeOut() }
            ) { active ->
                if (active) {
                    Text(
                        text = "₦${String.format("%,.2f", balance)}",
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "₦ ••••••••",
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Row 3: Account Number display with copy actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0D1424))
                    .clickable {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = ClipData.newPlainText("RimontPay Account", accountNumber)
                        clipboard.setPrimaryClip(clip)
                        Toast.makeText(context, "Account number copied to clipboard!", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Virtual Account ($bankName)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                    )
                    Text(
                        text = accountNumber,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = NeonCyan
                    )
                }
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy account number",
                    tint = NeonCyan,
                    modifier = Modifier.size(16.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Row 4: Call to Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onFundClick,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("fund_wallet_card_button")
                ) {
                    Icon(Icons.Default.Add, null, tint = Color.Black)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Fund Wallet", fontWeight = FontWeight.Bold, color = Color.Black)
                }

                Button(
                    onClick = onReceiveClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B253D)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("receive_money_card_button")
                ) {
                    Icon(Icons.Default.QrCode, null, tint = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Receive", fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

@Composable
fun QuickActionsGrid(
    onActionClick: (String) -> Unit
) {
    val items = listOf(
        QuickActionItem("Airtime", Icons.Default.PhoneAndroid, "AIRTIME", NeonEmerald),
        QuickActionItem("Data Bundle", Icons.Default.Wifi, "DATA", NeonCyan),
        QuickActionItem("Electricity", Icons.Default.ElectricBolt, "ELECTRICITY", LuxuryGold),
        QuickActionItem("Cable TV", Icons.Default.Tv, "CABLE", Color(0xFFB388FF)),
        QuickActionItem("Send Money", Icons.Default.Send, "TRANSFER", NeonEmerald),
        QuickActionItem("Request", Icons.Default.CallReceived, "RECEIVE", NeonCyan)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items.forEach { item ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable { onActionClick(item.tag) }
                    .padding(vertical = 4.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(item.color.copy(alpha = 0.12f))
                        .border(1.dp, item.color.copy(alpha = 0.2f), RoundedCornerShape(18.dp))
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = item.color,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

data class QuickActionItem(
    val label: String,
    val icon: ImageVector,
    val tag: String,
    val color: Color
)

@Composable
fun PromoBannerSection(referralCode: String) {
    val context = LocalContext.current
    
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1A2F)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp)
            .border(1.dp, LuxuryGold.copy(alpha = 0.2f), RoundedCornerShape(18.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(LuxuryGold)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "CASHBACK HERO",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Black,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Refer Friends & Get ₦1,500",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "They get a starting ₦1,000 wallet credit! Code: $referralCode",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }
            IconButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Referral", referralCode)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(context, "Referral Code copied!", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(LuxuryGold.copy(alpha = 0.15f))
            ) {
                Icon(Icons.Default.Share, "Share refer code", tint = LuxuryGold)
            }
        }
    }
}

@Composable
fun TransactionRow(
    transaction: TransactionItem,
    onItemClick: () -> Unit
) {
    val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
    val formattedDate = sdf.format(Date(transaction.timestamp))
    val isCredit = transaction.type == "FUND_WALLET" || transaction.title.contains("Cashback")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onItemClick() }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            // Icon backdrop base on type
            val (icon, tint) = when (transaction.type) {
                "AIRTIME" -> Pair(Icons.Default.PhoneAndroid, NeonEmerald)
                "DATA" -> Pair(Icons.Default.Wifi, NeonCyan)
                "ELECTRICITY" -> Pair(Icons.Default.ElectricBolt, LuxuryGold)
                "CABLE" -> Pair(Icons.Default.Tv, Color(0xFFB388FF))
                "FUND_WALLET" -> Pair(Icons.Default.AddCard, NeonEmerald)
                else -> Pair(Icons.Default.SwapHoriz, NeonCyan)
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tint.copy(alpha = 0.1f))
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column {
                Text(
                    text = transaction.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                )
            }
        }

        // Amount Display
        Text(
            text = "${if (isCredit) "+" else "-"}₦${String.format("%,.2f", transaction.amount)}",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            color = if (isCredit) NeonEmerald else Color.White
        )
    }
}

@Composable
fun EmptyActivityState() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(48.dp)
    ) {
        Icon(
            imageVector = Icons.Default.HistoryToggleOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f),
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No Transactions Yet",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
        )
        Text(
            text = "Your completed actions will instantly reflect in history.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
        )
    }
}

// Dialog: Fund Wallet (Card/Virtual bank simulation)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FundWalletDialog(
    viewModel: RimontViewModel,
    wallet: Wallet?,
    onDismiss: () -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    var cardNumber by remember { mutableStateOf("") }
    var expDate by remember { mutableStateOf("") }
    var cvv by remember { mutableStateOf("") }
    var showOtpChallenge by remember { mutableStateOf(false) }
    var challengeOtp by remember { mutableStateOf("") }
    var isFundingInProgress by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {},
        containerColor = DarkSurface,
        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
        title = {
            Text(
                "Fund Wallet",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!showOtpChallenge) {
                    Text(
                        "Fund with dynamic debit card payments:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("Enter Amount (₦)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("fund_amount_input")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = cardNumber,
                        onValueChange = { if (it.length <= 16) cardNumber = it },
                        label = { Text("Card Number") },
                        placeholder = { Text("5399 2819 0293 1029") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("fund_card_number_input")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = expDate,
                            onValueChange = { if (it.length <= 5) expDate = it },
                            label = { Text("Expiry (MM/YY)") },
                            placeholder = { Text("12/28") },
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("fund_exp_input")
                        )

                        OutlinedTextField(
                            value = cvv,
                            onValueChange = { if (it.length <= 3) cvv = it },
                            label = { Text("CVV") },
                            placeholder = { Text("123") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("fund_cvv_input")
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            val amt = amountText.toDoubleOrNull() ?: 0.0
                            if (amt > 0 && cardNumber.length >= 15 && cvv.length == 3) {
                                showOtpChallenge = true
                            }
                        },
                        enabled = amountText.isNotEmpty() && cardNumber.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("fund_card_pay_button")
                    ) {
                        Text("Proceed with Payment", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                } else {
                    // Paystack style secure bank OTP check
                    Text(
                        "Paystack Secure OTP Verification",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = NeonEmerald
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Enter the secure OTP code sent to your bank phone number (Simulated: enter '9999' for success)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = challengeOtp,
                        onValueChange = { challengeOtp = it },
                        label = { Text("Enter OTP Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("fund_otp_input")
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (challengeOtp == "9999") {
                                isFundingInProgress = true
                                val amt = amountText.toDoubleOrNull() ?: 0.0
                                viewModel.fundWallet(amt)
                                onDismiss()
                            }
                        },
                        enabled = challengeOtp == "9999" && !isFundingInProgress,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("fund_otp_verify_button")
                    ) {
                        if (isFundingInProgress) {
                            CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(24.dp))
                        } else {
                            Text("Confirm & Authorize Credit", fontWeight = FontWeight.Bold, color = Color.Black)
                        }
                    }
                }
            }
        }
    )
}

// Dialog: Receive Money QR / Virtual account information
@Composable
fun ReceiveMoneyDialog(
    userProfile: UserProfile?,
    wallet: Wallet?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald)
            ) {
                Text("Done", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = DarkSurface,
        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
        title = {
            Text(
                "My QR Account Details",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Vector Custom QR symbol representation
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(160.dp)
                        .background(Color.White, shape = RoundedCornerShape(24.dp))
                        .padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = "Wallet QR Code",
                        tint = Color.Black,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = userProfile?.fullName ?: "Guest Wallet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Scan this QR code from another RimontPay wallet to transfer instantly with zero commission.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )

                Spacer(modifier = Modifier.height(16.dp))

                Divider(color = Color(0xFF232D4B))

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Virtual Account Transfer Option:",
                    style = MaterialTheme.typography.labelMedium,
                    color = NeonCyan
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0D1424))
                        .clickable {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("RimontPay Account", wallet?.accountNumber ?: "")
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Account copied!", Toast.LENGTH_SHORT).show()
                        }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = wallet?.bankName ?: "Moniepoint MFB",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                        Text(
                            text = wallet?.accountNumber ?: "",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    Icon(Icons.Default.ContentCopy, null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                }
            }
        }
    )
}

// Dialog: Receipt invoice details
@Composable
fun ReceiptDetailsDialog(
    transaction: TransactionItem,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sdf = SimpleDateFormat("EEEE, d MMMM yyyy - HH:mm", Locale.getDefault())
    val formattedDate = sdf.format(Date(transaction.timestamp))
    val isCredit = transaction.type == "FUND_WALLET" || transaction.title.contains("Cashback")

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        Toast.makeText(context, "Receipt PDF generated & exported successfully!", Toast.LENGTH_SHORT).show()
                    },
                    border = BorderStroke(1.dp, NeonEmerald)
                ) {
                    Text("Export PDF", color = NeonEmerald)
                }
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald)
                ) {
                    Text("Done", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        },
        containerColor = DarkSurface,
        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
        title = {
            Text(
                "Transaction Receipt",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Glow Success Circle
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                if (transaction.status == "SUCCESS") NeonEmerald.copy(alpha = 0.15f)
                                else VividCrimson.copy(alpha = 0.15f)
                            )
                    ) {
                        Icon(
                            imageVector = if (transaction.status == "SUCCESS") Icons.Default.CheckCircle else Icons.Default.Cancel,
                            contentDescription = null,
                            tint = if (transaction.status == "SUCCESS") NeonEmerald else VividCrimson,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "₦${String.format("%,.2f", transaction.amount)}",
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = transaction.status,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (transaction.status == "SUCCESS") NeonEmerald else VividCrimson
                    )
                }

                Divider(color = Color(0xFF232D4B))

                Spacer(modifier = Modifier.height(16.dp))

                ReceiptLineItem("Transaction Type", transaction.type)
                ReceiptLineItem("Biller Name", transaction.title)
                ReceiptLineItem("Narration", transaction.description)
                ReceiptLineItem("Reference No.", transaction.reference)
                ReceiptLineItem("Date/Time", formattedDate)

                if (!transaction.token.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0D1424))
                            .clickable {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Electricity Token", transaction.token)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Prepaid Token Copied!", Toast.LENGTH_SHORT).show()
                            }
                            .padding(12.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "YOUR PREPAID METER TOKEN",
                                style = MaterialTheme.typography.labelSmall,
                                color = LuxuryGold,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                transaction.token,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                "Tap this box to copy prepaid code",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
fun ReceiptLineItem(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            modifier = Modifier.width(120.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
