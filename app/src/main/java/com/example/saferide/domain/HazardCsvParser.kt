package com.example.saferide.domain

import com.example.saferide.data.model.HazardDatasetLoadResult
import com.example.saferide.data.model.HazardParseFailure
import com.example.saferide.data.model.HazardSeverity
import com.example.saferide.data.model.HazardStatus
import com.example.saferide.data.model.RoadHazard
import java.io.BufferedReader
import java.io.Reader

/**
 * Parses `saferide_hazards_clean.csv` cleanly with RFC-4180 quote handling,
 * preserving all valid records without deduplicating identical coordinates.
 */
class HazardCsvParser {

    fun parse(reader: Reader): HazardDatasetLoadResult {
        val buffered = reader as? BufferedReader ?: BufferedReader(reader)
        val csvRecords = readCsvRecords(buffered)

        if (csvRecords.isEmpty()) {
            return HazardDatasetLoadResult(
                allHazards = emptyList(),
                activeHazards = emptyList(),
                totalRecordsCount = 0,
                activeRecordsCount = 0,
                excludedFixedCount = 0,
                unknownSeverityActiveCount = 0,
                failures = listOf(HazardParseFailure(lineNumber = 1, reason = "CSV file is empty"))
            )
        }

        val headerRow = csvRecords.first().fields
        val columnIndex = buildColumnIndex(headerRow)
        val missingRequiredColumns = REQUIRED_COLUMNS.filter { it !in columnIndex }
        if (missingRequiredColumns.isNotEmpty()) {
            return HazardDatasetLoadResult(
                allHazards = emptyList(),
                activeHazards = emptyList(),
                totalRecordsCount = 0,
                activeRecordsCount = 0,
                excludedFixedCount = 0,
                unknownSeverityActiveCount = 0,
                failures = listOf(
                    HazardParseFailure(
                        lineNumber = 1,
                        reason = "Missing required columns: ${missingRequiredColumns.joinToString()}"
                    )
                )
            )
        }

        val allHazards = ArrayList<RoadHazard>((csvRecords.size - 1).coerceAtLeast(0))
        val activeHazards = ArrayList<RoadHazard>((csvRecords.size - 1).coerceAtLeast(0))
        val failures = mutableListOf<HazardParseFailure>()
        var excludedFixedCount = 0
        var unknownSeverityActiveCount = 0

        for (i in 1 until csvRecords.size) {
            val record = csvRecords[i]
            val fields = record.fields
            if (fields.size != headerRow.size) {
                failures.add(
                    HazardParseFailure(
                        lineNumber = record.startLine,
                        reason = "Expected ${headerRow.size} columns but found ${fields.size}"
                    )
                )
                continue
            }

            val id = fields[columnIndex.getValue(COL_ID)].trim()
            if (id.isEmpty()) {
                failures.add(HazardParseFailure(record.startLine, "Missing hazard id"))
                continue
            }

            val latRaw = fields[columnIndex.getValue(COL_LATITUDE)].trim()
            val lonRaw = fields[columnIndex.getValue(COL_LONGITUDE)].trim()
            val latitude = latRaw.toDoubleOrNull()
            val longitude = lonRaw.toDoubleOrNull()
            if (latitude == null || !latitude.isFinite() || latitude !in -90.0..90.0 ||
                longitude == null || !longitude.isFinite() || longitude !in -180.0..180.0
            ) {
                failures.add(
                    HazardParseFailure(
                        record.startLine,
                        "Invalid coordinates ($latRaw, $lonRaw)"
                    )
                )
                continue
            }

            val statusRaw = fields[columnIndex.getValue(COL_STATUS)]
            val status = HazardStatus.fromCsvValue(statusRaw)
            if (status == null) {
                failures.add(
                    HazardParseFailure(
                        record.startLine,
                        "Unrecognized status '${statusRaw.trim()}'"
                    )
                )
                continue
            }

            val city = optionalField(fields, columnIndex[COL_CITY]) ?: UNKNOWN_CITY
            val verifiedRepair = optionalField(fields, columnIndex[COL_VERIFIED_REPAIR])
                ?.let { parseVerifiedRepair(it) }
                ?: false
            val severity = HazardSeverity.fromCsvValue(
                optionalField(fields, columnIndex[COL_SEVERITY]).orEmpty()
            )

            val hazard = RoadHazard(
                id = id,
                city = city,
                latitude = latitude,
                longitude = longitude,
                status = status,
                verifiedRepair = verifiedRepair,
                severity = severity,
                reportedOn = optionalField(fields, columnIndex[COL_REPORTED_ON]),
                repairedOn = optionalField(fields, columnIndex[COL_REPAIRED_ON]),
                repairAuthority = optionalField(fields, columnIndex[COL_REPAIR_AUTHORITY]),
                area = optionalField(fields, columnIndex[COL_AREA]),
                source = optionalField(fields, columnIndex[COL_SOURCE]),
                beforePhotoUrl = optionalField(fields, columnIndex[COL_BEFORE_PHOTO_URL]),
                afterPhotoUrl = optionalField(fields, columnIndex[COL_AFTER_PHOTO_URL]),
                repairPage = optionalField(fields, columnIndex[COL_REPAIR_PAGE])
            )

            allHazards.add(hazard)
            if (hazard.isActiveForDetection) {
                activeHazards.add(hazard)
                if (hazard.severity == HazardSeverity.UNKNOWN) {
                    unknownSeverityActiveCount++
                }
            } else {
                excludedFixedCount++
            }
        }

        return HazardDatasetLoadResult(
            allHazards = allHazards,
            activeHazards = activeHazards,
            totalRecordsCount = allHazards.size,
            activeRecordsCount = activeHazards.size,
            excludedFixedCount = excludedFixedCount,
            unknownSeverityActiveCount = unknownSeverityActiveCount,
            failures = failures
        )
    }

