package com.example.saferide.domain

import com.example.saferide.data.model.NearbyHazard
import com.example.saferide.data.model.RoadHazard
import kotlin.math.abs
import kotlin.math.cos

/**
 * Axis-aligned geographic bounding box used as a fast spatial pre-filter
 * before running exact Haversine distance calculations.
 */
data class GeoBoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val wrapsAntimeridian: Boolean
) {
    fun contains(latitude: Double, longitude: Double): Boolean {
        if (latitude < minLat || latitude > maxLat) return false
        return if (wrapsAntimeridian) {
            longitude >= minLon || longitude <= maxLon
        } else {
            longitude in minLon..maxLon
        }
    }

    companion object {
        private const val EARTH_RADIUS_METERS = 6_371_000.0
        private const val MIN_COS_LAT_FOR_LON_BOUND = 1e-6

        /**
         * Builds a conservative bounding box covering all coordinates within [radiusMeters]
         * of ([centerLatitude], [centerLongitude]), handling pole clamping and +/-180 wraparound.
         */
        fun fromCenterAndRadius(
            centerLatitude: Double,
            centerLongitude: Double,
            radiusMeters: Double
        ): GeoBoundingBox {
            val angularDistanceRad = (radiusMeters / EARTH_RADIUS_METERS).coerceAtLeast(0.0)
            val latDeltaDeg = Math.toDegrees(angularDistanceRad)
            val minLat = (centerLatitude - latDeltaDeg).coerceAtLeast(-90.0)
            val maxLat = (centerLatitude + latDeltaDeg).coerceAtMost(90.0)

            // Use the larger |lat| magnitude inside [minLat, maxLat] for the smallest cos(lat),
            // ensuring the longitude span never misses points near the poleward edge of the circle.
            val extremeLatRad = Math.toRadians(maxOf(abs(minLat), abs(maxLat)))
            val minCosLat = cos(extremeLatRad)
            if (minLat <= -90.0 || maxLat >= 90.0 || minCosLat <= MIN_COS_LAT_FOR_LON_BOUND) {
                return GeoBoundingBox(
                    minLat = minLat,
                    maxLat = maxLat,
                    minLon = -180.0,
                    maxLon = 180.0,
                    wrapsAntimeridian = false
                )
            }

            val lonDeltaDeg = Math.toDegrees(angularDistanceRad / minCosLat)
            if (lonDeltaDeg >= 180.0) {
                return GeoBoundingBox(
                    minLat = minLat,
                    maxLat = maxLat,
                    minLon = -180.0,
                    maxLon = 180.0,
                    wrapsAntimeridian = false
                )
            }

            val rawMinLon = centerLongitude - lonDeltaDeg
            val rawMaxLon = centerLongitude + lonDeltaDeg
            val wraps = rawMinLon < -180.0 || rawMaxLon > 180.0
            val normalizedMinLon = normalizeLongitude(rawMinLon)
            val normalizedMaxLon = normalizeLongitude(rawMaxLon)

            return GeoBoundingBox(
                minLat = minLat,
                maxLat = maxLat,
                minLon = normalizedMinLon,
                maxLon = normalizedMaxLon,
                wrapsAntimeridian = wraps
            )
        }

        private fun normalizeLongitude(lon: Double): Double {
            var value = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            if (value == -180.0 && lon > 0.0) {
                value = 180.0
            }
            return value
        }
    }
}

/**
 * Pure Kotlin nearby-hazard lookup combining bounding-box pre-filtering with Haversine distance.
 * Repaired records (`status=fixed`) are always excluded from active hazard queries.
 */
object HazardSpatialSearch {
    const val DEFAULT_RADIUS_METERS = 500.0

    fun findNearbyActiveHazards(
        hazards: List<RoadHazard>,
        centerLatitude: Double,
        centerLongitude: Double,
        radiusMeters: Double = DEFAULT_RADIUS_METERS,
        limit: Int? = null
    ): List<NearbyHazard> {
        if (hazards.isEmpty() ||
            !centerLatitude.isFinite() || centerLatitude !in -90.0..90.0 ||
            !centerLongitude.isFinite() || centerLongitude !in -180.0..180.0 ||
            !radiusMeters.isFinite() || radiusMeters <= 0.0
        ) {
            return emptyList()
        }

        val boundingBox = GeoBoundingBox.fromCenterAndRadius(
            centerLatitude = centerLatitude,
            centerLongitude = centerLongitude,
            radiusMeters = radiusMeters
        )

        val matches = mutableListOf<NearbyHazard>()
        for (hazard in hazards) {
            if (!hazard.isActiveForDetection) continue
            if (!boundingBox.contains(hazard.latitude, hazard.longitude)) continue

            val distanceMeters = LocationFixEvaluator.haversineDistanceMeters(
                lat1 = centerLatitude,
                lon1 = centerLongitude,
                lat2 = hazard.latitude,
                lon2 = hazard.longitude
            )
            if (distanceMeters <= radiusMeters.toFloat()) {
                matches.add(NearbyHazard(hazard = hazard, distanceMeters = distanceMeters))
            }
        }

        val sorted = matches.sortedWith(
            compareBy<NearbyHazard> { it.distanceMeters }.thenBy { it.hazard.id }
        )
        return if (limit != null && limit >= 0 && sorted.size > limit) {
            sorted.subList(0, limit)
        } else {
            sorted
        }
    }

    /**
     * Filters hazards falling inside a map [boundingBox] (e.g., visible viewport or nearby region)
     * without scanning or rendering the entire dataset across unrelated regions.
     */
    fun findHazardsInBoundingBox(
        hazards: List<RoadHazard>,
        boundingBox: GeoBoundingBox,
        centerLatitude: Double,
        centerLongitude: Double,
        includeFixed: Boolean = true,
        limit: Int = DEFAULT_VIEWPORT_MARKER_LIMIT
    ): List<RoadHazard> {
        if (hazards.isEmpty() ||
            !centerLatitude.isFinite() || centerLatitude !in -90.0..90.0 ||
            !centerLongitude.isFinite() || centerLongitude !in -180.0..180.0 ||
            limit <= 0
        ) {
            return emptyList()
        }

        val candidates = ArrayList<Pair<RoadHazard, Float>>()
        for (hazard in hazards) {
            if (!includeFixed && !hazard.isActiveForDetection) continue
            if (!boundingBox.contains(hazard.latitude, hazard.longitude)) continue
            val dist = LocationFixEvaluator.haversineDistanceMeters(
                lat1 = centerLatitude,
                lon1 = centerLongitude,
                lat2 = hazard.latitude,
                lon2 = hazard.longitude
            )
            candidates.add(hazard to dist)
        }

        if (candidates.size <= limit) {
            return candidates.sortedBy { it.second }.map { it.first }
        }
        return candidates
            .sortedWith(
                compareBy<Pair<RoadHazard, Float>>(
                    { if (it.first.isActiveForDetection) 0 else 1 },
                    { it.second }
                )
            )
            .take(limit)
            .map { it.first }
    }

    const val DEFAULT_VIEWPORT_MARKER_LIMIT = 450
}
