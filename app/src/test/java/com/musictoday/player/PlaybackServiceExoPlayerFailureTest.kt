package com.musictoday.player

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Tes A3 (2026-12-22): gagal build ExoPlayer tidak boleh membunuh launch.
 *
 * Latar: APK v4 (run #22) sukses di CI, tes 0 FAILED, tapi Malik lapor
 * v4 TETAP crash saat dibuka — crash BUKAN (hanya) jalur native-load.
 * Salah satu jalur launch yang masih telanjang adalah
 * `ExoPlayer.Builder(appContext).build()` di [PlaybackService.getEngine]
 * (PlaybackService.kt:162): ia dipanggil dari MainActivity
 * (`remember { getEngine(...) }`) di komposisi pertama DAN dari
 * `PlaybackService.onCreate`, TANPA try/catch — lemparan apa pun di
 * sini (mis. UnsatisfiedLinkError / NoClassDefFoundError /
 * IllegalStateException di perangkat/ROM tertentu) membunuh launch.
 * MediaSession.Builder sudah dilindungi (perbaikan v3); ExoPlayer
 * belum. Perbaikannya: tangkap Throwable di getEngine, lanjut dengan
 * mesin terdegradasi (repository di atas UnavailablePlayer, exoPlayer
 * null, MediaSession dilewati), dan play gagal secara jujur
 * (IllegalStateException → playbackError → state Error di UI).
 *
 * Tes ini mensimulasikan gagal build TANPA perangkat: seam
 * [PlaybackService.playerFactory] dipasang pabrik yang melempar —
 * persis jenis kegagalan yang dilempar pemuatan native/kelas — lalu
 * membuktikan getEngine tetap mengembalikan mesin dan play gagal
 * graceful. Pola Robolectric sama seperti [CoreUnavailableTest]:
 * `@Config(application = Application::class)` supaya framework TIDAK
 * membuat MusicTodayApp dari manifest; [PlaybackService.audioSourceFactory]
 * dipasang fake supaya getEngine tidak menyentuh RustAudioSource.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.player.PlaybackServiceExoPlayerFailureTest"` setelah
 * blocker Gradle teratasi (atau di CI run berikutnya).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlaybackServiceExoPlayerFailureTest {

    private class FakeAudioSource(
        private val info: StreamInfo = StreamInfo(
            url = "https://example.com/stream",
            expiresInSeconds = 3600,
            itag = 251,
        ),
    ) : AudioSource {
        override fun getAudio(id: String): StreamInfo = info
    }

    @Before
    fun setUp() {
        PlaybackService.resetEngineForTests()
        PlaybackService.audioSourceFactory = { FakeAudioSource() }
    }

    @After
    fun tearDown() {
        PlaybackService.playerFactory = null
        PlaybackService.audioSourceFactory = null
        PlaybackService.resetEngineForTests()
    }

    /** getEngine dengan pabrik yang melempar [error]; TIDAK boleh melempar. */
    private fun engineWithFailingFactory(error: Throwable): PlaybackService.PlaybackEngine {
        PlaybackService.playerFactory = { throw error }
        return PlaybackService.getEngine(RuntimeEnvironment.getApplication())
    }

    /** Play di mesin terdegradasi: gagal jujur, bukan crash, bukan putar palsu. */
    private fun assertDegradedPlay(engine: PlaybackService.PlaybackEngine) {
        assertNull(engine.exoPlayer)
        val repo = engine.repository
        val error = assertThrows(IllegalStateException::class.java) {
            repo.play("song-1")
        }
        assertTrue(error.message!!.contains("Pemutar audio tidak tersedia"))
        // play() mengisi playbackError (kontrak playGuarded) supaya UI
        // menampilkan state Error; isPlaying TIDAK pernah jadi true.
        assertEquals(
            "Lagu tidak bisa diputar saat ini. Coba lagi nanti.",
            repo.playbackError.value,
        )
        assertFalse(repo.isPlaying)
        assertNull(repo.currentSongId)
    }

    @Test
    fun buildMelemparRuntimeException_getEngineTidakCrash_mesinTerdegradasi() {
        val engine = engineWithFailingFactory(
            RuntimeException("ExoPlayer.Builder.build() gagal"),
        )

        assertDegradedPlay(engine)
    }

    @Test
    fun buildMelemparUnsatisfiedLinkError_jugaTerdegradasi() {
        // Jenis Error yang dulu lolos dari catch (e: Exception) dan
        // membunuh launch — mis. pustaka native ExoPlayer gagal dimuat.
        val engine = engineWithFailingFactory(
            UnsatisfiedLinkError("dlopen failed: library \"libexoplayer.so\" not found"),
        )

        assertDegradedPlay(engine)
    }

    @Test
    fun buildMelemparNoClassDefFoundError_jugaTerdegradasi() {
        // Varian Error kedua: kelas Media3 tidak ada di classpath
        // (mis. dependensi ExoPlayer hilang dari APK).
        val engine = engineWithFailingFactory(
            NoClassDefFoundError("androidx/media3/exoplayer/ExoPlayer"),
        )

        assertDegradedPlay(engine)
    }

    @Test
    fun mesinTerdegradasi_diCache_pabrikTidakDipanggilLagi() {
        // Mesin terdegradasi di-cache seperti mesin normal: tidak ada
        // retry otomatis tiap getEngine (pengguna restart aplikasi).
        var factoryCalls = 0
        PlaybackService.playerFactory = {
            factoryCalls++
            throw RuntimeException("build gagal")
        }

        val first = PlaybackService.getEngine(RuntimeEnvironment.getApplication())
        val second = PlaybackService.getEngine(RuntimeEnvironment.getApplication())

        assertSame(first, second)
        assertEquals(1, factoryCalls)
        assertDegradedPlay(first)
    }

    @Test
    fun mesinTerdegradasi_pauseStopPositionMs_tidakCrash() {
        // Jalur lain yang menyentuh player (sleep timer, onDestroy,
        // LyricsScreen) harus tetap aman di mesin terdegradasi.
        val engine = engineWithFailingFactory(
            RuntimeException("build gagal"),
        )
        val repo = engine.repository

        repo.pause()
        repo.stop()
        assertEquals(0L, repo.positionMs)
        assertFalse(repo.isPlaying)
        // pause/stop no-op tidak mengisi error palsu.
        assertNull(repo.playbackError.value)
    }
}
