package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BroadcastOnPersonal
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.WiShareViewModel
import com.example.ui.components.LocalImageThumbnail
import com.example.ui.localization.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.StatusWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTextScreen(
    viewModel: WiShareViewModel,
    onNavigateToDevices: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val netStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val devices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val activeNoteId by viewModel.activeNoteId.collectAsStateWithLifecycle()
    val editorTitle by viewModel.editorTitle.collectAsStateWithLifecycle()
    val editorText by viewModel.editorText.collectAsStateWithLifecycle()
    val attachedFiles by viewModel.attachedFiles.collectAsStateWithLifecycle()
    val transferProgress by viewModel.transferProgress.collectAsStateWithLifecycle()
    val selectedTargetId by viewModel.selectedTargetDeviceId.collectAsStateWithLifecycle()
    val latestIncoming by viewModel.latestIncoming.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()

    var showTargetSheet by remember { mutableStateOf(false) }
    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }

    // Zero-permission Multi-Photo & Video Picker (Google Play policy compliant)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachFromUris(uris)
    }

    // Zero-permission Multi-File / Document Picker (Storage Access Framework)
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.attachFromUris(uris)
    }

    val onlineDevices = remember(devices) { devices.filter { it.isOnline } }
    val selectedDevice = remember(onlineDevices, selectedTargetId) {
        onlineDevices.firstOrNull { it.deviceId == selectedTargetId }
    }

    val charCount = editorText.length
    val wordCount = remember(editorText) {
        editorText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
    val lineCount = remember(editorText) {
        if (editorText.isEmpty()) 0 else editorText.lines().size
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Local Network Status Banner
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        val dotColor = if (netStatus.localIp.isNotBlank() && netStatus.isServerRunning) {
                            StatusOnline
                        } else {
                            StatusWarning
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (netStatus.localIp.isNotBlank()) {
                                    "${netStatus.networkMode} · ${netStatus.localIp}:${netStatus.localPort}"
                                } else {
                                    strings.statusOffline
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (settings.liveTextUpdatesEnabled) {
                                    strings.liveSyncActive
                                } else {
                                    settings.customDeviceName
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (settings.liveTextUpdatesEnabled) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onNavigateToDevices)
                            .testTag("online_devices_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Devices,
                                contentDescription = strings.navDevices,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = strings.onlineDevicesCount(onlineDevices.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            // 2. Incoming Text or File Banner
            AnimatedVisibility(visible = latestIncoming != null) {
                latestIncoming?.let { incoming ->
                    val timeLabel = remember(incoming.timestamp) {
                        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(incoming.timestamp))
                    }
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                                shape = MaterialTheme.shapes.medium
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.incomingFrom(incoming.senderName),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (incoming.isLiveUpdate) {
                                            "LIVE · $timeLabel · ${incoming.senderIp}"
                                        } else {
                                            "$timeLabel · ${incoming.senderIp}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.dismissIncomingBanner() },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Dismiss incoming message"
                                    )
                                }
                            }

                            if (!incoming.attachmentPath.isNullOrBlank()) {
                                if (incoming.attachmentMime?.startsWith("image/") == true) {
                                    LocalImageThumbnail(
                                        filePath = incoming.attachmentPath,
                                        contentDescription = incoming.attachmentName,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(140.dp)
                                            .clip(MaterialTheme.shapes.medium)
                                    )
                                }
                                Text(
                                    text = "${incoming.attachmentName ?: "Received File"} (${formatFileSize(incoming.attachmentSize)})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (incoming.text.isNotBlank()) {
                                Text(
                                    text = incoming.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!incoming.attachmentPath.isNullOrBlank()) {
                                    TextButton(onClick = {
                                        viewModel.openLocalFile(incoming.attachmentPath, incoming.attachmentMime)
                                    }) {
                                        Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Open")
                                    }
                                    TextButton(onClick = {
                                        viewModel.saveReceivedFileToDownloads(
                                            incoming.attachmentPath,
                                            incoming.attachmentName ?: "wishare_file",
                                            incoming.attachmentMime
                                        )
                                    }) {
                                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save")
                                    }
                                } else {
                                    TextButton(onClick = {
                                        clipboard.setText(AnnotatedString(incoming.text))
                                        viewModel.emitMessage("Copied incoming text")
                                    }) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(strings.copyText)
                                    }
                                    TextButton(onClick = {
                                        viewModel.loadTextIntoEditor(incoming.noteTitle, incoming.text)
                                        viewModel.dismissIncomingBanner()
                                    }) {
                                        Text("Open in Editor")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Multi-Note Tab Strip
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(notes, key = { it.id }) { note ->
                    val isSelected = note.id == activeNoteId
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.selectNote(note) },
                        label = {
                            Text(
                                text = note.title.ifBlank { "Note" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = if (notes.size > 1) {
                            {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Delete note",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { viewModel.deleteNote(note.id) }
                                )
                            }
                        } else null
                    )
                }
                item {
                    AssistChip(
                        onClick = { viewModel.createNewNote() },
                        label = { Text(strings.newNote) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = strings.newNote,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("new_note_chip")
                    )
                }
            }

            // 4. Share Target Selector (Broadcast vs Individual Device)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.medium
                    )
                    .clickable { showTargetSheet = true }
                    .testTag("target_selector_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (selectedDevice == null) {
                                Icons.Filled.BroadcastOnPersonal
                            } else {
                                Icons.Filled.PhoneAndroid
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = strings.sendToDevice,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = selectedDevice?.let { "${it.deviceName} (${it.ipAddress})" }
                                    ?: strings.broadcastAll,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = if (selectedDevice == null) "Broadcast" else "Direct",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // 5. Focal Text & Media Editor Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.large
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedTextField(
                            value = editorTitle,
                            onValueChange = { viewModel.updateEditorTitle(it) },
                            placeholder = { Text(strings.noteTitlePlaceholder) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("note_title_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = Color.Transparent,
                                focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            ),
                            textStyle = MaterialTheme.typography.titleMedium
                        )
                        IconButton(
                            onClick = { viewModel.setAdvancedEditorMode(!settings.advancedEditorMode) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Toggle simple or advanced editor",
                                tint = if (settings.advancedEditorMode) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    // Zero-Permission Photo, Video, & File Attachment Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                mediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("attach_media_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(Icons.Filled.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photo / Video", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("attach_file_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("File / Doc", maxLines = 1)
                        }
                    }

                    // Attached Files Queue Preview
                    AnimatedVisibility(visible = attachedFiles.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (attachedFiles.size > 1) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${attachedFiles.size} files ready to share",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    TextButton(onClick = { viewModel.clearAttachments() }) {
                                        Text("Clear All")
                                    }
                                }
                            }
                            attachedFiles.forEach { file ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (file.mimeType.startsWith("image/")) {
                                            LocalImageThumbnail(
                                                filePath = null,
                                                uri = file.uri,
                                                contentDescription = file.name,
                                                maxDimensionPx = 160,
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(MaterialTheme.shapes.small)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.AttachFile,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = file.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${formatFileSize(file.sizeBytes)} · ${file.mimeType}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { viewModel.removeAttachment(file.uri) }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Remove attachment")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = settings.advancedEditorMode) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = settings.monospaceEditor,
                                        onClick = { viewModel.setMonospaceEditor(!settings.monospaceEditor) },
                                        label = { Text("Monospace") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = showFindReplace,
                                        onClick = { showFindReplace = !showFindReplace },
                                        label = { Text("Find & Replace") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.FindReplace, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = {
                                            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
                                            viewModel.appendSnippet("[$ts] ")
                                        },
                                        label = { Text("+ Timestamp") }
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = {
                                            val ip = netStatus.localIp.ifBlank { "offline" }
                                            viewModel.appendSnippet("http://$ip:${netStatus.localPort}")
                                        },
                                        label = { Text("+ Local IP") }
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { viewModel.appendSnippet("- [ ] ") },
                                        label = { Text("+ Task") }
                                    )
                                }
                            }

                            AnimatedVisibility(visible = showFindReplace) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = findQuery,
                                        onValueChange = { findQuery = it },
                                        label = { Text("Find") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = replaceQuery,
                                        onValueChange = { replaceQuery = it },
                                        label = { Text("Replace") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = { viewModel.replaceInEditor(findQuery, replaceQuery) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Text("Go")
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = editorText,
                        onValueChange = { viewModel.updateEditorText(it) },
                        placeholder = { Text(strings.editorPlaceholder) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 210.dp)
                            .testTag("main_text_editor"),
                        textStyle = if (settings.monospaceEditor) {
                            MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily)
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (settings.advancedEditorMode) {
                            Text(
                                text = strings.wordsLinesLabel(wordCount, lineCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }
                        Text(
                            text = strings.charactersLabel(charCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.testTag("character_counter")
                        )
                    }
                }
            }

            // Live Transfer Progress Card
            AnimatedVisibility(visible = transferProgress != null) {
                transferProgress?.let { progress ->
                    val pct = (progress.fraction * 100).toInt().coerceIn(0, 100)
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Sending (${progress.currentIndex}/${progress.totalFiles}): ${progress.fileName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }

            // 6. Primary Send / Save / Copy / Clear Controls
            Button(
                onClick = { viewModel.sendCurrentText() },
                enabled = !isSending,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("send_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    val actionVerb = if (attachedFiles.isNotEmpty()) {
                        val countLabel = if (attachedFiles.size == 1) "File" else "${attachedFiles.size} Files"
                        if (selectedDevice == null) "Send $countLabel to All" else "Send $countLabel → ${selectedDevice.deviceName}"
                    } else {
                        if (selectedDevice == null) "${strings.sendBroadcast} (${onlineDevices.size})" else "${strings.sendDirect} → ${selectedDevice.deviceName}"
                    }
                    Text(text = actionVerb, style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.saveCurrentNoteToHistory() },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.saveNote, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        if (editorText.isNotEmpty()) {
                            clipboard.setText(AnnotatedString(editorText))
                            viewModel.emitMessage("Copied to clipboard")
                        } else {
                            viewModel.emitMessage("Nothing to copy")
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.copyText, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { viewModel.clearEditor() },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("clear_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.clearText, maxLines = 1)
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showTargetSheet) {
        ModalBottomSheet(onDismissRequest = { showTargetSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.sendToDevice,
                    style = MaterialTheme.typography.titleLarge
                )
                HorizontalDivider()

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selectedTargetId == null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            viewModel.selectTargetDevice(null)
                            showTargetSheet = false
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.BroadcastOnPersonal, contentDescription = null)
                            Column {
                                Text(strings.broadcastAll, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${onlineDevices.size} devices online",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (selectedTargetId == null) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                onlineDevices.forEach { device ->
                    val isSelected = selectedTargetId == device.deviceId
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable {
                                viewModel.selectTargetDevice(device.deviceId)
                                showTargetSheet = false
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Filled.PhoneAndroid, contentDescription = null)
                                Column {
                                    Text(device.deviceName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${device.ipAddress}:${device.port}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                TextButton(
                    onClick = {
                        showTargetSheet = false
                        onNavigateToDevices()
                    },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(strings.navDevices)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
