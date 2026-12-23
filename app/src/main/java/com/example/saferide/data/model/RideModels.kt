package com.example.saferide.data.model

/**
 * Live GPS status shown on the Home dashboard during and outside rides.
 */
enum class GpsTrackingStatus(val label: String) {
    INACTIVE("Inactive"),
    SEARCHING("Searching"),
    ACTIVE("GPS Active"),
    UNAVAILABLE("GPS Unavailable"),
    PERMISSION_DENIED("Permission Needed"),
    PERMISSION_PERMANENTLY_DENIED("Permission Blocked"),
    GPS_DISABLED("GPS Disabled")
}

/**
 * Framework-independent representation of a raw GPS sample for filtering and unit testing.
 */
data class RawLocationSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val speedMetersPerSecond: Float?,
    val timestampMillis: Long,
    val elapsedRealtimeNanos: Long
)

/**
 * Filtered, in-memory location snapshot displayed on the Home screen while a ride is active.
 */
data class AcceptedLocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestampMillis: Long,
    val isMoving: Boolean,
    val speedMetersPerSecond: Float? = null
)

enum class LocationRejectionReason {
    STALE,
    INACCURATE_OR_MISSING
}

/**
 * Decision produced by [com.example.saferide.domain.LocationFixEvaluator].
 */
sealed interface LocationFilterResult {
    data class Accepted(
        val displayFix: AcceptedLocationFix,
        val distanceDeltaMeters: Float,
        val isMeaningfulMovement: Boolean
    ) : LocationFilterResult

    data class Rejected(val reason: LocationRejectionReason) : LocationFilterResult
}

/**
 * In-memory state of the rider's active or inactive GPS ride session.
 */
data class RideTrackingUiState(
    val isRideActive: Boolean = false,
    val activeRideId: String? = null,
    val gpsStatus: GpsTrackingStatus = GpsTrackingStatus.INACTIVE,
    val statusMessage: String = "Location is only collected during an active ride.",
    val latestFix: AcceptedLocationFix? = null,
    val startFix: AcceptedLocationFix? = null,
    val rideStartTimeMillis: Long? = null,
    val maxSpeedMetersPerSecond: Float? = null,
    val travelDirection: TravelDirectionState = TravelDirectionState(),
    val elapsedSeconds: Long = 0L,
    val distanceMeters: Float = 0f,
    val errorMessage: String? = null
)

/**
 * Snapshot captured atomically when an active ride ends so persistence can record final
 * statistics even as live UI state resets cleanly.
 */
data class EndedRideSnapshot(
    val rideId: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val durationMillis: Long,
    val distanceMeters: Double,
    val averageSpeedMetersPerSecond: Double?,
    val maxSpeedMetersPerSecond: Double?,
    val startLatitude: Double?,
    val startLongitude: Double?,
    val endLatitude: Double?,
    val endLongitude: Double?
)
