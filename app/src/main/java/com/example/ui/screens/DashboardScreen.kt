package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ExpiryBadge
import com.example.ui.components.InfoBadge
import com.example.ui.components.KpiCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusCriticalFg
import com.example.ui.theme.StatusExpiredBgDark
import com.example.ui.theme.StatusExpiredBgLight
import com.example.ui.theme.StatusExpiredFg
import com.example.ui.theme.StatusWarningFg
import com.example.ui.theme.StatusWhatsApp
import com.example.util.FleetActions

@Composable
fun DashboardScreen(
    records: List<FleetRecord>,
    onNavigateTab: (RecordTab) -> Unit,
    onEditRecord: (FleetRecord) -> Unit,
    onExportAllCsv: () -> Unit,
    onScanNew: () -> Unit,
    onOpenAssistant: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    val counts = remember(records) {
        val drivers = records.count { it.tab == RecordTab.DRIVERS }
        val vehicles = records.count { it.tab == RecordTab.VEHICLES }
        val permits = records.count { it.tab == RecordTab.PERMITS }
        val suppliers = records.count { it.tab == RecordTab.SUPPLIERS }
        val expired = records.count { it.expiryStatus.bucket == ExpiryBucket.EXPIRED }
        val critical = records.count { it.expiryStatus.bucket == ExpiryBucket.CRITICAL }
        val warning = records.count { it.expiryStatus.bucket == ExpiryBucket.WARNING }
        DashboardCounts(drivers, vehicles, permits, suppliers, expired, critical, warning)
    }

    val renewalQueue = remember(records) {
        records
            .filter { it.expiryStatus.bucket != ExpiryBucket.VALID }
            .sortedBy { it.expiryStatus.daysRemaining }
            .take(40)
    }

    val hasAlerts = counts.expired > 0 || counts.critical > 0 || counts.warning > 0

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 840.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (hasAlerts) {
            item(key = "alert_banner") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDark) StatusExpiredBgDark else StatusExpiredBgLight,
                    border = BorderStroke(1.dp, StatusExpiredFg.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_alert_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = StatusExpiredFg,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Attention: ${counts.expired} expired, ${counts.critical} due ≤30d, ${counts.warning} due ≤90d.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isDark) StatusExpiredFg.copy(alpha = 0.95f) else StatusExpiredFg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item(key = "ai_assistant_card") {
            Surface(
                onClick = onOpenAssistant,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_ai_assistant_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Fleet AI Assistant",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Renewal briefings & bilingual WhatsApp reminder drafts",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        // KPI Grid - 2 columns
        item(key = "kpi_row_1") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiCard(
                    label = stringResource(R.string.tab_drivers),
                    value = counts.drivers,
                    accentColor = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.Badge,
                    onClick = { onNavigateTab(RecordTab.DRIVERS) },
                    modifier = Modifier.weight(1f).testTag("kpi_drivers")
                )
                KpiCard(
                    label = stringResource(R.string.tab_vehicles),
                    value = counts.vehicles,
                    accentColor = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.DirectionsBus,
                    onClick = { onNavigateTab(RecordTab.VEHICLES) },
                    modifier = Modifier.weight(1f).testTag("kpi_vehicles")
                )
            }
        }

        item(key = "kpi_row_2") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiCard(
                    label = stringResource(R.string.tab_permits),
                    value = counts.permits,
                    accentColor = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.Description,
                    onClick = { onNavigateTab(RecordTab.PERMITS) },
                    modifier = Modifier.weight(1f).testTag("kpi_permits")
                )
                KpiCard(
                    label = stringResource(R.string.tab_suppliers),
                    value = counts.suppliers,
                    accentColor = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.Business,
                    onClick = { onNavigateTab(RecordTab.SUPPLIERS) },
                    modifier = Modifier.weight(1f).testTag("kpi_suppliers")
                )
            }
        }

        item(key = "kpi_row_3") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiCard(
                    label = "Expired",
                    value = counts.expired,
                    accentColor = StatusExpiredFg,
                    icon = Icons.Rounded.EventBusy,
                    modifier = Modifier.weight(1f).testTag("kpi_expired")
                )
                KpiCard(
                    label = "Due ≤30d",
                    value = counts.critical,
                    accentColor = StatusCriticalFg,
                    icon = Icons.Rounded.ErrorOutline,
                    modifier = Modifier.weight(1f).testTag("kpi_critical")
                )
                KpiCard(
                    label = "Due ≤90d",
                    value = counts.warning,
                    accentColor = StatusWarningFg,
                    icon = Icons.Rounded.Schedule,
                    modifier = Modifier.weight(1f).testTag("kpi_warning")
                )
            }
        }

        // Renewal Queue Header
        item(key = "renewal_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Upcoming Expirations",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                OutlinedButton(
                    onClick = onExportAllCsv,
                    modifier = Modifier.testTag("export_all_csv_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_export_all_csv))
                }
            }
        }

        if (renewalQueue.isEmpty()) {
            item(key = "renewal_empty") {
                EmptyStateCard(
                    icon = Icons.Rounded.CheckCircleOutline,
                    title = if (records.isEmpty()) "Ready to Track Your Fleet" else "All Documents Valid",
                    subtitle = if (records.isEmpty()) {
                        "Scan a Mulkiya, Emirates ID, trade license, or permit to start tracking expiry dates offline."
                    } else {
                        stringResource(R.string.empty_renewals)
                    },
                    actionLabel = if (records.isEmpty()) stringResource(R.string.action_scan_add) else null,
                    onAction = if (records.isEmpty()) onScanNew else null
                )
            }
        } else {
            items(renewalQueue, key = { "renewal_${it.id}" }) { record ->
                RenewalQueueCard(
                    record = record,
                    onWhatsApp = {
                        val targetPhone = record.whatsapp.ifBlank { record.phone }
                        FleetActions.openWhatsApp(
                            context,
                            targetPhone,
                            FleetActions.buildRenewalReminderMessage(record)
                        )
                    },
                    onEdit = { onEditRecord(record) }
                )
            }
        }
    }
}

@Composable
private fun RenewalQueueCard(
    record: FleetRecord,
    onWhatsApp: () -> Unit,
    onEdit: () -> Unit
) {
    val hasPhone = record.whatsapp.isNotBlank() || record.phone.isNotBlank()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("renewal_card_${record.id}"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                InfoBadge(record.tab.singularLabel)
                ExpiryBadge(record.expiryStatus)
            }
            Text(
                text = record.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (record.docNumber.isNotBlank()) "Doc: ${record.docNumber}" else "No Doc #",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Exp ${record.expiryDate}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasPhone) {
                    TextButton(
                        onClick = onWhatsApp,
                        colors = ButtonDefaults.textButtonColors(contentColor = StatusWhatsApp),
                        modifier = Modifier.testTag("whatsapp_reminder_${record.id}")
                    ) {
                        Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_whatsapp))
                    }
                }
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("renew_edit_${record.id}")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_edit_renew))
                }
            }
        }
    }
}

private data class DashboardCounts(
    val drivers: Int,
    val vehicles: Int,
    val permits: Int,
    val suppliers: Int,
    val expired: Int,
    val critical: Int,
    val warning: Int
)
