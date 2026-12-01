package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.data.TransactionItem
import com.example.data.UserProfile
import com.example.data.repository.VtuOrderRecord
import com.example.ui.RimontViewModel
import com.example.ui.VirtualAccountState
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PromoBannerAction {
    ADD_MONEY,
    SEND_MONEY,
    AIRTIME_DATA,
    REFERRAL_REWARDS
}

private data class PromoBannerItem(
    val id: String,
    val badge: String,
    val title: String,
    val subtitle: String,
    val ctaLabel: String,
    val icon: ImageVector,
    val accentColor: Color,
    val secondaryColor: Color,
    val action: PromoBannerAction
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: RimontViewModel,
    onNavigateToBill: (String) -> Unit, // "ELECTRICITY", "CABLE"
    onNavigateToTransfer: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToNotifications: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val userProfile by viewModel.userProfile.collectAsState()
    val wallet by viewModel.wallet.collectAsState()
    val showBalance by viewModel.showBalance.collectAsState()
    val transactions by viewModel.transactions.collectAsState()
    val vtuOrders by viewModel.vtuOrders.collectAsState()
    val unreadCount by viewModel.unreadNotificationCount.collectAsState()
    val isRefreshingBalance by viewModel.isRefreshingBalance.collectAsState()
    val virtualAccountState by viewModel.virtualAccountState.collectAsState()
    val rimontAccountNumberState by viewModel.rimontAccountNumber.collectAsState()
    val usernameTagState by viewModel.usernameTag.collectAsState()

    val effectiveAccountNumber = remember(rimontAccountNumberState, wallet?.accountNumber) {
        rimontAccountNumberState.takeIf { it.length == 10 }
            ?: wallet?.accountNumber?.takeIf { it.length == 10 }
            ?: ""
    }

    var showFundWalletDialog by remember { mutableStateOf(false) }
    var showVtuDialog by remember { mutableStateOf(false) }
    var vtuDialogInitialType by remember { mutableStateOf("AIRTIME") }
    var showReferralDialog by remember { mutableStateOf(false) }
    var showClaimUsernameDialog by remember { mutableStateOf(false) }
    var selectedTransactionForDetails by remember { mutableStateOf<TransactionItem?>(null) }
    var selectedOrderForDetails by remember { mutableStateOf<VtuOrderRecord?>(null) }
    var selectedFeedTab by remember { mutableStateOf("LEDGER") } // "LEDGER" or "VTU"

    // Automatically sync balance and transaction history when returning to HomeScreen
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshAuthoritativeWallet()
    }

    // Also poll softly while the Fund Wallet dialog is open in addition to instant Realtime updates
    LaunchedEffect(showFundWalletDialog) {
        if (showFundWalletDialog) {
            while (true) {
                delay(10_000L)
                viewModel.refreshAuthoritativeWallet()
            }
        }
    }

    fun openVtuPurchase(productType: String) {
        viewModel.resetVtuCheckoutState()
        vtuDialogInitialType = productType
        showVtuDialog = true
    }

    fun openFundWallet() {
        showFundWalletDialog = true
    }

    val promoBanners = remember(userProfile?.referralCode) {
        val code = userProfile?.referralCode?.takeIf { it.isNotBlank() } ?: "RIMONT-REWARD"
        listOf(
            PromoBannerItem(
                id = "banner_fund_wallet",
                badge = "INSTANT DEPOSIT",
                title = "Fund Wallet via Bank Transfer",
                subtitle = "Generate a dedicated NGN virtual account and credit your RimontPay ledger in seconds.",
                ctaLabel = "Add Money",
                icon = Icons.Default.AccountBalanceWallet,
                accentColor = NeonEmerald,
                secondaryColor = NeonCyan,
                action = PromoBannerAction.ADD_MONEY
            ),
            PromoBannerItem(
                id = "banner_p2p_transfer",
                badge = "ZERO-FEE P2P",
                title = "Send Money Anywhere in Nigeria",
                subtitle = "Instant wallet-to-wallet P2P transfers and fast bank withdrawals with live ledger sync.",
                ctaLabel = "Send Money",
                icon = Icons.AutoMirrored.Filled.Send,
                accentColor = NeonCyan,
                secondaryColor = Color(0xFF4F8DFD),
                action = PromoBannerAction.SEND_MONEY
            ),
            PromoBannerItem(
                id = "banner_vtu_airtime",
                badge = "DIRECT VTU",
                title = "Airtime & Data in One Tap",
                subtitle = "MTN, Airtel, Glo & 9mobile bundles powered by instant VTpass delivery.",
                ctaLabel = "Buy Airtime / Data",
                icon = Icons.Default.Bolt,
                accentColor = LuxuryGold,
                secondaryColor = NeonEmerald,
                action = PromoBannerAction.AIRTIME_DATA
            ),
            PromoBannerItem(
                id = "banner_referral_rewards",
                badge = "REFERRAL REWARDS",
                title = "Invite Friends & Earn Bonuses",
                subtitle = "Share your code $code to unlock cashback perks on transfers & bill payments.",
                ctaLabel = "View Rewards",
                icon = Icons.Default.CardGiftcard,
                accentColor = Color(0xFFB388FF),
                secondaryColor = NeonCyan,
                action = PromoBannerAction.REFERRAL_REWARDS
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // High-fidelity background radial glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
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
            HomeHeaderBar(
                userName = userProfile?.fullName?.takeIf { it.isNotBlank() } ?: "Guest",
                unreadCount = unreadCount,
                onProfileClick = onNavigateToProfile,
                onNotificationClick = onNavigateToNotifications
            )

            PullToRefreshBox(
                isRefreshing = isRefreshingBalance,
                onRefresh = { viewModel.refreshBalanceAfterFunding() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    // 1. Live Cloud Wallet Balance Card (NGN + RimontPay Account + Add Money / Send Money)
                    item {
                        BalanceCard(
                            balance = wallet?.balance ?: 0.0,
                            currency = wallet?.currency?.takeIf { it.isNotBlank() } ?: "₦",
                            ledgerStatus = wallet?.ledgerStatus ?: "ACTIVE",
                            rimontAccountNumber = effectiveAccountNumber,
                            usernameTag = usernameTagState,
                            showBalance = showBalance,
                            isRefreshing = isRefreshingBalance,
                            onToggleVisibility = { viewModel.toggleShowBalance() },
                            onRefreshBalance = { viewModel.refreshAuthoritativeWallet(showLoading = true) },
                            onClaimTagClick = { showClaimUsernameDialog = true },
                            onAddMoneyClick = { openFundWallet() },
                            onSendMoneyClick = onNavigateToTransfer
                        )
                    }

                // 2. Promotional & Feature Banner Carousel
                item {
                    Spacer(modifier = Modifier.height(20.dp))
                    PromoBannerCarousel(
                        banners = promoBanners,
                        onBannerClick = { banner ->
                            when (banner.action) {
                                PromoBannerAction.ADD_MONEY -> openFundWallet()
                                PromoBannerAction.SEND_MONEY -> onNavigateToTransfer()
                                PromoBannerAction.AIRTIME_DATA -> onNavigateToBill("AIRTIME")
                                PromoBannerAction.REFERRAL_REWARDS -> showReferralDialog = true
                            }
                        }
                    )
                }

                // 3. Quick Services & Feature Highlights
                item {
                    Text(
                        text = "Quick Services",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(start = 24.dp, top = 22.dp, bottom = 12.dp)
                    )
                    QuickActionsGrid(
                        onActionClick = { action ->
                            when (action) {
                                "AIRTIME", "DATA", "ELECTRICITY", "CABLE" -> onNavigateToBill(action)
                                "TRANSFER" -> onNavigateToTransfer()
                            }
                        }
                    )
                }

                // 4. Live Transaction History & VTU Orders Header
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (selectedFeedTab == "LEDGER") "Recent Transactions" else "Recent VTU Orders",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = if (selectedFeedTab == "LEDGER") {
                                        "Live synced NGN cloud ledger activity"
                                    } else {
                                        "Pay-per-transaction orders & VTpass delivery"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                                )
                            }
                            IconButton(
                                onClick = { viewModel.refreshAuthoritativeWallet(showLoading = true) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(GlassySlate)
                                    .border(1.dp, Color(0xFF232D4B), CircleShape)
                                    .testTag("refresh_home_feed_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh Ledger and Orders",
                                    tint = NeonEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DarkSurfaceVariant)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(
                                "LEDGER" to "Transactions (${transactions.size})",
                                "VTU" to "VTU Orders (${vtuOrders.size})"
                            ).forEach { (tabKey, label) ->
                                val isSelected = selectedFeedTab == tabKey
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (isSelected) NeonEmerald else Color.Transparent)
                                        .clickable { selectedFeedTab = tabKey }
                                        .padding(vertical = 8.dp, horizontal = 8.dp)
                                        .testTag("feed_tab_${tabKey.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Feed Items
                if (selectedFeedTab == "LEDGER") {
                    if (transactions.isEmpty()) {
                        item {
                            EmptyTransactionsState(onAddMoneyClick = { openFundWallet() })
                        }
                    } else {
                        items(
                            items = transactions,
                            key = { "txn_${it.id}" }
                        ) { txn ->
                            TransactionHistoryRow(
                                transaction = txn,
                                onItemClick = { selectedTransactionForDetails = txn }
                            )
                        }
                    }
                } else {
                    if (vtuOrders.isEmpty()) {
                        item {
                            EmptyVtuOrdersState()
                        }
                    } else {
                        items(
                            items = vtuOrders,
                            key = { "vtu_${it.orderId.ifBlank { it.flwReference }.ifBlank { it.hashCode().toString() }}" }
                        ) { order ->
                            VtuOrderRow(
                                order = order,
                                onItemClick = { selectedOrderForDetails = order }
                            )
                        }
                    }
                }
            }
            }
        }
    }

    if (showFundWalletDialog) {
        FundWalletDialog(
            viewModel = viewModel,
            virtualAccountState = virtualAccountState,
            isRefreshing = isRefreshingBalance,
            onDismiss = { showFundWalletDialog = false }
        )
    }

    if (showVtuDialog) {
        VtuPurchaseDialog(
            viewModel = viewModel,
            userProfile = userProfile,
            initialProductType = vtuDialogInitialType,
            onDismiss = {
                viewModel.resetVtuCheckoutState()
                showVtuDialog = false
            }
        )
    }

    if (showReferralDialog) {
        ReferralRewardsDialog(
            userProfile = userProfile,
            onDismiss = { showReferralDialog = false }
        )
    }

    if (selectedTransactionForDetails != null) {
        TransactionReceiptDialog(
            transaction = selectedTransactionForDetails!!,
            onDismiss = { selectedTransactionForDetails = null }
        )
    }

    if (selectedOrderForDetails != null) {
        VtuOrderDetailsDialog(
            order = selectedOrderForDetails!!,
            onDismiss = { selectedOrderForDetails = null }
        )
    }

    if (showClaimUsernameDialog) {
        ClaimUsernameTagDialog(
            currentTag = usernameTagState,
            onSave = { tag, onResult ->
                viewModel.claimUsernameTag(tag, onResult)
            },
            onDismiss = { showClaimUsernameDialog = false }
        )
    }
}

@Composable
fun HomeHeaderBar(
    userName: String,
    unreadCount: Int,
    onProfileClick: () -> Unit,
    onNotificationClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .clickable { onProfileClick() }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(NeonEmerald.copy(alpha = 0.15f))
                    .border(1.dp, NeonEmerald.copy(alpha = 0.3f), CircleShape)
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

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(NeonEmerald.copy(alpha = 0.12f))
                    .border(1.dp, NeonEmerald.copy(alpha = 0.28f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "NGN Ledger",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = NeonEmerald
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = onNotificationClick,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GlassySlate)
                    .border(1.dp, Color(0xFF232D4B), CircleShape)
                    .testTag("home_notification_bell")
            ) {
                BadgedBox(
                    badge = {
                        if (unreadCount > 0) {
                            Badge(
                                containerColor = NeonEmerald,
                                contentColor = Color.Black,
                                modifier = Modifier.offset(x = (-4).dp, y = 4.dp)
                            ) {
                                Text("$unreadCount", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (unreadCount > 0) Icons.Default.NotificationsActive else Icons.Default.Notifications,
                        contentDescription = "Notifications",
                        tint = if (unreadCount > 0) NeonEmerald else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun BalanceCard(
    balance: Double,
    currency: String,
    ledgerStatus: String,
    rimontAccountNumber: String = "",
    usernameTag: String? = null,
    showBalance: Boolean,
    isRefreshing: Boolean,
    onToggleVisibility: () -> Unit,
    onRefreshBalance: () -> Unit,
    onClaimTagClick: () -> Unit = {},
    onAddMoneyClick: () -> Unit,
    onSendMoneyClick: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var accountCopied by remember { mutableStateOf(false) }

    LaunchedEffect(accountCopied) {
        if (accountCopied) {
            delay(2000)
            accountCopied = false
        }
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = GlassySlate),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .border(1.dp, Color(0xFF232D4B), RoundedCornerShape(24.dp))
            .testTag("wallet_balance_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            NeonEmerald.copy(alpha = 0.09f),
                            Color.Transparent,
                            NeonCyan.copy(alpha = 0.07f)
                        )
                    )
                )
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Available Balance",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(NeonEmerald.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = ledgerStatus.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonEmerald
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshBalance,
                        enabled = !isRefreshing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("refresh_wallet_balance_button")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                color = NeonCyan,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = "Sync Wallet Balance",
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onToggleVisibility,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("toggle_balance_visibility_button")
                    ) {
                        Icon(
                            imageVector = if (showBalance) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (showBalance) "Hide Balance" else "Show Balance",
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (showBalance) {
                    "$currency${String.format(Locale.US, "%,.2f", balance)}"
                } else {
                    "$currency ••••••"
                },
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("wallet_balance_amount_text")
            )

            if (rimontAccountNumber.isNotBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF10182C),
                    border = BorderStroke(1.dp, Color(0xFF263354)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "RimontPay Account Number",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.58f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = rimontAccountNumber,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = NeonEmerald,
                                    modifier = Modifier.testTag("home_rimont_account_number")
                                )
                                val cleanTag = usernameTag?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
                                Surface(
                                    onClick = onClaimTagClick,
                                    shape = RoundedCornerShape(50),
                                    color = if (cleanTag != null) {
                                        NeonCyan.copy(alpha = 0.14f)
                                    } else {
                                        Color.White.copy(alpha = 0.08f)
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (cleanTag != null) NeonCyan.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.15f)
                                    )
                                ) {
                                    Text(
                                        text = if (cleanTag != null) "@$cleanTag" else "+ Set @tag",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (cleanTag != null) NeonCyan else Color.White.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                            .testTag("home_username_tag_badge")
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(rimontAccountNumber))
                                accountCopied = true
                                Toast.makeText(
                                    context,
                                    "RimontPay account $rimontAccountNumber copied",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("copy_rimont_account_button")
                        ) {
                            Icon(
                                imageVector = if (accountCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = "Copy RimontPay Account Number",
                                tint = if (accountCopied) NeonEmerald else NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onAddMoneyClick,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("add_money_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Add Money",
                        fontWeight = FontWeight.Bold,
                        color = Color.Black
                    )
                }

                Button(
                    onClick = onSendMoneyClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B253D)),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("send_money_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Send Money",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun ClaimUsernameTagDialog(
    currentTag: String?,
    onSave: (String, (Boolean, String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf(currentTag.orEmpty()) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = DarkSurface,
        title = {
            Text(
                text = if (currentTag.isNullOrBlank()) "Create Your @username" else "Update @username",
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Receive instant zero-fee transfers using your @username tag.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { raw ->
                        input = raw.filter { it.isLetterOrDigit() || it == '_' || it == '@' }.take(25)
                        errorMsg = null
                    },
                    prefix = { Text("@", color = NeonCyan, fontWeight = FontWeight.Bold) },
                    label = { Text("Username Tag") },
                    placeholder = { Text("e.g. adekunle_pay") },
                    singleLine = true,
                    enabled = !isSaving,
                    isError = errorMsg != null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        focusedLabelColor = NeonCyan
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = VividCrimson
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    isSaving = true
                    onSave(input) { ok, msg ->
                        isSaving = false
                        if (ok) {
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            onDismiss()
                        } else {
                            errorMsg = msg
                        }
                    }
                },
                enabled = !isSaving && input.removePrefix("@").trim().length >= 3,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(if (isSaving) "Saving..." else "Save Tag", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text("Cancel", color = Color.White.copy(alpha = 0.7f))
            }
        }
    )
}

@Composable
private fun PromoBannerCarousel(
    banners: List<PromoBannerItem>,
    onBannerClick: (PromoBannerItem) -> Unit
) {
    if (banners.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { banners.size })

    // Smoothly auto-advance promotional banners while idle
    LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress && banners.size > 1) {
            delay(5000L)
            val nextPage = (pagerState.currentPage + 1) % banners.size
            pagerState.animateScrollToPage(nextPage)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 24.dp),
            pageSpacing = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("promo_banner_carousel")
        ) { pageIndex ->
            val banner = banners[pageIndex]
            PromoBannerCard(
                banner = banner,
                onClick = { onBannerClick(banner) }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            banners.forEachIndexed { index, banner ->
                val isSelected = pagerState.currentPage == index
                val width by animateDpAsState(
                    targetValue = if (isSelected) 22.dp else 7.dp,
                    label = "banner_indicator_width"
                )
                val color by animateColorAsState(
                    targetValue = if (isSelected) banner.accentColor else Color.White.copy(alpha = 0.25f),
                    label = "banner_indicator_color"
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(width)
                        .clip(CircleShape)
                        .background(color)
                )
            }
        }
    }
}

@Composable
private fun PromoBannerCard(
    banner: PromoBannerItem,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        border = BorderStroke(1.dp, banner.accentColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(banner.id)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            banner.accentColor.copy(alpha = 0.14f),
                            DarkSurface,
                            banner.secondaryColor.copy(alpha = 0.1f)
                        )
                    )
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(banner.accentColor.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = banner.badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = banner.accentColor,
                        letterSpacing = 0.6.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = banner.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = banner.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(banner.accentColor.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = banner.ctaLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = banner.accentColor
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.ArrowForward,
                        contentDescription = null,
                        tint = banner.accentColor,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(banner.accentColor.copy(alpha = 0.15f))
                    .border(1.dp, banner.accentColor.copy(alpha = 0.3f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = banner.icon,
                    contentDescription = banner.title,
                    tint = banner.accentColor,
                    modifier = Modifier.size(28.dp)
                )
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
        QuickActionItem("Transfer", Icons.AutoMirrored.Filled.Send, "TRANSFER", Color(0xFF4F8DFD))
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
                    .defaultMinSize(minWidth = 60.dp, minHeight = 48.dp)
                    .clickable { onActionClick(item.tag) }
                    .padding(vertical = 4.dp)
                    .testTag("quick_action_${item.tag.lowercase()}")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(item.color.copy(alpha = 0.12f))
                        .border(1.dp, item.color.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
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
                    style = MaterialTheme.typography.bodySmall,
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
private fun TransactionHistoryRow(
    transaction: TransactionItem,
    onItemClick: () -> Unit
) {
    val isCredit = transaction.type.equals("FUND_WALLET", ignoreCase = true) ||
        transaction.type.equals("REFUND", ignoreCase = true) ||
        transaction.title.contains("Deposit", ignoreCase = true) ||
        transaction.title.contains("Credit", ignoreCase = true) ||
        transaction.title.contains("Received", ignoreCase = true) ||
        transaction.title.contains("Transfer from", ignoreCase = true) ||
        transaction.title.contains("REFUND", ignoreCase = true)

    val accent = when {
        transaction.status.equals("FAILED", ignoreCase = true) -> VividCrimson
        isCredit -> NeonEmerald
        else -> NeonCyan
    }

    val icon = when (transaction.type.uppercase(Locale.US)) {
        "FUND_WALLET" -> Icons.Default.ArrowDownward
        "REFUND" -> Icons.Default.Replay
        "AIRTIME" -> Icons.Default.PhoneAndroid
        "DATA" -> Icons.Default.Wifi
        "ELECTRICITY" -> Icons.Default.ElectricBolt
        "CABLE" -> Icons.Default.Tv
        else -> Icons.AutoMirrored.Filled.Send
    }

    val dateFormatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.US) }
    val formattedDate = remember(transaction.timestamp) {
        if (transaction.timestamp > 0L) {
            dateFormatter.format(Date(transaction.timestamp))
        } else {
            "Recent"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onItemClick() }
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.12f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = transaction.type,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = transaction.title.ifBlank { transaction.type },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$formattedDate • ${transaction.reference}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${if (isCredit) "+" else "-"}₦${String.format(Locale.US, "%,.2f", transaction.amount)}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = if (isCredit) NeonEmerald else Color.White
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = transaction.status.uppercase(Locale.US),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = when (transaction.status.uppercase(Locale.US)) {
                    "SUCCESS" -> NeonEmerald
                    "PENDING" -> LuxuryGold
                    "FAILED" -> VividCrimson
                    else -> Color.White.copy(alpha = 0.6f)
                }
            )
        }
    }
}

@Composable
private fun EmptyTransactionsState(
    onAddMoneyClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 28.dp)
    ) {
        Icon(
            imageVector = Icons.Default.ReceiptLong,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f),
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "No Transactions Yet",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Fund your NGN wallet or make a transfer to see live ledger entries here.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
        )
        Spacer(modifier = Modifier.height(14.dp))
        FilledTonalButton(
            onClick = onAddMoneyClick,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = NeonEmerald.copy(alpha = 0.16f),
                contentColor = NeonEmerald
            ),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add Money Now", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun VtuOrderRow(
    order: VtuOrderRecord,
    onItemClick: () -> Unit
) {
    val isData = order.productType.equals("DATA", ignoreCase = true)
    val icon = if (isData) Icons.Default.Wifi else Icons.Default.PhoneAndroid
    val iconTint = if (isData) NeonCyan else NeonEmerald
    val statusColor = vtuStatusColor(order.paymentStatus)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onItemClick() }
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(iconTint.copy(alpha = 0.1f))
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${order.network} ${order.planName?.takeIf { it.isNotBlank() } ?: if (isData) "Data Bundle" else "Airtime"}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${order.recipientPhone} • ${order.flwReference}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "₦${String.format(Locale.US, "%,.2f", order.amountNgn)}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusColor.copy(alpha = 0.16f))
                    .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = order.paymentStatus.ifBlank { "PENDING" },
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
            }
        }
    }
}

@Composable
fun EmptyVtuOrdersState() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp)
    ) {
        Icon(
            imageVector = Icons.Default.ReceiptLong,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f),
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "No VTU Orders Yet",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
        )
        Text(
            text = "Tap Airtime or Data Bundle above to create an instant VTpass order.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun FundWalletDialog(
    viewModel: RimontViewModel,
    virtualAccountState: VirtualAccountState,
    isRefreshing: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val quickAmounts = listOf("1000", "2000", "5000", "10000", "25000")
    var amountText by remember { mutableStateOf("") }
    var showPermanentOptions by remember { mutableStateOf(false) }
    var bvnInput by remember { mutableStateOf("") }
    var ninInput by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val isLoading = virtualAccountState is VirtualAccountState.Loading

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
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
                        imageVector = Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add Money",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Instant Bank Transfer • Virtual Account",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonEmerald
                    )
                }
                IconButton(
                    onClick = { if (!isLoading) onDismiss() },
                    enabled = !isLoading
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
                when (virtualAccountState) {
                    is VirtualAccountState.Ready -> {
                        val account = virtualAccountState.account
                        val displayAmount = account.amount?.takeIf { it > 0.0 }
                            ?: virtualAccountState.requestedAmountNgn
                        var copied by remember(account.accountNumber) { mutableStateOf(false) }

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
                                .testTag("fund_wallet_virtual_account_card")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Transfer To Account",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonEmerald,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (account.isPermanent) NeonEmerald.copy(alpha = 0.16f)
                                                else LuxuryGold.copy(alpha = 0.16f)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (account.isPermanent) "PERMANENT" else "ONE-TIME",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (account.isPermanent) NeonEmerald else LuxuryGold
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
                                    text = account.bankName.ifBlank { "Flutterwave Virtual Bank" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Account Name",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                                Text(
                                    text = account.accountName.ifBlank { "RimontPay Virtual Account" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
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
                                        text = account.accountNumber.ifBlank { "Pending" },
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = NeonEmerald,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("fund_wallet_account_number_text")
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    FilledTonalButton(
                                        onClick = {
                                            if (account.accountNumber.isNotBlank()) {
                                                clipboardManager.setText(AnnotatedString(account.accountNumber))
                                                copied = true
                                                Toast.makeText(context, "Account number copied!", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = NeonEmerald.copy(alpha = 0.16f),
                                            contentColor = NeonEmerald
                                        ),
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .testTag("fund_wallet_copy_account_button")
                                    ) {
                                        Icon(
                                            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                            contentDescription = "Copy Account Number",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (copied) "Copied!" else "Copy", fontWeight = FontWeight.Bold)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                                Spacer(modifier = Modifier.height(10.dp))

                                if (displayAmount != null && displayAmount > 0.0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Amount",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.7f)
                                        )
                                        Text(
                                            text = "₦${String.format(Locale.US, "%,.2f", displayAmount)}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = NeonEmerald
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                }

                                if (account.txRef.isNotBlank()) {
                                    Text(
                                        text = "Ref: ${account.txRef}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.55f)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                }

                                Text(
                                    text = when {
                                        account.isPermanent ->
                                            "Dedicated permanent NGN account — transfers here credit your wallet automatically."
                                        !account.expiryDate.isNullOrBlank() ->
                                            "Temporary account expires: ${account.expiryDate}"
                                        else ->
                                            "Temporary one-time transfer account — complete transfer before expiry."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (account.isPermanent) NeonEmerald.copy(alpha = 0.9f) else NeonCyan.copy(alpha = 0.85f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = {
                                viewModel.refreshBalanceAfterFunding { synced ->
                                    if (synced) {
                                        Toast.makeText(context, "Wallet balance refreshed from cloud ledger!", Toast.LENGTH_SHORT).show()
                                        onDismiss()
                                    } else {
                                        Toast.makeText(context, "Transfer still pending or sync failed. Try again shortly.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            enabled = !isRefreshing,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("fund_wallet_refresh_button")
                        ) {
                            if (isRefreshing) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Refreshing Balance...", fontWeight = FontWeight.Bold, color = Color.Black)
                            } else {
                                Text(
                                    text = "I've Sent the Transfer (Refresh Balance)",
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        TextButton(
                            onClick = { viewModel.clearVirtualAccountState() },
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Generate a new account", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        }
                    }

                    else -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(NeonEmerald.copy(alpha = 0.12f))
                                .border(1.dp, NeonEmerald.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalance,
                                contentDescription = null,
                                tint = NeonEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Instant Bank Transfer",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "Select Amount (NGN)",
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
                            quickAmounts.forEach { preset ->
                                val isSelected = amountText == preset
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) NeonEmerald.copy(alpha = 0.2f) else DarkSurfaceVariant)
                                        .border(
                                            1.dp,
                                            if (isSelected) NeonEmerald else Color.Transparent,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable(enabled = !isLoading) {
                                            amountText = preset
                                            localError = null
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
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

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { input ->
                                amountText = input.filter { it.isDigit() || it == '.' }
                                localError = null
                            },
                            enabled = !isLoading,
                            label = { Text("Deposit Amount (₦)") },
                            placeholder = { Text("e.g. 1000 or 5000") },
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
                                .testTag("fund_wallet_amount_input")
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isLoading) {
                                    showPermanentOptions = !showPermanentOptions
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Dedicated Permanent Account (Optional)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NeonCyan
                                )
                                Text(
                                    text = "Add 11-digit BVN or NIN for a permanent NUBAN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.55f)
                                )
                            }
                            Icon(
                                imageVector = if (showPermanentOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showPermanentOptions) "Hide BVN and NIN fields" else "Show BVN and NIN fields",
                                tint = NeonCyan
                            )
                        }

                        if (showPermanentOptions) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = bvnInput,
                                onValueChange = { input ->
                                    val digits = input.filter { it.isDigit() }
                                    if (digits.length <= 11) {
                                        bvnInput = digits
                                        localError = null
                                    }
                                },
                                enabled = !isLoading,
                                label = { Text("BVN (Optional, 11 digits)") },
                                placeholder = { Text("11-digit BVN") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonCyan,
                                    focusedLabelColor = NeonCyan,
                                    cursorColor = NeonCyan
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("fund_wallet_bvn_input")
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            OutlinedTextField(
                                value = ninInput,
                                onValueChange = { input ->
                                    val digits = input.filter { it.isDigit() }
                                    if (digits.length <= 11) {
                                        ninInput = digits
                                        localError = null
                                    }
                                },
                                enabled = !isLoading,
                                label = { Text("NIN (Optional, 11 digits)") },
                                placeholder = { Text("11-digit NIN") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonCyan,
                                    focusedLabelColor = NeonCyan,
                                    cursorColor = NeonCyan
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("fund_wallet_nin_input")
                            )
                        }

                        val errorText = localError ?: (virtualAccountState as? VirtualAccountState.Error)?.message
                        if (!errorText.isNullOrBlank()) {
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
                                    text = errorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                val trimmedAmount = amountText.trim()
                                val parsedAmount = if (trimmedAmount.isNotBlank()) {
                                    trimmedAmount.toDoubleOrNull()
                                } else {
                                    null
                                }
                                val cleanBvn = bvnInput.trim().takeIf { it.isNotBlank() }
                                val cleanNin = ninInput.trim().takeIf { it.isNotBlank() }

                                if (trimmedAmount.isNotBlank() && (parsedAmount == null || parsedAmount < 100.0)) {
                                    localError = "Minimum wallet deposit is ₦100.00."
                                    return@Button
                                }
                                if (cleanBvn != null && cleanBvn.length != 11) {
                                    localError = "BVN must be exactly 11 digits."
                                    return@Button
                                }
                                if (cleanNin != null && cleanNin.length != 11) {
                                    localError = "NIN must be exactly 11 digits."
                                    return@Button
                                }
                                if (parsedAmount == null && cleanBvn == null && cleanNin == null) {
                                    localError = "Enter a deposit amount (min ₦100) or an 11-digit BVN/NIN."
                                    return@Button
                                }

                                localError = null
                                viewModel.generateVirtualAccount(
                                    amountNgn = parsedAmount,
                                    bvn = cleanBvn,
                                    nin = cleanNin
                                )
                            },
                            enabled = !isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("fund_wallet_submit_button")
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generating Bank Account...", fontWeight = FontWeight.Bold, color = Color.Black)
                            } else {
                                Text("Generate Bank Account", fontWeight = FontWeight.Bold, color = Color.Black)
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun ReferralRewardsDialog(
    userProfile: UserProfile?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val referralCode = userProfile?.referralCode?.takeIf { it.isNotBlank() } ?: "RIMONT-REWARD"
    val earnings = userProfile?.referralEarnings ?: 0.0
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Done", color = Color.Black, fontWeight = FontWeight.Bold)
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
                        .background(Color(0xFFB388FF).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CardGiftcard,
                        contentDescription = null,
                        tint = Color(0xFFB388FF),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Referral & Cashback Rewards",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Invite friends to RimontPay with your personal referral code and earn instant rewards when they transact.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSurfaceVariant),
                    border = BorderStroke(1.dp, Color(0xFFB388FF).copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Your Referral Code",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = referralCode,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = Color(0xFFB388FF),
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(referralCode))
                                    copied = true
                                    Toast.makeText(context, "Referral code copied!", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color(0xFFB388FF).copy(alpha = 0.16f),
                                    contentColor = Color(0xFFB388FF)
                                ),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                    contentDescription = "Copy Referral Code",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (copied) "Copied!" else "Copy", fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                        Spacer(modifier = Modifier.height(10.dp))

                        ReceiptLineItem(
                            label = "Rewards Earned",
                            value = "₦${String.format(Locale.US, "%,.2f", earnings)}"
                        )
                        ReceiptLineItem(
                            label = "Airtime & Data",
                            value = "2% Cashback Eligible"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                Intent.EXTRA_TEXT,
                                "Join me on RimontPay for fast NGN transfers & VTU bills! Use my referral code: $referralCode"
                            )
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share RimontPay Referral"))
                    },
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share Referral Code", color = NeonCyan, fontWeight = FontWeight.Bold)
                }
            }
        }
    )
}

private data class DepositReceiptBreakdown(
    val grossDeposit: Double,
    val gatewayFee: Double,
    val netCredited: Double
)

private fun parseDepositReceiptBreakdown(transaction: TransactionItem): DepositReceiptBreakdown? {
    val isDeposit = transaction.type.equals("FUND_WALLET", ignoreCase = true) ||
        transaction.title.contains("Deposit", ignoreCase = true) ||
        transaction.reference.startsWith("FLW-DEP-", ignoreCase = true) ||
        transaction.reference.startsWith("RP-FLD-", ignoreCase = true)
    if (!isDeposit) return null

    val fullRegex = Regex(
        """Gross:\s*₦([\d,]+(?:\.\d{1,2})?)\s*•\s*Gateway Fee:\s*₦([\d,]+(?:\.\d{1,2})?)\s*•\s*Net Credited:\s*₦([\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    fullRegex.find(transaction.description)?.let { match ->
        val gross = match.groupValues[1].replace(",", "").toDoubleOrNull()
        val fee = match.groupValues[2].replace(",", "").toDoubleOrNull()
        val net = match.groupValues[3].replace(",", "").toDoubleOrNull()
        if (gross != null && fee != null && net != null) {
            return DepositReceiptBreakdown(grossDeposit = gross, gatewayFee = fee, netCredited = net)
        }
    }

    val narrationRegex = Regex(
        """Gross\s*₦([\d,]+(?:\.\d{1,2})?)\s*[•|]\s*(?:Gateway\s*)?Fee\s*₦([\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    val narrationMatch = narrationRegex.find(transaction.title) ?: narrationRegex.find(transaction.description)
    if (narrationMatch != null) {
        val gross = narrationMatch.groupValues[1].replace(",", "").toDoubleOrNull()
        val fee = narrationMatch.groupValues[2].replace(",", "").toDoubleOrNull()
        if (gross != null && fee != null) {
            return DepositReceiptBreakdown(
                grossDeposit = gross,
                gatewayFee = fee,
                netCredited = transaction.amount
            )
        }
    }

    return DepositReceiptBreakdown(
        grossDeposit = transaction.amount,
        gatewayFee = 0.0,
        netCredited = transaction.amount
    )
}

@Composable
private fun TransactionReceiptDialog(
    transaction: TransactionItem,
    onDismiss: () -> Unit
) {
    val dateFormatter = remember { SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.US) }
    val formattedDate = remember(transaction.timestamp) {
        if (transaction.timestamp > 0L) dateFormatter.format(Date(transaction.timestamp)) else "N/A"
    }
    val depositBreakdown = remember(transaction) {
        parseDepositReceiptBreakdown(transaction)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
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
                        imageVector = Icons.Default.Receipt,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Transaction Receipt",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = transaction.status,
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonEmerald
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                ReceiptLineItem("Title", transaction.title.ifBlank { transaction.type })
                if (depositBreakdown != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DarkSurfaceVariant),
                        border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .testTag("deposit_fee_breakdown_card")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            ReceiptLineItem(
                                "Gross Deposit",
                                "₦${String.format(Locale.US, "%,.2f", depositBreakdown.grossDeposit)}"
                            )
                            ReceiptLineItem(
                                "Gateway Fee Deducted",
                                if (depositBreakdown.gatewayFee > 0.0) {
                                    "-₦${String.format(Locale.US, "%,.2f", depositBreakdown.gatewayFee)}"
                                } else {
                                    "₦0.00"
                                }
                            )
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.1f),
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Net Credited",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NeonEmerald
                                )
                                Text(
                                    text = "₦${String.format(Locale.US, "%,.2f", depositBreakdown.netCredited)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = NeonEmerald
                                )
                            }
                        }
                    }
                    ReceiptLineItem("Type", "Wallet Deposit")
                } else {
                    ReceiptLineItem("Amount", "₦${String.format(Locale.US, "%,.2f", transaction.amount)}")
                    ReceiptLineItem("Type", transaction.type)
                }
                ReceiptLineItem("Reference", transaction.reference.ifBlank { transaction.id })
                ReceiptLineItem("Date", formattedDate)
                if (transaction.description.isNotBlank()) {
                    ReceiptLineItem("Details", transaction.description)
                }
                if (!transaction.token.isNullOrBlank()) {
                    ReceiptLineItem("Token", transaction.token)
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
