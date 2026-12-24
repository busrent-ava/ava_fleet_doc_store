package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.data.model.AttachedDocument
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "FleetAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiDocumentExtraction(
    val name: String = "",
    val docNumber: String = "",
    val ownerName: String = "",
    val phone: String = "",
    val trn: String = "",
    val accountDetails: String = "",
    val location: String = "",
    val issueDate: String = "",
    val expiryDate: String = "",
    val vatExpiryDate: String = "",
    val summary: String = ""
)

class FleetAiService {

    private val documentSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(
                description = "Full name for driver/supplier, permit title, or Traffic Plate No. (e.g. BB/85990) for vehicles."
            ),
            "docNumber" to Schema.string(
                description = "Emirates ID (784-...), Trade License number, Traffic Plate/TC number, or Permit number."
            ),
            "ownerName" to Schema.string(
                description = "Registered owner or company name on the document (empty if not present)."
            ),
            "phone" to Schema.string(
                description = "Phone number if visible (empty if not present)."
            ),
            "trn" to Schema.string(
                description = "15-digit UAE TRN starting with 100 if visible (empty if not present)."
            ),
            "accountDetails" to Schema.string(
                description = "Bank name and/or UAE IBAN starting with AE if visible (empty if not present)."
            ),
            "location" to Schema.string(
                description = "Emirate, city, or address if visible (empty if not present)."
            ),
            "issueDate" to Schema.string(
                description = "Issue or registration date normalized to YYYY-MM-DD (empty if not found)."
            ),
            "expiryDate" to Schema.string(
                description = "Expiry date normalized to YYYY-MM-DD (empty if not found)."
            ),
            "vatExpiryDate" to Schema.string(
                description = "VAT certificate expiry date normalized to YYYY-MM-DD (empty if not found)."
            ),
            "summary" to Schema.string(
                description = "One-sentence summary of the scanned document."
            )
        )
    )

    private fun docExtractionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = documentSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun chatConfig(level: ThinkingLevel) = generationConfig {
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryDocModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = docExtractionConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackDocModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = docExtractionConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val assistantSystemInstruction = content {
        text(
            "You are the AVA Fleet Docs assistant for a UAE bus & fleet operator. " +
                "Help with document renewals, expiry risks, compliance checklists, and drafting concise " +
                "WhatsApp reminders (in English or Arabic when requested). " +
                "Be accurate, practical, and only cite records provided in the prompt context."
        )
    }

    private val primaryChatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = chatConfig(ThinkingLevel.LOW),
            systemInstruction = assistantSystemInstruction
        )
    }

    private val fallbackChatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = chatConfig(ThinkingLevel.MINIMAL),
            systemInstruction = assistantSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun extractDocumentFields(
        document: AttachedDocument,
        tab: RecordTab
    ): AiDocumentExtraction {
        val bitmap = withContext(Dispatchers.Default) { loadBitmapForAi(document) }
            ?: error("Could not decode document image for AI scanning.")

        try {
            val prompt = content {
                image(bitmap)
                text(
                    "Extract all relevant fleet document fields for a '${tab.singularLabel}' record in the UAE. " +
                        "Read both English and Arabic text if present. " +
                        "For vehicles (RTA Mulkiya), put the Traffic Plate No. (e.g. BB/85990 or U/77468) in 'name' " +
                        "and put the plate or T.C. number in 'docNumber'. " +
                        "Normalize every date strictly to YYYY-MM-DD, or empty string if absent."
                )
            }

            val jsonString = runWithFallback(primaryDocModel, fallbackDocModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                error("Gemini returned an empty response.")
            }

            val json = JSONObject(jsonString)
            return AiDocumentExtraction(
                name = json.optString("name").trim(),
                docNumber = json.optString("docNumber").trim(),
                ownerName = json.optString("ownerName").trim(),
                phone = json.optString("phone").trim(),
                trn = json.optString("trn").trim(),
                accountDetails = json.optString("accountDetails").trim(),
                location = json.optString("location").trim(),
                issueDate = json.optString("issueDate").trim(),
                expiryDate = json.optString("expiryDate").trim(),
                vatExpiryDate = json.optString("vatExpiryDate").trim(),
                summary = json.optString("summary").trim()
            )
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    suspend fun streamAssistantReply(
        history: List<Content>,
        userMessage: String,
        fleetRecords: List<FleetRecord>,
        onChunk: (String) -> Unit
    ): String {
        val fleetContext = buildFleetSummaryContext(fleetRecords)
        val prompt = "$fleetContext\n\nUser request: $userMessage"

        return runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    private fun buildFleetSummaryContext(records: List<FleetRecord>): String {
        if (records.isEmpty()) {
            return "Current fleet snapshot: No records saved yet."
        }
        val lines = records.take(60).joinToString("\n") { r ->
            "- [${r.tab.singularLabel}] ${r.name}" +
                (if (r.docNumber.isNotBlank()) " | Doc: ${r.docNumber}" else "") +
                (if (r.ownerName.isNotBlank()) " | Owner: ${r.ownerName}" else "") +
                (if (r.expiryDate.isNotBlank()) " | Exp: ${r.expiryDate} (${r.expiryStatus.label})" else "") +
                (if (r.tab == RecordTab.DRIVERS || r.tab == RecordTab.VEHICLES) " | ${if (r.isOnDuty) "On Duty" else "Off Duty"}" else "") +
                (if (r.phone.isNotBlank()) " | Phone: ${r.phone}" else "")
        }
        return "Current fleet snapshot (${records.size} total records, showing up to 60):\n$lines"
    }

    private fun loadBitmapForAi(document: AttachedDocument): Bitmap? {
        val file = File(document.filePath)
        if (!file.exists()) return null

        if (document.isPdf) {
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@use null
                    renderer.openPage(0).use { page ->
                        val scale = 2.0f
                        val width = (page.width * scale).roundToInt().coerceIn(1, 1600)
                        val height = (page.height * scale).roundToInt().coerceIn(1, 2200)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (maxDim / sample > 1600) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null

        val scale = min(1600f / max(decoded.width, decoded.height), 1f)
        if (scale < 1f) {
            val scaled = Bitmap.createScaledBitmap(
                decoded,
                max(1, (decoded.width * scale).roundToInt()),
                max(1, (decoded.height * scale).roundToInt()),
                true
            )
            if (scaled != decoded) decoded.recycle()
            return scaled
        }
        return decoded
    }
}
