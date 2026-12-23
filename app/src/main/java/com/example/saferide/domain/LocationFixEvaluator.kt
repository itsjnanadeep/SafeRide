package com.example.saferide.domain

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.LocationFilterResult
import com.example.saferide.data.model.LocationRejectionReason
import com.example.saferide.data.model.RawLocationSample
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Filters raw GPS samples by freshness, accuracy, and stationary drift.
 * Pure Kotlin so behavior can be unit-tested without Android framework classes.
 */
class LocationFixEvaluator(
    private val maxAccuracyMeters: Float = DEFAULT_MAX_ACCURACY_METERS,
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
    private val minMovementMeters: Float = DEFAULT_MIN_MOVEMENT_METERS,
    private val minMovingSpeedMps: Float = DEFAULT_MIN_MOVING_SPEED_MPS
) {
    private var anchoredSample: RawLocationSample? = null

    fun reset() {
        anchoredSample = null
    }

    fun evaluate(
        sample: RawLocationSample,
        nowElapsedRealtimeNanos: Long,
        nowEpochMillis: Long
    ): LocationFilterResult {
        val ageMillis = if (sample.elapsedRealtimeNanos > 0L && nowElapsedRealtimeNanos > 0L) {
            (nowElapsedRealtimeNanos - sample.elapsedRealtimeNanos) / 1_000_000L
        } else {
            nowEpochMillis - sample.timestampMillis
        }

        if (ageMillis > maxAgeMillis || ageMillis < -FUTURE_TOLERANCE_MILLIS) {
            return LocationFilterResult.Rejected(LocationRejectionReason.STALE)
        }

        val accuracy = sample.accuracyMeters
        if (accuracy == null || accuracy <= 0f || accuracy > maxAccuracyMeters) {
            return LocationFilterResult.Rejected(LocationRejectionReason.INACCURATE_OR_MISSING)
        }

        val previousAnchor = anchoredSample
        if (previousAnchor == null) {
            anchoredSample = sample
            return LocationFilterResult.Accepted(
                displayFix = AcceptedLocationFix(
                    latitude = sample.latitude,
                    longitude = sample.longitude,
                    accuracyMeters = accuracy,
                    timestampMillis = sample.timestampMillis,
                    isMoving = false,
                    speedMetersPerSecond = sample.speedMetersPerSecond
                ),
                distanceDeltaMeters = 0f,
                isMeaningfulMovement = true
            )
        }

        val distance = haversineDistanceMeters(
            lat1 = previousAnchor.latitude,
            lon1 = previousAnchor.longitude,
            lat2 = sample.latitude,
            lon2 = sample.longitude
        )
        val movementThreshold = maxOf(minMovementMeters, accuracy * 0.6f)
        val speedSupportsMovement = sample.speedMetersPerSecond == null ||
            sample.speedMetersPerSecond >= minMovingSpeedMps

        return if (distance >= movementThreshold && speedSupportsMovement) {
            anchoredSample = sample
            LocationFilterResult.Accepted(
                displayFix = AcceptedLocationFix(
                    latitude = sample.latitude,
                    longitude = sample.longitude,
                    accuracyMeters = accuracy,
                    timestampMillis = sample.timestampMillis,
                    isMoving = true,
                    speedMetersPerSecond = sample.speedMetersPerSecond
                ),
                distanceDeltaMeters = distance,
                isMeaningfulMovement = true
            )
        } else {
            // Keep anchored coordinates so stationary GPS jitter does not cause coordinate drift.
            LocationFilterResult.Accepted(
                displayFix = AcceptedLocationFix(
                    latitude = previousAnchor.latitude,
                    longitude = previousAnchor.longitude,
                    accuracyMeters = accuracy,
                    timestampMillis = sample.timestampMillis,
                    isMoving = false,
                    speedMetersPerSecond = sample.speedMetersPerSecond
                ),
                distanceDeltaMeters = 0f,
                isMeaningfulMovement = false
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_ACCURACY_METERS = 30f
        const val DEFAULT_MAX_AGE_MILLIS = 15_000L
        const val DEFAULT_MIN_MOVEMENT_METERS = 12f
        const val DEFAULT_MIN_MOVING_SPEED_MPS = 0.6f
        private const val FUTURE_TOLERANCE_MILLIS = 5_000L
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        fun haversineDistanceMeters(
            lat1: Double,
            lon1: Double,
            lat2: Double,
            lon2: Double
        ): Float {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val radLat1 = Math.toRadians(lat1)
            val radLat2 = Math.toRadians(lat2)

            val a = (sin(dLat / 2).pow(2) +
                cos(radLat1) * cos(radLat2) * sin(dLon / 2).pow(2)).coerceIn(0.0, 1.0)
            val c = 2 * asin(sqrt(a))
            return (EARTH_RADIUS_METERS * c).toFloat()
        }
    }
}
