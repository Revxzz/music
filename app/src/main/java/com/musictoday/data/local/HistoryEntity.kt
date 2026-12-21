package com.musictoday.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Tabel `history`: riwayat pemutaran.
 * Skema APK asli (ANALYSIS.md §3.1): `songId` PK, playedAt, playCount.
 */
@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey val songId: String,
    val playedAt: Long = System.currentTimeMillis(),
    val playCount: Int = 1,
)
