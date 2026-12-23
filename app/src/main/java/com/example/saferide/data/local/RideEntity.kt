package com.example.saferide.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.saferide.data.model.RideStatus

/**
 * Persisted ride session entity stored locally in SQLite via Room.
 */
@Entity(
    tableName = "rides",
    indices = [
        Index(value = ["userId", "startTimeMillis"]),
        Index(value = ["status"]),
        Index(value = ["startTimeMillis"])
    ]
)
data class RideEntity(
    @PrimaryKey
    val rideId: String,
    val userId: String?,
    val startTimeMillis: Long,
    val endTimeMillis: Long?,
    val durationMillis: Long,
    val distanceMeters: Double,
    val averageSpeedMetersPerSecond: Double?,
    val maxSpeedMetersPerSecond: Double?,
    val startLatitude: Double?,
    val startLongitude: Double?,
    val endLatitude: Double?,
    val endLongitude: Double?,
    val status: RideStatus,
    val createdAtMillis: Long
)
