package com.example.saferide.data.model

/**
 * Represents whether device location and ride sensors are connected.
 */
enum class SensorConnectionState(val label: String) {
    NOT_CONNECTED("Not Connected")
}

/**
 * Represents the current ride tracking status.
 */
enum class RideTrackingState(val label: String) {
    INACTIVE_NOT_CONNECTED("Inactive • Tracking Not Connected")
}

/**
 * Static educational road-safety tip for motorcycle riders.
 */
data class SafetyTip(
    val id: String,
    val title: String,
    val description: String
)

/**
 * Describes a planned hazard category shown in informational previews.
 */
data class HazardCategoryInfo(
    val title: String,
    val description: String
)

/**
 * Initial dashboard snapshot displayed on the Home screen.
 */
data class HomeDashboardData(
    val gpsStatus: SensorConnectionState,
    val rideStatus: RideTrackingState,
    val locationSummary: String,
    val nearbyHazardsNotice: String,
    val safetyTips: List<SafetyTip>
)
