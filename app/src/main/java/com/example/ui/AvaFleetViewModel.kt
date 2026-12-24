package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.FleetAiService
import com.example.data.model.AppDestination
import com.example.data.model.CloudConfig
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.example.data.model.SupplierType
import com.example.data.model.SyncLogEntry
import com.example.data.model.SyncProgress
import com.example.data.repository.FleetRepository
import com.example.firebase.FirestoreFleetRepository
import com.example.ocr.DocumentOcrParser
import com.example.ocr.OnDeviceOcrEngine
import com.example.ui.screens.AssistantMessage
import com.example.ui.screens.AssistantUiState
import com.example.ui.screens.UploadFormState
import com.example.util.FleetActions
import com.example.util.NetworkMonitor
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private const val TAG = "AvaFleetViewModel"

sealed interface CloudStreamState<out T> {
    data object Loading : CloudStreamState<Nothing>
    data class Success<T>(val data: T) : CloudStreamState<T>
    data class Error(val message: String) : CloudStreamState<Nothing>
}

data class AvaFleetUiState(
    val records: List<FleetRecord> = emptyList(),
    val cloudError: String? = null,
    val cloudConfig: CloudConfig = CloudConfig(),
    val syncLogs: List<SyncLogEntry> = emptyList(),
    val syncProgress: SyncProgress = SyncProgress(),
    val isOnline: Boolean = true,
    val destination: AppDestination = AppDestination.Dashboard,
    val previousTabDestination: AppDestination = AppDestination.Dashboard,
    val uploadForm: UploadFormState = UploadFormState(),
    val showSettingsSheet: Boolean = false,
    val isTestingConnection: Boolean = false,
    val testConnectionFeedback: String? = null,
    val pendingDeleteRecord: FleetRecord? = null,
    val assistantMessages: List<AssistantMessage> = emptyList(),
    val assistantState: AssistantUiState = AssistantUiState.Idle
)

