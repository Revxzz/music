package com.musictoday.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Nilai kolom `status` di tabel `downloads`. */
object DownloadStatus {
    const val PENDING = "PENDING"
    const val DOWNLOADING = "DOWNLOADING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

/** Model unduhan (dipakai [LibraryRepository.getDownloads]). */
data class Download(
    val songId: String,
    val filePath: String?,
    val fileSize: Long,
    val downloadedSize: Long,
    val status: String,
    val progress: Int,
    val startedAt: Long,
    val completedAt: Long?,
    val quality: String?,
    val lyricsPlain: String?,
    val lyricsSynced: String?,
    val thumbnailUrl: String?,
)

/**
 * Tabel `downloads`: status unduhan + lirik yang ikut diunduh.
 * Skema APK asli (ANALYSIS.md §3.1): `songId` PK, filePath, fileSize,
 * downloadedSize, status, progress, startedAt, completedAt, quality,
 * lyricsPlain, lyricsSynced, thumbnailUrl.
 */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val songId: String,
    val filePath: String? = null,
    val fileSize: Long = 0L,
    val downloadedSize: Long = 0L,
    val status: String = DownloadStatus.PENDING,
    val progress: Int = 0,
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    /** Label kualitas, mis. "opus" (file .opus 71 kbps, pilihan hemat Task 4). */
    val quality: String? = null,
    val lyricsPlain: String? = null,
    val lyricsSynced: String? = null,
    val thumbnailUrl: String? = null,
)

fun DownloadEntity.toDownload(): Download = Download(
    songId = songId,
    filePath = filePath,
    fileSize = fileSize,
    downloadedSize = downloadedSize,
    status = status,
    progress = progress,
    startedAt = startedAt,
    completedAt = completedAt,
    quality = quality,
    lyricsPlain = lyricsPlain,
    lyricsSynced = lyricsSynced,
    thumbnailUrl = thumbnailUrl,
)
