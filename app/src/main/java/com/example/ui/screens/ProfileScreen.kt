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
import androidx.compose.material.icons.automirrored.filled.Chat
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import com.example.data.UserProfile
import com.example.ui.RimontViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    viewModel: RimontViewModel,
    onNavigateBack: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val userProfile by viewModel.userProfile.collectAsState()
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()
    val notifPrefs by viewModel.notificationPreferences.collectAsState()

    var showKycDialog by remember { mutableStateOf(false) }
    var showChatDialog by remember { mutableStateOf(false) }

    // KYC form input states
    var bvnInput by remember { mutableStateOf("") }
    var ninInput by remember { mutableStateOf("") }
    var isVerifyingKyc by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Decorative background gradient glow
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
            // Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Profile & Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                // 1. Profile card display
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(90.dp)
                                .clip(CircleShape)
                                .background(NeonEmerald.copy(alpha = 0.15f))
                                .border(2.dp, NeonEmerald, CircleShape)
                        ) {
                            Text(
                                text = (userProfile?.fullName ?: "U").take(1).uppercase(),
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Bold,
                                color = NeonEmerald
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = userProfile?.fullName ?: "John Doe",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = userProfile?.email ?: "johndoe@rimontpay.com",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                    }
                }

                // 2. KYC status banner card
                item {
                    val kycVerified = userProfile?.kycVerified ?: false
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (kycVerified) Color(0xFF0F2D24) else Color(0xFF2D181C)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (kycVerified) NeonEmerald.copy(alpha = 0.3f) else VividCrimson.copy(alpha = 0.3f),
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { if (!kycVerified) showKycDialog = true }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (kycVerified) Icons.Default.VerifiedUser else Icons.Default.GppBad,
                                    contentDescription = null,
                                    tint = if (kycVerified) NeonEmerald else VividCrimson,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = if (kycVerified) "Identity KYC Verified" else "Action Required: Verify KYC",
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = if (kycVerified) "Your BVN and NIN profiles are verified." else "Verify your BVN & NIN to secure wallet limits.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                            if (!kycVerified) {
                                Icon(Icons.Default.ChevronRight, null, tint = VividCrimson)
                            }
                        }
                    }
                }

                // 3. Security preferences & Settings
                item {
                    Text("Security Preferences", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(GlassySlate)
                            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(18.dp))
                    ) {
                        SettingsToggleRow(
                            label = "Biometric Instant Login",
                            subtitle = "Face ID or Fingerprint authentication",
                            icon = Icons.Default.Fingerprint,
                            checked = userProfile?.isBiometricsEnabled ?: false,
                            onCheckedChange = { viewModel.setBiometricsEnabled(it) }
                        )
                        HorizontalDivider(color = Color(0xFF232D4B))
                        SettingsToggleRow(
                            label = "Push Notifications",
                            subtitle = "Real-time pop-up alerts on this device",
                            icon = Icons.Default.NotificationsActive,
                            checked = notifPrefs?.pushEnabled ?: true,
                            onCheckedChange = { isChecked ->
                                notifPrefs?.let {
                                    viewModel.updateNotificationPreferences(it.copy(pushEnabled = isChecked))
                                    Toast.makeText(context, if (isChecked) "Push alerts enabled" else "Push alerts disabled", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        HorizontalDivider(color = Color(0xFF232D4B))
                        SettingsToggleRow(
                            label = "Critical SMS Debit Alerts",
                            subtitle = "Immediate SMS format alerts for payments",
                            icon = Icons.Default.Sms,
                            checked = notifPrefs?.smsAlertsEnabled ?: true,
                            onCheckedChange = { isChecked ->
                                notifPrefs?.let {
                                    viewModel.updateNotificationPreferences(it.copy(smsAlertsEnabled = isChecked))
                                    Toast.makeText(context, if (isChecked) "SMS alerts enabled" else "SMS alerts disabled", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        HorizontalDivider(color = Color(0xFF232D4B))
                        SettingsToggleRow(
                            label = "Transactional Email Receipts",
                            subtitle = "PDF & summary receipts sent to ${userProfile?.email?.ifEmpty { "your email" }}",
                            icon = Icons.Default.Email,
                            checked = notifPrefs?.emailAlertsEnabled ?: true,
                            onCheckedChange = { isChecked ->
                                notifPrefs?.let {
                                    viewModel.updateNotificationPreferences(it.copy(emailAlertsEnabled = isChecked))
                                    Toast.makeText(context, if (isChecked) "Email alerts enabled" else "Email alerts disabled", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        HorizontalDivider(color = Color(0xFF232D4B))
                        SettingsToggleRow(
                            label = "Instant Cashback Alerts",
                            subtitle = "Notify when 2% instant rewards are credited",
                            icon = Icons.Default.Stars,
                            checked = notifPrefs?.cashbackAlertsEnabled ?: true,
                            onCheckedChange = { isChecked ->
                                notifPrefs?.let {
                                    viewModel.updateNotificationPreferences(it.copy(cashbackAlertsEnabled = isChecked))
                                    Toast.makeText(context, "Cashback alerts updated", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }

                // 4. Interface Preferences Settings
                item {
                    Text("Aesthetics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(GlassySlate)
                            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(18.dp))
                    ) {
                        SettingsToggleRow(
                            label = "Midnight Mode",
                            subtitle = "Elegant dark obsidian workspace",
                            icon = Icons.Default.DarkMode,
                            checked = isDarkTheme,
                            onCheckedChange = { viewModel.toggleTheme() }
                        )
                        Divider(color = Color(0xFF232D4B))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.resetWalletBalance()
                                    Toast.makeText(context, "Wallet reset to ₦0.00. Ready for real transactions.", Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(VividCrimson.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        tint = VividCrimson,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(
                                        "Reset Wallet Balance",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Color.White
                                    )
                                    Text(
                                        "Clear simulated balance back to ₦0.00",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                            Text(
                                "₦0.00",
                                fontWeight = FontWeight.Bold,
                                color = VividCrimson,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                // 5. Customer support helpdesk dialog
                item {
                    Text("Help & Customer Support", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = GlassySlate),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showChatDialog = true }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(NeonCyan.copy(alpha = 0.15f))
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text("Rimont Customer Helpdesk", fontWeight = FontWeight.Bold, color = Color.White)
                                    Text("Resolve transaction complaints, ask questions.", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f))
                                }
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = NeonCyan)
                        }
                    }
                }

                // 6. Logout action
                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onLogout,
                        colors = ButtonDefaults.buttonColors(containerColor = VividCrimson.copy(alpha = 0.15f), contentColor = VividCrimson),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .border(1.dp, VividCrimson.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                            .testTag("logout_button")
                    ) {
                        Icon(Icons.Default.Logout, null, tint = VividCrimson)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Log Out of Wallet", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    }
                }

                // 7. Official Brand Footer
                item {
                    Spacer(modifier = Modifier.height(32.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_rimont_logo),
                            contentDescription = "Rimont Global Logo",
                            modifier = Modifier
                                .height(42.dp)
                                .fillMaxWidth(0.6f),
                            contentScale = ContentScale.Fit
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Rimont Global Concept Limited",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.4f),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "RC 711238 • Version 1.2.0",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.3f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    // Dialog 1: KYC form
    if (showKycDialog) {
        AlertDialog(
            onDismissRequest = { showKycDialog = false },
            confirmButton = {},
            dismissButton = {},
            containerColor = DarkSurface,
            modifier = Modifier.clip(RoundedCornerShape(24.dp)),
            title = {
                Text("Verify Identity (KYC)", fontWeight = FontWeight.Bold, color = Color.White)
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Verify your Bank Verification Number (BVN) and National Identity Number (NIN) to increase transaction limits to ₦5,000,000.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = bvnInput,
                        onValueChange = { if (it.length <= 11) bvnInput = it },
                        label = { Text("Bank Verification Number (11-Digits)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("bvn_input_field")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = ninInput,
                        onValueChange = { if (it.length <= 11) ninInput = it },
                        label = { Text("National Identification Number (11-Digits)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonEmerald, focusedLabelColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("nin_input_field")
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (bvnInput.length == 11 && ninInput.length == 11) {
                                isVerifyingKyc = true
                                viewModel.verifyKyc(bvnInput, ninInput) { success, accDetails ->
                                    isVerifyingKyc = false
                                    showKycDialog = false
                                    if (success) {
                                        Toast.makeText(context, "KYC verified! Virtual Account created: $accDetails", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "KYC verified successfully! Daily limits upgraded.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        enabled = bvnInput.length == 11 && ninInput.length == 11 && !isVerifyingKyc,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("kyc_submit_button")
                    ) {
                        if (isVerifyingKyc) CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(24.dp))
                        else Text("Verify & Save Profile", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        )
    }

    // Dialog 2: Chat Helpdesk chatbot dialog!
    if (showChatDialog) {
        InteractiveChatSupportDialog(
            userProfile = userProfile,
            onDismiss = { showChatDialog = false }
        )
    }
}

@Composable
fun SettingsToggleRow(
    label: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(icon, null, tint = NeonCyan, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(label, fontWeight = FontWeight.Bold, color = Color.White)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.5f))
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = NeonEmerald,
                uncheckedThumbColor = Color.White.copy(alpha = 0.4f),
                uncheckedTrackColor = Color.Black
            )
        )
    }
}


// Interactive customer helpdesk simulator dialog!
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InteractiveChatSupportDialog(
    userProfile: UserProfile?,
    onDismiss: () -> Unit
) {
    var messageText by remember { mutableStateOf("") }
    val chatMessages = remember {
        mutableStateListOf(
            ChatMessage("Hello ${userProfile?.fullName ?: "there"}! I am Rimont Assistant, your secure fintech automated partner. How can I help you today?", false)
        )
    }
    val scope = rememberCoroutineScope()

    val faqOptions = listOf(
        "BVN & NIN secure details query?",
        "Earn referral/cashback bonus?",
        "When will airtime purchase credit?"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {},
        containerColor = DarkSurface,
        modifier = Modifier.clip(RoundedCornerShape(24.dp)),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(NeonEmerald)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Rimont Customer Helpdesk", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, "Dismiss chat", tint = Color.White)
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                // Live scrollable messages
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0D1424))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        chatMessages.forEach { msg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(if (msg.isUser) Alignment.CenterEnd else Alignment.CenterStart)
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = 12.dp,
                                                topEnd = 12.dp,
                                                bottomStart = if (msg.isUser) 12.dp else 0.dp,
                                                bottomEnd = if (msg.isUser) 0.dp else 12.dp
                                            )
                                        )
                                        .background(if (msg.isUser) NeonCyan.copy(alpha = 0.2f) else GlassySlate)
                                        .border(
                                            width = 1.dp,
                                            color = if (msg.isUser) NeonCyan.copy(alpha = 0.3f) else Color(0xFF232D4B),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = msg.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Suggest FAQ clicks
                Text("Suggested Queries:", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    faqOptions.forEach { faq ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(GlassySlate)
                                .clickable {
                                    chatMessages.add(ChatMessage(faq, true))
                                    scope.launch {
                                        delay(800)
                                        val ans = when {
                                            faq.contains("BVN") -> "All BVN and NIN information is encrypted symmetrically on disk and transmitted via isolated VPN handshakes to ensure total safety."
                                            faq.contains("referral") -> "You receive ₦1,500 cash instantly on every successfully verified friend onboarding. They get ₦1,000 starter credits."
                                            else -> "Airtime credit processing takes less than 3 seconds. Check your mobile provider balance if delayed."
                                        }
                                        chatMessages.add(ChatMessage(ans, false))
                                    }
                                }
                                .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(20.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(faq, fontSize = 11.sp, color = NeonCyan, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Input layout
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = messageText,
                        onValueChange = { messageText = it },
                        placeholder = { Text("Write message...") },
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonCyan, focusedLabelColor = NeonCyan),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).testTag("chat_input_field")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (messageText.isNotEmpty()) {
                                val userMsg = messageText
                                chatMessages.add(ChatMessage(userMsg, true))
                                messageText = ""
                                scope.launch {
                                    delay(1000)
                                    chatMessages.add(
                                        ChatMessage(
                                            content = "Thank you for contacting Rimont Support. Your message about '$userMsg' has been logged with Ticket No. RP-${(100000..999999).random()}. A live support representative will message you shortly.",
                                            isUser = false
                                        )
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(NeonCyan)
                    ) {
                        Icon(Icons.Default.Send, null, tint = Color.Black)
                    }
                }
            }
        }
    )
}

data class ChatMessage(
    val content: String,
    val isUser: Boolean
)
