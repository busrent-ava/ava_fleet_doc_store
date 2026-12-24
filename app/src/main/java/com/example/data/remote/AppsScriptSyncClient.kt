package com.example.data.remote

import com.example.data.model.CloudConfig
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SyncApiResult(
    val driveUrl: String? = null,
    val message: String? = null
)

data class PullApiResult(
    val recordsByTab: Map<RecordTab, List<FleetRecord>>
)

class AppsScriptSyncClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val plainTextMediaType = "text/plain;charset=utf-8".toMediaType()

    suspend fun healthCheck(url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = url.trim()
            require(cleanUrl.startsWith("https://")) { "URL must start with https://" }
            val request = Request.Builder()
                .url(cleanUrl)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}: Check deployment access ('Anyone')")
                }
                val json = try {
                    JSONObject(raw)
                } catch (_: Exception) {
                    error("Unexpected response. Ensure URL is the deployed Web App /exec URL.")
                }
                if (json.optString("status") != "ok") {
                    error(json.optString("message", "Server reported an error"))
                }
                val version = json.optInt("version", 0)
                val msg = json.optString("message", "Connected")
                if (version > 0) "$msg (v$version)" else msg
            }
        }
    }

    suspend fun pushQueuedItem(
        config: CloudConfig,
        action: String,
        tab: String,
        recordJson: String,
        fileName: String? = null,
        fileMimeType: String? = null,
        fileBase64: String? = null
    ): SyncApiResult = withContext(Dispatchers.IO) {
        require(config.isConfigured) { "Cloud URL and secret are required" }
        val bodyObj = JSONObject().apply {
            put("action", action)
            put("tab", tab)
            put("record", JSONObject(recordJson))
            put("secret", config.secret)
            if (!fileBase64.isNullOrBlank() && !fileName.isNullOrBlank()) {
                put("fileData", JSONObject().apply {
                    put("name", fileName)
                    put("mimeType", fileMimeType ?: "image/jpeg")
                    put("base64", fileBase64)
                })
            }
        }

        val json = postJson(config.url, bodyObj)
        SyncApiResult(
            driveUrl = json.optString("driveUrl").takeIf { it.isNotBlank() },
            message = json.optString("action").takeIf { it.isNotBlank() }
        )
    }

    suspend fun pullAll(config: CloudConfig): PullApiResult = withContext(Dispatchers.IO) {
        require(config.isConfigured) { "Cloud URL and secret are required" }
        val bodyObj = JSONObject().apply {
            put("action", "pull")
            put("secret", config.secret)
        }
        val json = postJson(config.url, bodyObj)
        val dataObj = json.optJSONObject("data") ?: JSONObject()

        val resultMap = mutableMapOf<RecordTab, List<FleetRecord>>()
        RecordTab.entries.forEach { tab ->
            val arr = dataObj.optJSONArray(tab.key) ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    add(jsonToRecord(tab, obj, synced = true))
                }
            }
            resultMap[tab] = list
        }
        PullApiResult(resultMap)
    }

    private fun postJson(url: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(url.trim())
            .post(payload.toString().toRequestBody(plainTextMediaType))
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("HTTP ${response.code} from Google Apps Script")
            }
            val json = try {
                JSONObject(raw)
            } catch (_: Exception) {
                error("Invalid JSON response from server")
            }
            if (json.optString("status") != "ok") {
                error(json.optString("message", "Sync error"))
            }
            return json
        }
    }

    companion object {
        fun recordToJson(record: FleetRecord): JSONObject = JSONObject().apply {
            put("id", record.id)
            put("name", record.name)
            put("docNumber", record.docNumber)
            put("issueDate", record.issueDate)
            put("expiryDate", record.expiryDate)
            put("driveUrl", record.driveUrl)
            put("updatedAt", record.updatedAt)
            when (record.tab) {
                RecordTab.DRIVERS -> {
                    put("phone", record.phone)
                    put("whatsapp", record.whatsapp)
                    put("dutyStart", record.dutyStart)
                    put("dutyStop", record.dutyStop)
                }
                RecordTab.VEHICLES -> {
                    put("ownerId", record.ownerId)
                    put("ownerName", record.ownerName)
                    put("dutyStart", record.dutyStart)
                    put("dutyStop", record.dutyStop)
                }
                RecordTab.PERMITS -> {
                    // Base fields cover permits
                }
                RecordTab.SUPPLIERS -> {
                    put("type", record.type.ifBlank { "Person" })
                    put("trn", record.trn)
                    put("phone", record.phone)
                    put("accountDetails", record.accountDetails)
                    put("location", record.location)
                    put("vatExpiryDate", record.vatExpiryDate)
                }
            }
        }

        fun jsonToRecord(tab: RecordTab, obj: JSONObject, synced: Boolean): FleetRecord {
            return FleetRecord(
                id = obj.optString("id"),
                tab = tab,
                type = obj.optString("type"),
                name = obj.optString("name"),
                docNumber = obj.optString("docNumber"),
                phone = obj.optString("phone"),
                whatsapp = obj.optString("whatsapp"),
                ownerId = obj.optString("ownerId"),
                ownerName = obj.optString("ownerName"),
                trn = obj.optString("trn"),
                accountDetails = obj.optString("accountDetails"),
                location = obj.optString("location"),
                issueDate = obj.optString("issueDate"),
                expiryDate = obj.optString("expiryDate"),
                vatExpiryDate = obj.optString("vatExpiryDate"),
                dutyStart = obj.optString("dutyStart"),
                dutyStop = obj.optString("dutyStop"),
                driveUrl = obj.optString("driveUrl"),
                updatedAt = obj.optString("updatedAt"),
                synced = synced
            )
        }
    }
}
