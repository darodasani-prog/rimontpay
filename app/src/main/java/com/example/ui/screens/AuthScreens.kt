package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.VisualTransformation
import com.example.data.repository.SupabaseAuthErrorCode
import com.example.data.repository.SupabaseAuthRepository
import com.example.security.PasskeyHelper
import com.example.ui.RimontViewModel
import com.example.ui.AuthState
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    onNavigateToAuth: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    
    val onboardingData = listOf(
        OnboardingPageData(
            title = "Empowering Your Finances",
            description = "Experience premium, lightning-fast bills payment, data bundles, and airtime with 2% instant cashback on every transaction.",
            icon = Icons.Default.FlashOn,
            accentColor = NeonEmerald
        ),
        OnboardingPageData(
            title = "Seamless Money Transfers",
            description = "Send money to friends or any bank instantly. Generate custom QR codes to request payments with zero fees.",
            icon = Icons.Default.SwapHoriz,
            accentColor = NeonCyan
        ),
        OnboardingPageData(
            title = "Secure & Smart Wealth",
            description = "Protect your funds with advanced biometric security, virtual account binding, and fully audit-logged transactions.",
            icon = Icons.Default.Shield,
            accentColor = LuxuryGold
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Aesthetic Top Background Glow
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(350.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                onboardingData[pagerState.currentPage].accentColor.copy(alpha = 0.15f),
                                Color.Transparent
                            ),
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
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header Brand
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_rimont_startup_logo_1789393396870),
                    contentDescription = "Rimont Logo",
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.5.dp, NeonEmerald.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "RimontPay",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    letterSpacing = 1.sp
                )
            }

            // Pager Section
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val data = onboardingData[page]
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    // Pulsing animated icon wrapper
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(140.dp)
                            .background(
                                color = data.accentColor.copy(alpha = 0.1f),
                                shape = RoundedCornerShape(32.dp)
                            )
                    ) {
                        Icon(
                            imageVector = data.icon,
                            contentDescription = null,
                            tint = data.accentColor,
                            modifier = Modifier.size(64.dp)
                        )
                    }
                    
                    Spacer(modifier = Modifier.height(36.dp))
                    
                    Text(
                        text = data.title,
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text(
                        text = data.description,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                        lineHeight = 24.sp
                    )
                }
            }

            // Controls: Indicators and Next buttons
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Page Indicator Dots
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 32.dp)
                ) {
                    repeat(3) { index ->
                        val active = pagerState.currentPage == index
                        val width by animateDpAsState(
                            targetValue = if (active) 24.dp else 8.dp,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(8.dp)
                                .width(width)
                                .clip(CircleShape)
                                .background(
                                    if (active) onboardingData[pagerState.currentPage].accentColor
                                    else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f)
                                )
                        )
                    }
                }

                // CTA Button
                Button(
                    onClick = {
                        if (pagerState.currentPage < 2) {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        } else {
                            onNavigateToAuth()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = onboardingData[pagerState.currentPage].accentColor,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("onboarding_next_button")
                ) {
                    Text(
                        text = if (pagerState.currentPage == 2) "Get Started" else "Next",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.Black,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

data class OnboardingPageData(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val accentColor: Color
)


@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    viewModel: RimontViewModel,
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsState()

    var isSignUpMode by remember { mutableStateOf(false) }

    // Unified Sign-In fields
    var signInIdentifier by remember { mutableStateOf("") }

    // Unified Sign-Up fields
    var fullName by remember { mutableStateOf("") }
    var phoneNumber by remember { mutableStateOf("") }
    var emailAddress by remember { mutableStateOf("") }

    // Shared password & legacy profile pin state
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var securityPinInput by remember { mutableStateOf("") }

    LaunchedEffect(authState) {
        if (authState is AuthState.Authenticated) {
            onAuthSuccess()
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
                .height(400.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(NeonEmerald.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width, 0f),
                            radius = size.width * 1.2f
                        ),
                        radius = size.width * 1.2f,
                        center = Offset(size.width, 0f)
                    )
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Nav back action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (authState != AuthState.Unauthenticated) {
                    IconButton(
                        onClick = { viewModel.clearAuthState() }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            // Main animated container
            AnimatedContent(
                targetState = authState,
                transitionSpec = {
                    slideInHorizontally { width -> width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> -width } + fadeOut()
                },
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                label = "auth_step_transition"
            ) { state ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.Center
                ) {
                    when (state) {
                        is AuthState.Unauthenticated, is AuthState.Authenticating -> {
                            val loading = state is AuthState.Authenticating
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (!isSignUpMode) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(116.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .border(
                                                1.dp,
                                                Brush.horizontalGradient(
                                                    listOf(
                                                        NeonEmerald.copy(alpha = 0.4f),
                                                        NeonCyan.copy(alpha = 0.4f)
                                                    )
                                                ),
                                                RoundedCornerShape(20.dp)
                                            )
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.img_login_hero_illustration_1789393417279),
                                            contentDescription = "RimontPay Startup Tech Illustration",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.img_rimont_startup_logo_1789393396870),
                                        contentDescription = "RimontPay Startup Logo",
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .border(
                                                1.5.dp,
                                                NeonEmerald.copy(alpha = 0.5f),
                                                RoundedCornerShape(14.dp)
                                            ),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Row {
                                        Text(
                                            text = "Rimont",
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Black,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        Text(
                                            text = "Pay",
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Light,
                                            color = NeonEmerald
                                        )
                                    }
                                }
                            }

                            Text(
                                text = if (isSignUpMode) "Create Account" else "Welcome Back",
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (isSignUpMode) {
                                    "Your Nigerian phone number automatically becomes your 10-digit RimontPay Wallet Account Number."
                                } else {
                                    "Sign in with your email or phone number and password, or use your Passkey."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
                            )
                            Spacer(modifier = Modifier.height(20.dp))

                            if (isSignUpMode) {
                                val derivedAccountNumber = remember(phoneNumber) {
                                    SupabaseAuthRepository.deriveRimontAccountNumberFromPhone(phoneNumber)
                                }
                                val isNameValid = fullName.trim().length >= 2
                                val isPhoneValid = derivedAccountNumber != null
                                val isEmailValid = SupabaseAuthRepository.isValidEmailFormat(emailAddress)
                                val isPasswordValid = passwordInput.length >= SupabaseAuthRepository.MIN_PASSWORD_LENGTH

                                OutlinedTextField(
                                    value = fullName,
                                    onValueChange = { fullName = it },
                                    label = { Text("Full Name") },
                                    placeholder = { Text("Adebayo Chinedu") },
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Words,
                                        keyboardType = KeyboardType.Text,
                                        imeAction = ImeAction.Next
                                    ),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = NeonEmerald
                                        )
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = NeonEmerald,
                                        focusedLabelColor = NeonEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signup_full_name_field")
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                OutlinedTextField(
                                    value = phoneNumber,
                                    onValueChange = { input ->
                                        val cleaned = input.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }
                                        if (cleaned.length <= 16) {
                                            phoneNumber = cleaned
                                        }
                                    },
                                    label = { Text("Nigerian Phone Number") },
                                    placeholder = { Text("08031234567") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Phone,
                                        imeAction = ImeAction.Next
                                    ),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Phone,
                                            contentDescription = null,
                                            tint = NeonEmerald
                                        )
                                    },
                                    supportingText = {
                                        Text(
                                            text = if (derivedAccountNumber != null) {
                                                "RimontPay Account Number: $derivedAccountNumber"
                                            } else {
                                                "e.g. 08031234567 — becomes your 10-digit RimontPay account number"
                                            },
                                            color = if (derivedAccountNumber != null) {
                                                NeonEmerald
                                            } else {
                                                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = NeonEmerald,
                                        focusedLabelColor = NeonEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signup_phone_field")
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                OutlinedTextField(
                                    value = emailAddress,
                                    onValueChange = { emailAddress = it },
                                    label = { Text("Email Address") },
                                    placeholder = { Text("you@example.com") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        imeAction = ImeAction.Next
                                    ),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Email,
                                            contentDescription = null,
                                            tint = NeonEmerald
                                        )
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = NeonEmerald,
                                        focusedLabelColor = NeonEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("email_input_field")
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = { passwordInput = it },
                                    label = { Text("Password") },
                                    placeholder = { Text("At least 12 characters") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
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
                                    supportingText = {
                                        Text(
                                            text = "Minimum ${SupabaseAuthRepository.MIN_PASSWORD_LENGTH} characters (${passwordInput.length}/${SupabaseAuthRepository.MIN_PASSWORD_LENGTH})",
                                            color = if (isPasswordValid) {
                                                NeonEmerald
                                            } else {
                                                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = NeonEmerald,
                                        focusedLabelColor = NeonEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("password_input_field")
                                )

                                Spacer(modifier = Modifier.height(20.dp))

                                Button(
                                    onClick = {
                                        viewModel.signUpUnified(
                                            fullName = fullName,
                                            phone = phoneNumber,
                                            email = emailAddress,
                                            password = passwordInput
                                        )
                                    },
                                    enabled = isNameValid && isPhoneValid && isEmailValid && isPasswordValid && !loading,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonEmerald,
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("email_submit_button")
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            color = Color.Black,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "Create Account",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            } else {
                                val trimmedIdentifier = signInIdentifier.trim()
                                val looksLikePhone = trimmedIdentifier.isNotEmpty() && !trimmedIdentifier.contains("@") &&
                                    trimmedIdentifier.any { it.isDigit() }
                                val isIdentifierValid = if (trimmedIdentifier.contains("@")) {
                                    SupabaseAuthRepository.isValidEmailFormat(trimmedIdentifier)
                                } else {
                                    SupabaseAuthRepository.normalizePhoneE164(trimmedIdentifier) != null
                                }

                                OutlinedTextField(
                                    value = signInIdentifier,
                                    onValueChange = { signInIdentifier = it },
                                    label = { Text("Email or Phone Number") },
                                    placeholder = { Text("you@example.com or 08031234567") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        imeAction = ImeAction.Next
                                    ),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (looksLikePhone) Icons.Default.Phone else Icons.Default.AlternateEmail,
                                            contentDescription = null,
                                            tint = NeonEmerald
                                        )
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = NeonEmerald,
                                        focusedLabelColor = NeonEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signin_identifier_field")
                                )

                                Spacer(modifier = Modifier.height(16.dp))

                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = { passwordInput = it },
                                    label = { Text("Password") },
                                    placeholder = { Text("Enter password") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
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
                                        .testTag("password_input_field")
                                )

                                Spacer(modifier = Modifier.height(24.dp))

                                Button(
                                    onClick = {
                                        viewModel.signInUnified(signInIdentifier, passwordInput)
                                    },
                                    enabled = isIdentifierValid && passwordInput.isNotBlank() && !loading,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonEmerald,
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("email_submit_button")
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            color = Color.Black,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "Sign In",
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
                                        text = "OR",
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

                                OutlinedButton(
                                    onClick = {
                                        viewModel.signInWithPasskey { optionsJson ->
                                            PasskeyHelper.signInWithPasskey(context, optionsJson)
                                        }
                                    },
                                    enabled = !loading,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.2.dp, NeonEmerald.copy(alpha = 0.65f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = NeonEmerald.copy(alpha = 0.10f),
                                        contentColor = NeonEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("passkey_signin_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Fingerprint,
                                        contentDescription = "Sign in with Passkey or Fingerprint",
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Sign in with Passkey / Fingerprint",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    text = "Instant biometric sign-in using your saved Android Passkey.",
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            TextButton(
                                onClick = {
                                    isSignUpMode = !isSignUpMode
                                    passwordInput = ""
                                    if (!isSignUpMode && emailAddress.isNotBlank() && signInIdentifier.isBlank()) {
                                        signInIdentifier = emailAddress
                                    }
                                },
                                enabled = !loading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_signup_mode_button")
                            ) {
                                Text(
                                    text = if (isSignUpMode) {
                                        "Already have an account? Sign In"
                                    } else {
                                        "New to RimontPay? Create Account"
                                    },
                                    color = NeonEmerald,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        is AuthState.EmailConfirmationRequired -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MarkEmailRead,
                                    contentDescription = "Email confirmation required",
                                    tint = NeonEmerald,
                                    modifier = Modifier.size(72.dp)
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                                Text(
                                    text = "Confirm Your Email",
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)
                                )
                                Spacer(modifier = Modifier.height(32.dp))
                                Button(
                                    onClick = {
                                        isSignUpMode = false
                                        signInIdentifier = state.email.ifBlank { emailAddress }
                                        passwordInput = ""
                                        viewModel.clearAuthState()
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonEmerald,
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("go_to_signin_button")
                                ) {
                                    Text(
                                        "Back to Sign In",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        is AuthState.OtpSent, is AuthState.Verifying -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp)
                            ) {
                                CircularProgressIndicator(color = NeonEmerald)
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Verifying your credentials...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)
                                )
                            }
                        }

                        is AuthState.ProfileSetupRequired -> {
                            val phone = state.phoneNumber
                            Text(
                                text = "Create Your Profile",
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Enter your full name, email, and 4-digit PIN to set up your secure digital wallet.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                            )
                            Spacer(modifier = Modifier.height(28.dp))

                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { fullName = it },
                                label = { Text("Full Name") },
                                placeholder = { Text("John Doe") },
                                leadingIcon = { Icon(Icons.Default.Person, null, tint = NeonEmerald) },
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonEmerald,
                                    focusedLabelColor = NeonEmerald
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("profile_name_input")
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            OutlinedTextField(
                                value = emailAddress,
                                onValueChange = { emailAddress = it },
                                label = { Text("Email Address") },
                                placeholder = { Text("johndoe@example.com") },
                                leadingIcon = { Icon(Icons.Default.Email, null, tint = NeonEmerald) },
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonEmerald,
                                    focusedLabelColor = NeonEmerald
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("profile_email_input")
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            OutlinedTextField(
                                value = securityPinInput,
                                onValueChange = { securityPinInput = it },
                                label = { Text("Create 4-Digit Security PIN") },
                                placeholder = { Text("••••") },
                                leadingIcon = { Icon(Icons.Default.Lock, null, tint = NeonEmerald) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonEmerald,
                                    focusedLabelColor = NeonEmerald
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("profile_pin_input")
                            )

                            Spacer(modifier = Modifier.height(24.dp))

                            Button(
                                onClick = {
                                    if (fullName.isNotEmpty() && emailAddress.contains("@") && securityPinInput.length == 4) {
                                        viewModel.completeProfile(fullName, phone, emailAddress, securityPinInput)
                                    }
                                },
                                enabled = fullName.isNotEmpty() && emailAddress.contains("@") && securityPinInput.length == 4,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NeonEmerald,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .testTag("save_profile_button")
                            ) {
                                Text(
                                    "Create Profile",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        is AuthState.BiometricSetupRequired -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = "Biometrics Setup",
                                    tint = NeonEmerald,
                                    modifier = Modifier.size(120.dp)
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Text(
                                    text = "Enable Biometric Login",
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Use Android BiometricPrompt secure APIs to log in instantly and authorize premium transactions.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                )
                                Spacer(modifier = Modifier.height(48.dp))

                                Button(
                                    onClick = {
                                        viewModel.completeBiometricSetup(true)
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonEmerald,
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("enable_biometric_button")
                                ) {
                                    Text("Enable Biometric Login", fontWeight = FontWeight.Bold)
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                TextButton(
                                    onClick = {
                                        viewModel.completeBiometricSetup(false)
                                    },
                                    modifier = Modifier.testTag("skip_biometric_button")
                                ) {
                                    Text(
                                        "Skip for Now",
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }

                        is AuthState.Error -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth().padding(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Error",
                                    tint = VividCrimson,
                                    modifier = Modifier.size(64.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Authentication Error",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                )
                                Spacer(modifier = Modifier.height(32.dp))
                                if (state.code == SupabaseAuthErrorCode.PASSKEY_NO_CREDENTIAL ||
                                    state.code == SupabaseAuthErrorCode.PASSKEY_DISABLED
                                ) {
                                    Button(
                                        onClick = {
                                            isSignUpMode = false
                                            viewModel.clearAuthState()
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = NeonEmerald,
                                            contentColor = Color.Black
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(56.dp)
                                            .testTag("switch_to_email_button")
                                    ) {
                                        Text("Sign In with Email or Phone", fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.clearAuthState() },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().height(52.dp)
                                    ) {
                                        Text("Back")
                                    }
                                } else {
                                    Button(
                                        onClick = { viewModel.clearAuthState() },
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = NeonEmerald,
                                            contentColor = Color.Black
                                        ),
                                        modifier = Modifier.fillMaxWidth().height(56.dp)
                                    ) {
                                        Text("Try Again", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        is AuthState.Authenticated -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = NeonEmerald)
                            }
                        }
                    }
                }
            }

            // Bottom legal notice
            Text(
                text = "By continuing, you agree to the RimontPay Terms of Service and Privacy Policy.",
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
        }
    }
}
