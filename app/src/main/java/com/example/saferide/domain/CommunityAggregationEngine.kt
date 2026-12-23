package com.example.saferide.domain

import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityFeedbackSubmission
import com.example.saferide.data.model.CommunityHazard
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.CommunityObservationSubmission
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadHazard
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Audit trail entry preserved whenever a cluster or hazard transitions lifecycle state.
 * Original observation evidence is never deleted when status changes.
 */
data class CommunityAuditRecord(
    val auditId: String,
    val communityHazardId: String,
    val previousStatus: CommunityHazardLifecycleStatus?,
    val newStatus: CommunityHazardLifecycleStatus,
    val reason: String,
    val timestampMillis: Long
)

sealed interface SubmissionIngestOutcome {
    data class Accepted(
        val clusterId: String,
        val hazard: CommunityHazard,
        val deduplicatedReplay: Boolean = false
    ) : SubmissionIngestOutcome

    data class Rejected(val reason: String) : SubmissionIngestOutcome
}

/**
 * Deterministic backend aggregation & promotion engine mirroring SafeRide Cloud Functions rules.
 *
 * Key guarantees:
 * - Never trusts client-supplied contributor counts or lifecycle states.
 * - Uses deterministic spatial grid buckets (`spatialCellKey`) so lookups touch only local 3x3 cells
 *   rather than scanning every hazard globally.
 * - Rejects unreliable GPS accuracy (`> maxReliableGpsAccuracyMeters`) or stale replays.
 * - Enforces per-user hourly submission limits.
 * - Separates opposite/parallel carriageways when heading difference (`> 45 deg`) or perpendicular
 *   lateral offset (`> 10 m`) indicates different roadways.
 */
