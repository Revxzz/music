package com.musictoday.data.local

import androidx.room.withTransaction
import java.io.File

/**
 * Satu-satunya pintu masuk Task 5 ke library lokal (favorit, riwayat,
 * playlist, antrean, unduhan). Signature di sini adalah kontrak antar-task;
 * jangan diubah sepihak.
 *
 * Catatan: lagu yang difavoritkan / masuk riwayat / playlist / antrean
 * selalu disimpan dulu ke tabel `songs` (insert-if-absent) agar join DAO
 * tidak kehilangan baris, dan agar cache stream/download di baris itu
 * tidak tertimpa oleh REPLACE.
 */
class LibraryRepository(private val db: MusicDatabase) {

    suspend fun addFavorite(song: Song) {
        db.songDao().insertIfAbsent(song.toEntity())
        db.favoriteDao().insert(FavoriteEntity(songId = song.id))
    }

    suspend fun removeFavorite(songId: String) {
        db.favoriteDao().delete(songId)
    }

    suspend fun isFavorite(songId: String): Boolean {
        return db.favoriteDao().isFavorite(songId)
    }

    suspend fun getFavorites(): List<Song> {
        return db.favoriteDao().getFavoriteSongs().map { it.toSong() }
    }

    suspend fun addHistory(song: Song, playedAt: Long = System.currentTimeMillis()) {
        // M4: baca playCount + upsert harus atomik — dua pemanggilan
        // bersamaan tidak boleh kehilangan satu increment.
        // M15: playedAt bisa disuntik agar tes tidak bergantung pada jeda
        // jam sistem (dulu Thread.sleep(10) di tes).
        db.withTransaction {
            db.songDao().insertIfAbsent(song.toEntity())
            val existing = db.historyDao().getById(song.id)
            db.historyDao().upsert(
                HistoryEntity(
                    songId = song.id,
                    playedAt = playedAt,
                    playCount = (existing?.playCount ?: 0) + 1,
                ),
            )
        }
    }

    suspend fun getHistory(limit: Int = 50): List<Song> {
        return db.historyDao().getHistorySongs(limit).map { it.toSong() }
    }

    suspend fun createPlaylist(name: String): Long {
        return db.playlistDao().insert(PlaylistEntity(name = name))
    }

    suspend fun addToPlaylist(playlistId: Long, song: Song) {
        // M4: getMaxPosition()+1 lalu insert harus atomik — bila tidak,
        // dua panggilan bersamaan menghitung posisi yang sama.
        db.withTransaction {
            db.songDao().insertIfAbsent(song.toEntity())
            val position = db.playlistSongDao().getMaxPosition(playlistId) + 1
            db.playlistSongDao().insert(
                PlaylistSongEntity(playlistId = playlistId, songId = song.id, position = position),
            )
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        // M9: hapus lagu-lagu playlist dalam transaksi yang sama dengan
        // hapus playlistnya — bila tidak, baris playlist_songs jadi yatim.
        db.withTransaction {
            db.playlistSongDao().deleteSongsForPlaylist(playlistId)
            db.playlistDao().delete(playlistId)
        }
    }

    suspend fun getPlaylists(): List<PlaylistWithSongs> {
        // M10: dulu N+1 query (satu getSongsForPlaylist per playlist).
        // Kini 2 query total: semua playlist + semua lagu semua playlist
        // dalam satu JOIN, lalu dikelompokkan di memori (urutan posisi
        // di dalam playlist tetap terjaga oleh ORDER BY di DAO).
        val playlists = db.playlistDao().getAll()
        val songsByPlaylist = db.playlistSongDao().getAllSongsByPlaylist()
            .groupBy({ it.playlistId }, { it.song.toSong() })
        return playlists.map { playlist ->
            PlaylistWithSongs(
                playlist = playlist.toPlaylist(),
                songs = songsByPlaylist[playlist.id].orEmpty(),
            )
        }
    }

    suspend fun getQueue(): List<Song> {
        return db.queueDao().getQueueSongs().map { it.toSong() }
    }

    suspend fun enqueue(song: Song) {
        // M4: sama seperti addToPlaylist — getMaxPosition()+1 lalu insert
        // harus atomik agar dua enqueue bersamaan tidak berbagi posisi.
        db.withTransaction {
            db.songDao().insertIfAbsent(song.toEntity())
            val position = db.queueDao().getMaxPosition() + 1
            db.queueDao().insert(QueueEntity(songId = song.id, position = position))
        }
    }

    suspend fun clearQueue() {
        db.queueDao().clear()
    }

    suspend fun markDownloaded(songId: String, filePath: String) {
        val now = System.currentTimeMillis()
        val file = File(filePath)
        val size = if (file.exists()) file.length() else 0L
        val existing = db.downloadDao().getBySongId(songId)
        db.downloadDao().upsert(
            (existing ?: DownloadEntity(songId = songId, startedAt = now)).copy(
                filePath = filePath,
                fileSize = size,
                downloadedSize = size,
                status = DownloadStatus.COMPLETED,
                progress = 100,
                completedAt = now,
            ),
        )
        db.songDao().markDownloaded(songId, filePath, now)
    }

    suspend fun getDownloads(): List<Download> {
        return db.downloadDao().getAll().map { it.toDownload() }
    }
}
