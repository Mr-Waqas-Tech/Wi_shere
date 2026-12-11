package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "local_notes")
data class LocalNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "share_history")
data class ShareHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val content: String,
    val senderName: String,
    val targetName: String,
    val direction: String, // "SENT", "RECEIVED", "SAVED"
    val shareMode: String, // "BROADCAST", "DIRECT", "LOCAL"
    val timestamp: Long = System.currentTimeMillis(),
    val attachmentPath: String? = null,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
    val attachmentSize: Long = 0L
)

@Entity(tableName = "known_peers")
data class KnownPeerEntity(
    @PrimaryKey val peerId: String,
    val deviceName: String,
    val ipAddress: String,
    val port: Int,
    val lastSeenAt: Long = System.currentTimeMillis()
)
