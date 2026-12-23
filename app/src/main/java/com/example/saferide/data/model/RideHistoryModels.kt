package com.example.saferide.data.model

/**
 * Lifecycle state of a persisted ride record in Room.
 */
enum class RideStatus {
    ACTIVE,
    COMPLETED,
    INTERRUPTED
}

/**
 * User-account data isolation scope for querying ride history.
 */
sealed interface RideUserScope {
    data object None : RideUserScope
    data object Preview : RideUserScope
    data class Authenticated(val uid: String) : RideUserScope
}

enum class RideSortOption(val label: String) {
    MOST_RECENT("Most Recent"),
    OLDEST("Oldest First"),
    LONGEST_DISTANCE("Longest Distance")
}

enum class RideDateFilter(val label: String, val windowDays: Int?) {
    ALL("All Dates", null),
    LAST_7_DAYS("Last 7 Days", 7),
    LAST_30_DAYS("Last 30 Days", 30)
}

/**
 * Clean UI/domain summary of a persisted ride with its observation count.
 */
data class RideHistorySummary(
    val rideId: String,
    val userId: String?,
    val startTimeMillis: Long,
    val endTimeMillis: Long?,
    val durationMillis: Long,
    val distanceMeters: Double,
    val averageSpeedMetersPerSecond: Double?,
    val maxSpeedMetersPerSecond: Double?,
    val startLatitude: Double?,
    val startLongitude: Double?,
    val endLatitude: Double?,
    val endLongitude: Double?,
    val status: RideStatus,
    val createdAtMillis: Long,
    val eventCount: Int
)

/**
 * Sampled GPS breadcrumb recorded during an active ride (never invented from start/end only).
 */
data class RideRoutePoint(
    val id: Long = 0L,
    val rideId: String,
    val latitude: Double,
    val longitude: Double,
    val timestampMillis: Long,
    val accuracyMeters: Float,
    val speedMetersPerSecond: Float?
)

/**
 * Individual ride record paired with its chronological unverified sensor observations
 * and sampled GPS route points.
 */
data class RideHistoryDetail(
    val ride: RideHistorySummary,
    val events: List<RoadConditionEvent>,
    val routePoints: List<RideRoutePoint> = emptyList()
)

/**
 * Aggregate analytics derived strictly from persisted ride records.
 * Completed rides contribute to distance, riding time, and averages; interrupted rides
 * remain counted separately so incomplete sessions never skew duration/distance averages.
 */
data class RideAnalyticsSummary(
    val totalRidesCount: Int = 0,
    val completedRidesCount: Int = 0,
    val interruptedRidesCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val totalRidingTimeMillis: Long = 0L,
    val averageDurationMillis: Long = 0L,
    val averageDistanceMeters: Double = 0.0,
    val totalSensorObservations: Int = 0
)
