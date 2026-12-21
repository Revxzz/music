package com.musictoday.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Tes wiring Fix Pass 2 (WIRING §4.1 + L2) di [PlayerRepository] — tanpa
 * Android, tanpa ExoPlayer, tanpa jaringan.
 *
 * - L2: [PlayerRepository.positionMs] meneruskan posisi [Player]
 *   (di produksi: `ExoPlayer.currentPosition` lewat adapter
 *   `ExoPlayerPlayer` di PlaybackService — satu-satunya adapter).
 * - WIRING §4.1: callback [PlayerRepository.onPlaybackStarted] memberi
 *   tahu pemilik mesin tiap kali pemutaran berhasil dimulai, supaya
 *   foreground service dipastikan berjalan (PlaybackService memasang
 *   callback ini di [PlaybackService.getEngine]).
 *
 * BELUM TERVERIFIKASI: Gradle dilarang di VM ini (lihat LEDGER.md
 * blocker), jadi tes di file ini ditulis, belum dieksekusi.
 * Jalankan dengan: `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.player.PlaybackEngineWiringTest"` setelah blocker
 * Gradle teratasi.
 */
class PlaybackEngineWiringTest {

    private class FakeAudioSource(
        private val info: StreamInfo = StreamInfo(
            url = "https://example.com/stream",
            expiresInSeconds = 3600,
            itag = 251,
        ),
        private val failure: Throwable? = null,
    ) : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            failure?.let { throw it }
            return info
        }
    }

    /** Fake Player yang melaporkan posisi (seperti ExoPlayer.currentPosition). */
    private class FakePlayer(var reportedPositionMs: Long = 0L) : Player {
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

        override fun positionMs(): Long = reportedPositionMs
    }

    /** Fake Player lama (tanpa override positionMs) — mewakili fake lama di tes. */
    private class LegacyFakePlayer : Player {
        override fun setMediaUrl(url: String) {}
        override fun play() {}
        override fun pause() {}
        override fun stop() {}
        // Sengaja TIDAK override positionMs(): harus tetap kompilasi dan
        // mengembalikan default 0.
    }

    private class FakeScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle =
            SleepTimerHandle {}
    }

    // ---- L2: positionMs ----

    @Test
    fun positionMs_meneruskanPosisiPlayer() {
        val player = FakePlayer(reportedPositionMs = 12_345L)
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        assertEquals(12_345L, repo.positionMs)
    }

    @Test
    fun positionMs_berubahMengikutiPlayer() {
        val player = FakePlayer(reportedPositionMs = 0L)
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        assertEquals(0L, repo.positionMs)
        player.reportedPositionMs = 61_000L
        assertEquals(61_000L, repo.positionMs)
    }

    @Test
    fun positionMs_defaultNol_untukPlayerLamaTanpaOverride() {
        val repo = PlayerRepository(FakeAudioSource(), LegacyFakePlayer(), FakeScheduler())

        // Default interface (0) — fake Player lama di tes lain tidak rusak.
        assertEquals(0L, repo.positionMs)
    }

    // ---- WIRING §4.1: onPlaybackStarted ----

    @Test
    fun onPlaybackStarted_dipanggilSekali_saatPlaySukses() {
        var startedCalls = 0
        val repo = PlayerRepository(
            FakeAudioSource(),
            FakePlayer(),
            FakeScheduler(),
            onPlaybackStarted = { startedCalls++ },
        )

        repo.play("song-1")

        assertEquals(1, startedCalls)
    }

    @Test
    fun onPlaybackStarted_dipanggilTiapPlay_termasukNextDenganId() {
        var startedCalls = 0
        val repo = PlayerRepository(
            FakeAudioSource(),
            FakePlayer(),
            FakeScheduler(),
            onPlaybackStarted = { startedCalls++ },
        )

        repo.play("song-1")
        repo.next("song-2")

        // next(id) memanggil play() di dalamnya → callback ikut jalan.
        assertEquals(2, startedCalls)
    }

    @Test
    fun onPlaybackStarted_tidakDipanggil_saatPlayGagal() {
        var startedCalls = 0
        val repo = PlayerRepository(
            audioSource = FakeAudioSource(failure = IOException("jaringan mati")),
            player = FakePlayer(),
            sleepTimerScheduler = FakeScheduler(),
            retryDelayMillis = 0,
            onPlaybackStarted = { startedCalls++ },
        )

        assertThrows(IOException::class.java) { repo.play("song-1") }

        // Play gagal (termasuk setelah retry #16) → service TIDAK boleh
        // di-start untuk pemutaran yang tidak jalan.
        assertEquals(0, startedCalls)
    }

    @Test
    fun onPlaybackStarted_tidakDipanggil_saatUrlBlankDitolak() {
        var startedCalls = 0
        val repo = PlayerRepository(
            FakeAudioSource(
                info = StreamInfo(url = "   ", expiresInSeconds = 3600, itag = 251),
            ),
            FakePlayer(),
            FakeScheduler(),
            onPlaybackStarted = { startedCalls++ },
        )

        assertThrows(IllegalArgumentException::class.java) { repo.play("song-1") }
        assertEquals(0, startedCalls)
    }

    @Test
    fun tanpaCallback_playTetapBerfungsi() {
        // Default null: pemakaian lama (semua tes PlayerRepositoryTest
        // yang tidak memasang callback) tidak berubah perilakunya.
        val player = FakePlayer()
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        repo.play("song-1")

        assertEquals(1, player.playCalls)
        assertTrue(player.urls.isNotEmpty())
    }
}
