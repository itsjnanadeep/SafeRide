package com.example.saferide.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideNavyTint
import com.example.saferide.ui.theme.SafeRideOutline
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSurface

/**
 * Compact pill badge used to display connection or ride state clearly.
 */
@Composable
fun StatusPill(
    label: String,
    modifier: Modifier = Modifier,
    dotColor: Color = SafeRideSecondaryText,
    backgroundColor: Color = SafeRideNavyTint,
    textColor: Color = SafeRideDarkNavy
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = backgroundColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = textColor
            )
        }
    }
}

/**
 * Rounded section card consistent across SafeRide screens.
 */
@Composable
fun SafeRideCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SafeRideSurface,
    borderColor: Color = SafeRideOutline,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        content()
    }
}

/**
 * Honest notice banner highlighting features scheduled for upcoming milestones.
 */
@Composable
fun NoticeBannerCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    accentColor: Color = SafeRideGold,
    containerColor: Color = SafeRideGoldSoft
) {
    SafeRideCard(
        modifier = modifier,
        containerColor = containerColor,
        borderColor = accentColor.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SafeRideDarkNavy),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SafeRideGold,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = SafeRideDarkNavy
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideNavy
                )
            }
        }
    }
}

/**
 * Centered empty state card used in placeholder tabs and unpopulated sections.
 */
@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    description: String,
    statusLabel: String,
    modifier: Modifier = Modifier
) {
    SafeRideCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(SafeRideNavyTint),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = SafeRideNavy,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            StatusPill(
                label = statusLabel,
                dotColor = SafeRideGold,
                backgroundColor = SafeRideGoldSoft,
                textColor = SafeRideDarkNavy
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = SafeRideDarkNavy,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = SafeRideSecondaryText,
                textAlign = TextAlign.Center
            )
        }
    }
}
