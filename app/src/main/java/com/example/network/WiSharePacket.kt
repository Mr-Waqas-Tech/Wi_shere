package com.example.network

import org.json.JSONObject
import java.util.UUID

enum class PacketType {
    TEXT_SHARE,
    LIVE_UPDATE,
    FILE_SHARE,
    HELLO,
    PING
}

enum class ShareMode {
    BROADCAST,
    DIRECT
}

data class WiSharePacket(
    val type: PacketType,
    val senderId: String,
    val senderName: String,
    val senderIp: String,
    val senderPort: Int,
    val messageId: String = UUID.randomUUID().toString().take(12),
    val noteTitle: String = "",
    val text: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val fileSize: Long = 0L,
    val localFilePath: String = "",
    val mode: ShareMode = ShareMode.BROADCAST,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toJsonLine(): String {
        val obj = JSONObject().apply {
            put("type", type.name)
            put("senderId", senderId)
            put("senderName", senderName)
            put("senderIp", senderIp)
            put("senderPort", senderPort)
            put("messageId", messageId)
            put("noteTitle", noteTitle)
            put("text", text)
            put("fileName", fileName)
            put("mimeType", mimeType)
            put("fileSize", fileSize)
            put("mode", mode.name)
            put("timestamp", timestamp)
        }
        return obj.toString()
    }

    companion object {
        fun fromJsonLine(raw: String, fallbackRemoteIp: String): WiSharePacket? {
            return try {
                val obj = JSONObject(raw)
                val typeStr = obj.optString("type", PacketType.TEXT_SHARE.name)
                val type = PacketType.entries.firstOrNull { it.name == typeStr } ?: PacketType.TEXT_SHARE
                val modeStr = obj.optString("mode", ShareMode.BROADCAST.name)
                val mode = ShareMode.entries.firstOrNull { it.name == modeStr } ?: ShareMode.BROADCAST
                val senderIp = obj.optString("senderIp", "").ifBlank { fallbackRemoteIp }
                WiSharePacket(
                    type = type,
                    senderId = obj.optString("senderId", senderIp),
                    senderName = obj.optString("senderName", "WiShare Peer"),
                    senderIp = senderIp,
                    senderPort = obj.optInt("senderPort", WiShareNetworkManager.DEFAULT_PORT),
                    messageId = obj.optString("messageId", UUID.randomUUID().toString().take(12)),
                    noteTitle = obj.optString("noteTitle", ""),
                    text = obj.optString("text", ""),
                    fileName = obj.optString("fileName", ""),
                    mimeType = obj.optString("mimeType", "application/octet-stream"),
                    fileSize = obj.optLong("fileSize", 0L),
                    mode = mode,
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

enum class DeviceSource {
    NSD,
    MANUAL,
    QR,
    RECONNECTED
}

data class WiShareDevice(
    val deviceId: String,
    val deviceName: String,
    val ipAddress: String,
    val port: Int,
    val isOnline: Boolean = true,
    val source: DeviceSource = DeviceSource.NSD,
    val lastSeenAt: Long = System.currentTimeMillis()
)
