package com.example.saferide.navigation

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Top-level navigation destinations for the SafeRide app flow.
 */
object AppRoutes {
    const val SPLASH = "splash"
    const val LOGIN = "login"
    const val SIGNUP = "signup"
    const val MAIN = "main"
    const val ACTIVITY_DETAIL_ARG_RIDE_ID = "rideId"
    const val ACTIVITY_DETAIL = "activity_detail/{rideId}"

    fun activityDetailRoute(rideId: String): String =
        "activity_detail/${Uri.encode(rideId)}"
}

/**
 * Five primary bottom-navigation tabs inside the main application shell.
 */
enum class BottomNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME(
        route = "tab_home",
        label = "Home",
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    MAP(
        route = "tab_map",
        label = "Map",
        selectedIcon = Icons.Rounded.Map,
        unselectedIcon = Icons.Outlined.Map
    ),
    REPORT(
        route = "tab_report",
        label = "Report",
        selectedIcon = Icons.Rounded.AddAlert,
        unselectedIcon = Icons.Outlined.AddAlert
    ),
    ACTIVITY(
        route = "tab_activity",
        label = "Activity",
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History
    ),
    SETTINGS(
        route = "tab_settings",
        label = "Settings",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
}