class CommunityAggregationEngine(
    private val config: CommunityAggregationConfig = CommunityAggregationConfig(),
    private val existingCsvHazardsProvider: () -> List<RoadHazard> = { emptyList() },
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) {
    private data class MutableCluster(
        val clusterId: String,
        var centroidLat: Double,
        var centroidLon: Double,
        val eventType: RoadConditionEventType,
        var travelBearingDegrees: Double?,
        val observationsById: LinkedHashMap<String, CommunityObservationSubmission> = LinkedHashMap(),
        val feedbacksById: LinkedHashMap<String, CommunityFeedbackSubmission> = LinkedHashMap(),
        var latestHazard: CommunityHazard,
        var adminForceInactive: Boolean = false
    )

    private val lock = Any()
    private val clustersById = LinkedHashMap<String, MutableCluster>()
    private val clustersByCell = HashMap<String, MutableList<String>>()
    private val ingestedObservationIds = HashSet<String>()
    private val ingestedFeedbackIds = HashSet<String>()
    private val userSubmissionTimestamps = HashMap<String, MutableList<Long>>()
    private val auditLog = mutableListOf<CommunityAuditRecord>()
    private var nextClusterSeq = 1

    fun spatialCellKey(latitude: Double, longitude: Double): String {
        val latIdx = floor(latitude / config.cellDegreesApprox).toLong()
        val lonIdx = floor(longitude / config.cellDegreesApprox).toLong()
        return "${latIdx}_${lonIdx}"
    }

    fun neighborCellKeys(latitude: Double, longitude: Double): List<String> {
        val latIdx = floor(latitude / config.cellDegreesApprox).toLong()
        val lonIdx = floor(longitude / config.cellDegreesApprox).toLong()
        return buildList(9) {
            for (dLat in -1..1) {
                for (dLon in -1..1) {
                    add("${latIdx + dLat}_${lonIdx + dLon}")
                }
            }
        }
    }

    fun submitObservation(
        observation: CommunityObservationSubmission,
        nowMillis: Long = nowMillisProvider()
    ): SubmissionIngestOutcome {
        synchronized(lock) {
            if (observation.observationId in ingestedObservationIds) {
                val existingCluster = clustersById.values.firstOrNull {
                    observation.observationId in it.observationsById
                }
                if (existingCluster != null) {
                    return SubmissionIngestOutcome.Accepted(
                        clusterId = existingCluster.clusterId,
                        hazard = existingCluster.latestHazard,
                        deduplicatedReplay = true
                    )
                }
                return SubmissionIngestOutcome.Rejected("Duplicate observation ignored.")
            }

            val validationError = validateObservation(observation, nowMillis)
            if (validationError != null) {
                return SubmissionIngestOutcome.Rejected(validationError)
            }

            if (!consumeRateLimitToken(observation.contributorRef, nowMillis)) {
                return SubmissionIngestOutcome.Rejected("Per-user observation rate limit exceeded.")
            }

            val candidateClusterIds = neighborCellKeys(observation.latitude, observation.longitude)
                .flatMap { key -> clustersByCell[key].orEmpty() }
                .distinct()

            var bestCluster: MutableCluster? = null
            var bestDistanceMeters = Double.MAX_VALUE

            for (clusterId in candidateClusterIds) {
                val cluster = clustersById[clusterId] ?: continue
                if (cluster.eventType != observation.eventType) continue
                val dist = LocationFixEvaluator.haversineDistanceMeters(
                    lat1 = cluster.centroidLat,
                    lon1 = cluster.centroidLon,
                    lat2 = observation.latitude,
                    lon2 = observation.longitude
                ).toDouble()
                if (dist > config.spatialClusterRadiusMeters) continue
                if (!isCompatibleCarriageway(cluster, observation)) continue
                if (dist < bestDistanceMeters) {
                    bestDistanceMeters = dist
                    bestCluster = cluster
                }
            }

            ingestedObservationIds.add(observation.observationId)

            if (bestCluster == null) {
                val clusterId = "ch_${nextClusterSeq++}_${spatialCellKey(observation.latitude, observation.longitude)}"
                val initialObsMap = linkedMapOf(observation.observationId to observation)
                val hazard = computeAndBuildHazard(
                    clusterId = clusterId,
                    centroidLat = observation.latitude,
                    centroidLon = observation.longitude,
                    eventType = observation.eventType,
                    travelBearingDegrees = if (observation.isDirectionReliable) observation.travelBearingDegrees else null,
                    observations = initialObsMap.values.toList(),
                    feedbacks = emptyList(),
                    nowMillis = nowMillis,
                    adminForceInactive = false
                )
                val newCluster = MutableCluster(
                    clusterId = clusterId,
                    centroidLat = observation.latitude,
                    centroidLon = observation.longitude,
                    eventType = observation.eventType,
                    travelBearingDegrees = if (observation.isDirectionReliable) observation.travelBearingDegrees else null,
                    observationsById = initialObsMap,
                    latestHazard = hazard
                )
                clustersById[clusterId] = newCluster
                clustersByCell.getOrPut(spatialCellKey(observation.latitude, observation.longitude)) {
                    mutableListOf()
                }.add(clusterId)
                auditLog.add(
                    CommunityAuditRecord(
                        auditId = "audit_${auditLog.size + 1}",
                        communityHazardId = clusterId,
                        previousStatus = null,
                        newStatus = hazard.lifecycleStatus,
                        reason = "Initial observation accepted",
                        timestampMillis = nowMillis
                    )
                )
                return SubmissionIngestOutcome.Accepted(clusterId, hazard)
            } else {
                val previousStatus = bestCluster.latestHazard.lifecycleStatus
                bestCluster.observationsById[observation.observationId] = observation
                recomputeCentroid(bestCluster)
                if (bestCluster.travelBearingDegrees == null && observation.isDirectionReliable) {
                    bestCluster.travelBearingDegrees = observation.travelBearingDegrees
                }
                val updatedHazard = computeAndBuildHazard(
                    clusterId = bestCluster.clusterId,
                    centroidLat = bestCluster.centroidLat,
                    centroidLon = bestCluster.centroidLon,
                    eventType = bestCluster.eventType,
                    travelBearingDegrees = bestCluster.travelBearingDegrees,
                    observations = bestCluster.observationsById.values.toList(),
                    feedbacks = bestCluster.feedbacksById.values.toList(),
                    nowMillis = nowMillis,
                    adminForceInactive = bestCluster.adminForceInactive
                )
                bestCluster.latestHazard = updatedHazard
                if (previousStatus != updatedHazard.lifecycleStatus) {
                    auditLog.add(
                        CommunityAuditRecord(
                            auditId = "audit_${auditLog.size + 1}",
                            communityHazardId = bestCluster.clusterId,
                            previousStatus = previousStatus,
                            newStatus = updatedHazard.lifecycleStatus,
                            reason = "Re-evaluated after observation ${observation.observationId}",
                            timestampMillis = nowMillis
                        )
                    )
                }
                return SubmissionIngestOutcome.Accepted(bestCluster.clusterId, updatedHazard)
            }
        }
    }

    fun submitFeedback(
        feedback: CommunityFeedbackSubmission,
        nowMillis: Long = nowMillisProvider(),
        adminForceInactive: Boolean = false
    ): CommunityHazard? {
        synchronized(lock) {
            val cluster = clustersById[feedback.communityHazardId] ?: return null
            if (feedback.feedbackId in ingestedFeedbackIds) {
                return cluster.latestHazard
            }
            if (feedback.contributorRef.length < 8) return null

            ingestedFeedbackIds.add(feedback.feedbackId)
            cluster.feedbacksById[feedback.feedbackId] = feedback
            if (adminForceInactive) {
                cluster.adminForceInactive = true
            }
            val previousStatus = cluster.latestHazard.lifecycleStatus
            val updated = computeAndBuildHazard(
                clusterId = cluster.clusterId,
                centroidLat = cluster.centroidLat,
                centroidLon = cluster.centroidLon,
                eventType = cluster.eventType,
                travelBearingDegrees = cluster.travelBearingDegrees,
                observations = cluster.observationsById.values.toList(),
                feedbacks = cluster.feedbacksById.values.toList(),
                nowMillis = nowMillis,
                adminForceInactive = cluster.adminForceInactive
            )
            cluster.latestHazard = updated
            if (previousStatus != updated.lifecycleStatus) {
                auditLog.add(
                    CommunityAuditRecord(
                        auditId = "audit_${auditLog.size + 1}",
                        communityHazardId = cluster.clusterId,
                        previousStatus = previousStatus,
                        newStatus = updated.lifecycleStatus,
                        reason = "Feedback ${feedback.feedbackType.name} (${feedback.feedbackId})",
                        timestampMillis = nowMillis
                    )
                )
            }
            return updated
        }
    }

    fun reevaluateAllForWindow(nowMillis: Long = nowMillisProvider()): List<CommunityHazard> {
        synchronized(lock) {
            return clustersById.values.map { cluster ->
                val updated = computeAndBuildHazard(
                    clusterId = cluster.clusterId,
                    centroidLat = cluster.centroidLat,
                    centroidLon = cluster.centroidLon,
                    eventType = cluster.eventType,
                    travelBearingDegrees = cluster.travelBearingDegrees,
                    observations = cluster.observationsById.values.toList(),
                    feedbacks = cluster.feedbacksById.values.toList(),
                    nowMillis = nowMillis,
                    adminForceInactive = cluster.adminForceInactive
                )
                cluster.latestHazard = updated
                updated
            }
        }
    }

    fun getAllHazards(): List<CommunityHazard> = synchronized(lock) {
        clustersById.values.map { it.latestHazard }
    }

    fun getHazardsUpdatedAfter(updatedAfterMillis: Long): List<CommunityHazard> = synchronized(lock) {
        clustersById.values
            .map { it.latestHazard }
            .filter { it.updatedAtMillis > updatedAfterMillis }
            .sortedBy { it.updatedAtMillis }
    }

    fun getObservationsForCluster(clusterId: String): List<CommunityObservationSubmission> = synchronized(lock) {
        clustersById[clusterId]?.observationsById?.values?.toList().orEmpty()
    }

    fun getAuditTrail(hazardId: String): List<CommunityAuditRecord> = synchronized(lock) {
        auditLog.filter { it.communityHazardId == hazardId }
    }

    private fun validateObservation(
        obs: CommunityObservationSubmission,
        nowMillis: Long
    ): String? {
        if (obs.observationId.isBlank() || obs.contributorRef.length < 8 || obs.rideRef.length < 8) {
            return "Malformed pseudonymous identifier."
        }
        if (!obs.latitude.isFinite() || obs.latitude !in -90.0..90.0 ||
            !obs.longitude.isFinite() || obs.longitude !in -180.0..180.0
        ) {
            return "Invalid GPS coordinates."
        }
        if (!obs.gpsAccuracyMeters.isFinite() ||
            obs.gpsAccuracyMeters <= 0f ||
            obs.gpsAccuracyMeters > config.maxReliableGpsAccuracyMeters
        ) {
            return "Unreliable GPS accuracy (${obs.gpsAccuracyMeters} m)."
        }
        if (nowMillis - obs.timestampMillis > config.maxSubmissionAgeMillis) {
            return "Stale observation outside submission freshness window."
        }
        if (obs.timestampMillis - nowMillis > config.futureTimestampToleranceMillis) {
            return "Observation timestamp is too far in the future."
        }
        if (!obs.peakLinearAccelerationMps2.isFinite() || obs.peakLinearAccelerationMps2 <= 0f) {
            return "Invalid acceleration magnitude."
        }
        return null
    }

    private fun consumeRateLimitToken(contributorRef: String, nowMillis: Long): Boolean {
        val windowStart = nowMillis - ONE_HOUR_MILLIS
        val timestamps = userSubmissionTimestamps.getOrPut(contributorRef) { mutableListOf() }
        timestamps.removeAll { it < windowStart }
        if (timestamps.size >= config.maxHourlySubmissionsPerUser) {
            return false
        }
        timestamps.add(nowMillis)
        return true
    }

    /**
     * Prevents merging observations from opposite directions or parallel carriageways.
     * Note: Geometric heading + perpendicular distance heuristic without road map-matching.
     */
    private fun isCompatibleCarriageway(
        cluster: MutableCluster,
        observation: CommunityObservationSubmission
    ): Boolean {
        val clusterBearing = cluster.travelBearingDegrees
        val obsBearing = if (observation.isDirectionReliable) observation.travelBearingDegrees else null
        if (clusterBearing == null || obsBearing == null) {
            return true
        }
        val headingDiff = TravelDirectionEstimator.angularDifferenceDegrees(clusterBearing, obsBearing)
        if (headingDiff > config.parallelRoadMaxHeadingDiffDegrees) {
            return false
        }
        val lateralOffset = perpendicularDistanceMeters(
            originLat = cluster.centroidLat,
            originLon = cluster.centroidLon,
            headingDegrees = clusterBearing,
            pointLat = observation.latitude,
            pointLon = observation.longitude
        )
        return lateralOffset <= config.parallelRoadLateralSeparationMeters
    }

    private fun perpendicularDistanceMeters(
        originLat: Double,
        originLon: Double,
        headingDegrees: Double,
        pointLat: Double,
        pointLon: Double
    ): Double {
        val metersPerDegLat = 111_320.0
        val metersPerDegLon = 111_320.0 * cos(Math.toRadians(originLat)).coerceAtLeast(1e-4)
        val northMeters = (pointLat - originLat) * metersPerDegLat
        val eastMeters = (pointLon - originLon) * metersPerDegLon
        val rad = Math.toRadians(headingDegrees)
        val dirNorth = cos(rad)
        val dirEast = sin(rad)
        // Cross-track perpendicular magnitude in local tangent plane
        return abs(eastMeters * dirNorth - northMeters * dirEast)
    }

    private fun recomputeCentroid(cluster: MutableCluster) {
        val list = cluster.observationsById.values
        if (list.isEmpty()) return
        cluster.centroidLat = list.map { it.latitude }.average()
        cluster.centroidLon = list.map { it.longitude }.average()
    }

    private fun computeAndBuildHazard(
        clusterId: String,
        centroidLat: Double,
        centroidLon: Double,
        eventType: RoadConditionEventType,
        travelBearingDegrees: Double?,
        observations: List<CommunityObservationSubmission>,
        feedbacks: List<CommunityFeedbackSubmission>,
        nowMillis: Long,
        adminForceInactive: Boolean
    ): CommunityHazard {
        val windowStart = nowMillis - config.evidenceWindowMillis
        val inWindow = observations.filter { it.timestampMillis >= windowStart }
        val evaluation = CommunityConfidenceCalculator.evaluateCluster(
            observationsInWindow = inWindow,
            feedbacks = feedbacks,
            centroidLatitude = centroidLat,
            centroidLongitude = centroidLon,
            nowMillis = nowMillis,
            config = config,
            adminForceInactive = adminForceInactive
        )

        val matchedCsv = existingCsvHazardsProvider()
            .asSequence()
            .filter { hazard ->
                LocationFixEvaluator.haversineDistanceMeters(
                    lat1 = centroidLat,
                    lon1 = centroidLon,
                    lat2 = hazard.latitude,
                    lon2 = hazard.longitude
                ) <= config.csvDeduplicationRadiusMeters
            }
            .minByOrNull { hazard ->
                LocationFixEvaluator.haversineDistanceMeters(
                    centroidLat,
                    centroidLon,
                    hazard.latitude,
                    hazard.longitude
                )
            }

        val firstObserved = observations.minOfOrNull { it.timestampMillis } ?: nowMillis
        val lastObserved = inWindow.maxOfOrNull { it.timestampMillis }
            ?: observations.maxOfOrNull { it.timestampMillis }
            ?: nowMillis

        return CommunityHazard(
            communityHazardId = clusterId,
            latitude = centroidLat,
            longitude = centroidLon,
            eventCategory = eventType,
            severity = evaluation.severity,
            confidenceScore = evaluation.breakdown.score,
            lifecycleStatus = evaluation.lifecycleStatus,
            independentContributorCount = evaluation.independentContributorCount,
            independentRideCount = evaluation.independentRideCount,
            observationCount = inWindow.size,
            repairReportCount = evaluation.repairReportCount,
            falsePositiveReportCount = evaluation.falsePositiveReportCount,
            firstObservedMillis = firstObserved,
            lastObservedMillis = lastObserved,
            updatedAtMillis = maxOf(lastObserved, feedbacks.maxOfOrNull { it.timestampMillis } ?: 0L, nowMillis),
            evidenceSummary = evaluation.breakdown.summary,
            matchesCsvHazardId = matchedCsv?.id,
            travelBearingDegrees = travelBearingDegrees,
            sourceLabel = if (matchedCsv != null) "COMMUNITY_AND_CSV" else "COMMUNITY"
        )
    }

    companion object {
        private const val ONE_HOUR_MILLIS = 60L * 60L * 1000L
    }
}
