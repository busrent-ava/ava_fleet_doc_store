package com.example.data.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class RecordTab(
    val key: String,
    val label: String,
    val singularLabel: String,
    val idPrefix: String
) {
    DRIVERS("drivers", "Drivers", "Driver", "dri"),
    VEHICLES("vehicles", "Vehicles", "Vehicle", "veh"),
    PERMITS("permits", "Permits", "Permit", "per"),
    SUPPLIERS("suppliers", "Suppliers", "Supplier", "sup");

    companion object {
        fun fromKey(key: String): RecordTab =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: DRIVERS
    }
}

enum class SupplierType(val value: String, val label: String) {
    PERSON("Person", "Person (Emirates ID & Bank)"),
    COMPANY("Company", "Company (Trade License & VAT)");

    companion object {
        fun fromValue(value: String): SupplierType =
            if (value.equals("Company", ignoreCase = true)) COMPANY else PERSON
    }
}

enum class ExpiryBucket(val label: String) {
    EXPIRED("Expired"),
    CRITICAL("≤30d"),
    WARNING("≤90d"),
    VALID("Valid")
}

enum class ExpiryFilter(val label: String) {
    ALL("All Status"),
    EXPIRED("Expired"),
    CRITICAL("≤30d"),
    WARNING("≤90d"),
    VALID("Valid")
}

data class ExpiryStatus(
    val bucket: ExpiryBucket,
    val label: String,
    val daysRemaining: Long
) {
    companion object {
        fun compute(dateStr: String): ExpiryStatus {
            if (dateStr.isBlank()) {
                return ExpiryStatus(ExpiryBucket.VALID, "No Expiry", 9999L)
            }
            val parsed = parseIsoDateStartOfDay(dateStr)
                ?: return ExpiryStatus(ExpiryBucket.VALID, "No Expiry", 9999L)

            val todayCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val diffMs = parsed.timeInMillis - todayCal.timeInMillis
            val diffDays = Math.ceil(diffMs.toDouble() / 86_400_000.0).toLong()

            return when {
                diffDays < 0 -> ExpiryStatus(
                    ExpiryBucket.EXPIRED,
                    "Expired (${kotlin.math.abs(diffDays)}d ago)",
                    diffDays
                )
                diffDays == 0L -> ExpiryStatus(
                    ExpiryBucket.CRITICAL,
                    "Due today",
                    0L
                )
                diffDays <= 30L -> ExpiryStatus(
                    ExpiryBucket.CRITICAL,
                    "Due in ${diffDays}d",
                    diffDays
                )
                diffDays <= 90L -> ExpiryStatus(
                    ExpiryBucket.WARNING,
                    "${diffDays}d left",
                    diffDays
                )
                else -> ExpiryStatus(
                    ExpiryBucket.VALID,
                    "Valid (${diffDays}d)",
                    diffDays
                )
            }
        }

        private fun parseIsoDateStartOfDay(dateStr: String): Calendar? {
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getDefault()
                }
                val date = sdf.parse(dateStr.trim().take(10)) ?: return null
                Calendar.getInstance().apply {
                    time = date
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class FleetRecord(
    val id: String,
    val tab: RecordTab,
    val type: String = "", // SupplierType value for suppliers
    val name: String,
    val docNumber: String = "",
    val phone: String = "",
    val whatsapp: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val trn: String = "",
    val accountDetails: String = "",
    val location: String = "",
    val issueDate: String = "",
    val expiryDate: String = "",
    val vatExpiryDate: String = "",
    val dutyStart: String = "",
    val dutyStop: String = "",
    val driveUrl: String = "",
    val localFilePath: String = "",
    val localFileName: String = "",
    val localFileMimeType: String = "",
    val updatedAt: String = "",
    val synced: Boolean = false
) {
    val isOnDuty: Boolean
        get() = dutyStart.isNotBlank() && dutyStop.isBlank()

    val expiryStatus: ExpiryStatus
        get() = ExpiryStatus.compute(expiryDate)

    val hasAttachedFile: Boolean
        get() = driveUrl.startsWith("https://") || localFilePath.isNotBlank()
}

data class CloudConfig(
    val url: String = "",
    val secret: String = "",
    val lastSyncLabel: String = "Never"
) {
    val isConfigured: Boolean
        get() = url.isNotBlank() && secret.isNotBlank()
}

data class SyncLogEntry(
    val id: Long = 0,
    val timestampLabel: String,
    val message: String,
    val isError: Boolean = false
)

data class AttachedDocument(
    val filePath: String,
    val fileName: String,
    val mimeType: String,
    val isPdf: Boolean
)

data class OcrParsedResult(
    val rawText: String = "",
    val plate: String = "",
    val tcNumber: String = "",
    val owner: String = "",
    val docNumber: String = "",
    val trn: String = "",
    val iban: String = "",
    val nameCandidate: String = "",
    val issueDate: String = "",
    val expiryDate: String = "",
    val matchedOwnerId: String = ""
)

data class SyncProgress(
    val isSyncing: Boolean = false,
    val pendingCount: Int = 0,
    val statusText: String? = null
)

sealed class AppDestination {
    data object Dashboard : AppDestination()
    data object Drivers : AppDestination()
    data object Vehicles : AppDestination()
    data object Permits : AppDestination()
    data object Suppliers : AppDestination()
    data object SyncLog : AppDestination()
    data object Assistant : AppDestination()
    data class Upload(
        val initialTab: RecordTab = RecordTab.DRIVERS,
        val editingRecordId: String? = null
    ) : AppDestination()
}
