package com.musictoday

import android.app.Application
import com.musictoday.player.PlaybackService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.DownloadFormat
import uniffi.musictoday_core.DownloadInfo
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer
import uniffi.musictoday_core.SongStream

/**
 * Tes wiring Fix Pass 2 (F1 + F4/F5) di [MusicTodayApp] — SATU instance
 * [MusicToday] bersama untuk repository, audio source, dan download
 * provider.
 *
 * - F4: [MusicTodayApp.sharedCore] adalah satu-satunya instance;
 *   [MusicTodayApp.musicRepository], [MusicTodayApp.audioSource], dan
 *   [MusicTodayApp.downloadUrlProvider] semuanya memakai instance itu —
 *   dibuktikan satu fake yang sama menerima panggilan dari ketiganya,
 *   dan `isFallbackActive()` (banner "Mode cadangan") mencerminkan
 *   instance bersama itu.
 * - F1: jalur produksi membangun instance bersama lewat
 *   `MusicToday.newWithCache(cacheDir)` — tes ini membuktikannya secara
 *   tidak langsung: bila `onCreate` memanggil `newWithCache` (kode
 *   native), aplikasi tidak akan pernah terbentuk di JVM ini (tidak ada
 *   `.so` x86_64); terbentuknya aplikasi dengan [coreFactory] fake
 *   membuktikan seam injeksi dipakai, dan pemanggilan `newWithCache`
 *   sendiri diverifikasi lewat pembacaan kode + grep (lihat laporan).
 * - F5 (bagian Kotlin): flag fallback dibaca dari instance bersama —
 *   bukan dari instance per-konsumen — jadi banner tidak bisa
 *   mencerminkan instance yang salah.
 *
 * Pola Robolectric: `@Config(application = Application::class)` supaya
 * framework TIDAK membuat `MusicTodayApp` dari manifest sebelum tes
 * (onCreate-nya akan memanggil kode native); tes membangun
 * `MusicTodayApp` sendiri — `MusicTodayApp().apply { onCreate() }` —
 * SETELAH memasang [MusicTodayApp.coreFactory] fake di [setUp].
 * `Robolectric.buildApplication(...)` yang dipakai sebelumnya sudah
 * DIHAPUS di Robolectric 4.13 (tidak ada di javadoc 4.13; daftar
 * removal di panduan migrasi resmi tidak menyebutkannya, tapi javadoc
 * adalah buktinya — `buildActivity`/`buildService` masih ada, hanya
 * `buildApplication`/`setupApplication` yang hilang). Instansiasi
 * langsung + `onCreate()` adalah penggantinya, dan aman di sini karena
 * tidak ada baris di jalur `onCreate` yang memakai Context dasar:
 * `cacheDir` hanya dipakai `createSharedCore()`, yang dilewati karena
 * `coreFactory` terpasang; sisanya konstruktor wrapper + assignment.
 *
 * Fake bridge: [MusicToday] adalah `open class` hasil generate UniFFI,
 * TAPI method-methodnya di-generate sebagai `override fun` tanpa
 * `open` — di Kotlin itu berarti final dan TIDAK bisa di-override.
 * Karena itu `audio()`/`download()`/`fallbackActive()` sengaja
 * ditandai `open` secara manual di binding (lihat komentar di atas
 * `open class MusicToday` di musictoday_core.kt); bila binding
 * di-regenerate, `open` itu harus diterapkan ulang, kalau tidak fake
 * ini tidak lagi kompil. Fake memakai konstruktor
 * `MusicToday(NoPointer)` yang disediakan UniFFI "Only used for
 * tests": tidak ada pemanggilan native, tidak ada jaringan.
 *
 * BELUM TERVERIFIKASI: Gradle dilarang di VM ini (lihat LEDGER.md
 * blocker), jadi tes di file ini ditulis, belum dieksekusi.
 * Jalankan dengan: `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.SharedCoreWiringTest"` setelah blocker Gradle teratasi.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SharedCoreWiringTest {

    /** Fake bridge: mencatat semua panggilan + flag fallback sentinel. */
    private class FakeMusicToday : MusicToday(NoPointer) {
        val audioCalls = mutableListOf<String>()
        val downloadCalls = mutableListOf<String>()
        var fallbackActiveValue: Boolean = true

        override fun audio(id: String): SongStream {
            audioCalls.add(id)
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

        override fun download(id: String): DownloadInfo {
            downloadCalls.add(id)
            return DownloadInfo(
                videoId = id,
                title = "Lagu Tes",
                channel = "Artis Tes",
                thumbnail = null,
                duration = "3:00",
                durationSeconds = 180uL,
                downloadUrl = "https://example.com/file-$id.mp3",
                filename = "Lagu Tes.opus",
                contentType = "audio/opus",
                sizeBytes = 1_000_000uL,
                sizeMb = 1.0,
                proxyUrl = "https://example.com/proxy-$id",
                formats = listOf(
                    DownloadFormat(
                        group = "Opus",
                        label = "Opus · 71 kbps",
                        kind = "audio-only",
                        extension = "opus",
                        resolution = null,
                        bitrateKbps = 71u,
                        sizeDisplay = "≈ 1 MB",
                        recommended = true,
                    ),
                ),
                selectedFormat = DownloadFormat(
                    group = "Opus",
                    label = "Opus · 71 kbps",
                    kind = "audio-only",
                    extension = "opus",
                    resolution = null,
                    bitrateKbps = 71u,
                    sizeDisplay = "≈ 1 MB",
                    recommended = true,
                ),
            )
        }

        override fun fallbackActive(): Boolean = fallbackActiveValue
    }

    private lateinit var fake: FakeMusicToday
    private lateinit var app: MusicTodayApp

    @Before
    fun setUp() {
        fake = FakeMusicToday()
        // Seam tes (F4): pasang SEBELUM Application dibuat — onCreate
        // memakai pabrik ini, bukan newWithCache (native).
        MusicTodayApp.coreFactory = { fake }
        // Robolectric 4.13 menghapus Robolectric.buildApplication(...),
        // jadi bangun MusicTodayApp langsung lalu jalankan onCreate()
        // eksplisit. Ini BUKAN Application biasa: instance MusicTodayApp
        // asli yang onCreate-nya sudah jalan penuh — sharedCore (fake),
        // musicRepository, audioSource, downloadUrlProvider, dan
        // PlaybackService.audioSourceFactory semuanya ter-wiring.
        // @Config(application = Application::class) di atas tetap
        // dipertahankan supaya framework TIDAK membuat MusicTodayApp
        // dari manifest sebelum setUp (onCreate-nya akan memanggil
        // kode native). Tanpa base context pun aman: tidak ada baris
        // di jalur onCreate yang memakai Context dasar (cacheDir hanya
        // dipakai createSharedCore(), yang dilewati karena coreFactory
        // terpasang; Log.d/SystemClock di-shadow Robolectric).
        app = MusicTodayApp().apply { onCreate() }
    }

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
    }

    @Test
    fun satuInstanceDipakaiRepositoryAudioSourceDanProvider() {
        // Instance bersama adalah fake yang dipasang — bukan instance baru.
        assertSame(fake, app.sharedCore)

        // Repository (home/search/detail/lirik) memakai instance bersama.
        val stream = runBlocking { app.musicRepository.audio("song-a") }
        assertEquals("Lagu Tes", stream.title)

        // AudioSource pemutar memakai instance bersama yang SAMA.
        val info = app.audioSource.getAudio("song-b")
        assertEquals("https://example.com/stream-song-b", info.url)

        // Download provider memakai instance bersama yang SAMA.
        val url = app.downloadUrlProvider.getDownloadUrl("song-c")
        assertEquals("https://example.com/proxy-song-c", url)

        // Ketiga konsumen memanggil SATU fake yang sama (bukan tiga
        // instance dengan pool/flag sendiri-sendiri): urutan panggilan
        // tercatat di satu tempat.
        assertEquals(listOf("song-a", "song-b"), fake.audioCalls)
        assertEquals(listOf("song-c"), fake.downloadCalls)
    }

    @Test
    fun bannerFallback_mencerminkanInstanceBersama() {
        // Flag dibaca repository dari instance bersama (F5 bagian Kotlin):
        // nilai sentinel fake terlihat lewat isFallbackActive().
        assertTrue(app.musicRepository.isFallbackActive())

        fake.fallbackActiveValue = false
        assertTrue(!app.musicRepository.isFallbackActive())
    }

    @Test
    fun factoryPlaybackService_memakaiAudioSourceBersama() {
        // C3 + F4: factory yang dipasang Application mengembalikan
        // audioSource bersama (bukan RustAudioSource() baru).
        val fromFactory = PlaybackService.audioSourceFactory?.invoke()
        assertSame(app.audioSource, fromFactory)

        val info = fromFactory!!.getAudio("song-d")
        assertEquals("https://example.com/stream-song-d", info.url)
        assertEquals(listOf("song-d"), fake.audioCalls)
    }
}
