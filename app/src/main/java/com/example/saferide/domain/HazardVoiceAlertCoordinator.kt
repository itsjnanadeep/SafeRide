package com.example.saferide.domain

import com.example.saferide.data.model.ForwardHazardDetection
import com.example.saferide.data.model.GpsTrackingStatus
import com.example.saferide.data.model.HazardDetectionEvaluation
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.QueuedHazardAnnouncement
import com.example.saferide.data.model.RideTrackingUiState
import com.example.saferide.data.model.RoadHazard
import com.example.saferide.data.model.SpeechEngineStatus
import com.example.saferide.data.model.SpeechRequest
import com.example.saferide.data.model.VoiceAlertSnapshot
import com.example.saferide.data.model.VoiceAlertStage
import com.example.saferide.data.repository.VoiceAlertPreferencesRepository
import com.example.saferide.service.SpeechEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Coordinates staged advance (200 m) and close (75 m) voice hazard announcements
 * with per-hazard suppression, re-arm hysteresis, priority ordering, cooldown pacing,
 * stale-queue pruning, and safe ride/logout cleanup.
 */
class HazardVoiceAlertCoordinator(
    private val speechEngine: SpeechEngine,
    private val preferencesRepository: VoiceAlertPreferencesRepository,
    private val coroutineScope: CoroutineScope? = null,
    private val elapsedMillisProvider: () -> Long = { System.nanoTime() / 1_000_000L },
    val advanceDistanceMeters: Float = DEFAULT_ADVANCE_DISTANCE_METERS,
    val closeDistanceMeters: Float = DEFAULT_CLOSE_DISTANCE_METERS,
    val rearmDistanceMeters: Float = DEFAULT_REARM_DISTANCE_METERS,
    val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
    val maxQueueSize: Int = MAX_PENDING_QUEUE_SIZE,
    val staleQueueAgeMillis: Long = STALE_QUEUE_AGE_MILLIS
) {
    private data class HazardAlertState(
        val hazard: RoadHazard,
        var advanceWarned: Boolean = false,
        var closeWarned: Boolean = false
    )

    private val lock = Any()
    private val alertStates = LinkedHashMap<String, HazardAlertState>()
    private val pendingQueue = mutableListOf<QueuedHazardAnnouncement>()

    private var sessionActive = false
    private var lastRideState: RideTrackingUiState = RideTrackingUiState()
    private var lastEvaluation: HazardDetectionEvaluation = HazardDetectionEvaluation()
    private var currentlySpeaking: QueuedHazardAnnouncement? = null
    private var lastAnnouncementEndedAtMillis: Long? = null
    private var nextUtteranceSeq = 0L
    private var scheduledFlushJob: Job? = null

    private val _snapshot = MutableStateFlow(VoiceAlertSnapshot())
    val snapshot: StateFlow<VoiceAlertSnapshot> = _snapshot.asStateFlow()

    init {
        coroutineScope?.launch {
            preferencesRepository.preferences.collect { prefs ->
                onPreferencesChanged(prefs.voiceAlertsEnabled)
            }
        }
        coroutineScope?.launch {
            speechEngine.status.collect { status ->
                if (status == SpeechEngineStatus.READY) {
                    flushQueueIfReady()
                } else {
                    synchronized(lock) {
                        publishSnapshotLocked()
                    }
                }
            }
        }
    }

    fun onRideStarted() {
        synchronized(lock) {
            if (sessionActive) return
            scheduledFlushJob?.cancel()
            scheduledFlushJob = null
            alertStates.clear()
            pendingQueue.clear()
            currentlySpeaking = null
            lastAnnouncementEndedAtMillis = null
            lastRideState = RideTrackingUiState(isRideActive = true)
            lastEvaluation = HazardDetectionEvaluation()
            sessionActive = true
            speechEngine.stopAndClear()
            if (preferencesRepository.preferences.value.voiceAlertsEnabled) {
                speechEngine.initialize()
            }
            publishSnapshotLocked(clearLastAnnouncement = true)
        }
    }

    fun onPreferencesChanged(voiceAlertsEnabled: Boolean) {
        synchronized(lock) {
            if (!voiceAlertsEnabled) {
                scheduledFlushJob?.cancel()
                scheduledFlushJob = null
                pendingQueue.clear()
                currentlySpeaking = null
                speechEngine.stopAndClear()
                publishSnapshotLocked()
            } else if (sessionActive) {
                speechEngine.initialize()
                flushQueueLocked()
            }
        }
    }

    fun onDetectionUpdate(
        rideState: RideTrackingUiState,
        evaluation: HazardDetectionEvaluation
    ) {
        synchronized(lock) {
            lastRideState = rideState
            lastEvaluation = evaluation

            if (!sessionActive || !rideState.isRideActive) {
                pendingQueue.clear()
                publishSnapshotLocked()
                return
            }

            val latestFix = rideState.latestFix
            if (latestFix != null) {
                rearmMovedAwayHazardsLocked(
                    riderLatitude = latestFix.latitude,
                    riderLongitude = latestFix.longitude
                )
            }

            val prefs = preferencesRepository.preferences.value
            if (!prefs.voiceAlertsEnabled) {
                pendingQueue.clear()
                currentlySpeaking = null
                speechEngine.stopAndClear()
                publishSnapshotLocked()
                return
            }

            if (speechEngine.status.value == SpeechEngineStatus.UNINITIALIZED) {
                speechEngine.initialize()
            }

            if (canAcceptDetectionsLocked(rideState, evaluation)) {
                val now = elapsedMillisProvider()
                for (detection in evaluation.aheadHazards) {
                    val hazard = detection.hazard
                    if (!hazard.isActiveForDetection) continue
                    val distance = detection.distanceMeters
                    if (!distance.isFinite() || distance < 0f || distance > evaluation.detectionRadiusMeters.toFloat()) {
                        continue
                    }

                    val targetStage = when {
                        distance <= closeDistanceMeters -> VoiceAlertStage.CLOSE
                        distance <= advanceDistanceMeters -> VoiceAlertStage.ADVANCE
                        else -> null
                    } ?: continue

                    val record = alertStates.getOrPut(hazard.id) { HazardAlertState(hazard = hazard) }
                    val shouldTrigger = when (targetStage) {
                        VoiceAlertStage.CLOSE -> {
                            if (!record.closeWarned) {
                                record.closeWarned = true
                                // Mark advance as consumed too so bouncing 70m -> 85m does not speak advance afterward.
                                record.advanceWarned = true
                                true
                            } else {
                                false
                            }
                        }
                        VoiceAlertStage.ADVANCE -> {
                            if (!record.advanceWarned && !record.closeWarned) {
                                record.advanceWarned = true
                                true
                            } else {
                                false
                            }
                        }
                    }

                    if (shouldTrigger) {
                        enqueueAnnouncementLocked(
                            detection = detection,
                            stage = targetStage,
                            nowMillis = now
                        )
                    }
                }
            }

            pruneStaleAnnouncementsLocked()
            flushQueueLocked()
            enforceMaxQueueSizeLocked()
            publishSnapshotLocked()
        }
    }

    fun flushQueueIfReady() {
        synchronized(lock) {
            if (!sessionActive) return
            pruneStaleAnnouncementsLocked()
            flushQueueLocked()
            enforceMaxQueueSizeLocked()
            publishSnapshotLocked()
        }
    }

    fun onRideEnded() {
        synchronized(lock) {
            sessionActive = false
            scheduledFlushJob?.cancel()
            scheduledFlushJob = null
            pendingQueue.clear()
            alertStates.clear()
            currentlySpeaking = null
            lastAnnouncementEndedAtMillis = null
            lastRideState = RideTrackingUiState()
            lastEvaluation = HazardDetectionEvaluation()
            speechEngine.stopAndClear()
            speechEngine.shutdown()
            publishSnapshotLocked(clearLastAnnouncement = true)
        }
    }

    private fun canAcceptDetectionsLocked(
        rideState: RideTrackingUiState,
        evaluation: HazardDetectionEvaluation
    ): Boolean {
        val fix = rideState.latestFix ?: return false
        return rideState.isRideActive &&
            rideState.gpsStatus == GpsTrackingStatus.ACTIVE &&
            fix.isMoving &&
            evaluation.directionState.isReliable
    }

    private fun rearmMovedAwayHazardsLocked(
        riderLatitude: Double,
        riderLongitude: Double
    ) {
        if (alertStates.isEmpty()) return
        val iterator = alertStates.entries.iterator()
        while (iterator.hasNext()) {
            val (hazardId, state) = iterator.next()
            val distance = LocationFixEvaluator.haversineDistanceMeters(
                lat1 = riderLatitude,
                lon1 = riderLongitude,
                lat2 = state.hazard.latitude,
                lon2 = state.hazard.longitude
            )
            if (distance > rearmDistanceMeters) {
                iterator.remove()
                pendingQueue.removeAll { it.hazardId == hazardId }
            }
        }
    }

    private fun enqueueAnnouncementLocked(
        detection: ForwardHazardDetection,
        stage: VoiceAlertStage,
        nowMillis: Long
    ) {
        val hazard = detection.hazard
        // Replace any existing queued warning for the same hazard (e.g., upgrade ADVANCE -> CLOSE).
        pendingQueue.removeAll { it.hazardId == hazard.id }

        val announcement = QueuedHazardAnnouncement(
            utteranceId = "saferide_alert_${++nextUtteranceSeq}",
            hazardId = hazard.id,
            stage = stage,
            severity = hazard.severity,
            distanceMeters = detection.distanceMeters,
            spokenText = formatAnnouncementText(
                stage = stage,
                distanceMeters = detection.distanceMeters,
                severity = hazard.severity
            ),
            enqueuedAtMillis = nowMillis
        )
        pendingQueue.add(announcement)
        sortPendingQueueLocked()
    }

    private fun enforceMaxQueueSizeLocked() {
        if (pendingQueue.size > maxQueueSize) {
            sortPendingQueueLocked()
            while (pendingQueue.size > maxQueueSize) {
                pendingQueue.removeAt(pendingQueue.lastIndex)
            }
        }
    }

    private fun sortPendingQueueLocked() {
        pendingQueue.sortWith(
            compareBy<QueuedHazardAnnouncement>(
                { stageRank(it.stage) },
                { severityRank(it.severity) },
                { it.distanceMeters },
                { it.enqueuedAtMillis }
            )
        )
    }

    private fun pruneStaleAnnouncementsLocked() {
        if (pendingQueue.isEmpty()) return
        if (!canAcceptDetectionsLocked(lastRideState, lastEvaluation) ||
            !preferencesRepository.preferences.value.voiceAlertsEnabled
        ) {
            pendingQueue.clear()
            return
        }

        val now = elapsedMillisProvider()
        val activeAheadIds = lastEvaluation.aheadHazards
            .asSequence()
            .filter { it.hazard.isActiveForDetection && it.distanceMeters <= lastEvaluation.detectionRadiusMeters.toFloat() }
            .map { it.hazard.id }
            .toHashSet()

        pendingQueue.removeAll { item ->
            item.hazardId !in activeAheadIds || (now - item.enqueuedAtMillis) > staleQueueAgeMillis
        }
    }

    private fun flushQueueLocked() {
        if (!sessionActive ||
            currentlySpeaking != null ||
            pendingQueue.isEmpty() ||
            !preferencesRepository.preferences.value.voiceAlertsEnabled ||
            !canAcceptDetectionsLocked(lastRideState, lastEvaluation)
        ) {
            publishSnapshotLocked()
            return
        }

        val engineStatus = speechEngine.status.value
        if (engineStatus != SpeechEngineStatus.READY) {
            publishSnapshotLocked()
            return
        }

        val now = elapsedMillisProvider()
        val lastEnded = lastAnnouncementEndedAtMillis
        if (lastEnded != null) {
            val remainingCooldownMs = cooldownMillis - (now - lastEnded)
            if (remainingCooldownMs > 0L) {
                scheduleDelayedFlushLocked(remainingCooldownMs)
                publishSnapshotLocked()
                return
            }
        }

        sortPendingQueueLocked()
        val next = pendingQueue.removeAt(0)
        val speechRate = preferencesRepository.preferences.value.speechRatePreset.rate
        currentlySpeaking = next

        val started = speechEngine.speak(
            request = SpeechRequest(
                utteranceId = next.utteranceId,
                text = next.spokenText,
                speechRate = speechRate
            ),
            onDone = { completedId -> handleUtteranceFinished(completedId) },
            onError = { failedId -> handleUtteranceFinished(failedId) }
        )

        if (!started) {
            currentlySpeaking = null
            publishSnapshotLocked()
        } else {
            _snapshot.value = VoiceAlertSnapshot(
                speechEngineStatus = speechEngine.status.value,
                lastSpokenAnnouncement = next.spokenText,
                currentlySpeakingHazardId = next.hazardId,
                pendingQueueCount = pendingQueue.size
            )
        }
    }

    private fun handleUtteranceFinished(utteranceId: String) {
        synchronized(lock) {
            if (currentlySpeaking?.utteranceId != utteranceId) {
                return
            }
            currentlySpeaking = null
            lastAnnouncementEndedAtMillis = elapsedMillisProvider()
            pruneStaleAnnouncementsLocked()

            if (pendingQueue.isNotEmpty() && sessionActive) {
                if (cooldownMillis <= 0L) {
                    flushQueueLocked()
                } else {
                    scheduleDelayedFlushLocked(cooldownMillis)
                }
            }
            publishSnapshotLocked()
        }
    }

    private fun scheduleDelayedFlushLocked(delayMillis: Long) {
        val scope = coroutineScope ?: return
        scheduledFlushJob?.cancel()
        scheduledFlushJob = scope.launch {
            delay(delayMillis.coerceAtLeast(1L))
            flushQueueIfReady()
        }
    }

    private fun publishSnapshotLocked(clearLastAnnouncement: Boolean = false) {
        _snapshot.value = VoiceAlertSnapshot(
            speechEngineStatus = speechEngine.status.value,
            lastSpokenAnnouncement = if (clearLastAnnouncement) null else _snapshot.value.lastSpokenAnnouncement,
            currentlySpeakingHazardId = currentlySpeaking?.hazardId,
            pendingQueueCount = pendingQueue.size
        )
    }

    private fun stageRank(stage: VoiceAlertStage): Int {
        return when (stage) {
            VoiceAlertStage.CLOSE -> 0
            VoiceAlertStage.ADVANCE -> 1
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
        const val DEFAULT_ADVANCE_DISTANCE_METERS = 200f
        const val DEFAULT_CLOSE_DISTANCE_METERS = 75f
        const val DEFAULT_REARM_DISTANCE_METERS = 450f
        const val DEFAULT_COOLDOWN_MILLIS = 4_000L
        const val MAX_PENDING_QUEUE_SIZE = 3
        const val STALE_QUEUE_AGE_MILLIS = 10_000L

        fun formatAnnouncementText(
            stage: VoiceAlertStage,
            distanceMeters: Float,
            severity: HazardSeverity
        ): String {
            val roundedMeters = distanceMeters.roundToInt().coerceAtLeast(1)
            val unitWord = if (roundedMeters == 1) "metre" else "metres"
            return when (stage) {
                VoiceAlertStage.ADVANCE -> {
                    val severitySentence = when (severity) {
                        HazardSeverity.HIGH -> " High severity."
                        HazardSeverity.MEDIUM -> " Medium severity."
                        HazardSeverity.LOW -> " Low severity."
                        HazardSeverity.UNKNOWN -> ""
                    }
                    "Road hazard ahead in approximately $roundedMeters $unitWord.$severitySentence"
                }
                VoiceAlertStage.CLOSE -> {
                    val severitySentence = if (severity == HazardSeverity.HIGH) {
                        " High severity."
                    } else {
                        ""
                    }
                    "Caution. Road hazard ahead in approximately $roundedMeters $unitWord.$severitySentence"
                }
            }
        }
    }
}
