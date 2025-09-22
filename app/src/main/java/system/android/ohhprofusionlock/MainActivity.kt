package system.android.ohhprofusionlock

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize overlay controller
        OverlayController.initialize(this)

        setContent {
            MaterialTheme {

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()

                    NavHost(
                        navController = navController,
                        startDestination = if (Prefs.hasPin(this@MainActivity)) "home" else "onboarding"
                    ) {
                        composable("onboarding") {
                            OnboardingScreen(
                                onNavigateToHome = { navController.navigate("home") },
                                onNavigateToPinSetup = { navController.navigate("pin_setup") }
                            )
                        }
                        composable("home") {
                            HomeScreen(
                                onNavigateToPermissions = { navController.navigate("onboarding") },
                                onNavigateToPinSetup = { navController.navigate("pin_setup") },
                                onNavigateToDetoxSession = { navController.navigate("detox_session") }
                            )
                        }
                        composable("pin_setup") {
                            PinSetupScreen(
                                onPinSet = { navController.navigate("home") }
                            )
                        }
                        composable("detox_session") {
                            DetoxSessionScreen(
                                onSessionStarted = {
                                    navController.navigate("home") {
                                        popUpTo("home") { inclusive = true }
                                    }
                                },
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Start the foreground service when app is opened
        if (Prefs.hasPin(this)) {
            AppLockService.startService(this)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Don't stop service here - let it run in background
        // Only stop when user explicitly disables app lock
    }
}
