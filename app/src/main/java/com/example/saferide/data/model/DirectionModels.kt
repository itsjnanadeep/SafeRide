package com.example.saferide.data.model

/**
 * Travel direction estimated purely from successive valid GPS coordinates
 * (never inferred from a stationary device compass).
 */
data class TravelDirectionState(
    val bearingDegrees: Double? = null,
    val isReliable: Boolean = false,
    val statusMessage: String = "Move forward with GPS active to estimate travel direction."
)

enum class HazardDetectionPriority {
    HIGH,
    STANDARD
}

/**
 * Active hazard detected within the rider's forward travel corridor.
 */
data class ForwardHazardDetection(
    val hazard: RoadHazard,
    val distanceMeters: Float,
    val bearingFromRiderDegrees: Double,
    val angularOffsetDegrees: Double,
    val priority: HazardDetectionPriority,
    val isNewDetection: Boolean
)

/**
 * Complete direction-aware hazard evaluation for the rider's current GPS state.
 * Distinguishes hazards ahead inside the corridor from ordinary nearby hazards outside it.
 */
data class HazardDetectionEvaluation(
    val directionState: TravelDirectionState = TravelDirectionState(),
    val aheadHazards: List<ForwardHazardDetection> = emptyList(),
    val newlyDetectedAheadHazards: List<ForwardHazardDetection> = emptyList(),
    val prioritizedHighSeverityHazard: ForwardHazardDetection? = null,
    val nearbyOutsideCorridorHazards: List<NearbyHazard> = emptyList(),
    val detectionRadiusMeters: Double = 300.0,
    val corridorHalfAngleDegrees: Double = 45.0
)
