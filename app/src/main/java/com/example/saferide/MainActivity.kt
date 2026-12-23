package com.example.saferide

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.saferide.navigation.SafeRideNavHost
import com.example.saferide.ui.theme.SafeRideTheme

/**
 * Single entry Activity that hosts the SafeRide Compose theme and navigation graph.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as SafeRideApplication).container
        setContent {
            SafeRideTheme {
                SafeRideNavHost(appContainer = appContainer)
            }
        }
    }
}
