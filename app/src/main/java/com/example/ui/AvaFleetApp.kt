package com.example.ui

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.model.AppDestination
import com.example.data.model.RecordTab
import com.example.firebase.signOutUser
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.NetworkHeaderPill
import com.example.ui.components.StatusPill
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CloudSettingsSheet
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.RecordListScreen
import com.example.ui.screens.SyncLogScreen
import com.example.ui.screens.UploadOcrScreen
import com.example.ui.theme.AvaCobaltHover
import com.example.ui.theme.AvaNavyDark
import com.example.ui.theme.AvaRoyalBlue
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

private data class NavTabItem(
    val destination: AppDestination,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val primaryTabs = listOf(
    NavTabItem(AppDestination.Dashboard, "Home", Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    NavTabItem(AppDestination.Drivers, "Drivers", Icons.Rounded.Badge, Icons.Outlined.Badge, "nav_drivers"),
    NavTabItem(AppDestination.Vehicles, "Vehicles", Icons.Rounded.DirectionsBus, Icons.Outlined.DirectionsBus, "nav_vehicles"),
    NavTabItem(AppDestination.Permits, "Permits", Icons.Rounded.Description, Icons.Outlined.Description, "nav_permits"),
    NavTabItem(AppDestination.Suppliers, "Suppliers", Icons.Rounded.Business, Icons.Outlined.Business, "nav_suppliers")
)

@Composable
fun AvaFleetApp() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedAvaFleetApp(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun AuthenticatedAvaFleetApp(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: AvaFleetViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            addInitializer(AvaFleetViewModel::class) {
                AvaFleetViewModel(app = application, currentUserId = currentUserId)
            }
        }
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                try {
                    val json = viewModel.generateBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    snackbarHostState.showSnackbar("JSON backup saved")
                } catch (_: Exception) {
                    snackbarHostState.showSnackbar("Could not save backup file")
                }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.restoreBackupFromUri(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(state.cloudError) {
        val err = state.cloudError
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar("Cloud sync error: $err")
        }
    }

    val showPrimaryChrome = state.destination !is AppDestination.Upload &&
        state.destination !is AppDestination.SyncLog &&
        state.destination !is AppDestination.Assistant

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                )
            },
            topBar = {
                FleetHeaderBar(
                    isOnline = state.isOnline,
                    isConfigured = state.cloudConfig.isConfigured,
                    pendingCount = state.syncProgress.pendingCount,
                    syncStatusText = state.syncProgress.statusText,
                    onOpenAssistant = viewModel::openAssistant,
                    onOpenSyncLog = viewModel::openSyncLog,
                    onOpenSettings = viewModel::openSettings
                )
            },
            floatingActionButton = {
                if (showPrimaryChrome) {
                    ExtendedFloatingActionButton(
                        onClick = { viewModel.openNewUpload() },
                        icon = { Icon(Icons.Rounded.DocumentScanner, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_scan_add)) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .then(
                                if (isWideScreen) Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                                else Modifier
                            )
                            .testTag("fab_scan_add")
                    )
                }
            },
            bottomBar = {
                if (!isWideScreen && showPrimaryChrome) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        primaryTabs.forEach { item ->
                            val selected = state.destination == item.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateToPrimary(item.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen && showPrimaryChrome) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Spacer(Modifier.size(8.dp))
                        primaryTabs.forEach { item ->
                            val selected = state.destination == item.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateToPrimary(item.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label, maxLines = 1) },
                                modifier = Modifier.testTag("${item.testTag}_rail")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(
                            if (!showPrimaryChrome || isWideScreen) {
                                Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                            } else Modifier
                        ),
                    contentAlignment = Alignment.TopCenter
                ) {
                    AnimatedContent(
                        targetState = state.destination,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "destination_transition"
                    ) { dest ->
                        when (dest) {
                            AppDestination.Dashboard -> DashboardScreen(
                                records = state.records,
                                onNavigateTab = viewModel::navigateToRecordTab,
                                onEditRecord = viewModel::openEditRecord,
                                onExportAllCsv = viewModel::exportAllCsv,
                                onScanNew = { viewModel.openNewUpload() },
                                onOpenAssistant = viewModel::openAssistant
                            )
                            AppDestination.Drivers -> RecordListScreen(
                                tab = RecordTab.DRIVERS,
                                allRecords = state.records,
                                onToggleDuty = viewModel::toggleDuty,
                                onEdit = viewModel::openEditRecord,
                                onDeleteRequest = viewModel::requestDelete,
                                onExportCsv = viewModel::exportTabCsv,
                                onScanAdd = viewModel::openNewUpload
                            )
                            AppDestination.Vehicles -> RecordListScreen(
                                tab = RecordTab.VEHICLES,
                                allRecords = state.records,
                                onToggleDuty = viewModel::toggleDuty,
                                onEdit = viewModel::openEditRecord,
                                onDeleteRequest = viewModel::requestDelete,
                                onExportCsv = viewModel::exportTabCsv,
                                onScanAdd = viewModel::openNewUpload
                            )
                            AppDestination.Permits -> RecordListScreen(
                                tab = RecordTab.PERMITS,
                                allRecords = state.records,
                                onToggleDuty = viewModel::toggleDuty,
                                onEdit = viewModel::openEditRecord,
                                onDeleteRequest = viewModel::requestDelete,
                                onExportCsv = viewModel::exportTabCsv,
                                onScanAdd = viewModel::openNewUpload
                            )
                            AppDestination.Suppliers -> RecordListScreen(
                                tab = RecordTab.SUPPLIERS,
                                allRecords = state.records,
                                onToggleDuty = viewModel::toggleDuty,
                                onEdit = viewModel::openEditRecord,
                                onDeleteRequest = viewModel::requestDelete,
                                onExportCsv = viewModel::exportTabCsv,
                                onScanAdd = viewModel::openNewUpload
                            )
                            AppDestination.SyncLog -> SyncLogScreen(
                                logs = state.syncLogs,
                                pendingCount = state.syncProgress.pendingCount,
                                lastSyncLabel = state.cloudConfig.lastSyncLabel,
                                onRetrySync = viewModel::retrySyncNow,
                                onBackupJson = { backupLauncher.launch("ava-fleet-backup.json") },
                                onRestoreJson = { restoreLauncher.launch(arrayOf("application/json", "text/plain")) },
                                onExportAllCsv = viewModel::exportAllCsv,
                                onOpenSettings = viewModel::openSettings,
                                onBack = viewModel::navigateBack
                            )
                            AppDestination.Assistant -> AiAssistantScreen(
                                messages = state.assistantMessages,
                                assistantState = state.assistantState,
                                recordCount = state.records.size,
                                onSendMessage = viewModel::sendAssistantMessage,
                                onClearChat = viewModel::clearAssistantChat,
                                onBack = viewModel::navigateBack
                            )
                            is AppDestination.Upload -> UploadOcrScreen(
                                form = state.uploadForm,
                                suppliers = state.records.filter { it.tab == RecordTab.SUPPLIERS },
                                onUpdateForm = viewModel::updateUploadForm,
                                onDocumentSelected = viewModel::onDocumentSelected,
                                onSmartScanWithAi = viewModel::smartScanWithAi,
                                onClearAttachment = viewModel::clearAttachment,
                                onCreateCameraFile = viewModel::createCameraFile,
                                onSave = viewModel::saveUploadedRecord,
                                onBack = viewModel::navigateBack
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showSettingsSheet) {
        CloudSettingsSheet(
            currentConfig = state.cloudConfig,
            userEmail = userEmail,
            isTestingConnection = state.isTestingConnection,
            testFeedback = state.testConnectionFeedback,
            onDismiss = viewModel::closeSettings,
            onTestConnection = viewModel::testConnection,
            onSaveAndSync = viewModel::saveCloudSettings,
            onPullLatest = viewModel::pullLatestFromSheet,
            onSignOut = {
                viewModel.closeSettings()
                signOutUser(credentialManager, coroutineScope)
            }
        )
    }

    state.pendingDeleteRecord?.let { target ->
        DeleteConfirmDialog(
            recordName = target.name,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete
        )
    }
}

@Composable
private fun FleetHeaderBar(
    isOnline: Boolean,
    isConfigured: Boolean,
    pendingCount: Int,
    syncStatusText: String?,
    onOpenAssistant: () -> Unit,
    onOpenSyncLog: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val syncLabel = when {
        !syncStatusText.isNullOrBlank() -> syncStatusText
        !isConfigured -> "Firestore Live"
        pendingCount > 0 -> "Sheets Pending ($pendingCount)"
        else -> "Synced"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(
                    colors = listOf(AvaNavyDark, Color(0xFF132245), AvaNavyDark)
                )
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = AvaRoyalBlue
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "AVA",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = Color.White
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "AI OCR • Firestore • Sheets & Drive",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenAssistant,
                        modifier = Modifier.testTag("header_ai_assistant_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "AI Assistant",
                            tint = Color(0xFF93C5FD)
                        )
                    }
                    IconButton(
                        onClick = onOpenSyncLog,
                        modifier = Modifier.testTag("header_sync_log_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = stringResource(R.string.action_sync_log),
                            tint = Color(0xFFE2E8F0)
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("header_cloud_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudQueue,
                            contentDescription = stringResource(R.string.action_cloud_settings),
                            tint = Color(0xFFE2E8F0)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NetworkHeaderPill(isOnline = isOnline)
                StatusPill(
                    label = syncLabel,
                    containerColor = AvaCobaltHover.copy(alpha = 0.25f),
                    contentColor = Color(0xFFDBEAFE),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenSyncLog)
                        .testTag("sync_status_badge")
                )
            }
        }
    }
}
