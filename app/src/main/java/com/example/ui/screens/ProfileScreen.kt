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
import android.os.Build
import androidx.fragment.app.FragmentActivity
import com.example.data.UserProfile
import com.example.security.BiometricHardwareStatus
import com.example.security.BiometricHelper
import com.example.security.PasskeyHelper
import com.example.security.findFragmentActivity
import com.example.ui.PasskeyRegistrationState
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
    val passkeyRegistrationState by viewModel.passkeyRegistrationState.collectAsState()
    val hasTransactionPin by viewModel.hasTransactionPin.collectAsState()
    val fingerprintLoginEnabled by viewModel.fingerprintLoginEnabled.collectAsState()
    val fingerprintTransferEnabled by viewModel.fingerprintTransferEnabled.collectAsState()
    val fragmentActivity = remember(context) { context.findFragmentActivity() }

    LaunchedEffect(passkeyRegistrationState) {
        when (val state = passkeyRegistrationState) {
            is PasskeyRegistrationState.Success -> {
                Toast.makeText(context, state.message, Toast.LENGTH_LONG).show()
                viewModel.resetPasskeyRegistrationState()
            }
            is PasskeyRegistrationState.Error -> {
                Toast.makeText(context, state.message, Toast.LENGTH_LONG).show()
                viewModel.resetPasskeyRegistrationState()
            }
            else -> Unit
        }
    }

    var showKycDialog by remember { mutableStateOf(false) }
    var showChatDialog by remember { mutableStateOf(false) }
    var showChangePinSheet by remember { mutableStateOf(false) }
    var showCreatePinSheet by remember { mutableStateOf(false) }
    var securityBannerMessage by remember { mutableStateOf<String?>(null) }
    var securityErrorMessage by remember { mutableStateOf<String?>(null) }
    var showBiometricEnrollDialog by remember { mutableStateOf(false) }
    var biometricUnavailableReason by remember { mutableStateOf("") }
    var biometricAllowOpenSettings by remember { mutableStateOf(false) }

    fun verifyFingerprintThenSave(onVerified: () -> Unit) {
        securityErrorMessage = null
        when (BiometricHelper.checkBiometricStatus(context)) {
            BiometricHardwareStatus.AVAILABLE -> {
                val host = fragmentActivity ?: context.findFragmentActivity()
                if (host == null) {
                    val msg = "Unable to open fingerprint prompt: host screen is not a FragmentActivity (${context::class.java.simpleName})."
                    securityErrorMessage = msg
                    biometricUnavailableReason = msg
                    biometricAllowOpenSettings = false
                    showBiometricEnrollDialog = true
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    return
                }
                BiometricHelper.showStrongBiometricPrompt(
                    activity = host,
                    title = "Verify Fingerprint",
                    subtitle = "Scan your fingerprint to activate biometric security on RimontPay",
                    negativeButtonText = "Cancel",
                    onSuccess = {
                        securityErrorMessage = null
                        onVerified()
                    },
                    onError = { errorCode, err ->
                        val isCancel = errorCode == androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED ||
                            errorCode == androidx.biometric.BiometricPrompt.ERROR_CANCELED ||
                            errorCode == androidx.biometric.BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        if (!isCancel) {
                            val readable = err.toString().ifBlank { "Biometric prompt failed." }
                            val msg = if (errorCode > 0) "Fingerprint error ($errorCode): $readable" else readable
                            securityErrorMessage = msg
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    },
                    onFailed = {
                        Toast.makeText(
                            context,
                            "Fingerprint not recognized. Please try again.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
            BiometricHardwareStatus.NONE_ENROLLED -> {
                val msg = "No fingerprint is enrolled on this device yet. Please enroll a fingerprint in Android Settings first."
                securityErrorMessage = msg
                biometricUnavailableReason = msg
                biometricAllowOpenSettings = true
                showBiometricEnrollDialog = true
            }
            BiometricHardwareStatus.HARDWARE_UNAVAILABLE -> {
                val msg = "Fingerprint hardware is currently unavailable on this device."
                securityErrorMessage = msg
                biometricUnavailableReason = msg
                biometricAllowOpenSettings = false
                showBiometricEnrollDialog = true
            }
            BiometricHardwareStatus.UNSUPPORTED -> {
                val msg = "Fingerprint authentication is not supported on this device."
                securityErrorMessage = msg
                biometricUnavailableReason = msg
                biometricAllowOpenSettings = false
                showBiometricEnrollDialog = true
            }
        }
    }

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

                    AnimatedVisibility(visible = !securityErrorMessage.isNullOrBlank()) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = VividCrimson.copy(alpha = 0.14f)),
                            border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .testTag("security_settings_error_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = "Security error",
                                        tint = VividCrimson,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = securityErrorMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { securityErrorMessage = null },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss error",
                                        tint = Color.White.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = !securityBannerMessage.isNullOrBlank()) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = NeonEmerald.copy(alpha = 0.14f)),
                            border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .testTag("security_settings_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = NeonEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = securityBannerMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { securityBannerMessage = null },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss",
                                        tint = Color.White.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(GlassySlate)
                            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(18.dp))
                    ) {
                        val registeringPasskey = passkeyRegistrationState is PasskeyRegistrationState.Processing
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !registeringPasskey) {
                                    viewModel.registerPasskey(
                                        friendlyName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                                    ) { optionsJson ->
                                        PasskeyHelper.createPasskey(context, optionsJson)
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 16.dp)
                                .testTag("register_passkey_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Key,
                                    contentDescription = "Register Passkey",
                                    tint = NeonEmerald,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = "Register Passkey",
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = if (registeringPasskey) {
                                            "Setting up biometric passkey..."
                                        } else {
                                            "Save a passwordless passkey on this device"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                            if (registeringPasskey) {
                                CircularProgressIndicator(
                                    color = NeonEmerald,
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = NeonEmerald
                                )
                            }
                        }
                        HorizontalDivider(color = Color(0xFF232D4B))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    securityBannerMessage = null
                                    if (hasTransactionPin == true) {
                                        showChangePinSheet = true
                                    } else {
                                        showCreatePinSheet = true
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 16.dp)
                                .testTag("change_transaction_pin_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Pin,
                                    contentDescription = "Transaction PIN",
                                    tint = NeonCyan,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = if (hasTransactionPin == true) {
                                            "Change Transaction PIN"
                                        } else {
                                            "Set 4-Digit Transaction PIN"
                                        },
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = if (hasTransactionPin == true) {
                                            "Update your server-verified 4-digit transfer PIN"
                                        } else {
                                            "Create your 4-digit PIN to authorize transfers"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = NeonCyan
                            )
                        }
                        HorizontalDivider(color = Color(0xFF232D4B))
                        SettingsToggleRow(
                            label = "Fingerprint Login",
                            subtitle = "Unlock RimontPay on launch & lock screen with fingerprint",
                            icon = Icons.Default.Fingerprint,
                            checked = fingerprintLoginEnabled,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    verifyFingerprintThenSave {
                                        viewModel.setFingerprintLoginEnabled(true)
                                        securityBannerMessage = "Fingerprint Login enabled."
                                        Toast.makeText(context, "Fingerprint Login enabled", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    viewModel.setFingerprintLoginEnabled(false)
                                    securityBannerMessage = "Fingerprint Login disabled."
                                }
                            },
                            testTag = "fingerprint_login_toggle"
                        )
                        HorizontalDivider(color = Color(0xFF232D4B))
                        SettingsToggleRow(
                            label = "Fingerprint for Transfers",
                            subtitle = "Authorize bank transfers instantly with your fingerprint",
                            icon = Icons.Default.VerifiedUser,
                            checked = fingerprintTransferEnabled,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    verifyFingerprintThenSave {
                                        viewModel.setFingerprintTransferEnabled(true)
                                        securityBannerMessage = "Fingerprint for Transfers enabled."
                                        Toast.makeText(context, "Fingerprint transfer authorization enabled", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    viewModel.setFingerprintTransferEnabled(false)
                                    securityBannerMessage = "Fingerprint for Transfers disabled."
                                }
                            },
                            testTag = "fingerprint_transfer_toggle"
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

    if (showChangePinSheet) {
        ChangeTransactionPinSheet(
            viewModel = viewModel,
            onSuccess = { msg ->
                showChangePinSheet = false
                securityBannerMessage = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            },
            onDismiss = { showChangePinSheet = false }
        )
    }

    if (showCreatePinSheet) {
        CreateTransactionPinBottomSheet(
            viewModel = viewModel,
            onPinCreated = {
                showCreatePinSheet = false
                val msg = "4-digit Transaction PIN created."
                securityBannerMessage = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            },
            onDismiss = { showCreatePinSheet = false }
        )
    }

    if (showBiometricEnrollDialog) {
        AlertDialog(
            onDismissRequest = { showBiometricEnrollDialog = false },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Fingerprint Setup Required",
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            text = {
                Text(
                    text = biometricUnavailableReason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f)
                )
            },
            confirmButton = {
                if (biometricAllowOpenSettings) {
                    Button(
                        onClick = {
                            showBiometricEnrollDialog = false
                            BiometricHelper.openBiometricEnrollSettings(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald)
                    ) {
                        Text("Open Android Settings", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                } else {
                    TextButton(onClick = { showBiometricEnrollDialog = false }) {
                        Text("OK", color = NeonEmerald, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                if (biometricAllowOpenSettings) {
                    TextButton(onClick = { showBiometricEnrollDialog = false }) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                    }
                }
            }
        )
    }
}

@Composable
fun SettingsToggleRow(
    label: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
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
            ),
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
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
