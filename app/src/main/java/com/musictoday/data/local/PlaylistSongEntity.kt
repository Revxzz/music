package com.musictoday.data.local

import androidx.room.Entity

/**
 * Tabel `playlist_songs`: isi playlist.
 * Skema APK asli (ANALYSIS.md §3.1): PK(`playlistId`, `songId`),
 * position, addedAt.
 */
@Entity(tableName = "playlist_songs", primaryKeys = ["playlistId", "songId"])
data class PlaylistSongEntity(
    val playlistId: Long,
    val songId: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
)
