package com.musictoday.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Tabel `queue`: antrean putar yang disimpan.
 * Skema APK asli (ANALYSIS.md §3.1): `id` AUTOINCREMENT PK, songId,
 * position, addedAt.
 */
@Entity(tableName = "queue")
data class QueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
)
