package com.example.saferide.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.saferide.data.model.RoadConditionConfidence
import com.example.saferide.data.model.RoadConditionEventType
import com.example.saferide.data.model.RoadConditionSeverity
import com.example.saferide.data.model.RoadConditionSource
import com.example.saferide.data.model.RoadConditionVerificationStatus

/**
 * Persisted unverified road-condition observation linked by foreign key to [RideEntity].
 * Stores only classified discrete events, never raw accelerometer streams.
 */
@Entity(
    tableName = "road_condition_events",
    foreignKeys = [
        ForeignKey(
            entity = RideEntity::class,
            parentColumns = ["rideId"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["rideId", "timestampMillis"]),
        Index(value = ["timestampMillis"])
    ]
)
data class RoadConditionEventEntity(
    @PrimaryKey
    val eventId: String,
    val rideId: String,
    val timestampMillis: Long,
    val eventType: RoadConditionEventType,
    val severity: RoadConditionSeverity,
    val confidenceLevel: RoadConditionConfidence,
    val confidenceScore: Float,
    val peakLinearAccelerationMps2: Float,
    val latitude: Double?,
    val longitude: Double?,
    val gpsAccuracyMeters: Float?,
    val speedMetersPerSecond: Float?,
    val source: RoadConditionSource,
    val verificationStatus: RoadConditionVerificationStatus,
    val clusteredSampleCount: Int
)