    private fun buildColumnIndex(headerRow: List<String>): Map<String, Int> {
        val index = HashMap<String, Int>(headerRow.size)
        headerRow.forEachIndexed { idx, rawName ->
            val normalized = rawName.removePrefix("\uFEFF").trim().lowercase()
            if (normalized.isNotEmpty() && normalized !in index) {
                index[normalized] = idx
            }
        }
        return index
    }

    private fun optionalField(fields: List<String>, index: Int?): String? {
        if (index == null || index !in fields.indices) return null
        return fields[index].trim().ifEmpty { null }
    }

    private fun parseVerifiedRepair(raw: String): Boolean {
        return when (raw.lowercase()) {
            "yes", "true", "1" -> true
            else -> false
        }
    }

    private data class RawCsvRecord(
        val startLine: Int,
        val fields: List<String>
    )

    private fun readCsvRecords(reader: BufferedReader): List<RawCsvRecord> {
        val records = mutableListOf<RawCsvRecord>()
        val currentField = StringBuilder()
        var currentRow = mutableListOf<String>()
        var inQuotes = false
        var lineNumber = 1
        var rowStartLine = 1
        var hasContentInRow = false

        fun flushRow() {
            currentRow.add(currentField.toString())
            currentField.setLength(0)
            // Ignore completely empty physical lines (such as trailing newlines).
            if (hasContentInRow || currentRow.size > 1 || currentRow.firstOrNull()?.isNotEmpty() == true) {
                records.add(RawCsvRecord(startLine = rowStartLine, fields = currentRow))
            }
            currentRow = mutableListOf()
            hasContentInRow = false
        }

        while (true) {
            val chInt = reader.read()
            if (chInt == -1) {
                if (hasContentInRow || currentField.isNotEmpty() || currentRow.isNotEmpty()) {
                    flushRow()
                }
                break
            }

            val ch = chInt.toChar()
            if (currentRow.isEmpty() && currentField.isEmpty() && !inQuotes && !hasContentInRow) {
                rowStartLine = lineNumber
            }

            when {
                inQuotes -> {
                    if (ch == '"') {
                        reader.mark(1)
                        val next = reader.read()
                        if (next == '"'.code) {
                            currentField.append('"')
                        } else {
                            inQuotes = false
                            if (next != -1) {
                                reader.reset()
                            }
                        }
                    } else {
                        if (ch == '\n') {
                            lineNumber++
                        }
                        currentField.append(ch)
                    }
                }

                ch == '"' -> {
                    inQuotes = true
                    hasContentInRow = true
                }

                ch == ',' -> {
                    currentRow.add(currentField.toString())
                    currentField.setLength(0)
                    hasContentInRow = true
                }

                ch == '\r' -> {
                    reader.mark(1)
                    val next = reader.read()
                    if (next != '\n'.code && next != -1) {
                        reader.reset()
                    }
                    flushRow()
                    lineNumber++
                }

                ch == '\n' -> {
                    flushRow()
                    lineNumber++
                }

                else -> {
                    currentField.append(ch)
                    hasContentInRow = true
                }
            }
        }

        return records
    }

    companion object {
        const val COL_ID = "id"
        const val COL_CITY = "city"
        const val COL_LATITUDE = "latitude"
        const val COL_LONGITUDE = "longitude"
        const val COL_STATUS = "status"
        const val COL_VERIFIED_REPAIR = "verified_repair"
        const val COL_SEVERITY = "severity"
        const val COL_REPORTED_ON = "reported_on"
        const val COL_REPAIRED_ON = "repaired_on"
        const val COL_REPAIR_AUTHORITY = "repair_authority"
        const val COL_AREA = "area"
        const val COL_SOURCE = "source"
        const val COL_BEFORE_PHOTO_URL = "before_photo_url"
        const val COL_AFTER_PHOTO_URL = "after_photo_url"
        const val COL_REPAIR_PAGE = "repair_page"

        private const val UNKNOWN_CITY = "Unknown"
        private val REQUIRED_COLUMNS = listOf(COL_ID, COL_LATITUDE, COL_LONGITUDE, COL_STATUS)
    }
}
