package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AttachedDocument
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.example.data.model.SupplierType
import com.example.ui.components.FleetDateField
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.util.FleetActions
import java.io.File

data class UploadFormState(
    val editingRecordId: String? = null,
    val tab: RecordTab = RecordTab.DRIVERS,
    val supplierType: SupplierType = SupplierType.PERSON,
    val name: String = "",
    val docNumber: String = "",
    val phone: String = "",
    val whatsapp: String = "",
    val ownerId: String = "",
    val trn: String = "",
    val accountDetails: String = "",
    val location: String = "",
    val issueDate: String = "",
    val expiryDate: String = "",
    val vatExpiryDate: String = "",
    val attachedDoc: AttachedDocument? = null,
    val isScanning: Boolean = false,
    val ocrStatusMessage: String = "",
    val nameError: Boolean = false,
    val expiryError: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadOcrScreen(
    form: UploadFormState,
    suppliers: List<FleetRecord>,
    onUpdateForm: (UploadFormState) -> Unit,
    onDocumentSelected: (Uri, String?) -> Unit,
    onSmartScanWithAi: () -> Unit,
    onClearAttachment: () -> Unit,
    onCreateCameraFile: () -> File,
    onSave: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isEditing = form.editingRecordId != null

    BackHandler(onBack = onBack)

    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    var supplierMenuExpanded by remember { mutableStateOf(false) }
    var ownerMenuExpanded by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onDocumentSelected(uri, null)
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onDocumentSelected(uri, "application/pdf")
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        if (success && file != null && file.exists()) {
            onDocumentSelected(Uri.fromFile(file), "image/jpeg")
        }
        pendingCameraFile = null
    }

    val borderDashColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Screen header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("upload_back_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isEditing) "Edit / Renew ${form.tab.singularLabel}" else "Upload & Auto-Scan (OCR)",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (isEditing) "Attach a file only if replacing the document." else "Runs privately on-device — works offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Record Type + Supplier Type selectors
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ExposedDropdownMenuBox(
                    expanded = typeMenuExpanded && !isEditing,
                    onExpandedChange = { if (!isEditing) typeMenuExpanded = !typeMenuExpanded }
                ) {
                    OutlinedTextField(
                        value = form.tab.singularLabel,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isEditing,
                        label = { Text("Record Type") },
                        trailingIcon = {
                            if (!isEditing) ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeMenuExpanded)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .testTag("upload_record_type_dropdown"),
                        shape = RoundedCornerShape(10.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = typeMenuExpanded && !isEditing,
                        onDismissRequest = { typeMenuExpanded = false }
                    ) {
                        RecordTab.entries.forEach { tab ->
                            DropdownMenuItem(
                                text = { Text(tab.singularLabel) },
                                onClick = {
                                    onUpdateForm(form.copy(tab = tab))
                                    typeMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                if (form.tab == RecordTab.SUPPLIERS) {
                    ExposedDropdownMenuBox(
                        expanded = supplierMenuExpanded,
                        onExpandedChange = { supplierMenuExpanded = !supplierMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = form.supplierType.label,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Supplier Type") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = supplierMenuExpanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .testTag("upload_supplier_type_dropdown"),
                            shape = RoundedCornerShape(10.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = supplierMenuExpanded,
                            onDismissRequest = { supplierMenuExpanded = false }
                        ) {
                            SupplierType.entries.forEach { st ->
                                DropdownMenuItem(
                                    text = { Text(st.label) },
                                    onClick = {
                                        onUpdateForm(form.copy(supplierType = st))
                                        supplierMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // OCR Dropzone Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .drawBehind {
                    drawRoundRect(
                        color = borderDashColor,
                        cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                        )
                    )
                }
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = stringResource(R.string.ocr_dropzone_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.ocr_dropzone_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("pick_image_button"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.ocr_pick_image), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                pdfPickerLauncher.launch(arrayOf("application/pdf"))
                            },
                            modifier = Modifier.weight(1f).testTag("pick_pdf_button"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.ocr_pick_pdf), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val file = onCreateCameraFile()
                                pendingCameraFile = file
                                val uri = FleetActions.createCameraUri(context, file)
                                cameraLauncher.launch(uri)
                            },
                            modifier = Modifier.weight(1f).testTag("take_photo_button"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Photo", maxLines = 1)
                        }
                    }

                    if (form.attachedDoc != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!form.attachedDoc.isPdf) {
                                    AsyncImage(
                                        model = File(form.attachedDoc.filePath),
                                        contentDescription = "Attached document preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = "PDF document",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = form.attachedDoc.fileName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1
                                    )
                                    Text(
                                        text = if (form.attachedDoc.isPdf) "PDF Document" else "Image Attachment",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onClearAttachment,
                                    modifier = Modifier.testTag("clear_attachment_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove attachment")
                                }
                            }
                        }
                        if (!form.isScanning) {
                            Button(
                                onClick = onSmartScanWithAi,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("smart_scan_ai_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Smart Scan with AI (EN / AR)")
                            }
                        }
                    }

                    if (form.isScanning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    if (form.ocrStatusMessage.isNotBlank()) {
                        Text(
                            text = form.ocrStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ocr_status_text")
                        )
                    }
                }
            }
        }

        // Dynamic Fields Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val nameLabel = if (form.tab == RecordTab.VEHICLES) "Traffic Plate No. *" else "Name / Title *"
                val docLabel = when (form.tab) {
                    RecordTab.VEHICLES -> "Traffic Plate / T.C. No."
                    RecordTab.SUPPLIERS -> if (form.supplierType == SupplierType.COMPANY) "Trade License Number" else "Emirates ID Number"
                    else -> "Document / ID Number"
                }

                OutlinedTextField(
                    value = form.name,
                    onValueChange = { onUpdateForm(form.copy(name = it, nameError = false)) },
                    label = { Text(nameLabel) },
                    placeholder = { Text(if (form.tab == RecordTab.VEHICLES) "e.g. BB/85990" else "e.g. Full name or title") },
                    isError = form.nameError,
                    supportingText = if (form.nameError) { { Text("Required field") } } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("input_name")
                )

                OutlinedTextField(
                    value = form.docNumber,
                    onValueChange = { onUpdateForm(form.copy(docNumber = it)) },
                    label = { Text(docLabel) },
                    placeholder = { Text("784-1988-1234567-1", fontFamily = JetBrainsMonoFamily) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFamily),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("input_doc_number")
                )

                if (form.tab == RecordTab.DRIVERS || form.tab == RecordTab.SUPPLIERS) {
                    OutlinedTextField(
                        value = form.phone,
                        onValueChange = { onUpdateForm(form.copy(phone = it)) },
                        label = { Text("Phone Number") },
                        placeholder = { Text("+971 50 123 4567") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_phone")
                    )
                }

                if (form.tab == RecordTab.DRIVERS) {
                    OutlinedTextField(
                        value = form.whatsapp,
                        onValueChange = { onUpdateForm(form.copy(whatsapp = it)) },
                        label = { Text("WhatsApp Number") },
                        placeholder = { Text("+971 50 123 4567") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_whatsapp")
                    )
                }

                if (form.tab == RecordTab.VEHICLES) {
                    val selectedOwnerLabel = remember(form.ownerId, suppliers) {
                        val match = suppliers.firstOrNull { it.id == form.ownerId }
                        if (match != null) "${match.name} (${match.type.ifBlank { "Person" }})" else "Own Fleet"
                    }
                    ExposedDropdownMenuBox(
                        expanded = ownerMenuExpanded,
                        onExpandedChange = { ownerMenuExpanded = !ownerMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedOwnerLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Vehicle Owner (Supplier)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = ownerMenuExpanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .testTag("input_owner_dropdown"),
                            shape = RoundedCornerShape(10.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = ownerMenuExpanded,
                            onDismissRequest = { ownerMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Own Fleet") },
                                onClick = {
                                    onUpdateForm(form.copy(ownerId = ""))
                                    ownerMenuExpanded = false
                                }
                            )
                            suppliers.forEach { sup ->
                                DropdownMenuItem(
                                    text = { Text("${sup.name} (${sup.type.ifBlank { "Person" }})") },
                                    onClick = {
                                        onUpdateForm(form.copy(ownerId = sup.id))
                                        ownerMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (form.tab == RecordTab.SUPPLIERS && form.supplierType == SupplierType.COMPANY) {
                    OutlinedTextField(
                        value = form.trn,
                        onValueChange = { onUpdateForm(form.copy(trn = it)) },
                        label = { Text("TRN Number (15 digits)") },
                        placeholder = { Text("100XXXXXXXXX003", fontFamily = JetBrainsMonoFamily) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFamily),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_trn")
                    )
                }

                if (form.tab == RecordTab.SUPPLIERS) {
                    OutlinedTextField(
                        value = form.accountDetails,
                        onValueChange = { onUpdateForm(form.copy(accountDetails = it)) },
                        label = { Text("Account Details / IBAN") },
                        placeholder = { Text("RAKBANK - AE…") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFamily),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_account")
                    )
                    OutlinedTextField(
                        value = form.location,
                        onValueChange = { onUpdateForm(form.copy(location = it)) },
                        label = { Text("Location") },
                        placeholder = { Text("Sharjah / Dubai") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().testTag("input_location")
                    )
                }

                FleetDateField(
                    label = "Issue Date",
                    value = form.issueDate,
                    onDateSelected = { onUpdateForm(form.copy(issueDate = it)) },
                    testTag = "input_issue_date"
                )

                FleetDateField(
                    label = "Expiry Date *",
                    value = form.expiryDate,
                    onDateSelected = { onUpdateForm(form.copy(expiryDate = it, expiryError = false)) },
                    isError = form.expiryError,
                    testTag = "input_expiry_date"
                )

                if (form.tab == RecordTab.SUPPLIERS && form.supplierType == SupplierType.COMPANY) {
                    FleetDateField(
                        label = "VAT Certificate Expiry",
                        value = form.vatExpiryDate,
                        onDateSelected = { onUpdateForm(form.copy(vatExpiryDate = it)) },
                        testTag = "input_vat_expiry_date"
                    )
                }
            }
        }

        Button(
            onClick = onSave,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_record_button"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (isEditing) stringResource(R.string.action_update_record)
                else stringResource(R.string.action_save_record),
                style = MaterialTheme.typography.titleSmall
            )
        }
    }
}
