package com.musictoday.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Database Room aplikasi. Nama database "music_today_database" mengikuti
 * APK asli (ANALYSIS.md §3.1); skema tidak di-export (exportSchema=false).
 */
@Database(
    entities = [
        SongEntity::class,
        FavoriteEntity::class,
        HistoryEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        QueueEntity::class,
        DownloadEntity::class,
    ],
    // v2 (putaran revisi 2, M14): kolom streamUrl/streamUrlExpiry dihapus
    // dari SongEntity. Belum ada rilis ke pengguna, jadi migrasi destruktif
    // di getInstance() cukup — tidak ada DB produksi yang perlu diselamatkan.
    version = 2,
    exportSchema = false,
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playlistSongDao(): PlaylistSongDao
    abstract fun queueDao(): QueueDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        const val DATABASE_NAME = "music_today_database"

        @Volatile
        private var INSTANCE: MusicDatabase? = null

        fun getInstance(context: Context): MusicDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicDatabase::class.java,
                    DATABASE_NAME,
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
