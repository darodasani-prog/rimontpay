package com.example

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.RimontViewModel
import com.example.ui.screens.*
import com.example.ui.theme.RimontPayTheme

class MainActivity : FragmentActivity() {

    private val viewModel: RimontViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Setup edge-to-edge full bleed
        enableEdgeToEdge()

        setContent {
            val userProfile by viewModel.userProfile.collectAsState()
            val isDarkThemePref by viewModel.isDarkTheme.collectAsState()
            
            // Allow system preferences or dynamic preference selection
            RimontPayTheme(darkTheme = isDarkThemePref) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    if (userProfile != null) {
                        RimontPayApp(
                            viewModel = viewModel,
                            hasCompletedOnboarding = userProfile?.hasCompletedOnboarding ?: false,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RimontPayApp(
    viewModel: RimontViewModel,
    hasCompletedOnboarding: Boolean,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()

    // Dynamically set start destination based on onboarding database flags
    val startDestination = if (hasCompletedOnboarding) "home" else "onboarding"

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier
    ) {
        // 1. Onboarding Flow
        composable("onboarding") {
            OnboardingScreen(
                onNavigateToAuth = {
                    navController.navigate("auth") {
                        popUpTo("onboarding") { inclusive = true }
                    }
                }
            )
        }

        // 2. Authentication Flow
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

        // 3. Main Dashboard Home Screen
        composable("home") {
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
                }
            )
        }

        // 4. Unified Bills & Billing Payments (Airtime/Data/Electricity/Cable)
        composable(
            route = "biller/{type}",
            arguments = listOf(navArgument("type") { type = NavType.StringType })
        ) { backStackEntry ->
            val billerType = backStackEntry.arguments?.getString("type") ?: "AIRTIME"
            BillPaymentScreen(
                viewModel = viewModel,
                billerType = billerType,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        // 5. Secure Transfer Screen
        composable("transfer") {
            TransferScreen(
                viewModel = viewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        // 6. User Profile Settings and chatbot Helpdesk
        composable("profile") {
            ProfileScreen(
                viewModel = viewModel,
                onNavigateBack = {
                    navController.popBackStack()
                },
                onLogout = {
                    // Simulates full session logouts back to Auth screen
                    navController.navigate("auth") {
                        popUpTo("home") { inclusive = true }
                    }
                }
            )
        }
    }
}
