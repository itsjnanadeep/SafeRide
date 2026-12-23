package com.example.saferide

import com.example.saferide.data.model.HazardDatasetState
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.repository.LocalHazardRepository
import com.example.saferide.domain.GeoBoundingBox
import com.example.saferide.domain.HazardCsvParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.StringReader
import java.util.concurrent.atomic.AtomicInteger

class HazardDatasetTest {

    @Test
    fun `parses actual asset csv loading all 3976 records without coordinate deduplication`() = runBlocking {
        val csvFile = locateAssetCsvFile()
        val openCount = AtomicInteger(0)
        val repository = LocalHazardRepository(
            readerProvider = {
                openCount.incrementAndGet()
                csvFile.bufferedReader(Charsets.UTF_8)
            },
            ioDispatcher = Dispatchers.Unconfined
        )

        val result = repository.loadDatasetOnce()

        assertEquals(3_976, result.totalRecordsCount)
        assertEquals(3_976, result.allHazards.size)
        assertEquals(3_498, result.activeRecordsCount)
        assertEquals(478, result.excludedFixedCount)
        assertEquals(182, result.unknownSeverityActiveCount)
        assertTrue(
            "Expected zero parse failures in asset CSV but found: ${result.failures}",
            result.failures.isEmpty()
        )
        assertTrue(repository.datasetState.value is HazardDatasetState.Loaded)
        assertEquals(1, openCount.get())

        // Verify RFC-4180 quoted area field with commas was parsed intact.
        val quotedSample = result.allHazards.firstOrNull { it.id == "PWD_North-East_02107" }
        assertEquals(
            "A-539, Madipur Jj Colony, Block A, Paschim Vihar Extension,",
            quotedSample?.area
        )

        // Verify nearby search around a known active Bengaluru record excludes fixed records.
        val nearby = repository.findNearbyActiveHazards(
            latitude = 12.905019,
            longitude = 77.642758,
            radiusMeters = 500.0
        )
        assertTrue(nearby.any { it.hazard.id == "AuFYfUSu6kvLs34EYTwC" })
        assertTrue(nearby.all { it.hazard.isActiveForDetection && it.distanceMeters <= 500f })
    }

    @Test
    fun `handles missing optional fields and quoted strings safely`() {
        val validCsv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            H1,,12.9716,77.5946,open,,,, , ,"12, MG ""Main"" Road",,,,
        """.trimIndent()

        val validResult = HazardCsvParser().parse(StringReader(validCsv))
        assertEquals(0, validResult.failures.size)
        assertEquals(1, validResult.totalRecordsCount)

        val hazard = validResult.allHazards.single()
        assertEquals("Unknown", hazard.city)
        assertEquals(HazardStatus.OPEN, hazard.status)
        assertFalse(hazard.verifiedRepair)
        assertEquals(HazardSeverity.UNKNOWN, hazard.severity)
        assertEquals("""12, MG "Main" Road""", hazard.area)
        assertNull(hazard.reportedOn)
        assertNull(hazard.repairedOn)
        assertNull(hazard.repairAuthority)
        assertNull(hazard.source)
        assertNull(hazard.beforePhotoUrl)
        assertNull(hazard.afterPhotoUrl)
        assertNull(hazard.repairPage)
    }

    @Test
    fun `records invalid rows as failures while keeping valid records`() {
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            ,Bengaluru,12.9716,77.5946,open,no,medium,2026-01-01,,,,,,,
            BAD_COORD,Bengaluru,95.0,77.5946,open,no,medium,2026-01-01,,,,,,,
            BAD_LON,Bengaluru,12.9716,not_a_number,open,no,medium,2026-01-01,,,,,,,
            BAD_STATUS,Bengaluru,12.9716,77.5946,archived,no,medium,2026-01-01,,,,,,,
            SHORT_ROW,Bengaluru,12.9716
            VALID_1,Bengaluru,12.9716,77.5946,open,no,high,2026-01-01,,,,,,,
            VALID_2,Bengaluru,12.9716,77.5946,open,no,unassessed,2026-01-02,,,,,,,
        """.trimIndent()

        val result = HazardCsvParser().parse(StringReader(csv))

        assertEquals(5, result.failures.size)
        assertEquals(2, result.totalRecordsCount)
        assertEquals(2, result.activeRecordsCount)
        assertEquals(listOf("VALID_1", "VALID_2"), result.allHazards.map { it.id })
        // Duplicate coordinates at (12.9716, 77.5946) must not be deduplicated.
        assertEquals(1, result.unknownSeverityActiveCount)
    }

