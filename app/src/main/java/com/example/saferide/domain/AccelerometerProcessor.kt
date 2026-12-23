package com.example.saferide.domain

import com.example.saferide.data.model.ProcessedAccelerometerSample
import com.example.saferide.data.model.RawAccelerometerSample
import com.example.saferide.data.model.RoadConditionConfig
import kotlin.math.sqrt

/**
 * Isolates dynamic linear acceleration from Earth gravity using a 3-axis low-pass
 * gravity filter and computes orientation-independent acceleration magnitude.
 * Pure Kotlin so signal behavior can be unit-tested deterministically.
 */
class AccelerometerProcessor(
    private val config: RoadConditionConfig = RoadConditionConfig()
) {
    private var hasGravityEstimate = false
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravityZ = 0f

    fun reset() {
        hasGravityEstimate = false
        gravityX = 0f
        gravityY = 0f
        gravityZ = 0f
    }

    fun process(sample: RawAccelerometerSample): ProcessedAccelerometerSample? {
        if (!sample.xMps2.isFinite() ||
            !sample.yMps2.isFinite() ||
            !sample.zMps2.isFinite() ||
            sample.timestampMillis < 0L
        ) {
            return null
        }

        val alpha = config.gravityLowPassAlpha.coerceIn(0f, 0.999f)
        if (!hasGravityEstimate) {
            // Seed gravity from the first reading so startup does not produce a false 9.8 m/s^2 spike.
            gravityX = sample.xMps2
            gravityY = sample.yMps2
            gravityZ = sample.zMps2
            hasGravityEstimate = true
        } else {
            gravityX = alpha * gravityX + (1f - alpha) * sample.xMps2
            gravityY = alpha * gravityY + (1f - alpha) * sample.yMps2
            gravityZ = alpha * gravityZ + (1f - alpha) * sample.zMps2
        }

        val linearX = sample.xMps2 - gravityX
        val linearY = sample.yMps2 - gravityY
        val linearZ = sample.zMps2 - gravityZ

        val rawMagnitude = sqrt(
            linearX * linearX +
                linearY * linearY +
                linearZ * linearZ
        )
        val filteredMagnitude = if (rawMagnitude < config.noiseFloorMps2) 0f else rawMagnitude

        return ProcessedAccelerometerSample(
            linearXMps2 = linearX,
            linearYMps2 = linearY,
            linearZMps2 = linearZ,
            linearMagnitudeMps2 = filteredMagnitude,
            timestampMillis = sample.timestampMillis
        )
    }
}
