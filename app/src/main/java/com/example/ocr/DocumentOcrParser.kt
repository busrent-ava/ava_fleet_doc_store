package com.example.ocr

import com.example.data.model.FleetRecord
import com.example.data.model.OcrParsedResult
import com.example.data.model.RecordTab
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DocumentOcrParser {

    private const val DATE_PATTERN = """(\d{1,2}[/.\-]\d{1,2}[/.\-]\d{4}|\d{4}[/.\-]\d{1,2}[/.\-]\d{1,2})"""

    fun parse(
        rawText: String,
        tab: RecordTab,
        suppliers: List<FleetRecord> = emptyList()
    ): OcrParsedResult {
        val dates = findDates(rawText)

        if (tab == RecordTab.VEHICLES) {
            val vehicle = parseVehicleLicense(rawText)
            val matchedOwnerId = matchSupplierOwnerId(vehicle.owner, suppliers)
            return OcrParsedResult(
                rawText = rawText,
                plate = vehicle.plate,
                tcNumber = vehicle.tc,
                owner = vehicle.owner,
                docNumber = vehicle.plate.ifBlank { vehicle.tc },
                issueDate = vehicle.issue.ifBlank { dates.first },
                expiryDate = vehicle.expiry.ifBlank { dates.second },
                matchedOwnerId = matchedOwnerId
            )
        }

        val emiratesId = Regex("""784[- ]?\d{4}[- ]?\d{7}[- ]?\d""").find(rawText)?.value.orEmpty()
        val trn = Regex("""\b100\d{12}\b""").find(rawText)?.value.orEmpty()
        val iban = Regex("""AE\d{2}(?: ?\d){19}""", RegexOption.IGNORE_CASE)
            .find(rawText)?.value.orEmpty()

        val nameCandidate = rawText
            .split(Regex("\n+"))
            .map { it.trim() }
            .filter { it.length in 5..59 }
            .firstOrNull { Regex("""^[A-Za-z][A-Za-z .'\-]{3,}$""").matches(it) }
            .orEmpty()

        return OcrParsedResult(
            rawText = rawText,
            docNumber = emiratesId,
            trn = trn,
            iban = iban,
            nameCandidate = nameCandidate,
            issueDate = dates.first,
            expiryDate = dates.second
        )
    }

    fun findDates(text: String): Pair<String, String> {
        fun near(keywordRegex: String): String {
            val match = Regex("""(?:$keywordRegex)[^\d]{0,40}$DATE_PATTERN""", RegexOption.IGNORE_CASE)
                .find(text)
            return toIsoDate(match?.groupValues?.getOrNull(1))
        }

        val allDates = Regex(DATE_PATTERN)
            .findAll(text)
            .map { toIsoDate(it.groupValues[1]) }
            .filter { it.isNotBlank() }
            .sorted()
            .toList()

        val last = allDates.lastOrNull().orEmpty()
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        val issue = near("""reg(?:istration)?\s*date|issu""")
        val expiry = near("""exp(?:iry)?\.?\s*date|expires|expiration|valid\s+(?:until|to)""")
            .ifBlank { if (last > todayIso) last else "" }

        return issue to expiry
    }

    private data class VehicleParsed(
        val plate: String,
        val owner: String,
        val expiry: String,
        val issue: String,
        val tc: String
    )

    private fun parseVehicleLicense(text: String): VehicleParsed {
        val clean = text.replace('|', ' ').replace(Regex("[ \\t]+"), " ")
        val lines = text.split(Regex("\n+"))
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }

        var plate = Regex("""Traffic\s*Plate\s*No\.?\s*[:.]?\s*([A-Z]{1,3}\s*[/\-]?\s*\d{4,6})""", RegexOption.IGNORE_CASE)
            .find(clean)?.groupValues?.getOrNull(1).orEmpty()

        if (plate.isBlank()) {
            val loose = Regex("""\b([A-Z]{1,3})\s*/\s*(\d{4,6})\b""").find(clean)
            if (loose != null) {
                plate = "${loose.groupValues[1]}/${loose.groupValues[2]}"
            }
        }

        if (plate.isBlank()) {
            val nearPlate = Regex("""Traffic\s*Plate\s*No\.?\s*[:.]?\s*(\d{4,6})""", RegexOption.IGNORE_CASE)
                .find(clean)
            if (nearPlate != null) {
                val digits = nearPlate.groupValues[1]
                val stopWords = Regex("^(NO|TC|UAE|RTA|EXP|INS|THE|BY|LLC)$", RegexOption.IGNORE_CASE)
                val codes = Regex("""\b([A-Z]{1,3})\b""").findAll(clean)
                    .map { it.groupValues[1] }
                    .filter { it.length <= 3 && !stopWords.matches(it) }
                    .toList()

                val idx = clean.indexOf("Traffic", ignoreCase = true).coerceAtLeast(0)
                val start = (idx - 5).coerceAtLeast(0)
                val end = (idx + 80).coerceAtMost(clean.length)
                val plateRegion = clean.substring(start, end)
                val localCode = Regex("""\b([A-Z]{1,3})\b""").find(plateRegion)?.groupValues?.getOrNull(1)

                plate = when {
                    !localCode.isNullOrBlank() && !Regex("^(NO|TC)$", RegexOption.IGNORE_CASE).matches(localCode) ->
                        "$localCode/$digits"
                    codes.isNotEmpty() -> {
                        val preferred = codes.firstOrNull { it.length == 2 } ?: codes.first()
                        if (!preferred.equals("NO", ignoreCase = true)) "$preferred/$digits" else ""
                    }
                    else -> ""
                }
            }
        }

        if (plate.isNotBlank()) {
            plate = plate.replace(Regex("\\s+"), "").replace('-', '/').uppercase(Locale.US)
        }

        var owner = Regex(
            """Owner\s*[:.]?\s*([A-Z0-9][A-Z0-9 .,&'\-]{5,90}?)(?=\s*(?:Nationality|Exp\.?\s*Date|Ins\.?\s*Exp|Policy|Mortgage|$))""",
            RegexOption.IGNORE_CASE
        ).find(clean)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        if (owner.isBlank()) {
            for (i in lines.indices) {
                if (lines[i].contains("Owner", ignoreCase = true)) {
                    var rest = lines[i].replace(Regex("""^.*?Owner\s*[:.]?\s*""", RegexOption.IGNORE_CASE), "").trim()
                    if (rest.length < 5 && i + 1 < lines.size) {
                        rest = lines[i + 1]
                    }
                    rest = rest
                        .replace(Regex("[\u0600-\u06FF]+"), "")
                        .replace(Regex("""\b(Nationality|Exp|Ins|Policy)\b.*""", RegexOption.IGNORE_CASE), "")
                        .trim()
                    if (rest.length >= 5) {
                        owner = rest
                        break
                    }
                }
            }
        }
        owner = owner
            .replace(Regex("\\s{2,}"), " ")
            .replace(Regex("""\bL\s*L\s*C\b""", RegexOption.IGNORE_CASE), "LLC")
            .trim()

        val expMatch = Regex("""Exp\.?\s*Date\s*[:.]?\s*$DATE_PATTERN""", RegexOption.IGNORE_CASE).find(clean)
        val regMatch = Regex("""Reg\.?\s*Date\s*[:.]?\s*$DATE_PATTERN""", RegexOption.IGNORE_CASE).find(clean)
        var expiry = toIsoDate(expMatch?.groupValues?.getOrNull(1))
        var issue = toIsoDate(regMatch?.groupValues?.getOrNull(1))

        if (expiry.isBlank()) {
            val fallback = findDates(text)
            expiry = fallback.second
            if (issue.isBlank()) issue = fallback.first
        }

        val tc = Regex("""T\.?\s*C\.?\s*No\.?\s*[:.]?\s*(\d{6,12})""", RegexOption.IGNORE_CASE)
            .find(clean)?.groupValues?.getOrNull(1).orEmpty()

        return VehicleParsed(plate = plate, owner = owner, expiry = expiry, issue = issue, tc = tc)
    }

    private fun matchSupplierOwnerId(ownerName: String, suppliers: List<FleetRecord>): String {
        if (ownerName.isBlank() || suppliers.isEmpty()) return ""
        val target = normalize(ownerName)
        if (target.length < 4) return ""
        return suppliers.firstOrNull { sup ->
            val n = normalize(sup.name)
            n.length >= 4 && (target.contains(n.take(10)) || n.contains(target.take(10)))
        }?.id.orEmpty()
    }

    private fun normalize(s: String): String =
        s.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")

    fun toIsoDate(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val parts = raw.trim().split(Regex("""[/.\-]"""))
        if (parts.size != 3) return ""
        val (y, m, d) = if (parts[0].length == 4) {
            Triple(parts[0], parts[1], parts[2])
        } else {
            Triple(parts[2], parts[1], parts[0])
        }
        val iso = "${y.padStart(4, '0')}-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            if (sdf.parse(iso) != null) iso else ""
        } catch (_: Exception) {
            ""
        }
    }
}
