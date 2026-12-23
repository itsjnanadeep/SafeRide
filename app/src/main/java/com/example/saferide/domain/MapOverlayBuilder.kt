package com.example.saferide.domain

import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.HazardDirectionRelation
import com.example.saferide.data.model.MapCommunityMarker
import com.example.saferide.data.model.MapHazardMarker
import com.example.saferide.data.model.MapViewportRegion
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadHazard

/**
 * Pure Kotlin assembler combining viewport CSV hazards, synced community hazards,
 * the single source-of-truth [ForwardHazardDetector] results, and unverified sensor observations.
 */
object MapOverlayBuilder {

    private const val BEHIND_MIN_ANGLE_DEGREES = 135.0

    data class BuiltOverlay(
        val hazardMarkers: List<MapHazardMarker>,
        val activeAheadCount: Int,
        val outsideCorridorCount: Int,
        val behindCount: Int,
        val fixedInViewCount: Int,
        val observationMarkers: List<RoadConditionEvent>,
        val communityMarkers: List<MapCommunityMarker> = emptyList()
    )

    fun build(
        allHazardsInDataset: List<RoadHazard>,
        viewport: MapViewportRegion,
        rideState: RideTrackingUiState,
        detectionEvaluation: HazardDetectionEvaluation,
        activeRideObservations: List<RoadConditionEvent>,
        recordedRideObservations: List<RoadConditionEvent>,
        allCommunityHazards: List<CommunityHazard> = emptyList()
    ): BuiltOverlay {
        val communityIds = allCommunityHazards.map { it.communityHazardId }.toSet()
        val csvOnlyDataset = allHazardsInDataset.filter {
            it.id !in communityIds && it.source != "COMMUNITY" && it.source != "COMMUNITY_AND_CSV"
        }

        val detectionById = HashMap<String, MapHazardMarker>()
        val communityDetectionById = HashMap<String, MapCommunityMarker>()
        var aheadCount = 0
        var outsideCount = 0
        var behindCount = 0

        val directionReliable = detectionEvaluation.directionState.isReliable
        val travelBearing = detectionEvaluation.directionState.bearingDegrees
        val fix = rideState.latestFix

        // 1. Reuse exact ForwardHazardDetector outputs from ActiveRideAlertController.
        if (rideState.isRideActive && fix != null) {
            for (ahead in detectionEvaluation.aheadHazards) {
                if (!ahead.hazard.isActiveForDetection) continue
                aheadCount++
                val isCommunity = ahead.hazard.id in communityIds ||
                    ahead.hazard.source == "COMMUNITY" ||
                    ahead.hazard.source == "COMMUNITY_AND_CSV"
                if (isCommunity) {
                    val community = allCommunityHazards.firstOrNull { it.communityHazardId == ahead.hazard.id }
                    if (community != null) {
                        communityDetectionById[community.communityHazardId] = MapCommunityMarker(
                            hazard = community,
                            directionRelation = HazardDirectionRelation.AHEAD,
                            distanceMeters = ahead.distanceMeters,
                            angularOffsetDegrees = ahead.angularOffsetDegrees
                        )
                    }
                } else {
                    detectionById[ahead.hazard.id] = MapHazardMarker(
                        hazard = ahead.hazard,
                        directionRelation = HazardDirectionRelation.AHEAD,
                        distanceMeters = ahead.distanceMeters,
                        angularOffsetDegrees = ahead.angularOffsetDegrees
                    )
                }
            }

            for (nearby in detectionEvaluation.nearbyOutsideCorridorHazards) {
                if (!nearby.hazard.isActiveForDetection) continue
                if (nearby.hazard.id in detectionById || nearby.hazard.id in communityDetectionById) continue

                val angleOffset = if (directionReliable && travelBearing != null) {
                    val bearingToHazard = TravelDirectionEstimator.calculateBearingDegrees(
                        fromLatitude = fix.latitude,
                        fromLongitude = fix.longitude,
                        toLatitude = nearby.hazard.latitude,
                        toLongitude = nearby.hazard.longitude
                    )
                    TravelDirectionEstimator.angularDifferenceDegrees(travelBearing, bearingToHazard)
                } else {
                    null
                }

                val relation = if (angleOffset != null && angleOffset >= BEHIND_MIN_ANGLE_DEGREES) {
                    behindCount++
                    HazardDirectionRelation.BEHIND
                } else {
                    outsideCount++
                    HazardDirectionRelation.OUTSIDE_CORRIDOR
                }

                val isCommunity = nearby.hazard.id in communityIds ||
                    nearby.hazard.source == "COMMUNITY" ||
                    nearby.hazard.source == "COMMUNITY_AND_CSV"
                if (isCommunity) {
                    val community = allCommunityHazards.firstOrNull { it.communityHazardId == nearby.hazard.id }
                    if (community != null) {
                        communityDetectionById[community.communityHazardId] = MapCommunityMarker(
                            hazard = community,
                            directionRelation = relation,
                            distanceMeters = nearby.distanceMeters,
                            angularOffsetDegrees = angleOffset
                        )
                    }
                } else {
                    detectionById[nearby.hazard.id] = MapHazardMarker(
                        hazard = nearby.hazard,
                        directionRelation = relation,
                        distanceMeters = nearby.distanceMeters,
                        angularOffsetDegrees = angleOffset
                    )
                }
            }
        }

        // 2. Filter viewport CSV hazards (both open and fixed) via bounding box.
        val viewportHazards = HazardSpatialSearch.findHazardsInBoundingBox(
            hazards = csvOnlyDataset,
            boundingBox = viewport.bounds,
            centerLatitude = viewport.centerLatitude,
            centerLongitude = viewport.centerLongitude,
            includeFixed = true
        )

        var fixedInView = 0
        val markers = ArrayList<MapHazardMarker>(detectionById.size + viewportHazards.size)
        markers.addAll(detectionById.values)

        for (hazard in viewportHazards) {
            if (!hazard.isActiveForDetection) {
                fixedInView++
                // Fixed hazards remain visually distinct as historical entries and never enter active warnings.
                markers.add(
                    MapHazardMarker(
                        hazard = hazard,
                        directionRelation = HazardDirectionRelation.FIXED_HISTORICAL,
                        distanceMeters = fix?.let {
                            LocationFixEvaluator.haversineDistanceMeters(
                                it.latitude,
                                it.longitude,
                                hazard.latitude,
                                hazard.longitude
                            )
                        }
                    )
                )
                continue
            }

            if (hazard.id !in detectionById) {
                markers.add(
                    MapHazardMarker(
                        hazard = hazard,
                        directionRelation = HazardDirectionRelation.NEARBY_AREA,
                        distanceMeters = fix?.let {
                            LocationFixEvaluator.haversineDistanceMeters(
                                it.latitude,
                                it.longitude,
                                hazard.latitude,
                                hazard.longitude
                            )
                        }
                    )
                )
            }
        }

        // 3. Build viewport-scoped community markers (keeping non-confirmed candidates informational only).
        val communityMarkers = mutableListOf<MapCommunityMarker>()
        communityMarkers.addAll(communityDetectionById.values)
        for (community in allCommunityHazards) {
            if (community.communityHazardId in communityDetectionById) continue
            if (community.matchesCsvHazardId != null) continue
            if (!viewport.bounds.contains(community.latitude, community.longitude)) continue

            val relation = if (community.lifecycleStatus.isHistoricalOrInactive) {
                HazardDirectionRelation.FIXED_HISTORICAL
            } else {
                HazardDirectionRelation.NEARBY_AREA
            }
            communityMarkers.add(
                MapCommunityMarker(
                    hazard = community,
                    directionRelation = relation,
                    distanceMeters = fix?.let {
                        LocationFixEvaluator.haversineDistanceMeters(
                            it.latitude,
                            it.longitude,
                            community.latitude,
                            community.longitude
                        )
                    }
                )
            )
        }

        // 4. Keep accelerometer observations strictly separate from CSV & community hazards.
        val mergedObservations = LinkedHashMap<String, RoadConditionEvent>()
        val sourceObservations = if (recordedRideObservations.isNotEmpty()) {
            recordedRideObservations
        } else {
            activeRideObservations
        }
        for (event in sourceObservations) {
            val lat = event.latitude
            val lon = event.longitude
            if (lat != null && lon != null && lat.isFinite() && lon.isFinite()) {
                mergedObservations[event.id] = event
            }
        }

        return BuiltOverlay(
            hazardMarkers = markers,
            activeAheadCount = aheadCount,
            outsideCorridorCount = outsideCount,
            behindCount = behindCount,
            fixedInViewCount = fixedInView,
            observationMarkers = mergedObservations.values.toList(),
            communityMarkers = communityMarkers
        )
    }
}
