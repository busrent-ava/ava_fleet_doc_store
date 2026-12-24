package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.example.data.model.SyncLogEntry

@Entity(
    tableName = "fleet_records",
    indices = [Index(value = ["tab"]), Index(value = ["expiryDate"])]
)
data class FleetRecordEntity(
    @PrimaryKey val id: String,
    val tab: String,
    val type: String = "",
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
    fun toDomain(): FleetRecord = FleetRecord(
        id = id,
        tab = RecordTab.fromKey(tab),
        type = type,
        name = name,
        docNumber = docNumber,
        phone = phone,
        whatsapp = whatsapp,
        ownerId = ownerId,
        ownerName = ownerName,
        trn = trn,
        accountDetails = accountDetails,
        location = location,
        issueDate = issueDate,
        expiryDate = expiryDate,
        vatExpiryDate = vatExpiryDate,
        dutyStart = dutyStart,
        dutyStop = dutyStop,
        driveUrl = driveUrl,
        localFilePath = localFilePath,
        localFileName = localFileName,
        localFileMimeType = localFileMimeType,
        updatedAt = updatedAt,
        synced = synced
    )

    companion object {
        fun fromDomain(record: FleetRecord): FleetRecordEntity = FleetRecordEntity(
            id = record.id,
            tab = record.tab.key,
            type = record.type,
            name = record.name,
            docNumber = record.docNumber,
            phone = record.phone,
            whatsapp = record.whatsapp,
            ownerId = record.ownerId,
            ownerName = record.ownerName,
            trn = record.trn,
            accountDetails = record.accountDetails,
            location = record.location,
            issueDate = record.issueDate,
            expiryDate = record.expiryDate,
            vatExpiryDate = record.vatExpiryDate,
            dutyStart = record.dutyStart,
            dutyStop = record.dutyStop,
            driveUrl = record.driveUrl,
            localFilePath = record.localFilePath,
            localFileName = record.localFileName,
            localFileMimeType = record.localFileMimeType,
            updatedAt = record.updatedAt,
            synced = record.synced
        )
    }
}

@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey val queueKey: String, // e.g., "drivers/dri_12345"
    val action: String,               // "save" or "delete"
    val tab: String,
    val recordId: String,
    val payloadJson: String,
    val hasFile: Boolean,
    val queuedAt: Long
)

@Entity(tableName = "sync_logs")
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampLabel: String,
    val message: String,
    val isError: Boolean = false
) {
    fun toDomain(): SyncLogEntry = SyncLogEntry(
        id = id,
        timestampLabel = timestampLabel,
        message = message,
        isError = isError
    )
}
