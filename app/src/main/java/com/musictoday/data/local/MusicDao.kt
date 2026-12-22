package com.musictoday.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SongDao {
    /** Sisipkan lagu baru; abaikan bila id sudah ada (metadata cache dipertahankan). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(song: SongEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(song: SongEntity)

    @Query("SELECT * FROM songs WHERE id = :songId")
    suspend fun getById(songId: String): SongEntity?

    @Query(
        "UPDATE songs SET downloadedPath = :filePath, isDownloaded = 1, " +
            "downloadedAt = :downloadedAt WHERE id = :songId",
    )
    suspend fun markDownloaded(songId: String, filePath: String, downloadedAt: Long)
}

@Dao
interface FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE songId = :songId")
    suspend fun delete(songId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE songId = :songId)")
    suspend fun isFavorite(songId: String): Boolean

    @Query(
        "SELECT s.* FROM songs s INNER JOIN favorites f ON s.id = f.songId " +
            // addedAt beresolusi milidetik: dua favorit yang ditambah dalam
            // milidetik yang sama seri — rowid (urutan sisip) memecah seri
            // supaya "terbaru dulu" tetap deterministik.
            "ORDER BY f.addedAt DESC, f.rowid DESC",
    )
    suspend fun getFavoriteSongs(): List<SongEntity>
}

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: HistoryEntity)

    @Query("SELECT * FROM history WHERE songId = :songId")
    suspend fun getById(songId: String): HistoryEntity?

    @Query(
        "SELECT s.* FROM songs s INNER JOIN history h ON s.id = h.songId " +
            // playedAt beresolusi milidetik: dua lagu yang diputar dalam
            // milidetik yang sama seri — rowid memecah seri. Upsert
            // history memakai REPLACE, jadi rowid selalu mencerminkan
            // pemutaran terakhir (sama pola dengan FavoriteDao, 07:48).
            "ORDER BY h.playedAt DESC, h.rowid DESC LIMIT :limit",
    )
    suspend fun getHistorySongs(limit: Int): List<SongEntity>
}

@Dao
interface PlaylistDao {
    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    // createdAt beresolusi milidetik: dua playlist yang dibuat dalam
    // milidetik yang sama seri — id AUTOINCREMENT (monoton naik) memecah
    // seri supaya "terbaru dulu" tetap deterministik.
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC, id DESC")
    suspend fun getAll(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    suspend fun getById(playlistId: Long): PlaylistEntity?

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun delete(playlistId: Long)
}

@Dao
interface PlaylistSongDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: PlaylistSongEntity)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int

    @Query(
        "SELECT s.* FROM songs s INNER JOIN playlist_songs ps ON s.id = ps.songId " +
            "WHERE ps.playlistId = :playlistId ORDER BY ps.position ASC",
    )
    suspend fun getSongsForPlaylist(playlistId: Long): List<SongEntity>

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun delete(playlistId: Long, songId: String)

    /** Hapus semua lagu satu playlist (dipakai deletePlaylist, M9). */
    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun deleteSongsForPlaylist(playlistId: Long)

    /**
     * Semua lagu semua playlist dalam SATU query (perbaikan M10 — dulu
     * satu query per playlist / N+1). JOIN + ORDER BY posisi; pengelompokan
     * per playlistId dilakukan di LibraryRepository.
     */
    @Query(
        "SELECT ps.playlistId AS playlistId, s.* FROM playlist_songs ps " +
            "INNER JOIN songs s ON s.id = ps.songId " +
            "ORDER BY ps.playlistId, ps.position ASC",
    )
    suspend fun getAllSongsByPlaylist(): List<PlaylistSongPair>
}

/** Satu baris hasil JOIN playlist_songs × songs (untuk M10). */
data class PlaylistSongPair(
    val playlistId: Long,
    @Embedded val song: SongEntity,
)

@Dao
interface QueueDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: QueueEntity)

    @Query("SELECT COALESCE(MAX(position), -1) FROM queue")
    suspend fun getMaxPosition(): Int

    @Query(
        "SELECT s.* FROM songs s INNER JOIN queue q ON s.id = q.songId " +
            "ORDER BY q.position ASC",
    )
    suspend fun getQueueSongs(): List<SongEntity>

    @Query("DELETE FROM queue")
    suspend fun clear()
}

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query("SELECT * FROM downloads WHERE songId = :songId")
    suspend fun getBySongId(songId: String): DownloadEntity?

    // startedAt beresolusi milidetik: dua unduhan yang dimulai dalam
    // milidetik yang sama seri — rowid memecah seri (upsert REPLACE
    // memberi rowid baru, jadi rowid mencerminkan upsert terakhir).
    @Query("SELECT * FROM downloads ORDER BY startedAt DESC, rowid DESC")
    suspend fun getAll(): List<DownloadEntity>

    @Query("DELETE FROM downloads WHERE songId = :songId")
    suspend fun delete(songId: String)
}
