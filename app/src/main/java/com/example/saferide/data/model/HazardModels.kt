package com.example.saferide.data.model

/**
 * Resolution status reported for a road-hazard entry.
 */
enum class HazardStatus {
    OPEN,
    FIXED;

    companion object {
        fun fromCsvValue(raw: String): HazardStatus? {
            return when (raw.trim().lowercase()) {
                "open" -> OPEN
                "fixed" -> FIXED
                else -> null
            }
        }
    }
}

/**
 * Qualitative severity level of a road hazard.
 * Unassessed entries remain [UNKNOWN] rather than inventing a numeric score.
 */
enum class HazardSeverity {
    LOW,
    MEDIUM,
    HIGH,
    UNKNOWN;

    companion object {
        fun fromCsvValue(raw: String): HazardSeverity {
            return when (raw.trim().lowercase()) {
                "low" -> LOW
                "medium" -> MEDIUM
                "high" -> HIGH
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Immutable local road-hazard record mapped from `saferide_hazards_clean.csv`.
 */
data class RoadHazard(
    val id: String,
    val city: String,
    val latitude: Double,
    val longitude: Double,
    val status: HazardStatus,
    val verifiedRepair: Boolean,
    val severity: HazardSeverity,
    val reportedOn: String?,
    val repairedOn: String?,
    val repairAuthority: String?,
    val area: String?,
    val source: String?,
    val beforePhotoUrl: String?,
    val afterPhotoUrl: String?,
    val repairPage: String?
) {
    /**
     * Records marked `status=fixed` are excluded from active detection regardless of `verified_repair`.
     */
    val isActiveForDetection: Boolean
        get() = status != HazardStatus.FIXED
}

/**
 * Active road hazard paired with its straight-line Haversine distance from a query point.
 */
data class NearbyHazard(
    val hazard: RoadHazard,
    val distanceMeters: Float
)

/**
 * Captures a single CSV row failure without blocking valid records from loading.
 */
data class HazardParseFailure(
    val lineNumber: Int,
    val reason: String
)

/**
 * Result of a one-time offline CSV parse pass.
 */
data class HazardDatasetLoadResult(
    val allHazards: List<RoadHazard>,
    val activeHazards: List<RoadHazard>,
    val totalRecordsCount: Int,
    val activeRecordsCount: Int,
    val excludedFixedCount: Int,
    val unknownSeverityActiveCount: Int,
    val failures: List<HazardParseFailure>
)

/**
 * Lifecycle state of the local offline hazard dataset.
 */
sealed interface HazardDatasetState {
    data object NotLoaded : HazardDatasetState
    data object Loading : HazardDatasetState
    data class Loaded(val summary: HazardDatasetLoadResult) : HazardDatasetState
    data class Error(val message: String) : HazardDatasetState
}
