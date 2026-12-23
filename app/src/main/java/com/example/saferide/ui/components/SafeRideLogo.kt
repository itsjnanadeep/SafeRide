package com.example.saferide.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideNavy

/**
 * Circular shield + motorcycle emblem used across SafeRide branding headers.
 */
@Composable
fun SafeRideEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(SafeRideNavy, SafeRideDarkNavy)
                )
            )
            .border(
                width = 2.dp,
                color = SafeRideGold,
                shape = RoundedCornerShape(size * 0.28f)
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = null,
            tint = SafeRideGold.copy(alpha = 0.22f),
            modifier = Modifier.size(size * 0.72f)
        )
        Icon(
            imageVector = Icons.Rounded.TwoWheeler,
            contentDescription = "SafeRide Logo",
            tint = SafeRideGold,
            modifier = Modifier.size(size * 0.48f)
        )
    }
}

/**
 * Compact horizontal SafeRide brand lockup for top bars and headers.
 */
@Composable
fun SafeRideBrandHeader(
    modifier: Modifier = Modifier,
    titleColor: Color = Color.White,
    subtitleColor: Color = SafeRideGold
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(SafeRideGold.copy(alpha = 0.16f))
                .border(1.5.dp, SafeRideGold, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.TwoWheeler,
                contentDescription = "SafeRide",
                tint = SafeRideGold,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = "SafeRide",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = titleColor
            )
            Text(
                text = "Ride Safe. Stay Aware.",
                style = MaterialTheme.typography.labelMedium,
                color = subtitleColor
            )
        }
    }
}
