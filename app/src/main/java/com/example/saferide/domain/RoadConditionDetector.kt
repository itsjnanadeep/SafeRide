package com.example.saferide.domain

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.ProcessedAccelerometerSample
import com.example.saferide.data.model.RawAccelerometerSample
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionConfig
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionSource
import com.example.saferide.data.model.RoadConditionVerificationStatus
import java.util.ArrayDeque

/**
 * Evaluates filtered accelerometer magnitudes over short rolling windows to classify
 * unverified [RoadConditionEvent] observations while filtering out stationary phone handling,
 * clustering single impacts, and enforcing per-type cooldowns.
 */
class RoadConditionDetector(
    private val config: RoadConditionConfig = RoadConditionConfig(),
    private val processor: AccelerometerProcessor = AccelerometerProcessor(config)
) {
    private data class ImpactCluster(
        val firstTimestampMillis: Long,
        var lastPeakTimestampMillis: Long,
        var maxMagnitudeMps2: Float,
        var sampleCount: Int
    )

    private data class ConfidenceAssessment(
        val allowDetection: Boolean,
        val confidenceLevel: RoadConditionConfidence,
        val confidenceScore: Float,
        val reliableLatitude: Double?,
        val reliableLongitude: Double?,
        val gpsAccuracyMeters: Float?,
        val speedMetersPerSecond: Float?
    )

    private val windowSamples = ArrayDeque<ProcessedAccelerometerSample>()
    private var pendingImpactCluster: ImpactCluster? = null
    private var lastImpactEmittedAtMillis: Long? = null
    private var lastRoughEmittedAtMillis: Long? = null
    private var eventSeq = 0L

    fun reset() {
        processor.reset()
        windowSamples.clear()
        pendingImpactCluster = null
        lastImpactEmittedAtMillis = null
        lastRoughEmittedAtMillis = null
    }

    /**
     * Feeds a single raw accelerometer reading under the active ride/GPS context.
     * Calling [flushPending] is optional when samples arrive continuously, because each
     * subsequent sample also closes expired impact clusters.
     */
    fun onAccelerometerSample(
        sample: RawAccelerometerSample,
        rideSessionId: String?,
        rideState: RideTrackingUiState
    ): List<RoadConditionEvent> {
        if (!rideState.isRideActive || rideSessionId.isNullOrBlank()) {
            return emptyList()
        }

        val processed = processor.process(sample) ?: return emptyList()
        val nowMillis = processed.timestampMillis
        pruneRollingWindow(nowMillis)
        windowSamples.addLast(processed)

        val emitted = mutableListOf<RoadConditionEvent>()

        // 1. Finalize any matured impact cluster whose clustering gap has elapsed.
        flushExpiredImpactCluster(
            nowMillis = nowMillis,
            rideSessionId = rideSessionId,
            rideState = rideState,
            sink = emitted
        )

        val magnitude = processed.linearMagnitudeMps2
        // 2. Track or initiate an impact cluster when magnitude crosses impact threshold.
        if (magnitude >= config.impactThresholdMps2) {
            val activeCluster = pendingImpactCluster
            if (activeCluster != null &&
                nowMillis - activeCluster.lastPeakTimestampMillis <= config.impactClusterWindowMillis
            ) {
                activeCluster.lastPeakTimestampMillis = nowMillis
                if (magnitude > activeCluster.maxMagnitudeMps2) {
                    activeCluster.maxMagnitudeMps2 = magnitude
                }
                activeCluster.sampleCount++
            } else if (!isInImpactCooldown(nowMillis)) {
                pendingImpactCluster = ImpactCluster(
                    firstTimestampMillis = nowMillis,
                    lastPeakTimestampMillis = nowMillis,
                    maxMagnitudeMps2 = magnitude,
                    sampleCount = 1
                )
            }
            return emitted
        }

        // 3. Evaluate repeated rough-road vibration patterns when not inside an active impact cluster.
        if (pendingImpactCluster == null && !isInRoughCooldown(nowMillis) && !isInImpactCooldown(nowMillis)) {
            evaluateRoughRoadPattern(
                nowMillis = nowMillis,
                rideSessionId = rideSessionId,
                rideState = rideState
            )?.let { roughEvent ->
                lastRoughEmittedAtMillis = nowMillis
                emitted.add(roughEvent)
            }
        }

        return emitted
    }

    /**
     * Flushes any pending impact cluster once the quiet clustering interval has passed.
     */
    fun flushPending(
        nowMillis: Long,
        rideSessionId: String?,
        rideState: RideTrackingUiState
    ): List<RoadConditionEvent> {
        if (!rideState.isRideActive || rideSessionId.isNullOrBlank()) {
            return emptyList()
        }
        val emitted = mutableListOf<RoadConditionEvent>()
        flushExpiredImpactCluster(nowMillis, rideSessionId, rideState, emitted)
        return emitted
    }

    private fun flushExpiredImpactCluster(
        nowMillis: Long,
        rideSessionId: String,
        rideState: RideTrackingUiState,
        sink: MutableList<RoadConditionEvent>
    ) {
        val cluster = pendingImpactCluster ?: return
        if (nowMillis - cluster.lastPeakTimestampMillis < config.impactClusterWindowMillis) {
            return
        }
        pendingImpactCluster = null

        if (isInImpactCooldown(cluster.firstTimestampMillis)) {
            return
        }

        val confidence = assessGpsConfidence(
            eventTimestampMillis = cluster.lastPeakTimestampMillis,
            rideState = rideState
        )
        if (!confidence.allowDetection) {
            return
        }

        lastImpactEmittedAtMillis = cluster.lastPeakTimestampMillis
        // Also suppress redundant rough-road classification triggered by the same single jolt.
        if (lastRoughEmittedAtMillis == null ||
            cluster.lastPeakTimestampMillis - lastRoughEmittedAtMillis!! < config.roughCooldownMillis
        ) {
            lastRoughEmittedAtMillis = cluster.lastPeakTimestampMillis
        }

        sink.add(
            RoadConditionEvent(
                id = "${rideSessionId}_evt_${++eventSeq}",
                rideSessionId = rideSessionId,
                timestampMillis = cluster.lastPeakTimestampMillis,
                latitude = confidence.reliableLatitude,
                longitude = confidence.reliableLongitude,
                eventType = RoadConditionEventType.POSSIBLE_IMPACT,
                peakLinearAccelerationMps2 = cluster.maxMagnitudeMps2,
                severity = classifyImpactSeverity(cluster.maxMagnitudeMps2),
                confidenceLevel = confidence.confidenceLevel,
                confidenceScore = confidence.confidenceScore,
                gpsAccuracyMeters = confidence.gpsAccuracyMeters,
                speedMetersPerSecond = confidence.speedMetersPerSecond,
                source = RoadConditionSource.ACCELEROMETER,
                verificationStatus = RoadConditionVerificationStatus.UNVERIFIED,
                clusteredSampleCount = cluster.sampleCount
            )
        )
    }

    private fun evaluateRoughRoadPattern(
        nowMillis: Long,
        rideSessionId: String,
        rideState: RideTrackingUiState
    ): RoadConditionEvent? {
        var distinctPeaks = 0
        var lastAcceptedPeakMs = Long.MIN_VALUE
        var maxPeak = 0f

        for (sample in windowSamples) {
            if (sample.linearMagnitudeMps2 >= config.roughPeakThresholdMps2) {
                if (lastAcceptedPeakMs == Long.MIN_VALUE ||
                    sample.timestampMillis - lastAcceptedPeakMs >= config.minRoughPeakSpacingMillis
                ) {
                    distinctPeaks++
                    lastAcceptedPeakMs = sample.timestampMillis
                }
                if (sample.linearMagnitudeMps2 > maxPeak) {
                    maxPeak = sample.linearMagnitudeMps2
                }
            }
        }

        if (distinctPeaks < config.minRoughPeakCount) {
            return null
        }

        val confidence = assessGpsConfidence(
            eventTimestampMillis = nowMillis,
            rideState = rideState
        )
        if (!confidence.allowDetection) {
            return null
        }

        return RoadConditionEvent(
            id = "${rideSessionId}_evt_${++eventSeq}",
            rideSessionId = rideSessionId,
            timestampMillis = nowMillis,
            latitude = confidence.reliableLatitude,
            longitude = confidence.reliableLongitude,
            eventType = RoadConditionEventType.ROUGH_ROAD,
            peakLinearAccelerationMps2 = maxPeak,
            severity = classifyRoughRoadSeverity(maxPeak),
            confidenceLevel = confidence.confidenceLevel,
            confidenceScore = confidence.confidenceScore,
            gpsAccuracyMeters = confidence.gpsAccuracyMeters,
            speedMetersPerSecond = confidence.speedMetersPerSecond,
            source = RoadConditionSource.ACCELEROMETER,
            verificationStatus = RoadConditionVerificationStatus.UNVERIFIED,
            clusteredSampleCount = distinctPeaks
        )
    }

    private fun assessGpsConfidence(
        eventTimestampMillis: Long,
        rideState: RideTrackingUiState
    ): ConfidenceAssessment {
        val fix: AcceptedLocationFix? = rideState.latestFix
        if (fix == null ||
            rideState.gpsStatus == GpsTrackingStatus.SEARCHING ||
            rideState.gpsStatus == GpsTrackingStatus.UNAVAILABLE
        ) {
            // GPS is unavailable or still searching: allow sensor observation at LOW confidence
            // without coordinates so poor GPS never disables sensor detection.
            return ConfidenceAssessment(
                allowDetection = true,
                confidenceLevel = RoadConditionConfidence.LOW,
                confidenceScore = 0.25f,
                reliableLatitude = null,
                reliableLongitude = null,
                gpsAccuracyMeters = fix?.accuracyMeters,
                speedMetersPerSecond = fix?.speedMetersPerSecond
            )
        }

        val gpsAgeMillis = eventTimestampMillis - fix.timestampMillis
        val isFresh = gpsAgeMillis in -FUTURE_GPS_TOLERANCE_MS..config.maxGpsAgeMillis
        val accuracy = fix.accuracyMeters
        val isReasonablyAccurate = accuracy.isFinite() && accuracy > 0f && accuracy <= config.acceptableGpsAccuracyMeters
        val isVeryAccurate = accuracy.isFinite() && accuracy > 0f && accuracy <= config.goodGpsAccuracyMeters

        val speed = fix.speedMetersPerSecond
        val speedIndicatesMoving = speed != null && speed.isFinite() && speed >= config.minRidingSpeedMps
        val speedIndicatesStationary = speed != null && speed.isFinite() && speed < config.minRidingSpeedMps

        // Reject clear stationary handling (phone picked up / bumped while parked) when recent
        // accurate GPS confirms the rider is not moving.
        if (isFresh && isReasonablyAccurate && !fix.isMoving && (speed == null || speedIndicatesStationary)) {
            return ConfidenceAssessment(
                allowDetection = false,
                confidenceLevel = RoadConditionConfidence.LOW,
                confidenceScore = 0f,
                reliableLatitude = null,
                reliableLongitude = null,
                gpsAccuracyMeters = accuracy,
                speedMetersPerSecond = speed
            )
        }

        var score = 0.2f
        if (isFresh) {
            score += 0.25f
            if (isVeryAccurate) {
                score += 0.25f
            } else if (isReasonablyAccurate) {
                score += 0.15f
            }
            if (fix.isMoving || speedIndicatesMoving) {
                score += 0.30f
            } else if (speedIndicatesStationary) {
                score -= 0.15f
            }
        } else {
            // Stale GPS weakens certainty; cap confidence to LOW and omit stale coordinates.
            score = if (fix.isMoving || speedIndicatesMoving) 0.35f else 0.20f
        }

        val clampedScore = score.coerceIn(0.1f, 1.0f)
        val level = when {
            !isFresh -> RoadConditionConfidence.LOW
            clampedScore >= 0.75f -> RoadConditionConfidence.HIGH
            clampedScore >= 0.45f -> RoadConditionConfidence.MEDIUM
            else -> RoadConditionConfidence.LOW
        }

        val attachCoords = isFresh && isReasonablyAccurate && fix.latitude.isFinite() && fix.longitude.isFinite()
        return ConfidenceAssessment(
            allowDetection = true,
            confidenceLevel = level,
            confidenceScore = clampedScore,
            reliableLatitude = if (attachCoords) fix.latitude else null,
            reliableLongitude = if (attachCoords) fix.longitude else null,
            gpsAccuracyMeters = if (accuracy.isFinite()) accuracy else null,
            speedMetersPerSecond = if (speed != null && speed.isFinite()) speed else null
        )
    }

    private fun pruneRollingWindow(nowMillis: Long) {
        val cutoff = nowMillis - config.roughWindowMillis
        while (windowSamples.isNotEmpty() && windowSamples.first().timestampMillis < cutoff) {
            windowSamples.removeFirst()
        }
    }

    private fun isInImpactCooldown(timestampMillis: Long): Boolean {
        val last = lastImpactEmittedAtMillis ?: return false
        return timestampMillis - last < config.impactCooldownMillis
    }

    private fun isInRoughCooldown(timestampMillis: Long): Boolean {
        val last = lastRoughEmittedAtMillis ?: return false
        return timestampMillis - last < config.roughCooldownMillis
    }

    private fun classifyImpactSeverity(peakMagnitudeMps2: Float): RoadConditionSeverity {
        return when {
            peakMagnitudeMps2 >= config.highImpactThresholdMps2 -> RoadConditionSeverity.HIGH
            peakMagnitudeMps2 >= config.mediumImpactThresholdMps2 -> RoadConditionSeverity.MEDIUM
            else -> RoadConditionSeverity.LOW
        }
    }

    private fun classifyRoughRoadSeverity(maxMagnitudeMps2: Float): RoadConditionSeverity {
        return when {
            maxMagnitudeMps2 >= config.roughHighPeakThresholdMps2 -> RoadConditionSeverity.HIGH
            maxMagnitudeMps2 >= config.roughMediumPeakThresholdMps2 -> RoadConditionSeverity.MEDIUM
            else -> RoadConditionSeverity.LOW
        }
    }

    companion object {
        private const val FUTURE_GPS_TOLERANCE_MS = 5_000L
    }
}
