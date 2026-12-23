package com.example.saferide.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Sampled GPS breadcrumb point associated by foreign key with [RideEntity] (added in DB v2).
 * Only sampled meaningful/periodic fixes are stored—never every raw unfiltered GPS callback.
 */
@Entity(
    tableName = "ride_route_points",
    foreignKeys = [
        ForeignKey(
            entity = RideEntity::class,
            parentColumns = ["rideId"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["rideId", "timestampMillis"])
    ]
)
data class RideRoutePointEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val rideId: String,
    val latitude: Double,
    val longitude: Double,
    val timestampMillis: Long,
    val accuracyMeters: Float,
    val speedMetersPerSecond: Float?
)
