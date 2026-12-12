package com.example.network

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

data class LocalNetworkStatus(
    val isServerRunning: Boolean = false,
    val isDiscovering: Boolean = false,
    val localIp: String = "",
    val localPort: Int = WiShareNetworkManager.DEFAULT_PORT,
    val networkMode: String = "Offline" // "Wi-Fi", "Hotspot", "Local LAN", "Offline"
)

class WiShareNetworkManager(context: Context) {

    companion object {
        const val SERVICE_TYPE = "_wishare._tcp."
        const val DEFAULT_PORT = 45454
        private const val TAG = "WiShareNet"
        private const val SOCKET_TIMEOUT_MS = 10000
        private const val MAX_FILE_BYTES = 200L * 1024L * 1024L // 200 MB local transfer guard
    }

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var reconnectJob: Job? = null

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private var localDeviceId: String = ""
    private var localDeviceName: String = "WiShare"
    private var autoReconnectEnabled: Boolean = true

    private val deviceMap = ConcurrentHashMap<String, WiShareDevice>()

    private val _networkStatus = MutableStateFlow(LocalNetworkStatus())
    val networkStatus: StateFlow<LocalNetworkStatus> = _networkStatus.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<WiShareDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<WiShareDevice>> = _discoveredDevices.asStateFlow()

    private val _incomingPackets = MutableSharedFlow<WiSharePacket>(extraBufferCapacity = 32)
    val incomingPackets: SharedFlow<WiSharePacket> = _incomingPackets.asSharedFlow()

    fun start(deviceId: String, deviceName: String, autoReconnect: Boolean) {
        val identityChanged = localDeviceId != deviceId || localDeviceName != deviceName
        localDeviceId = deviceId
        localDeviceName = deviceName
        autoReconnectEnabled = autoReconnect

        if (serverSocket == null || serverSocket?.isClosed == true) {
            startTcpServer()
        } else if (identityChanged) {
            unregisterNsdService()
            registerNsdService(_networkStatus.value.localPort)
        }

        if (discoveryListener == null) {
            startNsdDiscovery()
        }
        startNetworkMonitorAndReconnectLoop()
    }

    fun updateIdentity(deviceId: String, deviceName: String, autoReconnect: Boolean) {
        val nameChanged = localDeviceName != deviceName
        localDeviceId = deviceId
        localDeviceName = deviceName
        autoReconnectEnabled = autoReconnect
        if (nameChanged && _networkStatus.value.isServerRunning) {
            unregisterNsdService()
            registerNsdService(_networkStatus.value.localPort)
        }
    }

    fun rescanNetwork() {
        refreshLocalIpState()
        stopNsdDiscovery()
        startNsdDiscovery()
        scope.launch {
            pingKnownDevices()
        }
    }

    fun stop() {
        reconnectJob?.cancel()
        reconnectJob = null
        stopNsdDiscovery()
        unregisterNsdService()
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        releaseMulticastLock()
        _networkStatus.value = _networkStatus.value.copy(isServerRunning = false, isDiscovering = false)
    }

    suspend fun connectManualPeer(
        ipAddress: String,
        port: Int,
        fallbackName: String = "WiShare ($ipAddress)",
        source: DeviceSource = DeviceSource.MANUAL
    ): Result<WiShareDevice> = withContext(Dispatchers.IO) {
        if (!QrCodeHelper.isValidIpv4(ipAddress)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid IPv4 address"))
        }
        if (port !in 1..65535) {
            return@withContext Result.failure(IllegalArgumentException("Invalid port"))
        }
        val status = _networkStatus.value
        if (ipAddress == status.localIp && port == status.localPort) {
            return@withContext Result.failure(IllegalArgumentException("Cannot connect to this device itself"))
        }

        val helloPacket = WiSharePacket(
            type = PacketType.HELLO,
            senderId = localDeviceId,
            senderName = localDeviceName,
            senderIp = status.localIp,
            senderPort = status.localPort
        )
        val reachable = sendTcpPacket(ipAddress, port, helloPacket)
        val peer = WiShareDevice(
            deviceId = "$ipAddress:$port",
            deviceName = fallbackName,
            ipAddress = ipAddress,
            port = port,
            isOnline = reachable.isSuccess,
            source = source,
            lastSeenAt = System.currentTimeMillis()
        )
        upsertDevice(peer)
        if (reachable.isSuccess) {
            Result.success(peer)
        } else {
            Result.failure(reachable.exceptionOrNull() ?: IllegalStateException("Peer unreachable on local Wi-Fi"))
        }
    }

