package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.local.AvaFleetDatabase
import com.example.data.local.CloudPreferences
import com.example.data.local.FleetDao
import com.example.data.local.FleetRecordEntity
import com.example.data.local.LocalDocumentStore
import com.example.data.local.SyncLogEntity
import com.example.data.local.SyncQueueEntity
import com.example.data.model.AttachedDocument
import com.example.data.model.CloudConfig
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.example.data.model.SyncLogEntry
import com.example.data.remote.AppsScriptSyncClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class FleetRepository(
    private val context: Context,
    private val dao: FleetDao = AvaFleetDatabase.getInstance(context).fleetDao(),
    val documentStore: LocalDocumentStore = LocalDocumentStore(context),
    val cloudPrefs: CloudPreferences = CloudPreferences(context),
    private val syncClient: AppsScriptSyncClient = AppsScriptSyncClient()
) {
    private val syncMutex = Mutex()

    val cloudConfig: StateFlow<CloudConfig> = cloudPrefs.config

    val allRecords: Flow<List<FleetRecord>> = dao.observeAllRecords()
        .map { entities -> entities.map { it.toDomain() } }

    val pendingQueueCount: Flow<Int> = dao.observeQueueCount()

    val syncLogs: Flow<List<SyncLogEntry>> = dao.observeLogs()
        .map { entities -> entities.map { it.toDomain() } }

    suspend fun saveRecord(
        record: FleetRecord,
        attachedDoc: AttachedDocument? = null
    ): FleetRecord = withContext(Dispatchers.IO) {
        val existing = dao.getRecordById(record.id)?.toDomain()
        val persistedDoc = if (attachedDoc != null) {
            documentStore.persistForRecord(attachedDoc, record.id)
        } else null

        val finalRecord = record.copy(
            dutyStart = record.dutyStart.ifBlank { existing?.dutyStart.orEmpty() },
            dutyStop = record.dutyStop.ifBlank { existing?.dutyStop.orEmpty() },
            driveUrl = existing?.driveUrl ?: record.driveUrl,
            localFilePath = persistedDoc?.filePath ?: existing?.localFilePath.orEmpty(),
            localFileName = persistedDoc?.fileName ?: existing?.localFileName.orEmpty(),
            localFileMimeType = persistedDoc?.mimeType ?: existing?.localFileMimeType.orEmpty(),
            updatedAt = nowIsoUtc(),
            synced = false
        )

        dao.upsertRecord(FleetRecordEntity.fromDomain(finalRecord))

        val queueKey = "${finalRecord.tab.key}/${finalRecord.id}"
        val existingHasFile = dao.getQueueSnapshot().any { it.queueKey == queueKey && it.hasFile }
        val hasFile = (persistedDoc != null) || (existingHasFile && finalRecord.localFilePath.isNotBlank())

        dao.enqueue(
            SyncQueueEntity(
                queueKey = queueKey,
                action = "save",
                tab = finalRecord.tab.key,
                recordId = finalRecord.id,
                payloadJson = AppsScriptSyncClient.recordToJson(finalRecord).toString(),
                hasFile = hasFile,
                queuedAt = System.currentTimeMillis()
            )
        )
        addLog("Queued save: $queueKey")
        finalRecord
    }

    suspend fun toggleDuty(recordId: String): FleetRecord? = withContext(Dispatchers.IO) {
        val existing = dao.getRecordById(recordId)?.toDomain() ?: return@withContext null
        val nowLocal = nowLocalDutyStamp()
        val updated = if (!existing.isOnDuty) {
            existing.copy(dutyStart = nowLocal, dutyStop = "", updatedAt = nowIsoUtc(), synced = false)
        } else {
            existing.copy(dutyStop = nowLocal, updatedAt = nowIsoUtc(), synced = false)
        }
        dao.upsertRecord(FleetRecordEntity.fromDomain(updated))
        val queueKey = "${updated.tab.key}/${updated.id}"
        val existingHasFile = dao.getQueueSnapshot().any { it.queueKey == queueKey && it.hasFile }
        dao.enqueue(
            SyncQueueEntity(
                queueKey = queueKey,
                action = "save",
                tab = updated.tab.key,
                recordId = updated.id,
                payloadJson = AppsScriptSyncClient.recordToJson(updated).toString(),
                hasFile = existingHasFile,
                queuedAt = System.currentTimeMillis()
            )
        )
        updated
    }

    suspend fun deleteRecord(recordId: String): FleetRecord? = withContext(Dispatchers.IO) {
        val existing = dao.getRecordById(recordId)?.toDomain() ?: return@withContext null
        dao.deleteRecordById(recordId)
        documentStore.deleteFile(existing.localFilePath)

        val queueKey = "${existing.tab.key}/${existing.id}"
        dao.enqueue(
            SyncQueueEntity(
                queueKey = queueKey,
                action = "delete",
                tab = existing.tab.key,
                recordId = existing.id,
                payloadJson = AppsScriptSyncClient.recordToJson(existing).toString(),
                hasFile = false,
                queuedAt = System.currentTimeMillis()
            )
        )
        addLog("Queued delete: $queueKey")
        existing
    }

    suspend fun testConnection(url: String): Result<String> = syncClient.healthCheck(url)

    suspend fun saveCloudSettings(url: String, secret: String) {
        cloudPrefs.saveConfig(url, secret)
        addLog("Cloud settings updated")
    }

    suspend fun processSyncQueue(onStatus: (String?) -> Unit = {}): Boolean {
        if (!isOnline() || !cloudPrefs.getSnapshot().isConfigured) return false
        return syncMutex.withLock {
            var allSucceeded = true
            try {
                val cfg = cloudPrefs.getSnapshot()
                val snapshot = dao.getQueueSnapshot()
                for (item in snapshot) {
                    val stillExists = dao.getQueueSnapshot().any {
                        it.queueKey == item.queueKey && it.queuedAt == item.queuedAt
                    }
                    if (!stillExists) continue

                    onStatus("Syncing…")
                    try {
                        val localRec = dao.getRecordById(item.recordId)?.toDomain()
                        var fileName: String? = null
                        var fileMime: String? = null
                        var fileBase64: String? = null

                        if (item.action == "save" && item.hasFile && localRec != null && localRec.localFilePath.isNotBlank()) {
                            fileBase64 = documentStore.readAsBase64(localRec.localFilePath)
                            if (fileBase64 != null) {
                                fileName = localRec.localFileName.ifBlank { "document.jpg" }
                                fileMime = localRec.localFileMimeType.ifBlank { "image/jpeg" }
                            }
                        }

                        val res = syncClient.pushQueuedItem(
                            config = cfg,
                            action = item.action,
                            tab = item.tab,
                            recordJson = item.payloadJson,
                            fileName = fileName,
                            fileMimeType = fileMime,
                            fileBase64 = fileBase64
                        )

                        if (item.action == "save" && localRec != null) {
                            dao.upsertRecord(
                                FleetRecordEntity.fromDomain(
                                    localRec.copy(
                                        synced = true,
                                        driveUrl = res.driveUrl ?: localRec.driveUrl
                                    )
                                )
                            )
                        }

                        dao.dequeueIfMatches(item.queueKey, item.queuedAt)
                        cloudPrefs.updateLastSync(nowDisplayDateTime())
                        addLog("Synced ${item.action} ${item.queueKey}")
                    } catch (e: Exception) {
                        allSucceeded = false
                        addLog("Retry later: ${item.queueKey} — ${e.message ?: "Network error"}", isError = true)
                        break // Avoid hammering server on repeated error
                    }
                }
            } finally {
                onStatus(null)
            }
            allSucceeded
        }
    }

    suspend fun pullFromCloud(): Result<Int> {
        if (!isOnline()) return Result.failure(IllegalStateException("Device is offline"))
        val cfg = cloudPrefs.getSnapshot()
        if (!cfg.isConfigured) return Result.failure(IllegalStateException("Cloud URL & secret not configured"))

        return syncMutex.withLock {
            runCatching {
                val pulled = syncClient.pullAll(cfg)
                val pendingKeys = dao.getQueueSnapshot().map { it.queueKey }.toSet()
                val localByTab = dao.getAllRecords().map { it.toDomain() }.groupBy { it.tab }
                var totalMerged = 0

                for (tab in RecordTab.entries) {
                    val localList = localByTab[tab].orEmpty()
                    val localById = localList.associateBy { it.id }
                    val remoteList = pulled.recordsByTab[tab].orEmpty()
                    val remoteIds = remoteList.map { it.id }.toSet()
                    val nextEntities = mutableListOf<FleetRecordEntity>()

                    for (remote in remoteList) {
                        val key = "${tab.key}/${remote.id}"
                        if (!pendingKeys.contains(key)) {
                            // Preserve any cached local file path for offline viewing
                            val local = localById[remote.id]
                            nextEntities.add(
                                FleetRecordEntity.fromDomain(
                                    remote.copy(
                                        localFilePath = local?.localFilePath.orEmpty(),
                                        localFileName = local?.localFileName.orEmpty(),
                                        localFileMimeType = local?.localFileMimeType.orEmpty(),
                                        synced = true
                                    )
                                )
                            )
                        }
                    }

                    for (local in localList) {
                        val key = "${tab.key}/${local.id}"
                        if (pendingKeys.contains(key)) {
                            nextEntities.add(FleetRecordEntity.fromDomain(local))
                        } else if (!local.synced && !remoteIds.contains(local.id)) {
                            nextEntities.add(FleetRecordEntity.fromDomain(local))
                            dao.enqueue(
                                SyncQueueEntity(
                                    queueKey = key,
                                    action = "save",
                                    tab = tab.key,
                                    recordId = local.id,
                                    payloadJson = AppsScriptSyncClient.recordToJson(local).toString(),
                                    hasFile = local.localFilePath.isNotBlank(),
                                    queuedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }

                    dao.replaceTabRecords(tab.key, nextEntities)
                    totalMerged += nextEntities.size
                }
                cloudPrefs.updateLastSync(nowDisplayDateTime())
                addLog("Pulled latest from Google Sheets ($totalMerged records)")
                totalMerged
            }.onFailure { err ->
                addLog("Pull failed: ${err.message ?: "Unknown error"}", isError = true)
            }
        }
    }

    suspend fun buildBackupJson(): String = withContext(Dispatchers.IO) {
        val grouped = dao.getAllRecords().map { it.toDomain() }.groupBy { it.tab }
        val root = JSONObject()
        RecordTab.entries.forEach { tab ->
            val arr = JSONArray()
            grouped[tab].orEmpty().forEach { rec ->
                arr.put(AppsScriptSyncClient.recordToJson(rec))
            }
            root.put(tab.key, arr)
        }
        root.toString(2)
    }

    suspend fun restoreFromBackupJson(jsonText: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(jsonText)
            var count = 0
            RecordTab.entries.forEach { tab ->
                val arr = root.optJSONArray(tab.key) ?: JSONArray()
                val entities = mutableListOf<FleetRecordEntity>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { "${tab.idPrefix}_${System.currentTimeMillis()}_$i" }
                    obj.put("id", id)
                    val record = AppsScriptSyncClient.jsonToRecord(tab, obj, synced = false)
                        .copy(updatedAt = nowIsoUtc())
                    entities.add(FleetRecordEntity.fromDomain(record))
                    dao.enqueue(
                        SyncQueueEntity(
                            queueKey = "${tab.key}/${record.id}",
                            action = "save",
                            tab = tab.key,
                            recordId = record.id,
                            payloadJson = AppsScriptSyncClient.recordToJson(record).toString(),
                            hasFile = false,
                            queuedAt = System.currentTimeMillis() + i
                        )
                    )
                    count++
                }
                dao.replaceTabRecords(tab.key, entities)
            }
            addLog("Restored JSON backup ($count records queued for sync)")
            count
        }
    }

    suspend fun buildCsvForTab(tab: RecordTab): String = withContext(Dispatchers.IO) {
        val records = dao.getAllRecords().map { it.toDomain() }.filter { it.tab == tab }
        buildCsvString(tab, records)
    }

    suspend fun buildAllCsvCombined(): String = withContext(Dispatchers.IO) {
        val all = dao.getAllRecords().map { it.toDomain() }
        val headers = listOf(
            "category", "id", "type", "name", "docNumber", "phone", "whatsapp",
            "ownerName", "trn", "accountDetails", "location", "issueDate",
            "expiryDate", "vatExpiryDate", "dutyStart", "dutyStop", "driveUrl", "updatedAt"
        )
        val rows = buildList {
            add(headers.joinToString(","))
            all.forEach { r ->
                add(
                    listOf(
                        r.tab.key, r.id, r.type, r.name, r.docNumber, r.phone, r.whatsapp,
                        r.ownerName, r.trn, r.accountDetails, r.location, r.issueDate,
                        r.expiryDate, r.vatExpiryDate, r.dutyStart, r.dutyStop, r.driveUrl, r.updatedAt
                    ).joinToString(",") { csvEscape(it) }
                )
            }
        }
        rows.joinToString("\n")
    }

    private fun buildCsvString(tab: RecordTab, records: List<FleetRecord>): String {
        val headers = when (tab) {
            RecordTab.DRIVERS -> listOf("id", "name", "docNumber", "phone", "whatsapp", "issueDate", "expiryDate", "dutyStart", "dutyStop", "driveUrl", "updatedAt")
            RecordTab.VEHICLES -> listOf("id", "name", "docNumber", "ownerId", "ownerName", "issueDate", "expiryDate", "dutyStart", "dutyStop", "driveUrl", "updatedAt")
            RecordTab.PERMITS -> listOf("id", "name", "docNumber", "issueDate", "expiryDate", "driveUrl", "updatedAt")
            RecordTab.SUPPLIERS -> listOf("id", "type", "name", "docNumber", "trn", "phone", "accountDetails", "location", "expiryDate", "vatExpiryDate", "driveUrl", "updatedAt")
        }
        val rows = buildList {
            add(headers.joinToString(","))
            records.forEach { r ->
                val values = when (tab) {
                    RecordTab.DRIVERS -> listOf(r.id, r.name, r.docNumber, r.phone, r.whatsapp, r.issueDate, r.expiryDate, r.dutyStart, r.dutyStop, r.driveUrl, r.updatedAt)
                    RecordTab.VEHICLES -> listOf(r.id, r.name, r.docNumber, r.ownerId, r.ownerName, r.issueDate, r.expiryDate, r.dutyStart, r.dutyStop, r.driveUrl, r.updatedAt)
                    RecordTab.PERMITS -> listOf(r.id, r.name, r.docNumber, r.issueDate, r.expiryDate, r.driveUrl, r.updatedAt)
                    RecordTab.SUPPLIERS -> listOf(r.id, r.type, r.name, r.docNumber, r.trn, r.phone, r.accountDetails, r.location, r.expiryDate, r.vatExpiryDate, r.driveUrl, r.updatedAt)
                }
                add(values.joinToString(",") { csvEscape(it) })
            }
        }
        return rows.joinToString("\n")
    }

    suspend fun addLog(message: String, isError: Boolean = false) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        dao.insertLog(SyncLogEntity(timestampLabel = time, message = message, isError = isError))
        dao.trimLogs()
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun csvEscape(value: String): String = "\"${value.replace("\"", "\"\"")}\""

    private fun nowIsoUtc(): String {
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
    }

    private fun nowLocalDutyStamp(): String {
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.getDefault()).format(Date())
    }

    private fun nowDisplayDateTime(): String {
        return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date())
    }
}
