package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.whenResumed
import com.example.data.repository.NigerianBankOption
import com.example.security.BiometricHardwareStatus
import com.example.security.BiometricHelper
import com.example.security.findFragmentActivity
import com.example.ui.BankNameResolutionState
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.GlassySlate
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.VividCrimson
import com.example.util.NubanPredictor
import java.util.Locale

private val BankBadgePalette = listOf(
    Color(0xFF00E676),
    Color(0xFF00E5FF),
    Color(0xFF7C4DFF),
    Color(0xFFFFB300),
    Color(0xFF26A69A),
    Color(0xFFEC407A),
    Color(0xFF42A5F5)
)

@Composable
fun BankMonogramBadge(
    bankName: String,
    bankCode: String,
    sizeDp: Int = 38
) {
    val accent = remember(bankCode, bankName) {
        val index = kotlin.math.abs((bankCode + bankName).hashCode()) % BankBadgePalette.size
        BankBadgePalette[index]
    }
    val initials = remember(bankName) {
        val words = bankName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        when {
            words.size >= 2 -> "${words[0].first().uppercaseChar()}${words[1].first().uppercaseChar()}"
            words.size == 1 -> words[0].take(2).uppercase()
            else -> "BK"
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
    ) {
        Text(
            text = initials,
            color = accent,
            fontWeight = FontWeight.ExtraBold,
            fontSize = (sizeDp * 0.34f).sp
        )
    }
}

@Composable
fun BankSelectorCard(
    selectedBank: NigerianBankOption?,
    isLoadingBanks: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = GlassySlate,
        border = BorderStroke(
            width = 1.dp,
            color = if (selectedBank != null) NeonEmerald.copy(alpha = 0.45f) else Color(0xFF273452)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("transfer_bank_selector")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedBank != null) {
                BankMonogramBadge(bankName = selectedBank.name, bankCode = selectedBank.code, sizeDp = 40)
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(NeonEmerald.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountBalance,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Destination Bank",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.58f)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = selectedBank?.name ?: "Select Nigerian Bank",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (selectedBank != null) {
                    Text(
                        text = "CBN Code: ${selectedBank.code}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan.copy(alpha = 0.85f)
                    )
                }
            }

            if (isLoadingBanks) {
                CircularProgressIndicator(
                    color = NeonEmerald,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(end = 4.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Choose bank",
                    tint = Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
fun RecommendedBanksSection(
    recommendedBanks: List<NigerianBankOption>,
    selectedBank: NigerianBankOption?,
    onSelectBank: (NigerianBankOption) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = recommendedBanks.isNotEmpty(),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = NeonEmerald,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Recommended Banks",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = NeonEmerald.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = "NUBAN Match",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonEmerald,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                recommendedBanks.forEach { bank ->
                    val isSelected = selectedBank?.code == bank.code
                    Surface(
                        onClick = { onSelectBank(bank) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) NeonEmerald.copy(alpha = 0.16f) else DarkSurfaceVariant,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) NeonEmerald else Color(0xFF283454)
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("transfer_recommended_bank_chip_${bank.code}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            BankMonogramBadge(
                                bankName = bank.name,
                                bankCode = bank.code,
                                sizeDp = 28
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = bank.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) NeonEmerald else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BankAccountVerificationCard(
    resolutionState: BankNameResolutionState,
    selectedBank: NigerianBankOption?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = resolutionState !is BankNameResolutionState.Idle,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        when (resolutionState) {
            is BankNameResolutionState.Idle -> Unit
            is BankNameResolutionState.Resolving -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = GlassySlate,
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transfer_resolving_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = NeonCyan,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Verifying Account Name...",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "Checking ${selectedBank?.name ?: "destination bank"} via NIBSS",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }

            is BankNameResolutionState.Verified -> {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = NeonEmerald.copy(alpha = 0.12f)
                    ),
                    border = BorderStroke(1.2.dp, NeonEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transfer_verified_account_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(NeonEmerald.copy(alpha = 0.2f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = "Account verified",
                                tint = NeonEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ACCOUNT VERIFIED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = NeonEmerald,
                                letterSpacing = 0.8.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = resolutionState.accountName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                modifier = Modifier.testTag("transfer_verified_account_name")
                            )
                            Text(
                                text = "${selectedBank?.name.orEmpty()} • ${resolutionState.accountNumber}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }

            is BankNameResolutionState.Error -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VividCrimson.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transfer_resolve_error_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Verification failed",
                            tint = VividCrimson
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = resolutionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRetry) {
                            Text("Retry", color = NeonEmerald, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankPickerBottomSheet(
    banks: List<NigerianBankOption>,
    selectedBank: NigerianBankOption?,
    isLoadingBanks: Boolean,
    onRefresh: () -> Unit,
    onSelectBank: (NigerianBankOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    val popularBanks = remember(banks) { NubanPredictor.popularBanks(banks, limit = 8) }
    val filteredBanks = remember(banks, searchQuery) {
        val query = searchQuery.trim().lowercase()
        if (query.isBlank()) {
            banks
        } else {
            banks.filter {
                it.name.lowercase().contains(query) || it.code.lowercase().contains(query)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DarkSurface,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Select Bank",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "${banks.size} Nigerian banks & fintechs",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onRefresh, enabled = !isLoadingBanks) {
                        if (isLoadingBanks) {
                            CircularProgressIndicator(
                                color = NeonEmerald,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh bank list",
                                tint = NeonEmerald
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close bank picker",
                            tint = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search bank name or CBN code (e.g. OPay, 058)") },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = NeonEmerald)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = Color.White.copy(alpha = 0.6f)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonEmerald,
                    unfocusedBorderColor = Color(0xFF283454),
                    focusedContainerColor = GlassySlate,
                    unfocusedContainerColor = GlassySlate
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transfer_bank_search_input")
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (searchQuery.isBlank() && popularBanks.isNotEmpty()) {
                Text(
                    text = "Popular Banks",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = NeonEmerald
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    popularBanks.forEach { bank ->
                        val isSelected = selectedBank?.code == bank.code
                        Surface(
                            onClick = { onSelectBank(bank) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) NeonEmerald.copy(alpha = 0.16f) else GlassySlate,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) NeonEmerald else Color(0xFF283454)
                            ),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                BankMonogramBadge(
                                    bankName = bank.name,
                                    bankCode = bank.code,
                                    sizeDp = 26
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = bank.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) NeonEmerald else Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "All Banks",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.7f)
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (filteredBanks.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.AccountBalance,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No matching bank found",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Text(
                            text = "Try searching another bank name or CBN code",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.55f)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredBanks, key = { "${it.code}_${it.name}" }) { bank ->
                        val isSelected = selectedBank?.code == bank.code
                        Surface(
                            onClick = { onSelectBank(bank) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) NeonEmerald.copy(alpha = 0.14f) else GlassySlate,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) NeonEmerald.copy(alpha = 0.6f) else Color.Transparent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bank_picker_item_${bank.code}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BankMonogramBadge(
                                    bankName = bank.name,
                                    bankCode = bank.code,
                                    sizeDp = 38
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bank.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Code: ${bank.code}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.55f)
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected bank",
                                        tint = NeonEmerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferConfirmationBottomSheet(
    recipientName: String,
    bankName: String,
    accountNumber: String,
    amountNgn: Double,
    narration: String,
    fingerprintTransferEnabled: Boolean,
    onBiometricAuthorized: () -> Unit,
    onUsePinInstead: () -> Unit,
    onDismiss: () -> Unit,
    sheetTitle: String = "Confirm Bank Transfer",
    biometricTitle: String = "Authorize Bank Transfer",
    destinationLabel: String = "Bank",
    accountLabel: String = "Account Number",
    feeNgn: Double = 0.0,
    feeLabel: String = ""
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val fragmentActivity = remember(context) { context.findFragmentActivity() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val totalDebitNgn = remember(amountNgn, feeNgn) { amountNgn + feeNgn }
    val formattedAmount = remember(amountNgn) {
        "₦${String.format(Locale.US, "%,.2f", amountNgn)}"
    }
    val formattedFee = remember(feeNgn, feeLabel) {
        when {
            feeLabel.isNotBlank() -> feeLabel
            feeNgn <= 0.0 -> "₦0.00 (Free)"
            else -> "₦${String.format(Locale.US, "%,.2f", feeNgn)}"
        }
    }
    val formattedTotalDebit = remember(totalDebitNgn) {
        "₦${String.format(Locale.US, "%,.2f", totalDebitNgn)}"
    }
    val biometricStatus = remember(context) { BiometricHelper.checkBiometricStatus(context) }
    val showFingerprintFlow = fingerprintTransferEnabled && biometricStatus != BiometricHardwareStatus.UNSUPPORTED
    val autoLaunchFingerprintFlow = fingerprintTransferEnabled &&
        biometricStatus == BiometricHardwareStatus.AVAILABLE &&
        fragmentActivity != null
    var biometricStatusMessage by remember { mutableStateOf<String?>(null) }

    fun launchFingerprintPrompt() {
        val host = fragmentActivity ?: context.findFragmentActivity()
        if (host == null) {
            val msg = "Unable to open fingerprint prompt: host screen is not a FragmentActivity (${context::class.java.simpleName}). Use your 4-digit PIN instead."
            biometricStatusMessage = msg
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            return
        }
        when (BiometricHelper.checkBiometricStatus(context)) {
            BiometricHardwareStatus.NONE_ENROLLED -> {
                val msg = "No fingerprint enrolled on this device. Please use your 4-digit PIN instead."
                biometricStatusMessage = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                return
            }
            BiometricHardwareStatus.HARDWARE_UNAVAILABLE -> {
                val msg = "Fingerprint sensor is currently unavailable. Please use your 4-digit PIN instead."
                biometricStatusMessage = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                return
            }
            BiometricHardwareStatus.UNSUPPORTED -> {
                val msg = "Fingerprint authentication is not supported on this device. Use your 4-digit PIN instead."
                biometricStatusMessage = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                return
            }
            BiometricHardwareStatus.AVAILABLE -> Unit
        }
        biometricStatusMessage = null
        val promptAmount = if (feeNgn > 0.0) "$formattedTotalDebit ($formattedAmount + $formattedFee fee)" else formattedAmount
        BiometricHelper.showStrongBiometricPrompt(
            activity = host,
            title = biometricTitle,
            subtitle = "Confirm $promptAmount transfer to $recipientName",
            negativeButtonText = "Use 4-Digit PIN Instead",
            onSuccess = {
                biometricStatusMessage = null
                onBiometricAuthorized()
            },
            onError = { errorCode, errString ->
                if (errorCode == androidx.biometric.BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                    onUsePinInstead()
                } else if (errorCode != androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != androidx.biometric.BiometricPrompt.ERROR_CANCELED
                ) {
                    val readable = errString.toString().ifBlank {
                        "Fingerprint verification unavailable. Use your 4-digit PIN instead."
                    }
                    val msg = if (errorCode > 0) "Fingerprint error ($errorCode): $readable" else readable
                    biometricStatusMessage = msg
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            },
            onFailed = {
                biometricStatusMessage = "Fingerprint not recognized. Try again or use your 4-digit PIN."
            }
        )
    }

    LaunchedEffect(autoLaunchFingerprintFlow) {
        if (autoLaunchFingerprintFlow) {
            lifecycleOwner.lifecycle.whenResumed {
                launchFingerprintPrompt()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DarkSurface,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = sheetTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.85f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = formattedAmount,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                color = NeonEmerald
            )
            if (feeNgn > 0.0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Total Debit: $formattedTotalDebit ($formattedAmount + $formattedFee fee)",
                    style = MaterialTheme.typography.labelMedium,
                    color = NeonCyan
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GlassySlate,
                border = BorderStroke(1.dp, Color(0xFF273452)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ConfirmationDetailRow(label = "Recipient Name", value = recipientName, highlight = true)
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    ConfirmationDetailRow(label = destinationLabel, value = bankName)
                    ConfirmationDetailRow(label = accountLabel, value = accountNumber)
                    if (narration.isNotBlank()) {
                        ConfirmationDetailRow(label = "Narration", value = narration)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    ConfirmationDetailRow(label = "Transfer Amount", value = formattedAmount)
                    ConfirmationDetailRow(label = "Transfer Fee", value = formattedFee)
                    ConfirmationDetailRow(
                        label = "Total Debit",
                        value = formattedTotalDebit,
                        highlight = true
                    )
                }
            }

            if (!biometricStatusMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = VividCrimson.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = biometricStatusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            if (showFingerprintFlow) {
                Button(
                    onClick = ::launchFingerprintPrompt,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("transfer_confirm_fingerprint_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = "Authorize with Fingerprint",
                        tint = Color.Black,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Authorize with Fingerprint",
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onUsePinInstead,
                    border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("transfer_use_pin_instead_button")
                ) {
                    Text(
                        text = "Use 4-Digit PIN Instead",
                        fontWeight = FontWeight.SemiBold,
                        color = NeonEmerald
                    )
                }
            } else {
                Button(
                    onClick = onUsePinInstead,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("transfer_confirm_proceed_button")
                ) {
                    Text(
                        text = "Confirm & Enter PIN",
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onDismiss,
                border = BorderStroke(1.dp, Color(0xFF2E3B5E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Edit Details", color = Color.White.copy(alpha = 0.85f))
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ConfirmationDetailRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            color = if (highlight) NeonEmerald else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
