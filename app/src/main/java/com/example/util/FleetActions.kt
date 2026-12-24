package com.example.util

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.model.FleetRecord
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File

object FleetActions {

    fun dialPhone(context: Context, phone: String) {
        val clean = phone.trim()
        if (clean.isEmpty()) return
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean"))
        startSafely(context, intent, "No phone app available")
    }

    fun openWhatsApp(context: Context, number: String, message: String? = null) {
        val digits = number.replace(Regex("[^\\d]"), "")
        if (digits.isEmpty()) {
            Toast.makeText(context, "No WhatsApp number saved", Toast.LENGTH_SHORT).show()
            return
        }
        val url = if (!message.isNullOrBlank()) {
            "https://wa.me/$digits?text=${Uri.encode(message)}"
        } else {
            "https://wa.me/$digits"
        }
        startSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Could not open WhatsApp")
    }

    fun buildRenewalReminderMessage(record: FleetRecord): String {
        val docPart = if (record.docNumber.isNotBlank()) " (${record.docNumber})" else ""
        return "Reminder: ${record.name} document$docPart expires on ${record.expiryDate}. Please send renewed copy."
    }

    fun viewRecordFile(context: Context, record: FleetRecord) {
        if (record.localFilePath.isNotBlank()) {
            val file = File(record.localFilePath)
            if (file.exists()) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val mime = record.localFileMimeType.ifBlank {
                    if (file.name.lowercase().endsWith(".pdf")) "application/pdf" else "image/*"
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startSafely(context, intent, "No app available to view this file")
                return
            }
        }
        if (record.driveUrl.startsWith("https://")) {
            startSafely(
                context,
                Intent(Intent.ACTION_VIEW, Uri.parse(record.driveUrl)),
                "Could not open Drive link"
            )
            return
        }
        Toast.makeText(context, "No document file attached", Toast.LENGTH_SHORT).show()
    }

    fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startSafely(context, Intent.createChooser(shareIntent, title), "No app available to share file")
    }

    fun createCameraUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    private fun startSafely(context: Context, intent: Intent, errorMessage: String) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
        }
    }
}

class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    val isOnlineFlow: Flow<Boolean> = callbackFlow {
        val cm = connectivityManager
        if (cm == null) {
            trySend(false)
            close()
            return@callbackFlow
        }

        val checkNow = {
            val active = cm.activeNetwork
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        trySend(checkNow())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(checkNow())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val online = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                trySend(online)
            }

            override fun onLost(network: Network) {
                trySend(checkNow())
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            cm.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
            trySend(checkNow())
        }

        awaitClose {
            try {
                cm.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
            }
        }
    }.distinctUntilChanged()
}
