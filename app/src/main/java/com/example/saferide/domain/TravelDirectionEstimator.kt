package com.example.saferide.domain

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.TravelDirectionState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Estimates travel bearing strictly from successive displaced valid GPS positions
 * rather than device compass sensors (which reflect phone mount/pocket orientation).
 *
 * Accuracy note: Geometric GPS bearing does not perform map-matching or snap to road links.
 * GPS multipath drift, slow speeds, intersections, and sharp curves can shift the estimated
 * heading temporarily, which is partially mitigated by displacement gating and circular EMA smoothing.
 */
class TravelDirectionEstimator(
    private val minDisplacementMeters: Float = DEFAULT_MIN_DISPLACEMENT_METERS,
    private val maxAccuracyMeters: Float = DEFAULT_MAX_ACCURACY_METERS,
    private val smoothingAlpha: Double = DEFAULT_SMOOTHING_ALPHA
) {
    private var anchorFix: AcceptedLocationFix? = null
    private var smoothedBearingDegrees: Double? = null

    fun reset() {
        anchorFix = null
        smoothedBearingDegrees = null
    }

    fun currentState(): TravelDirectionState {
        val bearing = smoothedBearingDegrees
        return if (bearing == null) {
            TravelDirectionState(
                bearingDegrees = null,
                isReliable = false,
                statusMessage = "Travel direction not yet reliable. Ride forward with GPS active."
            )
        } else {
            TravelDirectionState(
                bearingDegrees = bearing,
                isReliable = true,
                statusMessage = "Travel heading established (${bearing.toInt()}°)."
            )
        }
    }

    /**
     * Updates the estimated bearing using a filtered GPS fix.
     * Ignores stationary samples, tiny movements, and poor-accuracy fixes so GPS drift
     * does not invent a false heading.
     */
    fun update(
        fix: AcceptedLocationFix,
        isMeaningfulMovement: Boolean = fix.isMoving
    ): TravelDirectionState {
        if (!fix.latitude.isFinite() || !fix.longitude.isFinite() ||
            fix.accuracyMeters <= 0f || fix.accuracyMeters > maxAccuracyMeters
        ) {
            val current = smoothedBearingDegrees
            return if (current == null) {
                TravelDirectionState(
                    bearingDegrees = null,
                    isReliable = false,
                    statusMessage = "Travel direction unavailable due to poor GPS accuracy."
                )
            } else {
                TravelDirectionState(
                    bearingDegrees = current,
                    isReliable = true,
                    statusMessage = "Holding last travel heading (${current.toInt()}°); GPS accuracy low."
                )
            }
        }

        val previousAnchor = anchorFix
        if (previousAnchor == null) {
            anchorFix = fix
            return currentState()
        }

        if (!isMeaningfulMovement) {
            val current = smoothedBearingDegrees
            return if (current == null) {
                TravelDirectionState(
                    bearingDegrees = null,
                    isReliable = false,
                    statusMessage = "Stationary or slow movement — travel direction not yet reliable."
                )
            } else {
                TravelDirectionState(
                    bearingDegrees = current,
                    isReliable = true,
                    statusMessage = "Stationary — retaining last travel heading (${current.toInt()}°)."
                )
            }
        }

        val displacementMeters = LocationFixEvaluator.haversineDistanceMeters(
            lat1 = previousAnchor.latitude,
            lon1 = previousAnchor.longitude,
            lat2 = fix.latitude,
            lon2 = fix.longitude
        )

        if (displacementMeters < minDisplacementMeters) {
            val current = smoothedBearingDegrees
            return if (current == null) {
                TravelDirectionState(
                    bearingDegrees = null,
                    isReliable = false,
                    statusMessage = "Movement too small (${displacementMeters.toInt()} m) — travel direction not yet reliable."
                )
            } else {
                TravelDirectionState(
                    bearingDegrees = current,
                    isReliable = true,
                    statusMessage = "Small movement — retaining travel heading (${current.toInt()}°)."
                )
            }
        }

        val instantaneousBearing = calculateBearingDegrees(
            fromLatitude = previousAnchor.latitude,
            fromLongitude = previousAnchor.longitude,
            toLatitude = fix.latitude,
            toLongitude = fix.longitude
        )

        val nextBearing = smoothedBearingDegrees?.let { existing ->
            smoothBearingDegrees(
                previousBearingDegrees = existing,
                newBearingDegrees = instantaneousBearing,
                alpha = smoothingAlpha
            )
        } ?: instantaneousBearing

        anchorFix = fix
        smoothedBearingDegrees = nextBearing

        return TravelDirectionState(
            bearingDegrees = nextBearing,
            isReliable = true,
            statusMessage = "Travel heading active (${nextBearing.toInt()}°)."
        )
    }

    companion object {
        const val DEFAULT_MIN_DISPLACEMENT_METERS = 12f
        const val DEFAULT_MAX_ACCURACY_METERS = 30f
        const val DEFAULT_SMOOTHING_ALPHA = 0.45

        /**
         * Calculates initial great-circle forward azimuth in degrees normalized to [0, 360).
         */
        fun calculateBearingDegrees(
            fromLatitude: Double,
            fromLongitude: Double,
            toLatitude: Double,
            toLongitude: Double
        ): Double {
            val lat1Rad = Math.toRadians(fromLatitude)
            val lat2Rad = Math.toRadians(toLatitude)
            val dLonRad = Math.toRadians(toLongitude - fromLongitude)

            val y = sin(dLonRad) * cos(lat2Rad)
            val x = cos(lat1Rad) * sin(lat2Rad) - sin(lat1Rad) * cos(lat2Rad) * cos(dLonRad)
            return normalizeBearingDegrees(Math.toDegrees(atan2(y, x)))
        }

        fun normalizeBearingDegrees(degrees: Double): Double {
            val mod = ((degrees % 360.0) + 360.0) % 360.0
            return if (mod >= 360.0) 0.0 else mod
        }

        /**
         * Returns the signed shortest turn angle from [fromDegrees] to [toDegrees] in (-180, 180],
         * properly wrapping across 359° -> 0° -> 1°.
         */
        fun shortestSignedAngleDeltaDegrees(
            fromDegrees: Double,
            toDegrees: Double
        ): Double {
            val delta = ((toDegrees - fromDegrees + 540.0) % 360.0) - 180.0
            return if (delta <= -180.0) 180.0 else delta
        }

        /**
         * Unsigned angular separation between two bearings in [0, 180].
         */
        fun angularDifferenceDegrees(
            firstBearingDegrees: Double,
            secondBearingDegrees: Double
        ): Double = abs(shortestSignedAngleDeltaDegrees(firstBearingDegrees, secondBearingDegrees))

        /**
         * Circular exponential moving average over shortest angle arc across 0°/360°.
         */
        fun smoothBearingDegrees(
            previousBearingDegrees: Double,
            newBearingDegrees: Double,
            alpha: Double = DEFAULT_SMOOTHING_ALPHA
        ): Double {
            val clampedAlpha = alpha.coerceIn(0.0, 1.0)
            val delta = shortestSignedAngleDeltaDegrees(previousBearingDegrees, newBearingDegrees)
            return normalizeBearingDegrees(previousBearingDegrees + clampedAlpha * delta)
        }
    }
}
