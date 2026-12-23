package com.example.saferide.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.saferide.data.model.RideHistoryDetail
import com.example.saferide.data.model.RideStatus
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.ui.components.EmptyStateCard
import com.example.saferide.ui.components.NoticeBannerCard
import com.example.saferide.ui.components.SafeRideCard
import com.example.saferide.ui.components.StatusPill
import com.example.saferide.ui.theme.SafeRideBackground
import com.example.saferide.ui.theme.SafeRideDarkNavy
import com.example.saferide.ui.theme.SafeRideError
import com.example.saferide.ui.theme.SafeRideErrorContainer
import com.example.saferide.ui.theme.SafeRideGold
import com.example.saferide.ui.theme.SafeRideGoldSoft
import com.example.saferide.ui.theme.SafeRideNavy
import com.example.saferide.ui.theme.SafeRideNavyTint
import com.example.saferide.ui.theme.SafeRideOutline
import com.example.saferide.ui.theme.SafeRideSecondaryText
import com.example.saferide.ui.theme.SafeRideSuccess
import java.util.Locale

/**
 * Displays complete persisted details for a single ride and its chronological timeline
 * of unverified accelerometer road-condition observations.
 */
@Composable
fun RideDetailScreen(
    detail: RideHistoryDetail?,
    onBackClick: () -> Unit,
    onViewRouteOnMap: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SafeRideBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Activity",
                    tint = SafeRideDarkNavy
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ride Details",
                    style = MaterialTheme.typography.headlineSmall,
                    color = SafeRideDarkNavy
                )
                Text(
                    text = detail?.ride?.let { formatRideDate(it.startTimeMillis) } ?: "Offline Ride Record",
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )
            }
        }

        if (detail == null) {
            EmptyStateCard(
                icon = Icons.Rounded.Info,
                title = "Ride Not Found",
                description = "This ride record could not be loaded for the current account.",
                statusLabel = "Unavailable"
            )
            return@Column
        }

        val ride = detail.ride
        val isInterrupted = ride.status == RideStatus.INTERRUPTED

        if (isInterrupted) {
            NoticeBannerCard(
                icon = Icons.Rounded.Info,
                title = "Interrupted Session Recovered",
                message = "The app or system ended this ride unexpectedly. Distance, duration, and sensor observations collected up to that point were preserved.",
                accentColor = SafeRideError,
                containerColor = SafeRideErrorContainer
            )
        }

        // Summary stats card
        SafeRideCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Trip Summary",
                        style = MaterialTheme.typography.titleMedium,
                        color = SafeRideDarkNavy
                    )
                    StatusPill(
                        label = when (ride.status) {
                            RideStatus.COMPLETED -> "Completed"
                            RideStatus.INTERRUPTED -> "Interrupted"
                            RideStatus.ACTIVE -> "Active"
                        },
                        dotColor = if (isInterrupted) SafeRideError else SafeRideSuccess,
                        backgroundColor = if (isInterrupted) SafeRideErrorContainer else SafeRideGoldSoft,
                        textColor = SafeRideDarkNavy
                    )
                }

                HorizontalDivider(color = SafeRideOutline)

                DetailPairRow(
                    leftLabel = "Start Time",
                    leftValue = formatRideTime(ride.startTimeMillis),
                    rightLabel = "End Time",
                    rightValue = ride.endTimeMillis?.let { formatRideTime(it) } ?: "Not recorded"
                )
                DetailPairRow(
                    leftLabel = "Duration",
                    leftValue = formatRideDuration(ride.durationMillis),
                    rightLabel = "Distance",
                    rightValue = formatRideDistance(ride.distanceMeters)
                )
                DetailPairRow(
                    leftLabel = "Average Speed",
                    leftValue = formatSpeedKmh(ride.averageSpeedMetersPerSecond),
                    rightLabel = "Max Speed",
                    rightValue = formatSpeedKmh(ride.maxSpeedMetersPerSecond)
                )
                DetailPairRow(
                    leftLabel = "Observations",
                    leftValue = "${detail.events.size} event${if (detail.events.size == 1) "" else "s"}",
                    rightLabel = "Recorded Route",
                    rightValue = if (detail.routePoints.isNotEmpty()) {
                        "${detail.routePoints.size} GPS points"
                    } else {
                        "No route points saved"
                    }
                )

                Button(
                    onClick = { onViewRouteOnMap(ride.rideId) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SafeRideNavy,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (detail.routePoints.isNotEmpty()) {
                            "View Route on Map"
                        } else {
                            "Open on Map (No Saved Route)"
                        }
                    )
                }
            }
        }

        // Observation timeline
        Text(
            text = "Road-Condition Timeline",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        NoticeBannerCard(
            icon = Icons.Rounded.Sensors,
            title = "Unverified Sensor Observations",
            message = "Accelerometer detections indicate bumps or rough vibrations recorded during the ride. They are NOT confirmed potholes or verified road hazards.",
            accentColor = SafeRideGold,
            containerColor = SafeRideGoldSoft
        )

        if (detail.events.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Rounded.Sensors,
                title = "No Road Events Recorded",
                description = "No unusual impacts or repeated rough-road vibrations were detected during this ride.",
                statusLabel = "0 Events"
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                detail.events.forEach { event ->
                    RoadConditionTimelineCard(event = event)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DetailPairRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = leftLabel,
                style = MaterialTheme.typography.labelSmall,
                color = SafeRideSecondaryText
            )
            Text(
                text = leftValue,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = SafeRideDarkNavy
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rightLabel,
                style = MaterialTheme.typography.labelSmall,
                color = SafeRideSecondaryText
            )
            Text(
                text = rightValue,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = SafeRideDarkNavy
            )
        }
    }
}

@Composable
private fun RoadConditionTimelineCard(
    event: RoadConditionEvent
) {
    val severityColor = when (event.severity) {
        RoadConditionSeverity.HIGH -> SafeRideError
        RoadConditionSeverity.MEDIUM -> SafeRideGold
        RoadConditionSeverity.LOW -> SafeRideSuccess
    }
    val confidenceText = when (event.confidenceLevel) {
        RoadConditionConfidence.HIGH -> "High Confidence"
        RoadConditionConfidence.MEDIUM -> "Medium Confidence"
        RoadConditionConfidence.LOW -> "Low Confidence"
    }

    SafeRideCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = event.eventType.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = SafeRideDarkNavy
                    )
                    Text(
                        text = "${formatRideDate(event.timestampMillis)} • ${formatRideTime(event.timestampMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                }
                StatusPill(
                    label = String.format(Locale.US, "%.1f m/s²", event.peakLinearAccelerationMps2),
                    dotColor = severityColor,
                    backgroundColor = SafeRideNavyTint,
                    textColor = SafeRideDarkNavy
                )
            }

            HorizontalDivider(color = SafeRideOutline)

            DetailPairRow(
                leftLabel = "Severity & Confidence",
                leftValue = "${event.severity.label} • $confidenceText",
                rightLabel = "Verification Status",
                rightValue = event.verificationStatus.label
            )
            DetailPairRow(
                leftLabel = "GPS Location",
                leftValue = formatCoordinates(event.latitude, event.longitude),
                rightLabel = "Speed / Accuracy",
                rightValue = "${formatSpeedKmh(event.speedMetersPerSecond?.toDouble())} • ${event.gpsAccuracyMeters?.let { "±${it.toInt()} m" } ?: "--"}"
            )
        }
    }
}

private fun formatCoordinates(lat: Double?, lon: Double?): String {
    if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) {
        return "Location unavailable"
    }
    return String.format(Locale.US, "%.5f, %.5f", lat, lon)
}
