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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.text.input.VisualTransformation
import com.example.data.repository.SupabaseAuthErrorCode
import com.example.data.repository.SupabaseAuthRepository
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


enum class AuthMethod {
    EMAIL_PASSWORD,
    EMAIL_OTP,
    PHONE_OTP
}

@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    viewModel: RimontViewModel,
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val authState by viewModel.authState.collectAsState()

    var authMethod by remember { mutableStateOf(AuthMethod.EMAIL_PASSWORD) }
    var isSignUpMode by remember { mutableStateOf(false) }

    var phoneNumber by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var fullName by remember { mutableStateOf("") }
    var emailAddress by remember { mutableStateOf("") }
    var emailPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") } // Represents 4-Digit Security PIN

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
                        onClick = {
                            otpCode = ""
                            viewModel.clearAuthState()
                        }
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
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(120.dp)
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

                            // Authentication Method Selector
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 20.dp)
                            ) {
                                val tabs = listOf(
                                    Triple(AuthMethod.EMAIL_PASSWORD, "Email", "auth_method_email_tab"),
                                    Triple(AuthMethod.EMAIL_OTP, "Email OTP", "auth_method_email_otp_tab"),
                                    Triple(AuthMethod.PHONE_OTP, "Phone", "auth_method_phone_tab")
                                )
                                tabs.forEachIndexed { index, (method, label, tag) ->
                                    SegmentedButton(
                                        selected = authMethod == method,
                                        onClick = {
                                            if (!loading) {
                                                authMethod = method
                                                otpCode = ""
                                            }
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = tabs.size
                                        ),
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = NeonEmerald.copy(alpha = 0.18f),
                                            activeContentColor = NeonEmerald,
                                            activeBorderColor = NeonEmerald
                                        ),
                                        modifier = Modifier.testTag(tag)
                                    ) {
                                        Text(label, maxLines = 1)
                                    }
                                }
                            }

                            when (authMethod) {
                                AuthMethod.EMAIL_PASSWORD -> {
                                    Text(
                                        text = if (isSignUpMode) "Create Account" else "Welcome Back",
                                        style = MaterialTheme.typography.displayMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = if (isSignUpMode) {
                                            "Register your RimontPay account with email and a strong password."
                                        } else {
                                            "Sign in to your RimontPay account using your email and password."
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                    )
                                    Spacer(modifier = Modifier.height(24.dp))

                                    OutlinedTextField(
                                        value = emailAddress,
                                        onValueChange = { emailAddress = it },
                                        label = { Text("Email Address") },
                                        placeholder = { Text("you@example.com") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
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

                                    Spacer(modifier = Modifier.height(16.dp))

                                    OutlinedTextField(
                                        value = emailPassword,
                                        onValueChange = { emailPassword = it },
                                        label = { Text("Password") },
                                        placeholder = {
                                            Text(if (isSignUpMode) "At least 12 characters" else "Enter password")
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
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
                                        supportingText = if (isSignUpMode) {
                                            {
                                                Text(
                                                    text = "Minimum ${SupabaseAuthRepository.MIN_PASSWORD_LENGTH} characters (${emailPassword.length}/${SupabaseAuthRepository.MIN_PASSWORD_LENGTH})",
                                                    color = if (emailPassword.length >= SupabaseAuthRepository.MIN_PASSWORD_LENGTH) {
                                                        NeonEmerald
                                                    } else {
                                                        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                                                    }
                                                )
                                            }
                                        } else null,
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

                                    val isEmailValid = emailAddress.trim().contains("@") && emailAddress.trim().contains(".")
                                    val isPasswordValid = if (isSignUpMode) {
                                        emailPassword.length >= SupabaseAuthRepository.MIN_PASSWORD_LENGTH
                                    } else {
                                        emailPassword.isNotBlank()
                                    }

                                    Button(
                                        onClick = {
                                            if (isSignUpMode) {
                                                viewModel.signUpWithEmail(emailAddress, emailPassword)
                                            } else {
                                                viewModel.signInWithEmail(emailAddress, emailPassword)
                                            }
                                        },
                                        enabled = isEmailValid && isPasswordValid && !loading,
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
                                                text = if (isSignUpMode) "Create Account" else "Sign In",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))

                                    TextButton(
                                        onClick = { isSignUpMode = !isSignUpMode },
                                        enabled = !loading,
                                        modifier = Modifier
                                            .fillMaxWidth()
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

                                AuthMethod.EMAIL_OTP -> {
                                    Text(
                                        text = "Email Verification",
                                        style = MaterialTheme.typography.displayMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "We'll send an 8-digit verification code to your email address.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                    )
                                    Spacer(modifier = Modifier.height(24.dp))

                                    OutlinedTextField(
                                        value = emailAddress,
                                        onValueChange = { emailAddress = it },
                                        label = { Text("Email Address") },
                                        placeholder = { Text("you@example.com") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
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
                                            .testTag("email_otp_input_field")
                                    )

                                    Spacer(modifier = Modifier.height(24.dp))

                                    Button(
                                        onClick = {
                                            viewModel.requestEmailOtp(emailAddress, createUser = true)
                                        },
                                        enabled = emailAddress.trim().contains("@") && !loading,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = NeonEmerald,
                                            contentColor = Color.Black
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(56.dp)
                                            .testTag("send_email_otp_button")
                                    ) {
                                        if (loading) {
                                            CircularProgressIndicator(
                                                color = Color.Black,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        } else {
                                            Text(
                                                "Send Email Code",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                                }

                                AuthMethod.PHONE_OTP -> {
                                    Text(
                                        text = "Enter Phone Number",
                                        style = MaterialTheme.typography.displayMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "We'll send a 6-digit security code via SMS to verify your phone number.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                    )
                                    Spacer(modifier = Modifier.height(24.dp))

                                    OutlinedTextField(
                                        value = phoneNumber,
                                        onValueChange = { if (it.length <= 16) phoneNumber = it },
                                        label = { Text("Phone Number") },
                                        placeholder = { Text("+2348012345678") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Phone,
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
                                            .testTag("phone_input_field")
                                    )

                                    Spacer(modifier = Modifier.height(24.dp))

                                    Button(
                                        onClick = {
                                            if (phoneNumber.length >= 10) {
                                                viewModel.requestOtp(phoneNumber)
                                            }
                                        },
                                        enabled = phoneNumber.length >= 10 && !loading,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = NeonEmerald,
                                            contentColor = Color.Black
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(56.dp)
                                            .testTag("send_otp_button")
                                    ) {
                                        if (loading) {
                                            CircularProgressIndicator(
                                                color = Color.Black,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        } else {
                                            Text(
                                                "Send Verification Code",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))

                                    Text(
                                        text = "SMS login requires live SMS gateway credentials (or Supabase test numbers). Use Email Sign-In if SMS delivery fails.",
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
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
                                        authMethod = AuthMethod.EMAIL_PASSWORD
                                        isSignUpMode = false
                                        emailAddress = state.email.ifBlank { emailAddress }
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
                            val loading = state is AuthState.Verifying
                            val otpSentState = state as? AuthState.OtpSent
                            val infoMessage = otpSentState?.message ?: ""
                            val targetEmail = otpSentState?.email?.takeIf { it.isNotBlank() }
                                ?: if (authMethod == AuthMethod.EMAIL_OTP) emailAddress.trim() else ""
                            val targetPhone = otpSentState?.phone?.takeIf { it.isNotBlank() }
                                ?: if (authMethod == AuthMethod.PHONE_OTP) phoneNumber else ""
                            val isEmailOtp = targetEmail.isNotBlank() && targetPhone.isBlank()
                            val requiredDigits = if (isEmailOtp) {
                                SupabaseAuthRepository.EMAIL_OTP_LENGTH
                            } else {
                                SupabaseAuthRepository.PHONE_OTP_LENGTH
                            }
                            val targetDisplay = if (isEmailOtp) targetEmail else targetPhone

                            Text(
                                text = if (isEmailOtp) "Verify Email Code" else "Verify Phone Number",
                                style = MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Enter the $requiredDigits-digit code sent to $targetDisplay. $infoMessage",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                            )
                            Spacer(modifier = Modifier.height(32.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(
                                    if (requiredDigits > 6) 6.dp else 8.dp,
                                    Alignment.CenterHorizontally
                                )
                            ) {
                                repeat(requiredDigits) { index ->
                                    val char = otpCode.getOrNull(index)?.toString() ?: ""
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(if (requiredDigits > 6) 38.dp else 48.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                    ) {
                                        Text(
                                            text = char,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = {
                                    if (it.length <= requiredDigits && it.all { ch -> ch.isDigit() }) {
                                        otpCode = it
                                    }
                                },
                                label = { Text("Enter $requiredDigits-Digit OTP") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonEmerald,
                                    focusedLabelColor = NeonEmerald
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("otp_input_field")
                            )

                            Spacer(modifier = Modifier.height(24.dp))

                            Button(
                                onClick = {
                                    if (otpCode.length == requiredDigits) {
                                        if (isEmailOtp) {
                                            viewModel.verifyEmailOtp(targetEmail, otpCode)
                                        } else {
                                            viewModel.verifyOtp(targetPhone, otpCode)
                                        }
                                    }
                                },
                                enabled = otpCode.length == requiredDigits && !loading,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NeonEmerald,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .testTag("verify_otp_button")
                            ) {
                                if (loading) {
                                    CircularProgressIndicator(
                                        color = Color.Black,
                                        modifier = Modifier.size(24.dp)
                                    )
                                } else {
                                    Text(
                                        "Verify Code",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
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
                                value = password,
                                onValueChange = { password = it },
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
                                    if (fullName.isNotEmpty() && emailAddress.contains("@") && password.length == 4) {
                                        viewModel.completeProfile(fullName, phone, emailAddress, password)
                                    }
                                },
                                enabled = fullName.isNotEmpty() && emailAddress.contains("@") && password.length == 4,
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
                                if (state.code == SupabaseAuthErrorCode.PHONE_PROVIDER_DISABLED ||
                                    state.code == SupabaseAuthErrorCode.SMS_DELIVERY_UNAVAILABLE
                                ) {
                                    Button(
                                        onClick = {
                                            authMethod = AuthMethod.EMAIL_PASSWORD
                                            otpCode = ""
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
                                        Text("Use Email Sign In Instead", fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    OutlinedButton(
                                        onClick = {
                                            otpCode = ""
                                            viewModel.clearAuthState()
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().height(52.dp)
                                    ) {
                                        Text("Back")
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            otpCode = ""
                                            viewModel.clearAuthState()
                                        },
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

enum class AuthStep {
    PHONE_INPUT,
    OTP_VERIFY,
    CREATE_PROFILE,
    BIOMETRIC_SETUP
}