class AvaFleetViewModel(
    private val app: Application,
    private val currentUserId: String,
    private val repository: FleetRepository = FleetRepository(app),
    private val firestoreRepository: FirestoreFleetRepository = FirestoreFleetRepository(app),
    private val aiService: FleetAiService = FleetAiService()
) : ViewModel() {

    private val ocrEngine = OnDeviceOcrEngine()
    private val networkMonitor = NetworkMonitor(app)

    private val _destination = MutableStateFlow<AppDestination>(AppDestination.Dashboard)
    private val _previousTab = MutableStateFlow<AppDestination>(AppDestination.Dashboard)
    private val _uploadForm = MutableStateFlow(UploadFormState())
    private val _isSyncing = MutableStateFlow(false)
    private val _syncStatusText = MutableStateFlow<String?>(null)
    private val _showSettings = MutableStateFlow(false)
    private val _isTesting = MutableStateFlow(false)
    private val _testFeedback = MutableStateFlow<String?>(null)
    private val _pendingDelete = MutableStateFlow<FleetRecord?>(null)
    private val _isOnline = MutableStateFlow(repository.isOnline())
    private val _assistantMessages = MutableStateFlow<List<AssistantMessage>>(emptyList())
    private val _assistantState = MutableStateFlow<AssistantUiState>(AssistantUiState.Idle)

    private val aiChatHistory = mutableListOf<Content>()
    private var ocrJobToken = 0L

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    // Two-tier Flow unwrapping for Firestore realtime snapshots
    private val firestoreRecordsState: StateFlow<CloudStreamState<List<FleetRecord>>> =
        firestoreRepository.observeFleetRecords(currentUserId)
            .map<List<FleetRecord>, CloudStreamState<List<FleetRecord>>> { CloudStreamState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.e(TAG, "Firestore stream failed", rootError)
                emit(CloudStreamState.Error(rootError.message ?: "Failed to sync with Firestore"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = CloudStreamState.Loading
            )

    val uiState: StateFlow<AvaFleetUiState> = combine(
        repository.allRecords,
        firestoreRecordsState,
        repository.cloudConfig,
        repository.syncLogs,
        repository.pendingQueueCount,
        _isOnline,
        _destination,
        _previousTab,
        _uploadForm,
        _isSyncing,
        _syncStatusText,
        _showSettings,
        _isTesting,
        _testFeedback,
        _pendingDelete,
        _assistantMessages,
        _assistantState
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val localRecords = values[0] as List<FleetRecord>
        @Suppress("UNCHECKED_CAST")
        val cloudState = values[1] as CloudStreamState<List<FleetRecord>>
        val cloudConfig = values[2] as CloudConfig
        @Suppress("UNCHECKED_CAST")
        val logs = values[3] as List<SyncLogEntry>
        val pendingCount = values[4] as Int
        val online = values[5] as Boolean
        val dest = values[6] as AppDestination
        val prev = values[7] as AppDestination
        val form = values[8] as UploadFormState
        val syncing = values[9] as Boolean
        val syncText = values[10] as String?
        val showSettings = values[11] as Boolean
        val testing = values[12] as Boolean
        val feedback = values[13] as String?
        val pendingDelete = values[14] as FleetRecord?
        @Suppress("UNCHECKED_CAST")
        val messages = values[15] as List<AssistantMessage>
        val assistantState = values[16] as AssistantUiState

        val mergedRecords = when (cloudState) {
            is CloudStreamState.Success -> {
                val localById = localRecords.associateBy { it.id }
                val cloudIds = cloudState.data.map { it.id }.toSet()
                val fromCloud = cloudState.data.map { cloudRec ->
                    val local = localById[cloudRec.id]
                    if (local != null) {
                        cloudRec.copy(
                            localFilePath = local.localFilePath,
                            localFileName = local.localFileName,
                            localFileMimeType = local.localFileMimeType,
                            driveUrl = cloudRec.driveUrl.ifBlank { local.driveUrl },
                            synced = true
                        )
                    } else cloudRec
                }
                val localOnly = localRecords.filter { !cloudIds.contains(it.id) && !it.synced }
                (fromCloud + localOnly).sortedByDescending { it.updatedAt }
            }
            else -> localRecords
        }

        val cloudError = (cloudState as? CloudStreamState.Error)?.message

        AvaFleetUiState(
            records = mergedRecords,
            cloudError = cloudError,
            cloudConfig = cloudConfig,
            syncLogs = logs,
            syncProgress = SyncProgress(
                isSyncing = syncing,
                pendingCount = pendingCount,
                statusText = syncText
            ),
            isOnline = online,
            destination = dest,
            previousTabDestination = prev,
            uploadForm = form,
            showSettingsSheet = showSettings,
            isTestingConnection = testing,
            testConnectionFeedback = feedback,
            pendingDeleteRecord = pendingDelete,
            assistantMessages = messages,
            assistantState = assistantState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AvaFleetUiState(isOnline = repository.isOnline())
    )

    init {
        viewModelScope.launch {
            networkMonitor.isOnlineFlow.collect { online ->
                val wasOffline = !_isOnline.value
                _isOnline.value = online
                if (online && wasOffline) {
                    autoSyncSheets()
                }
            }
        }
        viewModelScope.launch {
            autoSyncSheets()
            while (isActive) {
                delay(60_000L)
                autoSyncSheets()
            }
        }
    }

    fun navigateToPrimary(dest: AppDestination) {
        _destination.value = dest
        _previousTab.value = dest
    }

    fun navigateToRecordTab(tab: RecordTab) {
        val dest = when (tab) {
            RecordTab.DRIVERS -> AppDestination.Drivers
            RecordTab.VEHICLES -> AppDestination.Vehicles
            RecordTab.PERMITS -> AppDestination.Permits
            RecordTab.SUPPLIERS -> AppDestination.Suppliers
        }
        navigateToPrimary(dest)
    }

    fun openSyncLog() {
        val cur = _destination.value
        if (cur !is AppDestination.SyncLog && cur !is AppDestination.Upload && cur !is AppDestination.Assistant) {
            _previousTab.value = cur
        }
        _destination.value = AppDestination.SyncLog
    }

    fun openAssistant() {
        val cur = _destination.value
        if (cur !is AppDestination.SyncLog && cur !is AppDestination.Upload && cur !is AppDestination.Assistant) {
            _previousTab.value = cur
        }
        _destination.value = AppDestination.Assistant
    }

    fun openNewUpload(initialTab: RecordTab? = null) {
        val cur = _destination.value
        if (cur !is AppDestination.Upload && cur !is AppDestination.SyncLog && cur !is AppDestination.Assistant) {
            _previousTab.value = cur
        }
        val tab = initialTab ?: when (cur) {
            AppDestination.Vehicles -> RecordTab.VEHICLES
            AppDestination.Permits -> RecordTab.PERMITS
            AppDestination.Suppliers -> RecordTab.SUPPLIERS
            else -> RecordTab.DRIVERS
        }
        ocrJobToken++
        clearTempAttachment()
        _uploadForm.value = UploadFormState(tab = tab)
        _destination.value = AppDestination.Upload(initialTab = tab)
    }

    fun openEditRecord(record: FleetRecord) {
        val cur = _destination.value
        if (cur !is AppDestination.Upload && cur !is AppDestination.SyncLog && cur !is AppDestination.Assistant) {
            _previousTab.value = cur
        }
        ocrJobToken++
        clearTempAttachment()
        _uploadForm.value = UploadFormState(
            editingRecordId = record.id,
            tab = record.tab,
            supplierType = SupplierType.fromValue(record.type),
            name = record.name,
            docNumber = record.docNumber,
            phone = record.phone,
            whatsapp = record.whatsapp,
            ownerId = record.ownerId,
            trn = record.trn,
            accountDetails = record.accountDetails,
            location = record.location,
            issueDate = record.issueDate,
            expiryDate = record.expiryDate,
            vatExpiryDate = record.vatExpiryDate,
            ocrStatusMessage = "Editing ${record.name}. Attach a file only to replace the document."
        )
        _destination.value = AppDestination.Upload(initialTab = record.tab, editingRecordId = record.id)
    }

    fun navigateBack() {
        val current = _destination.value
        if (current is AppDestination.Upload) {
            clearTempAttachment()
            ocrJobToken++
        }
        _destination.value = _previousTab.value
    }

    fun updateUploadForm(newForm: UploadFormState) {
        _uploadForm.value = newForm
    }

    fun createCameraFile(): File = repository.documentStore.createCameraCaptureFile()

    fun onDocumentSelected(uri: Uri, preferredMime: String?) {
        val token = ++ocrJobToken
        viewModelScope.launch {
            _uploadForm.update { it.copy(isScanning = true, ocrStatusMessage = "Reading document…") }
            try {
                val oldTemp = _uploadForm.value.attachedDoc?.filePath
                val doc = repository.documentStore.copyFromUri(uri, preferredMime)
                if (token != ocrJobToken) {
                    repository.documentStore.deleteTempIfNeeded(doc.filePath)
                    return@launch
                }
                repository.documentStore.deleteTempIfNeeded(oldTemp)
                _uploadForm.update {
                    it.copy(
                        attachedDoc = doc,
                        isScanning = true,
                        ocrStatusMessage = if (doc.isPdf) "Scanning PDF page 1 offline…" else "Scanning text offline…"
                    )
                }

                val result = ocrEngine.extractText(doc)
                if (token != ocrJobToken) return@launch

                result.onSuccess { text ->
                    val currentForm = _uploadForm.value
                    val suppliers = uiState.value.records.filter { it.tab == RecordTab.SUPPLIERS }
                    val parsed = DocumentOcrParser.parse(text, currentForm.tab, suppliers)
                    _uploadForm.value = if (currentForm.tab == RecordTab.VEHICLES) {
                        currentForm.copy(
                            name = parsed.plate.ifBlank { currentForm.name },
                            docNumber = parsed.plate.ifBlank { parsed.tcNumber }.ifBlank { currentForm.docNumber },
                            issueDate = parsed.issueDate.ifBlank { currentForm.issueDate },
                            expiryDate = parsed.expiryDate.ifBlank { currentForm.expiryDate },
                            ownerId = parsed.matchedOwnerId.ifBlank { currentForm.ownerId },
                            isScanning = false,
                            ocrStatusMessage = when {
                                parsed.plate.isNotBlank() ->
                                    "Offline scan: Plate ${parsed.plate}. Tap Smart Scan with AI for bilingual accuracy."
                                text.isNotBlank() ->
                                    "Offline scan done. Tap Smart Scan with AI for deeper extraction."
                                else ->
                                    "No text found offline. Try Smart Scan with AI or enter manually."
                            }
                        )
                    } else {
                        currentForm.copy(
                            name = if (currentForm.name.isBlank()) parsed.nameCandidate else currentForm.name,
                            docNumber = parsed.docNumber.ifBlank { currentForm.docNumber },
                            trn = parsed.trn.ifBlank { currentForm.trn },
                            accountDetails = parsed.iban.ifBlank { currentForm.accountDetails },
                            issueDate = parsed.issueDate.ifBlank { currentForm.issueDate },
                            expiryDate = parsed.expiryDate.ifBlank { currentForm.expiryDate },
                            isScanning = false,
                            ocrStatusMessage = if (text.isNotBlank()) {
                                "Offline scan complete. Verify fields or tap Smart Scan with AI."
                            } else {
                                "No text found offline. Try Smart Scan with AI or enter manually."
                            }
                        )
                    }
                }.onFailure { err ->
                    _uploadForm.update {
                        it.copy(
                            isScanning = false,
                            ocrStatusMessage = "Offline scan unavailable (${err.message ?: "error"}). Try Smart Scan with AI."
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == ocrJobToken) {
                    _uploadForm.update {
                        it.copy(isScanning = false, ocrStatusMessage = "Could not load file: ${e.message ?: "Error"}")
                    }
                }
            }
        }
    }

    fun smartScanWithAi() {
        val currentForm = _uploadForm.value
        val doc = currentForm.attachedDoc ?: run {
            emitToast("Attach an image or PDF first")
            return
        }
        val token = ++ocrJobToken
        viewModelScope.launch {
            _uploadForm.update {
                it.copy(isScanning = true, ocrStatusMessage = "Analyzing document with Gemini AI…")
            }
            try {
                val extracted = aiService.extractDocumentFields(doc, currentForm.tab)
                if (token != ocrJobToken) return@launch

                val suppliers = uiState.value.records.filter { it.tab == RecordTab.SUPPLIERS }
                val matchedSupplierId = if (currentForm.tab == RecordTab.VEHICLES && extracted.ownerName.isNotBlank()) {
                    val target = extracted.ownerName.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
                    suppliers.firstOrNull { sup ->
                        val norm = sup.name.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
                        norm.length >= 4 && (target.contains(norm.take(10)) || norm.contains(target.take(10)))
                    }?.id.orEmpty()
                } else ""

                _uploadForm.update { form ->
                    form.copy(
                        name = extracted.name.ifBlank { form.name },
                        docNumber = extracted.docNumber.ifBlank { form.docNumber },
                        phone = extracted.phone.ifBlank { form.phone },
                        trn = extracted.trn.ifBlank { form.trn },
                        accountDetails = extracted.accountDetails.ifBlank { form.accountDetails },
                        location = extracted.location.ifBlank { form.location },
                        issueDate = extracted.issueDate.ifBlank { form.issueDate },
                        expiryDate = extracted.expiryDate.ifBlank { form.expiryDate },
                        vatExpiryDate = extracted.vatExpiryDate.ifBlank { form.vatExpiryDate },
                        ownerId = matchedSupplierId.ifBlank { form.ownerId },
                        isScanning = false,
                        ocrStatusMessage = "AI Scan: ${extracted.summary.ifBlank { "Fields extracted — please verify before saving." }}"
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI document scan timed out", e)
                if (token == ocrJobToken) {
                    _uploadForm.update {
                        it.copy(isScanning = false, ocrStatusMessage = "AI scan timed out. Please try again.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI document scan failed", e)
                if (token == ocrJobToken) {
                    _uploadForm.update {
                        it.copy(
                            isScanning = false,
                            ocrStatusMessage = "AI scan error: ${e.localizedMessage ?: "Failed to analyze document."}"
                        )
                    }
                }
            }
        }
    }

    fun clearAttachment() {
        ocrJobToken++
        clearTempAttachment()
        _uploadForm.update { it.copy(attachedDoc = null, isScanning = false, ocrStatusMessage = "") }
    }

    private fun clearTempAttachment() {
        repository.documentStore.deleteTempIfNeeded(_uploadForm.value.attachedDoc?.filePath)
    }

    fun saveUploadedRecord() {
        val form = _uploadForm.value
        val cleanName = form.name.trim()
        val cleanExpiry = form.expiryDate.trim()
        if (cleanName.isEmpty() || cleanExpiry.isEmpty()) {
            _uploadForm.update { it.copy(nameError = cleanName.isEmpty(), expiryError = cleanExpiry.isEmpty()) }
            emitToast("Name / Plate and Expiry Date are required")
            return
        }

        val isNew = form.editingRecordId == null
        val targetTab = form.tab
        val suppliers = uiState.value.records.filter { it.tab == RecordTab.SUPPLIERS }
        val owner = if (targetTab == RecordTab.VEHICLES) {
            suppliers.firstOrNull { it.id == form.ownerId }
        } else null

        val recordId = form.editingRecordId ?: "${targetTab.idPrefix}_${System.currentTimeMillis()}"
        val record = FleetRecord(
            id = recordId,
            tab = targetTab,
            type = if (targetTab == RecordTab.SUPPLIERS) form.supplierType.value else "",
            name = cleanName,
            docNumber = form.docNumber.trim(),
            phone = if (targetTab == RecordTab.DRIVERS || targetTab == RecordTab.SUPPLIERS) form.phone.trim() else "",
            whatsapp = if (targetTab == RecordTab.DRIVERS) form.whatsapp.trim().ifBlank { form.phone.trim() } else "",
            ownerId = if (targetTab == RecordTab.VEHICLES) form.ownerId else "",
            ownerName = if (targetTab == RecordTab.VEHICLES) (owner?.name ?: "Own Fleet") else "",
            trn = if (targetTab == RecordTab.SUPPLIERS && form.supplierType == SupplierType.COMPANY) form.trn.trim() else "",
            accountDetails = if (targetTab == RecordTab.SUPPLIERS) form.accountDetails.trim() else "",
            location = if (targetTab == RecordTab.SUPPLIERS) form.location.trim() else "",
            issueDate = form.issueDate.trim(),
            expiryDate = cleanExpiry,
            vatExpiryDate = if (targetTab == RecordTab.SUPPLIERS && form.supplierType == SupplierType.COMPANY) form.vatExpiryDate.trim() else ""
        )

        viewModelScope.launch {
            val saved = repository.saveRecord(record, form.attachedDoc)
            _uploadForm.value = UploadFormState(tab = targetTab)
            navigateToRecordTab(targetTab)

            val cloudRes = firestoreRepository.upsertRecord(saved, isNew = isNew)
            if (cloudRes.isSuccess) {
                repository.addLog("Firestore synced: ${saved.tab.key}/${saved.id}")
                emitToast("Saved & synced to Firestore")
            } else {
                val errMsg = cloudRes.exceptionOrNull()?.localizedMessage ?: "Cloud sync pending"
                repository.addLog("Firestore write failed: $errMsg", isError = true)
                emitToast("Saved locally (Firestore: $errMsg)")
            }
            processSheetsQueue()
        }
    }

    fun toggleDuty(record: FleetRecord) {
        viewModelScope.launch {
            val updated = repository.toggleDuty(record.id)
            if (updated != null) {
                val cloudRes = firestoreRepository.updateDuty(updated.id, updated.dutyStart, updated.dutyStop)
                if (cloudRes.isFailure) {
                    repository.addLog("Firestore duty sync error: ${cloudRes.exceptionOrNull()?.message}", isError = true)
                }
                emitToast(
                    if (updated.isOnDuty) "Duty started for ${updated.name}"
                    else "Duty stopped for ${updated.name}"
                )
                processSheetsQueue()
            }
        }
    }

    fun requestDelete(record: FleetRecord) {
        _pendingDelete.value = record
    }

    fun cancelDelete() {
        _pendingDelete.value = null
    }

    fun confirmDelete() {
        val target = _pendingDelete.value ?: return
        _pendingDelete.value = null
        viewModelScope.launch {
            repository.deleteRecord(target.id)
            val cloudRes = firestoreRepository.deleteRecord(target.id)
            if (cloudRes.isSuccess) {
                repository.addLog("Firestore deleted: ${target.tab.key}/${target.id}")
            } else {
                repository.addLog("Firestore delete error: ${cloudRes.exceptionOrNull()?.message}", isError = true)
            }
            emitToast("Record deleted")
            processSheetsQueue()
        }
    }

    fun sendAssistantMessage(userPrompt: String) {
        val clean = userPrompt.trim()
        if (clean.isEmpty()) return

        val userMsg = AssistantMessage(
            id = "u_${System.currentTimeMillis()}",
            isUser = true,
            text = clean
        )
        _assistantMessages.update { it + userMsg }
        _assistantState.value = AssistantUiState.Loading

        viewModelScope.launch {
            try {
                val reply = aiService.streamAssistantReply(
                    history = aiChatHistory.toList(),
                    userMessage = clean,
                    fleetRecords = uiState.value.records,
                    onChunk = { partial ->
                        _assistantState.value = AssistantUiState.Streaming(partial)
                    }
                )
                if (reply.isNotBlank()) {
                    aiChatHistory.add(content("user") { text(clean) })
                    aiChatHistory.add(content("model") { text(reply) })
                    _assistantMessages.update {
                        it + AssistantMessage(
                            id = "a_${System.currentTimeMillis()}",
                            isUser = false,
                            text = reply
                        )
                    }
                    _assistantState.value = AssistantUiState.Idle
                } else {
                    val msg = "Assistant returned an empty response."
                    _assistantMessages.update {
                        it + AssistantMessage(id = "e_${System.currentTimeMillis()}", isUser = false, text = msg, isError = true)
                    }
                    _assistantState.value = AssistantUiState.Error(msg)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Assistant timed out", e)
                val msg = "AI request timed out. Please try again."
                _assistantMessages.update {
                    it + AssistantMessage(id = "e_${System.currentTimeMillis()}", isUser = false, text = msg, isError = true)
                }
                _assistantState.value = AssistantUiState.Error(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Assistant generation failed", e)
                val msg = e.localizedMessage ?: "AI request failed."
                _assistantMessages.update {
                    it + AssistantMessage(id = "e_${System.currentTimeMillis()}", isUser = false, text = msg, isError = true)
                }
                _assistantState.value = AssistantUiState.Error(msg)
            }
        }
    }

    fun clearAssistantChat() {
        aiChatHistory.clear()
        _assistantMessages.value = emptyList()
        _assistantState.value = AssistantUiState.Idle
    }

    fun openSettings() {
        _testFeedback.value = null
        _showSettings.value = true
    }

    fun closeSettings() {
        _showSettings.value = false
    }

    fun testConnection(url: String) {
        viewModelScope.launch {
            _isTesting.value = true
            _testFeedback.value = null
            val result = repository.testConnection(url)
            _isTesting.value = false
            _testFeedback.value = result.fold(
                onSuccess = { "Connected: $it" },
                onFailure = { "Error: ${it.message ?: "Connection failed"}" }
            )
        }
    }

    fun saveCloudSettings(url: String, secret: String) {
        val cleanUrl = url.trim()
        val cleanSecret = secret.trim()
        if (cleanUrl.isNotEmpty() && !cleanUrl.startsWith("https://")) {
            _testFeedback.value = "Web App URL must start with https://"
            return
        }
        if (cleanUrl.isNotEmpty() && cleanSecret.isEmpty()) {
            _testFeedback.value = "Sync secret is required when a Web App URL is set"
            return
        }
        viewModelScope.launch {
            repository.saveCloudSettings(cleanUrl, cleanSecret)
            _showSettings.value = false
            emitToast("Cloud settings saved")
            autoSyncSheets()
        }
    }

    fun retrySyncNow() {
        viewModelScope.launch {
            if (!repository.cloudPrefs.getSnapshot().isConfigured) {
                emitToast("Configure Google Sheets URL in Settings")
                openSettings()
                return@launch
            }
            if (!_isOnline.value) {
                emitToast("Device is offline")
                return@launch
            }
            val ok = processSheetsQueue()
            emitToast(if (ok) "Sync complete" else "Some items will retry later")
        }
    }

    fun pullLatestFromSheet() {
        viewModelScope.launch {
            _isSyncing.value = true
            _syncStatusText.value = "Pulling…"
            val res = repository.pullFromCloud()
            _isSyncing.value = false
            _syncStatusText.value = null
            res.fold(
                onSuccess = { count -> emitToast("Up to date with Google Sheets ($count records)") },
                onFailure = { err -> emitToast("Pull failed: ${err.message ?: "Error"}") }
            )
        }
    }

    fun exportTabCsv(tab: RecordTab) {
        viewModelScope.launch {
            val csv = repository.buildCsvForTab(tab)
            val file = repository.documentStore.writeExportFile("${tab.key}.csv", csv)
            FleetActions.shareFile(app, file, "text/csv", "Export ${tab.label} CSV")
        }
    }

    fun exportAllCsv() {
        viewModelScope.launch {
            val csv = repository.buildAllCsvCombined()
            val file = repository.documentStore.writeExportFile("ava-fleet-all.csv", csv)
            FleetActions.shareFile(app, file, "text/csv", "Export Fleet CSV")
        }
    }

    suspend fun generateBackupJson(): String = repository.buildBackupJson()

    fun restoreBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Could not read JSON file")
                repository.restoreFromBackupJson(text).fold(
                    onSuccess = { count ->
                        emitToast("Backup restored ($count records)")
                        processSheetsQueue()
                    },
                    onFailure = { emitToast("Invalid JSON backup file") }
                )
            } catch (_: Exception) {
                emitToast("Could not read backup file")
            }
        }
    }

    private suspend fun processSheetsQueue(): Boolean {
        _isSyncing.value = true
        return try {
            repository.processSyncQueue { text -> _syncStatusText.value = text }
        } finally {
            _isSyncing.value = false
            _syncStatusText.value = null
        }
    }

    private suspend fun autoSyncSheets() {
        if (!_isOnline.value || !repository.cloudPrefs.getSnapshot().isConfigured) return
        processSheetsQueue()
        repository.pullFromCloud()
    }

    private fun emitToast(msg: String) {
        _toastEvents.tryEmit(msg)
    }
}
