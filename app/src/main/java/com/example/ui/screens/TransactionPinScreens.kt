package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.security.TransactionPinValidator
import com.example.ui.PinOperationState
import com.example.ui.RimontViewModel
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkSurface
import com.example.ui.theme.DarkSurfaceVariant
import com.example.ui.theme.GlassySlate
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.VividCrimson
import kotlinx.coroutines.launch

@Composable
fun PinDotsIndicator(
    pinLength: Int,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        repeat(4) { index ->
            val filled = index < pinLength
            val borderColor = when {
                isError -> VividCrimson
                filled -> NeonEmerald
                else -> Color(0xFF2B385C)
            }
            val fillColor = when {
                isError && filled -> VividCrimson.copy(alpha = 0.16f)
                filled -> NeonEmerald.copy(alpha = 0.16f)
                else -> GlassySlate
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = 56.dp, height = 60.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(fillColor)
                    .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
            ) {
                if (filled) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(if (isError) VividCrimson else NeonEmerald)
                    )
                }
            }
        }
    }
}

@Composable
fun CustomPinKeypad(
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf(null, '0', '<')
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                row.forEach { key ->
                    when (key) {
                        null -> Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                        )
                        '<' -> Surface(
                            onClick = { if (enabled) onBackspace() },
                            enabled = enabled,
                            shape = RoundedCornerShape(16.dp),
                            color = GlassySlate,
                            border = BorderStroke(1.dp, Color(0xFF232D4B)),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .testTag("pin_keypad_backspace")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = "Backspace",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        else -> Surface(
                            onClick = { if (enabled) onDigit(key) },
                            enabled = enabled,
                            shape = RoundedCornerShape(16.dp),
                            color = GlassySlate,
                            border = BorderStroke(1.dp, Color(0xFF232D4B)),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .testTag("pin_keypad_digit_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = key.toString(),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreateTransactionPinScreen(
    viewModel: RimontViewModel,
    title: String = "Create 4-Digit Transaction PIN",
    subtitle: String = "Protect your RimontPay transfers and withdrawals with a strong 4-digit PIN.",
    allowSkip: Boolean = false,
    onSkip: (() -> Unit)? = null,
    onPinCreated: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pinOperationState by viewModel.pinOperationState.collectAsState()
    val isProcessing = pinOperationState is PinOperationState.Processing

    var step by remember { mutableIntStateOf(1) } // 1 = enter, 2 = confirm
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.resetPinOperationState()
    }

    LaunchedEffect(pinOperationState) {
        if (pinOperationState is PinOperationState.Success) {
            viewModel.resetPinOperationState()
            onPinCreated()
        }
    }

    BackHandler(enabled = step == 2 && !isProcessing) {
        step = 1
        confirmPin = ""
        firstPin = ""
        localError = null
        viewModel.resetPinOperationState()
    }

    val activePin = if (step == 1) firstPin else confirmPin
    val serverError = (pinOperationState as? PinOperationState.Error)?.message
    val displayError = localError ?: serverError

    fun handleDigit(digit: Char) {
        if (isProcessing) return
        localError = null
        viewModel.resetPinOperationState()

        if (step == 1) {
            if (firstPin.length < 4) {
                val next = firstPin + digit
                firstPin = next
                if (next.length == 4) {
                    when (val validation = TransactionPinValidator.validateNewPin(next)) {
                        is TransactionPinValidator.ValidationResult.Invalid -> {
                            localError = validation.message
                            firstPin = ""
                        }
                        is TransactionPinValidator.ValidationResult.Valid -> {
                            step = 2
                        }
                    }
                }
            }
        } else {
            if (confirmPin.length < 4) {
                val next = confirmPin + digit
                confirmPin = next
                if (next.length == 4 && next != firstPin) {
                    localError = "PINs do not match. Re-enter your 4-digit PIN."
                    confirmPin = ""
                }
            }
        }
    }

    fun handleBackspace() {
        if (isProcessing) return
        localError = null
        viewModel.resetPinOperationState()
        if (step == 1) {
            if (firstPin.isNotEmpty()) firstPin = firstPin.dropLast(1)
        } else {
            if (confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
        }
    }

    val isReadyToSave = step == 2 && confirmPin.length == 4 && confirmPin == firstPin

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground)
            .testTag("create_transaction_pin_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step == 2) {
                    IconButton(
                        onClick = {
                            step = 1
                            firstPin = ""
                            confirmPin = ""
                            localError = null
                            viewModel.resetPinOperationState()
                        },
                        enabled = !isProcessing
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Re-enter PIN",
                            tint = Color.White
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = NeonEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "Step $step of 2",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = NeonEmerald,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                if (allowSkip && onSkip != null) {
                    TextButton(
                        onClick = onSkip,
                        enabled = !isProcessing,
                        modifier = Modifier.testTag("skip_create_pin_button")
                    ) {
                        Text(
                            text = "Later",
                            color = Color.White.copy(alpha = 0.7f),
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(NeonEmerald.copy(alpha = 0.14f))
                        .border(1.5.dp, NeonEmerald.copy(alpha = 0.45f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Transaction PIN security",
                        tint = NeonEmerald,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = if (step == 1) title else "Confirm Your 4-Digit PIN",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = if (step == 1) {
                        subtitle
                    } else {
                        "Re-enter the same 4-digit PIN to confirm before saving."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = 0.68f)
                )

                Spacer(modifier = Modifier.height(24.dp))

                PinDotsIndicator(
                    pinLength = activePin.length,
                    isError = !displayError.isNullOrBlank()
                )

                Spacer(modifier = Modifier.height(16.dp))

                AnimatedVisibility(
                    visible = !displayError.isNullOrBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = VividCrimson.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "PIN error",
                                tint = VividCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = displayError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CustomPinKeypad(
                    onDigit = ::handleDigit,
                    onBackspace = ::handleBackspace,
                    enabled = !isProcessing
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (isReadyToSave) {
                            viewModel.createTransactionPin(confirmPin)
                        }
                    },
                    enabled = isReadyToSave && !isProcessing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonEmerald,
                        disabledContainerColor = DarkSurfaceVariant
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("save_transaction_pin_button")
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Text(
                            text = "Save PIN",
                            fontWeight = FontWeight.Bold,
                            color = if (isReadyToSave) Color.Black else Color.White.copy(alpha = 0.45f),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTransactionPinBottomSheet(
    viewModel: RimontViewModel,
    onPinCreated: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pinOperationState by viewModel.pinOperationState.collectAsState()
    val isProcessing = pinOperationState is PinOperationState.Processing

    var step by remember { mutableIntStateOf(1) }
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.resetPinOperationState()
    }

    LaunchedEffect(pinOperationState) {
        if (pinOperationState is PinOperationState.Success) {
            viewModel.resetPinOperationState()
            onPinCreated()
        }
    }

    val activePin = if (step == 1) firstPin else confirmPin
    val serverError = (pinOperationState as? PinOperationState.Error)?.message
    val displayError = localError ?: serverError
    val isReadyToSave = step == 2 && confirmPin.length == 4 && confirmPin == firstPin

    ModalBottomSheet(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        sheetState = sheetState,
        containerColor = DarkSurface,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step == 2) {
                    IconButton(
                        onClick = {
                            step = 1
                            firstPin = ""
                            confirmPin = ""
                            localError = null
                            viewModel.resetPinOperationState()
                        },
                        enabled = !isProcessing
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
                Text(
                    text = if (step == 1) "Create Transaction PIN" else "Confirm Transaction PIN",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                IconButton(onClick = { if (!isProcessing) onDismiss() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White.copy(alpha = 0.7f))
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (step == 1) {
                    "Create a 4-digit Transaction PIN before making transfers."
                } else {
                    "Re-enter your 4-digit PIN to confirm."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))

            PinDotsIndicator(
                pinLength = activePin.length,
                isError = !displayError.isNullOrBlank()
            )

            if (!displayError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = displayError,
                    style = MaterialTheme.typography.bodySmall,
                    color = VividCrimson,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            CustomPinKeypad(
                onDigit = { digit ->
                    if (isProcessing) return@CustomPinKeypad
                    localError = null
                    viewModel.resetPinOperationState()
                    if (step == 1) {
                        if (firstPin.length < 4) {
                            val next = firstPin + digit
                            firstPin = next
                            if (next.length == 4) {
                                when (val validation = TransactionPinValidator.validateNewPin(next)) {
                                    is TransactionPinValidator.ValidationResult.Invalid -> {
                                        localError = validation.message
                                        firstPin = ""
                                    }
                                    is TransactionPinValidator.ValidationResult.Valid -> {
                                        step = 2
                                    }
                                }
                            }
                        }
                    } else if (confirmPin.length < 4) {
                        val next = confirmPin + digit
                        confirmPin = next
                        if (next.length == 4 && next != firstPin) {
                            localError = "PINs do not match. Re-enter your 4-digit PIN."
                            confirmPin = ""
                        }
                    }
                },
                onBackspace = {
                    if (isProcessing) return@CustomPinKeypad
                    localError = null
                    viewModel.resetPinOperationState()
                    if (step == 1 && firstPin.isNotEmpty()) firstPin = firstPin.dropLast(1)
                    if (step == 2 && confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
                },
                enabled = !isProcessing
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (isReadyToSave) {
                        viewModel.createTransactionPin(confirmPin)
                    }
                },
                enabled = isReadyToSave && !isProcessing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonEmerald,
                    disabledContainerColor = DarkSurfaceVariant
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("missing_pin_save_button")
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = "Save PIN",
                        fontWeight = FontWeight.Bold,
                        color = if (isReadyToSave) Color.Black else Color.White.copy(alpha = 0.45f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangeTransactionPinSheet(
    viewModel: RimontViewModel,
    onSuccess: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val pinOperationState by viewModel.pinOperationState.collectAsState()

    var step by remember { mutableIntStateOf(1) } // 1 = current PIN, 2 = new PIN, 3 = confirm new PIN
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isVerifyingCurrent by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val isBusy = isVerifyingCurrent || pinOperationState is PinOperationState.Processing

    LaunchedEffect(Unit) {
        viewModel.resetPinOperationState()
    }

    LaunchedEffect(pinOperationState) {
        val state = pinOperationState
        if (state is PinOperationState.Success) {
            viewModel.resetPinOperationState()
            onSuccess(state.message)
        }
    }

    val activePin = when (step) {
        1 -> currentPin
        2 -> newPin
        else -> confirmPin
    }
    val serverError = (pinOperationState as? PinOperationState.Error)?.message
    val displayError = localError ?: serverError
    val isReadyToUpdate = step == 3 && confirmPin.length == 4 && confirmPin == newPin

    ModalBottomSheet(
        onDismissRequest = { if (!isBusy) onDismiss() },
        sheetState = sheetState,
        containerColor = DarkSurface,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .testTag("change_transaction_pin_sheet"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step > 1) {
                    IconButton(
                        onClick = {
                            if (step == 3) {
                                step = 2
                                confirmPin = ""
                            } else {
                                step = 1
                                currentPin = ""
                                newPin = ""
                            }
                            localError = null
                            viewModel.resetPinOperationState()
                        },
                        enabled = !isBusy
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when (step) {
                            1 -> "Enter Current PIN"
                            2 -> "Enter New PIN"
                            else -> "Confirm New PIN"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Step $step of 3",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan
                    )
                }

                IconButton(onClick = { if (!isBusy) onDismiss() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White.copy(alpha = 0.7f))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = when (step) {
                    1 -> "Verify your current 4-digit Transaction PIN to continue."
                    2 -> "Choose a strong new 4-digit PIN (avoid sequences like 1234)."
                    else -> "Re-enter your new 4-digit Transaction PIN."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(18.dp))

            PinDotsIndicator(
                pinLength = activePin.length,
                isError = !displayError.isNullOrBlank()
            )

            if (isVerifyingCurrent) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = NeonEmerald,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Verifying current PIN...",
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonEmerald
                    )
                }
            }

            if (!displayError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = displayError,
                    style = MaterialTheme.typography.bodySmall,
                    color = VividCrimson,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            CustomPinKeypad(
                onDigit = { digit ->
                    if (isBusy) return@CustomPinKeypad
                    localError = null
                    viewModel.resetPinOperationState()

                    when (step) {
                        1 -> if (currentPin.length < 4) {
                            val next = currentPin + digit
                            currentPin = next
                            if (next.length == 4) {
                                isVerifyingCurrent = true
                                scope.launch {
                                    val result = viewModel.verifyTransactionPinWithResult(next)
                                    isVerifyingCurrent = false
                                    result.fold(
                                        onSuccess = { valid ->
                                            if (valid) {
                                                step = 2
                                            } else {
                                                localError = "Current 4-digit PIN is incorrect."
                                                currentPin = ""
                                            }
                                        },
                                        onFailure = { err ->
                                            localError = err.message ?: "Unable to verify current PIN."
                                            currentPin = ""
                                        }
                                    )
                                }
                            }
                        }
                        2 -> if (newPin.length < 4) {
                            val next = newPin + digit
                            newPin = next
                            if (next.length == 4) {
                                if (next == currentPin) {
                                    localError = "New PIN must differ from your current PIN."
                                    newPin = ""
                                } else {
                                    when (val validation = TransactionPinValidator.validateNewPin(next)) {
                                        is TransactionPinValidator.ValidationResult.Invalid -> {
                                            localError = validation.message
                                            newPin = ""
                                        }
                                        is TransactionPinValidator.ValidationResult.Valid -> {
                                            step = 3
                                        }
                                    }
                                }
                            }
                        }
                        else -> if (confirmPin.length < 4) {
                            val next = confirmPin + digit
                            confirmPin = next
                            if (next.length == 4 && next != newPin) {
                                localError = "New PINs do not match. Please try again."
                                confirmPin = ""
                            }
                        }
                    }
                },
                onBackspace = {
                    if (isBusy) return@CustomPinKeypad
                    localError = null
                    viewModel.resetPinOperationState()
                    when (step) {
                        1 -> if (currentPin.isNotEmpty()) currentPin = currentPin.dropLast(1)
                        2 -> if (newPin.isNotEmpty()) newPin = newPin.dropLast(1)
                        else -> if (confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
                    }
                },
                enabled = !isBusy
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (isReadyToUpdate) {
                        viewModel.changeTransactionPin(currentPin, newPin)
                    }
                },
                enabled = isReadyToUpdate && !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonEmerald,
                    disabledContainerColor = DarkSurfaceVariant
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("update_transaction_pin_button")
            ) {
                if (pinOperationState is PinOperationState.Processing) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = "Update PIN",
                        fontWeight = FontWeight.Bold,
                        color = if (isReadyToUpdate) Color.Black else Color.White.copy(alpha = 0.45f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerifyTransactionPinSheet(
    viewModel: RimontViewModel,
    amountNgn: Double,
    recipientLabel: String,
    onPinVerified: () -> Unit,
    onPinNotSet: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun submitPin(candidate: String) {
        if (candidate.length != 4 || isVerifying) return
        isVerifying = true
        errorMessage = null
        scope.launch {
            val result = viewModel.verifyTransactionPinWithResult(candidate)
            isVerifying = false
            result.fold(
                onSuccess = { valid ->
                    if (valid) {
                        pin = ""
                        onPinVerified()
                    } else {
                        errorMessage = "Incorrect 4-digit PIN. Please try again."
                        pin = ""
                    }
                },
                onFailure = { err ->
                    val msg = err.message ?: "Unable to verify PIN."
                    if (msg.contains("No transaction PIN is set", ignoreCase = true) ||
                        msg.contains("PIN_NOT_SET", ignoreCase = true)
                    ) {
                        pin = ""
                        onPinNotSet()
                    } else {
                        errorMessage = msg
                        pin = ""
                    }
                }
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isVerifying) onDismiss() },
        sheetState = sheetState,
        containerColor = DarkSurface,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .testTag("verify_transaction_pin_sheet"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = NeonEmerald, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Enter Transaction PIN",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                IconButton(onClick = { if (!isVerifying) onDismiss() }) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White.copy(alpha = 0.7f))
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Authorize ₦${String.format(java.util.Locale.US, "%,.2f", amountNgn)} to $recipientLabel",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))

            PinDotsIndicator(
                pinLength = pin.length,
                isError = !errorMessage.isNullOrBlank()
            )

            if (isVerifying) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = NeonEmerald,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Verifying 4-digit PIN...",
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonEmerald
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = VividCrimson,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            CustomPinKeypad(
                onDigit = { digit ->
                    if (isVerifying) return@CustomPinKeypad
                    errorMessage = null
                    if (pin.length < 4) {
                        val next = pin + digit
                        pin = next
                        if (next.length == 4) {
                            submitPin(next)
                        }
                    }
                },
                onBackspace = {
                    if (isVerifying) return@CustomPinKeypad
                    errorMessage = null
                    if (pin.isNotEmpty()) pin = pin.dropLast(1)
                },
                enabled = !isVerifying
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
