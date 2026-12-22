package com.musictoday.player

import com.musictoday.UnavailableAudioSource
import com.musictoday.UnavailablePlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes repository pemutar terdegradasi SAFE MODE (A11, 2026-12-22) —
 * murni JVM, tanpa Robolectric: [PlayerRepository] +
 * [UnavailablePlayer] tidak memakai Android.
 *
 * Skenario yang dibuktikan: langkah PLAYER gagal di launch (mis.
 * ExoPlayer melempar saat `Builder.build()`), MainActivity tetap
 * menampilkan NavGraph dengan repository ini. Pemutaran harus gagal
 * secara graceful — `playbackError` berbahasa Indonesia terisi dan
 * exception dilempar ke PlayerViewModel (state Error) — BUKAN crash
 * dan BUKAN status "memutar" palsu tanpa suara.
 */
class SafeModePlayerTest {

    /** AudioSource yang berfungsi normal (core sehat, player yang mati). */
    private class WorkingAudioSource : AudioSource {
        override fun getAudio(id: String): StreamInfo =
            StreamInfo(
                url = "https://example.com/stream-$id.mp3",
                expiresInSeconds = 3600,
                itag = 251,
                title = "Lagu Tes",
                artist = "Artis Tes",
            )
    }

    private fun degradedRepository(audioSource: AudioSource) =
        PlayerRepository(
            audioSource = audioSource,
            player = UnavailablePlayer,
            retryDelayMillis = 0,
        )

    @Test
    fun play_playerTidakTersedia_melemparDanMengisiPlaybackError() {
        val repository = degradedRepository(WorkingAudioSource())
        assertThrows(IllegalStateException::class.java) {
            repository.play("song-a")
        }
        // Pesan Indonesia yang sama dengan yang dilihat pengguna di
        // PlayerViewModel (errorMessageFor IllegalStateException).
        assertEquals(
            "Lagu tidak bisa diputar saat ini. Coba lagi nanti.",
            repository.playbackError.value,
        )
        // Tidak ada status "memutar" palsu: lagu tidak pernah jalan.
        assertNull(repository.currentSongId)
        assertEquals(0L, repository.positionMs)
        assertEquals(false, repository.isPlaying)
    }

    @Test
    fun play_coreDanPlayerTidakTersedia_jugaGagalGraceful() {
        // Kombinasi terburuk: CORE gagal (UnavailableAudioSource) DAN
        // PLAYER gagal (UnavailablePlayer). Tetap gagal graceful.
        val repository = degradedRepository(UnavailableAudioSource)
        assertThrows(IllegalStateException::class.java) {
            repository.play("song-a")
        }
        assertTrue(!repository.playbackError.value.isNullOrBlank())
        assertNull(repository.currentSongId)
    }

    @Test
    fun pauseStopTidakMelempar_positionNol() {
        val repository = degradedRepository(WorkingAudioSource())
        // pause()/stop() dipanggil dari jalur cleanup (MiniPlayer,
        // onDestroy, sleep timer) yang tidak menangkap exception —
        // UnavailablePlayer sengaja no-op di keduanya.
        repository.pause()
        repository.stop()
        assertEquals(0L, repository.positionMs)
    }

    @Test
    fun play_setelahErrorDibersihkan_errorBisaDihapus() {
        val repository = degradedRepository(WorkingAudioSource())
        assertThrows(IllegalStateException::class.java) {
            repository.play("song-a")
        }
        assertTrue(!repository.playbackError.value.isNullOrBlank())
        repository.clearPlaybackError()
        assertNull(repository.playbackError.value)
    }
}
