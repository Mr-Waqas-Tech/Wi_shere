package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [LocalNoteEntity::class, ShareHistoryEntity::class, KnownPeerEntity::class],
    version = 2,
    exportSchema = false
)
abstract class WiShareDatabase : RoomDatabase() {
    abstract fun wiShareDao(): WiShareDao

    companion object {
        @Volatile
        private var INSTANCE: WiShareDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE share_history ADD COLUMN attachmentPath TEXT")
                db.execSQL("ALTER TABLE share_history ADD COLUMN attachmentName TEXT")
                db.execSQL("ALTER TABLE share_history ADD COLUMN attachmentMime TEXT")
                db.execSQL("ALTER TABLE share_history ADD COLUMN attachmentSize INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): WiShareDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WiShareDatabase::class.java,
                    "wishare_local.db"
                ).addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
