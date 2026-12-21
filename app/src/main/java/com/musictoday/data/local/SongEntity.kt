package com.musictoday.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Model lagu minimal yang dipakai antar lapisan (Task 4).
 * Dipetakan ke [SongEntity]; kolom `artist`/`album` di tabel memakai nama
 * kolom persis seperti skema APK asli (ANALYSIS.md §3.1).
 */
data class Song(
    val id: String,
    val title: String,
    val artistName: String,
    val albumName: String,
    val durationSeconds: Int,
    val thumbnailUrl: String?,
)

/**
 * Tabel `songs`: katalog lagu yang pernah diputar / diunduh.
 * Kolom mengikuti skema APK asli (ANALYSIS.md §3.1): id PK, title, artist,
 * artistId, album, albumId, durationSeconds, thumbnailUrl, explicit, plays,
 * downloadedPath, isDownloaded, downloadedAt, localThumbnailPath,
 * artistThumbnailUrl. Kolom `streamUrl`/`streamUrlExpiry` DIHAPUS
 * (perbaikan M14): tidak pernah dibaca/ditulis siapa pun — URL stream
 * tidak pernah di-cache (kontrak Task 2), jadi kolomnya mati.
 */
@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "artist") val artistName: String,
    val artistId: String? = null,
    @ColumnInfo(name = "album") val albumName: String,
    val albumId: String? = null,
    val durationSeconds: Int,
    val thumbnailUrl: String? = null,
    val explicit: Boolean = false,
    val plays: Int = 0,
    val downloadedPath: String? = null,
    val isDownloaded: Boolean = false,
    val downloadedAt: Long? = null,
    val localThumbnailPath: String? = null,
    val artistThumbnailUrl: String? = null,
)

fun Song.toEntity(): SongEntity = SongEntity(
    id = id,
    title = title,
    artistName = artistName,
    albumName = albumName,
    durationSeconds = durationSeconds,
    thumbnailUrl = thumbnailUrl,
)

fun SongEntity.toSong(): Song = Song(
    id = id,
    title = title,
    artistName = artistName,
    albumName = albumName,
    durationSeconds = durationSeconds,
    thumbnailUrl = thumbnailUrl,
)