    @Test
    fun `excludes fixed hazards regardless of verified_repair and preserves unassessed open severity`() {
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            OPEN_UNASSESSED,Bengaluru,12.97160,77.59460,open,no,unassessed,2026-01-01,,,,,,,
            FIXED_VERIFIED,Bengaluru,12.97165,77.59465,fixed,yes,high,2026-01-01,2026-01-05,,,,,,
            FIXED_UNVERIFIED,Bengaluru,12.97170,77.59470,fixed,no,medium,2026-01-01,2026-01-06,,,,,,
        """.trimIndent()

        val result = HazardCsvParser().parse(StringReader(csv))

        assertEquals(3, result.totalRecordsCount)
        assertEquals(1, result.activeRecordsCount)
        assertEquals(2, result.excludedFixedCount)
        assertEquals(1, result.unknownSeverityActiveCount)

        val active = result.activeHazards.single()
        assertEquals("OPEN_UNASSESSED", active.id)
        assertEquals(HazardSeverity.UNKNOWN, active.severity)
        assertTrue(active.isActiveForDetection)
    }

    @Test
    fun `repository loads and parses csv only once across repeated calls and gps updates`() = runBlocking {
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            H_CLOSE,Bengaluru,12.97170,77.59460,open,no,high,2026-01-01,,,MG Road,,,,
            H_FIXED,Bengaluru,12.97162,77.59460,fixed,no,high,2026-01-01,,,Nearby Fixed,,,,
            H_FAR,Bengaluru,12.98500,77.61000,open,no,low,2026-01-01,,,Indiranagar,,,,
        """.trimIndent()

        val openCount = AtomicInteger(0)
        val repository = LocalHazardRepository(
            readerProvider = {
                openCount.incrementAndGet()
                StringReader(csv)
            },
            ioDispatcher = Dispatchers.Unconfined
        )

        val concurrentLoads = (1..5).map {
            async { repository.loadDatasetOnce() }
        }.awaitAll()

        assertEquals(1, openCount.get())
        assertTrue(concurrentLoads.all { it.totalRecordsCount == 3 })

        // Simulate repeated GPS updates querying nearby active hazards.
        val firstFixMatches = repository.findNearbyActiveHazards(12.97160, 77.59460, radiusMeters = 300.0)
        val secondFixMatches = repository.findNearbyActiveHazards(12.98490, 77.61000, radiusMeters = 300.0)

        assertEquals(1, openCount.get())
        assertEquals(listOf("H_CLOSE"), firstFixMatches.map { it.hazard.id })
        assertEquals(listOf("H_FAR"), secondFixMatches.map { it.hazard.id })
    }

    @Test
    fun `nearby search orders by distance enforces radius and handles antimeridian wraparound`() = runBlocking {
        val csv = """
            id,city,latitude,longitude,status,verified_repair,severity,reported_on,repaired_on,repair_authority,area,source,before_photo_url,after_photo_url,repair_page
            NEARER,Pacific,0.0,179.9990,open,no,medium,2026-01-01,,,,,,,
            WRAP_AROUND,Pacific,0.0,-179.9980,open,no,high,2026-01-01,,,,,,,
            OUTSIDE_RADIUS,Pacific,0.0,179.9000,open,no,low,2026-01-01,,,,,,,
        """.trimIndent()

        val box = GeoBoundingBox.fromCenterAndRadius(
            centerLatitude = 0.0,
            centerLongitude = 179.9995,
            radiusMeters = 500.0
        )
        assertTrue(box.wrapsAntimeridian)
        assertTrue(box.contains(0.0, -179.9980))

        val repository = LocalHazardRepository(
            readerProvider = { StringReader(csv) },
            ioDispatcher = Dispatchers.Unconfined
        )
        repository.loadDatasetOnce()

        val matches = repository.findNearbyActiveHazards(
            latitude = 0.0,
            longitude = 179.9995,
            radiusMeters = 500.0
        )

        assertEquals(listOf("NEARER", "WRAP_AROUND"), matches.map { it.hazard.id })
        assertTrue(matches[0].distanceMeters < matches[1].distanceMeters)
    }

    private fun locateAssetCsvFile(): File {
        val candidates = listOf(
            File("src/main/assets/saferide_hazards_clean.csv"),
            File("app/src/main/assets/saferide_hazards_clean.csv")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate saferide_hazards_clean.csv from ${File(".").absolutePath}")
    }
}
