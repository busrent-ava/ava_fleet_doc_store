package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ExpiryBucket
import com.example.data.model.ExpiryFilter
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.example.ui.components.DutyBadge
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExpiryBadge
import com.example.ui.components.ExpiryFilterChipsRow
import com.example.ui.components.InfoBadge
import com.example.ui.components.MetaDataRow
import com.example.ui.components.SearchBarField
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusExpiredFg
import com.example.ui.theme.StatusValidFg
import com.example.ui.theme.StatusWhatsApp
import com.example.util.FleetActions
import java.util.Locale

@Composable
fun RecordListScreen(
    tab: RecordTab,
    allRecords: List<FleetRecord>,
    onToggleDuty: (FleetRecord) -> Unit,
    onEdit: (FleetRecord) -> Unit,
    onDeleteRequest: (FleetRecord) -> Unit,
    onExportCsv: (RecordTab) -> Unit,
    onScanAdd: (RecordTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember(tab) { mutableStateOf("") }
    var expiryFilter by remember(tab) { mutableStateOf(ExpiryFilter.ALL) }
    var supplierTypeFilter by remember(tab) { mutableStateOf("all") }

    val tabRecords = remember(allRecords, tab) {
        allRecords.filter { it.tab == tab }
    }

    val busCountBySupplierId = remember(allRecords) {
        allRecords
            .filter { it.tab == RecordTab.VEHICLES && it.ownerId.isNotBlank() }
            .groupingBy { it.ownerId }
            .eachCount()
    }

    val filteredRecords = remember(tabRecords, searchQuery, expiryFilter, supplierTypeFilter) {
        val q = searchQuery.trim().lowercase(Locale.US)
        tabRecords.filter { rec ->
            if (tab == RecordTab.SUPPLIERS && supplierTypeFilter != "all" &&
                !rec.type.equals(supplierTypeFilter, ignoreCase = true)
            ) {
                return@filter false
            }
            if (tab != RecordTab.SUPPLIERS && tab != RecordTab.PERMITS && expiryFilter != ExpiryFilter.ALL) {
                val bucket = rec.expiryStatus.bucket
                val matches = when (expiryFilter) {
                    ExpiryFilter.EXPIRED -> bucket == ExpiryBucket.EXPIRED
                    ExpiryFilter.CRITICAL -> bucket == ExpiryBucket.CRITICAL
                    ExpiryFilter.WARNING -> bucket == ExpiryBucket.WARNING
                    ExpiryFilter.VALID -> bucket == ExpiryBucket.VALID
                    ExpiryFilter.ALL -> true
                }
                if (!matches) return@filter false
            }
            if (q.isEmpty()) true else {
                listOf(
                    rec.name, rec.docNumber, rec.phone, rec.whatsapp,
                    rec.ownerName, rec.trn, rec.location, rec.accountDetails
                ).joinToString(" ").lowercase(Locale.US).contains(q)
            }
        }
    }

    val searchPlaceholder = when (tab) {
        RecordTab.DRIVERS -> "Search name, ID, phone…"
        RecordTab.VEHICLES -> "Search plate, TC#, owner…"
        RecordTab.PERMITS -> "Search permit, doc#…"
        RecordTab.SUPPLIERS -> "Search supplier, TRN, phone…"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 840.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${tab.label} (${filteredRecords.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    OutlinedButton(
                        onClick = { onExportCsv(tab) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("export_csv_${tab.key}")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_export_csv))
                    }
                }

                SearchBarField(
                    query = searchQuery,
                    placeholder = searchPlaceholder,
                    onQueryChange = { searchQuery = it },
                    testTag = "search_${tab.key}"
                )

                when (tab) {
                    RecordTab.DRIVERS, RecordTab.VEHICLES -> {
                        ExpiryFilterChipsRow(
                            selectedFilter = expiryFilter,
                            onSelect = { expiryFilter = it }
                        )
                    }
                    RecordTab.SUPPLIERS -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("all" to "All Types", "Person" to "Person", "Company" to "Company").forEach { (key, label) ->
                                FilterChip(
                                    selected = supplierTypeFilter == key,
                                    onClick = { supplierTypeFilter = key },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("supplier_filter_${key.lowercase(Locale.US)}")
                                )
                            }
                        }
                    }
                    RecordTab.PERMITS -> Unit
                }
            }
        }

        if (filteredRecords.isEmpty()) {
            item(key = "empty") {
                val (icon, emptyText) = when (tab) {
                    RecordTab.DRIVERS -> Icons.Rounded.Badge to stringResource(R.string.empty_drivers)
                    RecordTab.VEHICLES -> Icons.Rounded.DirectionsBus to stringResource(R.string.empty_vehicles)
                    RecordTab.PERMITS -> Icons.Rounded.Description to stringResource(R.string.empty_permits)
                    RecordTab.SUPPLIERS -> Icons.Rounded.Business to stringResource(R.string.empty_suppliers)
                }
                EmptyStateCard(
                    icon = icon,
                    title = if (tabRecords.isEmpty()) "No ${tab.label} Yet" else "No Matches Found",
                    subtitle = if (tabRecords.isEmpty()) emptyText else "Try adjusting your search or filter.",
                    actionLabel = if (tabRecords.isEmpty()) "Add ${tab.singularLabel}" else null,
                    onAction = if (tabRecords.isEmpty()) { { onScanAdd(tab) } } else null
                )
            }
        } else {
            items(filteredRecords, key = { it.id }) { record ->
                RecordDetailCard(
                    record = record,
                    busCount = busCountBySupplierId[record.id] ?: 0,
                    onToggleDuty = { onToggleDuty(record) },
                    onEdit = { onEdit(record) },
                    onDelete = { onDeleteRequest(record) },
                    onViewFile = { FleetActions.viewRecordFile(context, record) },
                    onDial = { FleetActions.dialPhone(context, record.phone) },
                    onWhatsApp = {
                        FleetActions.openWhatsApp(context, record.whatsapp.ifBlank { record.phone })
                    }
                )
            }
        }
    }
}

