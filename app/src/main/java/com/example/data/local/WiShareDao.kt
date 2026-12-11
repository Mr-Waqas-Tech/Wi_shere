package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WiShareDao {
    // --- Notes ---
    @Query("SELECT * FROM local_notes ORDER BY updatedAt DESC")
    fun observeNotes(): Flow<List<LocalNoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: LocalNoteEntity): Long

    @Update
    suspend fun updateNote(note: LocalNoteEntity)

    @Query("DELETE FROM local_notes WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: Long)

    // --- History ---
    @Query("SELECT * FROM share_history ORDER BY timestamp DESC")
    fun observeAllHistory(): Flow<List<ShareHistoryEntity>>

    @Query(
        """
        SELECT * FROM share_history
        WHERE content LIKE '%' || :query || '%'
           OR title LIKE '%' || :query || '%'
           OR senderName LIKE '%' || :query || '%'
           OR targetName LIKE '%' || :query || '%'
        ORDER BY timestamp DESC
        """
    )
    fun searchHistory(query: String): Flow<List<ShareHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: ShareHistoryEntity): Long

    @Query("DELETE FROM share_history WHERE id = :id")
    suspend fun deleteHistoryById(id: Long)

    @Query("DELETE FROM share_history")
    suspend fun clearAllHistory()

    // --- Known Peers (Auto-Reconnect) ---
    @Query("SELECT * FROM known_peers ORDER BY lastSeenAt DESC")
    fun observeKnownPeers(): Flow<List<KnownPeerEntity>>

    @Query("SELECT * FROM known_peers ORDER BY lastSeenAt DESC")
    suspend fun getKnownPeersSnapshot(): List<KnownPeerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKnownPeer(peer: KnownPeerEntity)

    @Query("DELETE FROM known_peers WHERE peerId = :peerId")
    suspend fun removeKnownPeer(peerId: String)
}
