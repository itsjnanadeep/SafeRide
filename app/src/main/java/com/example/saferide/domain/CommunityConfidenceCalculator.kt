package com.example.saferide.domain

import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityConfidenceBreakdown
import com.example.saferide.data.model.CommunityFeedbackSubmission
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.CommunityObservationSubmission
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.RoadConditionSeverity
import java.util.Locale
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computes explainable confidence scores and backend-controlled hazard lifecycle states
 * from independent contributor & ride evidence within the configured evidence window.
 */
object CommunityConfidenceCalculator {

    fun evaluateCluster(
        observationsInWindow: List<CommunityObservationSubmission>,
        feedbacks: List<CommunityFeedbackSubmission>,
        centroidLatitude: Double,
        centroidLongitude: Double,
        nowMillis: Long,
        config: CommunityAggregationConfig = CommunityAggregationConfig(),
        adminForceInactive: Boolean = false
    ): EvaluationOutput {
        val uniqueContributors = observationsInWindow.map { it.contributorRef }.toSet()
        val uniqueRides = observationsInWindow.map { "${it.contributorRef}:${it.rideRef}" }.toSet()

        val independentContributorCount = uniqueContributors.size
        val independentRideCount = uniqueRides.size
        val observationCount = observationsInWindow.size

        // One contributor with multiple rides must never count as multiple independent contributors.
        // We also cap the ride contribution when there is only 1 contributor so repeated solo rides
        // cannot push confidence into HIGH_CONFIDENCE or COMMUNITY_CONFIRMED.
        val contributorRatio = min(
            1.0,
            independentContributorCount.toDouble() /
                config.minIndependentContributorsForPromotion.coerceAtLeast(1)
        )
        val effectiveRides = if (independentContributorCount <= 1) {
            1.0
        } else {
            min(
                independentRideCount.toDouble(),
                independentContributorCount.toDouble() * 1.5
            )
        }
        val rideRatio = min(
            1.0,
            effectiveRides / config.minIndependentRidesForPromotion.coerceAtLeast(1)
        )

        val contributorFactor = contributorRatio * 0.40
        val rideFactor = rideRatio * 0.20

        // Collapse multiple observations by the same contributor on the same ride to prevent flood inflation.
        val perContributorBest = observationsInWindow
            .groupBy { it.contributorRef }
            .values
            .map { group -> group.maxByOrNull { it.confidenceScore } ?: group.first() }

        val avgQualityWeight = if (perContributorBest.isEmpty()) {
            0.0
        } else {
            perContributorBest.map { obs ->
                val sevWeight = when (obs.severity) {
                    RoadConditionSeverity.HIGH -> 1.0
                    RoadConditionSeverity.MEDIUM -> 0.78
                    RoadConditionSeverity.LOW -> 0.55
                }
                val sensorConf = obs.confidenceScore.toDouble().coerceIn(0.1, 1.0)
                0.5 * sevWeight + 0.5 * sensorConf
            }.average()
        }
        val qualityFactor = avgQualityWeight.coerceIn(0.0, 1.0) * 0.20

        val meanDistanceToCentroidMeters = if (observationsInWindow.size <= 1) {
            0.0
        } else {
            observationsInWindow.map { obs ->
                LocationFixEvaluator.haversineDistanceMeters(
                    lat1 = centroidLatitude,
                    lon1 = centroidLongitude,
                    lat2 = obs.latitude,
                    lon2 = obs.longitude
                ).toDouble()
            }.average()
        }
        val spatialConsistency = (1.0 - (meanDistanceToCentroidMeters / config.spatialClusterRadiusMeters.coerceAtLeast(1.0)))
            .coerceIn(0.2, 1.0)
        val spatialFactor = if (observationCount == 0) 0.0 else spatialConsistency * 0.10

        val latestTimestamp = observationsInWindow.maxOfOrNull { it.timestampMillis } ?: nowMillis
        val ageMillis = (nowMillis - latestTimestamp).coerceAtLeast(0L)
        val windowRatio = if (config.evidenceWindowMillis > 0L) {
            (ageMillis.toDouble() / config.evidenceWindowMillis.toDouble()).coerceIn(0.0, 2.0)
        } else {
            0.0
        }
        val freshnessScore = if (ageMillis > config.evidenceWindowMillis) {
            0.0
        } else {
            exp(-1.2 * windowRatio).coerceIn(0.25, 1.0)
        }
        val freshnessFactor = if (observationCount == 0) 0.0 else freshnessScore * 0.10

        // Separate repair & contradictory evidence from distinct contributors.
        val distinctFeedbackByContributor = feedbacks
            .groupBy { it.contributorRef }
            .mapValues { (_, list) -> list.maxByOrNull { it.timestampMillis } ?: list.first() }
            .values

        val repairCount = distinctFeedbackByContributor.count {
            it.feedbackType == CommunityFeedbackType.REPAIR_EVIDENCE
        }
        val falsePositiveCount = distinctFeedbackByContributor.count {
            it.feedbackType == CommunityFeedbackType.FALSE_POSITIVE
        }
        val stillPresentCount = distinctFeedbackByContributor.count {
            it.feedbackType == CommunityFeedbackType.STILL_PRESENT
        }

        val netNegativeEvidence = (repairCount + falsePositiveCount - stillPresentCount).coerceAtLeast(0)
        val contradictionPenalty = min(
            0.65,
            netNegativeEvidence.toDouble() * 0.18
        )

        val rawScore = (contributorFactor + rideFactor + qualityFactor + spatialFactor + freshnessFactor - contradictionPenalty)
            .coerceIn(0.0, 1.0)

        val repairDominantRatio = if (independentContributorCount == 0) {
            0.0
        } else {
            netNegativeEvidence.toDouble() / independentContributorCount.toDouble()
        }

        val lifecycleStatus = when {
            adminForceInactive -> CommunityHazardLifecycleStatus.INACTIVE
            repairCount >= config.repairReportsToInactivate &&
                netNegativeEvidence >= config.repairReportsToInactivate ->
                CommunityHazardLifecycleStatus.INACTIVE
            falsePositiveCount >= config.repairReportsToInactivate &&
                repairDominantRatio >= 1.0 ->
                CommunityHazardLifecycleStatus.INACTIVE
            (repairCount >= config.repairReportsToFlagRepairReported ||
                (falsePositiveCount >= config.repairReportsToFlagRepairReported &&
                    repairDominantRatio >= config.contradictoryFalsePositivePenaltyRatio)) &&
                netNegativeEvidence >= config.repairReportsToFlagRepairReported ->
                CommunityHazardLifecycleStatus.REPAIR_REPORTED
            independentContributorCount >= config.minIndependentContributorsForPromotion &&
                independentRideCount >= config.minIndependentRidesForPromotion &&
                rawScore >= config.minConfidenceForConfirmed ->
                CommunityHazardLifecycleStatus.COMMUNITY_CONFIRMED
            independentContributorCount >= config.minIndependentContributorsForPromotion &&
                independentRideCount >= config.minIndependentRidesForPromotion &&
                rawScore >= config.minConfidenceForHighConfidence ->
                CommunityHazardLifecycleStatus.HIGH_CONFIDENCE
            observationCount >= config.minObservationsForCandidate ||
                independentRideCount >= config.minObservationsForCandidate ->
                CommunityHazardLifecycleStatus.CANDIDATE
            else -> CommunityHazardLifecycleStatus.OBSERVED
        }

        val dominantSeverity = resolveSeverity(perContributorBest)
        val summary = buildString {
            append("$independentContributorCount independent rider")
            if (independentContributorCount != 1) append("s")
            append(", $independentRideCount ride")
            if (independentRideCount != 1) append("s")
            append(", $observationCount obs")
            if (repairCount > 0 || falsePositiveCount > 0) {
                append(" ($repairCount repair, $falsePositiveCount false-positive reports)")
            }
            append(
                String.format(
                    Locale.US,
                    " • Confidence %d%%",
                    (rawScore * 100.0).roundToInt()
                )
            )
        }

        return EvaluationOutput(
            lifecycleStatus = lifecycleStatus,
            severity = dominantSeverity,
            breakdown = CommunityConfidenceBreakdown(
                score = rawScore,
                contributorFactor = contributorFactor,
                rideFactor = rideFactor,
                qualityFactor = qualityFactor,
                spatialFactor = spatialFactor,
                freshnessFactor = freshnessFactor,
                contradictionPenalty = contradictionPenalty,
                summary = summary
            ),
            independentContributorCount = independentContributorCount,
            independentRideCount = independentRideCount,
            repairReportCount = repairCount,
            falsePositiveReportCount = falsePositiveCount
        )
    }

    private fun resolveSeverity(observations: List<CommunityObservationSubmission>): HazardSeverity {
        if (observations.isEmpty()) return HazardSeverity.UNKNOWN
        val highCount = observations.count { it.severity == RoadConditionSeverity.HIGH }
        val medCount = observations.count { it.severity == RoadConditionSeverity.MEDIUM }
        return when {
            highCount >= (observations.size + 1) / 2 -> HazardSeverity.HIGH
            highCount + medCount >= (observations.size + 1) / 2 -> HazardSeverity.MEDIUM
            else -> HazardSeverity.LOW
        }
    }

    data class EvaluationOutput(
        val lifecycleStatus: CommunityHazardLifecycleStatus,
        val severity: HazardSeverity,
        val breakdown: CommunityConfidenceBreakdown,
        val independentContributorCount: Int,
        val independentRideCount: Int,
        val repairReportCount: Int,
        val falsePositiveReportCount: Int
    )
}
