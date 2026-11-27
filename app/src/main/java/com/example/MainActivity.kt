package com.example

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.RimontViewModel
import com.example.ui.screens.*
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.RimontPayTheme

class MainActivity : FragmentActivity() {

    private val viewModel: RimontViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Setup edge-to-edge full bleed
        enableEdgeToEdge()

        setContent {
            val isDarkThemePref by viewModel.isDarkTheme.collectAsState()
            val isSessionRestoring by viewModel.isSessionRestoring.collectAsState()
            
            // Allow system preferences or dynamic preference selection
            RimontPayTheme(darkTheme = isDarkThemePref) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    if (isSessionRestoring) {
                        SplashScreen(modifier = Modifier.padding(innerPadding))
                    } else {
                        RimontPayApp(
                            viewModel = viewModel,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.onAppBackgrounded()
        }
    }
}

/**
 * Root navigation host protected by the centralized Supabase Authentication Gatekeeper.
 *
 * Enforces Zero-Trust principles:
 * 1. Sole authority for account access is the active Supabase session (not Room onboarding flags).
 * 2. Protected routes are guarded and reject unauthorized access.
 * 3. Legacy financial records (balances, transfers, bills) are locked until account-to-profile binding is verified.
 * 4. Protected backstack history is cleared on logout or session revocation.
 */
@Composable
fun RimontPayApp(
    viewModel: RimontViewModel,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()

    val authState by viewModel.authState.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()
    val wallet by viewModel.wallet.collectAsState()
    val isSessionLocked by viewModel.isSessionLocked.collectAsState()
    val savedAccount by viewModel.savedAccount.collectAsState()
    val hasTransactionPin by viewModel.hasTransactionPin.collectAsState()
    val hasCheckedCloudPinStatus by viewModel.hasCheckedCloudPinStatus.collectAsState()
    val onboardingPinSetupDismissed by viewModel.onboardingPinSetupDismissed.collectAsState()

    val currentSession = (authState as? com.example.ui.AuthState.Authenticated)?.supabaseSession
    val isSupabaseAuthenticated = currentSession != null
    val isOwnershipVerified = currentSession != null &&
        currentSession.userId.isNotBlank() &&
        currentSession.userId != com.example.data.LEGACY_USER_ID &&
        userProfile?.userId == currentSession.userId &&
        wallet?.userId == currentSession.userId &&
        wallet?.isAuthoritative == true

    // Authoritative start destination driven exclusively by Supabase session state
    val startDestination = if (isSupabaseAuthenticated) "home" else "onboarding"
    val showQuickReLogin = isSessionLocked && (savedAccount != null || isSupabaseAuthenticated)
    val showOnboardingPinSetup = isSupabaseAuthenticated &&
        isOwnershipVerified &&
        !showQuickReLogin &&
        hasCheckedCloudPinStatus &&
        hasTransactionPin == false &&
        !onboardingPinSetupDismissed

    // Navigate to home once unlocked if the underlying start destination was onboarding/auth
    LaunchedEffect(isSupabaseAuthenticated, showQuickReLogin) {
        val currentRoute = navController.currentBackStackEntry?.destination?.route
        if (isSupabaseAuthenticated && !showQuickReLogin) {
            if (currentRoute == "onboarding" || currentRoute == "auth") {
                navController.navigate("home") {
                    popUpTo(0) { inclusive = true }
                }
            }
        } else if (!isSupabaseAuthenticated && !showQuickReLogin) {
            if (currentRoute != null && currentRoute != "onboarding" && currentRoute != "auth") {
                navController.navigate("auth") {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize()
        ) {
        // 1. Onboarding Flow (Public)
        composable("onboarding") {
            OnboardingScreen(
                onNavigateToAuth = {
                    navController.navigate("auth") {
                        popUpTo("onboarding") { inclusive = true }
                    }
                }
            )
        }

        // 2. Authentication Flow (Public)
        composable("auth") {
            AuthScreen(
                viewModel = viewModel,
                onAuthSuccess = {
                    navController.navigate("home") {
                        popUpTo("auth") { inclusive = true }
                    }
                }
            )
        }

        // 3. Main Dashboard Home Screen (Protected Gatekeeper)
        composable("home") {
            if (!isSupabaseAuthenticated || currentSession == null) {
                // Gatekeeper Guard: Redirect unauthorized access attempts to auth immediately
                LaunchedEffect(Unit) {
                    navController.navigate("auth") {
                        popUpTo(0) { inclusive = true }
                    }
                }
                Box(modifier = Modifier.fillMaxSize().background(DarkBackground))
            } else if (!isOwnershipVerified) {
                // Gatekeeper Guard: Deny access to legacy financial records until profile/wallet binding is verified
                AccountSetupRestrictedScreen(
                    session = currentSession,
                    onLogout = {
                        viewModel.logout()
                        navController.navigate("auth") {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            } else {
                HomeScreen(
                    viewModel = viewModel,
                    onNavigateToBill = { billType ->
                        navController.navigate("biller/$billType")
                    },
                    onNavigateToTransfer = {
                        navController.navigate("transfer")
                    },
                    onNavigateToProfile = {
                        navController.navigate("profile")
                    },
                    onNavigateToNotifications = {
                        navController.navigate("notifications")
                    }
                )
            }
        }

        // 4. Unified Bills & Billing Payments (Protected Financial Screen)
        composable(
            route = "biller/{type}",
            arguments = listOf(navArgument("type") { type = NavType.StringType })
        ) { backStackEntry ->
            if (!isSupabaseAuthenticated || currentSession == null || !isOwnershipVerified) {
                LaunchedEffect(Unit) {
                    navController.navigate("home") {
                        popUpTo("biller/{type}") { inclusive = true }
                    }
                }
                Box(modifier = Modifier.fillMaxSize().background(DarkBackground))
            } else {
                val billerType = backStackEntry.arguments?.getString("type") ?: "AIRTIME"
                BillPaymentScreen(
                    viewModel = viewModel,
                    billerType = billerType,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
        }

        // 5. Secure Transfer Screen (Protected Financial Screen)
        composable("transfer") {
            if (!isSupabaseAuthenticated || currentSession == null || !isOwnershipVerified) {
                LaunchedEffect(Unit) {
                    navController.navigate("home") {
                        popUpTo("transfer") { inclusive = true }
                    }
                }
                Box(modifier = Modifier.fillMaxSize().background(DarkBackground))
            } else {
                TransferScreen(
                    viewModel = viewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
        }

        // 6. User Profile Settings (Protected Screen)
        composable("profile") {
            if (!isSupabaseAuthenticated) {
                LaunchedEffect(Unit) {
                    navController.navigate("auth") {
                        popUpTo(0) { inclusive = true }
                    }
                }
                Box(modifier = Modifier.fillMaxSize().background(DarkBackground))
            } else {
                ProfileScreen(
                    viewModel = viewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    onLogout = {
                        viewModel.logout()
                        navController.navigate("auth") {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            }
        }

        // 7. Notification Center & Alerts (Protected Screen)
        composable("notifications") {
            if (!isSupabaseAuthenticated) {
                LaunchedEffect(Unit) {
                    navController.navigate("auth") {
                        popUpTo(0) { inclusive = true }
                    }
                }
                Box(modifier = Modifier.fillMaxSize().background(DarkBackground))
            } else {
                NotificationsScreen(
                    viewModel = viewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
        }
    }

        if (showOnboardingPinSetup) {
            CreateTransactionPinScreen(
                viewModel = viewModel,
                allowSkip = true,
                onSkip = { viewModel.dismissOnboardingPinSetup() },
                onPinCreated = { viewModel.dismissOnboardingPinSetup() },
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            )
        }

        if (showQuickReLogin) {
            QuickReLoginScreen(
                viewModel = viewModel,
                savedAccount = savedAccount,
                onSwitchAccountOrSignOut = {
                    viewModel.logout()
                    navController.navigate("auth") {
                        popUpTo(0) { inclusive = true }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            )
        }
    }
}
