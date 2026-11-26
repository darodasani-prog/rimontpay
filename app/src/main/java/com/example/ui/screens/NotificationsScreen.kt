package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.NotificationItem
import com.example.data.NotificationPreferences
import com.example.ui.RimontViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    viewModel: RimontViewModel,
    onNavigateBack: () -> Unit
) {
    BackHandler { onNavigateBack() }

    val notifications by viewModel.notifications.collectAsState()
    val unreadCount by viewModel.unreadNotificationCount.collectAsState()
    val preferences by viewModel.notificationPreferences.collectAsState()

    var selectedFilter by remember { mutableStateOf("ALL") }
    var showPreferencesDialog by remember { mutableStateOf(false) }
    var showTestAlertSheet by remember { mutableStateOf(false) }

    val filteredList = remember(notifications, selectedFilter) {
        when (selectedFilter) {
            "TRANSACTIONS" -> notifications.filter { it.type == "TRANSACTION" || it.type == "WALLET" }
            "SECURITY" -> notifications.filter { it.type == "SECURITY" }
            "CASHBACK" -> notifications.filter { it.type == "CASHBACK" }
            "SYSTEM" -> notifications.filter { it.type == "SYSTEM" }
            else -> notifications
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Notification Center",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (unreadCount > 0) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Badge(
                                containerColor = NeonEmerald,
                                contentColor = Color.White
                            ) {
                                Text("$unreadCount new", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("notification_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showTestAlertSheet = true },
                        modifier = Modifier.testTag("test_alert_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Send,
                            contentDescription = "Dispatch Test Alert",
                            tint = NeonCyan
                        )
                    }
                    IconButton(
                        onClick = { showPreferencesDialog = true },
                        modifier = Modifier.testTag("notification_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Notification Preferences",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Action Subheader: Mark All as Read / Clear All
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Category Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val filterChips = listOf(
                        "ALL" to "All",
                        "TRANSACTIONS" to "Transactions",
                        "SECURITY" to "Security",
                        "CASHBACK" to "Cashback",
                        "SYSTEM" to "Updates"
                    )
                    items(filterChips) { (id, label) ->
                        val isSelected = selectedFilter == id
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedFilter = id },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = NeonEmerald,
                                containerColor = GlassySlate,
                                labelColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = if (isSelected) NeonEmerald else Color(0xFF232D4B)
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (unreadCount > 0) {
                    TextButton(
                        onClick = { viewModel.markAllNotificationsRead() },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = null,
                            tint = NeonEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Read all", color = NeonEmerald, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (notifications.isNotEmpty()) {
                    TextButton(
                        onClick = { viewModel.clearAllNotifications() },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = VividCrimson.copy(alpha = 0.8f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear", color = VividCrimson.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
            }

            // Notification List
            if (filteredList.isEmpty()) {
                EmptyNotificationsView(selectedFilter)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredList, key = { it.id }) { item ->
                        NotificationCard(
                            item = item,
                            onMarkRead = { viewModel.markNotificationRead(item.id) },
                            onDelete = { viewModel.deleteNotification(item.id) }
                        )
                    }
                }
            }
        }
    }

    // Notification Preferences Dialog
    if (showPreferencesDialog && preferences != null) {
        NotificationPreferencesDialog(
            preferences = preferences!!,
            onSave = { updated ->
                viewModel.updateNotificationPreferences(updated)
                showPreferencesDialog = false
            },
            onDismiss = { showPreferencesDialog = false }
        )
    }

    // Test Alert Dispatch BottomSheet
    if (showTestAlertSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTestAlertSheet = false },
            containerColor = MidnightObsidian,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Text(
                    text = "Dispatch Test Alert",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Simulate real notification delivery channels defined in Phase 9 roadmap",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 4.dp, bottom = 20.dp)
                )

                // 1. Push Notification
                Button(
                    onClick = {
                        viewModel.triggerTestNotification("PUSH")
                        showTestAlertSheet = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Send Push Notification Alert", color = Color.White, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 2. Critical SMS Alert
                OutlinedButton(
                    onClick = {
                        viewModel.triggerTestNotification("SMS")
                        showTestAlertSheet = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                    border = BorderStroke(1.dp, NeonCyan),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Sms, contentDescription = null, tint = NeonCyan)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Send Critical SMS Debit Alert", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 3. Transactional Email Receipt
                OutlinedButton(
                    onClick = {
                        viewModel.triggerTestNotification("EMAIL")
                        showTestAlertSheet = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LuxuryGold),
                    border = BorderStroke(1.dp, LuxuryGold),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Email, contentDescription = null, tint = LuxuryGold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Send Transactional Email Alert", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun NotificationCard(
    item: NotificationItem,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val typeColor: Color = when (item.type) {
        "TRANSACTION" -> NeonCyan
        "WALLET" -> NeonEmerald
        "CASHBACK" -> LuxuryGold
        "SECURITY" -> VividCrimson
        else -> NeonCyan
    }

    val typeIcon: ImageVector = when (item.type) {
        "TRANSACTION" -> Icons.Default.ReceiptLong
        "WALLET" -> Icons.Default.AccountBalanceWallet
        "CASHBACK" -> Icons.Default.Stars
        "SECURITY" -> Icons.Default.Security
        else -> Icons.Default.Info
    }

    val channelText = when (item.channel) {
        "SMS" -> "SMS Alert"
        "EMAIL" -> "Email Receipt"
        "IN_APP" -> "Reward"
        else -> "Push Alert"
    }

    val channelColor = when (item.channel) {
        "SMS" -> VividCrimson
        "EMAIL" -> LuxuryGold
        "IN_APP" -> NeonEmerald
        else -> NeonCyan
    }

    val formattedDate = remember(item.timestamp) {
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        sdf.format(Date(item.timestamp))
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isRead) GlassySlate else Color(0xFF1B233D)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (!item.isRead) typeColor.copy(alpha = 0.4f) else Color(0xFF232D4B),
                RoundedCornerShape(18.dp)
            )
            .clickable { onMarkRead() }
            .testTag("notification_card_${item.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header: Icon + Title + Unread indicator + Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(typeColor.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = typeIcon,
                            contentDescription = null,
                            tint = typeColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = item.title,
                                fontWeight = if (!item.isRead) FontWeight.Bold else FontWeight.SemiBold,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!item.isRead) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(NeonEmerald)
                                )
                            }
                        }
                        Text(
                            text = formattedDate,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.5f)
                        )
                    }
                }

                // Channel Badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(channelColor.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = channelText,
                        color = channelColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Body Message
            Text(
                text = item.message,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
                lineHeight = 20.sp
            )

            // Extra Reference or Token with 1-Tap Copy
            if (!item.referenceId.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0F172A))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = LuxuryGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = item.referenceId,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = LuxuryGold
                        )
                    }

                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("Rimont Reference", item.referenceId)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Copied: ${item.referenceId}", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyNotificationsView(filter: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(GlassySlate)
                    .border(1.dp, Color(0xFF232D4B), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsNone,
                    contentDescription = null,
                    tint = NeonCyan.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No Notifications",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (filter == "ALL")
                    "You're all caught up! Real-time transaction debits, airtime receipts, and token alerts will show here."
                else
                    "No notifications found under the \"$filter\" filter.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.5f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
fun NotificationPreferencesDialog(
    preferences: NotificationPreferences,
    onSave: (NotificationPreferences) -> Unit,
    onDismiss: () -> Unit
) {
    var push by remember { mutableStateOf(preferences.pushEnabled) }
    var email by remember { mutableStateOf(preferences.emailAlertsEnabled) }
    var sms by remember { mutableStateOf(preferences.smsAlertsEnabled) }
    var txAlerts by remember { mutableStateOf(preferences.transactionAlertsEnabled) }
    var secAlerts by remember { mutableStateOf(preferences.securityAlertsEnabled) }
    var cashAlerts by remember { mutableStateOf(preferences.cashbackAlertsEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightObsidian,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                "Notification Channels & Alerts",
                fontWeight = FontWeight.Bold,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PreferenceToggleRow(
                    title = "Push Notifications",
                    subtitle = "Instant heads-up notifications on device",
                    checked = push,
                    onCheckedChange = { push = it }
                )
                PreferenceToggleRow(
                    title = "Transactional Email Alerts",
                    subtitle = "Official receipts sent to registered email",
                    checked = email,
                    onCheckedChange = { email = it }
                )
                PreferenceToggleRow(
                    title = "Critical SMS Alerts",
                    subtitle = "Immediate Nigerian bank format SMS alerts",
                    checked = sms,
                    onCheckedChange = { sms = it }
                )
                PreferenceToggleRow(
                    title = "Transaction Debits & Credits",
                    subtitle = "Notify on airtime, data, bills, and transfers",
                    checked = txAlerts,
                    onCheckedChange = { txAlerts = it }
                )
                PreferenceToggleRow(
                    title = "Security & Login Alerts",
                    subtitle = "Notify when account is accessed or PIN modified",
                    checked = secAlerts,
                    onCheckedChange = { secAlerts = it }
                )
                PreferenceToggleRow(
                    title = "Cashbacks & Rewards",
                    subtitle = "Notify when 2% instant cashback is credited",
                    checked = cashAlerts,
                    onCheckedChange = { cashAlerts = it }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        preferences.copy(
                            pushEnabled = push,
                            emailAlertsEnabled = email,
                            smsAlertsEnabled = sms,
                            transactionAlertsEnabled = txAlerts,
                            securityAlertsEnabled = secAlerts,
                            cashbackAlertsEnabled = cashAlerts
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald)
            ) {
                Text("Save Preferences", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.White.copy(alpha = 0.7f))
            }
        }
    )
}

@Composable
fun PreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = NeonEmerald,
                uncheckedThumbColor = Color.White.copy(alpha = 0.6f),
                uncheckedTrackColor = GlassySlate
            )
        )
    }
}
