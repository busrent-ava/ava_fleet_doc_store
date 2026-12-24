package com.example.data.local

import android.content.Context
import com.example.data.model.CloudConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class CloudPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(readConfig())
    val config: StateFlow<CloudConfig> = _config.asStateFlow()

    private fun readConfig(): CloudConfig = CloudConfig(
        url = prefs.getString(KEY_URL, "").orEmpty(),
        secret = prefs.getString(KEY_SECRET, "").orEmpty(),
        lastSyncLabel = prefs.getString(KEY_LAST_SYNC, "Never").orEmpty().ifBlank { "Never" }
    )

    fun getSnapshot(): CloudConfig = _config.value

    fun saveConfig(url: String, secret: String) {
        prefs.edit()
            .putString(KEY_URL, url.trim())
            .putString(KEY_SECRET, secret.trim())
            .apply()
        _config.value = readConfig()
    }

    fun updateLastSync(label: String) {
        prefs.edit()
            .putString(KEY_LAST_SYNC, label)
            .apply()
        _config.value = readConfig()
    }

    companion object {
        private const val PREFS_NAME = "ava_fleet_cloud_prefs"
        private const val KEY_URL = "web_app_url"
        private const val KEY_SECRET = "sync_secret"
        private const val KEY_LAST_SYNC = "last_sync_label"
    }
}
