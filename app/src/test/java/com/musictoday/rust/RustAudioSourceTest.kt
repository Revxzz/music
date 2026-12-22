package com.musictoday.rust

import com.musictoday.player.StreamInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.BridgeException
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer
import uniffi.musictoday_core.SongStream
import java.io.IOException

/**
 * Tes [RustAudioSource] + [SongStream.toStreamInfo] — pemetaan
 * Kotlin-Rust untuk `audio()` (worker A7, gelombang 50 agent,
 * 2026-12-22).
 *
 * Sebelum file ini: TIDAK ADA satu pun tes yang mengeksekusi pemetaan
 * ini. [RustAudioSource.getAudio] dan [toStreamInfo] hanya dibuktikan
 * lewat pembacaan kode + live API, sementara tiga perilaku di sini
 * adalah yang paling rawan regresi sejak ytapi berubah bentuk
 * (2026-12-21, SnapYT):
 * - `best.itag = null` (MP3 320 kbps, tanpa itag YouTube) dipetakan
 *   ke `StreamInfo.itag = 0` — bukan crash NPE / bukan itag palsu.
 * - Sisa umur URL dikoreksi M1 dari `fetchedAtUnix`, di-clamp ke 0
 *   bila stream sudah basi.
 * - `BridgeException.Network` dipetakan ke [IOException] (agar
 *   `PlayerRepository` me-retry sekali, perbaikan #16); error API
 *   lain (`Api`/`Http`/`RateLimited`) diteruskan apa adanya, bukan
 *   dibungkus jadi `IOException` (bukan error sementara).
 *
 * Fake bridge: `MusicToday(NoPointer)` seperti tes binding lain
 * ([com.musictoday.SharedCoreWiringTest],
 * `RustDownloadUrlProviderTest`) — `audio()` ditandai `open` manual
 * di binding; bila binding di-regenerate, `open` itu harus
 * diterapkan ulang, kalau tidak fake ini tidak lagi kompil.
 *
 * Tes JVM murni (JUnit4, tanpa Robolectric, tanpa jaringan, tanpa
 * `.so`): fake tidak menyentuh kode native. Dijalankan CI dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.rust.RustAudioSourceTest"` — Gradle tidak bisa
 * jalan di VM ini, jadi BELUM TERVERIFIKASI lokal; jangan klaim
 * lolos sebelum CI hijau.
 */
class RustAudioSourceTest {

    /** Fake bridge: mengembalikan stream yang ditentukan, atau melempar
     *  error bridge yang ditentukan; mencatat `id` yang diteruskan. */
    private class FakeMusicToday(
        private val stream: SongStream? = null,
        private val failure: BridgeException? = null,
    ) : MusicToday(NoPointer) {
        val calls = mutableListOf<String>()

        override fun audio(id: String): SongStream {
            calls.add(id)
            failure?.let { throw it }
            return stream ?: kotlin.error("FakeMusicToday: no stream configured")
        }
    }

    /** Stream bentuk SnapYT (sejak 2026-12-21): MP3 320 kbps,
     *  `itag = null`, umur 3600 detik. */
    private fun snapytStream(fetchedAtUnix: ULong = 0uL) = SongStream(
        id = "BLQPNaBklGA",
        title = "Negoro Angin",
        author = "Denny Caknan",
        duration = "5:13",
        durationSeconds = 313uL,
        expiresInSeconds = 3600uL,
        expiresAt = null,
        best = AudioFormat(
            itag = null,
            mimeType = "audio/mp3",
            url = "https://example.com/snapyt-audio.mp3",
            bitrate = 320_000uL,
            quality = null,
        ),
        fetchedAtUnix = fetchedAtUnix,
    )

    /** Stream bentuk lama (Opus): itag 251, umur 21540 detik. */
    private fun opusStream(fetchedAtUnix: ULong = 0uL) = SongStream(
        id = "BLQPNaBklGA",
        title = "Negoro Angin",
        author = "Denny Caknan",
        duration = "5:13",
        durationSeconds = 313uL,
        expiresInSeconds = 21540uL,
        expiresAt = null,
        best = AudioFormat(
            itag = 251u,
            mimeType = "audio/webm; codecs=\"opus\"",
            url = "https://example.com/stream.opus",
            bitrate = 152_514uL,
            quality = "tiny",
        ),
        fetchedAtUnix = fetchedAtUnix,
    )

    private fun nowSecs(): Long = System.currentTimeMillis() / 1000L

    @Test
    fun audio_itagNull_snapyt_dipetakanKeNol() {
        // Bentuk SnapYT: best.itag null (MP3 320 kbps) — pemutar harus
        // tetap dapat URL + umur yang benar; itag 0 = "server tidak
        // melaporkan itag" (lihat AudioSource.kt), bukan itag valid.
        val source = RustAudioSource(FakeMusicToday(stream = snapytStream()))

        val info = source.getAudio("BLQPNaBklGA")

        assertEquals("https://example.com/snapyt-audio.mp3", info.url)
        assertEquals(3600L, info.expiresInSeconds)
        assertEquals(0, info.itag)
    }