    suspend fun sendTextToDevices(
        targets: List<WiShareDevice>,
        noteTitle: String,
        text: String,
        mode: ShareMode,
        packetType: PacketType = PacketType.TEXT_SHARE
    ): Result<Int> = withContext(Dispatchers.IO) {
        val onlineTargets = targets.filter { it.isOnline }
        if (onlineTargets.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No online target devices"))
        }
        val status = _networkStatus.value
        val packet = WiSharePacket(
            type = packetType,
            senderId = localDeviceId,
            senderName = localDeviceName,
            senderIp = status.localIp,
            senderPort = status.localPort,
            noteTitle = noteTitle,
            text = text,
            mode = mode
        )
        var deliveredCount = 0
        var lastError: Throwable? = null
        for (target in onlineTargets) {
            val result = sendTcpPacket(target.ipAddress, target.port, packet)
            if (result.isSuccess) {
                deliveredCount++
            } else {
                lastError = result.exceptionOrNull()
                markDeviceOffline(target.deviceId)
            }
        }
        if (deliveredCount > 0) {
            Result.success(deliveredCount)
        } else {
            Result.failure(lastError ?: IllegalStateException("Failed to deliver text over local Wi-Fi"))
        }
    }

    suspend fun sendFileToDevices(
        targets: List<WiShareDevice>,
        fileUri: Uri,
        fileName: String,
        mimeType: String,
        fileSize: Long,
        caption: String,
        mode: ShareMode,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        val onlineTargets = targets.filter { it.isOnline }
        if (onlineTargets.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No online target devices"))
        }
        if (fileSize <= 0L || fileSize > MAX_FILE_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("File must be between 1 B and 200 MB"))
        }
        val status = _networkStatus.value
        val packet = WiSharePacket(
            type = PacketType.FILE_SHARE,
            senderId = localDeviceId,
            senderName = localDeviceName,
            senderIp = status.localIp,
            senderPort = status.localPort,
            noteTitle = caption,
            text = caption,
            fileName = fileName,
            mimeType = mimeType,
            fileSize = fileSize,
            mode = mode
        )
        var deliveredCount = 0
        var lastError: Throwable? = null
        val totalExpectedBytes = fileSize * onlineTargets.size
        onlineTargets.forEachIndexed { index, target ->
            val baseOffset = fileSize * index
            val result = sendTcpFilePacket(target.ipAddress, target.port, packet, fileUri) { sent ->
                onProgress(baseOffset + sent, totalExpectedBytes)
            }
            if (result.isSuccess) {
                deliveredCount++
            } else {
                lastError = result.exceptionOrNull()
                markDeviceOffline(target.deviceId)
            }
        }
        if (deliveredCount > 0) {
            Result.success(deliveredCount)
        } else {
            Result.failure(lastError ?: IllegalStateException("Failed to send file over local Wi-Fi"))
        }
    }

    fun registerKnownOfflinePeers(peers: List<Pair<WiShareDevice, Long>>) {
        var changed = false
        for ((device, _) in peers) {
            if (!deviceMap.containsKey(device.deviceId)) {
                deviceMap[device.deviceId] = device.copy(isOnline = false, source = DeviceSource.RECONNECTED)
                changed = true
            }
        }
        if (changed) emitDevices()
    }

    private fun startTcpServer() {
        acceptJob?.cancel()
        acceptJob = scope.launch {
            val server = try {
                ServerSocket(DEFAULT_PORT)
            } catch (_: Exception) {
                try {
                    ServerSocket(0)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to bind ServerSocket", e)
                    return@launch
                }
            }
            serverSocket = server
            val boundPort = server.localPort
            refreshLocalIpState(port = boundPort, running = true)
            registerNsdService(boundPort)

            while (isActive && !server.isClosed) {
                try {
                    val client = server.accept()
                    launch {
                        handleIncomingClient(client)
                    }
                } catch (e: Exception) {
                    if (isActive && !server.isClosed) {
                        Log.w(TAG, "Accept error: ${e.message}")
                    }
                }
            }
        }
    }

    private suspend fun handleIncomingClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = SOCKET_TIMEOUT_MS
                val remoteIp = client.inetAddress?.hostAddress.orEmpty()
                val input = BufferedInputStream(client.getInputStream())
                val headerLine = readHeaderLine(input) ?: return
                val parsed = WiSharePacket.fromJsonLine(headerLine, remoteIp) ?: return

                if (parsed.senderId == localDeviceId) return

                if (parsed.senderIp.isNotBlank()) {
                    upsertDevice(
                        WiShareDevice(
                            deviceId = parsed.senderId.ifBlank { "${parsed.senderIp}:${parsed.senderPort}" },
                            deviceName = parsed.senderName,
                            ipAddress = parsed.senderIp,
                            port = parsed.senderPort,
                            isOnline = true,
                            source = DeviceSource.NSD,
                            lastSeenAt = System.currentTimeMillis()
                        )
                    )
                }

                when (parsed.type) {
                    PacketType.TEXT_SHARE, PacketType.LIVE_UPDATE -> {
                        _incomingPackets.emit(parsed)
                    }

                    PacketType.FILE_SHARE -> {
                        if (parsed.fileSize in 1..MAX_FILE_BYTES) {
                            val savedFile = receiveBinaryAttachment(input, parsed.fileName, parsed.fileSize)
                            if (savedFile != null) {
                                _incomingPackets.emit(
                                    parsed.copy(localFilePath = savedFile.absolutePath)
                                )
                            }
                        }
                    }

                    PacketType.HELLO, PacketType.PING -> Unit
                }
            } catch (e: Exception) {
                Log.w(TAG, "Client read failed: ${e.message}")
            }
        }
    }

    private fun readHeaderLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var count = 0
        val maxHeaderBytes = 65536
        while (count < maxHeaderBytes) {
            val b = input.read()
            if (b == -1) break
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                baos.write(b)
            }
            count++
        }
        val line = baos.toString(Charsets.UTF_8.name())
        return line.takeIf { it.isNotBlank() }
    }

    private fun receiveBinaryAttachment(
        input: BufferedInputStream,
        rawFileName: String,
        expectedSize: Long
    ): File? {
        val receivedDir = File(appContext.filesDir, "received").apply { mkdirs() }
        // Path traversal prevention: strip directory separators and sanitize filename
        val baseName = File(rawFileName).name
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .take(80)
            .ifBlank { "shared_file" }
        val targetFile = File(receivedDir, "${System.currentTimeMillis()}_$baseName")
        if (!targetFile.canonicalPath.startsWith(receivedDir.canonicalPath + File.separator)) {
            return null
        }

        val buffer = ByteArray(16 * 1024)
        var remaining = expectedSize
        return try {
            FileOutputStream(targetFile).use { fos ->
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read == -1) break
                    fos.write(buffer, 0, read)
                    remaining -= read
                }
                fos.flush()
            }
            if (remaining == 0L) targetFile else {
                targetFile.delete()
                null
            }
        } catch (e: Exception) {
            targetFile.delete()
            Log.w(TAG, "Failed receiving file: ${e.message}")
            null
        }
    }

    private fun sendTcpPacket(ip: String, port: Int, packet: WiSharePacket): Result<Unit> {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), SOCKET_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val writer = PrintWriter(socket.getOutputStream().bufferedWriter(Charsets.UTF_8), true)
                writer.println(packet.toJsonLine())
                writer.flush()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sendTcpFilePacket(
        ip: String,
        port: Int,
        packet: WiSharePacket,
        fileUri: Uri,
        onBytesSent: (Long) -> Unit = {}
    ): Result<Unit> {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), SOCKET_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val out = socket.getOutputStream()
                val headerBytes = (packet.toJsonLine() + "\n").toByteArray(Charsets.UTF_8)
                out.write(headerBytes)
                val stream = appContext.contentResolver.openInputStream(fileUri)
                    ?: return Result.failure(IllegalStateException("Could not open selected file"))
                stream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var sentBytes = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        sentBytes += read
                        onBytesSent(sentBytes)
                    }
                }
                out.flush()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun startNetworkMonitorAndReconnectLoop() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            while (isActive) {
                refreshLocalIpState()
                if (autoReconnectEnabled) {
                    pingKnownDevices()
                }
                delay(8000L)
            }
        }
    }

    private fun pingKnownDevices() {
        val status = _networkStatus.value
        if (status.localIp.isBlank() || !status.isServerRunning) return
        val peers = deviceMap.values.toList()
        val ping = WiSharePacket(
            type = PacketType.PING,
            senderId = localDeviceId,
            senderName = localDeviceName,
            senderIp = status.localIp,
            senderPort = status.localPort
        )
        for (peer in peers) {
            if (!peer.isOnline && autoReconnectEnabled) {
                val res = sendTcpPacket(peer.ipAddress, peer.port, ping)
                if (res.isSuccess) {
                    upsertDevice(peer.copy(isOnline = true, lastSeenAt = System.currentTimeMillis(), source = DeviceSource.RECONNECTED))
                }
            }
        }
    }

    private fun refreshLocalIpState(
        port: Int = _networkStatus.value.localPort,
        running: Boolean = _networkStatus.value.isServerRunning
    ) {
        val (ip, mode) = detectLocalIpAndMode()
        _networkStatus.value = _networkStatus.value.copy(
            isServerRunning = running,
            localIp = ip,
            localPort = port,
            networkMode = mode
        )
    }

    private fun detectLocalIpAndMode(): Pair<String, String> {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            var hotspotIp: String? = null
            var wifiIp: String? = null
            var otherIp: String? = null

            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val hostAddr = addr.hostAddress ?: continue
                        when {
                            name.startsWith("ap") || name.contains("tether") || name.contains("softap") -> hotspotIp = hostAddr
                            name.startsWith("wlan") || name.startsWith("swlan") -> wifiIp = hostAddr
                            else -> if (otherIp == null) otherIp = hostAddr
                        }
                    }
                }
            }
            when {
                wifiIp != null -> wifiIp to "Wi-Fi"
                hotspotIp != null -> hotspotIp to "Hotspot"
                otherIp != null -> otherIp to "Local LAN"
                else -> "" to "Offline"
            }
        } catch (_: Exception) {
            "" to "Offline"
        }
    }

    private fun registerNsdService(port: Int) {
        if (nsdManager == null || port <= 0) return
        val sanitizedName = localDeviceName.replace(Regex("[^a-zA-Z0-9 _-]"), "").take(24).ifBlank { "WiShare" }
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "WiShare-$sanitizedName"
            serviceType = SERVICE_TYPE
            setPort(port)
            try {
                setAttribute("id", localDeviceId)
                setAttribute("name", localDeviceName)
            } catch (_: Exception) {
            }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.d(TAG, "NSD registered: ${info.serviceName}")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "registerService error: ${e.message}")
        }
    }

    private fun unregisterNsdService() {
        val listener = registrationListener ?: return
        registrationListener = null
        try {
            nsdManager?.unregisterService(listener)
        } catch (_: Exception) {
        }
    }

    private fun startNsdDiscovery() {
        if (nsdManager == null) return
        acquireMulticastLock()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _networkStatus.value = _networkStatus.value.copy(isDiscovering = true)
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_wishare")) return
                try {
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            Log.w(TAG, "Resolve failed $errorCode")
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val hostIp = serviceInfo.host?.hostAddress ?: return
                            val peerPort = serviceInfo.port
                            val attrId = try {
                                serviceInfo.attributes["id"]?.toString(Charsets.UTF_8)
                            } catch (_: Exception) { null }
                            val attrName = try {
                                serviceInfo.attributes["name"]?.toString(Charsets.UTF_8)
                            } catch (_: Exception) { null }

                            val status = _networkStatus.value
                            if (attrId == localDeviceId || (hostIp == status.localIp && peerPort == status.localPort)) {
                                return
                            }
                            val peerId = attrId?.takeIf { it.isNotBlank() } ?: "$hostIp:$peerPort"
                            val peerName = attrName?.takeIf { it.isNotBlank() }
                                ?: serviceInfo.serviceName.removePrefix("WiShare-").ifBlank { "WiShare Peer" }
                            upsertDevice(
                                WiShareDevice(
                                    deviceId = peerId,
                                    deviceName = peerName,
                                    ipAddress = hostIp,
                                    port = peerPort,
                                    isOnline = true,
                                    source = DeviceSource.NSD,
                                    lastSeenAt = System.currentTimeMillis()
                                )
                            )
                        }
                    })
                } catch (e: Exception) {
                    Log.w(TAG, "resolveService exception: ${e.message}")
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val lostLabel = service.serviceName.removePrefix("WiShare-")
                deviceMap.values.filter { it.deviceName == lostLabel }.forEach {
                    markDeviceOffline(it.deviceId)
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _networkStatus.value = _networkStatus.value.copy(isDiscovering = false)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _networkStatus.value = _networkStatus.value.copy(isDiscovering = false)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "discoverServices failed: ${e.message}")
        }
    }

    private fun stopNsdDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        try {
            nsdManager?.stopServiceDiscovery(listener)
        } catch (_: Exception) {
        }
        _networkStatus.value = _networkStatus.value.copy(isDiscovering = false)
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("WiShareMulticastLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun upsertDevice(device: WiShareDevice) {
        deviceMap[device.deviceId] = device
        emitDevices()
    }

    private fun markDeviceOffline(deviceId: String) {
        val existing = deviceMap[deviceId] ?: return
        deviceMap[deviceId] = existing.copy(isOnline = false)
        emitDevices()
    }

    private fun emitDevices() {
        _discoveredDevices.value = deviceMap.values.sortedWith(
            compareByDescending<WiShareDevice> { it.isOnline }
                .thenByDescending { it.lastSeenAt }
        )
    }
}
