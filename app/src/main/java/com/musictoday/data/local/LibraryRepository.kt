package com.musictoday.data.local

import androidx.room.withTransaction
import java.io.File

/**
 * Satu-satunya pintu masuk Task 5 ke library lokal (favorit, riwayat,
 * playlist, antrean, unduhan). Signature di sini adalah kontrak antar-task;
 * jangan diubah sepihak.
 *
 * Class ini `open` (dan [getFavorites], [getHistory], [getPlaylists],
 * [getDownloads], [removeFavorite], [deletePlaylist], [createPlaylist],
 * [addToPlaylist], [getPlaylist], [removeFromPlaylist] `open`) supaya
 * tes dapat membuat stub yang melempar secara deterministik per jalur —
 * mensimulasikan kegagalan muat TIDAK bisa dilakukan dengan menutup
 * RoomDatabase, karena SQLiteOpenHelper membuka ulang DB in-memory yang
 * kosong beserta skemanya pada query berikutnya (lihat
 * LibraryViewModelTest). Metode yang di-`open` adalah yang dipakai jalur
 * error ViewModel playlist lokal + Library (B4/B5): tiap kegagalan DB
 * harus berujung pada state Error yang ramah, dan stub adalah
 * satu-satunya cara membuktikan jalur itu terpanggil saat runtime.
 *
 * Catatan: lagu yang difavoritkan / masuk riwayat / playlist / antrean
 * selalu disimpan dulu ke tabel `songs` (insert-if-absent) agar join DAO
 * tidak kehilangan baris, dan agar cache stream/download di baris itu
 * tidak tertimpa oleh REPLACE.
 */
open class LibraryRepository(private val db: MusicDatabase) {

    suspend fun addFavorite(song: Song) {
        // M4 (konsistensi): insert lagu + insert favorit harus atomik,
        // seperti addHistory/addToPlaylist/enqueue — sebelumnya dua
        // panggilan terpisah di luar transaksi.
        db.withTransaction {
            db.songDao().insertIfAbsent(song.toEntity())
            db.favoriteDao().insert(FavoriteEntity(songId = song.id))
        }
    }

    // G5 (2026-12-22): `open` khusus untuk testability — sama seperti
    // `getFavorites` (897ec6e): stub tes perlu membuat jalur gagal
    // removeFavorite/deletePlaylist/getHistory melempar secara
    // deterministik. Tanpa perubahan perilaku produksi.
    open suspend fun removeFavorite(songId: String) {
        db.favoriteDao().delete(songId)
    }

    suspend fun isFavorite(songId: String): Boolean {
        return db.favoriteDao().isFavorite(songId)
    }

    open suspend fun getFavorites(): List<Song> {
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

    open suspend fun getHistory(limit: Int = 50): List<Song> {
        return db.historyDao().getHistorySongs(limit).map { it.toSong() }
    }

    // open supaya tes dapat membuat stub yang melempar secara
    // deterministik (pola yang sama dengan getFavorites di atas).
    open suspend fun createPlaylist(name: String): Long {
        return db.playlistDao().insert(PlaylistEntity(name = name))
    }

    // open supaya tes dapat membuat stub yang melempar secara
    // deterministik (pola yang sama dengan getFavorites di atas).
    open suspend fun addToPlaylist(playlistId: Long, song: Song) {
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

    open suspend fun deletePlaylist(playlistId: Long) {
        // M9: hapus lagu-lagu playlist dalam transaksi yang sama dengan
        // hapus playlistnya — bila tidak, baris playlist_songs jadi yatim.
        db.withTransaction {
            db.playlistSongDao().deleteSongsForPlaylist(playlistId)
            db.playlistDao().delete(playlistId)
        }
    }

    open suspend fun getPlaylist(playlistId: Long): PlaylistWithSongs? {
        // C8: 2 query — playlist + lagu JOIN ORDER BY position (DAO).
        // Dipakai layar detail playlist lokal; sebelumnya tidak ada akses
        // satu-playlist (hanya getPlaylists() untuk semua), jadi tap
        // playlist di Library tidak bisa membuka detail apa pun.
        val entity = db.playlistDao().getById(playlistId) ?: return null
        val songs = db.playlistSongDao().getSongsForPlaylist(playlistId).map { it.toSong() }
        return PlaylistWithSongs(playlist = entity.toPlaylist(), songs = songs)
    }

    open suspend fun removeFromPlaylist(playlistId: Long, songId: String) {
        // Hapus satu lagu; celah posisi yang tertinggal tidak masalah —
        // urutan ditentukan ORDER BY position, bukan posisi berurutan.
        db.playlistSongDao().delete(playlistId, songId)
    }

    open suspend fun getPlaylists(): List<PlaylistWithSongs> {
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
        // Baca-ubah-tulis baris downloads + UPDATE baris songs harus
        // atomik: sebelumnya upsert dan markDownloaded bisa terpisah
        // bila salah satunya gagal di tengah jalan.
        val now = System.currentTimeMillis()
        val file = File(filePath)
        val size = if (file.exists()) file.length() else 0L
        db.withTransaction {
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
    }

    open suspend fun getDownloads(): List<Download> {
        return db.downloadDao().getAll().map { it.toDownload() }
    }

    /**
     * D2 (2026-12-22): satu baris unduhan untuk satu lagu, atau null
     * bila belum pernah diunduh. Dipakai [LocalAudioSource] (lewat
     * `PlaybackService.getEngine`) untuk me-resolve file lokal saat
     * memutar unduhan.
     */
    suspend fun getDownload(songId: String): Download? {
        return db.downloadDao().getBySongId(songId)?.toDownload()
    }
}
