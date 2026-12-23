package com.example.saferide.data.model

/**
 * Distance-based voice warning stage along the rider's forward corridor.
 */
enum class VoiceAlertStage {
    ADVANCE,
    CLOSE
}

/**
 * User-selectable Text-to-Speech cadence options stored locally.
 */
enum class SpeechRatePreset(
    val label: String,
    val rate: Float
) {
    SLOW("Slow", 0.9f),
    NORMAL("Normal", 1.05f),
    FAST("Fast", 1.2f);

    companion object {
        fun fromStoredName(name: String?): SpeechRatePreset {
            return entries.firstOrNull { it.name == name } ?: NORMAL
        }
    }
}

/**
 * Locally persisted voice-alert user preferences.
 */
data class VoiceAlertPreferences(
    val voiceAlertsEnabled: Boolean = true,
    val speechRatePreset: SpeechRatePreset = SpeechRatePreset.NORMAL
)

/**
 * Runtime lifecycle state of the speech synthesis backend.
 */
enum class SpeechEngineStatus {
    UNINITIALIZED,
    INITIALIZING,
    READY,
    FAILED
}

/**
 * Payload sent to [com.example.saferide.service.SpeechEngine].
 */
data class SpeechRequest(
    val utteranceId: String,
    val text: String,
    val speechRate: Float
)

/**
 * Queued or active voice announcement associated with a specific active forward hazard.
 */
data class QueuedHazardAnnouncement(
    val utteranceId: String,
    val hazardId: String,
    val stage: VoiceAlertStage,
    val severity: HazardSeverity,
    val distanceMeters: Float,
    val spokenText: String,
    val enqueuedAtMillis: Long
)

/**
 * Snapshot useful for UI inspection and unit-test verification of alert queue decisions.
 */
data class VoiceAlertSnapshot(
    val speechEngineStatus: SpeechEngineStatus = SpeechEngineStatus.UNINITIALIZED,
    val lastSpokenAnnouncement: String? = null,
    val currentlySpeakingHazardId: String? = null,
    val pendingQueueCount: Int = 0
)
