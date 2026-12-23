package com.example.saferide.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.saferide.data.model.RideAnalyticsSummary
import com.example.saferide.data.model.RideDateFilter
import com.example.saferide.data.model.RideHistorySummary
import com.example.saferide.data.model.RideSortOption
import com.example.saferide.data.model.RideStatus
import com.example.saferide.data.model.RideUserScope
import com.example.saferide.ui.components.EmptyStateCard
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
import com.example.saferide.ui.theme.SafeRideTheme
import com.example.saferide.ui.viewmodel.ActivityUiState
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline-first Activity dashboard showing persisted ride analytics, sort/date controls,
 * and ride-history cards (completed vs interrupted) isolated by active user scope.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityScreen(
    uiState: ActivityUiState = ActivityUiState(),
    onSortOptionSelected: (RideSortOption) -> Unit = {},
    onDateFilterSelected: (RideDateFilter) -> Unit = {},
    onRideSelected: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val analytics = uiState.analytics
    val scopeBadge = when (uiState.userScope) {
        is RideUserScope.Authenticated -> "Offline History • Account"
        RideUserScope.Preview -> "Offline History • Preview"
        RideUserScope.None -> "History Locked"
    }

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
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Activity",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SafeRideDarkNavy
                )
                Text(
                    text = "Offline ride history & road observations",
                    style = MaterialTheme.typography.bodySmall,
                    color = SafeRideSecondaryText
                )
            }
            StatusPill(
                label = scopeBadge,
                dotColor = if (uiState.userScope is RideUserScope.None) SafeRideSecondaryText else SafeRideSuccess,
                backgroundColor = SafeRideNavyTint,
                textColor = SafeRideDarkNavy
            )
        }

        // Analytics summary cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ActivityMetricCard(
                label = "Total Rides",
                value = analytics.totalRidesCount.toString(),
                subtitle = "${analytics.completedRidesCount} done • ${analytics.interruptedRidesCount} int.",
                modifier = Modifier.weight(1f)
            )
            ActivityMetricCard(
                label = "Total Distance",
                value = formatRideDistance(analytics.totalDistanceMeters),
                subtitle = "Completed rides",
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ActivityMetricCard(
                label = "Riding Time",
                value = formatRideDuration(analytics.totalRidingTimeMillis),
                subtitle = "Avg: ${formatRideDuration(analytics.averageDurationMillis)}",
                modifier = Modifier.weight(1f)
            )
            ActivityMetricCard(
                label = "Sensor Events",
                value = analytics.totalSensorObservations.toString(),
                subtitle = "Unverified total",
                modifier = Modifier.weight(1f)
            )
        }

        if (analytics.completedRidesCount > 0 || analytics.interruptedRidesCount > 0) {
            SafeRideCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Avg Completed Distance",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                    Text(
                        text = formatRideDistance(analytics.averageDistanceMeters),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = SafeRideDarkNavy
                    )
                }
            }
        }

        // Sorting & Date Filter controls
        SafeRideCard {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Sort & Filter",
                    style = MaterialTheme.typography.titleSmall,
                    color = SafeRideDarkNavy
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RideSortOption.entries.forEach { option ->
                        FilterChip(
                            selected = uiState.sortOption == option,
                            onClick = { onSortOptionSelected(option) },
                            label = { Text(option.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SafeRideGoldSoft,
                                selectedLabelColor = SafeRideDarkNavy,
                                containerColor = SafeRideBackground,
                                labelColor = SafeRideNavy
                            )
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RideDateFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = uiState.dateFilter == filter,
                            onClick = { onDateFilterSelected(filter) },
                            label = { Text(filter.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SafeRideNavyTint,
                                selectedLabelColor = SafeRideDarkNavy,
                                containerColor = SafeRideBackground,
                                labelColor = SafeRideSecondaryText
                            )
                        )
                    }
                }
            }
        }

        // Ride History List or Honest Empty State
        Text(
            text = "Ride History",
            style = MaterialTheme.typography.titleLarge,
            color = SafeRideDarkNavy
        )

        if (uiState.totalPersistedHistoryCount == 0) {
            EmptyStateCard(
                icon = Icons.Rounded.History,
                title = "No Recorded Rides Yet",
                description = "Start a ride from Home to save your trip duration, distance, speed summary, and any unverified road-condition observations offline.",
                statusLabel = "Offline Storage Ready"
            )
        } else if (uiState.visibleRides.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Rounded.History,
                title = "No Rides in Selected Date Range",
                description = "Try switching back to All Dates to view your ${uiState.totalPersistedHistoryCount} saved ride(s).",
                statusLabel = "Filter Active"
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                uiState.visibleRides.forEach { ride ->
                    RideHistoryListCard(
                        ride = ride,
                        onClick = { onRideSelected(ride.rideId) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun ActivityMetricCard(
    label: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    SafeRideCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = SafeRideSecondaryText
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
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

@Composable
private fun RideHistoryListCard(
    ride: RideHistorySummary,
    onClick: () -> Unit
) {
    val isInterrupted = ride.status == RideStatus.INTERRUPTED
    val statusLabel = if (isInterrupted) "Interrupted" else "Completed"
    val statusDot = if (isInterrupted) SafeRideError else SafeRideSuccess
    val statusBg = if (isInterrupted) SafeRideErrorContainer else SafeRideGoldSoft

    SafeRideCard(
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SafeRideNavyTint),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TwoWheeler,
                            contentDescription = null,
                            tint = SafeRideNavy,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = formatRideDate(ride.startTimeMillis),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = SafeRideDarkNavy
                        )
                        Text(
                            text = "Started ${formatRideTime(ride.startTimeMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SafeRideSecondaryText
                        )
                    }
                }
                StatusPill(
                    label = statusLabel,
                    dotColor = statusDot,
                    backgroundColor = statusBg,
                    textColor = SafeRideDarkNavy
                )
            }

            HorizontalDivider(color = SafeRideOutline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                RideStatColumn(
                    label = "Duration",
                    value = formatRideDuration(ride.durationMillis),
                    modifier = Modifier.weight(1f)
                )
                RideStatColumn(
                    label = "Distance",
                    value = formatRideDistance(ride.distanceMeters),
                    modifier = Modifier.weight(1f)
                )
                RideStatColumn(
                    label = "Avg Speed",
                    value = formatSpeedKmh(ride.averageSpeedMetersPerSecond),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = SafeRideSecondaryText,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${ride.eventCount} unverified observation${if (ride.eventCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafeRideSecondaryText
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "View Details",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = SafeRideNavy
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = SafeRideNavy,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RideStatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SafeRideSecondaryText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = SafeRideDarkNavy
        )
    }
}

internal fun formatRideDate(millis: Long): String {
    return DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(millis))
}

internal fun formatRideTime(millis: Long): String {
    return DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()).format(Date(millis))
}

internal fun formatRideDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%dh %02dm", hours, minutes)
    } else if (minutes > 0L) {
        String.format(Locale.US, "%dm %02ds", minutes, seconds)
    } else {
        String.format(Locale.US, "%ds", seconds)
    }
}

internal fun formatRideDistance(distanceMeters: Double): String {
    val safe = distanceMeters.coerceAtLeast(0.0)
    return if (safe >= 1000.0) {
        String.format(Locale.US, "%.2f km", safe / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", safe)
    }
}

internal fun formatSpeedKmh(speedMps: Double?): String {
    if (speedMps == null || !speedMps.isFinite() || speedMps < 0.0) return "--"
    val kmh = speedMps * 3.6
    return String.format(Locale.US, "%.1f km/h", kmh)
}

@Preview(showBackground = true)
@Composable
private fun ActivityScreenPreview() {
    SafeRideTheme {
        ActivityScreen(
            uiState = ActivityUiState(
                userScope = RideUserScope.Authenticated("uid-1"),
                analytics = RideAnalyticsSummary(
                    totalRidesCount = 2,
                    completedRidesCount = 1,
                    interruptedRidesCount = 1,
                    totalDistanceMeters = 8_450.0,
                    totalRidingTimeMillis = 920_000L,
                    averageDurationMillis = 920_000L,
                    averageDistanceMeters = 8_450.0,
                    totalSensorObservations = 3
                )
            )
        )
    }
}
