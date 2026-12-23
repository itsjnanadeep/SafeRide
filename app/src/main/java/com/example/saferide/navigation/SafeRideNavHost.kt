package com.example.saferide.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.saferide.domain.AppContainer
import com.example.saferide.service.RideTrackingService
import com.example.saferide.ui.screens.LoginScreen
import com.example.saferide.ui.screens.MainScreen
import com.example.saferide.ui.screens.SignupScreen
import com.example.saferide.ui.screens.SplashScreen
import com.example.saferide.ui.viewmodel.LoginViewModel
import com.example.saferide.ui.viewmodel.SessionViewModel
import com.example.saferide.ui.viewmodel.SignupViewModel

/**
 * Root navigation graph connecting Splash, Login, Signup, and the Main 5-tab shell.
 * Restores persisted Firebase sessions on launch and stops active ride tracking on logout.
 */
@Composable
fun SafeRideNavHost(
    appContainer: AppContainer,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val sessionViewModel: SessionViewModel = viewModel(
        factory = SessionViewModel.factory(appContainer)
    )
    val sessionState by sessionViewModel.uiState.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = AppRoutes.SPLASH,
        modifier = modifier
    ) {
        composable(AppRoutes.SPLASH) {
            SplashScreen(
                sessionMode = sessionState.mode,
                onNavigateToHome = {
                    navController.navigate(AppRoutes.MAIN) {
                        popUpTo(AppRoutes.SPLASH) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigateToLogin = {
                    navController.navigate(AppRoutes.LOGIN) {
                        popUpTo(AppRoutes.SPLASH) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(AppRoutes.LOGIN) {
            val loginViewModel: LoginViewModel = viewModel(
                factory = LoginViewModel.factory(appContainer)
            )
            val loginUiState by loginViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(loginUiState.loginSucceeded) {
                if (loginUiState.loginSucceeded) {
                    loginViewModel.onLoginNavigationConsumed()
                    sessionViewModel.onAuthenticated()
                    navController.navigate(AppRoutes.MAIN) {
                        popUpTo(AppRoutes.LOGIN) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }

            LoginScreen(
                uiState = loginUiState,
                onEmailChange = loginViewModel::onEmailChange,
                onPasswordChange = loginViewModel::onPasswordChange,
                onTogglePasswordVisibility = loginViewModel::togglePasswordVisibility,
                onSubmitLogin = loginViewModel::submitLogin,
                onOpenForgotPassword = loginViewModel::openForgotPasswordDialog,
                onDismissForgotPassword = loginViewModel::dismissForgotPasswordDialog,
                onResetEmailChange = loginViewModel::onResetEmailChange,
                onSubmitPasswordReset = loginViewModel::submitPasswordReset,
                onNavigateToSignup = {
                    navController.navigate(AppRoutes.SIGNUP) {
                        launchSingleTop = true
                    }
                },
                onContinueInPreview = {
                    sessionViewModel.enterPreviewMode()
                    navController.navigate(AppRoutes.MAIN) {
                        popUpTo(AppRoutes.LOGIN) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(AppRoutes.SIGNUP) {
            val signupViewModel: SignupViewModel = viewModel(
                factory = SignupViewModel.factory(appContainer)
            )
            val signupUiState by signupViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(signupUiState.signupSucceeded) {
                if (signupUiState.signupSucceeded) {
                    signupViewModel.onSignupNavigationConsumed()
                    sessionViewModel.onAuthenticated()
                    navController.navigate(AppRoutes.MAIN) {
                        popUpTo(AppRoutes.LOGIN) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }

            SignupScreen(
                uiState = signupUiState,
                onFullNameChange = signupViewModel::onFullNameChange,
                onEmailChange = signupViewModel::onEmailChange,
                onPasswordChange = signupViewModel::onPasswordChange,
                onConfirmPasswordChange = signupViewModel::onConfirmPasswordChange,
                onTogglePasswordVisibility = signupViewModel::togglePasswordVisibility,
                onToggleConfirmPasswordVisibility = signupViewModel::toggleConfirmPasswordVisibility,
                onSubmitSignup = signupViewModel::submitSignup,
                onRetrySaveProfile = signupViewModel::retrySaveProfile,
                onContinueWithoutProfile = signupViewModel::continueWithoutSavingProfile,
                onNavigateBackToLogin = {
                    navController.popBackStack()
                },
                onContinueInPreview = {
                    sessionViewModel.enterPreviewMode()
                    navController.navigate(AppRoutes.MAIN) {
                        popUpTo(AppRoutes.LOGIN) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(AppRoutes.MAIN) {
            MainScreen(
                appContainer = appContainer,
                sessionState = sessionState,
                onRetryProfile = sessionViewModel::retryLoadProfile,
                onSignOut = {
                    RideTrackingService.stop(context)
                    appContainer.roadConditionMonitor.onRideStopped()
                    appContainer.activeRideAlertController.onRideStopped()
                    appContainer.rideTrackingManager.endRideSession()
                    appContainer.ridePersistenceCoordinator.onSessionExited(
                        appContainer.rideTrackingManager.lastEndedRide.value
                    )
                    sessionViewModel.signOut()
                    navController.navigate(AppRoutes.LOGIN) {
                        popUpTo(AppRoutes.MAIN) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onGoToSignIn = {
                    RideTrackingService.stop(context)
                    appContainer.roadConditionMonitor.onRideStopped()
                    appContainer.activeRideAlertController.onRideStopped()
                    appContainer.rideTrackingManager.endRideSession()
                    appContainer.ridePersistenceCoordinator.onSessionExited(
                        appContainer.rideTrackingManager.lastEndedRide.value
                    )
                    sessionViewModel.exitPreviewMode()
                    navController.navigate(AppRoutes.LOGIN) {
                        popUpTo(AppRoutes.MAIN) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
    }
}
