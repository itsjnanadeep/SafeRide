package com.example.saferide.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.saferide.domain.AppContainer
import com.example.saferide.navigation.AppRoutes
import com.example.saferide.navigation.BottomNavTab
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSurface
import com.example.saferide.ui.viewmodel.ActivityViewModel
import com.example.saferide.ui.viewmodel.HomeViewModel
import com.example.saferide.ui.viewmodel.MapViewModel
import com.example.saferide.ui.viewmodel.SessionMode
import com.example.saferide.ui.viewmodel.SessionUiState

/**
 * Main application shell hosting the five bottom-navigation tabs:
 * Home, Map, Report, Activity, and Settings.
 */
@Composable
fun MainScreen(
    appContainer: AppContainer,
    sessionState: SessionUiState,
    onRetryProfile: () -> Unit,
    onSignOut: () -> Unit,
    onGoToSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tabNavController = rememberNavController()
    val navBackStackEntry by tabNavController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(appContainer)
    )
    val activityViewModel: ActivityViewModel = viewModel(
        factory = ActivityViewModel.factory(appContainer)
    )
    val mapViewModel: MapViewModel = viewModel(
        factory = MapViewModel.factory(appContainer)
    )
    LaunchedEffect(sessionState.mode) {
        activityViewModel.onSessionModeChanged(sessionState.mode)
        mapViewModel.onSessionModeChanged(sessionState.mode)
        val uid = (sessionState.mode as? SessionMode.Authenticated)?.uid
        appContainer.communityIntelligenceCoordinator.onAuthenticatedSessionChanged(uid)
    }

    val activityUiState by activityViewModel.uiState.collectAsStateWithLifecycle()
    val voiceAlertPreferences by appContainer.voiceAlertPreferencesRepository.preferences
        .collectAsStateWithLifecycle()
    val roadConditionPreferences by appContainer.roadConditionPreferencesRepository.preferences
        .collectAsStateWithLifecycle()
    val roadConditionMonitorState by appContainer.roadConditionMonitor.monitorState
        .collectAsStateWithLifecycle()
    val communityPreferences by appContainer.communityContributionPreferencesRepository.preferences
        .collectAsStateWithLifecycle()
    val communityStatus by appContainer.communitySyncRepository.intelligenceStatus
        .collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = SafeRideBackground,
        bottomBar = {
            NavigationBar(
                containerColor = SafeRideSurface,
                tonalElevation = 4.dp
            ) {
                BottomNavTab.entries.forEach { tab ->
                    val isSelected = currentDestination?.hierarchy?.any { dest ->
                        dest.route == tab.route ||
                            (tab == BottomNavTab.ACTIVITY && dest.route == AppRoutes.ACTIVITY_DETAIL)
                    } == true

                    NavigationBarItem(
                        selected = isSelected,
                        onClick = {
                            tabNavController.navigate(tab.route) {
                                popUpTo(tabNavController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = SafeRideDarkNavy,
                            selectedTextColor = SafeRideNavy,
                            indicatorColor = SafeRideGoldSoft,
                            unselectedIconColor = SafeRideSecondaryText,
                            unselectedTextColor = SafeRideSecondaryText
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = tabNavController,
            startDestination = BottomNavTab.HOME.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(BottomNavTab.HOME.route) {
                HomeRoute(
                    sessionState = sessionState,
                    homeViewModel = homeViewModel,
                    onRetryProfile = onRetryProfile
                )
            }
            composable(BottomNavTab.MAP.route) {
                MapRoute(mapViewModel = mapViewModel)
            }
            composable(BottomNavTab.REPORT.route) {
                ReportScreen(communityStatus = communityStatus)
            }
            composable(BottomNavTab.ACTIVITY.route) {
                ActivityScreen(
                    uiState = activityUiState,
                    onSortOptionSelected = activityViewModel::onSortOptionSelected,
                    onDateFilterSelected = activityViewModel::onDateFilterSelected,
                    onRideSelected = { rideId ->
                        tabNavController.navigate(AppRoutes.activityDetailRoute(rideId))
                    }
                )
            }
            composable(
                route = AppRoutes.ACTIVITY_DETAIL,
                arguments = listOf(
                    navArgument(AppRoutes.ACTIVITY_DETAIL_ARG_RIDE_ID) {
                        type = NavType.StringType
                    }
                )
            ) { backStackEntry ->
                val rideId = backStackEntry.arguments
                    ?.getString(AppRoutes.ACTIVITY_DETAIL_ARG_RIDE_ID)
                    .orEmpty()
                val detail by activityViewModel.observeRideDetail(rideId)
                    .collectAsStateWithLifecycle(initialValue = null)
                RideDetailScreen(
                    detail = detail,
                    onBackClick = { tabNavController.popBackStack() },
                    onViewRouteOnMap = { selectedRideId ->
                        mapViewModel.showRecordedRideRoute(selectedRideId)
                        tabNavController.navigate(BottomNavTab.MAP.route) {
                            popUpTo(tabNavController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
            composable(BottomNavTab.SETTINGS.route) {
                SettingsScreen(
                    sessionState = sessionState,
                    voiceAlertPreferences = voiceAlertPreferences,
                    onVoiceAlertsEnabledChange = appContainer.voiceAlertPreferencesRepository::setVoiceAlertsEnabled,
                    onSpeechRatePresetChange = appContainer.voiceAlertPreferencesRepository::setSpeechRatePreset,
                    roadConditionPreferences = roadConditionPreferences,
                    roadConditionMonitorState = roadConditionMonitorState,
                    onRoadConditionMonitoringChange = appContainer.roadConditionPreferencesRepository::setMonitoringEnabled,
                    communityPreferences = communityPreferences,
                    communityStatus = communityStatus,
                    onCommunityContributionChange = appContainer.communityContributionPreferencesRepository::setContributionEnabled,
                    onTriggerCommunitySync = appContainer.communityIntelligenceCoordinator::triggerManualSync,
                    onRetryProfile = onRetryProfile,
                    onSignOut = onSignOut,
                    onGoToSignIn = onGoToSignIn
                )
            }
        }
    }
}
