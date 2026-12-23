package com.example.saferide.domain

import com.example.saferide.data.model.CommunityAggregationConfig
import com.example.saferide.data.model.CommunityObservationSubmission
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.TravelDirectionState

/**
 * Transforms an eligible [RoadConditionEvent] into a minimal, privacy-preserving
 * [CommunityObservationSubmission] ready for local offline queueing.
 *
 * Enforces:
 * - Explicit opt-in consent before creating an uploadable observation.
 * - Authenticated rider UID (pseudonymized locally; Preview Mode never queues uploads).
 * - Reliable finite GPS coordinates within [CommunityAggregationConfig.maxReliableGpsAccuracyMeters].
 * - Zero personal email/phone/display name or full GPS track inclusion.
 */
class CommunityObservationCollector(
    private val config: CommunityAggregationConfig = CommunityAggregationConfig(),
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) {
    sealed interface BuildResult {
        data class Ready(val submission: CommunityObservationSubmission) : BuildResult
        data class Rejected(val reason: String) : BuildResult
    }

    fun prepareSubmission(
        event: RoadConditionEvent,
        isOptedIn: Boolean,
        authenticatedUid: String?,
        travelDirection: TravelDirectionState
    ): BuildResult {
        if (!isOptedIn) {
            return BuildResult.Rejected("Contribution disabled by user privacy setting.")
        }
        if (authenticatedUid.isNullOrBlank()) {
            return BuildResult.Rejected("Authenticated rider account required for community contribution.")
        }
        val lat = event.latitude
        val lon = event.longitude
        val accuracy = event.gpsAccuracyMeters
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() ||
            lat !in -90.0..90.0 || lon !in -180.0..180.0
        ) {
            return BuildResult.Rejected("Missing or invalid GPS coordinates; keeping event local only.")
        }
        if (accuracy == null || !accuracy.isFinite() || accuracy <= 0f ||
            accuracy > config.maxReliableGpsAccuracyMeters
        ) {
            return BuildResult.Rejected("GPS accuracy ($accuracy m) is too coarse for spatial clustering.")
        }
        if (event.rideSessionId.isBlank() || event.id.isBlank()) {
            return BuildResult.Rejected("Missing observation or ride reference.")
        }

        val contributorRef = ContributorPseudonymGenerator.pseudonymousContributorRef(authenticatedUid)
        val rideRef = ContributorPseudonymGenerator.pseudonymousRideRef(authenticatedUid, event.rideSessionId)

        val submission = CommunityObservationSubmission(
            observationId = event.id,
            ownerUid = authenticatedUid,
            contributorRef = contributorRef,
            rideRef = rideRef,
            latitude = lat,
            longitude = lon,
            gpsAccuracyMeters = accuracy,
            speedMetersPerSecond = event.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0f },
            travelBearingDegrees = if (travelDirection.isReliable) {
                travelDirection.bearingDegrees?.takeIf { it.isFinite() }
            } else {
                null
            },
            isDirectionReliable = travelDirection.isReliable && travelDirection.bearingDegrees != null,
            timestampMillis = event.timestampMillis,
            eventType = event.eventType,
            severity = event.severity,
            confidenceLevel = event.confidenceLevel,
            confidenceScore = event.confidenceScore,
            peakLinearAccelerationMps2 = event.peakLinearAccelerationMps2,
            source = event.source,
            verificationStatus = event.verificationStatus,
            createdAtMillis = nowMillisProvider()
        )
        return BuildResult.Ready(submission)
    }
}
