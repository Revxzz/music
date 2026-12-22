package com.musictoday.player

import com.musictoday.data.local.Download
import com.musictoday.data.local.DownloadStatus
import java.io.File

/**
 * File lagu yang sudah diunduh tidak ditemukan di perangkat, padahal
 * baris `downloads`-nya berstatus COMPLETED (file dihapus manual /
 * storage dibersihkan / path pindah).
 *
 * Dipakai [LocalAudioSource] + [PlayerRepository]: pemutar TIDAK boleh
 * jatuh diam-diam ke streaming (user mengetuk unduhan karena ingin
 * offline, dan streaming diam-diam memakai kuota), dan TIDAK boleh
 * crash — [PlayerRepository.errorMessageFor] memetakan exception ini
 * ke pesan Indonesia "File lagu tidak ditemukan di perangkat. Unduh
 * ulang lagu ini." Pesan yang sama disimpan di exception ini supaya
 * pemanggil yang tidak lewat repository tetap punya pesan yang ramah.
 */
class LocalFileMissingException(val songId: String) : IllegalStateException(
    "File lagu $songId tidak ditemukan di perangkat. Unduh ulang lagu ini.",
)

/**
 * Hasil resolve satu lagu terhadap daftar unduhan ([LocalAudioSource]).
 * Satu pemanggilan [LocalAudioSource.resolveLocal] = satu lookup, supaya
 * pemutar tidak menanyakan DB tiga kali (ada? hilang? file-nya?) untuk
 * satu lagu.
 */
sealed class LocalResolution {
    /** Tidak ada unduhan COMPLETED untuk lagu ini — putar streaming seperti biasa. */
    object NotDownloaded : LocalResolution()

    /** Ada baris COMPLETED tapi file-nya tidak ada — error ramah, bukan streaming. */
    object Missing : LocalResolution()

    /** File ada di perangkat — putar file lokal, tanpa jaringan. */
    data class Available(val info: StreamInfo) : LocalResolution()
}

/**
 * [AudioSource] untuk file lagu yang sudah diunduh (D2, 2026-12-22):
 * sumber audio lokal dari `filesDir/downloads/<songId>.<ext>` yang
 * ditulis [DownloadWorker], dibaca lewat baris `downloads`
 * ([LibraryRepository.getDownload]).
 *
 * Mengikuti pola [AudioSource] yang sudah ada:
 * - `getAudio(id)` mengembalikan [StreamInfo] dengan `url` = URI `file:`
 *   file lokal (ExoPlayer/`MediaItem.fromUri` menerima URI `file:`),
 *   `expiresInSeconds` = [Long.MAX_VALUE] (file lokal tidak kedaluwarsa
 *   — [PlayerRepository.resolveStream] tidak me-refresh-nya), dan
 *   `itag` = 0 ("tidak ada itag", seperti stream tanpa itag).
 * - Gagal → throw, tidak pernah mengembalikan `StreamInfo` kosong:
 *   belum diunduh → `IllegalStateException`; unduhan belum selesai →
 *   `IllegalStateException`; file hilang → [LocalFileMissingException].
 * - Tidak ada I/O jaringan, tidak ada cache URL — file dibaca dari disk
 *   saat diputar. Blocking ringan (satu lookup + `File.exists()`),
 *   jadi dipanggil di luar main thread seperti `getAudio` lainnya.
 *
 * `lookup` adalah fungsi murni `(songId) -> Download?` supaya kelas ini
 * bisa dites di JVM tanpa Room/Android: produksi memasok lookup yang
 * membaca `LibraryRepository.getDownload` (lihat
 * `PlaybackService.getEngine`).
 */
class LocalAudioSource(
    private val lookup: (String) -> Download?,
) : AudioSource {

    /**
     * Resolve satu lagu terhadap daftar unduhan — satu lookup saja.
     * Dipakai [PlayerRepository] supaya keputusan lokal-vs-streaming
     * tidak menanyakan DB berulang kali.
     */
    fun resolveLocal(songId: String): LocalResolution {
        val download = lookup(songId) ?: return LocalResolution.NotDownloaded
        if (download.status != DownloadStatus.COMPLETED) {
            return LocalResolution.NotDownloaded
        }
        val path = download.filePath
        val file = path?.takeIf { it.isNotBlank() }?.let(::File)
        if (file == null || !file.exists()) return LocalResolution.Missing
        return LocalResolution.Available(
            StreamInfo(
                url = file.toURI().toString(),
                expiresInSeconds = Long.MAX_VALUE,
                itag = 0,
            ),
        )
    }

    /** True bila file lagu ini ada di perangkat dan siap diputar offline. */
    fun isLocallyAvailable(songId: String): Boolean =
        resolveLocal(songId) is LocalResolution.Available

    /** True bila unduhannya tercatat COMPLETED tapi file-nya sudah tidak ada. */
    fun isFileMissing(songId: String): Boolean =
        resolveLocal(songId) is LocalResolution.Missing

    override fun getAudio(id: String): StreamInfo = when (val resolved = resolveLocal(id)) {
        is LocalResolution.Available -> resolved.info
        LocalResolution.Missing -> throw LocalFileMissingException(id)
        LocalResolution.NotDownloaded -> throw IllegalStateException(
            "Lagu $id belum diunduh ke perangkat",
        )
    }
}
