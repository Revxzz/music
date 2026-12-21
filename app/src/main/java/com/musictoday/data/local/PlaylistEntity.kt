package com.musictoday.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Model playlist buatan pengguna (dipakai [PlaylistWithSongs]).
 */
data class Playlist(
    val id: Long,
    val name: String,
    val description: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val coverImageUrl: String?,
)

/** Satu playlist beserta lagu-lagunya, terurut sesuai posisi di playlist. */
data class PlaylistWithSongs(
    val playlist: Playlist,
    val songs: List<Song>,
)

/**
 * Tabel `playlists`: playlist buatan pengguna.
 * Skema APK asli (ANALYSIS.md §3.1): `id` AUTOINCREMENT PK, name,
 * description, createdAt, updatedAt, coverImageUrl.
 */
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val coverImageUrl: String? = null,
)

fun PlaylistEntity.toPlaylist(): Playlist = Playlist(
    id = id,
    name = name,
    description = description,
    createdAt = createdAt,
    updatedAt = updatedAt,
    coverImageUrl = coverImageUrl,
)