@Composable
private fun RecordDetailCard(
    record: FleetRecord,
    busCount: Int,
    onToggleDuty: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onViewFile: () -> Unit,
    onDial: () -> Unit,
    onWhatsApp: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("record_card_${record.id}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top badges row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (record.tab) {
                        RecordTab.DRIVERS -> DutyBadge(record.isOnDuty)
                        RecordTab.VEHICLES -> {
                            InfoBadge(record.ownerName.ifBlank { "Own Fleet" })
                            DutyBadge(record.isOnDuty)
                        }
                        RecordTab.SUPPLIERS -> {
                            InfoBadge(record.type.ifBlank { "Person" })
                            InfoBadge("$busCount Bus${if (busCount == 1) "" else "es"}")
                        }
                        RecordTab.PERMITS -> InfoBadge("Permit")
                    }
                }
                Icon(
                    imageVector = if (record.synced) Icons.Rounded.CloudDone else Icons.Rounded.CloudQueue,
                    contentDescription = if (record.synced) "Synced" else "Local / Pending sync",
                    tint = if (record.synced) StatusValidFg else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Title + Doc #
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = record.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (record.tab == RecordTab.VEHICLES) JetBrainsMonoFamily else null
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (record.docNumber.isNotBlank()) {
                    Text(
                        text = if (record.tab == RecordTab.VEHICLES) "Plate / TC: ${record.docNumber}" else record.docNumber,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Type-specific metadata
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (record.tab == RecordTab.SUPPLIERS && record.trn.isNotBlank()) {
                    MetaDataRow(Icons.Rounded.ReceiptLong, "TRN", record.trn, monospace = true)
                }
                if (record.phone.isNotBlank()) {
                    MetaDataRow(
                        icon = Icons.Rounded.Phone,
                        label = "Phone",
                        value = record.phone,
                        monospace = true,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = onDial
                    )
                }
                if (record.tab == RecordTab.DRIVERS && record.whatsapp.isNotBlank()) {
                    MetaDataRow(
                        icon = Icons.Rounded.Chat,
                        label = "WhatsApp",
                        value = record.whatsapp,
                        monospace = true,
                        accentColor = StatusWhatsApp,
                        onClick = onWhatsApp
                    )
                }
                if (record.tab == RecordTab.SUPPLIERS && record.accountDetails.isNotBlank()) {
                    MetaDataRow(Icons.Rounded.AccountBalance, "Account", record.accountDetails, monospace = true)
                }
                if (record.tab == RecordTab.SUPPLIERS && record.location.isNotBlank()) {
                    MetaDataRow(Icons.Rounded.LocationOn, "Location", record.location)
                }
                if (record.issueDate.isNotBlank()) {
                    MetaDataRow(Icons.Rounded.DateRange, "Issued", record.issueDate, monospace = true)
                }
                if (record.tab == RecordTab.SUPPLIERS && record.vatExpiryDate.isNotBlank()) {
                    MetaDataRow(Icons.Rounded.DateRange, "VAT Exp", record.vatExpiryDate, monospace = true)
                }
            }

            // Expiry row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (record.expiryDate.isNotBlank()) "Exp: ${record.expiryDate}" else "No expiry date",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                ExpiryBadge(record.expiryStatus)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Actions row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (record.tab == RecordTab.DRIVERS || record.tab == RecordTab.VEHICLES) {
                    TextButton(
                        onClick = onToggleDuty,
                        modifier = Modifier.testTag("toggle_duty_${record.id}")
                    ) {
                        Icon(
                            imageVector = if (record.isOnDuty) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (record.isOnDuty) stringResource(R.string.action_stop_duty)
                            else stringResource(R.string.action_start_duty)
                        )
                    }
                }
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("edit_record_${record.id}")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_edit_renew))
                }
                if (record.hasAttachedFile) {
                    TextButton(
                        onClick = onViewFile,
                        colors = ButtonDefaults.textButtonColors(contentColor = StatusWhatsApp),
                        modifier = Modifier.testTag("view_file_${record.id}")
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_view_file))
                    }
                }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = StatusExpiredFg),
                    modifier = Modifier.testTag("delete_record_${record.id}")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_delete))
                }
            }
        }
    }
}
