package com.musictoday.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tes kontrak [AudioSource] (agen PLAYBACK, 2026-12-20).
 *
 * Menguji janji kontrak terhadap fake — bukan terhadap implementasi Rust
 * (jembatan UniFFI tidak bisa diuji unit tanpa `.so` + perangkat):
 * (a) `getAudio` melempar saat API gagal; (b) URL kosong/blank ditolak
 * sebelum sampai ke player (lewat guard [AudioSource.getAudioValidated]);
 * (c) dua pemanggilan bersamaan tidak merusak state.
 *
 * STATUS VERIFIKASI: **BELUM TERVERIFIKASI** — tidak ada satu pun tes di
 * file ini yang pernah dieksekusi. Blocker yang sama seperti seluruh tes
 * Kotlin lain (bug I7): Gradle tidak bisa dijalankan di VM ini
 * (approval timeout 3x). Jangan klaim lolos sebelum
 * `./gradlew :app:testDebugUnitTest` berhasil dijalankan.
 */
class AudioSourceContractTest {

    /** Fake yang perilakunya diatur per tes: melempar, mengembalikan info,
     *  atau menghitung panggilan dengan aman-thread. */
    private class FakeAudioSource(
        private val behavior: (String) -> StreamInfo,
    ) : AudioSource {
        val calls = AtomicInteger(0)

        override fun getAudio(id: String): StreamInfo {
            calls.incrementAndGet()
            return behavior(id)
        }
    }

    @Test
    fun getAudio_melemparSaatApiGagal() {
        // (a) Kontrak: "boleh throw exception bila API gagal" — error
        // jaringan / HTTP / rate-limit diteruskan, bukan disembunyikan
        // menjadi StreamInfo kosong.
        val audio = FakeAudioSource { throw IOException("jaringan putus") }

        assertThrows(IOException::class.java) { audio.getAudio("song-1") }
        assertEquals(1, audio.calls.get())
    }

    @Test
    fun getAudio_melemparSaatApiGagal_bukanHanyaIOException() {
        // Error API (mis. 4xx/5xx yang dipetakan Rust ke BridgeException)
        // juga harus dilempar, bukan ditelan.
        val audio = FakeAudioSource { throw IllegalStateException("API 500") }

        assertThrows(IllegalStateException::class.java) { audio.getAudio("song-1") }
    }

    @Test
    fun getAudioValidated_urlKosong_ditolakSebelumPlayer() {
        // (b) URL kosong ditolak di level interface — tidak ada URL yang
        // bisa diteruskan ke player dari hasil ini.
        val audio = FakeAudioSource {
            StreamInfo(url = "", expiresInSeconds = 3600, itag = 251)
        }

        assertThrows(IllegalArgumentException::class.java) {
            audio.getAudioValidated("song-1")
        }
    }

    @Test
    fun getAudioValidated_urlBlankSpasi_ditolak() {
        val audio = FakeAudioSource {
            StreamInfo(url = "   ", expiresInSeconds = 3600, itag = 251)
        }

        assertThrows(IllegalArgumentException::class.java) {
            audio.getAudioValidated("song-1")
        }
    }

    @Test
    fun getAudioValidated_urlValid_diteruskanUtuh() {
        val expected = StreamInfo(
            url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251
        )
        val audio = FakeAudioSource { expected }

        assertEquals(expected, audio.getAudioValidated("song-1"))
    }

    @Test
    fun getAudioValidated_expiresNegatif_ditolak() {
        // Sisa umur negatif berarti implementasi salah hitung (M1);
        // kontrak menjamin nilai tidak pernah negatif.
        val audio = FakeAudioSource {
            StreamInfo(url = "https://example.com/stream1", expiresInSeconds = -5, itag = 251)
        }

        assertThrows(IllegalStateException::class.java) {
            audio.getAudioValidated("song-1")
        }
    }

    @Test
    fun getAudio_duaPemanggilanBersamaan_tidakMerusakState() {
        // (c) Kontrak thread-safety: dua pemanggilan bersamaan harus
        // masing-masing mengembalikan hasil yang benar. Fake yang
        // stateful (counter naik per panggilan) akan ketahuan bila ada
        // race: hasil harus berbeda dan tepat dua panggilan tercatat.
        val counter = AtomicInteger(0)
        val audio = FakeAudioSource {
            val n = counter.incrementAndGet()
            // Jeda kecil memperbesar jendela race bila implementasi
            // tidak aman-thread; fake sendiri memakai AtomicInteger.
            Thread.sleep(10)
            StreamInfo(
                url = "https://example.com/stream$n",
                expiresInSeconds = 3600,
                itag = 251,
            )
        }

        val startGate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = (1..2).map {
                executor.submit<StreamInfo> {
                    startGate.await()
                    audio.getAudio("song-1")
                }
            }
            startGate.countDown() // lepaskan kedua thread sedekat mungkin
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(2, audio.calls.get())
            assertEquals(2, counter.get())
            assertEquals(
                setOf(
                    "https://example.com/stream1",
                    "https://example.com/stream2",
                ),
                results.map { it.url }.toSet(),
            )
            assertTrue(results.all { it.expiresInSeconds == 3600L })
        } finally {
            executor.shutdownNow()
        }
    }
}
