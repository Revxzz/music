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
 * Tes unit jalur putar-lokal di [PlayerRepository] (D2, 2026-12-22):
 * unduhan COMPLETED diputar dari file tanpa menyentuh [AudioSource]
 * streaming; file hilang → error Indonesia ramah (bukan crash, bukan
 * fallback streaming diam-diam); tanpa unduhan → streaming seperti dulu.
 *
 * Fake disalin polanya dari PlayerRepositoryTest (tidak ada fake bersama).
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak — temuan 2026-12-21). Satu-satunya
 * pembuktian adalah CI GitHub Actions; semua tes di file ini belum
 * terbukti lolos sampai CI hijau.
 */
class LocalPlaybackTest {

    private class FakeAudioSource(vararg infos: StreamInfo) : AudioSource {
        private val queue = ArrayDeque(infos.toList())
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return queue.removeFirst()
        }
    }

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
            playCalls++
        }

        override fun pause() {}
        override fun stop() {}
    }

    private class FakeScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle =
            SleepTimerHandle {}
    }

    private fun download(songId: String, filePath: String?) = Download(
        songId = songId,
        filePath = filePath,
        fileSize = 1234L,
        downloadedSize = 1234L,
        status = DownloadStatus.COMPLETED,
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

    private fun repoWithLocal(
        streaming: FakeAudioSource,
        downloads: Map<String, Download>,
    ): Pair<PlayerRepository, FakePlayer> {
        val player = FakePlayer()
        val local = LocalAudioSource { downloads[it] }
        val repo = PlayerRepository(
            audioSource = streaming,
            player = player,
            sleepTimerScheduler = FakeScheduler(),
            retryDelayMillis = 0,
            localAudioSource = local,
        )
        return repo to player
    }

    @Test
    fun play_fileLokalAda_streamingTidakDipanggil() {
        val file = tempAudioFile()
        val streaming = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream", expiresInSeconds = 3600, itag = 251),
        )
        val (repo, player) = repoWithLocal(
            streaming,
            mapOf("song-1" to download("song-1", file.absolutePath)),
        )

        repo.play("song-1")

        assertTrue(streaming.calls.isEmpty())
        assertEquals(1, player.urls.size)
        assertTrue(player.urls.single().startsWith("file:"))
        assertTrue(player.urls.single().contains(file.name))
        assertEquals(1, player.playCalls)
        assertTrue(repo.isPlaying)
    }

    @Test
    fun play_fileLokalAda_streamPrefetchedDiabaikanDemiLokal() {
        // ViewModel bisa membawa stream streaming (prefetch load) untuk
        // lagu yang ternyata juga terunduh: file lokal tetap menang —
        // pemutaran offline tidak boleh bergantung pada URL stream.
        val file = tempAudioFile()
        val streaming = FakeAudioSource()
        val (repo, player) = repoWithLocal(
            streaming,
            mapOf("song-1" to download("song-1", file.absolutePath)),
        )

        repo.playWithStream(
            "song-1",
            StreamInfo(url = "https://example.com/stream", expiresInSeconds = 3600, itag = 251),
        )

        assertTrue(streaming.calls.isEmpty())
        assertTrue(player.urls.single().startsWith("file:"))
        assertEquals(1, player.playCalls)
    }

    @Test
    fun play_fileHilang_errorRamahBukanCrashDanTanpaStreaming() {
        val streaming = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream", expiresInSeconds = 3600, itag = 251),
        )
        val (repo, player) = repoWithLocal(
            streaming,
            mapOf("song-1" to download("song-1", "/tmp/tidak-ada-lagu-d2.opus")),
        )

        val thrown = assertThrows(LocalFileMissingException::class.java) {
            repo.play("song-1")
        }
        assertEquals("song-1", thrown.songId)
        // Tidak ada fallback streaming diam-diam untuk unduhan yang hilang.
        assertTrue(streaming.calls.isEmpty())
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
        assertFalse(repo.isPlaying)
        // Jalur error bersama (I2): pesan Indonesia yang bisa ditampilkan.
        assertEquals(
            "File lagu tidak ditemukan di perangkat. Unduh ulang lagu ini.",
            repo.playbackError.value,
        )
    }

    @Test
    fun play_tanpaUnduhan_streamingSepertiDulu() {
        val streaming = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream", expiresInSeconds = 3600, itag = 251),
        )
        val (repo, player) = repoWithLocal(streaming, emptyMap())

        repo.play("song-1")

        assertEquals(listOf("song-1"), streaming.calls)
        assertEquals(listOf("https://example.com/stream"), player.urls)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun resolveStreamForSession_fileLokalAda_tanpaJaringan() {
        val file = tempAudioFile()
        val streaming = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream", expiresInSeconds = 3600, itag = 251),
        )
        val (repo, _) = repoWithLocal(
            streaming,
            mapOf("song-1" to download("song-1", file.absolutePath)),
        )

        val info = repo.resolveStreamForSession("song-1")

        assertTrue(streaming.calls.isEmpty())
        assertTrue(info.url.startsWith("file:"))
        assertEquals("song-1", repo.currentSongId)
    }

    @Test
    fun errorMessageFor_fileHilang_pesanUnduhUlang() {
        val repo = PlayerRepository(
            FakeAudioSource(),
            FakePlayer(),
            FakeScheduler(),
            retryDelayMillis = 0,
        )

        assertEquals(
            "File lagu tidak ditemukan di perangkat. Unduh ulang lagu ini.",
            repo.errorMessageFor(LocalFileMissingException("song-1")),
        )
    }

    @Test
    fun isLocallyAvailable_dan_isLocalFileMissing_membedakanKeadaan() {
        val file = tempAudioFile()
        val (repo, _) = repoWithLocal(
            FakeAudioSource(),
            mapOf(
                "ada" to download("ada", file.absolutePath),
                "hilang" to download("hilang", "/tmp/tidak-ada-lagu-d2.opus"),
            ),
        )

        assertTrue(repo.isLocallyAvailable("ada"))
        assertFalse(repo.isLocalFileMissing("ada"))
        assertFalse(repo.isLocallyAvailable("hilang"))
        assertTrue(repo.isLocalFileMissing("hilang"))
        assertFalse(repo.isLocallyAvailable("lain"))
        assertFalse(repo.isLocalFileMissing("lain"))
    }

    @Test
    fun tanpaLocalAudioSource_isLocalSelaluFalse() {
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream", expiresInSeconds = 3600, itag = 251),
            ),
            FakePlayer(),
            FakeScheduler(),
            retryDelayMillis = 0,
        )

        assertFalse(repo.isLocallyAvailable("song-1"))
        assertFalse(repo.isLocalFileMissing("song-1"))
        repo.play("song-1") // streaming biasa, tidak berubah
    }
}
