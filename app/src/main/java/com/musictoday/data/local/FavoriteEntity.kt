package com.musictoday.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Tabel `favorites`: lagu favorit.
 * Skema APK asli (ANALYSIS.md §3.1): `songId` PK, addedAt.
 */
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val songId: String,
    val addedAt: Long = System.currentTimeMillis(),
)
