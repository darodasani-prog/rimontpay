package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.whenResumed
import com.example.R
import com.example.security.BiometricHardwareStatus
import com.example.security.BiometricHelper
import com.example.security.PasskeyHelper
import com.example.security.PasskeyHelper.findActivity
import com.example.security.findFragmentActivity
import com.example.security.session.SavedAccountProfile
import com.example.ui.RimontViewModel
import com.example.ui.theme.GlassySlate
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.VividCrimson

/**
 * OPay-style Session Lock & Quick Re-Login screen displayed when the app is minimized
 * or cold-started with an active or saved user profile.
 *
 * Allows instant unlocking via:
 * 1. Fingerprint / BiometricPrompt (when active/refreshable session is present)
 * 2. Biometric Passkey (via Jetpack Credential Manager)
 * 3. Password-only entry (without re-entering email)
 *
 * Also exposes Switch Account / Sign Out links to clear the saved session completely.
 */
@Composable
fun QuickReLoginScreen(
    viewModel: RimontViewModel,
    savedAccount: SavedAccountProfile?,
    onSwitchAccountOrSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    val fragmentActivity = remember(context) { context.findFragmentActivity() }

    val isUnlocking by viewModel.isUnlocking.collectAsState()
    val lockScreenError by viewModel.lockScreenError.collectAsState()
    val fingerprintLoginEnabled by viewModel.fingerprintLoginEnabled.collectAsState()

    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var hasAutoPromptedFingerprint by remember { mutableStateOf(false) }

    val biometricStatus = remember(context) { BiometricHelper.checkBiometricStatus(context) }
    val canShowBiometricButton = fingerprintLoginEnabled &&
        biometricStatus != BiometricHardwareStatus.UNSUPPORTED &&
        viewModel.hasActiveOrRefreshableSession
    val canAutoPromptBiometric = fingerprintLoginEnabled &&
        biometricStatus == BiometricHardwareStatus.AVAILABLE &&
        fragmentActivity != null &&
        viewModel.hasActiveOrRefreshableSession
    val accountEmail = savedAccount?.email?.trim().orEmpty()
    val displayName = savedAccount?.displayName ?: "RimontPay User"
    val firstName = displayName.substringBefore(" ").ifBlank { displayName }
    val identifierText = savedAccount?.primaryIdentifier.orEmpty()
    val avatarInitials = savedAccount?.resolvedInitials ?: "RP"

    // Prevent hardware Back from dismissing the session lock overlay
    BackHandler(enabled = true) {
        activity?.moveTaskToBack(true)
    }

    val triggerBiometricPrompt = {
        if (!isUnlocking) {
            val host = fragmentActivity ?: context.findFragmentActivity()
            if (host == null) {
                val msg = "Unable to open fingerprint prompt: host screen is not a FragmentActivity (${context::class.java.simpleName})."
                viewModel.reportLockScreenError(msg)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            } else {
                when (BiometricHelper.checkBiometricStatus(context)) {
                    BiometricHardwareStatus.NONE_ENROLLED -> {
                        val msg = "No fingerprint enrolled on this device. Enroll one in Android Settings or enter your password."
                        viewModel.reportLockScreenError(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                    BiometricHardwareStatus.HARDWARE_UNAVAILABLE -> {
                        val msg = "Fingerprint sensor is currently unavailable. Please unlock with your password."
                        viewModel.reportLockScreenError(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                    BiometricHardwareStatus.UNSUPPORTED -> {
                        val msg = "Fingerprint authentication is not supported on this device. Please unlock with your password."
                        viewModel.reportLockScreenError(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                    BiometricHardwareStatus.AVAILABLE -> {
                        viewModel.clearLockScreenError()
                        BiometricHelper.showStrongBiometricPrompt(
                            activity = host,
                            title = "Unlock RimontPay",
                            subtitle = "Scan your fingerprint to continue as $firstName",
                            negativeButtonText = "Use Password Instead",
                            onSuccess = {
                                viewModel.unlockWithBiometricSuccess()
                            },
                            onError = { errorCode, errString ->
                                val isUserCancellation =
                                    errorCode == androidx.biometric.BiometricPrompt.ERROR_USER_CANCELED ||
                                        errorCode == androidx.biometric.BiometricPrompt.ERROR_CANCELED ||
                                        errorCode == androidx.biometric.BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                                        errString.contains("cancel", ignoreCase = true) ||
                                        errString.contains("negative", ignoreCase = true)
                                if (!isUserCancellation) {
                                    val readable = errString.toString().ifBlank { "Fingerprint authentication failed." }
                                    val msg = if (errorCode > 0) "Fingerprint error ($errorCode): $readable" else readable
                                    viewModel.reportLockScreenError(msg)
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
                }
            }
        }
    }

    LaunchedEffect(canAutoPromptBiometric) {
        if (canAutoPromptBiometric && !hasAutoPromptedFingerprint) {
            hasAutoPromptedFingerprint = true
            lifecycleOwner.lifecycle.whenResumed {
                triggerBiometricPrompt()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("quick_relogin_screen")
    ) {
        // Subtle radial fintech glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(NeonEmerald.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(size.width / 2f, 0f),
                            radius = size.width * 1.1f
                        ),
                        radius = size.width * 1.1f,
                        center = Offset(size.width / 2f, 0f)
                    )
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: RimontPay mark + Session Locked pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.img_rimont_startup_logo_1789393396870),
                        contentDescription = "RimontPay Logo",
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, NeonEmerald.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "RimontPay",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = NeonEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Session Locked",
                            tint = NeonEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Locked",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = NeonEmerald
                        )
                    }
                }
            }

            // Main center card
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // Avatar badge with verified shield
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(96.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        NeonEmerald.copy(alpha = 0.22f),
                                        NeonCyan.copy(alpha = 0.16f)
                                    )
                                )
                            )
                            .border(
                                width = 2.dp,
                                brush = Brush.linearGradient(listOf(NeonEmerald, NeonCyan)),
                                shape = CircleShape
                            )
                    ) {
                        Text(
                            text = avatarInitials,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = NeonEmerald
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(NeonEmerald)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = "Verified saved account",
                            tint = Color.Black,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Welcome back, $firstName",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("lock_display_name")
                )

                if (identifierText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = GlassySlate,
                        border = BorderStroke(1.dp, Color(0xFF232D4B))
                    ) {
                        Text(
                            text = identifierText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .testTag("lock_account_identifier")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                AnimatedVisibility(visible = !lockScreenError.isNullOrBlank()) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = VividCrimson.copy(alpha = 0.14f)
                        ),
                        border = BorderStroke(1.dp, VividCrimson.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                            .testTag("lock_error_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Unlock error",
                                tint = VividCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = lockScreenError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }

                if (accountEmail.isNotBlank()) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            if (!lockScreenError.isNullOrBlank()) {
                                viewModel.clearLockScreenError()
                            }
                        },
                        label = { Text("Enter Password") },
                        placeholder = { Text("Enter your password to unlock") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (password.isNotBlank() && !isUnlocking) {
                                    viewModel.unlockWithPassword(password)
                                }
                            }
                        ),
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = NeonEmerald
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonEmerald,
                            focusedLabelColor = NeonEmerald
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lock_password_input")
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { viewModel.unlockWithPassword(password) },
                        enabled = password.isNotBlank() && !isUnlocking,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonEmerald,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("lock_unlock_password_button")
                    ) {
                        if (isUnlocking) {
                            CircularProgressIndicator(
                                color = Color.Black,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Text(
                                text = "Unlock",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.14f)
                        )
                        Text(
                            text = "OR UNLOCK INSTANTLY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.14f)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Fingerprint / BiometricPrompt unlock when active/refreshable session & device biometric exist
                if (canShowBiometricButton) {
                    OutlinedButton(
                        onClick = triggerBiometricPrompt,
                        enabled = !isUnlocking,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.2.dp, NeonEmerald.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = NeonEmerald.copy(alpha = 0.12f),
                            contentColor = NeonEmerald
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("lock_biometric_unlock_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = "Unlock with fingerprint",
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Unlock with Fingerprint",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Passkey unlock via Credential Manager
                OutlinedButton(
                    onClick = {
                        viewModel.unlockWithPasskey { optionsJson ->
                            PasskeyHelper.signInWithPasskey(context, optionsJson)
                        }
                    },
                    enabled = !isUnlocking,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        if (canShowBiometricButton) Color(0xFF2B385C) else NeonEmerald.copy(alpha = 0.7f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (canShowBiometricButton) GlassySlate else NeonEmerald.copy(alpha = 0.12f),
                        contentColor = if (canShowBiometricButton) MaterialTheme.colorScheme.onBackground else NeonEmerald
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("lock_passkey_unlock_button")
                ) {
                    Icon(
                        imageVector = if (canShowBiometricButton) Icons.Default.Key else Icons.Default.Fingerprint,
                        contentDescription = "Unlock with Passkey",
                        tint = NeonEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Unlock with Passkey",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Bottom Switch Account / Sign Out actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        password = ""
                        onSwitchAccountOrSignOut()
                    },
                    enabled = !isUnlocking,
                    modifier = Modifier.testTag("lock_switch_account_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "Switch Account",
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Switch Account",
                        color = NeonCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = "•",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)
                )

                TextButton(
                    onClick = {
                        password = ""
                        onSwitchAccountOrSignOut()
                    },
                    enabled = !isUnlocking,
                    modifier = Modifier.testTag("lock_sign_out_button")
                ) {
                    Text(
                        text = "Sign Out",
                        color = VividCrimson,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
