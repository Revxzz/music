package com.musictoday

import android.app.Application
import com.musictoday.player.PlaybackService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer
import uniffi.musictoday_core.SongStream

/**
 * Tes lazy-init + retry core SAFE MODE (A11, 2026-12-22) di
 * [MusicTodayApp].
 *
 * Sebelum A11, `onCreate()` membangun core native secara sinkron di
 * main thread (memblokir frame pertama) dan `musicRepository` /
 * `audioSource` adalah `lateinit` yang baru terisi di sana. Sejak A11
 * core dibangun MALAS ([MusicTodayApp.buildCore] dari langkah CORE
 * MainActivity, atau saat konsumen pertama dibaca) dan `lateinit`
 * diganti getter malas ke SATU instance yang sama (invarian F1/F4
 * tidak berubah — hanya waktunya yang bergeser).
 *
 * Pola Robolectric sama seperti [CoreUnavailableTest] /
 * [SharedCoreWiringTest]: `@Config(application = Application::class)`
 * supaya framework TIDAK membuat `MusicTodayApp` dari manifest,
 * lalu `MusicTodayApp().apply { onCreate() }` eksplisit setelah
 * [MusicTodayApp.coreFactory] dipasang. Fake memakai konstruktor
 * `MusicToday(NoPointer)` (tidak ada pemanggilan native).
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.SafeModeAppTest"` setelah blocker Gradle teratasi
 * (atau di CI run berikutnya).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SafeModeAppTest {

    /** Fake bridge minimal: hanya `audio()` yang dipakai tes ini. */
    private class FakeMusicToday : MusicToday(NoPointer) {
        override fun audio(id: String): SongStream {
            return SongStream(
                id = id,
                title = "Lagu Tes",
                author = "Artis Tes",
                duration = "3:00",
                durationSeconds = 180uL,
                expiresInSeconds = 3600uL,
                expiresAt = null,
                best = AudioFormat(
                    itag = 251u,
                    mimeType = "audio/webm",
                    url = "https://example.com/stream-$id",
                    bitrate = 160_000uL,
                    quality = "medium",
                ),
                fetchedAtUnix = (System.currentTimeMillis() / 1000L).toULong(),
            )
        }
    }

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
    }

    @Test
    fun onCreateTidakMembangunCore_pabrikBelumDipanggil() {
        var calls = 0
        val fake = FakeMusicToday()
        MusicTodayApp.coreFactory = { calls++; fake }
        val app = MusicTodayApp().apply { onCreate() }
        // (a) lazy-init: onCreate saja TIDAK boleh membangun core —
        // frame pertama tidak boleh diblokir pekerjaan berat.
        assertEquals(0, calls)
        // Pembacaan pertama (langkah CORE) membangunnya sekali…
        assertTrue(app.buildCore())
        assertEquals(1, calls)
        assertTrue(app.isCoreAvailable)
        assertSame(fake, app.sharedCore)
        // …dan pembacaan berikutnya memakai cache, bukan membangun lagi.
        assertTrue(app.buildCore())
        assertEquals(1, calls)
        runBlocking { app.musicRepository.audio("song-a") }
        assertEquals(1, calls)
        assertSame(fake, app.sharedCore)
    }

    @Test
    fun coreGagal_laluBerhasil_retryJalan() {
        var calls = 0
        val fake = FakeMusicToday()
        MusicTodayApp.coreFactory = {
            calls++
            if (calls <= 2) {
                throw UnsatisfiedLinkError("dlopen failed: library not found")
            }
            fake
        }
        val app = MusicTodayApp().apply { onCreate() }
        // Percobaan 1–2 gagal → mode terdegradasi, tanpa crash.
        assertFalse(app.buildCore())
        assertFalse(app.isCoreAvailable)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.audio("song-a") }
        }
        assertFalse(app.buildCore())
        assertFalse(app.isCoreAvailable)
        // Percobaan 3 (tombol "Coba Lagi") berhasil → konsumen beralih
        // ke core yang asli, bukan tetap terdegradasi.
        assertTrue(app.buildCore())
        assertTrue(app.isCoreAvailable)
        assertSame(fake, app.sharedCore)
        val stream = runBlocking { app.musicRepository.audio("song-a") }
        assertEquals("https://example.com/stream-song-a", stream.best.url)
        assertEquals(3, calls)
    }

    @Test
    fun coreGagalTerus_modeTerdegradasi_tanpaCrash() {
        MusicTodayApp.coreFactory = {
            throw UnsatisfiedLinkError("dlopen failed: library not found")
        }
        val app = MusicTodayApp().apply { onCreate() }
        assertFalse(app.buildCore())
        assertFalse(app.isCoreAvailable)
        // Konsumen terdegradasi melempar IllegalStateException (bukan
        // Error, bukan crash) — ViewModel menampilkan state Error.
        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.audio("song-a") }
        }
        assertThrows(IllegalStateException::class.java) {
            app.audioSource.getAudio("song-a")
        }
        // Retry core yang gagal total tetap gagal — tapi tetap tanpa crash.
        assertFalse(app.buildCore())
        assertFalse(app.isCoreAvailable)
    }
}
