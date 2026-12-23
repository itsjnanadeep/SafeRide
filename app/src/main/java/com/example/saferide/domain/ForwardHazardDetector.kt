package com.example.saferide.domain

import com.example.saferide.data.model.ForwardHazardDetection
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.HazardDetectionPriority
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.NearbyHazard
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.data.model.TravelDirectionState

/**
 * Filters active nearby hazards against the rider's estimated travel heading using a configurable
 * forward corridor (default +/-45 deg) and detection radius (default 300 m).
 *
 * Accuracy limitations (intentional offline geometry without Google Maps / road-snapping APIs):
 * Because matching relies purely on straight-line GPS coordinates and bearing angle rather than
 * road-network topology, parallel service/frontage roads, overpasses, tight bends, intersections,
 * and multipath GPS drift can cause nearby non-intersecting hazards to appear inside the corridor.
 */
class ForwardHazardDetector(
    val detectionRadiusMeters: Double = DEFAULT_DETECTION_RADIUS_METERS,
    val corridorHalfAngleDegrees: Double = DEFAULT_CORRIDOR_HALF_ANGLE_DEGREES,
    rearmDistanceMeters: Double = DEFAULT_REARM_DISTANCE_METERS
) {
    private val effectiveRearmDistanceMeters: Double =
        maxOf(rearmDistanceMeters, detectionRadiusMeters + MIN_REARM_HYSTERESIS_METERS)

    // Tracks hazard IDs that have already triggered a new detection during the current pass.
    // Hazards remain suppressed across boundary jitter until the rider moves > rearmDistanceMeters away.
    private val suppressedHazards = LinkedHashMap<String, RoadHazard>()

    @Synchronized
    fun reset() {
        suppressedHazards.clear()
    }

    @Synchronized
    fun isSuppressed(hazardId: String): Boolean = suppressedHazards.containsKey(hazardId)

    @Synchronized
    fun evaluate(
        riderLatitude: Double,
        riderLongitude: Double,
        directionState: TravelDirectionState,
        allActiveOrMixedHazards: List<RoadHazard>
    ): HazardDetectionEvaluation {
        val nearbyActive = HazardSpatialSearch.findNearbyActiveHazards(
            hazards = allActiveOrMixedHazards,
            centerLatitude = riderLatitude,
            centerLongitude = riderLongitude,
            radiusMeters = detectionRadiusMeters
        )
        return evaluateNearbyActive(
            riderLatitude = riderLatitude,
            riderLongitude = riderLongitude,
            directionState = directionState,
            nearbyActiveHazards = nearbyActive
        )
    }

    @Synchronized
    fun evaluateNearbyActive(
        riderLatitude: Double,
        riderLongitude: Double,
        directionState: TravelDirectionState,
        nearbyActiveHazards: List<NearbyHazard>
    ): HazardDetectionEvaluation {
        if (!riderLatitude.isFinite() || riderLatitude !in -90.0..90.0 ||
            !riderLongitude.isFinite() || riderLongitude !in -180.0..180.0
        ) {
            return HazardDetectionEvaluation(
                directionState = directionState,
                detectionRadiusMeters = detectionRadiusMeters,
                corridorHalfAngleDegrees = corridorHalfAngleDegrees
            )
        }

        rearmMovedAwayHazards(riderLatitude = riderLatitude, riderLongitude = riderLongitude)

        // Enforce active-only & distance limits even if a caller passes an unfiltered list.
        val validNearby = nearbyActiveHazards
            .asSequence()
            .filter { it.hazard.isActiveForDetection && it.distanceMeters <= detectionRadiusMeters.toFloat() }
            .sortedWith(compareBy<NearbyHazard> { it.distanceMeters }.thenBy { severityRank(it.hazard.severity) }.thenBy { it.hazard.id })
            .toList()

        val travelBearing = directionState.bearingDegrees
        if (!directionState.isReliable || travelBearing == null) {
            return HazardDetectionEvaluation(
                directionState = directionState,
                aheadHazards = emptyList(),
                newlyDetectedAheadHazards = emptyList(),
                prioritizedHighSeverityHazard = null,
                nearbyOutsideCorridorHazards = validNearby,
                detectionRadiusMeters = detectionRadiusMeters,
                corridorHalfAngleDegrees = corridorHalfAngleDegrees
            )
        }

        val aheadMatches = mutableListOf<ForwardHazardDetection>()
        val newDetections = mutableListOf<ForwardHazardDetection>()
        val outsideCorridor = mutableListOf<NearbyHazard>()

        for (item in validNearby) {
            val hazard = item.hazard
            val bearingFromRider = if (item.distanceMeters < SAME_POINT_THRESHOLD_METERS) {
                travelBearing
            } else {
                TravelDirectionEstimator.calculateBearingDegrees(
                    fromLatitude = riderLatitude,
                    fromLongitude = riderLongitude,
                    toLatitude = hazard.latitude,
                    toLongitude = hazard.longitude
                )
            }
            val angularOffset = TravelDirectionEstimator.angularDifferenceDegrees(
                firstBearingDegrees = travelBearing,
                secondBearingDegrees = bearingFromRider
            )

            if (angularOffset <= corridorHalfAngleDegrees) {
                val isNew = suppressedHazards.putIfAbsent(hazard.id, hazard) == null
                val priority = if (hazard.severity == HazardSeverity.HIGH) {
                    HazardDetectionPriority.HIGH
                } else {
                    HazardDetectionPriority.STANDARD
                }
                val detection = ForwardHazardDetection(
                    hazard = hazard,
                    distanceMeters = item.distanceMeters,
                    bearingFromRiderDegrees = bearingFromRider,
                    angularOffsetDegrees = angularOffset,
                    priority = priority,
                    isNewDetection = isNew
                )
                aheadMatches.add(detection)
                if (isNew) {
                    newDetections.add(detection)
                }
            } else {
                outsideCorridor.add(item)
            }
        }

        val forwardComparator = compareBy<ForwardHazardDetection> { it.distanceMeters }
            .thenBy { severityRank(it.hazard.severity) }
            .thenBy { it.hazard.id }

        val sortedAhead = aheadMatches.sortedWith(forwardComparator)
        val sortedNew = newDetections.sortedWith(forwardComparator)
        val nearestHighPriority = sortedAhead.firstOrNull {
            it.priority == HazardDetectionPriority.HIGH
        }

        return HazardDetectionEvaluation(
            directionState = directionState,
            aheadHazards = sortedAhead,
            newlyDetectedAheadHazards = sortedNew,
            prioritizedHighSeverityHazard = nearestHighPriority,
            nearbyOutsideCorridorHazards = outsideCorridor,
            detectionRadiusMeters = detectionRadiusMeters,
            corridorHalfAngleDegrees = corridorHalfAngleDegrees
        )
    }

    private fun rearmMovedAwayHazards(
        riderLatitude: Double,
        riderLongitude: Double
    ) {
        if (suppressedHazards.isEmpty()) return
        val iterator = suppressedHazards.entries.iterator()
        while (iterator.hasNext()) {
            val (_, trackedHazard) = iterator.next()
            val distance = LocationFixEvaluator.haversineDistanceMeters(
                lat1 = riderLatitude,
                lon1 = riderLongitude,
                lat2 = trackedHazard.latitude,
                lon2 = trackedHazard.longitude
            )
            if (distance > effectiveRearmDistanceMeters.toFloat()) {
                iterator.remove()
            }
        }
    }

    private fun severityRank(severity: HazardSeverity): Int {
        return when (severity) {
            HazardSeverity.HIGH -> 0
            HazardSeverity.MEDIUM -> 1
            HazardSeverity.LOW -> 2
            HazardSeverity.UNKNOWN -> 3
        }
    }

    companion object {
        const val DEFAULT_DETECTION_RADIUS_METERS = 300.0
        const val DEFAULT_CORRIDOR_HALF_ANGLE_DEGREES = 45.0
        const val DEFAULT_REARM_DISTANCE_METERS = 450.0
        private const val MIN_REARM_HYSTERESIS_METERS = 50.0
        private const val SAME_POINT_THRESHOLD_METERS = 1f
    }
}
