package com.example.saferide.data.local

import androidx.room.TypeConverter
import com.example.saferide.data.model.CommunityFeedbackType
import com.example.saferide.data.model.CommunityHazardLifecycleStatus
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.ObservationUploadSyncState
import com.example.saferide.data.model.RideStatus
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionSource
import com.example.saferide.data.model.RoadConditionVerificationStatus

class SafeRideTypeConverters {

    @TypeConverter
    fun fromRideStatus(value: RideStatus): String = value.name

    @TypeConverter
    fun toRideStatus(raw: String): RideStatus {
        return RideStatus.entries.firstOrNull { it.name == raw } ?: RideStatus.INTERRUPTED
    }

    @TypeConverter
    fun fromEventType(value: RoadConditionEventType): String = value.name

    @TypeConverter
    fun toEventType(raw: String): RoadConditionEventType {
        return RoadConditionEventType.entries.firstOrNull { it.name == raw }
            ?: RoadConditionEventType.POSSIBLE_IMPACT
    }

    @TypeConverter
    fun fromSeverity(value: RoadConditionSeverity): String = value.name

    @TypeConverter
    fun toSeverity(raw: String): RoadConditionSeverity {
        return RoadConditionSeverity.entries.firstOrNull { it.name == raw }
            ?: RoadConditionSeverity.LOW
    }

    @TypeConverter
    fun fromConfidence(value: RoadConditionConfidence): String = value.name

    @TypeConverter
    fun toConfidence(raw: String): RoadConditionConfidence {
        return RoadConditionConfidence.entries.firstOrNull { it.name == raw }
            ?: RoadConditionConfidence.LOW
    }

    @TypeConverter
    fun fromSource(value: RoadConditionSource): String = value.name

    @TypeConverter
    fun toSource(raw: String): RoadConditionSource {
        return RoadConditionSource.entries.firstOrNull { it.name == raw }
            ?: RoadConditionSource.ACCELEROMETER
    }

    @TypeConverter
    fun fromVerificationStatus(value: RoadConditionVerificationStatus): String = value.name

    @TypeConverter
    fun toVerificationStatus(raw: String): RoadConditionVerificationStatus {
        return RoadConditionVerificationStatus.entries.firstOrNull { it.name == raw }
            ?: RoadConditionVerificationStatus.UNVERIFIED
    }

    @TypeConverter
    fun fromHazardSeverity(value: HazardSeverity): String = value.name

    @TypeConverter
    fun toHazardSeverity(raw: String): HazardSeverity {
        return HazardSeverity.entries.firstOrNull { it.name == raw }
            ?: HazardSeverity.UNKNOWN
    }

    @TypeConverter
    fun fromCommunityLifecycle(value: CommunityHazardLifecycleStatus): String = value.name

    @TypeConverter
    fun toCommunityLifecycle(raw: String): CommunityHazardLifecycleStatus {
        return CommunityHazardLifecycleStatus.entries.firstOrNull { it.name == raw }
            ?: CommunityHazardLifecycleStatus.OBSERVED
    }

    @TypeConverter
    fun fromUploadSyncState(value: ObservationUploadSyncState): String = value.name

    @TypeConverter
    fun toUploadSyncState(raw: String): ObservationUploadSyncState {
        return ObservationUploadSyncState.entries.firstOrNull { it.name == raw }
            ?: ObservationUploadSyncState.QUEUED
    }

    @TypeConverter
    fun fromFeedbackType(value: CommunityFeedbackType): String = value.name

    @TypeConverter
    fun toFeedbackType(raw: String): CommunityFeedbackType {
        return CommunityFeedbackType.entries.firstOrNull { it.name == raw }
            ?: CommunityFeedbackType.REPAIR_EVIDENCE
    }
}
