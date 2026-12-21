package com.musictoday.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Tes unit `PlayerRepository.resolveStreamForSession` (seam Media3
 * FR3-01, fix pass Kotlin — `PlaybackService` ditulis ulang di
 * `e572954`). Seam ini sebelumnya punya 0 tes: tidak ada satu pun
 * file tes yang memanggilnya. Tes di sini mengunci kontraknya dari
 * KDoc `PlayerRepository.kt:320-335`:
 *
 * - resolve stream (fetch + refresh M2 + tolak URL kosong) TANPA
 *   menyentuh player — sesi-lah yang memasang item ke player;
 * - state repository tetap disinkronkan (playing, currentId, posisi
 *   antrean, `onPlaybackStarted`);
 * - error dilempar apa adanya; `playbackError` TIDAK diisi di sini
 *   (pemanggil — `PlaybackService.SessionCallback` — yang mengisinya).
 *
 * Memakai fake AudioSource / Player / SleepTimerScheduler seperti
 * `PlayerRepositoryTest` — tanpa Android, tanpa waktu nyata.
 *
 * BELUM DIEKSEKUSI / BELUM TERVERIFIKASI: Gradle rusak di VM ini
 * (socket Java→Java loopback mati), jadi tes di file ini ditulis
 * saja, belum terbukti lolos. Ground truth adalah log CI
 * (`./gradlew :app:testDebugUnitTest`).
 */
class ResolveStreamForSessionTest {