    @Test
    fun audio_itag251_opus_diteruskan() {
        // Bentuk lama tetap jalan: itag 251 diteruskan utuh, umur
        // 21540 detik tidak dipotong.
        val source = RustAudioSource(FakeMusicToday(stream = opusStream()))

        val info = source.getAudio("BLQPNaBklGA")

        assertEquals("https://example.com/stream.opus", info.url)
        assertEquals(21540L, info.expiresInSeconds)
        assertEquals(251, info.itag)
    }

    @Test
    fun toStreamInfo_tanpaFetchTime_sisaUmurUtuh() {
        // fetchedAtUnix == 0 (stream hasil parse JSON mentah): sisa
        // umur = expiresInSeconds penuh, persis seperti sisi Rust
        // (SongStream.remaining_secs).
        val info = snapytStream(fetchedAtUnix = 0uL).toStreamInfo()

        assertEquals(3600L, info.expiresInSeconds)
        assertEquals(0, info.itag)
    }

    @Test
    fun toStreamInfo_sisaUmurDikurangiWaktuSejakFetch() {
        // M1: stream di-fetch 3500 detik lalu dari umur 3600 — sisa
        // ~100 detik. Toleransi ±10 detik untuk jeda eksekusi tes.
        val fetched = (nowSecs() - 3500L).toULong()
        val info = snapytStream(fetchedAtUnix = fetched).toStreamInfo()

        assertTrue(
            "sisa umur harus ~100 detik, dapat ${info.expiresInSeconds}",
            info.expiresInSeconds in 90L..110L,
        )
    }

    @Test
    fun toStreamInfo_streamBasi_diClampNol_bukanNegatif() {
        // Stream di-fetch 7200 detik lalu dari umur 3600: sudah basi —
        // sisa umur 0, bukan negatif (kontrak StreamInfo melarang
        // nilai negatif; getAudioValidated menolaknya).
        val fetched = (nowSecs() - 7200L).toULong()
        val info = snapytStream(fetchedAtUnix = fetched).toStreamInfo()

        assertEquals(0L, info.expiresInSeconds)
    }

    @Test
    fun toStreamInfo_mengembalikanStreamInfoYangSama_untukDuaBentuk() {
        // Kedua bentuk respons ytapi menghasilkan StreamInfo yang
        // valid untuk pemutar: URL https + umur positif.
        val snapyt = snapytStream().toStreamInfo()
        val opus = opusStream().toStreamInfo()

        assertTrue(snapyt.url.startsWith("https://"))
        assertTrue(opus.url.startsWith("https://"))
        assertTrue(snapyt.expiresInSeconds > 0)
        assertTrue(opus.expiresInSeconds > 0)
        // Hanya itag yang membedakan kedua bentuk di level StreamInfo.
        assertEquals(0, snapyt.itag)
        assertEquals(251, opus.itag)
    }

    @Test
    fun getAudio_errorNetwork_dipetakanKeIOException() {
        // #16: error jaringan Rust → IOException agar PlayerRepository
        // bisa me-retry sekali. Cause harus error bridge aslinya.
        val network = BridgeException.Network("connection reset")
        val source = RustAudioSource(FakeMusicToday(failure = network))

        val thrown = assertThrows(IOException::class.java) {
            source.getAudio("song-1")
        }
        assertSame(network, thrown.cause)
        assertTrue(thrown.message!!.contains("connection reset"))
    }

    @Test
    fun getAudio_errorApi_diteruskanApaAdanya_bukanIOException() {
        // Error API (mis. 400 invalid video id) bukan error sementara:
        // harus sampai ke pemanggil sebagai BridgeException.Api, bukan
        // dibungkus IOException (yang akan memicu retry sia-sia).
        val source = RustAudioSource(
            FakeMusicToday(failure = BridgeException.Api("invalid video id")),
        )

        assertThrows(BridgeException.Api::class.java) {
            source.getAudio("song-1")
        }
    }

    @Test
    fun getAudio_rateLimited_diteruskanApaAdanya() {
        // 429 setelah retry habis juga bukan IOException.
        val source = RustAudioSource(
            FakeMusicToday(failure = BridgeException.RateLimited(30uL)),
        )

        val thrown = assertThrows(BridgeException.RateLimited::class.java) {
            source.getAudio("song-1")
        }
        assertEquals(30uL, thrown.v1)
    }

    @Test
    fun getAudio_meneruskanIdKeBridge() {
        // Sanity: id yang diminta pemutar adalah id yang sampai ke
        // core — tidak ada penulisan ulang id di lapisan ini.
        val fake = FakeMusicToday(stream = opusStream())
        val source = RustAudioSource(fake)

        val info: StreamInfo = source.getAudio("song-xyz")

        assertEquals(listOf("song-xyz"), fake.calls)
        assertEquals("https://example.com/stream.opus", info.url)
    }
}
