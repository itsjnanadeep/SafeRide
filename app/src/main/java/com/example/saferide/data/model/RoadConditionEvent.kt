package com.example.saferide.data.model

/**
 * Raw 3-axis accelerometer reading in m/s^2 (including gravity) fed into signal processing.
 */
data class RawAccelerometerSample(
    val xMps2: Float,
    val yMps2: Float,
    val zMps2: Float,
    val timestampMillis: Long
)

/**
 * High-pass filtered sample after gravity removal.
 * Magnitude is orientation-independent so phone mount/pocket rotation stays supported.
 */
data class ProcessedAccelerometerSample(
    val linearXMps2: Float,
    val linearYMps2: Float,
    val linearZMps2: Float,
    val linearMagnitudeMps2: Float,
    val timestampMillis: Long
)

enum class RoadConditionEventType(val label: String) {
    POSSIBLE_IMPACT("Possible Impact"),
    ROUGH_ROAD("Rough Road Vibration")
}

enum class RoadConditionSeverity(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

enum class RoadConditionConfidence(val label: String) {
    LOW("Low Confidence"),
    MEDIUM("Medium Confidence"),
    HIGH("High Confidence")
}

enum class RoadConditionSource {
    ACCELEROMETER
}

/**
 * All accelerometer events remain unverified observations unless a future milestone adds
 * multi-rider confirmation or moderation. Sensor events never alter the verified hazard CSV.
 */
enum class RoadConditionVerificationStatus(val label: String) {
    UNVERIFIED("Unverified Observation")
}

/**
 * Unverified sensor observation of unusual road conditions recorded during an active ride.
 * Designed to stay extensible for future community reporting without storing raw sensor streams.
 */
data class RoadConditionEvent(
    val id: String,
    val rideSessionId: String,
    val timestampMillis: Long,
    val latitude: Double?,
    val longitude: Double?,
    val eventType: RoadConditionEventType,
    val peakLinearAccelerationMps2: Float,
    val severity: RoadConditionSeverity,
    val confidenceLevel: RoadConditionConfidence,
    val confidenceScore: Float,
    val gpsAccuracyMeters: Float?,
    val speedMetersPerSecond: Float?,
    val source: RoadConditionSource = RoadConditionSource.ACCELEROMETER,
    val verificationStatus: RoadConditionVerificationStatus = RoadConditionVerificationStatus.UNVERIFIED,
    val clusteredSampleCount: Int = 1
)

/**
 * Persisted local user preference for accelerometer road-condition monitoring.
 */
data class RoadConditionMonitoringPreferences(
    val monitoringEnabled: Boolean = true
)

/**
 * Live sensor monitoring status exposed to Settings and HomeScreen.
 */
data class RoadConditionMonitorState(
    val isSensorAvailable: Boolean = true,
    val isPreferenceEnabled: Boolean = true,
    val isActivelyMonitoring: Boolean = false,
    val activeRideSessionId: String? = null,
    val statusMessage: String = "Monitoring starts when a ride begins."
)

/**
 * Centralized, configurable signal-processing and classification thresholds.
 *
 * NOTE: These conservative values are initial heuristic baselines—not scientifically
 * calibrated across motorcycle suspensions or road surfaces—and will require tuning
 * from real physical road-ride telemetry.
 */
data class RoadConditionConfig(
    val gravityLowPassAlpha: Float = 0.90f,
    val noiseFloorMps2: Float = 0.6f,
    val impactThresholdMps2: Float = 8.5f,
    val mediumImpactThresholdMps2: Float = 12.5f,
    val highImpactThresholdMps2: Float = 18.0f,
    val impactClusterWindowMillis: Long = 350L,
    val impactCooldownMillis: Long = 2_500L,
    val roughWindowMillis: Long = 2_000L,
    val roughPeakThresholdMps2: Float = 3.2f,
    val roughMediumPeakThresholdMps2: Float = 5.2f,
    val roughHighPeakThresholdMps2: Float = 7.0f,
    val minRoughPeakCount: Int = 5,
    val minRoughPeakSpacingMillis: Long = 120L,
    val roughCooldownMillis: Long = 5_000L,
    val maxGpsAgeMillis: Long = 15_000L,
    val goodGpsAccuracyMeters: Float = 20f,
    val acceptableGpsAccuracyMeters: Float = 30f,
    val minRidingSpeedMps: Float = 1.2f,
    val maxEventsInMemory: Int = 100
)
