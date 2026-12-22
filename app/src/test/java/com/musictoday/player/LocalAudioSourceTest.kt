package com.musictoday.player

import com.musictoday.data.local.Download
import com.musictoday.data.local.DownloadStatus
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes unit [LocalAudioSource] (D2, 2026-12-22): file lagu yang sudah
 * diunduh bisa di-resolve jadi [StreamInfo] lokal (URI `file:`), file
 * hilang → [LocalFileMissingException], belum diunduh → throw.
 *
 * Murni JVM (File temp + model [Download]) — tanpa Room/Android.
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak — temuan 2026-12-21). Satu-satunya
 * pembuktian adalah CI GitHub Actions; semua tes di file ini belum
 * terbukti lolos sampai CI hijau.
 */
class LocalAudioSourceTest {

    private fun download(
        songId: String,
        filePath: String?,
        status: String = DownloadStatus.COMPLETED,
    ) = Download(
        songId = songId,
        filePath = filePath,
        fileSize = 1234L,
        downloadedSize = 1234L,
        status = status,
        progress = 100,
        startedAt = 0L,
        completedAt = 0L,
        quality = "opus",
        lyricsPlain = null,
        lyricsSynced = null,
        thumbnailUrl = null,
    )

    private fun tempAudioFile(): File =
        File.createTempFile("lagu-lokal-", ".opus").apply {
            deleteOnExit()
            writeBytes(byteArrayOf(1, 2, 3))
        }

    @Test
    fun getAudio_fileAda_mengembalikanUriFileTanpaJaringan() {
        val file = tempAudioFile()
        val source = LocalAudioSource { id ->
            if (id == "song-1") download("song-1", file.absolutePath) else null
        }

        val info = source.getAudio("song-1")

        assertTrue(info.url.startsWith("file:"))
        assertTrue(info.url.contains(file.name))
        // File lokal tidak kedaluwarsa: resolve repository tidak me-refresh-nya.
        assertTrue(info.expiresInSeconds > 3600L)
        assertEquals(0, info.itag)
    }

    @Test
    fun getAudioValidated_infoLokal_lolosGuard() {
        val file = tempAudioFile()
        val source = LocalAudioSource { download("song-1", file.absolutePath) }

        val info = source.getAudioValidated("song-1")

        assertTrue(info.url.isNotBlank())
        assertTrue(info.expiresInSeconds >= 0)
    }

    @Test
    fun getAudio_fileHilang_melemparLocalFileMissingException() {
        val gone = File("/tmp/tidak-ada-lagu-d2.opus")
        val source = LocalAudioSource { download("song-1", gone.absolutePath) }

        val thrown = assertThrows(LocalFileMissingException::class.java) {
            source.getAudio("song-1")
        }
        assertEquals("song-1", thrown.songId)
        assertTrue(thrown.message!!.contains("tidak ditemukan"))
    }

    @Test
    fun getAudio_filePathNull_melemparLocalFileMissingException() {
        val source = LocalAudioSource { download("song-1", null) }

        assertThrows(LocalFileMissingException::class.java) {
            source.getAudio("song-1")
        }
    }

    @Test
    fun getAudio_belumDiunduh_melemparBukanMengembalikanUrlKosong() {
        val source = LocalAudioSource { null }

        assertThrows(IllegalStateException::class.java) {
            source.getAudio("song-1")
        }
    }

    @Test
    fun getAudio_unduhanBelumSelesai_tidakDiputarLokal() {
        val file = tempAudioFile()
        val source = LocalAudioSource {
            download("song-1", file.absolutePath, DownloadStatus.DOWNLOADING)
        }

        assertThrows(IllegalStateException::class.java) {
            source.getAudio("song-1")
        }
        assertFalse(source.isLocallyAvailable("song-1"))
        assertFalse(source.isFileMissing("song-1"))
    }

    @Test
    fun resolveLocal_tigaKeadaan_dibedakan() {
        val file = tempAudioFile()
        val byId = mapOf(
            "ada" to download("ada", file.absolutePath),
            "hilang" to download("hilang", "/tmp/tidak-ada-lagu-d2.opus"),
        )
        val source = LocalAudioSource { byId[it] }

        assertTrue(source.resolveLocal("ada") is LocalResolution.Available)
        assertTrue(source.resolveLocal("hilang") is LocalResolution.Missing)
        assertTrue(source.resolveLocal("lain") is LocalResolution.NotDownloaded)
        assertTrue(source.isLocallyAvailable("ada"))
        assertTrue(source.isFileMissing("hilang"))
        assertFalse(source.isLocallyAvailable("hilang"))
        assertFalse(source.isFileMissing("ada"))
    }
}
