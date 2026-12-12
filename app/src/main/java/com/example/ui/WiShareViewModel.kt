package com.example.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.CloudAccountRepository
import com.example.data.cloud.UserAccount
import com.example.data.local.KnownPeerEntity
import com.example.data.local.LocalAdminRepository
import com.example.data.local.LocalNoteEntity
import com.example.data.local.SettingsRepository
import com.example.data.local.ShareHistoryEntity
import com.example.data.local.WiShareDatabase
import com.example.data.local.WiShareSettings
import com.example.network.DeviceSource
import com.example.network.LocalNetworkStatus
import com.example.network.NotificationHelper
import com.example.network.PacketType
import com.example.network.PairingInfo
import com.example.network.QrCodeHelper
import com.example.network.ShareMode
import com.example.network.WiShareDevice
import com.example.network.WiShareNetworkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class HistoryFilter {
    ALL,
    RECEIVED,
    SENT,
    SAVED
}

data class IncomingTextBanner(
    val senderName: String,
    val senderIp: String,
    val noteTitle: String,
    val text: String,
    val isLiveUpdate: Boolean,
    val timestamp: Long,
    val attachmentPath: String? = null,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
    val attachmentSize: Long = 0L
)

data class AttachedFile(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long
)

data class TransferProgress(
    val currentIndex: Int,
    val totalFiles: Int,
    val fileName: String,
    val fraction: Float
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class WiShareViewModel(
    appContext: Context,
    private val cloudRepo: CloudAccountRepository?,
    private val currentUserId: String,
    val isCloudAuthenticated: Boolean = cloudRepo != null
) : ViewModel() {

    private val context = appContext.applicationContext
    private val database = WiShareDatabase.getInstance(context)
    private val dao = database.wiShareDao()
    private val settingsRepo = SettingsRepository(context)
    private val localAdminRepo = LocalAdminRepository(context)
    private val networkManager = WiShareNetworkManager(context)

    val settings: StateFlow<WiShareSettings> = settingsRepo.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = WiShareSettings()
        )

    val networkStatus: StateFlow<LocalNetworkStatus> = networkManager.networkStatus
    val discoveredDevices: StateFlow<List<WiShareDevice>> = networkManager.discoveredDevices

    val notes: StateFlow<List<LocalNoteEntity>> = dao.observeNotes()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _activeNoteId = MutableStateFlow<Long?>(null)
    val activeNoteId: StateFlow<Long?> = _activeNoteId.asStateFlow()

    private val _editorTitle = MutableStateFlow("Note 1")
    val editorTitle: StateFlow<String> = _editorTitle.asStateFlow()

    private val _editorText = MutableStateFlow("")
    val editorText: StateFlow<String> = _editorText.asStateFlow()

    private val _attachedFiles = MutableStateFlow<List<AttachedFile>>(emptyList())
    val attachedFiles: StateFlow<List<AttachedFile>> = _attachedFiles.asStateFlow()

    private val _transferProgress = MutableStateFlow<TransferProgress?>(null)
    val transferProgress: StateFlow<TransferProgress?> = _transferProgress.asStateFlow()

    private val _selectedTargetDeviceId = MutableStateFlow<String?>(null)
    val selectedTargetDeviceId: StateFlow<String?> = _selectedTargetDeviceId.asStateFlow()

    private val _latestIncoming = MutableStateFlow<IncomingTextBanner?>(null)
    val latestIncoming: StateFlow<IncomingTextBanner?> = _latestIncoming.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    private val rawHistory = _searchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) dao.observeAllHistory() else dao.searchHistory(query.trim())
        }

    val filteredHistory: StateFlow<List<ShareHistoryEntity>> = combine(
        rawHistory,
        _historyFilter
    ) { items, filter ->
        when (filter) {
            HistoryFilter.ALL -> items
            HistoryFilter.RECEIVED -> items.filter { it.direction == "RECEIVED" }
            HistoryFilter.SENT -> items.filter { it.direction == "SENT" }
            HistoryFilter.SAVED -> items.filter { it.direction == "SAVED" }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    val currentUserProfile: StateFlow<UserAccount?> = (
        if (isCloudAuthenticated && cloudRepo != null) {
            cloudRepo.observeCurrentUserProfile(currentUserId)
        } else {
            flowOf(null)
        }
        ).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val isOwnerAdminFlow: StateFlow<Boolean> = if (isCloudAuthenticated) {
        MutableStateFlow(cloudRepo?.isVerifiedOwnerAdmin() == true)
    } else {
        localAdminRepo.ownerEnabledUserIdFlow
            .map { enabledId -> enabledId != null && enabledId == currentUserId }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    }

    val isOwnerAdmin: Boolean
        get() = isOwnerAdminFlow.value

    private var ownerVerifyFailures = 0
    private var ownerVerifyLockedUntilMs = 0L

    fun verifyLocalOwnerEmail(emailInput: String, onResult: (Boolean, String?) -> Unit) {
        if (isCloudAuthenticated) {
            onResult(isOwnerAdmin, null)
            return
        }
        val now = System.currentTimeMillis()
        if (now < ownerVerifyLockedUntilMs) {
            val waitSec = ((ownerVerifyLockedUntilMs - now) / 1000L).coerceAtLeast(1L)
            onResult(false, "Too many attempts. Try again in ${waitSec}s.")
            return
        }
        val cleaned = emailInput.trim()
        if (cleaned.equals(CloudAccountRepository.OWNER_ADMIN_EMAIL, ignoreCase = true)) {
            ownerVerifyFailures = 0
            viewModelScope.launch {
                localAdminRepo.setOwnerEnabledUserId(currentUserId)
                localAdminRepo.appendLog(
                    eventType = "OWNER_LOCAL_ACCESS_GRANTED",
                    severity = "LOW",
                    details = "Verified owner email to reveal Local Admin Panel",
                    actor = currentUserId
                )
                onResult(true, null)
            }
        } else {
            ownerVerifyFailures++
            val attempt = ownerVerifyFailures
            if (attempt >= 5) {
                ownerVerifyLockedUntilMs = now + 60_000L
                ownerVerifyFailures = 0
            }
            viewModelScope.launch {
                localAdminRepo.appendLog(
                    eventType = "SUSPICIOUS_ACCESS_ATTEMPT",
                    severity = "HIGH",
                    details = "Rejected local owner email verification attempt #$attempt",
                    actor = currentUserId
                )
            }
            val msg = if (attempt >= 5) {
                "Too many failed attempts. Locked for 60s."
            } else {
                "Owner email does not match (${5 - attempt} attempts left)."
            }
            onResult(false, msg)
        }
    }

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private var saveDraftJob: Job? = null
    private val liveEditFlow = MutableSharedFlow<String>(extraBufferCapacity = 32)

    init {
        NotificationHelper.ensureChannel(context)
        bootstrapSessionAndNetwork()
        observeNotesBootstrap()
        observeIncomingPackets()
        observeLiveTextStreaming()
    }

    private fun bootstrapSessionAndNetwork() {
        viewModelScope.launch {
            val deviceId = settingsRepo.ensureDeviceIdentity()
            val currentSettings = settingsRepo.settingsFlow.first()

            val knownPeers = dao.getKnownPeersSnapshot().map { entity ->
                WiShareDevice(
                    deviceId = entity.peerId,
                    deviceName = entity.deviceName,
                    ipAddress = entity.ipAddress,
                    port = entity.port,
                    isOnline = false,
                    source = DeviceSource.RECONNECTED,
                    lastSeenAt = entity.lastSeenAt
                ) to entity.lastSeenAt
            }
            networkManager.registerKnownOfflinePeers(knownPeers)
            networkManager.start(
                deviceId = deviceId,
                deviceName = currentSettings.customDeviceName,
                autoReconnect = currentSettings.autoReconnectEnabled
            )

            if (isCloudAuthenticated) {
                cloudRepo?.ensureUserProfileOnLogin(currentSettings.customDeviceName)
            }
        }

        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { s ->
                if (s.deviceId.isNotBlank()) {
                    networkManager.updateIdentity(
                        deviceId = s.deviceId,
                        deviceName = s.customDeviceName,
                        autoReconnect = s.autoReconnectEnabled
                    )
                }
            }
        }
    }

    private fun observeNotesBootstrap() {
        viewModelScope.launch {
            dao.observeNotes().collect { list ->
                if (list.isEmpty()) {
                    val insertedId = dao.insertNote(
                        LocalNoteEntity(title = "Note 1", content = "")
                    )
                    _activeNoteId.value = insertedId
                    _editorTitle.value = "Note 1"
                    _editorText.value = ""
                } else if (_activeNoteId.value == null || list.none { it.id == _activeNoteId.value }) {
                    val first = list.first()
                    _activeNoteId.value = first.id
                    _editorTitle.value = first.title
                    _editorText.value = first.content
                }
            }
        }
    }

    private fun observeIncomingPackets() {
        viewModelScope.launch {
            networkManager.incomingPackets.collect { packet ->
                val currentSettings = settings.value
                val isFile = packet.type == PacketType.FILE_SHARE && packet.localFilePath.isNotBlank()

                _latestIncoming.value = IncomingTextBanner(
                    senderName = packet.senderName,
                    senderIp = packet.senderIp,
                    noteTitle = if (isFile) packet.fileName else packet.noteTitle,
                    text = packet.text,
                    isLiveUpdate = packet.type == PacketType.LIVE_UPDATE,
                    timestamp = packet.timestamp,
                    attachmentPath = packet.localFilePath.takeIf { it.isNotBlank() },
                    attachmentName = packet.fileName.takeIf { it.isNotBlank() },
                    attachmentMime = packet.mimeType.takeIf { it.isNotBlank() },
                    attachmentSize = packet.fileSize
                )

                dao.upsertKnownPeer(
                    KnownPeerEntity(
                        peerId = packet.senderId.ifBlank { "${packet.senderIp}:${packet.senderPort}" },
                        deviceName = packet.senderName,
                        ipAddress = packet.senderIp,
                        port = packet.senderPort,
                        lastSeenAt = packet.timestamp
                    )
                )

                if (isFile) {
                    if (currentSettings.autoSaveReceived) {
                        dao.insertHistory(
                            ShareHistoryEntity(
                                title = packet.fileName,
                                content = packet.text.ifBlank { "Received ${packet.fileName}" },
                                senderName = packet.senderName,
                                targetName = currentSettings.customDeviceName,
                                direction = "RECEIVED",
                                shareMode = packet.mode.name,
                                timestamp = packet.timestamp,
                                attachmentPath = packet.localFilePath,
                                attachmentName = packet.fileName,
                                attachmentMime = packet.mimeType,
                                attachmentSize = packet.fileSize
                            )
                        )
                    }
                    if (currentSettings.notificationsEnabled) {
                        NotificationHelper.showIncomingTextNotification(
                            context = context,
                            senderName = packet.senderName,
                            textPreview = "File received: ${packet.fileName}"
                        )
                    }
                } else if (packet.type == PacketType.TEXT_SHARE && packet.text.isNotBlank()) {
                    if (currentSettings.autoSaveReceived) {
                        dao.insertHistory(
                            ShareHistoryEntity(
                                title = packet.noteTitle.ifBlank { "Shared Note" },
                                content = packet.text,
                                senderName = packet.senderName,
                                targetName = currentSettings.customDeviceName,
                                direction = "RECEIVED",
                                shareMode = packet.mode.name,
                                timestamp = packet.timestamp
                            )
                        )
                    }
                    if (currentSettings.notificationsEnabled) {
                        NotificationHelper.showIncomingTextNotification(
                            context = context,
                            senderName = packet.senderName,
                            textPreview = packet.text
                        )
                    }
                }
            }
        }
    }

    private fun observeLiveTextStreaming() {
        viewModelScope.launch {
            liveEditFlow
                .debounce(380L)
                .collect { text ->
                    if (!settings.value.liveTextUpdatesEnabled || text.isBlank()) return@collect
                    val targets = resolveTargets()
                    if (targets.isNotEmpty()) {
                        val mode = if (_selectedTargetDeviceId.value == null) ShareMode.BROADCAST else ShareMode.DIRECT
                        networkManager.sendTextToDevices(
                            targets = targets,
                            noteTitle = _editorTitle.value,
                            text = text,
                            mode = mode,
                            packetType = PacketType.LIVE_UPDATE
                        )
                    }
                }
        }
    }

    fun selectNote(note: LocalNoteEntity) {
        _activeNoteId.value = note.id
        _editorTitle.value = note.title
        _editorText.value = note.content
    }

    fun createNewNote() {
        viewModelScope.launch {
            val nextNumber = (notes.value.size + 1)
            val newTitle = "Note $nextNumber"
            val id = dao.insertNote(LocalNoteEntity(title = newTitle, content = ""))
            _activeNoteId.value = id
            _editorTitle.value = newTitle
            _editorText.value = ""
        }
    }

    fun deleteNote(noteId: Long) {
        viewModelScope.launch {
            if (notes.value.size <= 1) {
                updateEditorText("")
                emitMessage("Cleared active note")
            } else {
                dao.deleteNoteById(noteId)
            }
        }
    }

    fun updateEditorTitle(newTitle: String) {
        _editorTitle.value = newTitle.take(60)
        scheduleNoteSave()
    }

    fun updateEditorText(newText: String) {
        _editorText.value = newText
        scheduleNoteSave()
        liveEditFlow.tryEmit(newText)
    }

    fun appendSnippet(snippet: String) {
        val current = _editorText.value
        val updated = if (current.isBlank()) snippet else "$current\n$snippet"
        updateEditorText(updated)
    }

    fun replaceInEditor(findText: String, replaceText: String) {
        if (findText.isEmpty()) return
        val updated = _editorText.value.replace(findText, replaceText)
        updateEditorText(updated)
        emitMessage("Replaced matches")
    }

    private fun scheduleNoteSave() {
        val noteId = _activeNoteId.value ?: return
        saveDraftJob?.cancel()
        saveDraftJob = viewModelScope.launch {
            val existing = notes.value.firstOrNull { it.id == noteId } ?: return@launch
            dao.updateNote(
                existing.copy(
                    title = _editorTitle.value.ifBlank { "Untitled" },
                    content = _editorText.value,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun attachFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val existing = _attachedFiles.value.toMutableList()
            var addedCount = 0
            for (uri in uris) {
                if (existing.size >= 10) {
                    emitMessage("Maximum 10 files can be queued at once")
                    break
                }
                if (existing.any { it.uri == uri }) continue
                val meta = withContext(Dispatchers.IO) { readUriMetadata(uri) }
                when {
                    meta == null || meta.sizeBytes <= 0L -> emitMessage("Could not read a selected file")
                    meta.sizeBytes > 200L * 1024L * 1024L -> emitMessage("${meta.name} exceeds 200 MB limit")
                    else -> {
                        existing.add(meta)
                        addedCount++
                    }
                }
            }
            if (addedCount > 0) {
                _attachedFiles.value = existing
                emitMessage(if (addedCount == 1) "Attached ${existing.last().name}" else "Attached $addedCount files")
            }
        }
    }

    fun removeAttachment(uri: Uri) {
        _attachedFiles.value = _attachedFiles.value.filterNot { it.uri == uri }
    }

    fun clearAttachments() {
        _attachedFiles.value = emptyList()
    }

    private fun readUriMetadata(uri: Uri): AttachedFile? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        var displayName = "shared_file"
        var size = 0L
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        if (size <= 0L) {
            size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        }
        return AttachedFile(uri = uri, name = displayName, mimeType = mime, sizeBytes = size)
    }

    fun selectTargetDevice(deviceId: String?) {
        _selectedTargetDeviceId.value = deviceId
    }

    fun sendCurrentText() {
        val attachments = _attachedFiles.value
        val content = _editorText.value.trim()
        if (attachments.isEmpty() && content.isEmpty()) {
            emitMessage("Enter text or attach photos, videos, or files first")
            return
        }
        val targets = resolveTargets()
        if (targets.isEmpty()) {
            emitMessage("No online WiShare devices found. Connect a peer or use Save.")
            return
        }

        viewModelScope.launch {
            _isSending.value = true
            val isBroadcast = _selectedTargetDeviceId.value == null
            val mode = if (isBroadcast) ShareMode.BROADCAST else ShareMode.DIRECT
            val targetLabel = if (isBroadcast) {
                "All (${targets.size} devices)"
            } else {
                targets.first().deviceName
            }

            if (attachments.isNotEmpty()) {
                var successFiles = 0
                var lastFailure: Throwable? = null
                val remaining = attachments.toMutableList()
                attachments.forEachIndexed { index, attachment ->
                    _transferProgress.value = TransferProgress(
                        currentIndex = index + 1,
                        totalFiles = attachments.size,
                        fileName = attachment.name,
                        fraction = 0f
                    )
                    val result = networkManager.sendFileToDevices(
                        targets = targets,
                        fileUri = attachment.uri,
                        fileName = attachment.name,
                        mimeType = attachment.mimeType,
                        fileSize = attachment.sizeBytes,
                        caption = if (index == 0) content else "",
                        mode = mode,
                        onProgress = { sent, total ->
                            val frac = if (total > 0L) (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                            _transferProgress.value = TransferProgress(
                                currentIndex = index + 1,
                                totalFiles = attachments.size,
                                fileName = attachment.name,
                                fraction = frac
                            )
                        }
                    )
                    if (result.isSuccess) {
                        successFiles++
                        remaining.removeAll { it.uri == attachment.uri }
                        dao.insertHistory(
                            ShareHistoryEntity(
                                title = attachment.name,
                                content = if (index == 0 && content.isNotBlank()) content else "Sent ${attachment.name}",
                                senderName = settings.value.customDeviceName,
                                targetName = targetLabel,
                                direction = "SENT",
                                shareMode = mode.name,
                                attachmentName = attachment.name,
                                attachmentMime = attachment.mimeType,
                                attachmentSize = attachment.sizeBytes
                            )
                        )
                    } else {
                        lastFailure = result.exceptionOrNull()
                    }
                }
                _attachedFiles.value = remaining
                _transferProgress.value = null
                _isSending.value = false
                if (successFiles > 0) {
                    if (isCloudAuthenticated) {
                        cloudRepo?.recordLocalShareMetric()
                    }
                    emitMessage("Shared $successFiles file(s) locally with $targetLabel")
                } else {
                    emitMessage(lastFailure?.localizedMessage ?: "Failed to deliver files over local Wi-Fi")
                }
            } else {
                val result = networkManager.sendTextToDevices(
                    targets = targets,
                    noteTitle = _editorTitle.value,
                    text = _editorText.value,
                    mode = mode,
                    packetType = PacketType.TEXT_SHARE
                )
                _isSending.value = false
                result.onSuccess { count ->
                    val deliveredLabel = if (isBroadcast) "All ($count devices)" else targets.first().deviceName
                    dao.insertHistory(
                        ShareHistoryEntity(
                            title = _editorTitle.value.ifBlank { "Shared Note" },
                            content = _editorText.value,
                            senderName = settings.value.customDeviceName,
                            targetName = deliveredLabel,
                            direction = "SENT",
                            shareMode = mode.name
                        )
                    )
                    if (isCloudAuthenticated) {
                        cloudRepo?.recordLocalShareMetric()
                    }
                    emitMessage("Shared locally with $deliveredLabel")
                }.onFailure { err ->
                    emitMessage(err.localizedMessage ?: "Failed to deliver over local Wi-Fi")
                }
            }
        }
    }

    fun openLocalFile(filePath: String, mimeType: String?) {
        try {
            val file = File(filePath)
            if (!file.exists()) {
                emitMessage("File no longer exists on device")
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType?.ifBlank { "*/*" } ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            emitMessage("No app installed to open this file type")
        }
    }

    fun saveReceivedFileToDownloads(filePath: String, fileName: String, mimeType: String?) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val source = File(filePath)
                if (!source.exists()) return@withContext false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType ?: "application/octet-stream")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/WiShare")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext false
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        source.inputStream().use { input -> input.copyTo(out) }
                    } ?: return@withContext false
                    true
                } else {
                    false
                }
            }
            if (saved) {
                emitMessage("Saved $fileName to Downloads/WiShare")
            } else {
                openLocalFile(filePath, mimeType)
            }
        }
    }

    fun saveCurrentNoteToHistory() {
        val content = _editorText.value.trim()
        if (content.isEmpty()) {
            emitMessage("Nothing to save")
            return
        }
        viewModelScope.launch {
            dao.insertHistory(
                ShareHistoryEntity(
                    title = _editorTitle.value.ifBlank { "Saved Note" },
                    content = _editorText.value,
                    senderName = settings.value.customDeviceName,
                    targetName = "Local History",
                    direction = "SAVED",
                    shareMode = "LOCAL"
                )
            )
            emitMessage("Saved to local history")
        }
    }

    fun clearEditor() {
        updateEditorText("")
        _attachedFiles.value = emptyList()
        emitMessage("Editor cleared")
    }

    fun dismissIncomingBanner() {
        _latestIncoming.value = null
    }

    fun loadTextIntoEditor(title: String, content: String) {
        updateEditorTitle(title.ifBlank { "Note" })
        updateEditorText(content)
        emitMessage("Loaded text into editor")
    }

    fun rescanNetwork() {
        networkManager.rescanNetwork()
        emitMessage("Scanning local Wi-Fi network...")
    }

    fun connectManualPeer(ipAddress: String, port: Int, name: String = "") {
        viewModelScope.launch {
            val label = name.trim().ifBlank { "WiShare ($ipAddress)" }
            val result = networkManager.connectManualPeer(
                ipAddress = ipAddress.trim(),
                port = port,
                fallbackName = label,
                source = DeviceSource.MANUAL
            )
            result.onSuccess { peer ->
                dao.upsertKnownPeer(
                    KnownPeerEntity(
                        peerId = peer.deviceId,
                        deviceName = peer.deviceName,
                        ipAddress = peer.ipAddress,
                        port = peer.port
                    )
                )
                _selectedTargetDeviceId.value = peer.deviceId
                emitMessage("Connected to ${peer.deviceName}")
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Peer unreachable — saved for auto-reconnect")
            }
        }
    }

    fun connectFromQrPayload(rawPayload: String) {
        val parsed = QrCodeHelper.parsePairingPayload(rawPayload)
        if (parsed == null) {
            emitMessage("Invalid WiShare QR or pairing code")
            return
        }
        viewModelScope.launch {
            val result = networkManager.connectManualPeer(
                ipAddress = parsed.ipAddress,
                port = parsed.port,
                fallbackName = parsed.deviceName,
                source = DeviceSource.QR
            )
            result.onSuccess { peer ->
                dao.upsertKnownPeer(
                    KnownPeerEntity(
                        peerId = peer.deviceId,
                        deviceName = peer.deviceName,
                        ipAddress = peer.ipAddress,
                        port = peer.port
                    )
                )
                _selectedTargetDeviceId.value = peer.deviceId
                emitMessage("Paired via QR with ${peer.deviceName}")
            }.onFailure {
                emitMessage("Saved ${parsed.deviceName} (${parsed.ipAddress}) — waiting on local Wi-Fi")
            }
        }
    }

    fun buildMyPairingUri(): String {
        val status = networkStatus.value
        val s = settings.value
        return QrCodeHelper.buildPairingUri(
            PairingInfo(
                deviceId = s.deviceId.ifBlank { "local" },
                deviceName = s.customDeviceName,
                ipAddress = status.localIp.ifBlank { "127.0.0.1" },
                port = status.localPort
            )
        )
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun deleteHistoryEntry(id: Long) {
        viewModelScope.launch {
            dao.deleteHistoryById(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            dao.clearAllHistory()
            emitMessage("History cleared")
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setDarkTheme(enabled) }
    }

    fun setCustomDeviceName(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            emitMessage("Device name cannot be empty")
            return
        }
        viewModelScope.launch {
            settingsRepo.setDeviceName(clean)
            if (isCloudAuthenticated) {
                cloudRepo?.updateProfileDeviceName(clean)
            }
            emitMessage("Device name updated to $clean")
        }
    }

    fun setLanguageCode(code: String) {
        viewModelScope.launch { settingsRepo.setLanguageCode(code) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setNotificationsEnabled(enabled) }
    }

    fun setLiveTextUpdates(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setLiveTextUpdates(enabled) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoReconnect(enabled) }
    }

    fun setAutoSaveReceived(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoSaveReceived(enabled) }
    }

    fun setAdvancedEditorMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAdvancedEditorMode(enabled) }
    }

    fun setMonospaceEditor(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setMonospaceEditor(enabled) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setBiometricLockEnabled(enabled) }
    }

    private fun resolveTargets(): List<WiShareDevice> {
        val online = discoveredDevices.value.filter { it.isOnline }
        val selectedId = _selectedTargetDeviceId.value
        return if (selectedId == null) {
            online
        } else {
            online.filter { it.deviceId == selectedId }
        }
    }

    fun emitMessage(msg: String) {
        _snackbarEvents.tryEmit(msg)
    }

    override fun onCleared() {
        super.onCleared()
        networkManager.stop()
    }
}
