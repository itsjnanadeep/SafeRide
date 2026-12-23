package com.example.saferide.data.local

import androidx.room.Embedded

/**
 * Lightweight dashboard projection pairing a persisted [RideEntity] with its observation count
 * without loading full event timelines upfront.
 */
data class RideWithEventCount(
    @Embedded val ride: RideEntity,
    val eventCount: Int
)
