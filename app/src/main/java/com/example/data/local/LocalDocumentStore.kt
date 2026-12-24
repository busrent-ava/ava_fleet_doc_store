package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.data.model.AttachedDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class LocalDocumentStore(private val context: Context) {

    private val docsDir: File
        get() = File(context.filesDir, "fleet_docs").apply { if (!exists()) mkdirs() }

    private val cameraDir: File
        get() = File(context.cacheDir, "camera_captures").apply { if (!exists()) mkdirs() }

    val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    suspend fun copyFromUri(uri: Uri, preferredMime: String? = null): AttachedDocument = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val detectedMime = preferredMime
            ?: resolver.getType(uri)
            ?: if (uri.toString().lowercase().endsWith(".pdf")) "application/pdf" else "image/jpeg"
        val displayName = queryFileName(uri)
            ?: if (detectedMime == "application/pdf") "document.pdf" else "scan.jpg"
        val sanitized = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").takeLast(64)
        val destFile = File(docsDir, "tmp_${System.currentTimeMillis()}_$sanitized")

        resolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: error("Could not read selected file")

        val isPdf = detectedMime.equals("application/pdf", ignoreCase = true) ||
            displayName.lowercase().endsWith(".pdf")
        AttachedDocument(
            filePath = destFile.absolutePath,
            fileName = displayName,
            mimeType = if (isPdf) "application/pdf" else detectedMime,
            isPdf = isPdf
        )
    }

    suspend fun persistForRecord(tempDoc: AttachedDocument, recordId: String): AttachedDocument = withContext(Dispatchers.IO) {
        val src = File(tempDoc.filePath)
        if (!src.exists()) return@withContext tempDoc
        val safeName = tempDoc.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").takeLast(64)
        val target = File(docsDir, "${recordId}_$safeName")
        if (src.absolutePath != target.absolutePath) {
            src.copyTo(target, overwrite = true)
            if (src.name.startsWith("tmp_")) {
                src.delete()
            }
        }
        tempDoc.copy(filePath = target.absolutePath)
    }

    fun deleteTempIfNeeded(filePath: String?) {
        if (filePath.isNullOrBlank()) return
        val file = File(filePath)
        if (file.exists() && file.name.startsWith("tmp_")) {
            file.delete()
        }
    }

    fun deleteFile(filePath: String?) {
        if (filePath.isNullOrBlank()) return
        val file = File(filePath)
        if (file.exists() && file.parentFile?.canonicalPath == docsDir.canonicalPath) {
            file.delete()
        }
    }

    suspend fun readAsBase64(filePath: String): String? = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext null
        val bytes = file.readBytes()
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun createCameraCaptureFile(): File {
        return File(cameraDir, "capture_${System.currentTimeMillis()}.jpg")
    }

    fun writeExportFile(fileName: String, content: String): File {
        val file = File(exportsDir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return file
    }

    private fun queryFileName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
