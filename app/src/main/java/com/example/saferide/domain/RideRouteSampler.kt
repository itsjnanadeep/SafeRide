package com.example.saferide.domain

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.RideRoutePoint

/**
 * Downsamples active ride GPS fixes before Room persistence so route storage remains compact
 * and stationary drift never clutters recorded paths.
 */
class RideRouteSampler(
    private val minIntervalMillis: Long = DEFAULT_MIN_INTERVAL_MS,
    private val minDistanceMeters: Float = DEFAULT_MIN_DISTANCE_METERS,
    private val maxAccuracyMeters: Float = DEFAULT_MAX_ACCURACY_METERS
) {
    private var lastRideId: String? = null
    private var lastPoint: RideRoutePoint? = null

    @Synchronized
    fun reset() {
        lastRideId = null
        lastPoint = null
    }

    @Synchronized
    fun considerFix(
        rideId: String,
        fix: AcceptedLocationFix
    ): RideRoutePoint? {
        if (rideId.isBlank() ||
            !fix.latitude.isFinite() || fix.latitude !in -90.0..90.0 ||
            !fix.longitude.isFinite() || fix.longitude !in -180.0..180.0 ||
            !fix.accuracyMeters.isFinite() || fix.accuracyMeters <= 0f || fix.accuracyMeters > maxAccuracyMeters
        ) {
            return null
        }

        if (lastRideId != rideId) {
            lastRideId = rideId
            lastPoint = null
        }

        val previous = lastPoint
        if (previous == null) {
            val firstPoint = RideRoutePoint(
                rideId = rideId,
                latitude = fix.latitude,
                longitude = fix.longitude,
                timestampMillis = fix.timestampMillis,
                accuracyMeters = fix.accuracyMeters,
                speedMetersPerSecond = fix.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0f }
            )
            lastPoint = firstPoint
            return firstPoint
        }

        val elapsed = fix.timestampMillis - previous.timestampMillis
        if (elapsed <= 0L) {
            return null
        }

        val distance = LocationFixEvaluator.haversineDistanceMeters(
            lat1 = previous.latitude,
            lon1 = previous.longitude,
            lat2 = fix.latitude,
            lon2 = fix.longitude
        )

        val shouldSample = (fix.isMoving && distance >= minDistanceMeters) ||
            (elapsed >= minIntervalMillis && (fix.isMoving || distance >= minDistanceMeters))

        if (!shouldSample) {
            return null
        }

        val nextPoint = RideRoutePoint(
            rideId = rideId,
            latitude = fix.latitude,
            longitude = fix.longitude,
            timestampMillis = fix.timestampMillis,
            accuracyMeters = fix.accuracyMeters,
            speedMetersPerSecond = fix.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0f }
        )
        lastPoint = nextPoint
        return nextPoint
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 12_000L
        const val DEFAULT_MIN_DISTANCE_METERS = 15f
        const val DEFAULT_MAX_ACCURACY_METERS = 30f
    }
}
