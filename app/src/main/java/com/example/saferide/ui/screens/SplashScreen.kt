package com.example.saferide.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.saferide.ui.components.SafeRideEmblem
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.SessionMode
import kotlinx.coroutines.delay

/**
 * Branded launch screen displaying SafeRide identity while checking persisted auth state.
 */
@Composable
fun SplashScreen(
    sessionMode: SessionMode,
    onNavigateToHome: () -> Unit,
    onNavigateToLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    var minDelayElapsed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(1400L)
        minDelayElapsed = true
    }

    LaunchedEffect(minDelayElapsed, sessionMode) {
        if (!minDelayElapsed || sessionMode is SessionMode.Loading) return@LaunchedEffect
        when (sessionMode) {
            is SessionMode.Authenticated -> onNavigateToHome()
            SessionMode.Unauthenticated,
            SessionMode.Preview -> onNavigateToLogin()
            SessionMode.Loading -> Unit
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(SafeRideNavy, SafeRideDarkNavy)
                )
            )
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            SafeRideEmblem(size = 104.dp)
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "SafeRide",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Ride Safe. Stay Aware.",
                style = MaterialTheme.typography.titleMedium,
                color = SafeRideGold,
                textAlign = TextAlign.Center
            )
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LinearProgressIndicator(
                modifier = Modifier
                    .width(140.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50)),
                color = SafeRideGold,
                trackColor = Color.White.copy(alpha = 0.18f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Motorcycle Road Safety Companion",
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SplashScreenPreview() {
    SafeRideTheme {
        SplashScreen(
            sessionMode = SessionMode.Loading,
            onNavigateToHome = {},
            onNavigateToLogin = {}
        )
    }
}