    private class FakeAudioSource(vararg infos: StreamInfo) : AudioSource {
        private val queue = ArrayDeque(infos.toList())
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return queue.removeFirst()
        }
    }

    /** Fake yang selalu melempar (untuk jalur gagal). */
    private class ThrowingAudioSource(private val error: Throwable) : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            throw error
        }
    }

    /** Fake yang bisa melempar sekali lalu sukses (untuk #16). */
    private class FlakyAudioSource(private val actions: ArrayDeque<Any>) : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return when (val next = actions.removeFirst()) {
                is StreamInfo -> next
                is Throwable -> throw next
                else -> throw IllegalStateException("aksi fake tidak dikenal: $next")
            }
        }
    }

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
            playCalls++
        }

        override fun pause() {
            pauseCalls++
        }

        override fun stop() {
            stopCalls++
        }
    }

    private class FakeScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle {
            return SleepTimerHandle { }
        }
    }

    /** Stream SnapYT: itag 0 = "tidak ada itag" (null dari Rust → 0). */
    private fun snapytStream(url: String = "https://example.com/snapyt-stream") =
        StreamInfo(url = url, expiresInSeconds = 3600, itag = 0)

    private fun repo(
        audio: AudioSource,
        player: FakePlayer = FakePlayer(),
        onPlaybackStarted: (() -> Unit)? = null,
    ): PlayerRepository =
        PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0, onPlaybackStarted = onPlaybackStarted)

    @Test
    fun resolveStreamForSession_mengembalikanStreamTanpaMenyentuhPlayer() {
        val player = FakePlayer()
        val r = repo(FakeAudioSource(snapytStream()), player)

        val result = r.resolveStreamForSession("song-1")

        assertEquals(snapytStream(), result)
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
        assertEquals(0, player.pauseCalls)
        assertEquals(0, player.stopCalls)
    }

    @Test
    fun resolveStreamForSession_menandaiPlayingDanCurrentSongId() {
        val r = repo(FakeAudioSource(snapytStream()))

        r.resolveStreamForSession("song-1")

        assertTrue(r.isPlaying)
        assertEquals("song-1", r.currentSongId)
    }

    @Test
    fun resolveStreamForSession_menyinkronkanPosisiAntrean() {
        val r = repo(FakeAudioSource(snapytStream()))
        r.setQueue(listOf("song-1", "song-2", "song-3"))

        r.resolveStreamForSession("song-2")

        assertEquals("song-2", r.currentSongId)
        assertEquals("song-3", r.peekNextId())
        assertEquals("song-1", r.peekPreviousId())
    }

    @Test
    fun resolveStreamForSession_memanggilOnPlaybackStarted() {
        var started = 0
        val r = repo(FakeAudioSource(snapytStream()), onPlaybackStarted = { started++ })

        r.resolveStreamForSession("song-1")

        assertEquals(1, started)
    }

    @Test
    fun resolveStreamForSession_streamHampirKedaluwarsa_refreshSekali() {
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/basi", expiresInSeconds = 30, itag = 0),
            snapytStream(),
        )
        val r = repo(audio)

        val result = r.resolveStreamForSession("song-1")

        assertEquals(snapytStream(), result)
        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertTrue(r.isPlaying)
    }

    @Test
    fun resolveStreamForSession_refreshJugaBasi_melemparDanTidakMenandaiPlaying() {
        val player = FakePlayer()
        var started = 0
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/basi1", expiresInSeconds = 30, itag = 0),
            StreamInfo(url = "https://example.com/basi2", expiresInSeconds = 10, itag = 0),
        )
        val r = repo(audio, player, onPlaybackStarted = { started++ })

        assertThrows(IllegalStateException::class.java) {
            r.resolveStreamForSession("song-1")
        }
        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertFalse(r.isPlaying)
        assertNull(r.currentSongId)
        assertTrue(player.urls.isEmpty())
        assertEquals(0, started)
    }

    @Test
    fun resolveStreamForSession_urlKosong_melemparDanTidakMenandaiPlaying() {
        val player = FakePlayer()
        val r = repo(
            FakeAudioSource(StreamInfo(url = "", expiresInSeconds = 3600, itag = 0)),
            player,
        )

        assertThrows(IllegalArgumentException::class.java) {
            r.resolveStreamForSession("song-1")
        }
        assertFalse(r.isPlaying)
        assertNull(r.currentSongId)
        assertTrue(player.urls.isEmpty())
    }

    @Test
    fun resolveStreamForSession_audioGagal_melemparDanPlaybackErrorTetapNull() {
        // Kontrak KDoc: seam ini melempar apa adanya; yang mengisi
        // playbackError adalah pemanggil (PlaybackService). Jadi di sini
        // playbackError harus tetap null setelah kegagalan.
        val player = FakePlayer()
        var started = 0
        val audio = ThrowingAudioSource(IOException("jaringan mati"))
        val r = repo(audio, player, onPlaybackStarted = { started++ })

        assertThrows(IOException::class.java) {
            r.resolveStreamForSession("song-1")
        }
        // #16: satu retry untuk IOException, lalu tetap gagal.
        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertFalse(r.isPlaying)
        assertNull(r.currentSongId)
        assertNull(r.playbackError.value)
        assertTrue(player.urls.isEmpty())
        assertEquals(0, started)
    }

    @Test
    fun resolveStreamForSession_laguDiLuarAntrean_posisiAntreanTidakBerubah() {
        // Perilaku saat ini (sama seperti playInternal): lagu yang
        // tidak ada di antrean tidak menggeser orderPos — peek tetap
        // menunjuk lagu berikut dari posisi lama.
        val r = repo(FakeAudioSource(snapytStream()))
        r.setQueue(listOf("song-1", "song-2", "song-3"))

        r.resolveStreamForSession("song-x")

        assertEquals("song-x", r.currentSongId)
        assertTrue(r.isPlaying)
        assertEquals("song-2", r.peekNextId())
    }

    @Test
    fun resolveStreamForSession_networkError_retrySekaliLaluSukses() {
        val audio = FlakyAudioSource(
            ArrayDeque(listOf<Any>(IOException("putus"), snapytStream())),
        )
        val r = repo(audio)

        val result = r.resolveStreamForSession("song-1")

        assertEquals(snapytStream(), result)
        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertTrue(r.isPlaying)
    }
}
