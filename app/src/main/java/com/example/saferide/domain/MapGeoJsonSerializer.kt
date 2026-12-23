package com.example.saferide.domain

import com.example.saferide.data.model.AcceptedLocationFix
import com.example.saferide.data.model.HazardDirectionRelation
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.MapCommunityMarker
import com.example.saferide.data.model.MapHazardMarker
import com.example.saferide.data.model.RideRoutePoint
import com.example.saferide.data.model.RoadConditionEvent
import com.example.saferide.data.model.TravelDirectionState
import kotlin.math.cos
import kotlin.math.sin

/**
 * Serializes SafeRide markers, rider telemetry, and recorded ride routes into GeoJSON strings
 * for MapLibre [org.maplibre.android.style.sources.GeoJsonSource] layers.
 *
 * Uses pure Kotlin serialization rather than `org.json` so formatting works identically in
 * Android runtime and JVM unit tests without framework stubs.
 */
object MapGeoJsonSerializer {

    fun hazardsToGeoJson(markers: List<MapHazardMarker>): String {
        val features = markers.map { marker ->
            val h = marker.hazard
            val severityKey = when {
                !h.isActiveForDetection -> "FIXED"
                h.severity == HazardSeverity.HIGH -> "HIGH"
                h.severity == HazardSeverity.MEDIUM -> "MEDIUM"
                h.severity == HazardSeverity.LOW -> "LOW"
                else -> "UNKNOWN"
            }
            val props = buildPropertiesJson(
                "hazardId" to jsonString(h.id),
                "isFixed" to (!h.isActiveForDetection).toString(),
                "severity" to jsonString(h.severity.name),
                "directionRelation" to jsonString(marker.directionRelation.name),
                "isAhead" to marker.isActiveWarningAhead.toString(),
                "isBehind" to (marker.directionRelation == HazardDirectionRelation.BEHIND).toString(),
                "severityKey" to jsonString(severityKey)
            )
            pointFeatureJson(h.longitude, h.latitude, props)
        }
        return featureCollectionJson(features)
    }

    fun communityHazardsToGeoJson(markers: List<MapCommunityMarker>): String {
        val features = markers.map { marker ->
            val h = marker.hazard
            val props = buildPropertiesJson(
                "communityHazardId" to jsonString(h.communityHazardId),
                "lifecycleStatus" to jsonString(h.lifecycleStatus.name),
                "severity" to jsonString(h.severity.name),
                "isAhead" to marker.isActiveWarningAhead.toString(),
                "isConfirmed" to h.lifecycleStatus.isEligibleForActiveWarning.toString(),
                "isHistorical" to h.lifecycleStatus.isHistoricalOrInactive.toString()
            )
            pointFeatureJson(h.longitude, h.latitude, props)
        }
        return featureCollectionJson(features)
    }

    fun observationsToGeoJson(events: List<RoadConditionEvent>): String {
        val features = buildList {
            for (event in events) {
                val lat = event.latitude ?: continue
                val lon = event.longitude ?: continue
                if (!lat.isFinite() || !lon.isFinite()) continue
                val props = buildPropertiesJson(
                    "eventId" to jsonString(event.id),
                    "eventType" to jsonString(event.eventType.name),
                    "severity" to jsonString(event.severity.name),
                    "verificationStatus" to jsonString(event.verificationStatus.name)
                )
                add(pointFeatureJson(lon, lat, props))
            }
        }
        return featureCollectionJson(features)
    }

    fun riderLocationToGeoJson(fix: AcceptedLocationFix?): String {
        val features = if (fix != null) {
            val props = buildPropertiesJson("isMoving" to fix.isMoving.toString())
            listOf(pointFeatureJson(fix.longitude, fix.latitude, props))
        } else {
            emptyList()
        }
        return featureCollectionJson(features)
    }

    fun riderHeadingToGeoJson(
        fix: AcceptedLocationFix?,
        directionState: TravelDirectionState
    ): String {
        val bearingDeg = directionState.bearingDegrees
        val features = if (fix != null && directionState.isReliable && bearingDeg != null) {
            val rad = Math.toRadians(bearingDeg)
            val stepMeters = 35.0
            val dLat = Math.toDegrees(stepMeters / 6_371_000.0) * cos(rad)
            val cosLat = cos(Math.toRadians(fix.latitude)).coerceAtLeast(1e-4)
            val dLon = Math.toDegrees(stepMeters / (6_371_000.0 * cosLat)) * sin(rad)

            val coordsJson = "[${coordPair(fix.longitude, fix.latitude)},${coordPair(fix.longitude + dLon, fix.latitude + dLat)}]"
            listOf(
                """{"type":"Feature","geometry":{"type":"LineString","coordinates":$coordsJson},"properties":{}}"""
            )
        } else {
            emptyList()
        }
        return featureCollectionJson(features)
    }

    fun routeToGeoJson(routePoints: List<RideRoutePoint>): String {
        val features = buildList {
            if (routePoints.size >= 2) {
                val coordsJson = routePoints.joinToString(
                    separator = ",",
                    prefix = "[",
                    postfix = "]"
                ) { pt -> coordPair(pt.longitude, pt.latitude) }
                val props = buildPropertiesJson("kind" to jsonString("route_line"))
                add("""{"type":"Feature","geometry":{"type":"LineString","coordinates":$coordsJson},"properties":$props}""")
            }
            if (routePoints.isNotEmpty()) {
                val first = routePoints.first()
                add(
                    pointFeatureJson(
                        first.longitude,
                        first.latitude,
                        buildPropertiesJson("endpoint" to jsonString("START"))
                    )
                )
                if (routePoints.size > 1) {
                    val last = routePoints.last()
                    add(
                        pointFeatureJson(
                            last.longitude,
                            last.latitude,
                            buildPropertiesJson("endpoint" to jsonString("END"))
                        )
                    )
                }
            }
        }
        return featureCollectionJson(features)
    }

    private fun pointFeatureJson(
        longitude: Double,
        latitude: Double,
        propertiesJson: String
    ): String {
        val coord = coordPair(longitude, latitude)
        return """{"type":"Feature","geometry":{"type":"Point","coordinates":$coord},"properties":$propertiesJson}"""
    }

    private fun coordPair(longitude: Double, latitude: Double): String {
        val safeLon = if (longitude.isFinite()) longitude else 0.0
        val safeLat = if (latitude.isFinite()) latitude else 0.0
        return "[$safeLon,$safeLat]"
    }

    private fun featureCollectionJson(features: List<String>): String {
        return """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""
    }

    private fun buildPropertiesJson(vararg entries: Pair<String, String>): String {
        return entries.joinToString(
            separator = ",",
            prefix = "{",
            postfix = "}"
        ) { (key, rawJsonValue) -> "${jsonString(key)}:$rawJsonValue" }
    }

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
