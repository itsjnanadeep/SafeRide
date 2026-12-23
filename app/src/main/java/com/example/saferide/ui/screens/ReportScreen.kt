package com.example.saferide.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.saferide.data.model.CommunityIntelligenceStatus
import com.example.saferide.ui.components.EmptyStateCard
import com.example.saferide.ui.components.SafeRideCard
import com.example.saferide.ui.components.StatusPill
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideNavyTint
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideTheme

/**
 * Placeholder Report tab explaining upcoming crowdsourced hazard submission capabilities.
 */
@Composable
fun ReportScreen(
    communityStatus: CommunityIntelligenceStatus = CommunityIntelligenceStatus(),
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SafeRideBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Report Hazard",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SafeRideDarkNavy
                )
                Text(
                    text = "Crowdsourced road safety",
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )
            }
            StatusPill(
                label = "Not Connected",
                dotColor = SafeRideGold,
                backgroundColor = SafeRideGoldSoft,
                textColor = SafeRideDarkNavy
            )
        }

        EmptyStateCard(
            icon = Icons.Rounded.AddAlert,
            title = "Hazard Reporting Not Connected Yet",
            description = "Submitting road hazards requires GPS coordinates, Cloud Firestore, and Firebase Storage for photos. Those services will be wired in upcoming milestones.",
            statusLabel = "Submission Unavailable"
        )

        Text(
            text = "Automatic Crowd Intelligence",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlannedStepRow(
                    icon = Icons.Rounded.Hub,
                    title = if (communityStatus.isContributionOptedIn) {
                        "Anonymous Observation Contribution: ON"
                    } else {
                        "Anonymous Observation Contribution: OFF"
                    },
                    subtitle = "Queued observations: ${communityStatus.queuedObservationCount} • Cached community hazards: ${communityStatus.syncedCommunityHazardCount} (${communityStatus.confirmedCommunityHazardCount} confirmed). Manage consent in Settings."
                )
            }
        }

        Text(
            text = "Planned Manual Photo Reporting",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PlannedStepRow(
                    icon = Icons.Rounded.MyLocation,
                    title = "1. Tag Exact GPS Location",
                    subtitle = "Automatically attach road coordinates via Android Location Services."
                )
                PlannedStepRow(
                    icon = Icons.Rounded.CameraAlt,
                    title = "2. Add Hazard Photo (Optional)",
                    subtitle = "Capture road damage and store images in Firebase Storage."
                )
                PlannedStepRow(
                    icon = Icons.Rounded.CloudUpload,
                    title = "3. Sync to Community Feed",
                    subtitle = "Publish verified hazards to Cloud Firestore to warn nearby riders."
                )
            }
        }
    }
}

@Composable
private fun PlannedStepRow(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SafeRideNavyTint),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SafeRideNavy,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = SafeRideDarkNavy
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SafeRideSecondaryText
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ReportScreenPreview() {
    SafeRideTheme {
        ReportScreen()
    }
}
